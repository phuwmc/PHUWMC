package com.phuwmc.core.challenges;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Objective sentences from messages.yml. The number and the block or item name are filled in here. */
public final class ChallengeText {

    private static final Set<String> DEFAULT_FISH = Set.of("cod", "salmon", "pufferfish", "tropical_fish");

    private ChallengeText() {
    }

    public static String label(String type, int count, List<String> targets, Map<String, String> templates) {
        String thing = pretty(targets == null || targets.isEmpty() ? "" : targets.get(0));
        if (targets != null && targets.size() > 1) {
            StringBuilder joined = new StringBuilder();
            for (String target : targets) {
                if (!joined.isEmpty()) {
                    joined.append(" or ");
                }
                joined.append(pretty(target));
            }
            thing = joined.toString();
        }
        String key = switch (type) {
            case "jump" -> count == 1 ? "objective-jump-one" : "objective-jump";
            case "break" -> "objective-break";
            case "kill" -> killKey(count, targets);
            case "craft" -> "objective-craft";
            case "collect" -> "objective-collect";
            case "fish" -> fishKey(count, targets);
            case "travel" -> count == 1 ? "objective-travel-one" : "objective-travel";
            default -> "";
        };
        String template = templates == null ? "" : templates.getOrDefault(key, "");
        if (template.isEmpty()) {
            template = type + " %count%";
        }
        return template.replace("%count%", String.valueOf(count)).replace("%block%", noun(thing, count))
                .replace("%item%", noun(thing, count)).replace("%target%", noun(thing, count));
    }

    /** "4m 12s", "5m", or "12s". */
    public static String clock(long millis) {
        long seconds = Math.max(0, millis / 1000);
        if (seconds < 60) {
            return seconds + "s";
        }
        long minutes = seconds / 60;
        long rest = seconds % 60;
        return rest == 0 ? minutes + "m" : minutes + "m " + rest + "s";
    }

    private static String killKey(int count, List<String> targets) {
        if (targets != null && targets.size() == 1 && targets.get(0).equals("hostile")) {
            return count == 1 ? "objective-kill-one" : "objective-kill-hostile";
        }
        return "objective-kill";
    }

    private static String fishKey(int count, List<String> targets) {
        if (count == 1 && targets != null && new HashSet<>(targets).equals(DEFAULT_FISH)) {
            return "objective-fish-one";
        }
        return count == 1 ? "objective-fish-item" : "objective-fish";
    }

    static String pretty(String key) {
        if (key == null || key.isEmpty()) {
            return "";
        }
        if (key.equals("hostile")) {
            return "hostile mob";
        }
        if (key.equals("any")) {
            return "anything";
        }
        return key.replace('_', ' ');
    }

    /** A small English plural. Materials that are named like a mass ("cobblestone") stay as they are. */
    static String noun(String name, int count) {
        if (count == 1 || name.isEmpty() || name.contains(" or ")) {
            return name;
        }
        if (name.endsWith("stone") || name.endsWith("dirt") || name.endsWith("sand") || name.endsWith("gravel")
                || name.endsWith("wood") || name.endsWith("ore") || name.endsWith("dust") || name.endsWith("s")) {
            return name;
        }
        if (name.endsWith("x") || name.endsWith("sh") || name.endsWith("ch")) {
            return name + "es";
        }
        return name + "s";
    }
}
