package com.phuwmc.core.challenges;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Durations;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * challenges.yml, already checked. A broken question is skipped with a warning so one bad
 * entry cannot stop the rest.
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
        long guaranteedXp,
        List<RewardPool.Entry> rewards,
        MathQuestions.Rules math,
        List<Question> questions
) {

    /**
     * One question from challenges.yml.
     *
     * @param answers  every accepted answer, in the form {@link Answers} compares
     * @param shown    the answer as written first in the file, for "the answer was ..."
     * @param timeMs   this question's own time limit, or 0 for the general one
     */
    public record Question(String id, boolean enabled, String category, int weight, String text, Set<String> answers,
                           String shown, long timeMs) {
    }

    /** Shortest gap the automatic clock will use, so a typo cannot start a challenge every second. */
    public static final long MIN_GAP = 10 * Durations.SECOND;

    public List<Question> enabledQuestions() {
        return questions.stream().filter(Question::enabled).toList();
    }

    /** How many different things can be asked: the written questions that are on, plus one for made-up sums. */
    public int pool() {
        return enabledQuestions().size() + (math.enabled() && math.weight() > 0 ? 1 : 0);
    }

    public Question byId(String id) {
        if (id == null) {
            return null;
        }
        for (Question q : questions) {
            if (q.id().equalsIgnoreCase(id)) {
                return q;
            }
        }
        return null;
    }

    public static ChallengeSettings parse(Cfg c) {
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
        MathQuestions.Rules math = math(c);
        List<Question> questions = questions(c);
        if (questions.stream().noneMatch(Question::enabled) && !(math.enabled() && math.weight() > 0)) {
            c.warn("No questions are enabled, so no challenge will start until one is.");
        }
        if (c.user().isSet("challenges") && !c.user().isSet("questions")) {
            c.warn("challenges: (jump, break, craft...) is no longer used: challenges are questions answered in chat now."
                    + " The built-in questions are used until this file has a questions: section.");
        }
        return new ChallengeSettings(c.bool("enabled"), time(c, "start-delay", 0, 3 * Durations.MINUTE), min, max,
                time(c, "cooldown", 0, 2 * Durations.MINUTE), time(c, "time-limit", MIN_GAP, Durations.MINUTE),
                c.integer("min-players", 1, 1000), List.copyOf(worlds), Set.copyOf(modes),
                c.integer("guaranteed-xp", 0, 1_000_000), List.copyOf(rewards), math, List.copyOf(questions));
    }

    private static MathQuestions.Rules math(Cfg c) {
        List<String> ops = new ArrayList<>();
        for (String raw : stringList(c, "math.operations")) {
            String op = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            switch (op) {
                case "add", "+", "plus" -> ops.add("add");
                case "subtract", "-", "minus" -> ops.add("subtract");
                case "multiply", "x", "*", "times" -> ops.add("multiply");
                case "" -> {
                    // blank line
                }
                default -> c.warn("math.operations '" + raw + "' should be add, subtract or multiply. Skipped.");
            }
        }
        if (ops.isEmpty()) {
            ops.add("add");
        }
        return new MathQuestions.Rules(c.bool("math.enabled"), c.integer("math.weight", 0, 1_000_000), List.copyOf(ops),
                c.integer("math.add-max", 2, 1_000_000), c.integer("math.multiply-max", 2, 1000));
    }

    private static List<Question> questions(Cfg c) {
        ConfigurationSection section = c.user().isSet("questions")
                ? c.user().getConfigurationSection("questions")
                : c.bundled().getConfigurationSection("questions");
        List<Question> out = new ArrayList<>();
        if (section == null) {
            if (c.user().isSet("questions")) {
                c.warn("questions should list named questions, each with question: and answers:.");
            }
            return out;
        }
        for (String id : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(id);
            String where = "questions." + id;
            if (entry == null) {
                c.warn(where + " should have question: and answers:. Skipped.");
                continue;
            }
            if (!id.matches("[A-Za-z0-9_-]{1,48}")) {
                c.warn(where + ": names use letters, numbers, - and _ (up to 48). Skipped.");
                continue;
            }
            String text = entry.getString("question", "");
            if (text == null || text.isBlank()) {
                c.warn(where + " has no question. Skipped.");
                continue;
            }
            List<String> raw = new ArrayList<>();
            if (entry.isList("answers")) {
                for (Object o : entry.getList("answers", List.of())) {
                    addAnswer(raw, o);
                }
            } else if (entry.isSet("answers")) {
                addAnswer(raw, entry.get("answers"));
            }
            if (entry.isSet("answer")) {
                addAnswer(raw, entry.get("answer"));
            }
            Set<String> answers = Answers.accepted(raw);
            if (answers.isEmpty()) {
                c.warn(where + " has no answers, so nobody could win it. Skipped.");
                continue;
            }
            int weight = entry.getInt("weight", 1);
            if (weight < 0) {
                c.warn(where + ".weight can't be negative. Using 0 (that question is never picked by chance).");
                weight = 0;
            }
            long timeMs = 0;
            if (entry.isSet("time-limit")) {
                Long parsed = Durations.parseInterval(String.valueOf(entry.get("time-limit")).trim());
                if (parsed == null || parsed < MIN_GAP) {
                    c.warn(where + ".time-limit should be a time of at least 10s, like 45s or 2m. Using the general time-limit.");
                } else {
                    timeMs = parsed;
                }
            }
            String shown = raw.stream().filter(a -> a != null && !a.isBlank()).findFirst().orElse("").strip();
            out.add(new Question(id, entry.getBoolean("enabled", true), entry.getString("category", "general").trim(), weight,
                    text.strip(), java.util.Collections.unmodifiableSet(answers), shown, timeMs));
        }
        return out;
    }

    /** YAML reads a bare yes, no, true or false as a switch, not a word: both spellings are accepted then. */
    private static void addAnswer(List<String> raw, Object o) {
        if (o instanceof Boolean flag) {
            raw.add(flag ? "yes" : "no");
            raw.add(flag ? "true" : "false");
        } else if (o != null) {
            raw.add(String.valueOf(o));
        }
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
}
