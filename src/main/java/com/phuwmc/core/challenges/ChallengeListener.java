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
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.event.block.BlockBreakEvent;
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
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;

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

    /** Two signals for one jump (the move, and the jump statistic) arrive together. */
    private static final long JUMP_DEDUPE_MS = 250;

    private final ChallengesModule module;
    private final FreshPickup fresh = new FreshPickup();
    private final Map<UUID, Long> lastJump = new HashMap<>();
    /** Recent mob deaths and dispenser shots, so a spawned item can be tied to its source. */
    private final List<Spot> mobDrops = new ArrayList<>();
    private final List<Spot> dispenses = new ArrayList<>();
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
    public void onBreak(BlockBreakEvent event) {
        if (!watching("break")) {
            return;
        }
        module.offer(event.getPlayer(), signal("break", event.getBlock().getType(), 1));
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

    /** A normal block the player broke. Container spills are denied, not allowed. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockDrops(BlockDropItemEvent event) {
        if (!watching("collect")) {
            return;
        }
        boolean stored = FreshPickup.storedContainer(event.getBlockState().getType());
        for (Item item : event.getItems()) {
            if (stored) {
                fresh.deny(item.getUniqueId());
            } else {
                fresh.allow(item.getUniqueId());
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        if (!watching("collect")) {
            return;
        }
        mark(dispenses, event.getBlock());
    }

    /** A mob dying can drop items on this tick or the next. Player deaths are their own items. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMobDeath(EntityDeathEvent event) {
        if (!watching("collect") || event.getEntity() instanceof Player) {
            return;
        }
        mark(mobDrops, event.getEntity().getLocation());
    }

    /** Chickens, and other entities that drop an item without dying. Players use the drop event. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDrop(EntityDropItemEvent event) {
        if (!watching("collect") || event.getEntity() instanceof Player) {
            return;
        }
        fresh.allow(event.getItemDrop().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        if (!watching("collect")) {
            return;
        }
        Item item = event.getEntity();
        Location at = item.getLocation();
        if (near(at, dispenses)) {
            fresh.deny(item.getUniqueId());
            return;
        }
        if (near(at, mobDrops)) {
            fresh.allow(item.getUniqueId());
        }
    }

    /** Merging a fresh drop into a stack that was already on the ground must not make the old stack count. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMerge(ItemMergeEvent event) {
        if (!watching("collect")) {
            return;
        }
        if (!fresh.counts(event.getEntity().getUniqueId()) || !fresh.counts(event.getTarget().getUniqueId())) {
            fresh.deny(event.getTarget().getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!watching("collect") || !(event.getEntity() instanceof Player player)) {
            return;
        }
        Item dropped = event.getItem();
        if (!fresh.counts(dropped.getUniqueId())) {
            return;
        }
        ItemStack stack = dropped.getItemStack();
        module.offer(player, signal("collect", stack.getType(), stack.getAmount()));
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
     * HIGHEST, not MONITOR: protection plugins cancel earlier, and the grid still
     * has its ingredients here, which a shift-click needs in order to count.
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
        long now = System.currentTimeMillis();
        Long last = lastJump.get(player.getUniqueId());
        if (!ChallengeJumps.firstOfPair(last, now, JUMP_DEDUPE_MS)) {
            return;
        }
        lastJump.put(player.getUniqueId(), now);
        module.offer(player, new Objectives.Signal("jump", null, false, 1));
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
            mobDrops.clear();
            dispenses.clear();
        }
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
