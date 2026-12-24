package com.phuwmc.core.mastery;

import com.phuwmc.core.core.Cfg;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** mastery.yml: points for playing and winning, and how many each level takes. */
public record MasterySettings(int play, int win, List<Integer> levels, boolean tellEveryone, String tagText, List<String> colours, boolean bold,
                              String where, Map<String, String> names) {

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
        List<String> colours = new ArrayList<>();
        for (String line : c.lines("tag.colours")) {
            if (line.trim().matches("#[0-9a-fA-F]{6}") && colours.size() < 6) {
                colours.add(line.trim());
            } else {
                c.warn("tag.colours: \"" + line + "\" is not a colour like #FFAA00. It is left out.");
            }
        }
        Map<String, String> names = new HashMap<>();
        var section = c.section("tag.names") != null ? c.section("tag.names") : c.bundledSection("tag.names");
        if (section != null) {
            section.getKeys(false).forEach(k -> names.put(k, String.valueOf(section.get(k))));
        }
        return new MasterySettings(c.integer("points.play", 0, 1000), c.integer("points.win", 0, 1000), List.copyOf(levels), c.bool("tell-everyone"), c.string("tag.text"),
                colours.isEmpty() ? List.of("#FFAA00") : List.copyOf(colours), c.bool("tag.bold"), c.choice("tag.where", "both", "chat", "head"), Map.copyOf(names));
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

    /** What the tag of a game says. */
    String tag(String game, String name) {
        return tagText.replace("<game>", names.getOrDefault(game, name));
    }
}
