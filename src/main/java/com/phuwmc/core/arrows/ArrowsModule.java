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
                           boolean pearls) {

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
                settings = new Settings(false, false, Set.of(), 0, 1, 1, true, 0, false, 1, false);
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
                clamp(y.getDouble("thrown-speed", 1.3), 0.2, 3), y.getBoolean("ender-pearls", false));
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
