/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package su.nightexpress.nightcore.bridge.currency;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.UnaryOperator;

/**
 * nightcore's currency: its abstract methods in 2.16 (the version on Modrinth for 26.3) and 2.17.
 * formatValue is abstract in 2.16 and a default method in 2.17, so PHUWMC implements it for both.
 */
public interface Currency {
    boolean isDummy();
    String formatValue(double amount);
    UnaryOperator<String> replacePlaceholders();
    double floorIfNeeded(double amount);
    String format(double amount);
    String applyFormat(String format, double amount);
    double queryBalance(Player player);
    double queryBalance(UUID playerId);
    CompletableFuture<Double> queryBalanceAsync(Player player);
    CompletableFuture<Double> queryBalanceAsync(UUID playerId);
    void deposit(Player player, double amount);
    void deposit(UUID playerId, double amount);
    CompletableFuture<Boolean> depositAsync(Player player, double amount);
    CompletableFuture<Boolean> depositAsync(UUID playerId, double amount);
    void withdraw(Player player, double amount);
    void withdraw(UUID playerId, double amount);
    CompletableFuture<Boolean> withdrawAsync(Player player, double amount);
    CompletableFuture<Boolean> withdrawAsync(UUID playerId, double amount);
    boolean canHandleDecimals();
    boolean canHandleOffline();
    String getOriginalId();
    String getInternalId();
    String getName();
    String getFormat();
    ItemStack getIcon();
}
