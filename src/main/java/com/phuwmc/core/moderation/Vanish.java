package com.phuwmc.core.moderation;

import com.destroystokyo.paper.event.server.PaperServerListPingEvent;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Text;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.scheduler.BukkitTask;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * /vanish for staff. A vanished player is hidden from everyone without phuwmc.vanish.see:
 * not drawn, not in the tab list, not counted in the server list or %online_players%, not
 * suggested or found by PHUWMC's commands (/msg says "not online"), no join or quit
 * message, no advancement or death message, no item pickup, no mob targeting and no
 * pressure plates. Vanish is saved in the database, so it lasts through reconnects and
 * restarts.
 *
 * Paper can't hide everything: opening a chest still animates its lid for nearby players,
 * and other plugins' commands may still list vanished names.
 */
public final class Vanish implements Listener {

    public static final String USE = "phuwmc.vanish", SEE = "phuwmc.vanish.see";

    private final PHUWMCCore plugin;
    private final ModerationModule module;
    private final Set<UUID> vanished = ConcurrentHashMap.newKeySet();
    private BukkitTask actionBar;

    Vanish(PHUWMCCore plugin, ModerationModule module) {
        this.plugin = plugin;
        this.module = module;
    }

    void enable() {
        try {
            vanished.addAll(plugin.database().query(Punishments::vanished).get());
        } catch (Exception e) {
            plugin.getLogger().warning("Could not load vanished staff: " + e.getMessage());
        }
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            if (vanished.contains(p.getUniqueId())) {
                hide(p);
            }
        }
        actionBar = plugin.getServer().getScheduler().runTaskTimer(plugin, this::remind, 40, 40);
    }

    void disable() {
        if (actionBar != null) {
            actionBar.cancel();
            actionBar = null;
        }
        // Show everyone again while the module is off; the saved state comes back on enable.
        for (UUID id : List.copyOf(vanished)) {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null) {
                show(p);
            }
        }
        vanished.clear();
    }

    public boolean isVanished(Player p) {
        return p != null && vanished.contains(p.getUniqueId());
    }

    public int count() {
        int n = 0;
        for (UUID id : vanished) {
            if (plugin.getServer().getPlayer(id) != null) {
                n++;
            }
        }
        return n;
    }

    /** Turns vanish on or off for a player, saving it. */
    public void set(Player p, boolean on) {
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        if (on) {
            vanished.add(id);
            hide(p);
            if (module.settings().vanishFakeMessages()) {
                fakeMessage(p, false);
            }
        } else {
            vanished.remove(id);
            show(p);
            if (module.settings().vanishFakeMessages()) {
                fakeMessage(p, true);
            }
        }
        if (module.settings().vanishPersist() || !on) {
            plugin.database().transaction(c -> {
                Punishments.setVanished(c, id, on, now);
                return null;
            });
        }
        plugin.getLogger().info("[Moderation] " + p.getName() + (on ? " vanished." : " is visible again."));
    }

    private void hide(Player p) {
        p.setMetadata("vanished", new FixedMetadataValue(plugin, true));
        p.setCanPickupItems(false);
        p.setSleepingIgnored(true);
        p.setAffectsSpawning(false);
        p.setCollidable(false);
        for (Player other : plugin.getServer().getOnlinePlayers()) {
            if (other != p && !other.hasPermission(SEE)) {
                other.hidePlayer(plugin, p);
            }
        }
        // Their name disappears from other players' command suggestions.
        plugin.getServer().getOnlinePlayers().forEach(Player::updateCommands);
    }

    private void show(Player p) {
        p.removeMetadata("vanished", plugin);
        p.setCanPickupItems(true);
        p.setSleepingIgnored(plugin.isAfk(p.getUniqueId()));
        p.setAffectsSpawning(true);
        p.setCollidable(true);
        var cosmetics = plugin.cosmetics();
        boolean inWardrobe = cosmetics != null && cosmetics.inWardrobe(p.getUniqueId());
        for (Player other : plugin.getServer().getOnlinePlayers()) {
            // Someone in the wardrobe sees nobody, and is seen by nobody, until they leave it.
            if (other != p && !inWardrobe && (cosmetics == null || !cosmetics.inWardrobe(other.getUniqueId()))) {
                other.showPlayer(plugin, p);
            }
        }
        plugin.getServer().getOnlinePlayers().forEach(Player::updateCommands);
    }

    /** The usual join or quit message, so a vanishing player looks like they left. */
    private void fakeMessage(Player p, boolean join) {
        var spawn = plugin.spawn();
        if (spawn == null || !spawn.isEnabled() || !spawn.settings().joinMode().equals("custom")) {
            return;
        }
        String format = join ? spawn.settings().joinMessage() : spawn.settings().quitMessage();
        if (format.isBlank()) {
            return;
        }
        var line = Text.parse(plugin.placeholders().apply(format, p));
        for (Player other : plugin.getServer().getOnlinePlayers()) {
            if (other != p && !other.hasPermission(SEE)) {
                other.sendMessage(line);
            }
        }
    }

    private void remind() {
        String text = module.settings().vanishActionBar();
        if (text.isBlank()) {
            return;
        }
        var bar = Text.parse(text);
        for (UUID id : vanished) {
            Player p = plugin.getServer().getPlayer(id);
            if (p != null) {
                com.phuwmc.core.core.ActionBars.send(p, bar);
            }
        }
    }

    // ---- Keeping them hidden ---------------------------------------------------------------

    /** Early, so the vanished player is hidden before anyone sees them arrive. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        Player joined = event.getPlayer();
        if (vanished.contains(joined.getUniqueId())) {
            if (joined.hasPermission(USE)) {
                hide(joined);
                event.joinMessage(null);
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    if (joined.isOnline()) {
                        plugin.messages().send(joined, "moderation.still-vanished");
                    }
                }, 20);
            } else {
                // Lost the permission while away.
                vanished.remove(joined.getUniqueId());
                plugin.database().transaction(c -> {
                    Punishments.setVanished(c, joined.getUniqueId(), false, 0);
                    return null;
                });
            }
        }
        if (!joined.hasPermission(SEE)) {
            for (UUID id : vanished) {
                Player v = plugin.getServer().getPlayer(id);
                if (v != null && v != joined) {
                    joined.hidePlayer(plugin, v);
                }
            }
        }
    }

    /** After the spawn module's join message: make sure none is shown for a vanished player. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoinMessage(PlayerJoinEvent event) {
        if (isVanished(event.getPlayer())) {
            event.joinMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent event) {
        if (isVanished(event.getPlayer())) {
            event.quitMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent event) {
        if (isVanished(event.getPlayer())) {
            event.deathMessage(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAdvancement(PlayerAdvancementDoneEvent event) {
        if (isVanished(event.getPlayer())) {
            event.message(null);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player p && isVanished(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (event.getTarget() instanceof Player p && isVanished(p)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlate(PlayerInteractEvent event) {
        if (event.getAction() == Action.PHYSICAL && isVanished(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    /** Before the MOTD module: the count and the hover list leave vanished players out. */
    @EventHandler(priority = EventPriority.LOW)
    public void onPing(PaperServerListPingEvent event) {
        int hidden = count();
        if (hidden == 0) {
            return;
        }
        event.setNumPlayers(Math.max(0, event.getNumPlayers() - hidden));
        event.getListedPlayers().removeIf(info -> vanished.contains(info.id()));
    }
}
