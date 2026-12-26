package com.phuwmc.studio;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.phuwmc.studio.StudioServer.Refused;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Giving a player a tag, taking it away, and choosing which ones they show. Keys are the plugin's: "special-bt" (ranks.yml,
 * kept with the rank), "event-og" (cosmetics.yml, tags: earned) and "made-3" (the cosmetic maker). Mastery tags come only
 * from playing: they have the colour of a level.
 * <p>
 * The plugin gives and takes earned tags by itself, so a choice made here is written down next to the tag
 * ("cosmetic-given:", "cosmetic-taken:") and the plugin follows it (its class Tags, byHand). The time of such a row is 0
 * when a place of "the first players" stays as it was.
 */
final class Tagging {

    static final String OWNED = "cosmetic:tag:", GIVEN = "cosmetic-given:tag:", TAKEN = "cosmetic-taken:tag:", SHOWN = "cosmetic-chosen:tag:", NONE = "none", SPECIAL = "special-";
    /** The first version that follows such a choice. */
    static final String NEEDS = "3.91.0";

    private Tagging() {
    }

    /** What a player has: special (in the order of ranks.yml), have, by hand, and what they chose to show (null: never chose). */
    static Map<String, Object> of(Connection c, String uuid) throws SQLException {
        String id = Players.uuid(uuid);
        Players.name(c, id);
        List<String> have = flags(c, id, OWNED), shown = flags(c, id, SHOWN);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("special", special(c, id));
        out.put("have", have);
        out.put("given", flags(c, id, GIVEN));
        out.put("taken", flags(c, id, TAKEN));
        out.put("shown", shown(shown, special(c, id), have, free(c), most(c)));
        out.put("most", most(c));
        return out;
    }

    /** Everyone who has one tag, for its own page. */
    static List<Map<String, Object>> holders(Connection c, String key) throws SQLException {
        if (key.startsWith(SPECIAL)) {
            List<Map<String, Object>> out = new ArrayList<>();
            for (Map<String, Object> r : Reading.rows(c, "SELECT uuid AS uuid, name AS name, tags AS tags FROM player_ranks WHERE tags IS NOT NULL ORDER BY name")) {
                if (split(r.get("tags")).contains(key.substring(SPECIAL.length()))) {
                    out.add(Map.of("uuid", r.get("uuid"), "name", r.get("name")));
                }
            }
            return out;
        }
        return Reading.rows(c, "SELECT f.uuid AS uuid, p.name AS name FROM reward_flags f JOIN players p ON p.uuid = f.uuid WHERE f.reward = ? ORDER BY p.name LIMIT 300", OWNED + key);
    }

    private static Object first(Connection c, String sql, String... args) throws SQLException {
        List<Map<String, Object>> rows = Reading.rows(c, sql, (Object[]) args);
        return rows.isEmpty() ? null : rows.get(0).get("v");
    }

    private static List<String> split(Object tags) {
        return tags == null ? List.of() : Arrays.stream(String.valueOf(tags).split(",")).map(String::strip).filter(t -> !t.isEmpty()).toList();
    }

    private static List<String> special(Connection c, String id) throws SQLException {
        return split(first(c, "SELECT tags AS v FROM player_ranks WHERE uuid = ?", id));
    }

    private static List<String> flags(Connection c, String id, String prefix) throws SQLException {
        List<String> out = new ArrayList<>();
        for (Map<String, Object> r : Reading.rows(c, "SELECT reward AS reward FROM reward_flags WHERE uuid = ? AND reward LIKE ? ORDER BY reward", id, prefix + "%")) {
            out.add(String.valueOf(r.get("reward")).substring(prefix.length()));
        }
        return out;
    }

    private static int most(Connection c) throws SQLException {
        return Players.settings(c, "cosmetics.yml").get("tags") instanceof Map<?, ?> t && t.get("most-at-once") instanceof Number n ? Math.clamp(n.intValue(), 1, 5) : 2;
    }

    /** Tags of the cosmetic maker that everyone has. */
    private static Set<String> free(Connection c) throws SQLException {
        Set<String> out = new LinkedHashSet<>();
        for (Map<String, Object> r : Reading.rows(c, "SELECT id AS id, data AS data FROM studio_cosmetics WHERE kind = 'tag' AND live = 1")) {
            if (String.valueOf(r.get("data")).contains("\"get\":\"free\"")) {
                out.add("made-" + r.get("id"));
            }
        }
        return out;
    }

