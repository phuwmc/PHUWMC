package com.phuwmc.core.minigames;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;

import java.util.List;

/**
 * What an admin hung up or stood in an arena: item frames, paintings, armour stands, displays and PHUWMC's own
 * holograms and boards. An arena's saved blocks don't hold these, so they are left alone when it is put
 * back after a match, and nobody in a match can break, turn or empty them. What players place during a match
 * (Build Battle) is marked, and goes with the rest.
 */
final class ArenaDecor implements Listener {

    /** On what was placed during a match. */
    static final String PLACED = "phuwmc_match_placed";

    private final Runtime rt;
    private final List<NamespacedKey> ours;

    ArenaDecor(MinigamesModule m, Runtime rt) {
        this.rt = rt;
        this.ours = List.of(new NamespacedKey(m.plugin(), "hologram"), new NamespacedKey(m.plugin(), "anim-hologram"), new NamespacedKey(m.plugin(), "board"));
    }

    /** Whether this stays when the arena it is in is put back. */
    boolean stays(Entity e) {
        if (e.getScoreboardTags().contains(PLACED)) {
            return false;
        }
        if (e instanceof Hanging || e instanceof ArmorStand || e instanceof Display) {
            if (e.isPersistent()) { // (what the games themselves make never is)
                return true;
            }
        }
        return (e instanceof Display || e instanceof Interaction) && ours.stream().anyMatch(k -> e.getPersistentDataContainer().has(k));
    }

    private boolean kept(Entity e) {
        return (e instanceof Hanging || e instanceof ArmorStand) && stays(e) && rt.inUse(e.getLocation());
    }

    private boolean plays(Entity who) {
        return who instanceof Player p && rt.matchOf(p.getUniqueId()) != null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHang(HangingPlaceEvent event) {
        if (plays(event.getPlayer())) {
            event.getEntity().addScoreboardTag(PLACED);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(EntityPlaceEvent event) {
        if (plays(event.getPlayer())) {
            event.getEntity().addScoreboardTag(PLACED);
        }
    }

    /** Nothing breaks them while a match runs or the blocks are being put back, except an admin who is not in it. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(HangingBreakEvent event) {
        if (event instanceof HangingBreakByEntityEvent by && by.getRemover() instanceof Player && !plays(by.getRemover())) {
            return;
        }
        if (kept(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    /** A hit takes the picture out of a frame, and an armour stand apart. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof ItemFrame) && !(event.getEntity() instanceof ArmorStand) || !kept(event.getEntity())) {
            return;
        }
        Entity by = event instanceof EntityDamageByEntityEvent e ? e.getDamager() : null;
        if (by instanceof Projectile shot && shot.getShooter() instanceof Player p) {
            by = p;
        }
        if (!(by instanceof Player) || plays(by)) {
            event.setCancelled(true);
        }
    }

    /** A right click turns what is in a frame. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTurn(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof ItemFrame && plays(event.getPlayer()) && kept(event.getRightClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDress(PlayerArmorStandManipulateEvent event) {
        if (plays(event.getPlayer()) && kept(event.getRightClicked())) {
            event.setCancelled(true);
        }
    }
}
