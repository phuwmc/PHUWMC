package com.phuwmc.core.challenges;

import org.bukkit.Material;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Items a collect challenge may count. Nothing counts unless it was allowed after the
 * challenge started. Allowed sources are a block the player broke (not a container) and a
 * mob drop. Thrown items, dispensed items, container spills and anything already on the
 * ground are never allowed. A denied id stays denied, so a later allow cannot launder it.
 */
public final class FreshPickup {

    private final Set<UUID> allowed = new HashSet<>();
    private final Set<UUID> denied = new HashSet<>();

    public void allow(UUID itemEntityId) {
        if (itemEntityId != null && !denied.contains(itemEntityId)) {
            allowed.add(itemEntityId);
        }
    }

    public void deny(UUID itemEntityId) {
        if (itemEntityId == null) {
            return;
        }
        denied.add(itemEntityId);
        allowed.remove(itemEntityId);
    }

    public boolean counts(UUID itemEntityId) {
        return itemEntityId != null && allowed.contains(itemEntityId);
    }

    public void clear() {
        allowed.clear();
        denied.clear();
    }

    /** A block whose broken drops were stored by someone, not made by breaking that block. */
    public static boolean storedContainer(Material type) {
        if (type == null) {
            return false;
        }
        String name = type.name();
        return name.equals("CHEST") || name.equals("TRAPPED_CHEST") || name.equals("BARREL")
                || name.equals("HOPPER") || name.equals("DROPPER") || name.equals("DISPENSER")
                || name.equals("CRAFTER") || name.contains("SHULKER_BOX");
    }
}
