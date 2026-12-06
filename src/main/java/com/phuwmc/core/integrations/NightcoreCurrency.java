package com.phuwmc.core.integrations;

import com.phuwmc.core.core.Currency;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;

/**
 * PHUWMC coins as a nightcore currency, so NightExpress plugins (ExcellentShop, ExcellentCrates...)
 * can price things in them. Every change goes through PHUWMC's own ledger (data/phuwmc.db), so it is
 * logged in coin_log like /pay and rewards, with kind "nightcore".
 *
 * <p>Loaded only when nightcore is installed (see {@link NightcoreBridge}).
 */
final class NightcoreCurrency implements su.nightexpress.nightcore.bridge.currency.Currency {

    /** How long a plugin calling from the main thread may wait for the database. */
    private static final long WAIT_MS = 3000;

    private final String id;
    private final CoinAccess economy;
    private final Logger logger;

    NightcoreCurrency(String id, CoinAccess economy, Logger logger) {
        this.id = id;
        this.economy = economy;
        this.logger = logger;
    }

    // ---- Names and formatting -----------------------------------------------------------

    @Override
    public boolean isDummy() {
        return false;
    }

    @Override
    public UnaryOperator<String> replacePlaceholders() {
        return s -> s.replace("%currency_id%", id).replace("%currency_name%", getName());
    }

    @Override
    public double floorIfNeeded(double amount) {
        return Math.floor(amount);
    }

    /** Just the number ("1,250"). Required by nightcore 2.16; 2.17 has its own default, which this replaces. */
    @Override
    public String formatValue(double amount) {
        return Currency.number((long) Math.floor(Math.max(0, amount)));
    }

    @Override
    public String format(double amount) {
        return Currency.plain((long) Math.floor(Math.max(0, amount)));
    }

    @Override
    public String applyFormat(String format, double amount) {
        return replacePlaceholders().apply(format).replace("%amount%", format(amount));
    }

    @Override
    public boolean canHandleDecimals() {
        return false;
    }

    @Override
    public boolean canHandleOffline() {
        return true;
    }

    @Override
    public String getOriginalId() {
        return id;
    }

    @Override
    public String getInternalId() {
        return id;
    }

    @Override
    public String getName() {
        return economy.pluralName();
    }

    @Override
    public String getFormat() {
        return "%amount%";
    }

    @Override
    public ItemStack getIcon() {
        ItemStack icon = ItemStack.of(Material.GOLD_NUGGET);
        icon.editMeta(m -> m.itemName(Component.text(getName())));
        return icon;
    }

    // ---- Balances -------------------------------------------------------------------------

    @Override
    public double queryBalance(Player player) {
        return queryBalance(player.getUniqueId());
    }

    @Override
    public double queryBalance(UUID playerId) {
        Long cached = economy.cachedBalance(playerId);
        if (cached != null) {
            return cached;
        }
        return await(economy.balance(playerId), 0L, "read the balance of " + playerId);
    }

    @Override
    public CompletableFuture<Double> queryBalanceAsync(Player player) {
        return queryBalanceAsync(player.getUniqueId());
    }

    @Override
    public CompletableFuture<Double> queryBalanceAsync(UUID playerId) {
        return economy.balance(playerId).handle((bal, e) -> e == null ? bal.doubleValue() : 0D);
    }

    @Override
    public void deposit(Player player, double amount) {
        deposit(player.getUniqueId(), amount);
    }

    @Override
    public void deposit(UUID playerId, double amount) {
        await(depositAsync(playerId, amount), false, "give coins to " + playerId);
    }

    @Override
    public CompletableFuture<Boolean> depositAsync(Player player, double amount) {
        return depositAsync(player.getUniqueId(), amount);
    }

    @Override
    public CompletableFuture<Boolean> depositAsync(UUID playerId, double amount) {
        long coins = (long) Math.floor(amount);
        if (coins <= 0) {
            return CompletableFuture.completedFuture(coins == 0);
        }
        return economy.deposit(playerId, coins, "nightcore", "nightcore", null).handle((bal, e) -> {
            if (e != null) {
                logger.warning("A nightcore plugin's payment of " + coins + " coins to " + playerId + " was refused: " + reason(e));
            }
            return e == null;
        });
    }

    @Override
    public void withdraw(Player player, double amount) {
        withdraw(player.getUniqueId(), amount);
    }

    @Override
    public void withdraw(UUID playerId, double amount) {
        await(withdrawAsync(playerId, amount), false, "take coins from " + playerId);
    }

    @Override
    public CompletableFuture<Boolean> withdrawAsync(Player player, double amount) {
        return withdrawAsync(player.getUniqueId(), amount);
    }

    @Override
    public CompletableFuture<Boolean> withdrawAsync(UUID playerId, double amount) {
        long coins = (long) Math.ceil(amount); // never charge less than the price
        if (coins <= 0) {
            return CompletableFuture.completedFuture(coins == 0);
        }
        return economy.withdraw(playerId, coins, "nightcore", null).handle((bal, e) -> {
            if (e != null) {
                logger.warning("A nightcore plugin tried to take " + coins + " coins from " + playerId + " but it was refused: " + reason(e));
            }
            return e == null;
        });
    }

    // ---- Helpers ------------------------------------------------------------------------

    /** Waits (a short while) for the database, for plugins that ask from the main thread. */
    private <T> T await(CompletableFuture<T> future, T fallback, String what) {
        try {
            return future.get(WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            logger.warning("Could not " + what + " for a nightcore plugin: " + reason(e));
        }
        return fallback;
    }

    private static String reason(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null && (cause instanceof java.util.concurrent.CompletionException
                || cause instanceof java.util.concurrent.ExecutionException)) {
            cause = cause.getCause();
        }
        if (cause instanceof com.phuwmc.core.economy.CoinLedger.CoinException ce) {
            return ce.failure == com.phuwmc.core.economy.CoinLedger.Failure.NOT_ENOUGH ? "not enough coins" : "over max-balance";
        }
        return String.valueOf(cause.getMessage());
    }
}
