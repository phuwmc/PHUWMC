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

/** The map manager: the arenas the game server reports, how often each was played, and a picture and a note the owner gives them. */
final class Maps {

    static final int MOST_PHOTO_BYTES = 3 * 1024 * 1024;
    private static final String ARENA = "[A-Za-z0-9_-]{1,32}";

    private Maps() {
    }

    static void createTables(Statement st) throws SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS studio_maps (arena VARCHAR(64) PRIMARY KEY, note VARCHAR(500) NOT NULL DEFAULT '', type VARCHAR(32), photo MEDIUMBLOB,"
                + " changed BIGINT NOT NULL DEFAULT 0) DEFAULT CHARSET=utf8mb4");
    }

    /** What sort of picture it is, by its first bytes, or null. Nothing else is ever sent on as a picture. */
    static String type(byte[] b) {
        if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return "image/png";
        }
        if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return "image/webp";
        }
        return null;
    }

    private static String arena(String name) {
        if (!name.matches(ARENA)) {
            throw new Refused(400, "That is not a map.");
        }
        return name;
    }

    static Map<String, Object> photo(Connection c, String name, byte[] picture, long now) throws SQLException {
        arena(name);
        if (picture.length > MOST_PHOTO_BYTES) {
            throw new Refused(413, "A picture is at most 3 MB.");
        }
        String type = type(picture);
        if (type == null) {
            throw new Refused(422, "That is not a JPEG, PNG or WebP picture.");
        }
        StudioServer.update(c, "INSERT INTO studio_maps (arena, type, photo, changed) VALUES (?, ?, ?, ?) ON DUPLICATE KEY UPDATE type = VALUES(type), photo = VALUES(photo), changed = VALUES(changed)", name, type, picture, now);
        return Map.of("ok", true, "what", name + ": new picture");
    }

    static String forget(Connection c, JsonObject in, long now) throws SQLException {
        String name = arena(StudioServer.text(in, "arena"));
        StudioServer.update(c, "UPDATE studio_maps SET type = NULL, photo = NULL, changed = ? WHERE arena = ?", now, name);
        return name + ": picture removed";
    }

    static String note(Connection c, JsonObject in, long now) throws SQLException {
        String name = arena(StudioServer.text(in, "arena")), note = StudioServer.text(in, "note").strip();
        if (note.length() > 500) {
            throw new Refused(400, "A note is at most 500 characters.");
        }
        StudioServer.update(c, "INSERT INTO studio_maps (arena, note) VALUES (?, ?) ON DUPLICATE KEY UPDATE note = VALUES(note)", name, note);
        return name + ": note saved";
    }

    /** The picture and its type, or null. */
    static Object[] picture(Connection c, String name) throws SQLException {
        if (!name.matches(ARENA)) {
            return null;
        }
        try (PreparedStatement s = c.prepareStatement("SELECT type, photo FROM studio_maps WHERE arena = ? AND photo IS NOT NULL")) {
            s.setString(1, name);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? new Object[]{rs.getString(1), rs.getBytes(2)} : null;
            }
        }
    }

    /** The game server is asked; its answer is read with /api/answer. */
    static String turn(Connection c, JsonObject in, long now) throws SQLException {
        String name = arena(StudioServer.text(in, "arena"));
        boolean on = StudioServer.text(in, "on").equals("true");
        String server = Reading.gameServer(c, now);
        if (server == null) {
            throw new Refused(409, "The game server is not online.");
        }
        Upkeep.event(c, now, server, "map-switch", StudioServer.number(in, "ask") + ":" + (on ? "on" : "off") + ":" + name);
        return "Asked " + server + ": " + name + (on ? " on" : " off");
    }

    static Map<String, Object> page(Connection c, long now) throws SQLException {
        String server = Reading.gameServer(c, now), list = null;
        if (server != null) {
            for (Map<String, Object> r : Reading.rows(c, "SELECT data AS data FROM server_status WHERE server = ?", server)) {
                JsonObject data = Discord.statusData(r.get("data"));
                list = data.has("maps.list") ? data.get("maps.list").getAsString() : null;
            }
        }
        Map<String, Map<String, Object>> own = new LinkedHashMap<>();
        for (Map<String, Object> r : Reading.rows(c, "SELECT arena AS arena, note AS note, changed AS changed, photo IS NOT NULL AS photo FROM studio_maps")) {
            own.put(String.valueOf(r.get("arena")), r);
        }
        List<Map<String, Object>> maps = new ArrayList<>();
        for (String one : (list == null ? "" : list).split(";")) {
            String[] p = one.split("\\|", -1);
            if (p.length < 5) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>(), mine = own.getOrDefault(p[1], Map.of());
            m.put("game", p[0]);
            m.put("arena", p[1]);
            m.put("on", p[2].equals("on"));
            m.put("state", p[3]);
            m.put("problem", p[4]);
            m.put("note", mine.getOrDefault("note", ""));
            m.put("photo", !mine.isEmpty() && ((Number) mine.get("photo")).intValue() == 1 ? mine.get("changed") : 0);
            maps.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("server", server == null ? "" : server);
        out.put("known", list != null);
        out.put("maps", maps);
        out.put("played", Reading.rows(c, "SELECT arena AS arena, game AS game, COUNT(*) AS matches, SUM(CASE WHEN started >= ? THEN 1 ELSE 0 END) AS month, AVG(players) AS players,"
                + " AVG(CASE WHEN ended > started THEN ended - started END) AS ms, MAX(started) AS last FROM minigame_matches GROUP BY arena, game", now - 30L * 24 * 3600_000));
        return out;
    }
}
