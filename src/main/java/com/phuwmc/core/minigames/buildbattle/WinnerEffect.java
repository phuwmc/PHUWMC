package com.phuwmc.core.minigames.buildbattle;

import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.MatchState;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The celebration around the winning plot when Build Battle's winner is announced: two streams
 * of particles spiralling up around the plot, and bursts like fireworks above it. Particles only
 * (no rockets, no entities), a fixed amount per tick, and it stops by itself, so it can't lag
 * the server or leave anything behind in the arena.
 */
final class WinnerEffect {

    enum Style {
        SPIRAL, FIREWORKS, BOTH;

        static Style of(String text) {
            for (Style s : values()) {
                if (s.name().equalsIgnoreCase(text == null ? "" : text.trim())) {
                    return s;
                }
            }
            return null;
        }
    }

    /**
     * @param seconds how long it lasts (0 = off)
     * @param amount  how much: particles per stream of the spiral each step, and the size of a burst
     */
    record Settings(boolean enabled, Style style, Particle spiral, Particle burst, int seconds, int amount) {
    }

    /** How often the effect is drawn, in ticks. */
    static final int STEP = 2;

    private WinnerEffect() {
    }

    /** A particle that needs nothing extra to be shown (no colour, block or item), or null. */
    static Particle particle(String name) {
        try {
            Particle p = Particle.valueOf(name == null ? "" : name.trim().toUpperCase(Locale.ROOT));
            return p.getDataType() == Void.class ? p : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Where a stream of the spiral is at a step: {x offset, height, z offset} from the middle of the
     * plot's floor. It circles the plot at {@code radius} and climbs from the floor to {@code height}
     * once every {@code lap} steps, then starts again at the floor.
     */
    static double[] spiral(int step, int stream, int streams, double radius, double height, int lap) {
        double angle = step * 0.30 + stream * (2 * Math.PI / Math.max(1, streams));
        double up = height * ((step % Math.max(1, lap)) / (double) Math.max(1, lap));
        return new double[]{Math.cos(angle) * radius, up, Math.sin(angle) * radius};
    }

    /**
     * Starts the celebration around a plot. It runs while the match is showing its result and for at
     * most the set number of seconds.
     *
     * @param centre the middle of the plot, at floor height
     */
    static void play(Plugin plugin, Match match, Location centre, int plotSize, int plotHeight, Settings s) {
        World w = centre.getWorld();
        if (!s.enabled() || s.seconds() <= 0 || w == null) {
            return;
        }
        double radius = Math.max(2.0, plotSize / 2.0);
        double height = Math.max(4.0, Math.min(plotHeight, 14));
        int steps = s.seconds() * 20 / STEP;
        int[] step = {0};
        BukkitTask[] task = new BukkitTask[1];
        task[0] = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            if (step[0] >= steps || match.state() != MatchState.ENDING) {
                task[0].cancel();
                return;
            }
            try {
                if (s.style() != Style.FIREWORKS) {
                    for (int stream = 0; stream < 2; stream++) {
                        double[] at = spiral(step[0], stream, 2, radius, height, 40);
                        w.spawnParticle(s.spiral(), centre.getX() + at[0], centre.getY() + 0.3 + at[1], centre.getZ() + at[2],
                                s.amount(), 0.12, 0.12, 0.12, 0.01, null, true);
                    }
                }
                // A burst twice a second, somewhere above the plot.
                if (s.style() != Style.SPIRAL && step[0] % (10 / STEP) == 0) {
                    ThreadLocalRandom r = ThreadLocalRandom.current();
                    Location at = centre.clone().add(r.nextDouble(-radius, radius) * 0.8, height * r.nextDouble(0.5, 1.0),
                            r.nextDouble(-radius, radius) * 0.8);
                    w.spawnParticle(s.burst(), at, s.amount() * 8, 0.1, 0.1, 0.1, 0.25, null, true);
                    w.playSound(at, step[0] % 20 == 0 ? Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST : Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1.2f,
                            (float) r.nextDouble(0.9, 1.3));
                    if (step[0] % 20 == 0) {
                        w.playSound(at, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1.0f, 1.0f);
                    }
                }
            } catch (RuntimeException e) {
                // A particle this server doesn't know how to show: stop, the result itself is unaffected.
                plugin.getLogger().warning("[Build Battle] The winner effect stopped: " + e);
                task[0].cancel();
                return;
            }
            step[0]++;
        }, 1L, STEP);
    }
}
