package com.phuwmc.core.inventories;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Which inventory group each world belongs to (inventories.yml). Worlds in the same group
 * share one inventory; a world in no group is in "default". A world pattern may end in *
 * ("survival*" covers survival, survival_nether, survival_the_end).
 */
public record WorldGroups(Map<String, List<String>> groups) {

    public static final String DEFAULT = "default";

    public WorldGroups {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        groups.forEach((name, worlds) -> copy.put(name.toLowerCase(Locale.ROOT), List.copyOf(worlds)));
        groups = Collections.unmodifiableMap(copy);
    }

    public static boolean validName(String name) {
        return name != null && name.matches("[A-Za-z0-9_-]{1,32}");
    }

    /** The group of a world: an exact name wins over a pattern; the first group listed wins a tie. */
    public String of(String world) {
        String w = world.toLowerCase(Locale.ROOT);
        for (Map.Entry<String, List<String>> g : groups.entrySet()) {
            for (String each : g.getValue()) {
                if (each.equalsIgnoreCase(w)) {
                    return g.getKey();
                }
            }
        }
        for (Map.Entry<String, List<String>> g : groups.entrySet()) {
            for (String each : g.getValue()) {
                String p = each.toLowerCase(Locale.ROOT);
                if (p.endsWith("*") && w.startsWith(p.substring(0, p.length() - 1))) {
                    return g.getKey();
                }
            }
        }
        return DEFAULT;
    }
}
