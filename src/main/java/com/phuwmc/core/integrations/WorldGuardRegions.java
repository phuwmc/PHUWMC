package com.phuwmc.core.integrations;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import org.bukkit.Location;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The only class that touches WorldGuard's own classes. It is loaded only when WorldGuard is
 * installed and enabled ({@link WorldGuardBridge} checks first), so PHUWMC runs fine without it.
 */
final class WorldGuardRegions {

    private WorldGuardRegions() {
    }

    /** Ids of the regions at a location, highest priority first, without __global__. */
    static List<String> at(Location location) {
        List<ProtectedRegion> regions = new ArrayList<>();
        for (ProtectedRegion r : WorldGuard.getInstance().getPlatform().getRegionContainer().createQuery()
                .getApplicableRegions(BukkitAdapter.adapt(location))) {
            if (!"__global__".equalsIgnoreCase(r.getId())) {
                regions.add(r);
            }
        }
        regions.sort(Comparator.comparingInt(ProtectedRegion::getPriority).reversed());
        List<String> ids = new ArrayList<>(regions.size());
        for (ProtectedRegion r : regions) {
            ids.add(r.getId());
        }
        return ids;
    }
}