    /** What shows, as the plugin decides it (Tags.shown): what they chose and still have, or what staff gave if they never chose. */
    static List<String> shown(List<String> chosen, List<String> special, List<String> have, Set<String> free, int most) {
        List<String> from = chosen.isEmpty() ? special.stream().map(s -> SPECIAL + s).toList()
                : chosen.stream().filter(k -> k.startsWith(SPECIAL) ? special.contains(k.substring(SPECIAL.length())) : have.contains(k) || free.contains(k)).toList();
        return from.stream().limit(most).toList();
    }

    // ---- Changing ---------------------------------------------------------------------------

    /** Gives a tag or takes it away. A tag that was given shows at once when there is room for it. */
    static String set(Connection c, JsonObject in, long now) throws SQLException {
        String id = Players.uuid(StudioServer.text(in, "uuid")), name = Players.name(c, id), key = StudioServer.text(in, "key");
        boolean give = StudioServer.text(in, "have").equals("yes");
        String tag = nameOf(c, key);
        List<String> special = special(c, id);
        boolean has = key.startsWith(SPECIAL) ? special.contains(key.substring(SPECIAL.length())) : flags(c, id, OWNED).contains(key);
        if (has == give) {
            throw new Refused(409, name + (give ? " already has " : " does not have ") + tag + ".");
        }
        if (key.startsWith(SPECIAL)) {
            List<String> next = new ArrayList<>(special);
            if (give) {
                next.add(key.substring(SPECIAL.length()));
            } else {
                next.remove(key.substring(SPECIAL.length()));
            }
            String joined = next.isEmpty() ? null : String.join(",", next);
            StudioServer.update(c, "INSERT INTO player_ranks (uuid, name, rank_id, tags, updated) VALUES (?, ?, NULL, ?, ?)"
                    + " ON DUPLICATE KEY UPDATE name = VALUES(name), tags = VALUES(tags), updated = VALUES(updated)", id, name, joined, now);
            StudioServer.update(c, "DELETE FROM player_ranks WHERE uuid = ? AND rank_id IS NULL AND tags IS NULL", id);
            Players.event(c, now, "rank", id, null);
        } else {
            upToDate(c, now);
            if (give) {
                // Given back to who had it by right: that place was theirs all along.
                boolean back = first(c, "SELECT time AS v FROM reward_flags WHERE uuid = ? AND reward = ?", id, TAKEN + key) instanceof Number n && n.longValue() > 0;
                remove(c, id, TAKEN + key);
                add(c, id, OWNED + key, now);
                if (key.startsWith("event-")) {
                    add(c, id, GIVEN + key, back ? 0 : now);
                }
            } else {
                boolean hand = first(c, "SELECT time AS v FROM reward_flags WHERE uuid = ? AND reward = ?", id, GIVEN + key) instanceof Number n && n.longValue() > 0;
                remove(c, id, GIVEN + key);
                remove(c, id, OWNED + key);
                if (key.startsWith("event-")) {
                    add(c, id, TAKEN + key, hand ? 0 : now);
                }
            }
        }
        if (give) {
            List<String> chosen = flags(c, id, SHOWN), shows = shown(chosen, special(c, id), flags(c, id, OWNED), free(c), most(c));
            if (!shows.contains(key) && shows.size() < most(c)) {
                List<String> next = new ArrayList<>(shows);
                next.add(key);
                wear(c, id, next, now);
            }
        }
        Players.event(c, now, "tags", id, give ? "given:" + key : "");
        return name + (give ? " now has " : " no longer has ") + tag;
    }

