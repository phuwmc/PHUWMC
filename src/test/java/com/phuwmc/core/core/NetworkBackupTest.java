package com.phuwmc.core.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The copying itself, on SQLite; the network test does the same on MariaDB. */
class NetworkBackupTest {

    private static final String ANN = "00000000-0000-4000-8000-00000000000a", BOB = "00000000-0000-4000-8000-00000000000b";

    private static void run(Connection c, String... sql) throws SQLException {
        try (Statement st = c.createStatement()) {
            for (String s : sql) {
                st.execute(s);
            }
        }
    }

    private static String one(Connection c, String sql) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    @Test
    void onePlayerIsPutBackAndNobodyElseChanges(@TempDir Path dir) throws Exception {
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve("p.db"));
        db.open();
        Path[] file = new Path[1];
        db.transaction(c -> {
            run(c, "INSERT INTO balances (uuid, coins) VALUES ('" + ANN + "', 500), ('" + BOB + "', 70)",
                    "INSERT INTO reward_flags (uuid, reward, time) VALUES ('" + ANN + "', 'cosmetic:win:lightning', 5)",
                    "INSERT INTO player_ranks (uuid, name, rank_id, tags, updated) VALUES ('" + ANN + "', 'Ann', NULL, NULL, 5)");
            return null;
        }).get();
        try (Connection own = Database.connect("jdbc:sqlite:" + dir.resolve("p.db"))) {
            own.setAutoCommit(true);
            file[0] = NetworkBackup.write(new NoIsolation(own).get(), dir.resolve("b"), LocalDateTime.of(2026, 12, 24, 3, 0, 0));
        }
        assertEquals("network-2026-12-24_03-00-00.jsonl.gz", file[0].getFileName().toString());
        db.transaction(c -> {
            run(c, "UPDATE balances SET coins = 1", "DELETE FROM reward_flags", "INSERT INTO reward_flags (uuid, reward, time) VALUES ('" + ANN + "', 'later', 9)");
            return null;
        }).get();
        int rows = db.transaction(c -> {
            try {
                return NetworkBackup.put(c, ANN, NetworkBackup.read(file[0], ANN));
            } catch (java.io.IOException e) {
                throw new SQLException(e);
            }
        }).get();
        assertEquals(3, rows);
        assertEquals("500", db.query(c -> one(c, "SELECT coins FROM balances WHERE uuid = '" + ANN + "'")).get());
        assertEquals("1", db.query(c -> one(c, "SELECT coins FROM balances WHERE uuid = '" + BOB + "'")).get());
        assertEquals("cosmetic:win:lightning", db.query(c -> one(c, "SELECT GROUP_CONCAT(reward) FROM reward_flags WHERE uuid = '" + ANN + "'")).get());
        db.close();
    }

    /** SQLite does not know "repeatable read"; everything else goes straight through. */
    private record NoIsolation(Connection c) {
        Connection get() {
            return (Connection) java.lang.reflect.Proxy.newProxyInstance(NetworkBackupTest.class.getClassLoader(), new Class<?>[]{Connection.class}, (p, m, args) -> {
                if (m.getName().equals("setTransactionIsolation")) {
                    return null;
                }
                try {
                    return m.invoke(c, args);
                } catch (java.lang.reflect.InvocationTargetException e) {
                    throw e.getCause();
                }
            });
        }
    }

    @Test
    void aFileThatStopsHalfWayIsRefused(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("x.gz");
        try (var out = new java.util.zip.GZIPOutputStream(Files.newOutputStream(file))) {
            out.write("{\"table\":\"balances\",\"columns\":[\"uuid\",\"coins\"]}\n".getBytes());
        }
        assertThrows(java.io.IOException.class, () -> NetworkBackup.read(file, ANN));
    }
}
