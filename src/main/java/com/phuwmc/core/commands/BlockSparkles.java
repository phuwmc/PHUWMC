package com.phuwmc.core.commands;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The sparkle styles a /blockcmd block can have: which particles, and how they move around the
 * block. Particles are looked up by name, so one a Minecraft version renames is skipped.
 */
final class BlockSparkles {

    /** How the particles move: circling the block, rising off it, falling onto it, or popping around it. */
    enum Motion { ORBIT, RISE, FALL, BURST }

    record Style(List<String> particles, Motion motion, List<Color> colours) {
    }

    private static Color c(int rgb) {
        return Color.fromRGB(rgb);
    }

    /** Every style, in the order /blockcmd lists them. "sparkles" is the original look. */
    static final Map<String, Style> STYLES = new LinkedHashMap<>();

    static {
        STYLES.put("sparkles", new Style(List.of("END_ROD", "HAPPY_VILLAGER"), Motion.ORBIT, List.of()));
        STYLES.put("flame", new Style(List.of("FLAME"), Motion.ORBIT, List.of()));
        STYLES.put("soul", new Style(List.of("SOUL_FIRE_FLAME"), Motion.ORBIT, List.of()));
        STYLES.put("gold", new Style(List.of("DUST"), Motion.ORBIT, List.of(c(0xFFD43B), c(0xF0A020), c(0xFFF4B8))));
        STYLES.put("rainbow", new Style(List.of("DUST"), Motion.ORBIT,
                List.of(c(0xFF3B3B), c(0xFF9A1F), c(0xFFE14D), c(0x3EE35A), c(0x3B9DFF), c(0x7D3BE0))));
        STYLES.put("dragon", new Style(List.of("DRAGON_BREATH"), Motion.ORBIT, List.of()));
        STYLES.put("ender", new Style(List.of("PORTAL"), Motion.BURST, List.of()));
        STYLES.put("hearts", new Style(List.of("HEART"), Motion.RISE, List.of()));
        STYLES.put("notes", new Style(List.of("NOTE"), Motion.RISE, List.of()));
        STYLES.put("enchant", new Style(List.of("ENCHANT"), Motion.RISE, List.of()));
        STYLES.put("emerald", new Style(List.of("HAPPY_VILLAGER"), Motion.RISE, List.of()));
        STYLES.put("bubbles", new Style(List.of("BUBBLE_POP"), Motion.RISE, List.of()));
        STYLES.put("smoke", new Style(List.of("CAMPFIRE_COSY_SMOKE"), Motion.RISE, List.of()));
        STYLES.put("witch", new Style(List.of("WITCH"), Motion.RISE, List.of()));
        STYLES.put("totem", new Style(List.of("TOTEM_OF_UNDYING"), Motion.RISE, List.of()));
        STYLES.put("snow", new Style(List.of("SNOWFLAKE"), Motion.FALL, List.of()));
        STYLES.put("cherry", new Style(List.of("CHERRY_LEAVES"), Motion.FALL, List.of()));
        STYLES.put("lava", new Style(List.of("DRIPPING_LAVA"), Motion.FALL, List.of()));
        STYLES.put("rain", new Style(List.of("DRIPPING_WATER"), Motion.FALL, List.of()));
        STYLES.put("crit", new Style(List.of("CRIT"), Motion.BURST, List.of()));
        STYLES.put("magic", new Style(List.of("ENCHANTED_HIT"), Motion.BURST, List.of()));
        STYLES.put("electric", new Style(List.of("ELECTRIC_SPARK"), Motion.BURST, List.of()));
        STYLES.put("firework", new Style(List.of("FIREWORK"), Motion.BURST, List.of()));
    }

    private BlockSparkles() {
    }

    /** A style's name as typed ("on" is the original sparkles), or null when it isn't one; "" = off. */
    static String parse(String typed) {
        String t = typed == null ? "" : typed.trim().toLowerCase(java.util.Locale.ROOT);
        if (t.isEmpty() || t.equals("on") || t.equals("true")) {
            return "sparkles";
        }
        if (t.equals("off") || t.equals("none") || t.equals("false")) {
            return "";
        }
        return STYLES.containsKey(t) ? t : null;
    }

    private static Object data(Particle type, Color colour) {
        Class<?> t = type.getDataType();
        if (t == Void.class) {
            return Void.class;
        }
        if (t == Particle.DustOptions.class) {
            return new Particle.DustOptions(colour, 1.2f);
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

    private static void spawn(World w, String name, Location at, int count, double dx, double dy, double dz, double speed, Color colour) {
        Particle type;
        try {
            type = Particle.valueOf(name);
        } catch (IllegalArgumentException e) {
            return;
        }
        Object data = data(type, colour == null ? Color.WHITE : colour);
        if (data == null) {
            return;
        }
        if (data == Void.class) {
            w.spawnParticle(type, at, count, dx, dy, dz, speed);
        } else {
            w.spawnParticle(type, at, count, dx, dy, dz, speed, data);
        }
    }

    /** One moment of a style around the block whose centre is {@code c}. */
    static void draw(String key, World w, Location c, long tick) {
        Style s = STYLES.get(key);
        if (s == null) {
            return;
        }
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Color colour = s.colours().isEmpty() ? null : s.colours().get((int) (tick % s.colours().size()));
        String first = s.particles().get(0);
        switch (s.motion()) {
            case ORBIT -> {
                double a = tick * 0.35;
                for (int i = 0; i < 2; i++) {
                    double ang = a + i * Math.PI;
                    spawn(w, first, c.clone().add(Math.cos(ang) * 0.75, 0.1 + 0.4 * Math.sin(tick * 0.2), Math.sin(ang) * 0.75), 1, 0, 0, 0, 0, colour);
                }
                if (s.particles().size() > 1) {
                    spawn(w, s.particles().get(1), c.clone().add(0, 0.6, 0), 1, 0.4, 0.3, 0.4, 0, colour);
                }
            }
            case RISE -> {
                if ("NOTE".equals(first)) {
                    // A note's colour is its offset: count 0, and the note (0..24) / 24 as the x "speed".
                    w.spawnParticle(Particle.NOTE, c.clone().add(r.nextDouble(-0.4, 0.4), 0.7, r.nextDouble(-0.4, 0.4)), 0, r.nextInt(25) / 24.0, 0, 0, 1);
                } else {
                    spawn(w, first, c.clone().add(0, 0.6, 0), 1, 0.35, 0.1, 0.35, 0.02, colour);
                }
            }
            case FALL -> spawn(w, first, c.clone().add(0, 1.4, 0), 1, 0.45, 0.1, 0.45, 0, colour);
            case BURST -> spawn(w, first, c.clone().add(0, 0.5, 0), 2, 0.45, 0.45, 0.45, 0.05, colour);
        }
    }
}
