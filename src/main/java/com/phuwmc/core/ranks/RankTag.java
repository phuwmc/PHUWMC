package com.phuwmc.core.ranks;

import com.phuwmc.core.core.Cfg;
import org.bukkit.configuration.ConfigurationSection;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * An extra tag a player can hold on top of their rank, any number of them, such as Build Team.
 * Shown in front of (to the left of) the rank tag in chat, the tab list and nametags.
 *
 * @param display     MiniMessage, e.g. {@code <white>:bt:</white>} (a resource pack glyph)
 * @param picture     its picture in the resource pack, or null
 * @param permissions extra permissions holders get (true) or lose (false)
 */
public record RankTag(String id, String name, String display, Map<String, Boolean> permissions, String picture) {

    /** Holders also get phuwmc.tag.&lt;id&gt;, so other plugins can check it. */
    public String permission() {
        return "phuwmc.tag." + id;
    }

    /** ranks.yml "tags", in file order (the order they're shown in). */
    static Map<String, RankTag> readAll(Cfg c) {
        Map<String, RankTag> out = new LinkedHashMap<>();
        ConfigurationSection all = c.user().isConfigurationSection("tags") ? c.user().getConfigurationSection("tags")
                : c.bundled().getConfigurationSection("tags");
        if (all == null) {
            return out;
        }
        for (String key : all.getKeys(false)) {
            String id = key.toLowerCase(Locale.ROOT);
            ConfigurationSection s = all.getConfigurationSection(key);
            if (s == null || !id.matches("[a-z0-9_-]{1,32}")) {
                c.warn("tags." + key + " should be a section with a display (ids: a-z, 0-9, - and _). Skipped.");
                continue;
            }
            String display = s.getString("display", "");
            if (display.isBlank()) {
                c.warn("tags." + key + " has no display. Skipped.");
                continue;
            }
            Map<String, Boolean> perms = new LinkedHashMap<>();
            for (String node : s.getStringList("permissions")) {
                String n = node.trim();
                if (n.startsWith("-")) {
                    perms.put(n.substring(1), false);
                } else if (!n.isEmpty()) {
                    perms.put(n, true);
                }
            }
            out.put(id, new RankTag(id, s.getString("name", key), display, Map.copyOf(perms),
                    RankRegistry.picture(c, s, "tags." + key + ".", com.phuwmc.core.core.Pictures.tag(id, s.getString("name", key)))));
        }
        return out;
    }

    /** This tag in the row in front of a name. */
    public com.phuwmc.core.core.Pictures.Part part() {
        return new com.phuwmc.core.core.Pictures.Part(picture, display, picture == null ? "" : com.phuwmc.core.core.Text.escape(name));
    }

    /** The tags this player has, in the order of ranks.yml. */
    static List<com.phuwmc.core.core.Pictures.Part> parts(Map<String, RankTag> defined, List<String> held) {
        List<com.phuwmc.core.core.Pictures.Part> out = new java.util.ArrayList<>();
        for (RankTag t : defined.values()) {
            if (held.contains(t.id())) {
                out.add(t.part());
            }
        }
        return out;
    }
}
