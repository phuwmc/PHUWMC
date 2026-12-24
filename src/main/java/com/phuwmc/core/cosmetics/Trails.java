package com.phuwmc.core.cosmetics;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * How each particle trail is drawn. A trail is drawn for one moving player, at a time {@code t}
 * (ticks), to the viewers given; every particle is looked up by name and given the data its type
 * needs, so a particle a Minecraft version renamed is skipped rather than breaking the others.
 */
final class Trails {

    /** How a trail moves: left at the feet, rising, falling from above, circling, a ring overhead, footprints. */
    enum Mode { BEHIND, RISE, FALL, BURST, DRIFT, SWIRL, ORBIT, HALO, STEPS }

    /** One trail: its particles (by name), how it moves, its colours (for dust), and how many per draw. */
    record Style(List<String> particles, Mode mode, List<Color> colours, int count, float size) {

        Style(List<String> particles, Mode mode, List<Color> colours, int count) {
            this(particles, mode, colours, count, 1.1f);
        }
    }

    private static Color c(int rgb) {
        return Color.fromRGB(rgb);
    }

    private static final List<Color> RAINBOW = List.of(c(0xFF3B3B), c(0xFF9A1F), c(0xFFE14D), c(0x3EE35A), c(0x3B9DFF), c(0x7D3BE0));

    static final Map<String, Style> STYLES = Map.ofEntries(
            Map.entry("flame", new Style(List.of("FLAME"), Mode.RISE, List.of(), 2)),
            Map.entry("hearts", new Style(List.of("HEART"), Mode.RISE, List.of(), 1)),
            Map.entry("notes", new Style(List.of("NOTE"), Mode.RISE, List.of(), 1)),
            Map.entry("snow", new Style(List.of("SNOWFLAKE"), Mode.FALL, List.of(), 2)),
            Map.entry("emerald", new Style(List.of("HAPPY_VILLAGER"), Mode.BEHIND, List.of(), 2)),
            Map.entry("crit", new Style(List.of("CRIT"), Mode.BURST, List.of(), 3)),
            Map.entry("clouds", new Style(List.of("CLOUD"), Mode.BEHIND, List.of(), 1)),
            Map.entry("bubbles", new Style(List.of("BUBBLE_POP"), Mode.RISE, List.of(), 2)),
            Map.entry("soul", new Style(List.of("SOUL_FIRE_FLAME"), Mode.RISE, List.of(), 2)),
            Map.entry("cherry", new Style(List.of("CHERRY_LEAVES"), Mode.FALL, List.of(), 2)),
            Map.entry("runes", new Style(List.of("ENCHANT"), Mode.RISE, List.of(), 4)),
            Map.entry("magic", new Style(List.of("ENCHANTED_HIT"), Mode.BURST, List.of(), 3)),
            Map.entry("ender", new Style(List.of("PORTAL"), Mode.SWIRL, List.of(), 6)),
            Map.entry("smoke", new Style(List.of("CAMPFIRE_COSY_SMOKE"), Mode.RISE, List.of(), 1)),
            Map.entry("water", new Style(List.of("DRIPPING_WATER"), Mode.FALL, List.of(), 2)),
            Map.entry("spores", new Style(List.of("SPORE_BLOSSOM_AIR"), Mode.DRIFT, List.of(), 3)),
            Map.entry("steps", new Style(List.of("DUST"), Mode.STEPS, List.of(c(0xFFD43B), c(0xF0A020)), 4)),
            Map.entry("rainbow", new Style(List.of("DUST"), Mode.BEHIND, RAINBOW, 2)),
            Map.entry("stardust", new Style(List.of("END_ROD"), Mode.DRIFT, List.of(), 1)),
            Map.entry("electric", new Style(List.of("ELECTRIC_SPARK"), Mode.BURST, List.of(), 3)),
            Map.entry("lava", new Style(List.of("DRIPPING_LAVA"), Mode.FALL, List.of(), 2)),
            Map.entry("sculk", new Style(List.of("SCULK_SOUL"), Mode.RISE, List.of(), 1)),
            Map.entry("witch", new Style(List.of("WITCH"), Mode.RISE, List.of(), 2)),
            Map.entry("helix", new Style(List.of("FLAME"), Mode.ORBIT, List.of(), 1)),
            Map.entry("halo", new Style(List.of("END_ROD"), Mode.HALO, List.of(), 1)),
            Map.entry("totem", new Style(List.of("TOTEM_OF_UNDYING"), Mode.BURST, List.of(), 3)),
            Map.entry("dragon", new Style(List.of("DRAGON_BREATH"), Mode.BEHIND, List.of(), 2)),
            Map.entry("galaxy", new Style(List.of("END_ROD", "PORTAL"), Mode.ORBIT, List.of(), 1)),
            Map.entry("firework", new Style(List.of("FIREWORK"), Mode.BURST, List.of(), 2)),
            Map.entry("gold", new Style(List.of("FALLING_DUST"), Mode.FALL, List.of(), 2)));

    private Trails() {
    }

