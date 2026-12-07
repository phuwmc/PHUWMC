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
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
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

import java.util.HashMap;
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
    private String tracking;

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
        Player player = event.getPlayer();
        if (player.isFlying() || player.isGliding() || player.isInsideVehicle() || player.isClimbing()
                || player.isInWater() || player.isInLava()) {
            return;
        }
        countJump(player);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onStatistic(PlayerStatisticIncrementEvent event) {
        if (event.getStatistic() != Statistic.JUMP || !watching("jump")) {
            return;
        }
        int delta = event.getNewValue() - event.getPreviousValue();
        // A real jump adds 1. A larger jump is a stat sync, not twenty jumps at once.
        if (delta == 1) {
            countJump(event.getPlayer());
        }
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
        fresh.stale(event.getItemDrop().getUniqueId());
    }

    /** Items spilling out of a chest (or barrel, shulker, hopper, dropper, dispenser, crafter) are not new. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onContainerSpill(BlockDropItemEvent event) {
        if (!watching("collect") || !FreshPickup.storedContainer(event.getBlockState().getType())) {
            return;
        }
        for (Item item : event.getItems()) {
            fresh.stale(item.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!watching("collect") || !(event.getEntity() instanceof Player player)) {
            return;
        }
        Item dropped = event.getItem();
        if (!fresh.counts(dropped.getUniqueId(), dropped.getThrower())) {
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
        if (last != null && now - last < JUMP_DEDUPE_MS) {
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
        }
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
