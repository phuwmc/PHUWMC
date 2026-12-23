package com.phuwmc.studio;

import com.google.gson.JsonObject;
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

/**
 * Announcements written in the Studio: sent now, at a set time, or again and again. The Studio keeps the times and
 * hands an announcement to the servers when it is due (network event "announce"); each server shows it to its
 * players and answers how many that were ("announced").
 */
final class Broadcasts {

    static final int MAX_LENGTH = 2000;
    static final long YEAR_MINUTES = 366L * 24 * 60;
    /** An announcement this late (the Studio was off) is skipped: "starts in 5 minutes" must not arrive an hour later. */
    static final long TOO_LATE_MS = 10 * 60_000L;

    private Broadcasts() {
    }

    static void createTables(Statement st) throws SQLException {
        // next_at is empty once there is nothing left to send.
        st.execute("CREATE TABLE IF NOT EXISTS studio_broadcasts (id BIGINT AUTO_INCREMENT PRIMARY KEY, body TEXT NOT NULL,"
                + " target VARCHAR(64) NOT NULL, in_games TINYINT NOT NULL, next_at BIGINT, every_minutes BIGINT NOT NULL,"
                + " state VARCHAR(16) NOT NULL, created BIGINT NOT NULL, last_sent BIGINT) DEFAULT CHARSET=utf8mb4");
        st.execute("CREATE TABLE IF NOT EXISTS studio_broadcast_sends (event_id BIGINT PRIMARY KEY, broadcast_id BIGINT NOT NULL,"
                + " server VARCHAR(64) NOT NULL, players INT NOT NULL, time BIGINT NOT NULL)");
    }

    /** The first time after now in steps from the time it was due; 0 when it is not repeated. */
    static long next(long due, long everyMinutes, long now) {
        if (everyMinutes <= 0) {
            return 0;
        }
        long step = everyMinutes * 60_000L;
        return due > now ? due : due + ((now - due) / step + 1) * step;
    }

    static boolean tooLate(long due, long now) {
        return now - due > TOO_LATE_MS;
    }

