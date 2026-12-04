package com.phuwmc.core.economy;

import com.phuwmc.core.core.Database;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class CoinLedgerTest {

    static final long MAX = 1_000_000_000L;
    @TempDir
    Path dir;
    Database db;
    final UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();

    @BeforeEach
    void open() {
        db = new Database(Logger.getAnonymousLogger(), dir.resolve("coins.db"));
        assertTrue(db.open());
    }

    @AfterEach
    void close() {
        db.close();
    }

    long balance(UUID id) throws Exception {
        return db.query(conn -> CoinLedger.balance(conn, id)).get();
    }

    @Test
    void payMovesCoinsAndRefusesWhatIsNotThere() throws Exception {
        db.transaction(conn -> CoinLedger.give(conn, a, 100, MAX, "give", "test", null)).get();
        var paid = db.transaction(conn -> CoinLedger.transfer(conn, a, b, 40, MAX, "test")).get();
        assertEquals(60, paid.fromBalance());
        assertEquals(40, paid.toBalance());
        ExecutionException e = assertThrows(ExecutionException.class,
                () -> db.transaction(conn -> CoinLedger.transfer(conn, a, b, 61, MAX, "test")).get());
        assertEquals(CoinLedger.Failure.NOT_ENOUGH, ((CoinLedger.CoinException) e.getCause()).failure);
        assertEquals(60, balance(a), "a refused payment changes nothing");
        assertEquals(40, balance(b));
        assertThrows(ExecutionException.class, () -> db.transaction(conn -> CoinLedger.transfer(conn, c, a, 1, MAX, "test")).get(),
                "a player with no balance can't pay");
        assertThrows(ExecutionException.class, () -> db.transaction(conn -> CoinLedger.transfer(conn, a, a, 1, MAX, "test")).get(),
                "paying yourself is refused");
        assertThrows(ExecutionException.class, () -> db.transaction(conn -> CoinLedger.transfer(conn, a, b, -5, MAX, "test")).get(),
                "negative amounts are refused");
    }

    @Test
    void theMaximumBalanceIsKeptAndNothingIsLost() throws Exception {
        db.transaction(conn -> CoinLedger.give(conn, a, 100, MAX, "give", "test", null)).get();
        db.transaction(conn -> CoinLedger.give(conn, b, MAX - 10, MAX, "give", "test", null)).get();
        assertThrows(ExecutionException.class, () -> db.transaction(conn -> CoinLedger.transfer(conn, a, b, 11, MAX, "test")).get());
        assertEquals(100, balance(a), "the payer keeps their coins when the receiver is full");
        assertEquals(MAX - 10, balance(b));
    }

    /** Many payments at the same time from one balance: it is never spent twice and no coin appears or disappears. */
    @Test
    void simultaneousPaymentsNeverOverspend() throws Exception {
        db.transaction(conn -> CoinLedger.give(conn, a, 100, MAX, "give", "test", null)).get();
        db.transaction(conn -> CoinLedger.give(conn, b, 50, MAX, "give", "test", null)).get();
        List<CompletableFuture<?>> all = new ArrayList<>();
        AtomicInteger ok = new AtomicInteger(), refused = new AtomicInteger();
        List<Thread> threads = new ArrayList<>();
        for (int t = 0; t < 8; t++) {
            final int n = t;
            Thread th = new Thread(() -> {
                for (int i = 0; i < 100; i++) {
                    UUID from = (n + i) % 3 == 0 ? b : a, to = from == a ? c : a;
                    var f = db.transaction(conn -> CoinLedger.transfer(conn, from, to, 3, MAX, "test"))
                            .whenComplete((r, e) -> (e == null ? ok : refused).incrementAndGet());
                    synchronized (all) {
                        all.add(f);
                    }
                }
            });
            threads.add(th);
            th.start();
        }
        for (Thread th : threads) th.join();
        for (CompletableFuture<?> f : all) {
            try {
                f.get();
            } catch (ExecutionException ignored) {
                // refused payments are expected
            }
        }
        assertEquals(800, ok.get() + refused.get());
        assertTrue(refused.get() > 0, "some payments ran out of coins");
        long total = balance(a) + balance(b) + balance(c);
        assertEquals(150, total, "no coins created or lost");
        assertTrue(balance(a) >= 0 && balance(b) >= 0 && balance(c) >= 0);
        long logged = db.query(conn -> {
            try (var rs = conn.createStatement().executeQuery("SELECT COUNT(*) FROM coin_log WHERE kind='pay'")) {
                return rs.getLong(1);
            }
        }).get();
        assertEquals(ok.get(), logged, "every successful payment is logged, refused ones are not");
    }
}
