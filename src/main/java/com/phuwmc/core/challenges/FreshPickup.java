package com.phuwmc.core.challenges;

import io.papermc.paper.block.TileStateInventoryHolder;
import org.bukkit.block.BlockState;
import org.bukkit.block.BrushableBlock;
import org.bukkit.block.Campfire;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Items a collect challenge may count. Nothing counts unless it was allowed after the
 * challenge started. Allowed sources are a block's own drop (not something it was storing)
 * and a mob's loot-table drop. Thrown items, dispensed items, storage spills, carried
 * items and anything already on the ground are never allowed. A denied id stays denied.
 */
public final class FreshPickup {

    /** One stack, by material name, so the rules can be tested without a world. */
    public record Stack(String material, int amount) {
        public static Stack of(ItemStack stack) {
            if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) {
                return null;
            }
            return new Stack(stack.getType().name(), stack.getAmount());
        }
    }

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

    /**
     * A block that can hold items a player put there. Containers (including copper chests),
     * pots, shelves, lecterns and jukeboxes are inventory holders. Campfires and brushable
     * blocks keep an item without being one.
     */
    public static boolean holdsItems(BlockState state) {
        return state instanceof InventoryHolder || state instanceof Campfire || state instanceof BrushableBlock;
    }

    /**
     * What the block was storing. Null when it holds items but they could not be read,
     * which the caller treats as "deny every drop".
     */
    public static List<Stack> stored(BlockState state) {
        List<Stack> out = new ArrayList<>();
        try {
            if (state instanceof TileStateInventoryHolder holder) {
                addAll(out, holder.getSnapshotInventory());
            } else if (state instanceof InventoryHolder holder) {
                addAll(out, holder.getInventory());
            }
            if (state instanceof Campfire campfire) {
                for (int i = 0; i < campfire.getSize(); i++) {
                    add(out, campfire.getItem(i));
                }
            }
            if (state instanceof BrushableBlock brush) {
                add(out, brush.getItem());
            }
        } catch (RuntimeException e) {
            return null;
        }
        return out;
    }

    /**
     * Which drops are not explained by {@code covered}. For a broken block, covered is what
     * it stored and the rest is the block's own drop. For a death, covered is equipment and
     * inventory and the rest is the loot table.
     */
    public static boolean[] notCovered(List<Stack> covered, List<Stack> drops) {
        Map<String, Integer> left = new HashMap<>();
        if (covered != null) {
            for (Stack stack : covered) {
                if (stack != null && stack.amount > 0 && stack.material != null) {
                    left.merge(stack.material, stack.amount, Integer::sum);
                }
            }
        }
        boolean[] keep = new boolean[drops.size()];
        for (int i = 0; i < drops.size(); i++) {
            Stack drop = drops.get(i);
            if (drop == null || drop.amount <= 0 || drop.material == null) {
                continue;
            }
            int have = left.getOrDefault(drop.material, 0);
            if (have <= 0) {
                keep[i] = true;
                continue;
            }
            int used = Math.min(have, drop.amount);
            int remain = have - used;
            if (remain == 0) {
                left.remove(drop.material);
            } else {
                left.put(drop.material, remain);
            }
            keep[i] = used < drop.amount;
        }
        return keep;
    }

    /**
     * A drop while the entity is alive (a chicken's egg). Item frames, armor stands, chest
     * boats and chest minecarts are not this, and neither is anything the entity was holding.
     */
    public static boolean livingDropCounts(boolean living, boolean armorStand, boolean inventoryHolder, boolean carried) {
        return living && !armorStand && !inventoryHolder && !carried;
    }

    private static void addAll(List<Stack> out, Inventory inventory) {
        if (inventory == null) {
            return;
        }
        for (ItemStack stack : inventory.getContents()) {
            add(out, stack);
        }
    }

    private static void add(List<Stack> out, ItemStack stack) {
        Stack one = Stack.of(stack);
        if (one != null) {
            out.add(one);
        }
    }
}
