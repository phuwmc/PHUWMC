package com.phuwmc.studio;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.studio.StudioServer.Refused;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What the Economy and Minigames pages show, and the few things that can be asked of a Nano Games session. */
final class Reading {

    private static final long DAY = 24 * 3600_000L;
    /** The coin log is only indexed by player, so a week is looked for in this many of its newest lines. */
    static final int LOG_LINES = 100_000;
    static final Set<String> ACTIONS = Set.of("start", "skip", "restart-game", "restart", "stop");

    private Reading() {
    }

    // ---- Economy ----------------------------------------------------------------------------

    static Map<String, Object> economy(Connection c, long now) throws SQLException {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totals", rows(c, "SELECT COALESCE(SUM(coins), 0) AS coins, COUNT(*) AS players, COALESCE(MAX(coins), 0) AS most FROM balances WHERE coins > 0").get(0));
        out.put("richest", rows(c, "SELECT b.uuid AS uuid, COALESCE(p.name, 'Unknown') AS name, b.coins AS coins FROM balances b"
                + " LEFT JOIN players p ON p.uuid = b.uuid WHERE b.coins > 0 ORDER BY b.coins DESC LIMIT 10"));
        // Only one side filled in = coins that were made or went away. "set" writes the new balance, not a change, so it is not counted.
        out.put("week", rows(c, "SELECT * FROM (SELECT kind AS kind, COUNT(*) AS times, COALESCE(SUM(CASE WHEN from_uuid IS NULL THEN amount END), 0) AS made,"
                + " COALESCE(SUM(CASE WHEN to_uuid IS NULL THEN amount END), 0) AS gone,"
                + " COALESCE(SUM(CASE WHEN from_uuid IS NOT NULL AND to_uuid IS NOT NULL THEN amount END), 0) AS moved"
                + " FROM (SELECT * FROM coin_log ORDER BY id DESC LIMIT " + LOG_LINES + ") l WHERE time >= ? AND kind <> 'set' GROUP BY kind) w ORDER BY made + gone + moved DESC", now - 7 * DAY));
        List<Map<String, Object>> edge = rows(c, "SELECT time AS time FROM coin_log ORDER BY id DESC LIMIT 1 OFFSET " + (LOG_LINES - 1));
        out.put("weekCut", !edge.isEmpty() && ((Number) edge.get(0).get("time")).longValue() > now - 7 * DAY);
        out.put("latest", rows(c, "SELECT l.id AS id, l.time AS time, l.kind AS kind, l.amount AS amount, l.actor AS actor, l.note AS note,"
                + " l.from_uuid AS fromId, l.to_uuid AS toId, f.name AS fromName, t.name AS toName FROM coin_log l"
                + " LEFT JOIN players f ON f.uuid = l.from_uuid LEFT JOIN players t ON t.uuid = l.to_uuid ORDER BY l.id DESC LIMIT 40"));
        return out;
    }

    // ---- Minigames --------------------------------------------------------------------------

    static Map<String, Object> games(Connection c, long now) throws SQLException {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("played", rows(c, "SELECT game AS game, COUNT(*) AS matches, AVG(players) AS players, MAX(started) AS last,"
                + " SUM(CASE WHEN started >= ? THEN 1 ELSE 0 END) AS week FROM minigame_matches GROUP BY game", now - 7 * DAY));
        out.put("matches", rows(c, "SELECT m.id AS id, m.game AS game, m.arena AS arena, m.started AS started, m.ended AS ended, m.players AS players,"
                + " m.winner AS winner, p.name AS winnerName FROM minigame_matches m LEFT JOIN players p ON p.uuid = m.winner ORDER BY m.id DESC LIMIT 25"));
        return out;
    }

    /** The server that runs the sessions, by its own word (party.runs in its status), when it is online. */
    static String gameServer(Connection c, long now) throws SQLException {
        try (PreparedStatement st = c.prepareStatement("SELECT server, data FROM server_status WHERE updated >= ?")) {
            st.setLong(1, now - Publishing.ONLINE_WITHIN_MS);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    if (runsGames(rs.getString(2))) {
                        return rs.getString(1);
                    }
                }
            }
        }
        return null;
    }

    static boolean runsGames(String status) {
        try {
            JsonObject data = JsonParser.parseString(status).getAsJsonObject().get("data").getAsJsonObject();
            return data.has("party.runs") && data.get("party.runs").getAsString().equals("true");
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Asks the game server to do one of ACTIONS. What came of it is read with answer(). */
    static String control(Connection c, JsonObject in, long now) throws SQLException {
        String action = StudioServer.text(in, "action");
        if (!ACTIONS.contains(action)) {
            throw new Refused(400, "That can't be asked of a session.");
        }
        String server = gameServer(c, now);
        if (server == null) {
            throw new Refused(409, "The game server is not online, or its PHUWMC is older than 3.75.0.");
        }
        // The page picks the number it asks for the answer with.
        long ask = StudioServer.number(in, "ask");
        StudioServer.update(c, "INSERT INTO network_events (time, origin, target, kind, uuid, data) VALUES (?, ?, ?, 'session', NULL, ?)",
                now, StudioServer.ORIGIN, server, ask + ":" + action);
        return "Asked " + server + ": " + action;
    }

    static Map<String, Object> answer(Connection c, String ask) throws SQLException {
        if (!ask.matches("[0-9]{1,18}")) {
            throw new Refused(400, "That is not a request.");
        }
        List<Map<String, Object>> found = rows(c, "SELECT data AS data FROM network_events WHERE kind IN ('session-done', 'plugin-shelf-done', 'studio-did') AND data LIKE ? ORDER BY id DESC LIMIT 1", ask + ":%");
        if (found.isEmpty()) {
            return Map.of("answered", false);
        }
        String[] parts = String.valueOf(found.get(0).get("data")).split(":", 3);
        return Map.of("answered", true, "done", parts.length > 1 && parts[1].equals("yes"), "text", parts.length > 2 ? parts[2] : "");
    }

    static List<Map<String, Object>> rows(Connection c, String sql, Object... values) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (PreparedStatement st = c.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                st.setObject(i + 1, values[i]);
            }
            try (ResultSet rs = st.executeQuery()) {
                ResultSetMetaData meta = rs.getMetaData();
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
