package com.phuwmc.core.cosmetics;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;

/**
 * Arrow trails: particles left behind an arrow a player shoots, until it lands. Each style is its
 * particles (by name, so one a Minecraft version renamed is skipped), colours for dust, how many
 * per tick and how far they spread round the arrow.
 */
final class ArrowTrails {

    record Style(List<String> particles, List<Color> colours, int count, double spread) {
    }

    private static Color c(int rgb) {
        return Color.fromRGB(rgb);
    }

    private static final List<Color> RAINBOW = List.of(c(0xFF3B3B), c(0xFF9A1F), c(0xFFE14D), c(0x3EE35A), c(0x3B9DFF), c(0x7D3BE0));

    static final Map<String, Style> STYLES = Map.ofEntries(
            Map.entry("flame", new Style(List.of("FLAME"), List.of(), 2, 0.02)),
            Map.entry("soul", new Style(List.of("SOUL_FIRE_FLAME"), List.of(), 2, 0.02)),
            Map.entry("hearts", new Style(List.of("HEART"), List.of(), 1, 0.05)),
            Map.entry("notes", new Style(List.of("NOTE"), List.of(), 1, 0.05)),
            Map.entry("crit", new Style(List.of("CRIT"), List.of(), 3, 0.05)),
            Map.entry("magic", new Style(List.of("ENCHANTED_HIT"), List.of(), 3, 0.05)),
            Map.entry("runes", new Style(List.of("ENCHANT"), List.of(), 5, 0.1)),
            Map.entry("ender", new Style(List.of("PORTAL"), List.of(), 6, 0.1)),
            Map.entry("stardust", new Style(List.of("END_ROD"), List.of(), 1, 0.02)),
            Map.entry("witch", new Style(List.of("WITCH"), List.of(), 2, 0.05)),
            Map.entry("cherry", new Style(List.of("CHERRY_LEAVES"), List.of(), 2, 0.1)),
            Map.entry("snow", new Style(List.of("SNOWFLAKE"), List.of(), 2, 0.03)),
            Map.entry("bubbles", new Style(List.of("BUBBLE_POP"), List.of(), 2, 0.05)),
            Map.entry("emerald", new Style(List.of("HAPPY_VILLAGER"), List.of(), 2, 0.05)),
            Map.entry("electric", new Style(List.of("ELECTRIC_SPARK"), List.of(), 3, 0.05)),
            Map.entry("totem", new Style(List.of("TOTEM_OF_UNDYING"), List.of(), 3, 0.08)),
            Map.entry("dragon", new Style(List.of("DRAGON_BREATH"), List.of(), 2, 0.03)),
            Map.entry("sculk", new Style(List.of("SCULK_SOUL"), List.of(), 1, 0.02)),
            Map.entry("smoke", new Style(List.of("LARGE_SMOKE"), List.of(), 1, 0.02)),
            Map.entry("lava", new Style(List.of("LAVA"), List.of(), 1, 0.02)),
            Map.entry("firework", new Style(List.of("FIREWORK"), List.of(), 2, 0.02)),
            Map.entry("glow", new Style(List.of("GLOW"), List.of(), 2, 0.05)),
            Map.entry("redstone", new Style(List.of("DUST"), List.of(c(0xE02020)), 3, 0.05)),
            Map.entry("sky", new Style(List.of("DUST"), List.of(c(0x4FB8FF)), 3, 0.05)),
            Map.entry("gold", new Style(List.of("DUST"), List.of(c(0xFFD43B), c(0xF0A020)), 3, 0.05)),
            Map.entry("rainbow", new Style(List.of("DUST"), RAINBOW, 3, 0.04)),
            Map.entry("galaxy", new Style(List.of("END_ROD", "PORTAL", "WITCH"), List.of(), 2, 0.08)));

    private ArrowTrails() {
    }

    /** One tick of an arrow's trail where the arrow is now. */
    static void draw(String key, Location at, List<Player> viewers, long tick) {
        Style s = STYLES.get(key);
        if (s == null || viewers.isEmpty()) {
            return;
        }
        String name = s.particles().get((int) (tick % s.particles().size()));
        Color colour = s.colours().isEmpty() ? null : s.colours().get((int) (tick % s.colours().size()));
        Trails.spawn(viewers, name, at, s.count(), s.spread(), s.spread(), s.spread(), 0.0, colour);
    }
}
