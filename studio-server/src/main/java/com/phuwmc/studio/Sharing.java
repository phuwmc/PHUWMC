package com.phuwmc.studio;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.studio.StudioServer.Refused;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Switching shared settings on from the Studio, one server at a time and the lobby first. The lobby's files are the
 * starting point, so copies kept in the database from an earlier time are cleared before it starts (they stay under
 * the earlier versions). A server switches it on in its own config.yml and uses it from its next restart.
 */
final class Sharing {

    private Sharing() {
    }

    /** state: on, restart (switched on, waiting for a restart), off, or "" when the server is off or too old to say. */
    static List<Map<String, Object>> servers(Connection c, long now) throws SQLException {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : Reading.rows(c, "SELECT server AS server, updated AS updated, data AS data FROM server_status ORDER BY server")) {
            long updated = ((Number) r.get("updated")).longValue();
            if (now - Math.abs(updated) > StudioServer.FORGET_MS) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("server", r.get("server"));
            row.put("online", updated > 0 && now - updated <= Publishing.ONLINE_WITHIN_MS);
            String state = "", lobby = "";
            try {
                JsonObject data = JsonParser.parseString(String.valueOf(r.get("data"))).getAsJsonObject().getAsJsonObject("data");
                state = data.has("shared.state") ? data.get("shared.state").getAsString() : "";
                lobby = data.has("shared.lobby") ? data.get("shared.lobby").getAsString() : "";
            } catch (RuntimeException e) {
                // an old server says nothing about it
            }
            row.put("state", state);
            row.put("lobby", lobby.equals("true"));
            out.add(row);
        }
        out.sort(java.util.Comparator.comparing((Map<String, Object> m) -> !(boolean) m.get("lobby")));
        return out;
    }

    /** How many files the network holds, when the newest was saved and by whom. */
    static Map<String, Object> files(Connection c) throws SQLException {
        List<Map<String, Object>> newest = Reading.rows(c, "SELECT origin AS origin, updated AS updated FROM shared_files ORDER BY updated DESC LIMIT 1");
        Map<String, Object> out = new LinkedHashMap<>(Reading.rows(c, "SELECT COUNT(*) AS count FROM shared_files WHERE path NOT LIKE '@%'").get(0));
        out.put("newest", newest.isEmpty() ? 0 : newest.get(0).get("updated"));
        out.put("origin", newest.isEmpty() ? "" : newest.get(0).get("origin"));
        return out;
    }

    static String start(Connection c, JsonObject in, long now) throws SQLException {
        String server = StudioServer.text(in, "server");
        List<Map<String, Object>> all = servers(c, now);
        Map<String, Object> it = all.stream().filter(s -> s.get("server").equals(server)).findFirst().orElseThrow(() -> new Refused(404, "There is no server called " + server + "."));
        if (!(boolean) it.get("online") || it.get("state").equals("")) {
            throw new Refused(409, server + " is not online, or its PHUWMC is older than 3.79.0.");
        }
        if (it.get("state").equals("on")) {
            throw new Refused(409, server + " shares its settings already.");
        }
        boolean used = all.stream().anyMatch(s -> s.get("state").equals("on"));
        int cleared = 0;
        if ((boolean) it.get("lobby")) {
            // While another server uses the shared files they are its live settings, and the lobby joins those instead.
            if (!used) {
                StudioServer.update(c, "INSERT INTO shared_file_history (path, hash, content, origin, updated) SELECT path, hash, content, origin, updated FROM shared_files WHERE path NOT LIKE '@theme-%'");
                cleared = StudioServer.update(c, "DELETE FROM shared_files WHERE path NOT LIKE '@theme-%'");
                StudioServer.update(c, "DELETE FROM server_files");
            }
        } else if (all.stream().noneMatch(s -> (boolean) s.get("lobby") && s.get("state").equals("on")) || Reading.rows(c, "SELECT 1 AS x FROM shared_files WHERE path NOT LIKE '@%' LIMIT 1").isEmpty()) {
            throw new Refused(409, "Start with the lobby, and restart it: its files are the starting point.");
        }
        Upkeep.event(c, now, server, "shared-settings-on", "");
        return server + ": shared settings on from its next restart" + (cleared > 0 ? " (" + cleared + " old copies cleared)" : "");
    }
}
