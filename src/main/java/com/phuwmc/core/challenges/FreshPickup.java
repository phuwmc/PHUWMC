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

    /** Equipment that may or may not fall, so only a certain drop (chance of 1 or more) is subtracted. */
    public record Carried(String material, int amount, float dropChance) {
    }

    private final Map<UUID, Integer> amounts = new HashMap<>();
    private final Set<UUID> denied = new HashSet<>();

    /** The whole stack counts. A later deny still wins. */
    public void allow(UUID itemEntityId) {
        allow(itemEntityId, Integer.MAX_VALUE);
    }

    /** Only this many of the stack count. */
    public void allow(UUID itemEntityId, int amount) {
        if (itemEntityId == null || amount <= 0 || denied.contains(itemEntityId)) {
            return;
        }
        amounts.put(itemEntityId, amount);
    }

    public void deny(UUID itemEntityId) {
        if (itemEntityId == null) {
            return;
        }
        denied.add(itemEntityId);
        amounts.remove(itemEntityId);
    }

    /** How many of this item entity may count. Zero when it was never allowed or was denied. */
    public int allowed(UUID itemEntityId) {
        if (itemEntityId == null || denied.contains(itemEntityId)) {
            return 0;
        }
        Integer n = amounts.get(itemEntityId);
        return n == null ? 0 : n;
    }

    public boolean counts(UUID itemEntityId) {
        return allowed(itemEntityId) > 0;
    }

    /** Items that moved into an inventory. {@code remaining} is what stayed on the ground. */
    public static int picked(int stackAmount, int remaining) {
        return Math.max(0, stackAmount - Math.max(0, remaining));
    }

    /**
     * Credits up to {@code requested} from this entity and remembers what is left, so a later
     * pickup of the same pile cannot count the same items again.
     */
    public int take(UUID itemEntityId, int requested) {
        if (itemEntityId == null || requested <= 0) {
            return 0;
        }
        int have = allowed(itemEntityId);
        int used = Math.min(have, requested);
        if (used <= 0) {
            return 0;
        }
        int left = have - used;
        if (left <= 0) {
            amounts.remove(itemEntityId);
        } else {
            amounts.put(itemEntityId, left);
        }
        return used;
    }

    /**
     * One item entity absorbs another. The survivor keeps the sum of what each side was
     * allowed to count, and nothing that was refused.
     */
    public void merge(UUID source, UUID target) {
        if (target == null) {
            return;
        }
        long sum = (long) allowed(source) + allowed(target);
        amounts.remove(source);
        denied.remove(source);
        if (sum <= 0) {
            deny(target);
            return;
        }
        denied.remove(target);
        amounts.put(target, sum > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum);
    }

    public void clear() {
        amounts.clear();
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
     * How much of each drop is not explained by {@code covered}. A covered piece is taken off
     * one stack: an exact stack first, otherwise the unmatched part of a larger stack. The
     * rest of that stack still counts.
     */
    public static int[] unmatched(List<Stack> covered, List<Stack> drops) {
        int n = drops.size();
        int[] left = new int[n];
        String[] mats = new String[n];
        for (int i = 0; i < n; i++) {
            Stack drop = drops.get(i);
            if (drop == null || drop.amount <= 0 || drop.material == null) {
                continue;
            }
            left[i] = drop.amount;
            mats[i] = drop.material;
        }
        if (covered == null) {
            return left;
        }
        for (Stack piece : covered) {
            if (piece == null || piece.amount <= 0 || piece.material == null) {
                continue;
            }
            int exact = -1;
            int larger = -1;
            for (int i = 0; i < n; i++) {
                if (!piece.material.equals(mats[i]) || left[i] < piece.amount) {
                    continue;
                }
                if (left[i] == piece.amount) {
                    exact = i;
                    break;
                }
                if (larger < 0) {
                    larger = i;
                }
            }
            int pick = exact >= 0 ? exact : larger;
            if (pick >= 0) {
                left[pick] -= piece.amount;
            }
        }
        return left;
    }

    /** Equipment that is sure to fall (drop chance of 1 or more). A lower chance is not subtracted. */
    public static List<Stack> certain(List<Carried> pieces) {
        List<Stack> out = new ArrayList<>();
        if (pieces == null) {
            return out;
        }
        for (Carried piece : pieces) {
            if (piece != null && piece.dropChance >= 1f && piece.amount > 0 && piece.material != null) {
                out.add(new Stack(piece.material, piece.amount));
            }
        }
        return out;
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
