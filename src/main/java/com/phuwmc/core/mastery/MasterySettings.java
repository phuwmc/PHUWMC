package com.phuwmc.core.mastery;

import com.phuwmc.core.core.Cfg;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** mastery.yml: points for playing and winning, and how many each level takes. */
public record MasterySettings(int play, int win, List<Integer> levels, boolean tellEveryone, List<String> tiers, String tagText, Map<String, String> names) {

    /** The tags' colours, from low to high, and the colour of their words. */
    static final Map<String, String> TIERS = Map.of("bronze", "#B37654", "silver", "#97A0B2", "gold", "#DEAE21", "diamond", "#3FC4D0");

    public static MasterySettings from(Cfg c) {
        TreeSet<Integer> levels = new TreeSet<>();
        for (String line : c.lines("levels")) {
            try {
                int n = Integer.parseInt(line.trim());
                if (n > 0 && levels.size() < 20) {
                    levels.add(n);
                }
            } catch (NumberFormatException e) {
                c.warn("levels: \"" + line + "\" is not a whole number. It is left out.");
            }
        }
        if (levels.isEmpty()) {
            c.warn("levels has no numbers above 0. Using 5, 15, 35, 60 and 100.");
            levels.addAll(List.of(5, 15, 35, 60, 100));
        }
        List<String> tiers = new ArrayList<>();
        for (String line : c.lines("tag.tiers")) {
            String tier = line.trim().toLowerCase(java.util.Locale.ROOT);
            if (tier.equals("none") || TIERS.containsKey(tier)) {
                tiers.add(tier);
            } else {
                c.warn("tag.tiers: \"" + line + "\" is not none, bronze, silver, gold or diamond. It is left out.");
            }
        }
        if (tiers.isEmpty()) {
            tiers = List.of("none", "bronze", "silver", "gold", "diamond");
        }
        Map<String, String> names = new HashMap<>();
        var section = c.section("tag.names") != null ? c.section("tag.names") : c.bundledSection("tag.names");
        if (section != null) {
            section.getKeys(false).forEach(k -> names.put(k, String.valueOf(section.get(k))));
        }
        return new MasterySettings(c.integer("points.play", 0, 1000), c.integer("points.win", 0, 1000), List.copyOf(levels), c.bool("tell-everyone"), List.copyOf(tiers), c.string("tag.text"), Map.copyOf(names));
    }

    int points(int played, int won) {
        return Math.max(0, played) * play + Math.max(0, won) * win;
    }

    /** 0 before the first level. */
    int level(int points) {
        return (int) levels.stream().filter(n -> points >= n).count();
    }

    int top() {
        return levels.size();
    }

    /** The colour of the tag at a level, or null: none yet. The last level always has the last colour. */
    String tier(int level) {
        int at = tiers.size() - 1 - (levels.size() - level);
        return level <= 0 || at < 0 || tiers.get(at).equals("none") ? null : tiers.get(at);
    }

    /** What the tag of a game says at a level, "Gold Sumo"; "" while there is none. */
    String tag(String game, String name, int level) {
        String tier = tier(level);
        return tier == null ? "" : tagText.replace("<tier>", Character.toUpperCase(tier.charAt(0)) + tier.substring(1)).replace("<game>", names.getOrDefault(game, name));
    }
}
