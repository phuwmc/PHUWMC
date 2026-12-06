package com.phuwmc.core.integrations;

import org.bukkit.plugin.Plugin;

import java.util.UUID;

/**
 * Optional nightcore support. nightcore is the library NightExpress's plugins run on (ExcellentShop,
 * ExcellentCrates, ...). Its "economy bridge" lets those plugins use any registered currency; PHUWMC
 * registers its coins there, so shops and crates can be priced in PHUWMC coins. Without nightcore,
 * nothing here does anything.
 */
public final class NightcoreBridge {

    private static volatile String registeredId;
    /** The last id announced in the log, so a reload doesn't repeat the same line. */
    private static volatile String announced;

    private NightcoreBridge() {
    }

    /** Registers (or re-registers) PHUWMC coins with nightcore, as economy.yml says. */
    public static void start(Plugin plugin, CoinAccess economy, boolean enabled, String id) {
        stop();
        Plugin nightcore = plugin.getServer().getPluginManager().getPlugin("nightcore");
        if (nightcore == null || !nightcore.isEnabled() || !enabled) {
            return;
        }
        try {
            NightcoreHook.register(id, economy, plugin.getLogger());
            registeredId = id;
            if (id.equals(announced)) {
                return;
            }
            announced = id;
            plugin.getLogger().info("nightcore " + nightcore.getPluginMeta().getVersion() + " found: PHUWMC coins are the currency '"
                    + id + "' for NightExpress plugins (ExcellentShop, ExcellentCrates...).");
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().warning("nightcore is installed but PHUWMC coins could not be added to it (" + e
                    + "). Everything else works as normal.");
        }
    }

    /** Takes PHUWMC coins out of nightcore again (on reload or shutdown). */
    public static void stop() {
        String id = registeredId;
        registeredId = null;
        if (id == null) {
            return;
        }
        try {
            NightcoreHook.unregister(id);
        } catch (RuntimeException | LinkageError ignored) {
            // nightcore already shut down: nothing to take out.
        }
    }

    /** The currency id PHUWMC coins have in nightcore, or null if they aren't registered. */
    public static String id() {
        String id = registeredId;
        try {
            return id != null && NightcoreHook.registered(id) ? id : null;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** A balance read back through nightcore (what NightExpress plugins see), or null. */
    public static Double balance(UUID player) {
        String id = id();
        if (id == null) {
            return null;
        }
        try {
            return NightcoreHook.balance(id, player);
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }
}
