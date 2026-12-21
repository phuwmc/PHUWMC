package com.phuwmc.core.core;

import com.phuwmc.core.ranks.PlayerRankStore;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The shared database on real MySQL and MariaDB servers (CI starts both; set PHUWMC_TEST_MYSQL to
 * "host:port/database,..." to run these anywhere else). Each run starts from an empty database.
 */
class MySqlStorageTest {

    @TempDir
    Path dir;

    private static List<String[]> servers() {
        String env = System.getenv("PHUWMC_TEST_MYSQL");
        List<String[]> out = new ArrayList<>();
        if (env == null || env.isBlank()) {
            return out;
        }
        for (String one : env.split(",")) {
            String[] hostDb = one.trim().split("/", 2);
            String[] hostPort = hostDb[0].split(":");
            out.add(new String[]{hostPort[0], hostPort.length > 1 ? hostPort[1] : "3306", hostDb[1]});
        }
        return out;
    }

    private static Database open(String[] s, Path local) throws Exception {
        Database db = Database.mysql(Logger.getAnonymousLogger(), local, s[0], Integer.parseInt(s[1]), s[2],
                System.getenv("PHUWMC_TEST_MYSQL_USER"), System.getenv("PHUWMC_TEST_MYSQL_PASSWORD"));
        // Start clean: drop everything a previous test made.
        Database wipe = Database.mysql(Logger.getAnonymousLogger(), local, s[0], Integer.parseInt(s[1]), s[2],
                System.getenv("PHUWMC_TEST_MYSQL_USER"), System.getenv("PHUWMC_TEST_MYSQL_PASSWORD"));
        assertTrue(wipe.open(), "can connect to " + s[0] + ":" + s[1]);
        wipe.query(c -> {
            List<String> tables = new ArrayList<>();
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SHOW TABLES")) {
                while (rs.next()) {
                    tables.add(rs.getString(1));
                }
            }
            try (Statement st = c.createStatement()) {
                for (String t : tables) {
                    st.execute("DROP TABLE " + t);
                }
            }
            return null;
        }).get();
        wipe.close();
        assertTrue(db.open(), "the schema is made on " + s[0] + ":" + s[1]);
        return db;
    }

    @Test
    void everyKindOfStatementWorks() throws Exception {
        List<String[]> all = servers();
        Assumptions.assumeFalse(all.isEmpty(), "no MySQL server to test with (PHUWMC_TEST_MYSQL)");
        for (String[] s : all) {
            Database db = open(s, dir.resolve("phuwmc.db"));
            String u = UUID.randomUUID().toString();
            // Upserts: the minigame statistics (the streak and best streak read the old values), AFK score, coin parties.
            for (int i = 0; i < 3; i++) {
                int won = i < 2 ? 1 : 0;
                db.transaction(c -> {
                    try (PreparedStatement ps = c.prepareStatement(
                            "INSERT INTO minigame_stats (uuid, game, played, wins, losses, kills, deaths, streak, best_streak, play_ms, top3, best_score,"
                                    + " best_killstreak, longest_hit, captures) VALUES (?, 'sumo', 1, ?, 0, 0, 0, ?, ?, 0, 0, 0, 0, 0, 0)"
                                    + " ON CONFLICT(uuid, game) DO UPDATE SET played = played + 1, wins = wins + excluded.wins,"
                                    + " best_streak = MAX(best_streak, CASE WHEN excluded.wins = 1 THEN streak + 1 ELSE 0 END),"
                                    + " streak = CASE WHEN excluded.wins = 1 THEN streak + 1 ELSE 0 END")) {
                        ps.setString(1, u);
                        ps.setInt(2, won);
                        ps.setInt(3, won);
                        ps.setInt(4, won);
                        ps.executeUpdate();
                    }
                    return null;
                }).get();
            }
            int[] stats = db.query(c -> {
                try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(
                        "SELECT played, wins, streak, best_streak FROM minigame_stats WHERE game = 'sumo'")) {
                    rs.next();
                    return new int[]{rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getInt(4)};
                }
            }).get();
            assertEquals("3 2 0 2", stats[0] + " " + stats[1] + " " + stats[2] + " " + stats[3], s[0] + ":" + s[1] + " streaks");
            for (int n : new int[]{5, -9, 3}) {
                // The same two statements as CoinPartyModule.add.
                db.query(c -> {
                    try (PreparedStatement ps = c.prepareStatement("INSERT INTO coin_parties (uuid, count) VALUES (?, MAX(0, ?))"
                            + " ON CONFLICT(uuid) DO UPDATE SET count = MAX(0, count + excluded.count)")) {
                        ps.setString(1, u);
                        ps.setInt(2, n);
                        ps.executeUpdate();
                    }
                    if (n < 0) {
                        try (PreparedStatement ps = c.prepareStatement("UPDATE coin_parties SET count = MAX(0, count + ?) WHERE uuid = ?")) {
                            ps.setInt(1, n);
                            ps.setString(2, u);
                            ps.executeUpdate();
                        }
                    }
                    return null;
                }).get();
            }
            assertEquals(3, (int) db.query(c -> one(c, "SELECT count FROM coin_parties")).get(), "coin parties never go below 0");
            // INSERT OR IGNORE, and the id of a new row.
            assertEquals(1, (int) db.query(c -> RewardFlags.claim(c, UUID.fromString(u), "first-join") ? 1 : 0).get());
            assertEquals(0, (int) db.query(c -> RewardFlags.claim(c, UUID.fromString(u), "first-join") ? 1 : 0).get(), "once only");
            long id = db.query(c -> {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO reports (reporter, reporter_name, target, target_name, reason, created)"
                        + " VALUES (?, 'A', ?, 'B', 'a long reason " + "x".repeat(400) + "', 1)")) {
                    ps.setString(1, u);
                    ps.setString(2, u);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        keys.next();
                        return keys.getLong(1);
                    }
                }
            }).get();
            assertTrue(id > 0, "a new row's id comes back");
            db.close();
        }
    }

    @Test
    void aServersDataAndRanksComeAcross() throws Exception {
        List<String[]> all = servers();
        Assumptions.assumeFalse(all.isEmpty(), "no MySQL server to test with (PHUWMC_TEST_MYSQL)");
        // An existing server: coins, a coin log, a level and a rank in players.yml.
        Path data = dir.resolve("data");
        Files.createDirectories(data);
        Database local = new Database(Logger.getAnonymousLogger(), data.resolve("phuwmc.db"));
        assertTrue(local.open());
        String steve = "11111111-1111-4111-8111-111111111111";
        local.query(c -> {
            try (Statement st = c.createStatement()) {
                st.executeUpdate("INSERT INTO players (uuid, name, name_lower, last_seen) VALUES ('" + steve + "', 'Steve', 'steve', 5)");
                st.executeUpdate("INSERT INTO balances (uuid, coins) VALUES ('" + steve + "', 1175)");
                st.executeUpdate("INSERT INTO coin_log (time, kind, to_uuid, amount, actor) VALUES (1, 'give', '" + steve + "', 1100, 'CONSOLE')");
                st.executeUpdate("INSERT INTO levels (uuid, xp, level) VALUES ('" + steve + "', 900, 4)");
            }
            return null;
        }).get();
        local.close();
        Files.writeString(data.resolve("players.yml"), "players:\n  " + steve + ":\n    name: Steve\n    rank: Patron\n    tags: [bt]\n");
        for (String[] s : all) {
            Files.deleteIfExists(data.resolve("moved-to-mysql.txt"));
            Database db = open(s, data.resolve("phuwmc.db"));
            String line = StorageImport.run(Logger.getAnonymousLogger(), db, data);
            assertTrue(line != null && line.contains("1 balances") && line.contains("player_ranks"), line);
            assertEquals(1175, (int) db.query(c -> one(c, "SELECT coins FROM balances")).get());
            assertEquals(1, (int) db.query(c -> one(c, "SELECT COUNT(*) FROM coin_log")).get());
            assertEquals(null, StorageImport.run(Logger.getAnonymousLogger(), db, data), "only once: the database isn't empty now");
            // Ranks come from the shared table; a change made by "another server" is read again with refresh.
            PlayerRankStore store = new PlayerRankStore(data.resolve("players-copy.yml"), new AsyncWriter(Logger.getAnonymousLogger()));
            List<UUID> told = new ArrayList<>();
            store.useDatabase(db, told::add);
            store.load();
            assertEquals("patron", store.get(UUID.fromString(steve)).orElseThrow().rankId());
            assertEquals(List.of("bt"), store.tags(UUID.fromString(steve)));
            UUID alex = UUID.randomUUID();
            store.set(alex, "Alex", "staff");
            db.query(c -> null).get(); // the save is queued before this
            Thread.sleep(200);
            assertEquals(List.of(alex), told, "the other servers are told about the change");
            db.query(c -> {
                try (Statement st = c.createStatement()) {
                    st.executeUpdate("UPDATE player_ranks SET rank_id = 'manager' WHERE uuid = '" + steve + "'");
                }
                return null;
            }).get();
            store.refresh(UUID.fromString(steve)).get();
            assertEquals("manager", store.get(UUID.fromString(steve)).orElseThrow().rankId());
            db.close();
        }
    }

    private static int one(Connection c, String sql) throws java.sql.SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
