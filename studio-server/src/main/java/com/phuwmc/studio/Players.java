package com.phuwmc.studio;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.studio.StudioServer.Refused;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Players, from the tables the servers share. A change is made the way a server makes it (the same rows, the same
 * network event), so every server treats it as a change made on another server: a ban removes the player at once,
 * a rank shows within a second. Coins only ever change by one database statement, never by writing back a number
 * that was read earlier, so a reward paid at the same moment is not lost.
 */
final class Players {

    static final String ACTOR = "Studio";
    static final Set<String> LASTING = Set.of("ban", "mute", "freeze");
    static final Set<String> TYPES = Set.of("ban", "mute", "freeze", "warn", "kick");
    /** Ten years, in minutes: longer than that is a typing mistake; leave the length out for a permanent one. */
    static final long MAX_MINUTES = 10L * 365 * 24 * 60;

    private Players() {
    }

    // ---- Reading ----------------------------------------------------------------------------

    /** Players whose name starts with (then contains) the text; without text, who was on most recently. */
    static List<Map<String, Object>> search(Connection c, String query, long now) throws SQLException {
        String q = query.strip().toLowerCase(Locale.ROOT);
        String like = q.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        Map<String, String> online = online(c, now);
        List<Map<String, Object>> out = new ArrayList<>();
        try (PreparedStatement st = c.prepareStatement("SELECT p.uuid, p.name, p.last_seen, r.rank_id FROM players p"
                + " LEFT JOIN player_ranks r ON r.uuid = p.uuid WHERE p.name_lower LIKE ? ESCAPE '!' OR p.uuid = ?"
                + " ORDER BY CASE WHEN p.name_lower LIKE ? ESCAPE '!' THEN 0 ELSE 1 END, p.last_seen DESC LIMIT 50")) {
            st.setString(1, "%" + like + "%");
            st.setString(2, q);
            st.setString(3, like + "%");
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("uuid", rs.getString(1));
                    row.put("name", rs.getString(2));
                    row.put("lastSeen", rs.getLong(3));
                    row.put("rank", rs.getString(4));
                    row.put("server", online.get(rs.getString(2).toLowerCase(Locale.ROOT)));
                    out.add(row);
                }
            }
        }
        return out;
    }

    static Map<String, Object> profile(Connection c, String uuid, long now) throws SQLException {
        String id = uuid(uuid);
        String name = name(c, id);
        Map<String, Object> out = one(c, "SELECT uuid, name, last_seen AS lastSeen FROM players WHERE uuid = ?", id);
        out.put("server", online(c, now).get(name.toLowerCase(Locale.ROOT)));
        out.put("rank", value(c, "SELECT rank_id FROM player_ranks WHERE uuid = ?", id));
        out.put("coins", value(c, "SELECT coins FROM balances WHERE uuid = ?", id));
        out.put("levels", one(c, "SELECT xp, level FROM levels WHERE uuid = ?", id));
        out.put("playtime", one(c, "SELECT total_ms AS total, afk_ms AS afk FROM playtime WHERE uuid = ?", id));
        out.put("verifiedAt", value(c, "SELECT verified_at FROM verification WHERE uuid = ?", id));
        out.put("punishments", rows(c, "SELECT id, type, reason, actor_name AS actor, created, expires, ended, ended_by AS endedBy,"
                + " end_note AS endNote FROM punishments WHERE uuid = ? ORDER BY created DESC, id DESC LIMIT 100", id));
        out.put("coinLog", rows(c, "SELECT time, kind, amount, actor, note, CASE WHEN from_uuid = ? THEN 1 ELSE 0 END AS spent"
                + " FROM coin_log WHERE from_uuid = ? OR to_uuid = ? ORDER BY id DESC LIMIT 50", id, id, id));
        out.put("games", rows(c, "SELECT game, played, wins, losses, kills, deaths, play_ms AS playMs FROM minigame_stats"
                + " WHERE uuid = ? AND played > 0 ORDER BY played DESC", id));
        return out;
    }

    /** Who is on which server, by name in small letters, from servers that are online now. */
    static Map<String, String> online(Connection c, long now) throws SQLException {
        Map<String, String> out = new LinkedHashMap<>();
        try (PreparedStatement st = c.prepareStatement("SELECT server, data FROM server_status WHERE updated >= ?")) {
            st.setLong(1, now - Publishing.ONLINE_WITHIN_MS);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    try {
                        for (var name : JsonParser.parseString(rs.getString(2)).getAsJsonObject().getAsJsonArray("players")) {
                            out.put(name.getAsString().toLowerCase(Locale.ROOT), rs.getString(1));
                        }
                    } catch (RuntimeException e) {
                        // a status that can't be read counts as nobody
                    }
                }
            }
        }
        return out;
    }

    /** Everything the Moderation page shows: what is active, what players reported, and what staff did lately. */
    static Map<String, Object> moderation(Connection c, long now) throws SQLException {
        String columns = "SELECT id, uuid, name, type, reason, actor_name AS actor, created, expires, ended, ended_by AS endedBy, end_note AS endNote FROM punishments";
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("active", rows(c, columns + " WHERE type IN ('ban', 'mute', 'freeze') AND ended IS NULL AND (expires IS NULL OR expires > ?)"
                + " ORDER BY created DESC LIMIT 500", String.valueOf(now)));
        out.put("recent", rows(c, columns + " ORDER BY created DESC, id DESC LIMIT 100"));
        String report = "SELECT id, reporter, reporter_name AS reporterName, target, target_name AS targetName, reason, created,"
                + " handled_by AS handledBy, handled_at AS handledAt FROM reports";
        out.put("reports", rows(c, report + " WHERE handled_at IS NULL ORDER BY created DESC, id DESC LIMIT 500"));
        out.put("handled", rows(c, report + " WHERE handled_at IS NOT NULL ORDER BY handled_at DESC LIMIT 30"));
        return out;
    }

    // ---- Changing ---------------------------------------------------------------------------

    /** Gives a rank; an empty rank is the default one. */
    static String rank(Connection c, JsonObject in, long now) throws SQLException {
        String id = uuid(StudioServer.text(in, "uuid"));
        String name = name(c, id);
        String rank = StudioServer.text(in, "rank");
        if (!rank.isEmpty() && !(settings(c, "ranks.yml").get("ranks") instanceof Map<?, ?> ranks && ranks.containsKey(rank))) {
            throw new Refused(400, "There is no rank called " + rank + ".");
        }
        String before = value(c, "SELECT rank_id FROM player_ranks WHERE uuid = ?", id) instanceof String s ? s : "";
        if (before.equals(rank)) {
            throw new Refused(400, name + " already has that rank.");
        }
        setRank(c, id, name, rank, now);
        return name + ": " + (before.isEmpty() ? "default" : before) + " to " + (rank.isEmpty() ? "default" : rank);
    }

    /** Stores a rank and tells the servers; an empty one is the default rank. Tags stay. */
    static void setRank(Connection c, String id, String name, String rank, long now) throws SQLException {
        StudioServer.update(c, "INSERT INTO player_ranks (uuid, name, rank_id, tags, updated) VALUES (?, ?, ?, NULL, ?)"
                + " ON DUPLICATE KEY UPDATE name = VALUES(name), rank_id = VALUES(rank_id), updated = VALUES(updated)",
                id, name, rank.isEmpty() ? null : rank, now);
        StudioServer.update(c, "DELETE FROM player_ranks WHERE uuid = ? AND rank_id IS NULL AND tags IS NULL", id);
        event(c, now, "rank", id, null);
    }

    /** Adds coins, or takes them with a minus. */
    static String coins(Connection c, JsonObject in, long now) throws SQLException {
        String id = uuid(StudioServer.text(in, "uuid"));
        String name = name(c, id);
        long amount = StudioServer.number(in, "amount");
        String note = reason(in);
        if (amount == 0 || Math.abs(amount) > 1_000_000_000_000L) {
            throw new Refused(400, "Type how many coins to add, or a minus and how many to take.");
        }
        if (amount > 0) {
            long max = settings(c, "economy.yml").get("max-balance") instanceof Number n ? n.longValue() : 1_000_000_000_000L;
            StudioServer.update(c, "INSERT IGNORE INTO balances (uuid, coins) VALUES (?, 0)", id);
            if (StudioServer.update(c, "UPDATE balances SET coins = coins + ? WHERE uuid = ? AND coins <= ? - ?", amount, id, max, amount) != 1) {
                throw new Refused(400, "That would take " + name + " over the most coins a player can have.");
            }
        } else if (StudioServer.update(c, "UPDATE balances SET coins = coins - ? WHERE uuid = ? AND coins >= ?", -amount, id, -amount) != 1) {
            throw new Refused(400, name + " does not have that many coins.");
        }
        StudioServer.update(c, "INSERT INTO coin_log (time, kind, from_uuid, to_uuid, amount, actor, note) VALUES (?, ?, ?, ?, ?, ?, ?)",
                now, amount > 0 ? "give" : "take", amount > 0 ? null : id, amount > 0 ? id : null, Math.abs(amount), ACTOR, note);
        event(c, now, "coins", id, null);
        return name + ": " + (amount > 0 ? "+" : "") + amount + " coins" + (note.isEmpty() ? "" : " (" + note + ")");
    }

    static String punish(Connection c, JsonObject in, long now) throws SQLException {
        String id = uuid(StudioServer.text(in, "uuid"));
        String name = name(c, id);
        String type = StudioServer.text(in, "type");
        String reason = reason(in);
        if (!TYPES.contains(type)) {
            throw new Refused(400, "That punishment does not exist.");
        }
        if (reason.isEmpty()) {
            throw new Refused(400, "Give a reason. The player sees it.");
        }
        boolean online = online(c, now).containsKey(name.toLowerCase(Locale.ROOT));
        if (type.equals("kick") && !online) {
            throw new Refused(400, name + " is not online.");
        }
        Long expires = null;
        if (LASTING.contains(type) && in.has("minutes")) {
            long minutes = StudioServer.number(in, "minutes");
            if (minutes < 1 || minutes > MAX_MINUTES) {
                throw new Refused(400, "The length must be between a minute and ten years.");
            }
            expires = now + minutes * 60_000L;
        }
        if (LASTING.contains(type)) {
            // At most one of each kind at a time, as on the servers.
            end(c, id, type, "replaced", now);
        }
        long entry;
        try (PreparedStatement st = c.prepareStatement("INSERT INTO punishments (uuid, name, type, reason, actor_uuid, actor_name, created, expires, via)"
                + " VALUES (?, ?, ?, ?, NULL, ?, ?, ?, 'studio')", Statement.RETURN_GENERATED_KEYS)) {
            st.setString(1, id);
            st.setString(2, name);
            st.setString(3, type);
            st.setString(4, reason);
            st.setString(5, ACTOR);
            st.setLong(6, now);
            st.setObject(7, expires);
            st.executeUpdate();
            try (ResultSet keys = st.getGeneratedKeys()) {
                keys.next();
                entry = keys.getLong(1);
            }
        }
        if (type.equals("warn") && !online) {
            // Shown when they next join.
            StudioServer.update(c, "REPLACE INTO pending_actions (uuid, action, data, created) VALUES (?, ?, ?, ?)", id, "warn:" + entry, ACTOR + "\n" + reason, now);
        }
        event(c, now, "moderation", id, "apply:" + type.toUpperCase(Locale.ROOT));
        return name + ": " + type + (LASTING.contains(type) ? expires == null ? ", permanent" : ", " + StudioServer.number(in, "minutes") + " minutes" : "") + " (" + reason + ")";
    }

    static String lift(Connection c, JsonObject in, long now) throws SQLException {
        String id = uuid(StudioServer.text(in, "uuid"));
        String name = name(c, id);
        String type = StudioServer.text(in, "type");
        if (!LASTING.contains(type)) {
            throw new Refused(400, "Only a ban, a mute or a freeze can be lifted.");
        }
        if (end(c, id, type, "lifted", now) == 0) {
            throw new Refused(409, name + " has no active " + type + ".");
        }
        event(c, now, "moderation", id, "lift:" + type.toUpperCase(Locale.ROOT));
        return name + ": " + type + " lifted";
    }

    static String handleReport(Connection c, JsonObject in, long now) throws SQLException {
        long id = StudioServer.number(in, "id");
        if (StudioServer.update(c, "UPDATE reports SET handled_by = ?, handled_at = ? WHERE id = ? AND handled_at IS NULL", ACTOR, now, id) != 1) {
            throw new Refused(409, "Someone already handled that report.");
        }
        return "Report " + id;
    }

    private static int end(Connection c, String id, String type, String note, long now) throws SQLException {
        return StudioServer.update(c, "UPDATE punishments SET ended = ?, ended_by = ?, end_note = ? WHERE uuid = ? AND type = ? AND ended IS NULL"
                + " AND (expires IS NULL OR expires > ?)", now, ACTOR, note, id, type, now);
    }

    // ---- Small helpers ----------------------------------------------------------------------

    private static void event(Connection c, long now, String kind, String uuid, String data) throws SQLException {
        StudioServer.update(c, "INSERT INTO network_events (time, origin, target, kind, uuid, data) VALUES (?, ?, '*', ?, ?, ?)",
                now, StudioServer.ORIGIN, kind, uuid, data);
    }

    static String uuid(String text) {
        try {
            return UUID.fromString(text).toString();
        } catch (IllegalArgumentException e) {
            throw new Refused(400, "That is not a player.");
        }
    }

    static String name(Connection c, String id) throws SQLException {
        if (value(c, "SELECT name FROM players WHERE uuid = ?", id) instanceof String s) {
            return s;
        }
        throw new Refused(404, "That player has never been on the network.");
    }

    private static String reason(JsonObject in) {
        String reason = in.has("reason") ? StudioServer.text(in, "reason").strip().replaceAll("\\s+", " ") : "";
        if (reason.length() > 200) {
            throw new Refused(400, "Keep the reason under 200 characters.");
        }
        return reason;
    }

    /** A shared settings file as the network has it; empty when it is not shared or can't be read. */
    static Map<?, ?> settings(Connection c, String path) throws SQLException {
        try (PreparedStatement st = c.prepareStatement("SELECT content FROM shared_files WHERE path = ?")) {
            st.setString(1, path);
            try (ResultSet rs = st.executeQuery()) {
                if (rs.next()) {
                    Object root = new Yaml(new SafeConstructor(new LoaderOptions())).load(new String(rs.getBytes(1), StandardCharsets.UTF_8));
                    return root instanceof Map<?, ?> m ? m : Map.of();
                }
            } catch (RuntimeException e) {
                return Map.of();
            }
        }
        return Map.of();
    }

    private static Object value(Connection c, String sql, String id) throws SQLException {
        try (PreparedStatement st = c.prepareStatement(sql)) {
            st.setString(1, id);
            try (ResultSet rs = st.executeQuery()) {
                return rs.next() ? rs.getObject(1) : null;
            }
        }
    }

    private static Map<String, Object> one(Connection c, String sql, String id) throws SQLException {
        List<Map<String, Object>> rows = rows(c, sql, id);
        return rows.isEmpty() ? new LinkedHashMap<>() : rows.get(0);
    }

    private static List<Map<String, Object>> rows(Connection c, String sql, String... values) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (PreparedStatement st = c.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                st.setString(i + 1, values[i]);
            }
            try (ResultSet rs = st.executeQuery()) {
                var meta = rs.getMetaData();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (int i = 1; i <= meta.getColumnCount(); i++) {
                        row.put(meta.getColumnLabel(i), rs.getObject(i));
                    }
                    out.add(row);
                }
            }
        }
        return out;
    }
}
