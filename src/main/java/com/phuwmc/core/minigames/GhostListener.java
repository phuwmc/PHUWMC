package com.phuwmc.core.minigames;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.minigames.framework.Ghosts;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.Sessions;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockCanBuildEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.util.BoundingBox;

import java.util.Collection;

/**
 * What keeps a ghost (someone watching a match as themselves) out of the match: nothing hits them or is
 * stopped by them, and they can change nothing. Their own hotbar items (the player list, the bed, the bet
 * ingot) are handled where those items live; everything else they try is refused here.
 */
final class GhostListener implements Listener {

    private final PHUWMCCore plugin;
    private final MinigamesModule m;

    GhostListener(PHUWMCCore plugin, MinigamesModule m) {
        this.plugin = plugin;
        this.m = m;
    }

    private static boolean ghost(Entity e) {
        return e instanceof Player p && Ghosts.is(p);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHurt(EntityDamageEvent event) {
        if (ghost(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHit(EntityDamageByEntityEvent event) {
        Entity by = event.getDamager();
        if (ghost(by) || (by instanceof Projectile shot && shot.getShooter() instanceof Player shooter && Ghosts.is(shooter))) {
            event.setCancelled(true);
        }
    }

    /** Arrows, snowballs, pearls and hooks fly straight through a ghost. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onShot(com.destroystokyo.paper.event.entity.ProjectileCollideEvent event) {
        if (ghost(event.getCollidedWith())) {
            event.setCancelled(true);
        }
    }

    /** A ghost standing where a block goes doesn't stop it being placed. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onBuild(BlockCanBuildEvent event) {
        if (event.isBuildable()) {
            return;
        }
        Collection<Entity> inside = event.getBlock().getWorld().getNearbyEntities(BoundingBox.of(event.getBlock()));
        boolean anyGhost = false;
        for (Entity e : inside) {
            if (ghost(e)) {
                anyGhost = true;
            } else if (e instanceof org.bukkit.entity.LivingEntity || e instanceof org.bukkit.entity.Vehicle) {
                return; // someone real is in the way
            }
        }
        if (anyGhost && event.getMaterial().isSolid() && event.getBlock().isReplaceable()) {
            event.setBuildable(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTarget(EntityTargetEvent event) {
        if (ghost(event.getTarget())) {
            event.setCancelled(true);
        }
    }

    /** Buttons, doors, chests, plates, tripwires, farmland: nothing answers to a ghost. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onTouch(PlayerInteractEvent event) {
        if (Ghosts.is(event.getPlayer())) {
            event.setCancelled(true);
            // ...except to a game that lets those who are out go on with something (Sabotage: their work).
            if (event.getClickedBlock() != null && event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND) {
                com.phuwmc.core.minigames.framework.Match match = m.runtime().matchOf(event.getPlayer().getUniqueId());
                if (match != null && match.state() == com.phuwmc.core.minigames.framework.MatchState.RUNNING
                        && match.ghostClicked(event.getPlayer(), event.getClickedBlock())) {
                    m.clickUsed(event.getPlayer().getUniqueId()); // not also the compass or the bed in their hand
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTouchEntity(PlayerInteractEntityEvent event) {
        if (Ghosts.is(event.getPlayer())) {
            event.setCancelled(true);
            // A picture on a console is the console (ArenaDecor).
            if (event.getRightClicked() instanceof org.bukkit.entity.ItemFrame frame && event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND) {
                com.phuwmc.core.minigames.framework.Match match = m.runtime().matchOf(event.getPlayer().getUniqueId());
                if (match != null && match.state() == com.phuwmc.core.minigames.framework.MatchState.RUNNING
                        && ArenaDecor.targets(frame).stream().anyMatch(b -> match.ghostClicked(event.getPlayer(), b))) {
                    m.clickUsed(event.getPlayer().getUniqueId());
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickup(EntityPickupItemEvent event) {
        if (ghost(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onArrowPickup(org.bukkit.event.player.PlayerPickupArrowEvent event) {
        if (Ghosts.is(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onXp(com.destroystokyo.paper.event.player.PlayerPickupExperienceEvent event) {
        if (Ghosts.is(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (Ghosts.is(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    /** Their own inventory stays as it is; a menu they have open (the player list, the bet menu) still works. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onOwnInventory(InventoryClickEvent event) {
        if (ghost(event.getWhoClicked()) && event.getClickedInventory() != null
                && event.getClickedInventory() == event.getView().getBottomInventory()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFood(FoodLevelChangeEvent event) {
        if (ghost(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSplash(PotionSplashEvent event) {
        for (org.bukkit.entity.LivingEntity hit : event.getAffectedEntities()) {
            if (ghost(hit)) {
                event.setIntensity(hit, 0.0);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onRide(VehicleEnterEvent event) {
        if (ghost(event.getEntered())) {
            event.setCancelled(true);
        }
    }

    /** The server takes a player who leaves out of the tab list of those who see them only. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onLeave(org.bukkit.event.player.PlayerQuitEvent event) {
        com.phuwmc.core.minigames.framework.TabGhosts.gone(event.getPlayer());
    }

    /**
     * Someone joins: they don't see the ghosts that are about. And a player who was a ghost when the
     * server stopped or they dropped out is themselves again, unless a match still has them watching.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player joined = event.getPlayer();
        com.phuwmc.core.minigames.framework.TabGhosts.joined(joined);
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other != joined && Ghosts.is(other)) {
                joined.hidePlayer(plugin, other);
            }
        }
        if (Ghosts.is(joined)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Match match = joined.isOnline() ? m.runtime().matchOf(joined.getUniqueId()) : null;
                if (joined.isOnline() && (match == null || !match.isSpectator(joined.getUniqueId()))) {
                    Sessions.unghost(joined);
                }
            }, 20L);
        }
    }
}
