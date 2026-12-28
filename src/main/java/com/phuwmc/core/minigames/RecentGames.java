package com.phuwmc.core.minigames;

import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.ToDoubleFunction;

/**
 * Which games the last sessions played (data/recent-games.yml), so the next one favours the others
 * (party.yml games.avoid-repeats). A game is never shut out: with few games ready, repeats still happen.
 */
final class RecentGames {

    /** How likely a game is against one that wasn't played lately: played last session, the one before, and the one before that. */
    private static final double[] LESS = {0.1, 0.35, 0.65};

    /** The newest session first; each the games that really started. */
    private final List<List<String>> sessions = new ArrayList<>();

    static RecentGames read(String yaml) {
        RecentGames out = new RecentGames();
        try {
            YamlConfiguration y = new YamlConfiguration();
            y.loadFromString(yaml);
            for (Object o : y.getList("sessions", List.of())) {
                if (o instanceof List<?> games && out.sessions.size() < LESS.length) {
                    out.sessions.add(new ArrayList<>(games.stream().map(String::valueOf).toList()));
                }
            }
        } catch (Exception e) {
            // Only a memory of what was played: start again.
        }
        return out;
    }

    static RecentGames load(Path file) {
        try {
            return java.nio.file.Files.exists(file) ? read(java.nio.file.Files.readString(file)) : new RecentGames();
        } catch (java.io.IOException e) {
            return new RecentGames();
        }
    }

    String write() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("The games of the last sessions, newest first (party.yml: games, avoid-repeats). Written by PHUWMC."));
        y.set("sessions", sessions);
        return y.saveToString();
    }

    /** A game of a session really begins. {@code first}: it is that session's first one. */
    void started(String game, boolean first) {
        if (first || sessions.isEmpty()) {
            sessions.add(0, new ArrayList<>());
            while (sessions.size() > LESS.length) {
                sessions.remove(sessions.size() - 1);
            }
        }
        if (!sessions.get(0).contains(game)) {
            sessions.get(0).add(game);
        }
    }

    /** 1 for a game that wasn't played lately, less the more recently it was. */
    double weight(String game) {
        for (int i = 0; i < sessions.size(); i++) {
            if (sessions.get(i).contains(game)) {
                return LESS[i];
            }
        }
        return 1;
    }

    /** Whether the session before this one played it. */
    boolean justPlayed(String game) {
        return !sessions.isEmpty() && sessions.get(0).contains(game);
    }

    /** A random order in which what weighs more tends to come first (with equal weights: a plain shuffle). */
    static <T> void shuffle(List<T> list, ToDoubleFunction<T> weight, Random random) {
        Map<T, Double> key = new java.util.IdentityHashMap<>();
        for (T t : list) {
            key.put(t, Math.pow(random.nextDouble(), 1 / Math.max(0.001, weight.applyAsDouble(t))));
        }
        list.sort(Comparator.comparingDouble((T t) -> key.get(t)).reversed());
    }

    /** The first round of every game, then the second maps: a short session has as many different games as it can. */
    static void differentFirst(List<String[]> rounds) {
        Set<String> seen = new HashSet<>();
        List<String[]> first = new ArrayList<>(), again = new ArrayList<>();
        for (String[] r : rounds) {
            (seen.add(r[0]) ? first : again).add(r);
        }
        rounds.clear();
        rounds.addAll(first);
        rounds.addAll(again);
    }
}
