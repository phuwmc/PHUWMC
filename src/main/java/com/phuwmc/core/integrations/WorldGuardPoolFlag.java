package com.phuwmc.core.integrations;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.flags.registry.FlagConflictException;
import com.sk89q.worldguard.protection.flags.registry.FlagRegistry;
import org.bukkit.Location;

/**
 * The AFK Pool's own WorldGuard flag, {@code phuwmc-afk-pool} (a StateFlag, default deny). A region
 * where it is set to allow ({@code /rg flag <region> phuwmc-afk-pool allow}) counts as the AFK Pool.
 * WorldGuard Extra Flags Plus has no AFK flag, so PHUWMC registers this one itself.
 *
 * Only {@link WorldGuardBridge} calls this class, after checking WorldGuard is installed, so PHUWMC
 * runs fine without WorldGuard. The flag is only registered, never set on any region: PHUWMC does
 * not change WorldGuard's region files.
 */
final class WorldGuardPoolFlag {

    static final String NAME = "phuwmc-afk-pool";

    private static volatile StateFlag flag;

    private WorldGuardPoolFlag() {
    }

    /**
     * Registers the flag. Must run while WorldGuard still accepts new flags, i.e. in PHUWMC's
     * onLoad (WorldGuard locks its registry during its own onEnable). If the name is already taken
     * by a StateFlag (a plugin reload), that one is used.
     *
     * @return what happened, for the log
     */
    static String register() {
        FlagRegistry registry = WorldGuard.getInstance().getFlagRegistry();
        StateFlag created = new StateFlag(NAME, false);
        try {
            registry.register(created);
            flag = created;
            return "registered";
        } catch (FlagConflictException e) {
            Flag<?> existing = registry.get(NAME);
            if (existing instanceof StateFlag state) {
                flag = state;
                return "already registered";
            }
            return "not registered: another plugin already uses the flag name " + NAME;
        } catch (IllegalStateException e) {
            // "New flags cannot be registered at this time": WorldGuard's registry is already locked.
            Flag<?> existing = registry.get(NAME);
            if (existing instanceof StateFlag state) {
                flag = state;
                return "already registered";
            }
            return "not registered: WorldGuard no longer accepts new flags (it was already enabled)";
        }
    }

    static boolean registered() {
        return flag != null;
    }

    /**
     * True if the location is in a region where the flag is allow. WorldGuard's own rules decide
     * between overlapping regions (priority, parents) and __global__.
     */
    static boolean allowedAt(Location location) {
        StateFlag f = flag;
        if (f == null || location == null || location.getWorld() == null) {
            return false;
        }
        ApplicableRegionSet set = WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery()
                .getApplicableRegions(BukkitAdapter.adapt(location));
        return set.queryState(null, f) == StateFlag.State.ALLOW;
    }
}
