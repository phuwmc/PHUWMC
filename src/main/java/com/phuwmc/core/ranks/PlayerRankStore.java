package com.phuwmc.core.ranks;

import com.phuwmc.core.core.AsyncWriter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Assigned ranks keyed by UUID, stored in data/players.yml (same layout as
 * SimpleChat's ranks.yml). Reads are safe from any thread; changes happen on
 * the main thread and are saved in the background.
 *
 * Rank ids are kept as text, so removing a rank from ranks.yml never deletes
 * anyone's data: those players simply get the default rank until it returns.
 */
public final class PlayerRankStore {

    /**
     * @param rankId assigned rank, or null (the default rank) for a player who only has tags
     * @param name   last known username, used to find offline players; may be empty
     * @param tags   extra tags (e.g. bt), never null
     */
    public record Entry(String rankId, String name, List<String> tags) {
        public Entry {
            tags = tags == null ? List.of() : List.copyOf(tags);
        }

        Entry(String rankId, String name) {
            this(rankId, name, List.of());
        }
    }

    private final Path file;
    private final AsyncWriter writer;
    private final Map<UUID, Entry> entries = new ConcurrentHashMap<>();

    public PlayerRankStore(Path file, AsyncWriter writer) {
        this.file = file;
        this.writer = writer;
    }

    /**
     * Loads the file. Invalid content is an error rather than being skipped:
     * carrying on with partial data would overwrite the file and lose ranks.
     */
    public void load() throws IOException, InvalidConfigurationException {
        entries.clear();
        if (Files.notExists(file)) {
            return;
        }
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(file.toFile());
        ConfigurationSection players = yaml.getConfigurationSection("players");
        if (players == null) {
            if (!yaml.getKeys(false).isEmpty()) {
                throw new InvalidConfigurationException("Expected a 'players' section.");
            }
            return;
        }
        for (String key : players.getKeys(false)) {
            UUID uuid;
            try {
                uuid = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                throw new InvalidConfigurationException("Invalid player UUID: " + key);
            }
            String rankId = players.getString(key + ".rank");
            List<String> tags = new java.util.ArrayList<>();
            for (String t : players.getStringList(key + ".tags")) {
                tags.add(t.toLowerCase(Locale.ROOT));
            }
            if ((rankId == null || rankId.isBlank()) && tags.isEmpty()) {
                throw new InvalidConfigurationException("Missing rank for " + key);
            }
            entries.put(uuid, new Entry(rankId == null || rankId.isBlank() ? null : rankId.toLowerCase(Locale.ROOT),
                    players.getString(key + ".name", ""), tags));
        }
    }

    public Optional<Entry> get(UUID uuid) {
        return Optional.ofNullable(entries.get(uuid));
    }

    public void set(UUID uuid, String name, String rankId) {
        Entry old = entries.get(uuid);
        entries.put(uuid, new Entry(rankId, name, old == null ? List.of() : old.tags()));
        save();
    }

    /** Removes the assigned rank (tags stay). @return false if the player had no assigned rank */
    public boolean remove(UUID uuid) {
        Entry old = entries.get(uuid);
        if (old == null || old.rankId() == null) {
            return false;
        }
        if (old.tags().isEmpty()) {
            entries.remove(uuid);
        } else {
            entries.put(uuid, new Entry(null, old.name(), old.tags()));
        }
        save();
        return true;
    }

    public List<String> tags(UUID uuid) {
        Entry e = entries.get(uuid);
        return e == null ? List.of() : e.tags();
    }

    /** @return false if nothing changed */
    public boolean setTag(UUID uuid, String name, String tag, boolean has) {
        Entry old = entries.get(uuid);
        List<String> tags = new java.util.ArrayList<>(old == null ? List.of() : old.tags());
        if (has == tags.contains(tag)) {
            return false;
        }
        if (has) {
            tags.add(tag);
        } else {
            tags.remove(tag);
        }
        String rankId = old == null ? null : old.rankId();
        if (rankId == null && tags.isEmpty()) {
            entries.remove(uuid);
        } else {
            entries.put(uuid, new Entry(rankId, old == null || old.name().isEmpty() ? name : old.name(), tags));
        }
        save();
        return true;
    }

    /** Keeps the stored username current after a player changes their name. */
    public void updateName(UUID uuid, String name) {
        Entry entry = entries.get(uuid);
        if (entry != null && !Objects.equals(entry.name(), name)) {
            entries.put(uuid, new Entry(entry.rankId(), name, entry.tags()));
            save();
        }
    }

    /** Finds a stored player by name, but only if exactly one entry matches. */
    public Optional<UUID> findByName(String name) {
        List<UUID> matches = entries.entrySet().stream()
                .filter(e -> e.getValue().name().equalsIgnoreCase(name))
                .map(Map.Entry::getKey)
                .toList();
        return matches.size() == 1 ? Optional.of(matches.getFirst()) : Optional.empty();
    }

    public List<String> knownNames() {
        return entries.values().stream().map(Entry::name).filter(n -> !n.isEmpty()).toList();
    }

    public int size() {
        return entries.size();
    }

    private void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().setHeader(List.of(
                "PHUWMC player ranks, stored by UUID.",
                "Change ranks with /rank. Only edit this file while the server is stopped."));
        yaml.createSection("players");
        new TreeMap<>(entries).forEach((uuid, entry) -> {
            yaml.set("players." + uuid + ".name", entry.name());
            if (entry.rankId() != null) {
                yaml.set("players." + uuid + ".rank", entry.rankId());
            }
            if (!entry.tags().isEmpty()) {
                yaml.set("players." + uuid + ".tags", entry.tags());
            }
        });
        writer.write(file, yaml.saveToString());
    }
}
