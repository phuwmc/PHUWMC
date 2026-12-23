package com.phuwmc.core.core;

import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Brings a server's own data into a new, empty MySQL database: every table of data/phuwmc.db, and the
 * ranks in data/players.yml. Runs once, when the database is empty, on the lobby server (the one with
 * the real data). Both files are left as they are, as a backup; data/moved-to-mysql.txt records it.
 */
public final class StorageImport {

    private StorageImport() {
    }

    /** The tables, in the order they were made (so nothing is read before what it refers to). */
    static List<String> tables() {
        List<String> out = new ArrayList<>();
        Pattern p = Pattern.compile("(?is)^\\s*CREATE\\s+TABLE\\s+(\\w+)");
        for (String[] step : Database.MIGRATIONS) {
            for (String sql : step) {
                Matcher m = p.matcher(sql);
                if (m.find()) {
                    out.add(m.group(1).toLowerCase(Locale.ROOT));
                }
            }
        }
        return out;
    }

    /** Tables that belong to a running network, not to one server's history. */
    private static final List<String> SKIP = List.of("network_events", "server_status", "server_files", "join_notes", "shared_files", "arena_packs", "shared_file_history", "network_flags");

    /** Whether the MySQL database has no players, coins or levels yet. */
    static boolean empty(Connection mysql) throws SQLException {
        for (String t : List.of("players", "balances", "levels", "player_ranks")) {
            try (Statement st = mysql.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + t)) {
                if (rs.next() && rs.getLong(1) > 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Copies this server's data into {@code mysql} if it's empty. Blocks (startup only).
     *
     * @return a line for the console, or null when there was nothing to do
     */
    public static String run(Logger log, Database mysql, Path dataFolder) throws Exception {
        Path sqliteFile = dataFolder.resolve("phuwmc.db");
        Path ranksFile = dataFolder.resolve("players.yml");
        if (!Files.exists(sqliteFile) && !Files.exists(ranksFile)) {
            return null;
        }
        if (!mysql.query(StorageImport::empty).get(30, TimeUnit.SECONDS)) {
            return null;
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        if (Files.exists(sqliteFile)) {
            Database local = new Database(log, sqliteFile);
            if (!local.open()) {
                throw new SQLException("data/phuwmc.db could not be opened, so its data was not brought across");
            }
            try {
                for (String table : tables()) {
                    if (SKIP.contains(table)) {
                        continue;
                    }
                    List<String> columns = new ArrayList<>();
                    List<Object[]> rows = local.query(c -> read(c, table, columns)).get(5, TimeUnit.MINUTES);
                    if (rows.isEmpty()) {
                        continue;
                    }
                    int n = mysql.transaction(c -> write(c, table, columns, rows)).get(10, TimeUnit.MINUTES);
                    counts.put(table, n);
                }
            } finally {
                local.close();
            }
        }
        if (Files.exists(ranksFile)) {
            YamlConfiguration yml = YamlConfiguration.loadConfiguration(ranksFile.toFile());
            var players = yml.getConfigurationSection("players");
            if (players != null) {
                List<Object[]> rows = new ArrayList<>();
                long now = System.currentTimeMillis();
                for (String uuid : players.getKeys(false)) {
                    String rank = players.getString(uuid + ".rank");
                    List<String> tags = players.getStringList(uuid + ".tags");
                    rows.add(new Object[]{uuid, players.getString(uuid + ".name", ""), rank == null || rank.isBlank() ? null : rank.toLowerCase(Locale.ROOT),
                            tags.isEmpty() ? null : String.join(",", tags).toLowerCase(Locale.ROOT), now});
                }
                if (!rows.isEmpty()) {
                    int n = mysql.transaction(c -> write(c, "player_ranks", List.of("uuid", "name", "rank_id", "tags", "updated"), rows))
                            .get(5, TimeUnit.MINUTES);
                    counts.put("player_ranks (from players.yml)", n);
                }
            }
        }
        StringBuilder sb = new StringBuilder("Brought this server's data into the MySQL database: ");
        List<String> parts = new ArrayList<>();
        counts.forEach((t, n) -> parts.add(n + " " + t));
        sb.append(parts.isEmpty() ? "nothing to bring" : String.join(", ", parts));
        sb.append(". data/phuwmc.db and data/players.yml are kept as they were, as a backup.");
        Files.writeString(dataFolder.resolve("moved-to-mysql.txt"), "On " + java.time.LocalDateTime.now() + "\n" + sb + "\n");
        return sb.toString();
    }

    private static List<Object[]> read(Connection c, String table, List<String> columns) throws SQLException {
        List<Object[]> rows = new ArrayList<>();
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT * FROM " + table)) {
            ResultSetMetaData md = rs.getMetaData();
            for (int i = 1; i <= md.getColumnCount(); i++) {
                columns.add(md.getColumnName(i));
            }
            while (rs.next()) {
                Object[] row = new Object[columns.size()];
                for (int i = 0; i < row.length; i++) {
                    row[i] = rs.getObject(i + 1);
                }
                rows.add(row);
            }
        }
        return rows;
    }

    private static int write(Connection c, String table, List<String> columns, List<Object[]> rows) throws SQLException {
        String sql = "INSERT OR IGNORE INTO " + table + " (" + String.join(", ", columns) + ") VALUES ("
                + String.join(", ", java.util.Collections.nCopies(columns.size(), "?")) + ")";
        int n = 0;
        try (PreparedStatement st = c.prepareStatement(sql)) {
            int batch = 0;
            for (Object[] row : rows) {
                for (int i = 0; i < row.length; i++) {
                    st.setObject(i + 1, row[i]);
                }
                st.addBatch();
                if (++batch == 500) {
                    for (int r : st.executeBatch()) {
                        n += Math.max(0, r);
                    }
                    batch = 0;
                }
            }
            if (batch > 0) {
                for (int r : st.executeBatch()) {
                    n += Math.max(0, r);
                }
            }
        }
        return Math.max(n, 0) == 0 ? rows.size() : n;
    }
}
