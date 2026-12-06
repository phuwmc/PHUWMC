package com.phuwmc.core.integrations;

import com.phuwmc.core.economy.CoinLedger;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

/** PHUWMC coins as nightcore sees them, against a fake ledger with the same rules as CoinLedger. */
class NightcoreCurrencyTest {

    private static final UUID ONLINE = UUID.randomUUID(), OFFLINE = UUID.randomUUID();

    /** Balances in memory; refuses like the real ledger (not enough / over the max). */
    static final class FakeCoins implements CoinAccess {
        final Map<UUID, Long> db = new HashMap<>();
        final Map<UUID, Long> cache = new HashMap<>();
        final List<String> log = new ArrayList<>();
        long max = 1_000;

        @Override
        public Long cachedBalance(UUID id) {
            return cache.get(id);
        }

        @Override
        public CompletableFuture<Long> balance(UUID id) {
            return CompletableFuture.supplyAsync(() -> db.getOrDefault(id, 0L));
        }

        @Override
        public CompletableFuture<Long> deposit(UUID id, long amount, String kind, String actor, String note) {
            return CompletableFuture.supplyAsync(() -> {
                long now = db.getOrDefault(id, 0L);
                if (now + amount > max) {
                    throw new java.util.concurrent.CompletionException(new CoinLedger.CoinException(CoinLedger.Failure.TOO_RICH));
                }
                db.put(id, now + amount);
                log.add(kind + " +" + amount);
                return now + amount;
            });
        }

        @Override
        public CompletableFuture<Long> withdraw(UUID id, long amount, String kind, String note) {
            return CompletableFuture.supplyAsync(() -> {
                long now = db.getOrDefault(id, 0L);
                if (now < amount) {
                    throw new java.util.concurrent.CompletionException(new CoinLedger.CoinException(CoinLedger.Failure.NOT_ENOUGH));
                }
                db.put(id, now - amount);
                log.add(kind + " -" + amount);
                return now - amount;
            });
        }

        @Override
        public String pluralName() {
            return "Coins";
        }
    }

    private final FakeCoins coins = new FakeCoins();
    private final List<String> warnings = new ArrayList<>();
    private final NightcoreCurrency currency = new NightcoreCurrency("phuwmc_coins", coins, logger());

    private Logger logger() {
        Logger l = Logger.getAnonymousLogger();
        l.setUseParentHandlers(false);
        l.addHandler(new Handler() {
            @Override
            public void publish(LogRecord r) {
                warnings.add(r.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        return l;
    }

    @Test
    void namesAndFormat() {
        com.phuwmc.core.core.Currency.update(com.phuwmc.core.core.Currency.DEFAULT_SYMBOL,
                com.phuwmc.core.core.Currency.DEFAULT_FORMAT, "Coin", "Coins"); // other tests change it
        assertEquals("phuwmc_coins", currency.getInternalId());
        assertEquals("phuwmc_coins", currency.getOriginalId());
        assertEquals("Coins", currency.getName());
        assertFalse(currency.isDummy());
        assertFalse(currency.canHandleDecimals());
        assertTrue(currency.canHandleOffline());
        assertEquals("1,250 Coins", currency.format(1250.9));
        assertEquals("1 Coin", currency.format(1));
        assertEquals("1,250", currency.formatValue(1250.9));
        assertEquals("Price: 5 Coins (phuwmc_coins)", currency.applyFormat("Price: %amount% (%currency_id%)", 5));
        assertEquals(3.0, currency.floorIfNeeded(3.7));
    }

    @Test
    void balanceUsesTheCacheForOnlinePlayersAndTheDatabaseOtherwise() throws Exception {
        coins.cache.put(ONLINE, 40L);
        coins.db.put(ONLINE, 999L); // the cache wins for online players (it is kept up to date)
        coins.db.put(OFFLINE, 70L);
        assertEquals(40.0, currency.queryBalance(ONLINE));
        assertEquals(70.0, currency.queryBalance(OFFLINE));
        assertEquals(70.0, currency.queryBalanceAsync(OFFLINE).get());
    }

    @Test
    void depositAndWithdrawGoThroughTheLedger() throws Exception {
        coins.db.put(OFFLINE, 100L);
        assertTrue(currency.depositAsync(OFFLINE, 25.9).get()); // whole coins only: 25
        assertEquals(125L, coins.db.get(OFFLINE));
        assertTrue(currency.withdrawAsync(OFFLINE, 10.2).get()); // never charges less than the price: 11
        assertEquals(114L, coins.db.get(OFFLINE));
        currency.deposit(OFFLINE, 6);   // the main-thread versions wait for the database
        currency.withdraw(OFFLINE, 20);
        assertEquals(100L, coins.db.get(OFFLINE));
        assertEquals(List.of("nightcore +25", "nightcore -11", "nightcore +6", "nightcore -20"), coins.log);
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    @Test
    void refusalsChangeNothingAndAreLogged() throws Exception {
        coins.db.put(OFFLINE, 10L);
        assertFalse(currency.withdrawAsync(OFFLINE, 11).get());
        assertFalse(currency.depositAsync(OFFLINE, 5_000).get());
        currency.withdraw(OFFLINE, 50);
        assertEquals(10L, coins.db.get(OFFLINE));
        assertEquals(3, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("not enough coins"), warnings.toString());
        assertTrue(warnings.get(1).contains("over max-balance"), warnings.toString());
    }

    @Test
    void zeroOrNegativeAmountsDoNothing() throws Exception {
        assertTrue(currency.depositAsync(OFFLINE, 0).get());
        assertFalse(currency.withdrawAsync(OFFLINE, -3).get());
        assertTrue(coins.log.isEmpty());
    }
}
