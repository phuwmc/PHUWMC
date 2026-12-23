package com.phuwmc.studio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.studio.StudioServer.Refused;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Keeping the servers up to date: PHUWMC's released versions, asking every server to fetch one, getting ready for
 * a restart, and taking another plugin off. The servers are only ever told a version and its fingerprint; where
 * they download it from is fixed in the plugin.
 */
final class Upkeep {

    record Release(String version, String hash, long size, String notes, String published) {
    }

    private static final long KEEP_MS = 5 * 60_000L;
    private final URI address;
    private List<Release> known = List.of();
    private long read;

    Upkeep(String address) {
        this.address = URI.create(address == null || address.isBlank() ? "https://api.github.com/repos/phuwmc/PHUWMC/releases?per_page=15" : address);
    }

    /** Released versions, newest first. One that is still marked as a pre-release has not passed every test and is left out. */
    static List<Release> parse(String json) {
        List<Release> out = new ArrayList<>();
        for (JsonElement e : JsonParser.parseString(json).getAsJsonArray()) {
            JsonObject r = e.getAsJsonObject();
            String tag = r.get("tag_name").getAsString();
            if (r.get("prerelease").getAsBoolean() || r.get("draft").getAsBoolean() || !tag.matches("v\\d{1,4}\\.\\d{1,4}\\.\\d{1,4}")) {
                continue;
            }
            String version = tag.substring(1);
            JsonArray assets = r.getAsJsonArray("assets");
            for (JsonElement a : assets) {
                JsonObject file = a.getAsJsonObject();
                String digest = file.has("digest") && !file.get("digest").isJsonNull() ? file.get("digest").getAsString() : "";
                if (file.get("name").getAsString().equals("phuwmc-core-" + version + ".jar") && digest.matches("sha256:[0-9a-f]{64}")) {
                    out.add(new Release(version, digest.substring(7), file.get("size").getAsLong(),
                            r.has("body") && !r.get("body").isJsonNull() ? r.get("body").getAsString() : "", r.get("published_at").getAsString()));
                }
            }
        }
        out.sort((a, b) -> compare(b.version(), a.version()));
        return out;
    }

    static int compare(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < 3; i++) {
            int d = Integer.compare(Integer.parseInt(x[i]), Integer.parseInt(y[i]));
            if (d != 0) {
                return d;
            }
        }
        return 0;
    }

    synchronized List<Release> releases(long now) {
        if (now - read < KEEP_MS && !known.isEmpty()) {
            return known;
        }
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NORMAL).build()) {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(12))
                    .header("Accept", "application/vnd.github+json").header("User-Agent", "phuwmc-studio").build(), HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200) {
                throw new java.io.IOException("GitHub answered " + r.statusCode());
            }
            known = parse(r.body());
            read = now;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.io.IOException | RuntimeException e) {
            System.out.println("[Studio] The list of versions could not be read: " + e.getMessage());
            if (known.isEmpty()) {
                throw new Refused(502, "GitHub could not be reached for the list of versions. Try again in a few minutes.");
            }
        }
        return known;
    }

    /** Asks every server for this version. One that is off is asked by pressing Update again once it is on. */
    String update(Connection c, JsonObject in, long now) throws SQLException {
        String version = StudioServer.text(in, "version");
        Release r = releases(now).stream().filter(x -> x.version().equals(version)).findFirst()
                .orElseThrow(() -> new Refused(404, "Version " + version + " is not a released version."));
        event(c, now, "*", "update", r.version() + ":" + r.hash());
        return "PHUWMC " + version + " on every server";
    }

    static String prepare(Connection c, JsonObject in, long now) throws SQLException {
        String target = target(c, in);
        if (in.has("cancel")) {
            event(c, now, target, "restart-prepare", "cancel");
            return (target.equals("*") ? "Every server" : target) + ": restart cancelled";
        }
        long minutes = StudioServer.number(in, "minutes");
        if (minutes < 0 || minutes > 120) {
            throw new Refused(400, "Give the players at most two hours.");
        }
        event(c, now, target, "restart-prepare", String.valueOf(minutes));
        return (target.equals("*") ? "Every server" : target) + ": get ready to restart in " + minutes + " min";
    }

    static String plugin(Connection c, JsonObject in, long now) throws SQLException {
        String target = target(c, in), action = StudioServer.text(in, "action"), name = StudioServer.text(in, "plugin");
        if (target.equals("*") || !(action.equals("remove") || action.equals("back")) || name.length() > 64 || name.equals("PHUWMC")) {
            throw new Refused(400, "That can't be done to a plugin.");
        }
        event(c, now, target, "plugin-shelf", StudioServer.number(in, "ask") + ":" + action + ":" + name);
        return target + ": " + (action.equals("remove") ? "remove " : "put back ") + name;
    }

    static String backup(Connection c, JsonObject in, long now) throws SQLException {
        event(c, now, "*", "backup", "");
        return "Backup asked for";
    }

    /** One player back to how they were in a backup. The lobby, which keeps the backups, does it. */
    static String restore(Connection c, JsonObject in, long now) throws SQLException {
        String id = Players.uuid(StudioServer.text(in, "uuid")), name = Players.name(c, id), file = StudioServer.text(in, "file");
        if (!file.matches("network-[0-9_-]{19}\\.jsonl\\.gz")) {
            throw new Refused(400, "That is not a backup.");
        }
        StudioServer.update(c, "INSERT INTO network_events (time, origin, target, kind, uuid, data) VALUES (?, ?, '*', 'backup-restore', ?, ?)",
                now, StudioServer.ORIGIN, id, StudioServer.number(in, "ask") + ":" + file);
        return name + ": put back to " + file.substring(8, 27).replace('_', ' ');
    }

    private static String target(Connection c, JsonObject in) throws SQLException {
        String target = StudioServer.text(in, "server");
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
        return target;
    }

    static void event(Connection c, long now, String target, String kind, String data) throws SQLException {
        StudioServer.update(c, "INSERT INTO network_events (time, origin, target, kind, uuid, data) VALUES (?, ?, ?, ?, NULL, ?)", now, StudioServer.ORIGIN, target, kind, data);
    }

    static Map<String, Object> row(Release r) {
        return Map.of("version", r.version(), "size", r.size(), "notes", r.notes(), "published", r.published());
    }
}
