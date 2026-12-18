package com.phuwmc.core.spawn;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * spawn.yml spawn-effects: potion effects (e.g. Speed and Jump Boost) that last as long as a player
 * is within a radius of the main spawn, and go when they leave it, change world, join a minigame or log out.
 * Only effects this gave are taken away: a potion the player drank is left alone.
 */
final class SpawnEffects {

    /** One effect: its type and amplifier (level 1 = amplifier 0). */
    record Effect(PotionEffectType type, int amplifier) {
    }

    record Settings(boolean enabled, int radius, List<Effect> effects, boolean particles, boolean skipMinigames) {

        static Settings from(Cfg c) {
            List<Effect> effects = new ArrayList<>();
            for (String line : c.lines("spawn-effects.effects")) {
                Effect e = parse(line);
                if (e == null) {
                    c.warn("spawn-effects.effects: \"" + line + "\" is not an effect and level, e.g. \"speed 2\". Skipped.");
                } else {
                    effects.add(e);
                }
            }
            return new Settings(c.bool("spawn-effects.enabled"), c.integer("spawn-effects.radius", 1, 100000), List.copyOf(effects),
                    c.bool("spawn-effects.show-particles"), c.bool("spawn-effects.skip-in-minigames"));
        }
    }

    /** "speed 2" = Speed II; the level is optional (1). */
    static Effect parse(String line) {
        String[] parts = line.trim().toLowerCase(Locale.ROOT).replace("minecraft:", "").split("\\s+");
        if (parts.length == 0 || parts.length > 2 || parts[0].isEmpty()) {
            return null;
        }
        PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft(parts[0]));
        if (type == null) {
            return null;
        }
        int level = 1;
        if (parts.length == 2) {
            try {
                level = Integer.parseInt(parts[1]);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (level < 1 || level > 255) {
            return null;
        }
        return new Effect(type, level - 1);
    }

    private final PHUWMCCore plugin;
    private final SpawnModule spawn;
    /** Players who have the spawn effects from this right now. */
    private final Set<UUID> given = new HashSet<>();
    private volatile Settings settings;
    /** What was given, so effects taken out of the config on reload are still removed. */
    private List<Effect> lastGiven = List.of();

    SpawnEffects(PHUWMCCore plugin, SpawnModule spawn) {
        this.plugin = plugin;
        this.spawn = spawn;
    }

    void settings(Settings s) {
        Settings old = settings;
        if (old != null && !old.effects().equals(s.effects())) {
            removeAll();
        }
        settings = s;
    }

    /** Every second: give the effects inside the radius, take them away outside it. */
    void tick() {
        Settings s = settings;
        if (s == null) {
            return;
        }
        SpawnStore.Point main = spawn.store() == null ? null : spawn.store().get(SpawnStore.MAIN);
        Location centre = main == null ? null : main.toLocation();
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            boolean inside = s.enabled() && centre != null && centre.getWorld() == p.getWorld()
                    && horizontalDistanceSquared(p.getLocation(), centre) <= (double) s.radius() * s.radius()
                    && !(s.skipMinigames() && plugin.minigames() != null && plugin.minigames().isEnabled() && plugin.minigames().owns(p));
            if (inside) {
                give(p, s);
            } else if (given.contains(p.getUniqueId())) {
                remove(p);
            }
        }
    }

    private static double horizontalDistanceSquared(Location a, Location b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }

    private void give(Player p, Settings s) {
        for (Effect e : s.effects()) {
            PotionEffect now = p.getPotionEffect(e.type());
            // Leave a stronger one (or the same one already given) alone.
            if (now != null && (now.getAmplifier() > e.amplifier() || (now.getAmplifier() == e.amplifier() && now.isInfinite()))) {
                continue;
            }
            p.addPotionEffect(new PotionEffect(e.type(), PotionEffect.INFINITE_DURATION, e.amplifier(), true, s.particles(), true));
        }
        given.add(p.getUniqueId());
        lastGiven = s.effects();
    }

    /** Takes away the infinite effects this gave (same level), nothing else. */
    void remove(Player p) {
        if (!given.remove(p.getUniqueId())) {
            return;
        }
        List<Effect> effects = new ArrayList<>(lastGiven);
        Settings s = settings;
        if (s != null) {
            effects.addAll(s.effects());
        }
        for (Effect e : effects) {
            PotionEffect now = p.getPotionEffect(e.type());
            if (now != null && now.isInfinite() && now.getAmplifier() == e.amplifier()) {
                p.removePotionEffect(e.type());
            }
        }
    }

    void removeAll() {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            remove(p);
        }
        given.clear();
    }
}
