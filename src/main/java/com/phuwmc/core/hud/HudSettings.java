package com.phuwmc.core.hud;

import com.phuwmc.core.core.Cfg;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** hud.yml, checked. Plain data. */
public record HudSettings(int updateTicks, Map<String, Sidebar> sidebars, List<Bar> bars, ActionBar actionBar) {

    /** In a line of a sidebar: what stands after it is on the right. */
    public static final String RIGHT = "<right>";

    /**
     * A sidebar preset. The first one whose worlds and permission match a player is theirs.
     *
     * @param title  MiniMessage; frames rotate every frameTicks when there are several
     * @param lines  up to 15 lines (MiniMessage and placeholders, per player)
     */
    public record Sidebar(String id, List<String> titleFrames, int frameTicks, List<String> lines, List<String> worlds,
                          String permission) {
    }

    /** A boss bar. progress: a number 0-1, or a placeholder expression like "%xp_progress%" (0-100 is divided by 100). */
    public record Bar(String id, String text, BossBar.Color color, BossBar.Overlay overlay, String progress,
                      List<String> worlds, String permission) {
    }

    public record ActionBar(boolean enabled, String text, List<String> worlds, String permission) {
    }

    static HudSettings from(Cfg c) {
        Map<String, Sidebar> sidebars = new LinkedHashMap<>();
        ConfigurationSection sec = sectionOf(c, "sidebars");
        if (sec != null) {
            for (String id : sec.getKeys(false)) {
                ConfigurationSection s = sec.getConfigurationSection(id);
                if (s == null) {
                    continue;
                }
                if (s.isBoolean("enabled") && !s.getBoolean("enabled")) {
                    continue;
                }
                List<String> title = s.isList("title") ? s.getStringList("title") : List.of(s.getString("title", ""));
                List<String> lines = new ArrayList<>(s.getStringList("lines"));
                if (lines.size() > 15) {
                    c.warn("sidebars." + id + " has " + lines.size() + " lines; a sidebar shows at most 15. Using the first 15.");
                    lines = new ArrayList<>(lines.subList(0, 15));
                }
                sidebars.put(id, new Sidebar(id, List.copyOf(title), Math.max(1, s.getInt("title-interval-ticks", 20)),
                        List.copyOf(lines), lower(s.getStringList("worlds")), s.getString("permission", "")));
            }
        }
        List<Bar> bars = new ArrayList<>();
        ConfigurationSection bs = sectionOf(c, "boss-bars");
        if (bs != null) {
            for (String id : bs.getKeys(false)) {
                ConfigurationSection b = bs.getConfigurationSection(id);
                if (b == null || (b.isBoolean("enabled") && !b.getBoolean("enabled"))) {
                    continue;
                }
                BossBar.Color color;
                try {
                    color = BossBar.Color.valueOf(b.getString("color", "red").toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    c.warn("boss-bars." + id + ".color should be pink, blue, red, green, yellow, purple or white. Using red.");
                    color = BossBar.Color.RED;
                }
                BossBar.Overlay overlay;
                String ov = b.getString("style", "progress").toLowerCase(Locale.ROOT).replace("segments-", "notched_").replace("-", "_");
                try {
                    overlay = BossBar.Overlay.valueOf(ov.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    c.warn("boss-bars." + id + ".style should be progress, notched_6, notched_10, notched_12 or notched_20. Using progress.");
                    overlay = BossBar.Overlay.PROGRESS;
                }
                bars.add(new Bar(id, b.getString("text", ""), color, overlay, String.valueOf(b.get("progress", "1.0")),
                        lower(b.getStringList("worlds")), b.getString("permission", "")));
            }
        }
        ActionBar ab = new ActionBar(c.bool("action-bar.enabled"), c.string("action-bar.text"),
                lower(c.lines("action-bar.worlds")), c.string("action-bar.permission"));
        return new HudSettings(c.integer("update-interval-ticks", 2, 200), Map.copyOf(sidebars).isEmpty() ? Map.of()
                : java.util.Collections.unmodifiableMap(sidebars), List.copyOf(bars), ab);
    }

    private static ConfigurationSection sectionOf(Cfg c, String path) {
        return c.user().isConfigurationSection(path) ? c.user().getConfigurationSection(path) : c.bundled().getConfigurationSection(path);
    }

    private static List<String> lower(List<String> in) {
        List<String> out = new ArrayList<>();
        in.forEach(s -> out.add(s.trim().toLowerCase(Locale.ROOT)));
        return List.copyOf(out);
    }

    /** Reads a progress value: a number from 0 to 1, or 0-100 (as a percentage); anything else is 1. */
    public static float progress(String value) {
        try {
            float f = Float.parseFloat(value.trim().replace("%", ""));
            if (f > 1) {
                f = f / 100f;
            }
            return Math.max(0f, Math.min(1f, f));
        } catch (NumberFormatException e) {
            return 1f;
        }
    }
}
