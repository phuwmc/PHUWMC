package com.phuwmc.core.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataResetTest {

    @TempDir
    Path dir;

    @Test
    void readsTheParts() {
        assertEquals(List.of("coins", "levels", "cosmetics", "kits", "stats", "quests", "parkour"), DataReset.parse(List.of("all")));
        assertEquals(List.of("coins", "levels"), DataReset.parse(List.of("levels,coins")));
        assertEquals(List.of("coins", "stats", "playtime"), DataReset.parse(List.of("playtime", "coins", "STATS")));
        assertNull(DataReset.parse(List.of("coins", "homes")), "an unknown part is refused");
        for (String id : DataReset.ALL) {
            assertTrue(DataReset.part(id) != null, id + " in all is a part");
        }
    }

    private static long count(Database db, String sql) throws Exception {
        return db.query(c -> {
            try (var st = c.createStatement(); var rs = st.executeQuery(sql)) {
                return rs.getLong(1);
            }
        }).get();
    }

    @Test
    void wipesWhatWasChosenAtTheNextStartAndKeepsACopy() throws Exception {
        Path data = dir.resolve("data");
        Database db = new Database(Logger.getAnonymousLogger(), data.resolve("phuwmc.db"));
        assertTrue(db.open());
        db.query(c -> {
            try (var s = c.createStatement()) {
            s.executeUpdate("INSERT INTO balances(uuid, coins) VALUES('a', 500), ('b', 20)");
            s.executeUpdate("INSERT INTO coin_log(time, kind, to_uuid, amount, actor) VALUES(1, 'pay', 'a', 500, 'CONSOLE')");
            s.executeUpdate("INSERT INTO levels(uuid, xp, level, carry_ms, backfilled) VALUES('a', 9000, 12, 5000, 0)");
            s.executeUpdate("INSERT INTO xp_log(time, uuid, amount, source) VALUES(1, 'a', 9000, 'play')");
            s.executeUpdate("INSERT INTO reward_flags(uuid, reward, time) VALUES('a', 'level:10', 1), ('a', 'cosmetic:win:lightning', 1),"
                    + " ('a', 'cosmetic-chosen:win:lightning', 1), ('a', 'turfwars-kit:infiltrator', 1), ('a', 'verification', 1),"
                    + " ('a', 'first-join', 1), ('a', 'cosmetic-given:tag:og', 1)");
            s.executeUpdate("INSERT INTO minigame_stats(uuid, game, wins) VALUES('a', 'party', 3)");
            s.executeUpdate("INSERT INTO playtime(uuid, total_ms) VALUES('a', 3600000)");
            s.executeUpdate("INSERT INTO homes(uuid, name, world, x, y, z, yaw, pitch, created) VALUES('a', 'base', 'world', 0, 64, 0, 0, 0, 1)");
            }
            return null;
        }).get();

        DataReset.schedule(data, DataReset.parse(List.of("all")), "Owner");
        assertEquals(DataReset.ALL, DataReset.pending(data));
        assertNull(DataReset.applyPending(Logger.getAnonymousLogger(), db, data, "lobby"));

        assertTrue(DataReset.pending(data).isEmpty(), "done once, then the waiting file is gone");
        try (var files = Files.list(data.resolve("backups"))) {
            assertEquals(1, files.count(), "a copy of the database from before");
        }
        assertEquals(0, count(db, "SELECT SUM(coins) FROM balances"));
        assertEquals(2, count(db, "SELECT COUNT(*) FROM balances"), "balance rows stay, so the starting balance isn't paid again");
        assertEquals(0, count(db, "SELECT COUNT(*) FROM coin_log"));
        assertEquals(0, count(db, "SELECT xp FROM levels WHERE uuid='a'"));
        assertEquals(1, count(db, "SELECT level FROM levels WHERE uuid='a'"));
        assertEquals(1, count(db, "SELECT backfilled FROM levels WHERE uuid='a'"), "old playtime is not turned into XP again");
        assertEquals(0, count(db, "SELECT COUNT(*) FROM xp_log"));
        assertEquals(0, count(db, "SELECT COUNT(*) FROM minigame_stats"));
        assertEquals(3, count(db, "SELECT COUNT(*) FROM reward_flags"), "only verification, first join and the tag given by hand are left");
        assertEquals("done", DataReset.last(data).replaceFirst(".*: ", ""));
        assertEquals(1, count(db, "SELECT COUNT(*) FROM reward_flags WHERE reward='verification'"));
        assertEquals(1, count(db, "SELECT COUNT(*) FROM playtime"), "playtime is only wiped when named");
        assertEquals(1, count(db, "SELECT COUNT(*) FROM homes"), "homes are never touched");

        // Nothing waiting: a start changes nothing.
        DataReset.applyPending(Logger.getAnonymousLogger(), db, data, "lobby");
        assertEquals(1, count(db, "SELECT COUNT(*) FROM playtime"));
        db.close();
    }

    @Test
    void cancelling() throws Exception {
        Path data = dir.resolve("data");
        DataReset.schedule(data, List.of("coins"), "Owner");
        assertEquals(List.of("coins"), DataReset.pending(data));
        assertTrue(DataReset.cancel(data));
        assertFalse(DataReset.cancel(data));
        assertTrue(DataReset.pending(data).isEmpty());
    }
}
