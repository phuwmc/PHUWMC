package com.phuwmc.core.menus;

import com.phuwmc.core.PHUWMCCore;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Left-clicking another player opens their profile.
 * <p>
 * A left click on a player is also how you hit them, so by default the profile only opens when
 * the click did no damage (PvP is off there, or something protects them): the click is noted,
 * and if no hit from it has landed by the next tick, the menu opens. Where players can fight,
 * a left click stays a hit. Right clicks are never touched.
 */
final class ProfileClick implements Listener {

    /** When a left click opens the profile. */
    enum When {
        /** Only when the click didn't hurt them (the default). */
        NO_DAMAGE,
        /** Only while sneaking, and only when the click didn't hurt them. */
        SNEAKING,
        /** Always: the hit is cancelled. For servers with no PvP at all. */
        ALWAYS
    }

    record Settings(boolean enabled, When when, String menu) {
    }

    private static final long COOLDOWN_MS = 600;

    private final PHUWMCCore plugin;
    private final MenusModule menus;
    /** viewer -> the player they just clicked, until the next tick */
    private final Map<UUID, UUID> pending = new HashMap<>();
    private final Map<UUID, Long> last = new HashMap<>();

    ProfileClick(PHUWMCCore plugin, MenusModule menus) {
        this.plugin = plugin;
        this.menus = menus;
    }

    /** Whether this click may open a profile at all. Pure, for tests. */
    static boolean allowed(Settings s, boolean targetIsNpc, boolean canSeeTarget, boolean viewerInGame, boolean targetInGame,
                           boolean spectator, boolean sneaking) {
        if (!s.enabled() || targetIsNpc || !canSeeTarget || viewerInGame || targetInGame || spectator) {
            return false;
        }
        return s.when() != When.SNEAKING || sneaking;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onClick(PrePlayerAttackEntityEvent event) {
        if (!(event.getAttacked() instanceof Player target)) {
            return;
        }
        Player viewer = event.getPlayer();
        Settings s = menus.settings().playerClick();
        var games = plugin.minigames();
        boolean gamesOn = games != null && games.isEnabled();
        // Other plugins' NPCs that are real player entities carry this mark.
        if (!allowed(s, target.hasMetadata("NPC"), viewer.canSee(target) && plugin.canFind(viewer, target),
                gamesOn && games.owns(viewer), gamesOn && games.owns(target),
                viewer.getGameMode() == GameMode.SPECTATOR, viewer.isSneaking())) {
            return;
        }
        long now = System.currentTimeMillis();
        Long before = last.get(viewer.getUniqueId());
        if (before != null && now - before < COOLDOWN_MS) {
            return;
        }
        if (s.when() == When.ALWAYS) {
            event.setCancelled(true);
            last.put(viewer.getUniqueId(), now);
            menus.open(viewer, s.menu(), target);
            return;
        }
        UUID viewerId = viewer.getUniqueId(), targetId = target.getUniqueId();
        if (pending.put(viewerId, targetId) != null) {
            return; // already waiting on a click from this tick
        }
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            // Still noted: no hit from this click landed, so it was a look, not a fight.
            if (!targetId.equals(pending.remove(viewerId))) {
                return;
            }
            Player v = plugin.getServer().getPlayer(viewerId), t = plugin.getServer().getPlayer(targetId);
            if (v != null && t != null && v.getOpenInventory().getTopInventory().getType() == org.bukkit.event.inventory.InventoryType.CRAFTING) {
                last.put(viewerId, System.currentTimeMillis());
                menus.open(v, s.menu(), t);
            }
        });
    }

    /** The click did hurt them: it was a hit, so no profile. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player viewer && event.getEntity() instanceof Player target
                && target.getUniqueId().equals(pending.get(viewer.getUniqueId())) && event.getFinalDamage() > 0) {
            pending.remove(viewer.getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        pending.remove(event.getPlayer().getUniqueId());
        last.remove(event.getPlayer().getUniqueId());
    }
}
