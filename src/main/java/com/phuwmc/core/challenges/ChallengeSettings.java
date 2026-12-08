package com.phuwmc.core.challenges;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Durations;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * challenges.yml, already checked. Broken challenges are skipped with a warning
 * so one bad entry cannot stop the rest.
 */
public record ChallengeSettings(
        boolean enabled,
        long startDelayMs,
        long minIntervalMs,
        long maxIntervalMs,
        long cooldownMs,
        long durationMs,
        int minPlayers,
        List<String> worlds,
        Set<String> modes,
        boolean bossBar,
        boolean actionBar,
        boolean travelHorizontal,
        double travelMaxStep,
        boolean travelVehicles,
        long guaranteedXp,
        List<RewardPool.Entry> rewards,
        List<Def> challenges
) {

    public record Def(String id, boolean enabled, String type, int weight, int minCount, int maxCount, List<String> targets) {
    }

    /** Types the listener knows how to score. A config entry of any other type is skipped. */
    public static final Set<String> TYPES = Set.of("jump", "break", "kill", "craft", "collect", "fish", "travel");

    /** Shortest gap the automatic clock will use, so a typo cannot start a challenge every second. */
    public static final long MIN_GAP = 10 * Durations.SECOND;

    private static final List<String> DEFAULT_FISH = List.of("cod", "salmon", "pufferfish", "tropical_fish");

    public List<Def> enabledChallenges() {
        return challenges.stream().filter(Def::enabled).toList();
    }

    public Def byId(String id) {
        if (id == null) {
            return null;
        }
        for (Def def : challenges) {
            if (def.id().equalsIgnoreCase(id)) {
                return def;
            }
        }
        return null;
    }

    public static ChallengeSettings parse(Cfg c) {
        return parse(c, TYPES);
    }

    public static ChallengeSettings parse(Cfg c, Set<String> knownTypes) {
        long min = time(c, "min-interval", MIN_GAP, 10 * Durations.MINUTE);
        long max = time(c, "max-interval", MIN_GAP, 18 * Durations.MINUTE);
        if (max < min) {
            c.warn("max-interval is shorter than min-interval. Using min-interval for both.");
            max = min;
        }
        List<String> worlds = new ArrayList<>();
        for (String world : stringList(c, "worlds")) {
            if (world != null && !world.isBlank()) {
                worlds.add(world.trim());
            }
        }
        Set<String> modes = modes(c);
        List<RewardPool.Entry> rewards = rewards(c);
        List<Def> defs = challenges(c, knownTypes);
        if (defs.stream().noneMatch(Def::enabled)) {
            c.warn("No challenges are enabled, so none will start until one is.");
        }
        return new ChallengeSettings(c.bool("enabled"), time(c, "start-delay", 0, 3 * Durations.MINUTE), min, max,
                time(c, "cooldown", 0, 2 * Durations.MINUTE), time(c, "duration", MIN_GAP, 5 * Durations.MINUTE),
                c.integer("min-players", 1, 1000), List.copyOf(worlds), Set.copyOf(modes), c.bool("boss-bar"),
                c.bool("action-bar"), c.bool("travel-horizontal"), c.decimal("travel-max-step", 1, 128),
                c.bool("travel-vehicles"), c.integer("guaranteed-xp", 0, 1_000_000), List.copyOf(rewards), List.copyOf(defs));
    }

    private static long time(Cfg c, String path, long minMs, long fallback) {
        String raw = c.string(path).trim();
        Long parsed = raw.equals("0") ? Long.valueOf(0) : Durations.parseInterval(raw);
        if (parsed == null) {
            c.warn(path + " '" + raw + "' isn't a time like 30s, 10m or 2m. Using the default.");
            return fallback;
        }
        if (parsed < minMs) {
            c.warn(path + " is under " + (minMs / 1000) + "s. Using " + (minMs / 1000) + "s.");
            return minMs;
        }
        return parsed;
    }

    private static List<String> stringList(Cfg c, String path) {
        if (c.user().isSet(path)) {
            if (c.user().isList(path)) {
                return c.user().getStringList(path);
            }
            if (c.user().isString(path)) {
                return List.of(c.user().getString(path, ""));
            }
            c.warn(path + " should be a list. Using the default.");
        }
        return c.bundled().getStringList(path);
    }

    private static Set<String> modes(Cfg c) {
        Set<String> modes = new LinkedHashSet<>();
        List<String> names = stringList(c, "modes");
        if (names.isEmpty()) {
            names = List.of("survival", "adventure");
        }
        for (String mode : names) {
            String name = mode == null ? "" : mode.trim().toLowerCase(Locale.ROOT);
            switch (name) {
                case "survival", "adventure", "creative" -> modes.add(name);
                case "spectator" -> c.warn("modes cannot include spectator. Players in spectator never compete.");
                case "" -> {
                    // blank line
                }
                default -> c.warn("modes '" + mode + "' should be survival, adventure or creative. Skipped.");
            }
        }
        if (modes.isEmpty()) {
            c.warn("modes has nothing usable. Using survival and adventure.");
            modes.add("survival");
            modes.add("adventure");
        }
        return modes;
    }

    private static List<RewardPool.Entry> rewards(Cfg c) {
        ConfigurationSection section = c.user().isSet("reward-pool")
                ? c.user().getConfigurationSection("reward-pool")
                : c.bundled().getConfigurationSection("reward-pool");
        List<RewardPool.Entry> out = new ArrayList<>();
        if (section == null) {
            if (c.user().isSet("reward-pool")) {
                c.warn("reward-pool should list named rewards. Winners only get the guaranteed XP.");
            }
            return out;
        }
        for (String id : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(id);
            String where = "reward-pool." + id;
            if (entry == null) {
                c.warn(where + " should have weight, min and max. Skipped.");
                continue;
            }
            if (!id.matches("[A-Za-z0-9_-]{1,32}")) {
                c.warn(where + ": names use letters, numbers, - and _ (up to 32). Skipped.");
                continue;
            }
            int weight = entry.getInt("weight", 1);
            if (weight < 0) {
                c.warn(where + ".weight can't be negative. Using 0 (that reward is off).");
                weight = 0;
            }
            if (weight == 0) {
                continue;
            }
            long min = entry.getLong("min", -1);
            long max = entry.getLong("max", -1);
            if (min < 1 || max < min) {
                c.warn(where + " needs min and max of at least 1, with max at least min. Skipped.");
                continue;
            }
            if (max > 1_000_000L) {
                c.warn(where + ".max is above 1000000. Using 1000000.");
                max = 1_000_000L;
            }
            String type = entry.getString("type", id).trim().toLowerCase(Locale.ROOT).replace('_', '-');
            String command = entry.getString("command", "").trim();
            String text = entry.getString("text", "");
            if (text == null) {
                text = "";
            }
            RewardPool.Kind kind = switch (type) {
                case "coins", "coin" -> RewardPool.Kind.COINS;
                case "bonus-xp", "bonusxp", "xp" -> RewardPool.Kind.BONUS_XP;
                case "command" -> RewardPool.Kind.COMMAND;
                default -> null;
            };
            if (kind == null) {
                c.warn(where + ".type '" + type + "' should be coins, bonus-xp or command. Skipped.");
                continue;
            }
            if (kind == RewardPool.Kind.COMMAND && command.isEmpty()) {
                c.warn(where + " is a command reward with no command. Skipped.");
                continue;
            }
            out.add(new RewardPool.Entry(id, kind, weight, min, max, command, text.trim()));
        }
        if (out.isEmpty()) {
            c.warn("reward-pool has no weighted rewards. Winners only get the guaranteed XP.");
        }
        return out;
    }

    private static List<Def> challenges(Cfg c, Set<String> knownTypes) {
        ConfigurationSection section = c.user().isSet("challenges")
                ? c.user().getConfigurationSection("challenges")
                : c.bundled().getConfigurationSection("challenges");
        List<Def> out = new ArrayList<>();
        if (section == null) {
            if (c.user().isSet("challenges")) {
                c.warn("challenges should be a list of named challenges. None are running.");
            }
            return out;
        }
        for (String id : section.getKeys(false)) {
            String where = "challenges." + id;
            if (!id.matches("[A-Za-z0-9_-]{1,32}")) {
                c.warn(where + ": names use letters, numbers, - and _ (up to 32). Skipped.");
                continue;
            }
            ConfigurationSection entry = section.getConfigurationSection(id);
            if (entry == null) {
                c.warn(where + " should have type and count. Skipped.");
                continue;
            }
            String type = entry.getString("type", "").trim().toLowerCase(Locale.ROOT);
            if (!knownTypes.contains(type)) {
                c.warn(where + ".type '" + type + "' is not one of " + String.join(", ", knownTypes) + ". Skipped.");
                continue;
            }
            if (entry.isSet("enabled") && !entry.isBoolean("enabled")) {
                c.warn(where + ".enabled should be true or false. Using true.");
            }
            boolean enabled = !entry.isBoolean("enabled") || entry.getBoolean("enabled");
            int weight = entry.getInt("weight", 1);
            if (weight < 0) {
                c.warn(where + ".weight can't be negative. Using 0.");
                weight = 0;
            }
            int[] range = counts(c, where, entry);
            if (range == null) {
                continue;
            }
            List<String> targets = targets(c, where, type, entry);
            if (targets == null) {
                continue;
            }
            out.add(new Def(id, enabled, type, weight, range[0], range[1], List.copyOf(targets)));
        }
        return out;
    }

    /** @return [min, max], or null when the entry should be skipped */
    private static int[] counts(Cfg c, String where, ConfigurationSection entry) {
        boolean hasMin = entry.isInt("min") || entry.isSet("min");
        boolean hasMax = entry.isInt("max") || entry.isSet("max");
        int count = entry.getInt("count", -1);
        if (!hasMin && !hasMax) {
            if (count < 1) {
                c.warn(where + " needs count of at least 1. Skipped.");
                return null;
            }
            return new int[]{count, count};
        }
        int min = entry.isSet("min") ? entry.getInt("min") : count;
        int max = entry.isSet("max") ? entry.getInt("max") : count;
        if (min < 1 || max < 1) {
            c.warn(where + " min and max must be at least 1. Skipped.");
            return null;
        }
        if (max < min) {
            c.warn(where + " max is below min. Swapping them.");
            return new int[]{max, min};
        }
        return new int[]{min, max};
    }

    /** @return the usable targets, or null when the entry should be skipped */
    private static List<String> targets(Cfg c, String where, String type, ConfigurationSection entry) {
        if (type.equals("jump") || type.equals("travel")) {
            return List.of();
        }
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (String key : List.of("blocks", "block", "items", "item", "targets", "target")) {
            if (entry.isList(key)) {
                for (String raw : entry.getStringList(key)) {
                    addName(names, raw);
                }
            } else if (entry.isString(key)) {
                addName(names, entry.getString(key));
            }
        }
        if (names.isEmpty() && type.equals("kill")) {
            names.add("hostile");
        }
        if (names.isEmpty() && type.equals("fish")) {
            names.addAll(DEFAULT_FISH);
        }
        if (names.isEmpty()) {
            c.warn(where + " needs a block, item or target. Skipped.");
            return null;
        }
        List<String> ok = new ArrayList<>();
        for (String name : names) {
            if (valid(type, name)) {
                ok.add(name);
            } else {
                c.warn(where + " target '" + name + "' isn't a " + expected(type) + ". Skipped that one.");
            }
        }
        if (ok.isEmpty()) {
            c.warn(where + " has no usable targets. Skipped.");
            return null;
        }
        return ok;
    }

    private static void addName(Set<String> names, String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        names.add(raw.trim().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_'));
    }

    private static boolean valid(String type, String name) {
        return switch (type) {
            case "break" -> block(Material.matchMaterial(name));
            case "collect", "craft" -> item(Material.matchMaterial(name));
            case "fish" -> name.equals("any") || item(Material.matchMaterial(name));
            case "kill" -> name.equals("hostile") || name.equals("any") || entity(name);
            default -> false;
        };
    }

    /**
     * Air is never a target. {@code isBlock} and {@code isItem} ask the server registry,
     * which unit tests do not start; if it is missing, a real material name is accepted.
     */
    private static boolean block(Material material) {
        if (material == null || air(material)) {
            return false;
        }
        try {
            return material.isBlock();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean item(Material material) {
        if (material == null || air(material)) {
            return false;
        }
        try {
            return material.isItem();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean air(Material material) {
        return material == Material.AIR || material == Material.CAVE_AIR || material == Material.VOID_AIR;
    }

    private static boolean entity(String name) {
        try {
            return Registry.ENTITY_TYPE.get(NamespacedKey.minecraft(name)) != null;
        } catch (IllegalArgumentException e) {
            return false;
        } catch (Throwable ignored) {
            return name.matches("[a-z0-9_./-]+");
        }
    }

    private static String expected(String type) {
        return switch (type) {
            case "break" -> "block";
            case "kill" -> "entity (or hostile)";
            default -> "item";
        };
    }
}
