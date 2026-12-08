package com.phuwmc.core.challenges;

import com.phuwmc.core.core.Database;
import com.phuwmc.core.core.RewardFlags;
import com.phuwmc.core.economy.CoinLedger;
import com.phuwmc.core.levels.LevelCurve;
import com.phuwmc.core.levels.Progression;
import com.phuwmc.core.levels.XpLedger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class ChallengeRewardTest {

    static final Progression.Context CTX = new Progression.Context(true, 1_000_000_000L, true,
            LevelCurve.defaults(), 0, 0, false, Map.of());

    @TempDir
    Path dir;

    @Test
    void oneEventPaysOnceEvenIfTwoClaimsRun() throws Exception {
        Database db = open("once.db");
        UUID winner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        String event = UUID.randomUUID().toString();
        CompletableFuture<ChallengeRewards.Result> first = db.transaction(c ->
                ChallengeRewards.pay(c, winner, event, 50, 20, 0, CTX));
        CompletableFuture<ChallengeRewards.Result> second = db.transaction(c ->
                ChallengeRewards.pay(c, other, event, 50, 20, 0, CTX));
        ChallengeRewards.Result a = first.get();
        ChallengeRewards.Result b = second.get();
        assertTrue(a.paid() ^ b.paid(), "exactly one claim pays");
        ChallengeRewards.Result paid = a.paid() ? a : b;
        UUID paidTo = a.paid() ? winner : other;
        UUID unpaid = a.paid() ? other : winner;
        assertEquals(20, paid.coins());
        assertEquals(50, paid.xp());
        assertEquals(20, db.query(c -> CoinLedger.balance(c, paidTo)).get());
        assertEquals(0, db.query(c -> CoinLedger.balance(c, unpaid)).get());
        assertEquals(50, db.query(c -> XpLedger.get(c, paidTo).xp()).get());
        assertEquals(0, db.query(c -> XpLedger.get(c, unpaid).xp()).get());
        assertTrue(db.query(c -> RewardFlags.has(c, ChallengeRewards.EVENT, "challenge:" + event)).get());
        assertTrue(db.query(c -> RewardFlags.has(c, paidTo, "challenge:" + event)).get());
        assertFalse(db.query(c -> RewardFlags.has(c, unpaid, "challenge:" + event)).get());
        long rows = db.query(c -> {
            try (var rs = c.createStatement().executeQuery("SELECT COUNT(*) FROM coin_log WHERE kind='challenge'")) {
                return rs.getLong(1);
            }
        }).get();
        assertEquals(1, rows);
        db.close();
    }

    @Test
    void bonusXpStacksOnTheGuaranteedAmount() throws Exception {
        Database db = open("xp.db");
        UUID winner = UUID.randomUUID();
        ChallengeRewards.Result paid = db.transaction(c ->
                ChallengeRewards.pay(c, winner, "bonus", 50, 0, 30, CTX)).get();
        assertTrue(paid.paid());
        assertEquals(0, paid.coins());
        assertEquals(80, paid.xp());
        assertEquals(80, db.query(c -> XpLedger.get(c, winner).xp()).get());
        db.close();
    }

    @Test
    void aRolledBackPayoutCanBePaidLaterAndACommittedOneCannot() throws Exception {
        Database db = open("rollback.db");
        UUID winner = UUID.randomUUID();
        var failing = db.transaction(c -> {
            ChallengeRewards.pay(c, winner, "again", 50, 10, 0, CTX);
            throw new SQLException("disk full");
        });
        assertThrows(Exception.class, failing::get);
        assertEquals(0, db.query(c -> CoinLedger.balance(c, winner)).get());
        assertFalse(db.query(c -> RewardFlags.has(c, ChallengeRewards.EVENT, "challenge:again")).get());
        ChallengeRewards.Result paid = db.transaction(c ->
                ChallengeRewards.pay(c, winner, "again", 50, 10, 0, CTX)).get();
        assertTrue(paid.paid());
        assertEquals(10, paid.coins());
        ChallengeRewards.Result twice = db.transaction(c ->
                ChallengeRewards.pay(c, winner, "again", 50, 10, 0, CTX)).get();
        assertFalse(twice.paid());
        assertEquals(10, db.query(c -> CoinLedger.balance(c, winner)).get());
        assertEquals(50, db.query(c -> XpLedger.get(c, winner).xp()).get());
        db.close();
    }

    private Database open(String name) {
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve(name));
        assertTrue(db.open());
        return db;
    }
}