    /** A particle by its name in this Minecraft version, or null. */
    static Particle particle(String name) {
        try {
            return Particle.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The data a particle type needs (a colour, a block...), {@code NONE} when it needs none, or null when it can't be given. */
    private static final Object NONE = new Object();

    private static Object data(Particle type, Color colour, float size) {
        Class<?> t = type.getDataType();
        if (t == Void.class) {
            return NONE;
        }
        if (t == Particle.DustOptions.class) {
            return new Particle.DustOptions(colour, size);
        }
        if (t == Color.class) {
            return colour;
        }
        if (t == Float.class) {
            return 1.0f;
        }
        if (t == Integer.class) {
            return 0;
        }
        if (t == org.bukkit.block.data.BlockData.class) {
            return Material.GOLD_BLOCK.createBlockData();
        }
        return null;
    }

    static void spawn(List<Player> viewers, String name, Location at, int count, double dx, double dy, double dz, double speed, Color colour) {
        spawn(viewers, name, at, count, dx, dy, dz, speed, colour, 1.1f);
    }

    /** size: how big dust is; the other particles have their own. */
    static void spawn(List<Player> viewers, String name, Location at, int count, double dx, double dy, double dz, double speed, Color colour, float size) {
        Particle type = particle(name);
        if (type == null) {
            return;
        }
        Object data = data(type, colour == null ? Color.WHITE : colour, size);
        if (data == null) {
            return;
        }
        for (Player v : viewers) {
            if (data == NONE) {
                v.spawnParticle(type, at, count, dx, dy, dz, speed);
            } else {
                v.spawnParticle(type, at, count, dx, dy, dz, speed, data);
            }
        }
    }

    /**
     * Draws one moment of a trail for a moving player.
     *
     * @param tick  a counter that goes up each draw (for colours and circling)
     * @param moved how far they moved since the last draw (footprints are spaced by distance)
     */
    static void draw(String key, Player p, List<Player> viewers, long tick, double[] stepDistance, double moved) {
        Style s = STYLES.get(key);
        if (s != null && !viewers.isEmpty()) {
            draw(s, p, viewers, tick, stepDistance, moved);
        }
    }

    static void draw(Style s, Player p, List<Player> viewers, long tick, double[] stepDistance, double moved) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location base = p.getLocation();
        Vector back = base.getDirection().setY(0);
        back = back.lengthSquared() < 1e-6 ? new Vector() : back.normalize().multiply(-0.35);
        Location feet = base.clone().add(back).add(0, 0.1, 0);
        Color colour = s.colours().isEmpty() ? null : s.colours().get((int) (tick % s.colours().size()));
        String particle = s.particles().get((int) (tick % s.particles().size()));
        switch (s.mode()) {
            case BEHIND -> spawn(viewers, particle, feet.add(0, 0.15, 0), s.count(), 0.15, 0.1, 0.15, 0.01, colour, s.size());
            case RISE -> {
                if ("NOTE".equals(particle)) {
                    // A note's colour is its offset: count 0 and the note (0..24) / 24 as the "x speed".
                    for (Player v : viewers) {
                        v.spawnParticle(Particle.NOTE, feet.clone().add(r.nextDouble(-0.2, 0.2), 0.5, r.nextDouble(-0.2, 0.2)), 0,
                                r.nextInt(25) / 24.0, 0, 0, 1);
                    }
                } else {
                    spawn(viewers, particle, feet.add(0, 0.3, 0), s.count(), 0.2, 0.25, 0.2, 0.01, colour, s.size());
                }
            }
            case FALL -> spawn(viewers, particle, base.clone().add(0, 2.3, 0), s.count(), 0.45, 0.1, 0.45, 0, colour, s.size());
            case BURST -> spawn(viewers, particle, feet.add(0, 0.3, 0), s.count(), 0.2, 0.2, 0.2, 0.08, colour, s.size());
            case DRIFT -> spawn(viewers, particle, feet.add(0, 0.6, 0), s.count(), 0.3, 0.4, 0.3, 0.005, colour, s.size());
            case SWIRL -> spawn(viewers, particle, base.clone().add(0, 0.9, 0), s.count(), 0.3, 0.5, 0.3, 0.5, colour, s.size());
            case ORBIT -> {
                // Two points circling the body, climbing from the feet to the head and back.
                double a = tick * 0.55, h = 0.1 + 1.8 * (0.5 + 0.5 * Math.sin(tick * 0.18));
                for (int i = 0; i < 2; i++) {
                    double ang = a + i * Math.PI;
                    Location at = base.clone().add(Math.cos(ang) * 0.6, h, Math.sin(ang) * 0.6);
                    spawn(viewers, s.particles().get(i % s.particles().size()), at, 1, 0, 0, 0, 0, colour, s.size());
                }
            }
            case HALO -> {
                for (int i = 0; i < 3; i++) {
                    double ang = tick * 0.4 + i * (2 * Math.PI / 3);
                    spawn(viewers, particle, base.clone().add(Math.cos(ang) * 0.35, 2.25, Math.sin(ang) * 0.35), 1, 0, 0, 0, 0, colour, s.size());
                }
            }
            case STEPS -> {
                stepDistance[0] += moved;
                if (stepDistance[0] < 0.45) {
                    return;
                }
                stepDistance[0] = 0;
                // Left and right feet in turn, on the ground.
                Vector side = base.getDirection().setY(0);
                side = side.lengthSquared() < 1e-6 ? new Vector(1, 0, 0) : new Vector(-side.getZ(), 0, side.getX()).normalize().multiply(tick % 2 == 0 ? 0.15 : -0.15);
                Location at = base.clone().add(side).add(0, 0.05, 0);
                for (Color col : s.colours().isEmpty() ? List.of(Color.WHITE) : s.colours()) {
                    spawn(viewers, particle, at, Math.max(1, s.count() / 2), 0.06, 0, 0.06, 0, col, s.size());
                }
            }
        }
    }
}
