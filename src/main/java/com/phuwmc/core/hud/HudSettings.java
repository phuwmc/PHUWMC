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
public record HudSettings(int updateTicks, Map<String, Sidebar> sidebars, List<Bar> bars, ActionBar actionBar, Hotbar hotbar) {

    /**
     * The hotbar HUD: small panels drawn beside and above the hotbar with the resource pack.
     *
     * @param updateTicks ticks between redraws (40 at most: the action bar line fades after that)
     * @param layouts     named presets; players pick one with /hud layout
     */
    public record Hotbar(boolean enabled, int updateTicks, String defaultLayout, Map<String, Layout> layouts) {
    }

    public record Layout(String id, List<Element> elements) {
    }

    /**
     * One panel.
     *
     * @param anchor     left (of the hotbar), right (of the hotbar) or center
     * @param row        0 = level with the hotbar, 1 and 2 = one and two lines higher, 3 = above the hearts and armour
     * @param offset     pixels from the hotbar's edge, or from the middle of the screen for center
     * @param cycleTicks how long each face shows when there are several
     */
    public record Element(String id, String anchor, int row, int offset, boolean backdrop, int cycleTicks, List<Face> faces,
                          List<String> worlds, String permission) {
    }

    /** What a panel shows: an icon, a short text, and an optional progress bar. Hidden while showIf is empty. */
    public record Face(String icon, String text, net.kyori.adventure.text.format.TextColor color, String bar, String showIf) {
    }

    private static Hotbar hotbar(Cfg c) {
        Map<String, Layout> layouts = new LinkedHashMap<>();
        ConfigurationSection ls = sectionOf(c, "hotbar-hud.layouts");
        if (ls != null) {
            for (String id : ls.getKeys(false)) {
                ConfigurationSection l = ls.getConfigurationSection(id);
                if (l == null) {
                    continue;
                }
                List<Element> elements = new ArrayList<>();
                for (String key : l.getKeys(false)) {
                    ConfigurationSection e = l.getConfigurationSection(key);
                    if (e == null || (e.isBoolean("enabled") && !e.getBoolean("enabled"))) {
                        continue;
                    }
                    String where = "hotbar-hud.layouts." + id + "." + key;
                    String anchor = e.getString("anchor", "left").toLowerCase(Locale.ROOT);
                    if (!List.of("left", "right", "center").contains(anchor)) {
                        c.warn(where + ".anchor should be left, right or center. Using left.");
                        anchor = "left";
                    }
                    int row = e.getInt("row", 0);
                    if (row < 0 || row > 3) {
                        c.warn(where + ".row should be 0, 1, 2 or 3. Using 0.");
                        row = 0;
                    }
                    List<Face> faces = new ArrayList<>();
                    if (e.isList("cycle")) {
                        for (Map<?, ?> m : e.getMapList("cycle")) {
                            faces.add(face(c, where + ".cycle", m.get("icon"), m.get("text"), m.get("color"), m.get("bar"), m.get("show-if")));
                        }
                    } else {
                        faces.add(face(c, where, e.get("icon"), e.get("text"), e.get("color"), e.get("bar"), e.get("show-if")));
                    }
                    elements.add(new Element(key, anchor, row, Math.max(-400, Math.min(400, e.getInt("offset", 8))),
                            e.getBoolean("backdrop", true), (int) Math.max(20, Math.round(e.getDouble("cycle-seconds", 5) * 20)),
                            List.copyOf(faces), lower(e.getStringList("worlds")), e.getString("permission", "")));
                }
                layouts.put(id.toLowerCase(Locale.ROOT), new Layout(id.toLowerCase(Locale.ROOT), List.copyOf(elements)));
            }
        }
        String def = c.string("hotbar-hud.default-layout").toLowerCase(Locale.ROOT);
        if (!layouts.isEmpty() && !layouts.containsKey(def)) {
            String first = layouts.keySet().iterator().next();
            c.warn("hotbar-hud.default-layout \"" + def + "\" is not one of the layouts. Using " + first + ".");
            def = first;
        }
        return new Hotbar(c.bool("hotbar-hud.enabled"), c.integer("hotbar-hud.update-interval-ticks", 2, 40), def,
                java.util.Collections.unmodifiableMap(layouts));
    }

    private static Face face(Cfg c, String where, Object icon, Object text, Object color, Object bar, Object showIf) {
        net.kyori.adventure.text.format.TextColor col = color == null ? null : com.phuwmc.core.core.Text.parseColor(String.valueOf(color));
        if (color != null && col == null) {
            c.warn(where + ".color \"" + color + "\" is not a colour (a name or #RRGGBB). Using white.");
        }
        return new Face(icon == null ? "" : String.valueOf(icon).trim().toLowerCase(Locale.ROOT), text == null ? "" : String.valueOf(text),
                col == null ? net.kyori.adventure.text.format.TextColor.color(0xFFFFFF) : col, bar == null ? "" : String.valueOf(bar),
                showIf == null ? "" : String.valueOf(showIf));
    }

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
                : java.util.Collections.unmodifiableMap(sidebars), List.copyOf(bars), ab, hotbar(c));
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
