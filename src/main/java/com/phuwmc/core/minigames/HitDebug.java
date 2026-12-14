package com.phuwmc.core.minigames;

import com.phuwmc.core.minigames.framework.Match;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ProjectileHitEvent;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * /minigames debug: every hit that touches a player of a match is written to the console (and to
 * whoever switched it on), as the first and the last plugin to see it: what hit whom, whether it was
 * cancelled, and the damage. For finding out why a hit didn't do what a game says it should, on a
 * server with other plugins. Off until switched on; off again after a restart.
 */
final class HitDebug implements Listener {

    private final MinigamesModule m;
    private final Runtime rt;
    private final Set<UUID> watchers = new HashSet<>();
    private boolean on;

    HitDebug(MinigamesModule m, Runtime rt) {
        this.m = m;
        this.rt = rt;
    }

    /** @return true when it is on now */
    boolean toggle(UUID watcher) {
        on = !on;
        watchers.clear();
        if (on && watcher != null) {
            watchers.add(watcher);
        }
        return on;
    }

    private void say(String line) {
        m.plugin().getLogger().info("[hit-debug] " + line);
        for (UUID id : watchers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.sendMessage("§8[hit-debug] §7" + line);
            }
        }
    }

    private String who(Entity e) {
        if (e == null) {
            return "none";
        }
        if (e instanceof Player p) {
            Match match = rt.matchOf(p.getUniqueId());
            return p.getName() + "(" + (match == null ? "no match" : match.game().id() + (match.isAlive(p.getUniqueId()) ? " alive" : " not alive")
                    + " " + match.state().name().toLowerCase(Locale.ROOT)) + ", " + p.getGameMode().name().toLowerCase(Locale.ROOT)
                    + ", hp " + Math.round(p.getHealth() * 10) / 10.0 + ")";
        }
        return e.getType().name().toLowerCase(Locale.ROOT);
    }

    private boolean inMatch(Entity e) {
        return e instanceof Player p && rt.matchOf(p.getUniqueId()) != null;
    }

    private void projectile(String when, ProjectileHitEvent event) {
        Projectile pr = event.getEntity();
        Entity shooter = pr.getShooter() instanceof Entity s ? s : null;
        if (!on || !(inMatch(shooter) || inMatch(event.getHitEntity()))) {
            return;
        }
        say(when + " ProjectileHit " + pr.getType().name().toLowerCase(Locale.ROOT) + " by " + who(shooter) + " hit entity " + who(event.getHitEntity())
                + (event.getHitBlock() == null ? "" : " block " + event.getHitBlock().getType().name().toLowerCase(Locale.ROOT))
                + " speed " + Math.round(pr.getVelocity().length() * 100) / 100.0 + " cancelled=" + event.isCancelled() + game(shooter));
    }

    private void damage(String when, EntityDamageEvent event) {
        Entity damager = event instanceof EntityDamageByEntityEvent by ? by.getDamager() : null;
        Entity source = damager instanceof Projectile pr && pr.getShooter() instanceof Entity s ? s : damager;
        if (!on || !(inMatch(event.getEntity()) || inMatch(source))) {
            return;
        }
        say(when + " Damage " + event.getCause().name().toLowerCase(Locale.ROOT) + " to " + who(event.getEntity())
                + (damager == null ? "" : " by " + damager.getType().name().toLowerCase(Locale.ROOT) + (source != damager ? " of " + who(source) : source instanceof Player ? " " + who(source) : ""))
                + " damage " + Math.round(event.getDamage() * 10) / 10.0 + " final " + Math.round(event.getFinalDamage() * 10) / 10.0
                + " cancelled=" + event.isCancelled() + game(source));
    }

    /** What the shooter's game says about them (Turf Wars: their kit and its arrow damage). */
    private String game(Entity shooter) {
        if (!(shooter instanceof Player p)) {
            return "";
        }
        Match match = rt.matchOf(p.getUniqueId());
        String more = match == null ? "" : match.debugOf(p);
        return more.isEmpty() ? "" : " [" + more + "]";
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void projectileFirst(ProjectileHitEvent event) {
        projectile("first", event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void projectileLast(ProjectileHitEvent event) {
        projectile("last ", event);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void damageFirst(EntityDamageEvent event) {
        damage("first", event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void damageLast(EntityDamageEvent event) {
        damage("last ", event);
    }
}
