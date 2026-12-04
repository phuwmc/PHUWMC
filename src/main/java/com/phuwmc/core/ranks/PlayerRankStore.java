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

    /** @param name last known username, used to find offline players; may be empty */
    public record Entry(String rankId, String name) {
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
            if (rankId == null || rankId.isBlank()) {
                throw new InvalidConfigurationException("Missing rank for " + key);
            }
            entries.put(uuid, new Entry(rankId.toLowerCase(Locale.ROOT), players.getString(key + ".name", "")));
        }
    }

    public Optional<Entry> get(UUID uuid) {
        return Optional.ofNullable(entries.get(uuid));
    }

    public void set(UUID uuid, String name, String rankId) {
        entries.put(uuid, new Entry(rankId, name));
        save();
    }

    /** @return false if the player had no assigned rank */
    public boolean remove(UUID uuid) {
        if (entries.remove(uuid) == null) {
            return false;
        }
        save();
        return true;
    }

    /** Keeps the stored username current after a player changes their name. */
    public void updateName(UUID uuid, String name) {
        Entry entry = entries.get(uuid);
        if (entry != null && !Objects.equals(entry.name(), name)) {
            entries.put(uuid, new Entry(entry.rankId(), name));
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
            yaml.set("players." + uuid + ".rank", entry.rankId());
        });
        writer.write(file, yaml.saveToString());
    }
}
