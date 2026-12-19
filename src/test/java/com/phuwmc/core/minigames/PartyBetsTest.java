package com.phuwmc.core.minigames;

import com.phuwmc.core.core.Database;
import com.phuwmc.core.economy.CoinLedger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class PartyBetsTest {

    @TempDir
    Path dir;

    @Test
    void realCoinBetsMoveCoinsOnceAndNeverLoseThem() throws Exception {
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve("bets.db"));
        assertTrue(db.open());
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        db.transaction(c -> {
            CoinLedger.give(c, a, 1000, Long.MAX_VALUE, "test", "CONSOLE", null);
            CoinLedger.give(c, b, 1000, Long.MAX_VALUE, "test", "CONSOLE", null);
            return null;
        }).get();

        assertEquals(900, db.transaction(c -> PartyBets.stake(c, a, 100, Long.MAX_VALUE)).get(), "the stake leaves the balance");
        assertEquals(750, db.transaction(c -> PartyBets.stake(c, a, 250, Long.MAX_VALUE)).get(), "a new bet only moves the difference");
        assertEquals(950, db.transaction(c -> PartyBets.stake(c, a, 50, Long.MAX_VALUE)).get(), "a lower bet gives the rest back");
        ExecutionException broke = assertThrows(ExecutionException.class, () -> db.transaction(c -> PartyBets.stake(c, b, 5000, Long.MAX_VALUE)).get());
        assertInstanceOf(CoinLedger.CoinException.class, broke.getCause());
        assertEquals(1000, db.query(c -> CoinLedger.balance(c, b)).get(), "an unaffordable bet changes nothing");

        assertEquals(1050, db.transaction(c -> PartyBets.settle(c, a, 100, "won")).get(), "a winning bet of 50 pays 100");
        assertEquals(-1, db.transaction(c -> PartyBets.settle(c, a, 100, "won")).get(), "and never twice");
        assertEquals(1050, db.query(c -> CoinLedger.balance(c, a)).get());

        db.transaction(c -> PartyBets.stake(c, b, 300, Long.MAX_VALUE)).get();
        assertEquals(700, db.transaction(c -> PartyBets.settle(c, b, 0, "lost")).get(), "a lost bet keeps the stake");

        db.transaction(c -> PartyBets.stake(c, b, 200, Long.MAX_VALUE)).get();
        assertEquals(200, db.transaction(c -> PartyBets.refund(c, b)).get());
        assertEquals(0, db.transaction(c -> PartyBets.refund(c, b)).get(), "refunded once");
        assertEquals(700, db.query(c -> CoinLedger.balance(c, b)).get());

        db.transaction(c -> PartyBets.stake(c, a, 40, Long.MAX_VALUE)).get();
        db.transaction(c -> PartyBets.stake(c, b, 60, Long.MAX_VALUE)).get();
        assertEquals(2, db.transaction(PartyBets::refundAll).get(), "bets left by a stopped server come back");
        assertEquals(1050, db.query(c -> CoinLedger.balance(c, a)).get());
        assertEquals(700, db.query(c -> CoinLedger.balance(c, b)).get());
        db.close();
    }
}