    /** Sends what is due, and notes what the servers answered. Safe to run from two places at once: each time is taken once. */
    static void tick(Connection c, long now) throws SQLException {
        record Due(long id, String body, String target, boolean inGames, long at, long every) {
        }
        List<Due> due = new ArrayList<>();
        try (PreparedStatement st = c.prepareStatement("SELECT id, body, target, in_games, next_at, every_minutes FROM studio_broadcasts WHERE next_at <= ?")) {
            st.setLong(1, now);
            try (ResultSet rs = st.executeQuery()) {
                while (rs.next()) {
                    due.add(new Due(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4) == 1, rs.getLong(5), rs.getLong(6)));
                }
            }
        }
        for (Due d : due) {
            long next = next(d.at(), d.every(), now);
            boolean late = tooLate(d.at(), now);
            c.setAutoCommit(false);
            try {
                int mine = StudioServer.update(c, "UPDATE studio_broadcasts SET next_at = ?, state = ?, last_sent = CASE WHEN ? = 1 THEN last_sent ELSE ? END"
                        + " WHERE id = ? AND next_at = ?", next == 0 ? null : next, next != 0 ? "waiting" : late ? "missed" : "sent", late ? 1 : 0, now, d.id(), d.at());
                if (mine == 1 && !late) {
                    StudioServer.update(c, "INSERT INTO network_events (time, origin, target, kind, uuid, data) VALUES (?, ?, ?, 'announce', NULL, ?)",
                            now, StudioServer.ORIGIN, d.target(), d.id() + "|" + (d.inGames() ? "all" : "calm") + "|" + d.body());
                }
                c.commit();
            } catch (RuntimeException | SQLException e) {
                c.rollback();
                throw e;
            } finally {
                c.setAutoCommit(true);
            }
        }
        collect(c);
    }

    private static void collect(Connection c) throws SQLException {
        List<Object[]> answers = new ArrayList<>();
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT id, origin, time, data FROM network_events WHERE kind = 'announced'")) {
            while (rs.next()) {
                String data = rs.getString(4);
                if (data != null && data.matches("[0-9]{1,18}:[0-9]{1,6}")) {
                    int colon = data.indexOf(':');
                    answers.add(new Object[]{rs.getLong(1), Long.parseLong(data.substring(0, colon)), rs.getString(2),
                            Integer.parseInt(data.substring(colon + 1)), rs.getLong(3)});
                }
            }
        }
        for (Object[] a : answers) {
            StudioServer.update(c, "INSERT IGNORE INTO studio_broadcast_sends (event_id, broadcast_id, server, players, time) VALUES (?, ?, ?, ?, ?)", a);
        }
    }

    static List<Map<String, Object>> list(Connection c) throws SQLException {
        collect(c);
        List<Map<String, Object>> out = new ArrayList<>();
        Map<Long, Map<String, Object>> byId = new LinkedHashMap<>();
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT id, body, target, in_games, next_at, every_minutes, state, last_sent"
                + " FROM studio_broadcasts ORDER BY next_at IS NULL, next_at, COALESCE(last_sent, created) DESC LIMIT 100")) {
            while (rs.next()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", rs.getLong(1));
                row.put("body", rs.getString(2));
                row.put("target", rs.getString(3));
                row.put("inGames", rs.getInt(4) == 1);
                row.put("nextAt", rs.getObject(5));
                row.put("everyMinutes", rs.getLong(6));
                row.put("state", rs.getString(7));
                row.put("lastSent", rs.getObject(8));
                row.put("seen", new ArrayList<Map<String, Object>>());
                byId.put(rs.getLong(1), row);
                out.add(row);
            }
        }
        // The answers to the latest time it was sent.
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT s.broadcast_id, s.server, s.players FROM studio_broadcast_sends s"
                + " JOIN studio_broadcasts b ON b.id = s.broadcast_id AND s.event_id = (SELECT MAX(x.event_id) FROM studio_broadcast_sends x"
                + " WHERE x.broadcast_id = s.broadcast_id AND x.server = s.server) WHERE s.time >= b.last_sent - 60000 ORDER BY s.server")) {
            while (rs.next()) {
                Map<String, Object> row = byId.get(rs.getLong(1));
                if (row != null) {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> seen = (List<Map<String, Object>>) row.get("seen");
                    seen.add(Map.of("server", rs.getString(2), "players", rs.getInt(3)));
                }
            }
        }
        return out;
    }

    /** "at" left out = now; "everyMinutes" left out = once. */
    static String add(Connection c, JsonObject in, long now) throws SQLException {
        String body = StudioServer.text(in, "body").replace("\r", "").strip();
        String target = StudioServer.text(in, "target");
        if (body.isEmpty() || body.length() > MAX_LENGTH) {
            throw new Refused(400, "Write a message of up to " + MAX_LENGTH + " characters.");
        }
        if (!target.equals("*")) {
            try (PreparedStatement st = c.prepareStatement("SELECT 1 FROM server_status WHERE server = ?")) {
                st.setString(1, target);
                try (ResultSet rs = st.executeQuery()) {
                    if (!rs.next()) {
                        throw new Refused(400, "There is no server called " + target + ".");
                    }
                }
            }
        }
        long at = in.has("at") ? StudioServer.number(in, "at") : now;
        if (at < now - 60_000 || at > now + YEAR_MINUTES * 60_000L) {
            throw new Refused(400, "Pick a time from now up to a year ahead.");
        }
        long every = in.has("everyMinutes") ? StudioServer.number(in, "everyMinutes") : 0;
        if (every != 0 && (every < 5 || every > YEAR_MINUTES)) {
            throw new Refused(400, "Repeat it at most every 5 minutes.");
        }
        boolean inGames = in.has("inGames") && StudioServer.text(in, "inGames").equals("true");
        StudioServer.update(c, "INSERT INTO studio_broadcasts (body, target, in_games, next_at, every_minutes, state, created) VALUES (?, ?, ?, ?, ?, 'waiting', ?)",
                body, target, inGames ? 1 : 0, at, every, now);
        String start = body.replaceAll("<[^<>]*>", "").replaceAll("\\s+", " ").strip();
        return (target.equals("*") ? "Every server" : target) + ": " + (start.length() > 80 ? start.substring(0, 77) + "..." : start);
    }

    static String cancel(Connection c, JsonObject in, long now) throws SQLException {
        long id = StudioServer.number(in, "id");
        if (StudioServer.update(c, "UPDATE studio_broadcasts SET next_at = NULL, state = 'cancelled' WHERE id = ? AND next_at IS NOT NULL", id) != 1) {
            throw new Refused(409, "That announcement is not waiting any more.");
        }
        return "Announcement " + id;
    }
}
