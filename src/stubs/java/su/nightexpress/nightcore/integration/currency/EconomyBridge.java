/* Compile-time stand-in for a class of an optional plugin. Only the members PHUWMC calls, with the
   real signatures; never packaged (the real plugin provides the class at runtime). See build.gradle.kts. */
package su.nightexpress.nightcore.integration.currency;

import su.nightexpress.nightcore.bridge.currency.Currency;

import java.util.UUID;

public class EconomyBridge {
    public static su.nightexpress.nightcore.bridge.currency.EconomyBridgeAPI api() { throw new UnsupportedOperationException(); }
    public static void register(Currency currency) { throw new UnsupportedOperationException(); }
    public static boolean hasCurrency(String id) { throw new UnsupportedOperationException(); }
    public static double getBalance(UUID playerId, String id) { throw new UnsupportedOperationException(); }
}
