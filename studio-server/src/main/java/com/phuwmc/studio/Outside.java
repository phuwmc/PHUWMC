package com.phuwmc.studio;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.studio.StudioServer.Refused;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The two things people outside get from the Studio: the resource pack, which it hosts under an address that is the
 * file's own fingerprint, and the public site, which it sends the leaderboard and the open application forms. That site can't ask
 * the Studio for anything, and the only file served without signing in is the pack that is switched on.
 */
final class Outside {

    static final int MOST_PACK_BYTES = 50 * 1024 * 1024;
    private static final int PART = 512 * 1024;
    private static final long PUSH_EVERY = 60_000L;

    private static volatile String packKept = "";
    private static volatile byte[] packBytes;
    private static volatile long pushed;
    private static volatile String pushResult = "";

    private Outside() {
    }

    static void createTables(Statement st) throws SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS studio_settings (name VARCHAR(64) PRIMARY KEY, value TEXT) DEFAULT CHARSET=utf8mb4");
        st.execute("CREATE TABLE IF NOT EXISTS studio_packs (sha1 CHAR(40) PRIMARY KEY, name VARCHAR(120) NOT NULL, size INT NOT NULL, time BIGINT NOT NULL) DEFAULT CHARSET=utf8mb4");
        st.execute("CREATE TABLE IF NOT EXISTS studio_pack_parts (sha1 CHAR(40) NOT NULL, part INT NOT NULL, content MEDIUMBLOB NOT NULL, PRIMARY KEY (sha1, part))");
    }

    static String setting(Connection c, String name) throws SQLException {
        List<Map<String, Object>> r = Reading.rows(c, "SELECT value AS value FROM studio_settings WHERE name = ?", name);
        return r.isEmpty() || r.get(0).get("value") == null ? "" : String.valueOf(r.get(0).get("value"));
    }

    static void setting(Connection c, String name, String value) throws SQLException {
        StudioServer.update(c, "INSERT INTO studio_settings (name, value) VALUES (?, ?) ON DUPLICATE KEY UPDATE value = VALUES(value)", name, value);
    }

    // ---- Resource pack ------------------------------------------------------------------------

    static String sha1(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(b));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** What is wrong with an uploaded pack, or null. */
    static String mistake(byte[] zip) {
        boolean meta = false, inside = false;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            int n = 0;
            for (ZipEntry e; (e = in.getNextEntry()) != null; n++) {
                meta |= e.getName().equals("pack.mcmeta");
                inside |= e.getName().endsWith("/pack.mcmeta");
            }
            if (n == 0) {
                return "That is not a .zip file.";
            }
        } catch (IOException | IllegalArgumentException e) {
            return "That .zip file is damaged.";
        }
        return meta ? null : inside ? "The pack is inside a folder in the .zip. Zip the files themselves, so pack.mcmeta is at the top."
                : "There is no pack.mcmeta in that .zip, so it is not a resource pack.";
    }

    static Map<String, Object> upload(Connection c, String name, byte[] zip, long now) throws SQLException {
        if (zip.length > MOST_PACK_BYTES) {
            throw new Refused(413, "The pack is over 50 MB.");
        }
        String wrong = mistake(zip);
        if (wrong != null) {
            throw new Refused(422, wrong);
        }
        String sha1 = sha1(zip);
        c.setAutoCommit(false);
        try {
            StudioServer.update(c, "DELETE FROM studio_pack_parts WHERE sha1 = ?", sha1);
            for (int i = 0; i * PART < zip.length; i++) {
                try (PreparedStatement st = c.prepareStatement("INSERT INTO studio_pack_parts (sha1, part, content) VALUES (?, ?, ?)")) {
                    st.setString(1, sha1);
                    st.setInt(2, i);
                    st.setBytes(3, java.util.Arrays.copyOfRange(zip, i * PART, Math.min(zip.length, (i + 1) * PART)));
                    st.executeUpdate();
                }
            }
            StudioServer.update(c, "REPLACE INTO studio_packs (sha1, name, size, time) VALUES (?, ?, ?, ?)", sha1, name, zip.length, now);
            // The three newest are kept, and always the one in use.
            String used = String.valueOf(pack(c).get("sha1"));
            List<Map<String, Object>> all = Reading.rows(c, "SELECT sha1 AS sha1 FROM studio_packs ORDER BY time DESC");
            for (int i = 3; i < all.size(); i++) {
                if (!all.get(i).get("sha1").equals(used)) {
                    StudioServer.update(c, "DELETE FROM studio_pack_parts WHERE sha1 = ?", all.get(i).get("sha1"));
                    StudioServer.update(c, "DELETE FROM studio_packs WHERE sha1 = ?", all.get(i).get("sha1"));
                }
            }
            c.commit();
        } catch (RuntimeException | SQLException e) {
            c.rollback();
            throw e;
        } finally {
            c.setAutoCommit(true);
        }
        return Map.of("sha1", sha1, "size", zip.length);
    }

    private static JsonObject flag(Connection c) throws SQLException {
        List<Map<String, Object>> r = Reading.rows(c, "SELECT value AS value FROM network_flags WHERE name = 'resource-pack'");
        try {
            return r.isEmpty() ? null : JsonParser.parseString(String.valueOf(r.get(0).get("value"))).getAsJsonObject();
        } catch (RuntimeException e) {
            return null;
        }
    }

    static Map<String, Object> pack(Connection c) throws SQLException {
        JsonObject f = flag(c);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("on", f != null && f.get("on").getAsBoolean());
        out.put("url", f == null ? "" : f.get("url").getAsString());
        out.put("sha1", f == null ? "" : f.get("sha1").getAsString());
        out.put("required", f != null && f.get("required").getAsBoolean());
        out.put("prompt", f == null ? "" : f.get("prompt").getAsString());
        out.put("packs", Reading.rows(c, "SELECT sha1 AS sha1, name AS name, size AS size, time AS time FROM studio_packs ORDER BY time DESC"));
        return out;
    }

    /** Switches a pack on, off or over: one of the uploaded ones by its fingerprint, or any https link. */
    static String usePack(Connection c, JsonObject in, long now) throws SQLException {
        boolean on = StudioServer.text(in, "on").equals("true"), required = StudioServer.text(in, "required").equals("true");
        String sha1 = StudioServer.text(in, "sha1"), url = StudioServer.text(in, "url").strip(), prompt = StudioServer.text(in, "prompt").strip();
        if (prompt.length() > 300 || !sha1.matches("([0-9a-f]{40})?")) {
            throw new Refused(400, "The message is too long, or the fingerprint is not a SHA-1.");
        }
        if (url.isEmpty()) {
            if (Reading.rows(c, "SELECT 1 AS x FROM studio_packs WHERE sha1 = ?", sha1).isEmpty()) {
                throw new Refused(400, "Choose a pack first.");
            }
            String base = System.getenv("RENDER_EXTERNAL_URL");
            url = (base == null || base.isBlank() ? StudioServer.text(in, "site") : base).replaceAll("/+$", "") + "/pack/" + sha1 + ".zip";
        }
        if (!url.matches("https?://[^\\s\"<>]{3,500}")) {
            throw new Refused(400, "That is not a link to a pack.");
        }
        Map<String, Object> flag = new LinkedHashMap<>();
        flag.put("on", on);
        flag.put("url", url);
        flag.put("sha1", sha1);
        flag.put("required", required);
        flag.put("prompt", prompt);
        StudioServer.update(c, "INSERT INTO network_flags (name, value, updated) VALUES ('resource-pack', ?, ?) ON DUPLICATE KEY UPDATE value = VALUES(value), updated = VALUES(updated)",
                new Gson().toJson(flag), now);
        Upkeep.event(c, now, "*", "resource-pack", "");
        return on ? "On" + (required ? ", required" : "") + ": " + url : "Off";
    }

    /** The pack players download: only the one that is on. Null for anything else. */
    static byte[] download(Connection c, String sha1) throws SQLException {
        JsonObject f = flag(c);
        if (f == null || !f.get("on").getAsBoolean() || !f.get("sha1").getAsString().equals(sha1)) {
            return null;
        }
        byte[] kept = packBytes;
        if (kept != null && packKept.equals(sha1)) {
            return kept;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PreparedStatement st = c.prepareStatement("SELECT content FROM studio_pack_parts WHERE sha1 = ? AND part = ?")) {
            for (int i = 0; ; i++) {
                st.setString(1, sha1);
                st.setInt(2, i);
                try (ResultSet rs = st.executeQuery()) {
                    if (!rs.next()) {
                        break;
                    }
                    out.writeBytes(rs.getBytes(1));
                }
            }
        }
        if (!sha1(out.toByteArray()).equals(sha1)) {
            return null;
        }
        packBytes = out.toByteArray();
        packKept = sha1;
        return packBytes;
    }

    // ---- Public leaderboard -------------------------------------------------------------------

    private static String title(String id) {
        String s = id.replace('-', ' ').replace('_', ' ');
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String clean(Object s) {
        return String.valueOf(s).replaceAll("[\\t\\r\\n]", " ");
    }

    private static final Map<String, String> GAMES = Map.ofEntries(Map.entry("turfwars", "Turf Wars"), Map.entry("buildbattle", "Build Battle"), Map.entry("ctw", "Capture the Wool"),
            Map.entry("pillars", "Pillars of Fortune"), Map.entry("blockparty", "Block Party"), Map.entry("sniper", "Sniper Rifles"), Map.entry("murder", "Murder Mystery"),
            Map.entry("hunters", "Hunters vs Runners"), Map.entry("hide", "Hide and Seek"), Map.entry("slimewalls", "Slime Walls"), Map.entry("colourrun", "Colour Run"),
            Map.entry("trytodeath", "Try to Death"));

    static String game(Object id) {
        return GAMES.getOrDefault(id, title(clean(id)));
    }

    /** Leaves out who is banned now. */
    static String fair(long now) {
        return " AND NOT EXISTS (SELECT 1 FROM punishments b WHERE b.uuid = s.uuid AND b.type = 'ban' AND b.ended IS NULL AND (b.expires IS NULL OR b.expires > " + now + "))";
    }

    /** The ten players with the most wins in all games together. */
    static List<Map<String, Object>> topWins(Connection c, long now) throws SQLException {
        return Reading.rows(c, "SELECT p.name AS name, SUM(s.wins) AS wins FROM minigame_stats s JOIN players p ON p.uuid = s.uuid"
                + " WHERE s.game <> 'party'" + fair(now) + " GROUP BY s.uuid, p.name HAVING SUM(s.wins) > 0 ORDER BY wins DESC, SUM(s.played), name LIMIT 10");
    }

    /** Everything the public page is told, as text: names, places and wins. Someone who is banned now is left out. */
    static String figures(Connection c, long now) throws SQLException {
        StringBuilder out = new StringBuilder("title\tNano Games\t\n");
        for (Map<String, Object> r : topWins(c, now)) {
            out.append("top:Most wins\t").append(clean(r.get("name"))).append('\t').append(r.get("wins")).append('\n');
        }
        String fair = fair(now);
        for (Map<String, Object> r : Reading.rows(c, "SELECT m.game AS game, p.name AS name FROM minigame_matches m JOIN minigame_stats s ON s.uuid = m.winner AND s.game = m.game"
                + " JOIN players p ON p.uuid = m.winner WHERE m.game <> 'party'" + fair + " ORDER BY m.id DESC LIMIT 8")) {
            out.append("last:Latest winners\t").append(clean(r.get("name"))).append('\t').append(GAMES.getOrDefault(r.get("game"), title(clean(r.get("game"))))).append('\n');
        }
        for (Map<String, Object> g : Reading.rows(c, "SELECT game AS game FROM minigame_stats WHERE game <> 'party' GROUP BY game HAVING SUM(wins) > 0 ORDER BY SUM(played) DESC LIMIT 24")) {
            for (Map<String, Object> r : Reading.rows(c, "SELECT p.name AS name, s.wins AS wins FROM minigame_stats s JOIN players p ON p.uuid = s.uuid WHERE s.game = ? AND s.wins > 0"
                    + fair + " ORDER BY s.wins DESC, p.name LIMIT 5", g.get("game"))) {
                out.append("game:").append(GAMES.getOrDefault(g.get("game"), title(clean(g.get("game"))))).append('\t').append(clean(r.get("name"))).append('\t').append(r.get("wins")).append('\n');
            }
        }
        return out.toString();
    }

    static Map<String, Object> board(Connection c, long now) throws SQLException {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("url", setting(c, "board-url"));
        out.put("on", setting(c, "board-on").equals("true"));
        out.put("hasKey", !setting(c, "board-key").isEmpty());
        out.put("result", pushResult);
        out.put("pushed", pushed);
        out.put("figures", figures(c, now));
        return out;
    }

    /** A new key, shown this once. The public site stops taking figures until it has the same one. */
    static String newKey(Connection c) throws SQLException {
        String key = Passwords.token(32);
        setting(c, "board-key", key);
        return key;
    }

    static String saveBoard(Connection c, JsonObject in, long now) throws SQLException {
        String url = StudioServer.text(in, "url").strip().replaceAll("/+$", "");
        boolean on = StudioServer.text(in, "on").equals("true");
        if (!url.isEmpty() && !url.matches("https://[A-Za-z0-9.-]+(:\\d+)?") && !url.matches("http://127\\.0\\.0\\.1:\\d+")) {
            throw new Refused(400, "Give the site's address, such as https://nano-games-site.onrender.com");
        }
        if (on && (url.isEmpty() || setting(c, "board-key").isEmpty())) {
            throw new Refused(400, "It needs the site's address and a key first.");
        }
        setting(c, "board-url", url);
        setting(c, "board-on", String.valueOf(on));
        pushed = 0;
        return on ? "On: " + url : "Off";
    }

    /** Once a minute, on a thread of its own: a sleeping free site may take a minute to answer. */
    static void push(Connection c, long now) throws SQLException {
        if (now - pushed < PUSH_EVERY || !setting(c, "board-on").equals("true")) {
            return;
        }
        pushed = now;
        String url = setting(c, "board-url"), key = setting(c, "board-key");
        byte[] body = figures(c, now).getBytes(StandardCharsets.UTF_8);
        Thread.ofVirtual().start(() -> {
            try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build()) {
                String time = String.valueOf(System.currentTimeMillis());
                HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(url + "/push")).timeout(Duration.ofSeconds(90))
                        .header("X-Time", time).header("X-Sign", sign(key, time, body)).POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofString());
                pushResult = r.statusCode() == 200 ? "ok" : r.statusCode() == 403 ? "The site refused the figures: its BOARD_KEY is not the key from here." : "The site answered " + r.statusCode() + ".";
            } catch (IOException | RuntimeException e) {
                pushResult = "The site could not be reached.";
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    /** Gives the site the open forms and takes what was filled in; null when it can't be reached or refuses. */
    static String forms(String url, String key, String open) {
        byte[] body = open.getBytes(StandardCharsets.UTF_8);
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build()) {
            String time = String.valueOf(System.currentTimeMillis());
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(url + "/forms")).timeout(Duration.ofSeconds(90))
                    .header("X-Time", time).header("X-Sign", sign(key + ":forms", time, body)).POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(), HttpResponse.BodyHandlers.ofString());
            return r.statusCode() == 200 && r.body().startsWith("ok") ? r.body() : null;
        } catch (IOException | RuntimeException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    static String sign(String key, String time, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((time + "\n").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(mac.doFinal(body));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
