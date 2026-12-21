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
    /** With a shared (MySQL) database: ranks live in its player_ranks table; players.yml is a backup copy. */
    private com.phuwmc.core.core.Database shared;
    private java.util.function.Consumer<UUID> changed = id -> { };

    public PlayerRankStore(Path file, AsyncWriter writer) {
        this.file = file;
        this.writer = writer;
    }

    /**
     * Loads the file. Invalid content is an error rather than being skipped:
     * carrying on with partial data would overwrite the file and lose ranks.
     */
    public void load() throws IOException, InvalidConfigurationException {
        if (shared != null) {
            loadShared();
            return;
        }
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

    /**
     * Keeps ranks in the shared database's player_ranks table instead of players.yml (which stays
     * up to date as a backup). {@code changed} is told about every change made here.
     */
    public void useDatabase(com.phuwmc.core.core.Database db, java.util.function.Consumer<UUID> changed) {
        this.shared = db;
        this.changed = changed == null ? id -> { } : changed;
    }

    /** Whether ranks live in the shared database. */
    public boolean isShared() {
        return shared != null;
    }

    private void loadShared() throws IOException {
        try {
            Map<UUID, Entry> all = shared.query(c -> {
                Map<UUID, Entry> out = new java.util.HashMap<>();
                try (var st = c.createStatement(); var rs = st.executeQuery("SELECT uuid, name, rank_id, tags FROM player_ranks")) {
                    while (rs.next()) {
                        Entry e = entry(rs.getString(2), rs.getString(3), rs.getString(4));
                        if (e != null) {
                            out.put(UUID.fromString(rs.getString(1)), e);
                        }
                    }
                }
                return out;
            }).get(30, java.util.concurrent.TimeUnit.SECONDS);
            entries.clear();
            entries.putAll(all);
        } catch (Exception e) {
            throw new IOException("Could not read the ranks from the shared database: " + e.getMessage(), e);
        }
    }

    private static Entry entry(String name, String rankId, String tags) {
        List<String> t = tags == null || tags.isBlank() ? List.of()
                : java.util.Arrays.stream(tags.split(",")).map(String::trim).filter(x -> !x.isEmpty()).toList();
        String r = rankId == null || rankId.isBlank() ? null : rankId.toLowerCase(Locale.ROOT);
        return r == null && t.isEmpty() ? null : new Entry(r, name == null ? "" : name, t);
    }

    /**
     * Reads one player's rank again from the shared database (another server changed it).
     * Completes on the database thread; the store is up to date by then.
     */
    public java.util.concurrent.CompletableFuture<Void> refresh(UUID uuid) {
        if (shared == null) {
            return java.util.concurrent.CompletableFuture.completedFuture(null);
        }
        return shared.query(c -> {
            try (var st = c.prepareStatement("SELECT name, rank_id, tags FROM player_ranks WHERE uuid = ?")) {
                st.setString(1, uuid.toString());
                try (var rs = st.executeQuery()) {
                    Entry e = rs.next() ? entry(rs.getString(1), rs.getString(2), rs.getString(3)) : null;
                    if (e == null) {
                        entries.remove(uuid);
                    } else {
                        entries.put(uuid, e);
                    }
                }
            }
            return null;
        });
    }

    public Optional<Entry> get(UUID uuid) {
        return Optional.ofNullable(entries.get(uuid));
    }

    public void set(UUID uuid, String name, String rankId) {
        Entry old = entries.get(uuid);
        entries.put(uuid, new Entry(rankId, name, old == null ? List.of() : old.tags()));
        persist(uuid);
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
        persist(uuid);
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
        persist(uuid);
        return true;
    }

    /** Keeps the stored username current after a player changes their name. */
    public void updateName(UUID uuid, String name) {
        Entry entry = entries.get(uuid);
        if (entry != null && !Objects.equals(entry.name(), name)) {
            entries.put(uuid, new Entry(entry.rankId(), name, entry.tags()));
            persist(uuid);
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

    /** Saves one player's change: to the shared database (and tells the other servers), and players.yml. */
    private void persist(UUID uuid) {
        save();
        if (shared == null) {
            return;
        }
        Entry e = entries.get(uuid);
        long now = System.currentTimeMillis();
        shared.query(c -> {
            if (e == null) {
                try (var st = c.prepareStatement("DELETE FROM player_ranks WHERE uuid = ?")) {
                    st.setString(1, uuid.toString());
                    st.executeUpdate();
                }
            } else {
                try (var st = c.prepareStatement("INSERT INTO player_ranks (uuid, name, rank_id, tags, updated) VALUES (?, ?, ?, ?, ?)"
                        + " ON CONFLICT(uuid) DO UPDATE SET name = excluded.name, rank_id = excluded.rank_id, tags = excluded.tags,"
                        + " updated = excluded.updated")) {
                    st.setString(1, uuid.toString());
                    st.setString(2, e.name());
                    st.setString(3, e.rankId());
                    st.setString(4, e.tags().isEmpty() ? null : String.join(",", e.tags()));
                    st.setLong(5, now);
                    st.executeUpdate();
                }
            }
            return null;
        }).whenComplete((ok, error) -> {
            if (error != null) {
                java.util.logging.Logger.getLogger("PHUWMC").warning("[Ranks] Could not save the rank of " + uuid + " to the shared database: "
                        + error.getMessage());
            } else {
                changed.accept(uuid);
            }
        });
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