    /** Which of their tags stand in front of their name. */
    static String show(Connection c, JsonObject in, long now) throws SQLException {
        String id = Players.uuid(StudioServer.text(in, "uuid")), name = Players.name(c, id);
        Set<String> keys = new LinkedHashSet<>();
        for (JsonElement e : in.has("keys") && in.get("keys").isJsonArray() ? in.getAsJsonArray("keys") : new com.google.gson.JsonArray()) {
            keys.add(e.getAsString());
        }
        if (keys.size() > most(c)) {
            throw new Refused(400, "At most " + most(c) + " tags show at once.");
        }
        List<String> special = special(c, id), have = flags(c, id, OWNED);
        Set<String> free = free(c);
        for (String key : keys) {
            if (!(key.startsWith(SPECIAL) ? special.contains(key.substring(SPECIAL.length())) : have.contains(key) || free.contains(key))) {
                throw new Refused(409, name + " does not have that tag.");
            }
        }
        upToDate(c, now);
        wear(c, id, List.copyOf(keys), now);
        Players.event(c, now, "tags", id, "");
        List<String> names = new ArrayList<>();
        for (String key : keys) {
            names.add(key.startsWith("mastery-") ? "a mastery tag" : nameOf(c, key));
        }
        return name + " shows " + (names.isEmpty() ? "no tags" : String.join(" and ", names));
    }

    private static void wear(Connection c, String id, List<String> keys, long now) throws SQLException {
        StudioServer.update(c, "DELETE FROM reward_flags WHERE uuid = ? AND reward LIKE ?", id, SHOWN + "%");
        for (String key : keys.isEmpty() ? List.of(NONE) : keys) {
            add(c, id, SHOWN + key, now);
        }
    }

    private static void add(Connection c, String id, String flag, long time) throws SQLException {
        StudioServer.update(c, "INSERT INTO reward_flags (uuid, reward, time) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE time = VALUES(time)", id, flag, time);
    }

    private static void remove(Connection c, String id, String flag) throws SQLException {
        StudioServer.update(c, "DELETE FROM reward_flags WHERE uuid = ? AND reward = ?", id, flag);
    }

    /** The name of a tag that can be given, or a refusal that says why not. */
    private static String nameOf(Connection c, String key) throws SQLException {
        Object found = null;
        if (key.startsWith(SPECIAL)) {
            Map<?, ?> ranks = Players.settings(c, "ranks.yml");
            if (ranks.isEmpty()) {
                throw new Refused(409, "Your servers have not shared ranks.yml yet. Switch on shared settings first.");
            }
            found = ranks.get("tags") instanceof Map<?, ?> t ? t.get(key.substring(SPECIAL.length())) : null;
        } else if (key.startsWith("event-")) {
            Map<?, ?> cosmetics = Players.settings(c, "cosmetics.yml");
            if (cosmetics.isEmpty()) {
                throw new Refused(409, "Your servers have not shared cosmetics.yml yet. Switch on shared settings first.");
            }
            found = cosmetics.get("tags") instanceof Map<?, ?> t && t.get("earned") instanceof Map<?, ?> e ? e.get(key.substring(6)) : null;
        } else if (key.matches("made-\\d{1,18}")) {
            for (Map<String, Object> r : Reading.rows(c, "SELECT data AS data FROM studio_cosmetics WHERE kind = 'tag' AND live = 1 AND id = ?", key.substring(5))) {
                found = Map.of("name", com.google.gson.JsonParser.parseString(String.valueOf(r.get("data"))).getAsJsonObject().get("name").getAsString());
            }
        } else if (key.startsWith("mastery-")) {
            throw new Refused(400, "Mastery tags come from playing the game: they show the player's level.");
        }
        if (!(found instanceof Map<?, ?> tag)) {
            throw new Refused(404, "That tag is no longer there.");
        }
        return tag.get("name") == null ? key : String.valueOf(tag.get("name"));
    }

    /** An older plugin would take the tag back within minutes, or not notice at all. */
    private static void upToDate(Connection c, long now) throws SQLException {
        for (Map<String, Object> r : Reading.rows(c, "SELECT server AS server, data AS data FROM server_status WHERE updated >= ?", String.valueOf(now - Publishing.ONLINE_WITHIN_MS))) {
            String version = Discord.text(Discord.statusData(r.get("data")), "server.version");
            if (version.isEmpty() || Upkeep.compare(version, NEEDS) < 0) {
                throw new Refused(409, r.get("server") + " runs PHUWMC " + (version.isEmpty() ? "without a known version" : version) + ". This needs " + NEEDS + " on every server, or the tag would be changed back by itself.");
            }
        }
    }
}
