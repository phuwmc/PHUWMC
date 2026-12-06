package com.phuwmc.core.integrations;

import su.nightexpress.nightcore.integration.currency.EconomyBridge;

import java.util.UUID;
import java.util.logging.Logger;

/** The only class that calls nightcore itself; loaded only when nightcore is installed. */
final class NightcoreHook {

    private NightcoreHook() {
    }

    static void register(String id, CoinAccess economy, Logger logger) {
        EconomyBridge.register(new NightcoreCurrency(id, economy, logger));
    }

    static void unregister(String id) {
        EconomyBridge.api().unregister(id);
    }

    static boolean registered(String id) {
        return EconomyBridge.hasCurrency(id);
    }

    /** The balance the way a NightExpress plugin reads it (through nightcore's economy bridge). */
    static double balance(String id, UUID player) {
        return EconomyBridge.getBalance(player, id);
    }
}
