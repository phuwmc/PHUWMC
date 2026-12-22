package com.phuwmc.core.arrows;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.Module;
import com.phuwmc.core.core.ReloadResult;
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * arrows.yml: arrows from a bow with Power fly faster (further, flatter), like the ASAP plugin.
 * Works on every arrow a player's shot puts in the world, so extra arrows a game adds to a shot
 * (Turf Wars' Shredder) are as fast as the main one.
 */
public final class ArrowsModule extends Module implements Listener {

    /** The settings, see arrows.yml. */
    public record Settings(boolean enabled, boolean everywhere, Set<String> skipGames, double perLevel, double base,
                           double max, boolean keepDamage, double damagePerLevel, boolean crossbows, double thrown,
                           boolean pearls, boolean hits, double hitKnockback, double hitDamage, boolean hitsInMinigames) {

        /** How much faster an arrow from a bow with this Power level flies (1 = normal). */
        public double speed(int power) {
            return Math.max(0.1, Math.min(max, base * (1 + perLevel * Math.max(0, power))));
        }

        /**
         * What to multiply the arrow's base damage by. Minecraft multiplies it by the arrow's speed
         * when it hits, so keep-damage divides that speed back out.
         */
        public double damage(int power, double speed) {
            double d = keepDamage ? 1 / speed : 1;
            return d * (1 + damagePerLevel * Math.max(0, power));
        }
    }

    private final ConfigFile file;
    private Settings settings;

    public ArrowsModule(PHUWMCCore plugin) {
        super(plugin, "arrows");
        this.file = new ConfigFile(plugin, "arrows.yml");
    }

    @Override
    protected ReloadResult onEnable() {
        ReloadResult r = load();
        listen(this);
        return r;
    }

    @Override
    protected ReloadResult onReload() {
        return load();
    }

    private ReloadResult load() {
        YamlConfiguration y;
        try {
            y = file.loadUser();
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe("arrows.yml could not be read: " + e.getMessage());
            if (settings == null) {
                settings = new Settings(false, false, Set.of(), 0, 1, 1, true, 0, false, 1, false, false, 0, 0, false);
            }
            return ReloadResult.WARNINGS;
        }
        settings = parse(y);
        plugin.getLogger().info("[Arrows] " + (settings.enabled() ? String.format(Locale.ROOT,
                "Arrows fly %.2fx as fast (Power V %.2fx), thrown things %.2fx, %s.", settings.speed(0), settings.speed(5),
                settings.thrown(), settings.everywhere() ? "everywhere" : "in minigames") : "Off."));
        return ReloadResult.SUCCESS;
    }

    static Settings parse(YamlConfiguration y) {
        List<String> skip = y.getStringList("skip-games");
        double max = clamp(y.getDouble("max-speed", 2.5), 1, 5);
        return new Settings(y.getBoolean("enabled", true), "everywhere".equalsIgnoreCase(y.getString("where", "minigames")),
                skip.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet()),
                clamp(y.getDouble("speed-per-power-level", 0.2), 0, 2), clamp(y.getDouble("base-speed", 1.0), 0.2, 5), max,
                y.getBoolean("keep-damage", true), clamp(y.getDouble("damage-per-power-level", 0), 0, 2), y.getBoolean("crossbows", false),
                clamp(y.getDouble("thrown-speed", 1.3), 0.2, 3), y.getBoolean("ender-pearls", false),
                y.getBoolean("snowball-hits.enabled", true), clamp(y.getDouble("snowball-hits.knockback", 0.4), 0, 3),
                clamp(y.getDouble("snowball-hits.damage", 0), 0, 40), y.getBoolean("snowball-hits.in-minigames", true));
    }

    private static double clamp(double v, double lo, double hi) {
        return Double.isNaN(v) ? lo : Math.max(lo, Math.min(hi, v));
    }

    public Settings settings() {
        return settings;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        Settings s = settings;
        if (s == null || !s.enabled() || !(event.getEntity().getShooter() instanceof Player p)) {
            return;
        }
        if (!s.everywhere()) {
            var minigames = plugin.minigames();
            String game = minigames == null ? null : minigames.gameOf(p.getUniqueId());
            if (game == null || s.skipGames().contains(game)) {
                return;
            }
        }
        org.bukkit.entity.Projectile projectile = event.getEntity();
        if (thrown(projectile, s)) {
            if (Math.abs(s.thrown() - 1) > 1.0E-3) {
                projectile.setVelocity(projectile.getVelocity().multiply(s.thrown()));
            }
            return;
        }
        if (!(projectile instanceof AbstractArrow arrow)) {
            return;
        }
        ItemStack bow = weapon(p, s.crossbows());
        if (bow == null) {
            return;
        }
        int power = bow.getType() == Material.BOW ? bow.getEnchantmentLevel(Enchantment.POWER) : 0;
        double speed = s.speed(power);
        double damage = s.damage(power, speed);
        if (Math.abs(speed - 1) > 1.0E-3) {
            arrow.setVelocity(arrow.getVelocity().multiply(speed));
        }
        if (Math.abs(damage - 1) > 1.0E-3) {
            arrow.setDamage(arrow.getDamage() * damage);
        }
    }

    /** Snowball and egg hits we push ourselves, so Minecraft's own (zero-damage) hit doesn't push twice. */
    private final java.util.Set<java.util.UUID> pushed = new java.util.HashSet<>();

    /** Snowballs and eggs hit players again: a push and a flinch, wherever they are. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onThrownHit(org.bukkit.event.entity.ProjectileHitEvent event) {
        Settings s = settings;
        org.bukkit.entity.Projectile projectile = event.getEntity();
        if (s == null || !s.hits() || !(projectile instanceof org.bukkit.entity.Snowball || projectile instanceof org.bukkit.entity.Egg)
                || !(event.getHitEntity() instanceof Player victim) || !(projectile.getShooter() instanceof Player thrower)
                || victim.equals(thrower) || victim.getGameMode() == org.bukkit.GameMode.SPECTATOR || com.phuwmc.core.minigames.framework.Ghosts.is(victim)
                || victim.getGameMode() == org.bukkit.GameMode.CREATIVE) {
            return;
        }
        if (!s.hitsInMinigames()) {
            var minigames = plugin.minigames();
            if (minigames != null && (minigames.gameOf(victim.getUniqueId()) != null || minigames.gameOf(thrower.getUniqueId()) != null)) {
                return;
            }
        }
        org.bukkit.util.Vector dir = projectile.getVelocity().setY(0);
        if (dir.lengthSquared() < 1.0E-6) {
            dir = victim.getLocation().toVector().subtract(thrower.getLocation().toVector()).setY(0);
        }
        if (dir.lengthSquared() > 1.0E-6 && s.hitKnockback() > 0) {
            dir.normalize().multiply(s.hitKnockback());
            victim.setVelocity(victim.getVelocity().multiply(0.5).add(new org.bukkit.util.Vector(dir.getX(), victim.isOnGround() ? Math.min(0.4, 0.25 + s.hitKnockback() * 0.25) : 0.1, dir.getZ())));
        }
        float yaw = (float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ())) - victim.getLocation().getYaw();
        victim.playHurtAnimation(yaw);
        victim.getWorld().playSound(victim.getLocation(), org.bukkit.Sound.ENTITY_PLAYER_HURT, 0.6f, 1.2f);
        pushed.add(projectile.getUniqueId());
        plugin.getServer().getScheduler().runTask(plugin, () -> pushed.remove(projectile.getUniqueId()));
        if (s.hitDamage() > 0) {
            // Real damage goes through the usual rules (no PvP in the hub, team mates in games...).
            victim.damage(s.hitDamage(), thrower);
        }
    }

    /** Minecraft's own hit from that projectile would push the player a second time: it is dropped. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onThrownDamage(org.bukkit.event.entity.EntityDamageByEntityEvent event) {
        if (pushed.contains(event.getDamager().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    /** Thrown things that get thrown-speed: snowballs, eggs, tridents, wind charges (and pearls if set). */
    private static boolean thrown(org.bukkit.entity.Projectile p, Settings s) {
        return p instanceof org.bukkit.entity.Snowball || p instanceof org.bukkit.entity.Egg || p instanceof org.bukkit.entity.Trident
                || p instanceof org.bukkit.entity.WindCharge || s.pearls() && p instanceof org.bukkit.entity.EnderPearl;
    }

    /** The bow (or crossbow) the player is shooting with: main hand first, as Minecraft does. */
    private static ItemStack weapon(Player p, boolean crossbows) {
        for (ItemStack item : new ItemStack[]{p.getInventory().getItemInMainHand(), p.getInventory().getItemInOffHand()}) {
            if (item.getType() == Material.BOW || crossbows && item.getType() == Material.CROSSBOW) {
                return item;
            }
        }
        return null;
    }
}
