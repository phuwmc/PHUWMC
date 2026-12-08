package com.phuwmc.core.challenges;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import org.bukkit.Material;
import org.bukkit.Statistic;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.block.BlockFace;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityDropItemEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerStatisticIncrementEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One listener for every challenge. Each handler returns immediately unless that
 * type is the one open now, and cancelled events are ignored, so a protection
 * plugin that blocked the action is the action that did not count.
 */
final class ChallengeListener implements Listener {

    /** Marks a loot-table drop so the item entity can be allowed without a nearby-block guess. */
    private static final NamespacedKey LOOT = NamespacedKey.fromString("phuwmc:collect_loot");

    private final ChallengesModule module;
    private final FreshPickup fresh = new FreshPickup();
    private final Map<UUID, Integer> lastJump = new HashMap<>();
    /** Recent dispenser shots, so a spawned item with no thrower can be refused. */
    private final List<Spot> dispenses = new ArrayList<>();
    private final PlacedBlocks placed = new PlacedBlocks();
    /** Placed blocks broken this challenge whose drop event has not run yet. */
    private final java.util.Set<String> brokenPlaced = new java.util.HashSet<>();
    private String tracking;

    private record Spot(UUID world, int x, int y, int z, int tick) {
    }

    ChallengeListener(ChallengesModule module) {
        this.module = module;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (event.getTo() == null || !event.hasChangedPosition() || !watching("travel")) {
            return;
        }
        travel(event.getPlayer(), event);
    }

    /** Paper's jump event. Flight, vehicles, ladders and liquids are not a jump. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onJump(PlayerJumpEvent event) {
        if (!watching("jump")) {
            return;
        }
        if (jumpCounts(event.getPlayer())) {
            countJump(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onStatistic(PlayerStatisticIncrementEvent event) {
        if (event.getStatistic() != Statistic.JUMP || !watching("jump")) {
            return;
        }
        int delta = event.getNewValue() - event.getPreviousValue();
        // A real jump adds 1. A larger jump is a stat sync, not twenty jumps at once.
        // The same liquid, ladder and vehicle checks as the jump event, or this path
        // counts a jump that event correctly ignored.
        if (delta == 1 && jumpCounts(event.getPlayer())) {
            countJump(event.getPlayer());
        }
    }

    private static boolean jumpCounts(Player player) {
        boolean liquid = player.isInWater() || player.isInLava() || player.getLocation().getBlock().isLiquid();
        return ChallengeJumps.counts(player.isFlying(), player.isGliding(), player.isInsideVehicle(),
                player.isClimbing(), liquid);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Objectives.Objective objective = current();
        if (objective == null || !("break".equals(objective.type()) || "collect".equals(objective.type()))) {
            return;
        }
        if (event instanceof BlockMultiPlaceEvent multi) {
            // The snapshots are the old blocks (usually air). The live block is what was placed.
            for (BlockState state : multi.getReplacedBlockStates()) {
                mark(objective, state.getBlock());
            }
            return;
        }
        Block block = event.getBlockPlaced();
        mark(objective, block);
        mark(objective, otherHalf(block));
    }

    /** The other half of a door, tall plant, or bed. Null for an ordinary block. */
    static Block otherHalf(Block block) {
        if (block == null) {
            return null;
        }
        var data = block.getBlockData();
        if (data instanceof Bisected bisected) {
            int[] delta = otherHalfDelta(bisected.getHalf());
            return block.getRelative(delta[0], delta[1], delta[2]);
        }
        if (data instanceof Bed bed) {
            int[] delta = bedOtherHalf(bed.getPart(), bed.getFacing());
            return block.getRelative(delta[0], delta[1], delta[2]);
        }
        return null;
    }

    static int[] otherHalfDelta(Bisected.Half half) {
        return half == Bisected.Half.TOP ? new int[] {0, -1, 0} : new int[] {0, 1, 0};
    }

    /** Head's other half is behind it. Foot's other half is the way the bed faces. */
    static int[] bedOtherHalf(Bed.Part part, BlockFace facing) {
        BlockFace toward = part == Bed.Part.HEAD ? facing.getOppositeFace() : facing;
        return new int[] {toward.getModX(), toward.getModY(), toward.getModZ()};
    }

