package com.phuwmc.core.integrations;

import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.util.List;
import java.util.logging.Logger;

/**
 * Optional WorldGuard support: which regions are at a spot. Used by spawn protection (WorldGuard's
 * flags decide inside its regions), ambient sounds ({@code region:}) and the %region% placeholder.
 * Without WorldGuard everything here answers "no regions" and nothing else changes.
 */
public final class WorldGuardBridge {

    private static volatile boolean active;
    private static volatile Logger logger;

    private WorldGuardBridge() {
    }

    /** Looks for WorldGuard (plugin.yml soft-depends on it, so it is enabled before PHUWMC). */
    public static void start(Plugin plugin) {
        logger = plugin.getLogger();
        active = false;
        Plugin wg = plugin.getServer().getPluginManager().getPlugin("WorldGuard");
        if (wg == null || !wg.isEnabled()) {
            return;
        }
        try {
            var worlds = plugin.getServer().getWorlds();
            if (!worlds.isEmpty()) {
                WorldGuardRegions.at(worlds.getFirst().getSpawnLocation()); // proves the classes link
            }
            active = true;
            plugin.getLogger().info("WorldGuard " + wg.getPluginMeta().getVersion()
                    + " found: its region flags decide building and PvP inside its regions at spawn, ambient sounds can use regions,"
                    + " and %region% shows the region a player is in.");
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().warning("WorldGuard is installed but PHUWMC could not read its regions (" + e
                    + "). PHUWMC works as if it weren't there.");
        }
    }

    public static void stop() {
        active = false;
    }

    public static boolean active() {
        return active;
    }

    /** Region ids at a location, highest priority first (never __global__). Empty without WorldGuard. */
    public static List<String> regionsAt(Location location) {
        if (!active || location == null || location.getWorld() == null) {
            return List.of();
        }
        try {
            return WorldGuardRegions.at(location);
        } catch (RuntimeException | LinkageError e) {
            // A WorldGuard update changed something: stop asking rather than fail on every call.
            active = false;
            Logger log = logger;
            if (log != null) {
                log.warning("Reading WorldGuard regions failed (" + e + "); PHUWMC stops using WorldGuard until the next restart.");
            }
            return List.of();
        }
    }

    /** True if the location is inside any WorldGuard region. */
    public static boolean inAnyRegion(Location location) {
        return !regionsAt(location).isEmpty();
    }

    /** True if the location is inside the region with this id (any letter case). */
    public static boolean inRegion(Location location, String id) {
        for (String r : regionsAt(location)) {
            if (r.equalsIgnoreCase(id)) {
                return true;
            }
        }
        return false;
    }

    // ---- AFK Pool flag (phuwmc-afk-pool) ---------------------------------------------------

    private static volatile boolean poolFlagRegistered;
    private static volatile boolean poolFlagFailed;

    /**
     * Registers PHUWMC's {@code phuwmc-afk-pool} flag. Call from onLoad: WorldGuard only accepts new
     * flags before it enables. Does nothing without WorldGuard. Never changes any region.
     */
    public static void registerPoolFlag(Plugin plugin) {
        logger = plugin.getLogger();
        Plugin wg = plugin.getServer().getPluginManager().getPlugin("WorldGuard");
        if (wg == null) {
            return;
        }
        try {
            String outcome = WorldGuardPoolFlag.register();
            poolFlagRegistered = WorldGuardPoolFlag.registered();
            if (poolFlagRegistered) {
                plugin.getLogger().info("WorldGuard flag " + WorldGuardPoolFlag.NAME + " " + outcome
                        + ": regions with it set to allow count as the AFK Pool (afk.yml pool.source).");
            } else {
                plugin.getLogger().warning("WorldGuard flag " + WorldGuardPoolFlag.NAME + " " + outcome
                        + ". The AFK Pool still works with its /setafkpool area or pool.region.");
            }
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().warning("Could not register the WorldGuard flag " + WorldGuardPoolFlag.NAME + " (" + e
                    + "). The AFK Pool still works with its /setafkpool area or pool.region.");
        }
    }

    /** True if the phuwmc-afk-pool flag is registered with WorldGuard. */
    public static boolean poolFlagAvailable() {
        return active && poolFlagRegistered && !poolFlagFailed;
    }

    /** True if the location is in a WorldGuard region with phuwmc-afk-pool set to allow. */
    public static boolean inPoolFlagRegion(Location location) {
        if (!poolFlagAvailable() || location == null || location.getWorld() == null) {
            return false;
        }
        try {
            return WorldGuardPoolFlag.allowedAt(location);
        } catch (RuntimeException | LinkageError e) {
            poolFlagFailed = true;
            Logger log = logger;
            if (log != null) {
                log.warning("Reading the WorldGuard flag " + WorldGuardPoolFlag.NAME + " failed (" + e
                        + "); the AFK Pool stops using it until the next restart.");
            }
            return false;
        }
    }
}
