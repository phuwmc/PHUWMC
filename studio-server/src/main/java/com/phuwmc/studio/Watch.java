package com.phuwmc.studio;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.studio.StudioServer.Refused;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What the Studio keeps itself while it runs: public chat (a week), when each player was on (four months), and how
 * many were on (for the busiest hours). Also the planned events, notes about players, and a player's timeline.
 */
final class Watch {

    private static final long DAY = 24 * 3600_000L;
    static final long CHAT_KEPT = 7 * DAY, VISITS_KEPT = 120 * DAY;
    /** Away for less than this is the same visit: changing server, or a restart. */
    static final long SAME_VISIT = 3 * 60_000L;
    private static final long SAMPLE_EVERY = 5 * 60_000L;
    private static long lastVisits, lastTidy;

    private Watch() {
    }

    static void createTables(Statement st) throws SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS studio_chat (event_id BIGINT PRIMARY KEY, time BIGINT NOT NULL, uuid CHAR(36), name VARCHAR(64) NOT NULL,"
                + " body TEXT NOT NULL, in_game TINYINT NOT NULL, INDEX studio_chat_time (time)) DEFAULT CHARSET=utf8mb4");
        st.execute("CREATE TABLE IF NOT EXISTS studio_visits (id BIGINT AUTO_INCREMENT PRIMARY KEY, uuid CHAR(36) NOT NULL, name VARCHAR(64) NOT NULL,"
                + " started BIGINT NOT NULL, last BIGINT NOT NULL, INDEX studio_visits_player (uuid, last), INDEX studio_visits_last (last))");
        st.execute("CREATE TABLE IF NOT EXISTS studio_samples (time BIGINT PRIMARY KEY, players INT NOT NULL)");
        st.execute("CREATE TABLE IF NOT EXISTS studio_notes (id BIGINT AUTO_INCREMENT PRIMARY KEY, uuid CHAR(36) NOT NULL, note TEXT NOT NULL,"
                + " author VARCHAR(64) NOT NULL, time BIGINT NOT NULL, INDEX studio_notes_player (uuid)) DEFAULT CHARSET=utf8mb4");
    }

    // ---- Kept while the Studio runs -----------------------------------------------------------

    static synchronized void tick(Connection c, long now) throws SQLException {
        copyChat(c);
        if (now - lastVisits >= 30_000) {
            lastVisits = now;
            visits(c, now);
        }
        if (now - lastTidy >= 3600_000) {
            lastTidy = now;
            StudioServer.update(c, "DELETE FROM studio_chat WHERE time < ?", now - CHAT_KEPT);
            StudioServer.update(c, "DELETE FROM studio_visits WHERE last < ?", now - VISITS_KEPT);
            StudioServer.update(c, "DELETE FROM studio_samples WHERE time < ?", now - VISITS_KEPT);
        }
    }

    /** The servers clear their events after ten minutes; chat is copied out before that. */
    static synchronized void copyChat(Connection c) throws SQLException {
        List<Object[]> lines = new ArrayList<>();
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT id, time, uuid, data FROM network_events WHERE kind = 'chat-line'"
                + " AND NOT EXISTS (SELECT 1 FROM studio_chat s WHERE s.event_id = network_events.id) ORDER BY id LIMIT 500")) {
            while (rs.next()) {
                try {
                    JsonObject o = JsonParser.parseString(rs.getString(4)).getAsJsonObject();
                    lines.add(new Object[]{rs.getLong(1), rs.getLong(2), rs.getString(3), o.get("name").getAsString(), o.get("text").getAsString(),
                            o.get("game").getAsBoolean() ? 1 : 0});
                } catch (RuntimeException e) {
                    // a line that can't be read is left out
                }
            }
        }
        for (Object[] l : lines) {
            StudioServer.update(c, "INSERT IGNORE INTO studio_chat (event_id, time, uuid, name, body, in_game) VALUES (?, ?, ?, ?, ?, ?)", l);
        }
    }

    private static void visits(Connection c, long now) throws SQLException {
        Map<String, String> on = new LinkedHashMap<>();
        try (PreparedStatement st = c.prepareStatement("SELECT data FROM server_status WHERE updated >= ?")) {
            st.setLong(1, now - Publishing.ONLINE_WITHIN_MS);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    try {
                        JsonObject o = JsonParser.parseString(rs.getString(1)).getAsJsonObject();
                        JsonObject ids = o.get("ids").getAsJsonObject();
                        for (JsonElement name : o.getAsJsonArray("players")) {
                            on.put(ids.get(name.getAsString()).getAsString(), name.getAsString());
                        }
                    } catch (RuntimeException e) {
                        // a status that can't be read counts as nobody
                    }
                }
            }
        }
        for (Map.Entry<String, String> p : on.entrySet()) {
            if (StudioServer.update(c, "UPDATE studio_visits SET last = ?, name = ? WHERE uuid = ? AND last >= ? ORDER BY last DESC LIMIT 1",
                    now, p.getValue(), p.getKey(), now - SAME_VISIT) == 0) {
                StudioServer.update(c, "INSERT INTO studio_visits (uuid, name, started, last) VALUES (?, ?, ?, ?)", p.getKey(), p.getValue(), now, now);
            }
        }
        long slot = now - now % SAMPLE_EVERY;
        StudioServer.update(c, "INSERT INTO studio_samples (time, players) VALUES (?, ?) ON DUPLICATE KEY UPDATE players = GREATEST(players, VALUES(players))", slot, on.size());
    }

    // ---- Chat ---------------------------------------------------------------------------------

    static List<Map<String, Object>> chat(Connection c, long after) throws SQLException {
        return Reading.rows(c, "SELECT * FROM (SELECT event_id AS id, time AS time, uuid AS uuid, name AS name, body AS body, in_game AS inGame"
                + " FROM studio_chat WHERE event_id > ? ORDER BY event_id DESC LIMIT 200) x ORDER BY id", after);
    }

    static String say(Connection c, JsonObject in, long now) throws SQLException {
        String body = StudioServer.text(in, "body").replaceAll("\\s+", " ").strip();
        if (body.isEmpty() || body.length() > 256) {
            throw new Refused(400, "Write a message of up to 256 characters.");
        }
        Upkeep.event(c, now, "*", "studio-chat", body);
        try (PreparedStatement st = c.prepareStatement("INSERT INTO studio_chat (event_id, time, uuid, name, body, in_game)"
                + " SELECT MAX(id), ?, NULL, 'Studio', ?, 0 FROM network_events WHERE origin = ?")) {
            st.setLong(1, now);
            st.setString(2, body);
            st.setString(3, StudioServer.ORIGIN);
            st.executeUpdate();
        }
        return body;
    }

    // ---- Events -------------------------------------------------------------------------------

    private static JsonArray plan(Connection c, boolean lock) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT value FROM network_flags WHERE name = 'boosts'" + (lock ? " FOR UPDATE" : ""))) {
            return rs.next() && rs.getString(1) != null ? JsonParser.parseString(rs.getString(1)).getAsJsonArray() : new JsonArray();
        } catch (RuntimeException e) {
            return new JsonArray();
        }
    }

    static List<Map<String, Object>> events(Connection c) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        for (JsonElement e : plan(c, false)) {
            out.add(row(e.getAsJsonObject()));
        }
        return out;
    }

    private static Map<String, Object> row(JsonObject o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", o.get("id").getAsString());
        m.put("name", o.get("name").getAsString());
        m.put("coins", o.get("coins").getAsDouble());
        m.put("xp", o.get("xp").getAsDouble());
        m.put("from", o.get("from").getAsLong());
        m.put("to", o.get("to").getAsLong());
        m.put("repeatDays", o.get("repeatDays").getAsInt());
        return m;
    }

    private static void save(Connection c, List<Map<String, Object>> plan, long now) throws SQLException {
        StudioServer.update(c, "INSERT INTO network_flags (name, value, updated) VALUES ('boosts', ?, ?) ON DUPLICATE KEY UPDATE value = VALUES(value), updated = VALUES(updated)",
                new Gson().toJson(plan), now);
        Upkeep.event(c, now, "*", "boosts", "");
    }

    static String addEvent(Connection c, JsonObject in, long now) throws SQLException {
        String name = StudioServer.text(in, "name").replaceAll("\\s+", " ").strip();
        long coins = StudioServer.number(in, "coins"), xp = StudioServer.number(in, "xp"), from = StudioServer.number(in, "from"), to = StudioServer.number(in, "to"),
                repeat = StudioServer.number(in, "repeatDays");
        if (name.isEmpty() || name.length() > 100) {
            throw new Refused(400, "Give the event a name of up to 100 characters.");
        }
        // Tenths, so 1.5 times is 15.
        if (coins < 10 || coins > 100 || xp < 10 || xp > 100 || coins == 10 && xp == 10) {
            throw new Refused(400, "Choose more coins, more XP or both, up to ten times.");
        }
        if (to <= from || to <= now || from > now + 366 * DAY || to - from > 31 * DAY) {
            throw new Refused(400, "It must end after it starts, and last a month at most.");
        }
        if (repeat != 0 && repeat != 1 && repeat != 7 || repeat != 0 && to - from >= repeat * DAY) {
            throw new Refused(400, "It lasts longer than the time until it comes back.");
        }
        List<Map<String, Object>> plan = new ArrayList<>();
        for (JsonElement e : plan(c, true)) {
            Map<String, Object> old = row(e.getAsJsonObject());
            // One that has been over for a day is cleared away.
            if ((int) old.get("repeatDays") != 0 || (long) old.get("to") > now - DAY) {
                plan.add(old);
            }
        }
        if (plan.size() >= 50) {
            throw new Refused(400, "There are 50 events planned already.");
        }
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("id", UUID.randomUUID().toString().substring(0, 8));
        event.put("name", name);
        event.put("coins", coins / 10.0);
        event.put("xp", xp / 10.0);
        event.put("from", from);
        event.put("to", to);
        event.put("repeatDays", repeat);
        plan.add(event);
        save(c, plan, now);
        return name.replaceAll("<[^<>]*>", "");
    }

    static String cancelEvent(Connection c, JsonObject in, long now) throws SQLException {
        String id = StudioServer.text(in, "id"), name = null;
        List<Map<String, Object>> plan = new ArrayList<>();
        for (JsonElement e : plan(c, true)) {
            Map<String, Object> old = row(e.getAsJsonObject());
            if (old.get("id").equals(id)) {
                name = String.valueOf(old.get("name"));
            } else {
                plan.add(old);
            }
        }
        if (name == null) {
            throw new Refused(404, "That event is no longer planned.");
        }
        save(c, plan, now);
        return name.replaceAll("<[^<>]*>", "");
    }

    // ---- One player ---------------------------------------------------------------------------

    /** Everything about a player in one list, newest first. */
    static Map<String, Object> timeline(Connection c, String uuid) throws SQLException {
        String id = Players.uuid(uuid);
        List<Map<String, Object>> all = new ArrayList<>();
        all.addAll(Reading.rows(c, "SELECT 'visit' AS kind, started AS time, last AS until, NULL AS what, NULL AS detail, NULL AS amount FROM studio_visits WHERE uuid = ? ORDER BY last DESC LIMIT 100", id));
        all.addAll(Reading.rows(c, "SELECT 'punishment' AS kind, created AS time, ended AS until, type AS what, CONCAT(reason, ' (', actor_name, ')') AS detail, NULL AS amount FROM punishments WHERE uuid = ? ORDER BY created DESC LIMIT 100", id));
        all.addAll(Reading.rows(c, "SELECT 'coins' AS kind, time AS time, NULL AS until, kind AS what, note AS detail, CASE WHEN from_uuid = ? THEN -amount ELSE amount END AS amount FROM coin_log"
                + " WHERE (from_uuid = ? OR to_uuid = ?) ORDER BY id DESC LIMIT 150", id, id, id));
        all.addAll(Reading.rows(c, "SELECT 'game' AS kind, m.started AS time, m.ended AS until, m.game AS what, m.arena AS detail, SUM(r.coins) AS amount FROM minigame_rewards r"
                + " JOIN minigame_matches m ON m.id = r.match_id WHERE r.uuid = ? GROUP BY m.id, m.started, m.ended, m.game, m.arena ORDER BY m.id DESC LIMIT 100", id));
        all.addAll(Reading.rows(c, "SELECT 'reported' AS kind, created AS time, handled_at AS until, reporter_name AS what, reason AS detail, NULL AS amount FROM reports WHERE target = ? ORDER BY id DESC LIMIT 50", id));
        all.addAll(Reading.rows(c, "SELECT 'reports' AS kind, created AS time, handled_at AS until, target_name AS what, reason AS detail, NULL AS amount FROM reports WHERE reporter = ? ORDER BY id DESC LIMIT 50", id));
        all.addAll(Reading.rows(c, "SELECT 'first' AS kind, time AS time, NULL AS until, NULL AS what, NULL AS detail, NULL AS amount FROM reward_flags WHERE uuid = ? AND reward = 'first-join'", id));
        all.sort((a, b) -> Long.compare(((Number) b.get("time")).longValue(), ((Number) a.get("time")).longValue()));
        return Map.of("entries", all.subList(0, Math.min(300, all.size())), "notes",
                Reading.rows(c, "SELECT id AS id, note AS note, author AS author, time AS time FROM studio_notes WHERE uuid = ? ORDER BY id DESC", id));
    }

    static String addNote(Connection c, JsonObject in, long now) throws SQLException {
        String id = Players.uuid(StudioServer.text(in, "uuid")), name = Players.name(c, id), note = StudioServer.text(in, "note").strip();
        if (note.isEmpty() || note.length() > 1000) {
            throw new Refused(400, "Write a note of up to 1,000 characters.");
        }
        StudioServer.update(c, "INSERT INTO studio_notes (uuid, note, author, time) VALUES (?, ?, 'Studio', ?)", id, note, now);
        return name + ": note added";
    }

    static String deleteNote(Connection c, JsonObject in, long now) throws SQLException {
        if (StudioServer.update(c, "DELETE FROM studio_notes WHERE id = ?", StudioServer.number(in, "id")) != 1) {
            throw new Refused(404, "That note is already gone.");
        }
        return "Note deleted";
    }

    /** XP, or a cosmetic. A server does it: the one the player is on, or else the lobby or any that is on. */
    static String gift(Connection c, JsonObject in, long now) throws SQLException {
        String id = Players.uuid(StudioServer.text(in, "uuid")), name = Players.name(c, id), what = StudioServer.text(in, "what"), value = StudioServer.text(in, "value");
        if (!(what.equals("xp") && value.matches("-?\\d{1,9}") || what.equals("cosmetic") && value.matches("[a-z]{1,10}:[A-Za-z0-9_-]{1,64}"))) {
            throw new Refused(400, "That can't be given.");
        }
        String server = Players.online(c, now).get(name.toLowerCase(java.util.Locale.ROOT));
        if (server == null) {
            List<Map<String, Object>> on = Reading.rows(c, "SELECT server AS server FROM server_status WHERE updated >= ? ORDER BY updated DESC LIMIT 1", now - Publishing.ONLINE_WITHIN_MS);
            if (on.isEmpty()) {
                throw new Refused(409, "No server is online to do that.");
            }
            server = String.valueOf(on.get(0).get("server"));
        }
        StudioServer.update(c, "INSERT INTO network_events (time, origin, target, kind, uuid, data) VALUES (?, ?, ?, 'studio-do', ?, ?)",
                now, StudioServer.ORIGIN, server, id, StudioServer.number(in, "ask") + ":" + what + ":" + value);
        return name + ": " + (what.equals("xp") ? value + " XP" : "cosmetic " + value);
    }

    // ---- Analytics ----------------------------------------------------------------------------

    /** offset: the visitor's time zone, in minutes ahead of UTC, so days and hours are theirs. */
    static Map<String, Object> analytics(Connection c, long now, String offset) throws SQLException {
        if (!offset.matches("-?\\d{1,3}")) {
            throw new Refused(400, "That is not a time zone.");
        }
        long shift = Long.parseLong(offset) * 60_000L;
        long today = Math.floorDiv(now + shift, DAY), first = (today - 29) * DAY - shift;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("today", today);
        out.put("days", Reading.rows(c, "SELECT FLOOR((last + ?) / " + DAY + ") AS day, COUNT(DISTINCT uuid) AS players, SUM(last - started) AS ms FROM studio_visits WHERE last >= ? GROUP BY day ORDER BY day", shift, first));
        out.put("newPlayers", Reading.rows(c, "SELECT FLOOR((time + ?) / " + DAY + ") AS day, COUNT(*) AS players FROM reward_flags WHERE reward = 'first-join' AND time >= ? GROUP BY day ORDER BY day", shift, first));
        out.put("hours", Reading.rows(c, "SELECT MOD(FLOOR((time + ?) / 3600000), 24) AS hour, AVG(players) AS players, MAX(players) AS most FROM studio_samples WHERE time >= ? GROUP BY hour ORDER BY hour", shift, now - 14 * DAY));
        out.put("games", Reading.rows(c, "SELECT game AS game, COUNT(*) AS matches, AVG(players) AS players FROM minigame_matches WHERE started >= ? GROUP BY game ORDER BY matches DESC", first));
        // Of the players who were new between a month and a week ago: who has been on a day or more after their first time.
        out.put("back", Reading.rows(c, "SELECT COUNT(*) AS fresh, COALESCE(SUM(CASE WHEN p.last_seen > f.time + " + DAY + " THEN 1 ELSE 0 END), 0) AS came FROM reward_flags f"
                + " JOIN players p ON p.uuid = f.uuid WHERE f.reward = 'first-join' AND f.time >= ? AND f.time < ?", now - 30 * DAY, now - 7 * DAY).get(0));
        List<Map<String, Object>> since = Reading.rows(c, "SELECT MIN(time) AS time FROM studio_samples");
        out.put("since", since.get(0).get("time"));
        return out;
    }
}
