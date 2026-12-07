package com.phuwmc.core.challenges;

import org.bukkit.Material;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Which picked-up items are new for a collect challenge.
 *
 * <p>Mining a block drops an item with no thrower, and that counts. An item a player threw
 * (drop key, or clicking it out of an inventory) keeps that player as its thrower, so picking
 * it up again does not count, including when someone else picks it up. Items that spill out of
 * a container the player broke (a chest, barrel, shulker, hopper, dropper, dispenser or crafter)
 * are marked too, because those often have no thrower. Taking a stack straight from a chest
 * into an inventory is not a pickup at all, so it never counts.
 */
public final class FreshPickup {

    private final Set<UUID> stale = new HashSet<>();

    public void stale(UUID itemEntityId) {
        if (itemEntityId != null) {
            stale.add(itemEntityId);
        }
    }

    public void clear() {
        stale.clear();
    }

    /**
     * @param thrower who threw the item, or null when the world dropped it (a broken block)
     */
    public boolean counts(UUID itemEntityId, UUID thrower) {
        if (itemEntityId != null && stale.contains(itemEntityId)) {
            return false;
        }
        return thrower == null;
    }

    /** A block whose broken drops are items someone had stored, not items the world just made. */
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
