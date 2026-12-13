package com.phuwmc.core.minigames.framework;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Puts the players of a team game on its teams. Players who came as a party (the same PHUWMC
 * team) stay on the same side when the sides can still be even; a party that is too big for
 * that is split as evenly as possible, so it never fills one side by itself. No Bukkit here,
 * so any team game can use it and the rules can be tested on their own.
 */
public final class TeamBalancer {

    private TeamBalancer() {
    }

    /**
     * @param players       everyone in the match, in the order they joined
     * @param party         a player's party (any text; the same text = the same party), or null or "" for none
     * @param teams         how many teams there are (at least 1)
     * @param keepTogether  false = parties are ignored and players simply take turns
     * @param maxDifference how many more players one team may have than another so that a party can
     *                      stay together (an odd number of players always means a difference of 1)
     * @return each player's team, 0 to teams - 1, in the order of {@code players}
     */
    public static Map<UUID, Integer> assign(List<UUID> players, Function<UUID, String> party, int teams, boolean keepTogether,
                                            int maxDifference) {
        teams = Math.max(1, teams);
        int n = players.size();
        // The most one team may hold: even teams, or as uneven as the setting allows.
        int cap = Math.max((n + teams - 1) / teams, (n + (teams - 1) * Math.max(0, maxDifference)) / teams);
        Map<String, List<UUID>> groups = new LinkedHashMap<>();
        int solo = 0;
        for (UUID id : players) {
            String key = keepTogether && party != null ? party.apply(id) : null;
            groups.computeIfAbsent(key == null || key.isBlank() ? "\u0000solo" + solo++ : "party:" + key, k -> new ArrayList<>()).add(id);
        }
        List<List<UUID>> order = new ArrayList<>(groups.values());
        // The biggest parties first (the sort keeps join order among equals), single players last to even things out.
        order.sort((a, b) -> Integer.compare(b.size(), a.size()));
        int[] size = new int[teams];
        Map<UUID, Integer> out = new LinkedHashMap<>();
        for (List<UUID> group : order) {
            int best = -1;
            for (int t = 0; t < teams; t++) {
                if (size[t] + group.size() <= cap && (best < 0 || size[t] < size[best])) {
                    best = t;
                }
            }
            for (UUID id : group) {
                // A party that fits nowhere whole is dealt out one by one to the smallest side.
                int t = best >= 0 ? best : smallest(size);
                out.put(id, t);
                size[t]++;
            }
        }
        Map<UUID, Integer> inOrder = new LinkedHashMap<>();
        for (UUID id : players) {
            inOrder.put(id, out.get(id));
        }
        return inOrder;
    }

    private static int smallest(int[] size) {
        int best = 0;
        for (int t = 1; t < size.length; t++) {
            if (size[t] < size[best]) {
                best = t;
            }
        }
        return best;
    }
}
