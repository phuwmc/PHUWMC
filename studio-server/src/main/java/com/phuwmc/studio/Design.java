package com.phuwmc.studio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.studio.StudioServer.Refused;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * How things look: whole looks to switch between (themes), a preview in the game for one player, what was changed lately,
 * and the pages someone keeps at hand.
 * <p>
 * A theme is a copy of the {@link #LOOK} files, kept next to the shared ones under "@theme-3/tab.yml". That is where a
 * server's own version of a file would be, so no server ever takes one; the Studio's editors work on it like on any file.
 */
final class Design {

    /** What makes a look: colours, tab list, sidebar and the lines in the server list. */
    static final List<String> LOOK = List.of("branding.yml", "tab.yml", "hud.yml", "motd.yml");
    /** Files every server has for itself alone (the plugin's SharedSettings.OWN). */
    static final Set<String> OWN = Set.of("holograms.yml", "boards.yml");
    static final String THEME = "theme-";
    private static final int MOST = 20, MOST_SHOWN = 30_000;
    private static final Set<String> KINDS = Set.of("chat", "actionbar", "title", "sound", "menu", "moment");

    private Design() {
    }

    static void createTables(Statement st) throws SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS studio_themes (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(60) NOT NULL, from_day CHAR(5) NOT NULL DEFAULT '',"
                + " until_day CHAR(5) NOT NULL DEFAULT '', made BIGINT NOT NULL) DEFAULT CHARSET=utf8mb4");
    }

    static boolean isTheme(String path) {
        String owner = Publishing.owner(path);
        return owner != null && owner.startsWith(THEME);
    }

    // ---- Show me in game ----------------------------------------------------------------------

    /** Sends what is being written to one player who is online. The plugin shows it (its class Preview) and answers. */
    static String show(Connection c, JsonObject in, long now) throws SQLException {
        String id = Players.uuid(StudioServer.text(in, "uuid")), name = Players.name(c, id);
        String server = Players.online(c, now).get(name.toLowerCase(java.util.Locale.ROOT));
        if (server == null) {
            throw new Refused(409, name + " is not online. Join the server first.");
        }
        JsonObject out = new JsonObject();
        for (String key : List.of("kind", "text", "more", "style", "sound", "volume", "pitch", "menu", "yaml", "seconds")) {
            if (in.has(key) && in.get(key).isJsonPrimitive()) {
                out.addProperty(key, in.get(key).getAsString());
            }
        }
        if (!out.has("kind") || !KINDS.contains(out.get("kind").getAsString())) {
            throw new Refused(400, "That can't be shown.");
        }
        String data = out.toString();
        if (data.getBytes(StandardCharsets.UTF_8).length > MOST_SHOWN) {
            throw new Refused(413, "That is too long to show.");
        }
        StudioServer.update(c, "INSERT INTO network_events (time, origin, target, kind, uuid, data) VALUES (?, ?, ?, 'studio-do', ?, ?)",
                now, StudioServer.ORIGIN, server, id, StudioServer.number(in, "ask") + ":show:" + data);
        return "Sent to " + name;
    }

    // ---- What was changed lately ----------------------------------------------------------------

    /** The newest changes of settings files: what was replaced (id), by whom, and what came in its place (next; 0 = the file as it is now). */
    static List<Map<String, Object>> changes(Connection c) throws SQLException {
        Map<String, Map<String, Object>> now = new LinkedHashMap<>();
        for (Map<String, Object> r : Reading.rows(c, "SELECT path AS path, origin AS origin, updated AS updated, hash AS hash FROM shared_files")) {
            now.put(String.valueOf(r.get("path")), r);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        Map<String, Map<String, Object>> after = new LinkedHashMap<>();
        for (Map<String, Object> r : Reading.rows(c, "SELECT id AS id, path AS path, origin AS origin, updated AS updated, hash AS hash FROM shared_file_history ORDER BY id DESC LIMIT 400")) {
            String path = String.valueOf(r.get("path"));
            Map<String, Object> next = after.containsKey(path) ? after.get(path) : now.get(path);
            after.put(path, r);
            if (next == null || isTheme(path) || next.get("hash").equals(r.get("hash"))) {
                continue;
            }
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("path", path);
            one.put("id", r.get("id"));
            one.put("next", next.containsKey("id") ? next.get("id") : 0);
            one.put("time", next.get("updated"));
            one.put("origin", next.get("origin"));
            out.add(one);
        }
        out.sort(java.util.Comparator.comparingLong((Map<String, Object> m) -> ((Number) m.get("time")).longValue()).reversed());
        return out.size() > 40 ? out.subList(0, 40) : out;
    }

    // ---- Pages at hand ----------------------------------------------------------------------------

    static List<String> favourites(Connection c) throws SQLException {
        List<String> out = new ArrayList<>();
        try {
            for (JsonElement e : JsonParser.parseString(Outside.setting(c, "favourites")).getAsJsonArray()) {
                out.add(e.getAsString());
            }
        } catch (RuntimeException e) {
            // none yet
        }
        return out;
    }

    static Map<String, Object> favourites(Connection c, JsonObject in) throws SQLException {
        JsonArray out = new JsonArray();
        JsonArray wanted = in.has("pages") && in.get("pages").isJsonArray() ? in.getAsJsonArray("pages") : new JsonArray();
        for (JsonElement e : wanted) {
            String page = e.isJsonPrimitive() ? e.getAsString() : "";
            if (!page.matches("[a-z0-9@A-Z_./-]{1,120}")) {
                throw new Refused(400, "That is not a page.");
            }
            out.add(page);
        }
        if (out.size() > 16) {
            throw new Refused(400, "Sixteen pages are the most. Take one off first.");
        }
        Outside.setting(c, "favourites", out.toString());
        return Map.of("pages", favourites(c));
    }

    // ---- Themes -----------------------------------------------------------------------------------

    /** The hash of each look file, by theme id ("0": what the servers run). */
    private static Map<Long, Map<String, String>> looks(Connection c) throws SQLException {
        Map<Long, Map<String, String>> out = new TreeMap<>();
        for (Map<String, Object> r : Reading.rows(c, "SELECT path AS path, hash AS hash FROM shared_files")) {
            String path = String.valueOf(r.get("path")), file = Publishing.plain(path);
            if (LOOK.contains(file) && (Publishing.owner(path) == null || isTheme(path))) {
                long id = isTheme(path) ? Long.parseLong(Publishing.owner(path).substring(THEME.length())) : 0;
                out.computeIfAbsent(id, k -> new TreeMap<>()).put(file, String.valueOf(r.get("hash")));
            }
        }
        return out;
    }

    static Map<String, Object> themes(Connection c, long now) throws SQLException {
        Map<Long, Map<String, String>> looks = looks(c);
        Map<String, String> live = looks.getOrDefault(0L, Map.of());
        long due = due(c, now);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> r : Reading.rows(c, "SELECT id AS id, name AS name, from_day AS fromDay, until_day AS untilDay, made AS made FROM studio_themes ORDER BY id")) {
            long id = ((Number) r.get("id")).longValue();
            Map<String, Object> one = new LinkedHashMap<>(r);
            one.put("on", !live.isEmpty() && live.equals(looks.get(id)));
            one.put("due", id == due);
            list.add(one);
        }
        return Map.of("themes", list, "files", LOOK, "ready", live.size() == LOOK.size(), "usual", usual(c));
    }

    private static long usual(Connection c) throws SQLException {
        String s = Outside.setting(c, "theme-usual");
        return s.matches("\\d{1,18}") ? Long.parseLong(s) : 0;
    }

    private static String name(String s) {
        String n = s.strip();
        if (n.isEmpty() || n.length() > 60) {
            throw new Refused(400, "Give it a name of up to 60 characters.");
        }
        return n;
    }

    private static String nameOf(Connection c, long id) throws SQLException {
        List<Map<String, Object>> r = Reading.rows(c, "SELECT name AS name FROM studio_themes WHERE id = ?", String.valueOf(id));
        if (r.isEmpty()) {
            throw new Refused(404, "That theme is no longer there.");
        }
        return String.valueOf(r.get(0).get("name"));
    }

    /** A new theme: a copy of what the servers show now, or of another theme. */
    static String add(Connection c, JsonObject in, long now) throws SQLException {
        long from = in.has("from") ? StudioServer.number(in, "from") : 0;
        make(c, name(StudioServer.text(in, "name")), from, now);
        return StudioServer.text(in, "name").strip() + " saved";
    }

    private static long make(Connection c, String name, long from, long now) throws SQLException {
        if (Reading.rows(c, "SELECT id AS id FROM studio_themes").size() >= MOST) {
            throw new Refused(409, MOST + " themes are the most. Delete one first.");
        }
        if (from != 0) {
            nameOf(c, from);
        }
        StudioServer.update(c, "INSERT INTO studio_themes (name, made) VALUES (?, ?)", name, now);
        long id = ((Number) Reading.rows(c, "SELECT MAX(id) AS id FROM studio_themes").get(0).get("id")).longValue();
        for (String file : LOOK) {
            if (StudioServer.update(c, "INSERT INTO shared_files (path, hash, content, origin, updated) SELECT ?, hash, content, 'studio', ? FROM shared_files WHERE path = ?",
                    "@" + THEME + id + "/" + file, now, from == 0 ? file : "@" + THEME + from + "/" + file) == 0) {
                throw new Refused(409, "Your servers have not shared " + file + " yet, so a look can't be saved. Switch on shared settings first.");
            }
        }
        return id;
    }

    /** Its name, and the days it switches on by itself every year ("12-01" to "12-26"; both empty: only by hand). */
    static String change(Connection c, JsonObject in, long now) throws SQLException {
        long id = StudioServer.number(in, "id");
        String name = name(StudioServer.text(in, "name")), from = StudioServer.text(in, "fromDay"), until = StudioServer.text(in, "untilDay");
        nameOf(c, id);
        if (from.isEmpty() != until.isEmpty() || !from.isEmpty() && (!day(from) || !day(until))) {
            throw new Refused(400, "Choose the first and the last day, or neither.");
        }
        StudioServer.update(c, "UPDATE studio_themes SET name = ?, from_day = ?, until_day = ? WHERE id = ?", name, from, until, id);
        return name + (from.isEmpty() ? ": switched on by hand" : ": from " + from + " to " + until + " every year");
    }

    private static boolean day(String s) {
        try {
            LocalDate.parse("2028-" + s);
            return s.length() == 5;
        } catch (java.time.DateTimeException e) {
            return false;
        }
    }

    static String delete(Connection c, JsonObject in, long now) throws SQLException {
        long id = StudioServer.number(in, "id");
        String name = nameOf(c, id);
        if (String.valueOf(id).equals(Outside.setting(c, "theme-scheduled"))) {
            throw new Refused(409, name + " is on by its dates right now. Take the dates away first; your usual look comes back within a minute.");
        }
        StudioServer.update(c, "DELETE FROM shared_files WHERE path LIKE ?", "@" + THEME + id + "/%");
        StudioServer.update(c, "DELETE FROM shared_file_history WHERE path LIKE ?", "@" + THEME + id + "/%");
        StudioServer.update(c, "DELETE FROM studio_themes WHERE id = ?", id);
        return name + " deleted";
    }

    static String use(Connection c, JsonObject in, long now) throws SQLException {
        long id = StudioServer.number(in, "id");
        return apply(c, id, now, true);
    }

    /** Puts a theme's files in place of the shared ones, as a publish does. A look that is saved nowhere is kept as a theme first. */
    private static String apply(Connection c, long id, long now, boolean keep) throws SQLException {
        String name = nameOf(c, id);
        Map<Long, Map<String, String>> looks = looks(c);
        Map<String, String> live = looks.getOrDefault(0L, Map.of()), wanted = looks.getOrDefault(id, Map.of());
        if (wanted.size() != LOOK.size()) {
            throw new Refused(409, name + " is not complete.");
        }
        if (live.equals(wanted)) {
            if (keep) {
                throw new Refused(409, name + " is on already.");
            }
            return name + " was on already";
        }
        String kept = "";
        if (keep && looks.entrySet().stream().noneMatch(e -> e.getKey() != 0 && e.getValue().equals(live))) {
            kept = "Before " + name;
            kept = kept.length() > 60 ? kept.substring(0, 60) : kept;
            List<Map<String, Object>> old = Reading.rows(c, "SELECT id AS id FROM studio_themes WHERE name = ?", kept);
            if (!old.isEmpty()) {
                kept = kept.length() > 48 ? kept.substring(0, 48) : kept;
                kept += " " + Instant.ofEpochMilli(now).atZone(Week.ZONE).toLocalDate();
            }
            make(c, kept, 0, now);
        }
        for (String file : LOOK) {
            if (!wanted.get(file).equals(live.get(file))) {
                StudioServer.update(c, "INSERT INTO shared_file_history (path, hash, content, origin, updated) SELECT path, hash, content, origin, updated FROM shared_files WHERE path = ?", file);
                StudioServer.forgetOldVersions(c, file);
                byte[] content;
                try (var st = c.prepareStatement("SELECT content FROM shared_files WHERE path = ?")) {
                    st.setString(1, "@" + THEME + id + "/" + file);
                    try (var rs = st.executeQuery()) {
                        rs.next();
                        content = rs.getBytes(1);
                    }
                }
                try (var st = c.prepareStatement("UPDATE shared_files SET hash = ?, content = ?, origin = 'studio', updated = ? WHERE path = ?")) {
                    st.setString(1, wanted.get(file));
                    st.setBytes(2, content);
                    st.setLong(3, now);
                    st.setString(4, file);
                    st.executeUpdate();
                }
                Upkeep.event(c, now, "*", "settings", file);
            }
        }
        return name + " is on" + (kept.isEmpty() ? "" : ". What was on is saved as \"" + kept + "\"");
    }

    /** Whether a day of the year is inside a stretch of days, which may go over New Year. */
    static boolean within(String from, String until, String day) {
        return !from.isEmpty() && (from.compareTo(until) <= 0 ? day.compareTo(from) >= 0 && day.compareTo(until) <= 0 : day.compareTo(from) >= 0 || day.compareTo(until) <= 0);
    }

    /** The theme whose days it is now, 0 for none. With two at once, the one that began last. */
    private static long due(Connection c, long now) throws SQLException {
        String today = Instant.ofEpochMilli(now).atZone(Week.ZONE).toLocalDate().toString().substring(5), best = "";
        long id = 0;
        for (Map<String, Object> r : Reading.rows(c, "SELECT id AS id, from_day AS f, until_day AS u FROM studio_themes WHERE from_day <> ''")) {
            String from = String.valueOf(r.get("f"));
            if (within(from, String.valueOf(r.get("u")), today)) {
                String began = (from.compareTo(today) <= 0 ? "1" : "0") + from;
                if (began.compareTo(best) > 0) {
                    best = began;
                    id = ((Number) r.get("id")).longValue();
                }
            }
        }
        return id;
    }

    /** Switches the theme of the season on when its days begin, and the look from before back on when they end. */
    static void tick(Connection c, long now) throws SQLException {
        String before = Outside.setting(c, "theme-scheduled");
        long last = before.matches("\\d{1,18}") ? Long.parseLong(before) : 0, due = due(c, now);
        if (due == last) {
            return;
        }
        c.setAutoCommit(false);
        try {
            Map<Long, Map<String, String>> looks = looks(c);
            Map<String, String> live = looks.getOrDefault(0L, Map.of());
            String said = "";
            if (due != 0) {
                if (last == 0) {
                    Long usual = null;
                    for (var e : looks.entrySet()) {
                        usual = usual == null && e.getKey() != 0 && e.getValue().equals(live) ? e.getKey() : usual;
                    }
                    Outside.setting(c, "theme-usual", String.valueOf(usual != null ? usual : make(c, "My usual look " + Instant.ofEpochMilli(now).atZone(Week.ZONE).toLocalDate(), 0, now)));
                }
                said = apply(c, due, now, false) + " (its days have begun)";
            } else {
                // Someone chose another look by hand in the meantime: that one stays. A theme that was only touched up is over, and kept.
                boolean chosen = looks.entrySet().stream().anyMatch(e -> e.getKey() != 0 && e.getKey() != last && e.getValue().equals(live));
                if (!chosen && looks.containsKey(usual(c))) {
                    said = apply(c, usual(c), now, true) + " (the days of the other theme are over)";
                }
            }
            Outside.setting(c, "theme-scheduled", String.valueOf(due));
            if (!said.isEmpty()) {
                StudioServer.log(c, now, "By itself", "theme", said);
            }
            c.commit();
        } catch (SQLException | RuntimeException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(true);
        }
    }
}
