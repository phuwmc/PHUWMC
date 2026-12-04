package com.phuwmc.core.playtime;

import com.phuwmc.core.core.Database;
import com.phuwmc.core.economy.CoinLedger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static com.phuwmc.core.core.Durations.MINUTE;
import static org.junit.jupiter.api.Assertions.*;

class PlaytimeStoreTest {

    static final PlaytimeStore.Rules RULES = new PlaytimeStore.Rules(true, 60 * MINUTE, 5, 1, 0.5, 1_000_000_000L);
    @TempDir
    Path dir;

    Database open(String name) {
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve(name));
        assertTrue(db.open());
        return db;
    }

    List<PlaytimeStore.Reward> add(Database db, UUID id, long active, long afk) throws Exception {
        return db.transaction(c -> PlaytimeStore.add(c, id, active, afk, RULES)).get();
    }

    long coins(Database db, UUID id) throws Exception {
        return db.query(c -> CoinLedger.balance(c, id)).get();
    }

    /** The example from the request: 45 minutes, leave, come back, 15 more minutes = 5 coins. */
    @Test
    void partialHoursCarryOverAcrossSessionsAndRestarts() throws Exception {
        UUID p = UUID.randomUUID();
        Database db = open("a.db");
        for (int i = 0; i < 45; i++) assertTrue(add(db, p, MINUTE, 0).isEmpty());
        db.close();
        Database again = open("a.db"); // server restart
        for (int i = 0; i < 14; i++) assertTrue(add(again, p, MINUTE, 0).isEmpty());
        List<PlaytimeStore.Reward> r = add(again, p, MINUTE, 0);
        assertEquals(1, r.size());
        assertEquals(5, r.get(0).amount());
        assertEquals(5, coins(again, p));
        // The next one needs another full hour.
        for (int i = 0; i < 59; i++) assertTrue(add(again, p, MINUTE, 0).isEmpty());
        assertEquals(1, add(again, p, MINUTE, 0).size());
        assertEquals(10, coins(again, p));
        assertEquals(120 * MINUTE, again.query(c -> PlaytimeStore.totals(c, p)).get().totalMs());
        again.close();
    }

    @Test
    void mostlyAfkHoursPayOneCoinButStillCount() throws Exception {
        UUID p = UUID.randomUUID();
        Database db = open("b.db");
        add(db, p, 20 * MINUTE, 0);
        List<PlaytimeStore.Reward> r = add(db, p, 0, 40 * MINUTE);
        assertEquals(1, r.size());
        assertTrue(r.get(0).afk());
        assertEquals(1, coins(db, p));
        add(db, p, 40 * MINUTE, 0);
        r = add(db, p, 0, 20 * MINUTE);
        assertEquals(5, r.get(0).amount(), "20 of 60 minutes AFK is not mostly AFK");
        assertEquals(6, coins(db, p));
        var totals = db.query(c -> PlaytimeStore.totals(c, p)).get();
        assertEquals(120 * MINUTE, totals.totalMs(), "AFK time counts towards playtime");
        assertEquals(60 * MINUTE, totals.afkMs());
        db.close();
    }

    @Test
    void severalHoursAtOnceAndTheLeaderboard() throws Exception {
        UUID p = UUID.randomUUID(), q = UUID.randomUUID();
        Database db = open("c.db");
        assertEquals(3, add(db, p, 3 * 60 * MINUTE + 5 * MINUTE, 0).size());
        assertEquals(15, coins(db, p));
        add(db, q, 10 * MINUTE, 0);
        db.query(c -> c.createStatement().executeUpdate("INSERT INTO players(uuid,name,name_lower) VALUES('" + p + "','Phuw','phuw')")).get();
        var top = db.query(c -> PlaytimeStore.top(c, 0, 10)).get();
        assertEquals(2, top.size());
        assertEquals("Phuw", top.get(0).name());
        assertEquals(q.toString(), top.get(1).name(), "unknown names fall back to the UUID");
        assertEquals(2, db.query(c -> PlaytimeStore.position(c, q)).get());
        db.close();
    }
}
