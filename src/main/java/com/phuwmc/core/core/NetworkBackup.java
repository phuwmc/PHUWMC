package com.phuwmc.core.core;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.network.Network;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Copies of a network's shared MySQL database, kept on the lobby server's own disk (data/backups/), so they survive
 * a mistake or a problem in the database itself. One file holds every table as lines of JSON, compressed. A copy is
 * read in one moment ("consistent snapshot") on a connection of its own, so the server never waits for it.
 */
public final class NetworkBackup {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private static final Pattern NAME = Pattern.compile("network-\\d{4}-\\d\\d-\\d\\d_\\d\\d-\\d\\d-\\d\\d\\.jsonl\\.gz");
    /** What only describes the network right now, not worth keeping. */
    private static final Set<String> PASSING = Set.of("network_events", "server_status", "server_files", "join_notes", "clipboards");
    /** What restoring a player brings back: one row or a few per player, by uuid. History (logs, punishments) is never rewritten. */
    static final List<String> OF_A_PLAYER = List.of("balances", "levels", "playtime", "player_ranks", "reward_flags", "minigame_stats", "afk_scores",
            "verification", "coin_parties");

    private final PHUWMCCore plugin;
    private volatile String state = "", detail = "", list = "";
    private volatile boolean busy;

    public NetworkBackup(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    private boolean mine() {
        Database db = plugin.database();
        return db != null && db.isOpen() && db.kind() == Database.Kind.MYSQL && plugin.coreSettings().network().isLobby();
    }

    public void start(Network network) {
        if (!mine()) {
            return;
        }
        look();
        network.on("backup", e -> {
            if (e.origin().equals("studio")) {
                run(null);
            }
        });
        network.on("backup-restore", e -> {
            String[] parts = e.data() == null ? new String[0] : e.data().split(":", 2);
            if (parts.length == 2 && e.origin().equals("studio") && e.uuid() != null) {
                restore(network, parts[0], e.uuid(), parts[1]);
            }
        });
        network.statusPart("backup", () -> Map.of("state", state, "detail", detail, "list", list));
        plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            double every = plugin.coreSettings().backupEveryHours(), age = age();
            if (every > 0 && (age < 0 || age >= every)) {
                run(null);
            }
        }, 20L * 60 * 5, 20L * 60 * 60);
    }

    // ---- Making -------------------------------------------------------------------------------

    /** Makes one now; {@code then} runs afterwards (not on the main thread) with the problem, or null. */
    public void run(java.util.function.Consumer<String> then) {
        if (busy) {
            if (then != null) {
                then.accept("A backup is being made already. Try again in a minute.");
            }
            return;
        }
        busy = true;
        state = "running";
        detail = "";
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            String problem = null;
            try (Connection c = plugin.database().apart()) {
                Path file = write(c, plugin.backupsFolder(), LocalDateTime.now());
                prune(plugin.backupsFolder(), plugin.backupsToKeep());
                plugin.getLogger().info("[Backups] Saved a copy of the network's database: data/backups/" + file.getFileName());
                state = "done";
            } catch (IOException | SQLException | RuntimeException e) {
                problem = "The database could not be copied: " + e.getMessage();
                state = "failed";
                detail = problem;
                plugin.getLogger().warning("[Backups] " + problem);
            } finally {
                busy = false;
                look();
            }
            if (then != null) {
                then.accept(problem);
            }
        });
    }

    static Path write(Connection c, Path folder, LocalDateTime when) throws IOException, SQLException {
        Files.createDirectories(folder);
        Path file = folder.resolve("network-" + STAMP.format(when) + ".jsonl.gz");
        Path part = folder.resolve("network-backup.part");
        Gson gson = new Gson();
        boolean auto = c.getAutoCommit();
        c.setAutoCommit(false);
        c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        try (BufferedWriter out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(part)), StandardCharsets.UTF_8))) {
            for (String table : StorageImport.tables()) {
                if (PASSING.contains(table)) {
                    continue;
                }
                try (Statement st = c.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {
                    st.setFetchSize(500);
                    try (ResultSet rs = st.executeQuery("SELECT * FROM " + table)) {
                        ResultSetMetaData md = rs.getMetaData();
                        JsonObject head = new JsonObject();
                        head.addProperty("table", table);
                        JsonArray columns = new JsonArray();
                        for (int i = 1; i <= md.getColumnCount(); i++) {
                            columns.add(md.getColumnName(i));
                        }
                        head.add("columns", columns);
                        out.write(gson.toJson(head));
                        out.newLine();
                        while (rs.next()) {
                            JsonArray row = new JsonArray();
                            for (int i = 1; i <= md.getColumnCount(); i++) {
                                row.add(json(rs.getObject(i)));
                            }
                            out.write(gson.toJson(row));
                            out.newLine();
                        }
                    }
                }
            }
            // The last line says the file is whole.
            out.write("{\"end\":true}");
            out.newLine();
        } finally {
            c.rollback();
            c.setAutoCommit(auto);
        }
        Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
        return file;
    }

    private static JsonElement json(Object value) {
        return switch (value) {
            case null -> JsonNull.INSTANCE;
            case byte[] bytes -> {
                JsonObject o = new JsonObject();
                o.addProperty("base64", Base64.getEncoder().encodeToString(bytes));
                yield o;
            }
            case Boolean b -> new JsonPrimitive(b ? 1 : 0);
            case Number n -> new JsonPrimitive(n);
            default -> new JsonPrimitive(value.toString());
        };
    }

    private static List<Path> all(Path folder) {
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(p -> NAME.matcher(p.getFileName().toString()).matches()).sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    static void prune(Path folder, int keep) throws IOException {
        List<Path> all = all(folder);
        for (int i = 0; i < all.size() - Math.max(1, keep); i++) {
            Files.deleteIfExists(all.get(i));
        }
    }

    private double age() {
        List<Path> all = all(plugin.backupsFolder());
        try {
            return all.isEmpty() ? -1 : (System.currentTimeMillis() - Files.getLastModifiedTime(all.get(all.size() - 1)).toMillis()) / 3_600_000.0;
        } catch (IOException e) {
            return -1;
        }
    }

    /** "name|bytes|time;..." newest first, for the Studio. */
    private void look() {
        List<String> out = new ArrayList<>();
        List<Path> all = all(plugin.backupsFolder());
        for (int i = all.size() - 1; i >= 0 && out.size() < 30; i--) {
            try {
                out.add(all.get(i).getFileName() + "|" + Files.size(all.get(i)) + "|" + Files.getLastModifiedTime(all.get(i)).toMillis());
            } catch (IOException e) {
                // gone meanwhile
            }
        }
        list = String.join(";", out);
    }

    // ---- One player back to how they were -------------------------------------------------------

    /** One table's rows for one player, as they were. */
    record Saved(String table, List<String> columns, List<JsonArray> rows) {
    }

    private void restore(Network network, String ask, UUID id, String name) {
        java.util.function.Consumer<String> no = why -> network.publish("studio", "studio-did", id, ask + ":no:" + why);
        if (!NAME.matcher(name).matches() || !Files.isRegularFile(plugin.backupsFolder().resolve(name))) {
            no.accept("There is no backup with that name.");
            return;
        }
        if (plugin.getServer().getPlayer(id) != null || network.statuses().values().stream().anyMatch(s -> s.online() && s.ids().containsValue(id.toString()))) {
            no.accept("They are online. Their coins and level are in use, so restore them after they have left.");
            return;
        }
        // How things are now is saved first, so a restore can itself be undone.
        run(problem -> {
            if (problem != null) {
                no.accept(problem);
                return;
            }
            try {
                List<Saved> saved = read(plugin.backupsFolder().resolve(name), id.toString());
                int rows = plugin.database().transaction(c -> put(c, id.toString(), saved)).join();
                plugin.getLogger().info("[Backups] The Network Studio put " + id + " back to how they were in " + name + " (" + rows + " rows).");
                network.publish("rank", id, null);
                network.publish("coins", id, null);
                network.publish("studio", "studio-did", id, ask + ":yes:" + (rows == 0 ? "That backup has nothing about them, so nothing was changed."
                        : "Put back to how they were then: coins, level, rank, cosmetics, playtime and game statistics."));
            } catch (IOException | RuntimeException e) {
                no.accept("Nothing was changed: " + (e.getCause() == null ? e : e.getCause()).getMessage());
            }
        });
    }

    static List<Saved> read(Path file, String uuid) throws IOException {
        List<Saved> out = new ArrayList<>();
        boolean whole = false;
        Saved at = null;
        int key = -1;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(file)), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                if (line.startsWith("{\"end\"")) {
                    whole = true;
                } else if (line.startsWith("{")) {
                    JsonObject head = JsonParser.parseString(line).getAsJsonObject();
                    List<String> columns = new ArrayList<>();
                    head.getAsJsonArray("columns").forEach(x -> columns.add(x.getAsString()));
                    at = OF_A_PLAYER.contains(head.get("table").getAsString()) ? new Saved(head.get("table").getAsString(), columns, new ArrayList<>()) : null;
                    key = columns.indexOf("uuid");
                    if (at != null && key >= 0) {
                        out.add(at);
                    }
                } else if (at != null && key >= 0 && line.contains(uuid)) {
                    JsonArray row = JsonParser.parseString(line).getAsJsonArray();
                    if (row.get(key).getAsString().equals(uuid)) {
                        at.rows().add(row);
                    }
                }
            }
        }
        if (!whole) {
            throw new IOException("that backup file is not complete");
        }
        return out;
    }

    static int put(Connection c, String uuid, List<Saved> saved) throws SQLException {
        int n = saved.stream().mapToInt(s -> s.rows().size()).sum();
        if (n == 0) {
            return 0; // someone who was not there yet is not emptied
        }
        for (Saved s : saved) {
            try (PreparedStatement st = c.prepareStatement("DELETE FROM " + s.table() + " WHERE uuid = ?")) {
                st.setString(1, uuid);
                st.executeUpdate();
            }
            String sql = "INSERT INTO " + s.table() + " (" + String.join(", ", s.columns()) + ") VALUES (" + String.join(", ", java.util.Collections.nCopies(s.columns().size(), "?")) + ")";
            for (JsonArray row : s.rows()) {
                try (PreparedStatement st = c.prepareStatement(sql)) {
                    for (int i = 0; i < s.columns().size(); i++) {
                        st.setObject(i + 1, value(row.get(i)));
                    }
                    st.executeUpdate();
                }
            }
        }
        return n;
    }

    private static Object value(JsonElement e) {
        if (e.isJsonNull()) {
            return null;
        }
        if (e.isJsonObject()) {
            return Base64.getDecoder().decode(e.getAsJsonObject().get("base64").getAsString());
        }
        JsonPrimitive p = e.getAsJsonPrimitive();
        if (!p.isNumber()) {
            return p.getAsString();
        }
        String n = p.getAsString();
        return n.matches("-?\\d+") ? (Object) Long.parseLong(n) : (Object) Double.parseDouble(n);
    }
}
