package com.phuwmc.core.minigames.framework;

import com.phuwmc.core.core.Cfg;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.Collection;
import java.util.Locale;
import java.util.Random;

/**
 * Creepy sounds for the hunted (Murder Mystery's Innocents near the Murderer, Hunters vs Runners'
 * Runners near a Hunter). Only the player who is close hears them, at their own position, so they
 * give away that danger is near but not where. A heartbeat once a second that gets louder and higher
 * as the danger gets closer (twice a second when very close), and now and then a scare sound.
 */
public final class Dread {

    /**
     * @param enabled     on or off
     * @param radius      how close (blocks) before a player hears anything
     * @param heartbeat   the heartbeat sound (a Minecraft sound name such as entity.warden.heartbeat; "" = none)
     * @param scare       the scare sound now and then ("" = none)
     * @param scareChance percent chance each second of the scare sound, while within half the radius
     */
    public record Settings(boolean enabled, double radius, String heartbeat, String scare, int scareChance) {

        public static Settings from(Cfg c, String section) {
            String p = section + ".";
            return new Settings(c.bool(p + "enabled"), c.decimal(p + "radius", 2.0, 64.0), sound(c.string(p + "heartbeat-sound")),
                    sound(c.string(p + "scare-sound")), c.integer(p + "scare-chance", 0, 100));
        }

        private static String sound(String raw) {
            String s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            return s.startsWith("minecraft:") ? s.substring(10) : s;
        }
    }

    private Dread() {
    }

    /** Once a second while a match runs: every listener near the closest danger hears it. */
    public static void tick(Plugin plugin, Settings s, Collection<Player> dangers, Collection<Player> listeners, Random random) {
        if (s == null || !s.enabled() || dangers.isEmpty()) {
            return;
        }
        for (Player p : listeners) {
            double closest = closest(p, dangers);
            if (closest > s.radius()) {
                continue;
            }
            double near = 1.0 - closest / s.radius(); // 0 at the edge, 1 right next to it
            float volume = (float) (0.35 + 0.65 * near), pitch = (float) (0.7 + 0.6 * near);
            if (!s.heartbeat().isEmpty()) {
                play(p, s.heartbeat(), volume, pitch);
                if (near > 0.66) {
                    plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                        if (p.isOnline()) {
                            play(p, s.heartbeat(), volume, pitch);
                        }
                    }, 10L);
                }
            }
            if (!s.scare().isEmpty() && near >= 0.5 && random.nextInt(100) < s.scareChance()) {
                play(p, s.scare(), 0.7f, 0.6f + random.nextFloat() * 0.3f);
            }
        }
    }

    /** The same for dangers that are not players (a mob the game controls): where each one is. */
    public static void tickAt(Plugin plugin, Settings s, Collection<Location> dangers, Collection<Player> listeners, Random random) {
        if (s == null || !s.enabled() || dangers.isEmpty()) {
            return;
        }
        for (Player p : listeners) {
            Location at = p.getLocation();
            double closest = Double.MAX_VALUE;
            for (Location d : dangers) {
                if (d.getWorld() != null && d.getWorld().equals(at.getWorld())) {
                    closest = Math.min(closest, d.distance(at));
                }
            }
            if (closest > s.radius()) {
                continue;
            }
            double near = 1.0 - closest / s.radius();
            float volume = (float) (0.35 + 0.65 * near), pitch = (float) (0.7 + 0.6 * near);
            if (!s.heartbeat().isEmpty()) {
                play(p, s.heartbeat(), volume, pitch);
                if (near > 0.66) {
                    plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                        if (p.isOnline()) {
                            play(p, s.heartbeat(), volume, pitch);
                        }
                    }, 10L);
                }
            }
            if (!s.scare().isEmpty() && near >= 0.5 && random.nextInt(100) < s.scareChance()) {
                play(p, s.scare(), 0.7f, 0.6f + random.nextFloat() * 0.3f);
            }
        }
    }

    static double closest(Player p, Collection<Player> dangers) {
        Location at = p.getLocation();
        double best = Double.MAX_VALUE;
        for (Player d : dangers) {
            if (d != p && d.getWorld().equals(at.getWorld())) {
                best = Math.min(best, d.getLocation().distance(at));
            }
        }
        return best;
    }

    private static void play(Player p, String sound, float volume, float pitch) {
        p.playSound(p.getLocation(), "minecraft:" + sound, SoundCategory.HOSTILE, volume, pitch);
    }
}