    private void mark(Objectives.Objective objective, Block block) {
        if (block == null || block.getWorld() == null || !targets(objective, block.getType().name())) {
            return;
        }
        placed.add(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        boolean wasPlaced = placedBlock(event.getBlock());
        if (watching("break") && !wasPlaced) {
            module.offer(event.getPlayer(), signal("break", event.getBlock().getType(), 1));
        }
        if (wasPlaced) {
            // The drop event runs after this one, so remember the spot until then.
            brokenPlaced.add(placedKey(event.getBlock()));
            forget(event.getBlock());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent event) {
        if (!watching("kill")) {
            return;
        }
        LivingEntity entity = event.getEntity();
        Player killer = entity.getKiller();
        if (killer == null) {
            return;
        }
        module.offer(killer, new Objectives.Signal("kill", entity.getType().getKey().getKey(), entity instanceof Enemy, 1));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (!watching("collect")) {
            return;
        }
        fresh.deny(event.getItemDrop().getUniqueId());
    }

    /** A block the player broke. Stored items are denied. The block's own drop is allowed. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockDrops(BlockDropItemEvent event) {
        if (!watching("collect")) {
            return;
        }
        List<Item> items = event.getItems();
        BlockState state = event.getBlockState();
        Block broken = event.getBlock();
        boolean fromPlaced = placedBlock(broken) || brokenPlaced.remove(placedKey(broken));
        if (fromPlaced) {
            for (Item item : items) {
                fresh.deny(item.getUniqueId());
            }
            forget(broken);
            return;
        }
        List<FreshPickup.Stack> stored = FreshPickup.holdsItems(state) ? FreshPickup.stored(state) : List.of();
        if (stored == null) {
            for (Item item : items) {
                fresh.deny(item.getUniqueId());
            }
            return;
        }
        int[] keep = FreshPickup.unmatched(stored, stacks(items));
        for (int i = 0; i < items.size(); i++) {
            Item item = items.get(i);
            if (keep[i] <= 0) {
                fresh.deny(item.getUniqueId());
            } else {
                fresh.allow(item.getUniqueId(), keep[i]);
            }
        }
        forget(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        // Paper 26.3 sets getDirection() to the way the blocks move, not merely the facing.
        shift(event.getBlock(), event.getBlocks(), pistonDelta(event.getDirection()));
    }

    /** Sticky pistons pull blocks back. A normal piston's retract list is empty. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        // On retract, getDirection() is already the pull direction. Flipping it again
        // leaves the mark where the block used to be.
        shift(event.getBlock(), event.getBlocks(), pistonDelta(event.getDirection()));
    }

    static int[] pistonDelta(BlockFace direction) {
        if (direction == null) {
            return new int[] {0, 0, 0};
        }
        return new int[] {direction.getModX(), direction.getModY(), direction.getModZ()};
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplode(BlockExplodeEvent event) {
        for (Block block : event.blockList()) {
            forget(block);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        for (Block block : event.blockList()) {
            forget(block);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        forget(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFade(BlockFadeEvent event) {
        forget(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        if (!watching("collect")) {
            return;
        }
        mark(dispenses, event.getBlock());
    }

    /**
     * Tags loot-table drops and nothing else. Equipment and inventory stay untagged, so a
     * zombie's picked-up cobblestone, a donkey's chest and an armor stand do not count.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMobDeath(EntityDeathEvent event) {
        if (!watching("collect") || event.getEntity() instanceof Player || LOOT == null) {
            return;
        }
        List<ItemStack> drops = event.getDrops();
        int[] loot = FreshPickup.unmatched(FreshPickup.certain(guaranteed(event.getEntity())), stacksOf(drops));
        for (int i = 0; i < drops.size(); i++) {
            if (loot[i] <= 0) {
                continue;
            }
            ItemStack stack = drops.get(i);
            int count = loot[i];
            if (stack != null) {
                stack.editPersistentDataContainer(pdc -> pdc.set(LOOT, PersistentDataType.INTEGER, count));
            }
        }
    }

    /** A chicken's egg and other drops a living mob makes. Frames, stands and chest boats do not. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDrop(EntityDropItemEvent event) {
        if (!watching("collect") || event.getEntity() instanceof Player) {
            return;
        }
        Entity entity = event.getEntity();
        Item dropped = event.getItemDrop();
        boolean carried = matches(carried(entity), dropped.getItemStack());
        if (FreshPickup.livingDropCounts(entity instanceof LivingEntity, entity instanceof ArmorStand,
                entity instanceof InventoryHolder || entity instanceof ItemFrame, carried)) {
            fresh.allow(dropped.getUniqueId(), dropped.getItemStack().getAmount());
        } else {
            fresh.deny(dropped.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        if (!watching("collect") || LOOT == null) {
            return;
        }
        Item item = event.getEntity();
        ItemStack stack = item.getItemStack();
        Integer loot = stack == null ? null : stack.getPersistentDataContainer().get(LOOT, PersistentDataType.INTEGER);
        if (loot != null && loot > 0) {
            fresh.allow(item.getUniqueId(), loot);
            ItemStack clean = stack.clone();
            clean.editPersistentDataContainer(pdc -> pdc.remove(LOOT));
            item.setItemStack(clean);
            return;
        }
        if (near(item.getLocation(), dispenses)) {
            fresh.deny(item.getUniqueId());
        }
    }

    /** Merging a fresh drop into a stack that was already on the ground must not make the old stack count. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMerge(ItemMergeEvent event) {
        if (!watching("collect")) {
            return;
        }
        fresh.merge(event.getEntity().getUniqueId(), event.getTarget().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!watching("collect") || !(event.getEntity() instanceof Player player)) {
            return;
        }
        Item dropped = event.getItem();
        ItemStack stack = dropped.getItemStack();
        // Paper 26.3: getItem() is the stack being picked up (its amount is what enters
        // the inventory). getRemaining() is what stays on the ground, so subtracting it
        // would count the same gap twice.
        int count = fresh.take(dropped.getUniqueId(), stack.getAmount());
        if (count <= 0) {
            return;
        }
        module.offer(player, signal("collect", stack.getType(), count));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        if (!watching("fish") || event.getState() != PlayerFishEvent.State.CAUGHT_FISH) {
            return;
        }
        if (!(event.getCaught() instanceof Item item)) {
            return;
        }
        module.offer(event.getPlayer(), signal("fish", item.getItemStack().getType(), 1));
    }

    /**
     * HIGHEST, not MONITOR. ignoreCancelled still drops crafts a protection plugin
     * cancelled. MONITOR runs after the grid has been emptied, so a shift-click can
     * no longer be counted from the ingredients that were there.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraft(CraftItemEvent event) {
        if (!watching("craft") || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        Recipe recipe = event.getRecipe();
        ItemStack result = recipe == null ? null : recipe.getResult();
        if (result == null || result.getType().isAir()) {
            return;
        }
        int amount = CraftCounter.results(result.getAmount(), event.isShiftClick(), needed(recipe), available(event.getInventory()));
        module.offer(player, signal("craft", result.getType(), amount));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        module.remind(event.getPlayer());
    }

    private void travel(Player player, PlayerMoveEvent event) {
        ChallengeSettings settings = module.settings();
        if (settings == null) {
            return;
        }
        if (player.isInsideVehicle() && !settings.travelVehicles()) {
            return;
        }
        if (event.getFrom().getWorld() == null || !event.getFrom().getWorld().equals(event.getTo().getWorld())) {
            return;
        }
        double dist = TravelMath.step(event.getTo().getX() - event.getFrom().getX(),
                event.getTo().getY() - event.getFrom().getY(), event.getTo().getZ() - event.getFrom().getZ(),
                settings.travelHorizontal(), settings.travelMaxStep());
        if (dist > 0) {
            module.offer(player, new Objectives.Signal("travel", null, false, dist));
        }
    }

    private void countJump(Player player) {
        rememberCurrent();
        int tick = Bukkit.getCurrentTick();
        Integer last = lastJump.get(player.getUniqueId());
        // Same tick or the next tick is the statistic catching up with the jump event.
        if (!ChallengeJumps.firstOfPair(last, tick)) {
            return;
        }
        lastJump.put(player.getUniqueId(), tick);
        module.offer(player, new Objectives.Signal("jump", null, false, 1));
    }

    /** Forget items and jump pairs from the challenge that just ended or is about to start. */
    void reset() {
        tracking = "";
        lastJump.clear();
        fresh.clear();
        dispenses.clear();
        placed.clear();
        brokenPlaced.clear();
    }

    private Objectives.Objective current() {
        ChallengesModule.Running running = module.running();
        return running == null ? null : running.objective;
    }

    private boolean watching(String type) {
        Objectives.Objective objective = current();
        return objective != null && objective.type().equals(type);
    }

    private void rememberCurrent() {
        ChallengesModule.Running running = module.running();
        String id = running == null ? "" : running.eventId;
        if (!id.equals(tracking)) {
            tracking = id;
            lastJump.clear();
            fresh.clear();
            dispenses.clear();
            placed.clear();
            brokenPlaced.clear();
        }
    }

    private boolean placedBlock(Block block) {
        return block != null && block.getWorld() != null
                && placed.contains(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
    }

    private static String placedKey(Block block) {
        if (block == null || block.getWorld() == null) {
            return "";
        }
        return PlacedBlocks.key(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
    }

    private void forget(Block block) {
        if (block != null && block.getWorld() != null) {
            placed.remove(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
    }

    private void shift(Block piston, java.util.List<Block> blocks, int[] delta) {
        if (piston == null || piston.getWorld() == null || blocks == null || delta == null) {
            return;
        }
        java.util.List<int[]> coords = new java.util.ArrayList<>();
        for (Block block : blocks) {
            if (block != null) {
                coords.add(new int[] {block.getX(), block.getY(), block.getZ()});
            }
        }
        placed.shift(piston.getWorld().getUID(), coords, delta[0], delta[1], delta[2]);
    }

    private static boolean targets(Objectives.Objective objective, String materialName) {
        if (objective.targets() == null || materialName == null) {
            return false;
        }
        String name = materialName.toLowerCase(java.util.Locale.ROOT);
        for (String target : objective.targets()) {
            if (target != null && target.equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static List<FreshPickup.Stack> stacks(List<Item> items) {
        List<FreshPickup.Stack> out = new ArrayList<>();
        for (Item item : items) {
            out.add(FreshPickup.Stack.of(item.getItemStack()));
        }
        return out;
    }

    private static List<FreshPickup.Stack> stacksOf(List<ItemStack> items) {
        List<FreshPickup.Stack> out = new ArrayList<>();
        for (ItemStack stack : items) {
            out.add(FreshPickup.Stack.of(stack));
        }
        return out;
    }

    /**
     * What to subtract from the death drops. Equipment counts only when its drop chance is at
     * least 1, so a held item that did not fall is not taken out of the loot. Inventory
     * contents (a donkey's chest) always fall.
     */
    private static List<FreshPickup.Carried> guaranteed(Entity entity) {
        List<FreshPickup.Carried> out = new ArrayList<>();
        if (entity instanceof LivingEntity living) {
            EntityEquipment equipment = living.getEquipment();
            if (equipment != null) {
                carried(out, equipment.getItemInMainHand(), equipment.getItemInMainHandDropChance());
                carried(out, equipment.getItemInOffHand(), equipment.getItemInOffHandDropChance());
                carried(out, equipment.getHelmet(), equipment.getHelmetDropChance());
                carried(out, equipment.getChestplate(), equipment.getChestplateDropChance());
                carried(out, equipment.getLeggings(), equipment.getLeggingsDropChance());
                carried(out, equipment.getBoots(), equipment.getBootsDropChance());
            }
        }
        if (entity instanceof InventoryHolder holder && holder.getInventory() != null) {
            for (ItemStack stack : holder.getInventory().getContents()) {
                carried(out, stack, 1f);
            }
        }
        return out;
    }

    /** Equipment and inventory, for a drop while the entity is still alive. */
    private static List<FreshPickup.Stack> carried(Entity entity) {
        List<FreshPickup.Stack> out = new ArrayList<>();
        if (entity instanceof LivingEntity living) {
            EntityEquipment equipment = living.getEquipment();
            if (equipment != null) {
                add(out, equipment.getItemInMainHand());
                add(out, equipment.getItemInOffHand());
                for (ItemStack piece : equipment.getArmorContents()) {
                    add(out, piece);
                }
            }
        }
        if (entity instanceof ItemFrame frame) {
            add(out, frame.getItem());
        }
        if (entity instanceof InventoryHolder holder && holder.getInventory() != null) {
            for (ItemStack stack : holder.getInventory().getContents()) {
                add(out, stack);
            }
        }
        return out;
    }

    private static void carried(List<FreshPickup.Carried> out, ItemStack stack, float chance) {
        FreshPickup.Stack one = FreshPickup.Stack.of(stack);
        if (one != null) {
            out.add(new FreshPickup.Carried(one.material(), one.amount(), chance));
        }
    }

    private static void add(List<FreshPickup.Stack> out, ItemStack stack) {
        FreshPickup.Stack one = FreshPickup.Stack.of(stack);
        if (one != null) {
            out.add(one);
        }
    }

    private static boolean matches(List<FreshPickup.Stack> carried, ItemStack drop) {
        FreshPickup.Stack one = FreshPickup.Stack.of(drop);
        if (one == null) {
            return false;
        }
        for (FreshPickup.Stack stack : carried) {
            if (stack != null && one.material().equals(stack.material())) {
                return true;
            }
        }
        return false;
    }

    private void mark(List<Spot> spots, Block block) {
        mark(spots, block.getLocation());
    }

    private void mark(List<Spot> spots, Location location) {
        World world = location.getWorld();
        if (world == null) {
            return;
        }
        spots.add(new Spot(world.getUID(), location.getBlockX(), location.getBlockY(), location.getBlockZ(), Bukkit.getCurrentTick()));
    }

    private boolean near(Location location, List<Spot> spots) {
        World world = location.getWorld();
        if (world == null) {
            return false;
        }
        int tick = Bukkit.getCurrentTick();
        UUID id = world.getUID();
        int x = location.getBlockX();
        int y = location.getBlockY();
        int z = location.getBlockZ();
        boolean found = false;
        for (Iterator<Spot> it = spots.iterator(); it.hasNext(); ) {
            Spot spot = it.next();
            if (tick - spot.tick > 2) {
                it.remove();
                continue;
            }
            if (spot.world.equals(id) && Math.abs(spot.x - x) <= 3 && Math.abs(spot.y - y) <= 3 && Math.abs(spot.z - z) <= 3) {
                found = true;
            }
        }
        return found;
    }

    private static Objectives.Signal signal(String type, Material material, double amount) {
        return new Objectives.Signal(type, material.getKey().getKey(), false, amount);
    }

    private static Map<String, Integer> needed(Recipe recipe) {
        Map<String, Integer> need = new HashMap<>();
        if (recipe instanceof ShapedRecipe shaped) {
            Map<Character, RecipeChoice> choices = shaped.getChoiceMap();
            for (String row : shaped.getShape()) {
                for (int i = 0; i < row.length(); i++) {
                    addChoice(need, choices.get(row.charAt(i)));
                }
            }
        } else if (recipe instanceof ShapelessRecipe shapeless) {
            for (RecipeChoice choice : shapeless.getChoiceList()) {
                addChoice(need, choice);
            }
        }
        return need;
    }

    private static void addChoice(Map<String, Integer> need, RecipeChoice choice) {
        if (choice instanceof RecipeChoice.MaterialChoice materials && !materials.getChoices().isEmpty()) {
            need.merge(materials.getChoices().getFirst().getKey().getKey(), 1, Integer::sum);
        } else if (choice instanceof RecipeChoice.ExactChoice exact && !exact.getChoices().isEmpty()) {
            ItemStack stack = exact.getChoices().getFirst();
            if (stack != null && !stack.getType().isAir()) {
                need.merge(stack.getType().getKey().getKey(), Math.max(1, stack.getAmount()), Integer::sum);
            }
        }
    }

    private static Map<String, Integer> available(CraftingInventory inventory) {
        Map<String, Integer> have = new HashMap<>();
        ItemStack[] matrix = inventory.getMatrix();
        if (matrix == null) {
            return have;
        }
        for (ItemStack stack : matrix) {
            if (stack != null && !stack.getType().isAir()) {
                have.merge(stack.getType().getKey().getKey(), stack.getAmount(), Integer::sum);
            }
        }
        return have;
    }
}
