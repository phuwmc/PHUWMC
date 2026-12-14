package com.phuwmc.core.minigames;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The arithmetic of a Party Games session: places from a game's result, points for a place,
 * and the final order. No server needed, so it is tested on its own.
 */
final class PartyScoring {

    private PartyScoring() {
    }

    /** Points for a place (1 = first); 0 = no place, no points. */
    static int points(List<Integer> table, int otherPlaces, int place) {
        if (place <= 0) {
            return 0;
        }
        return place <= table.size() ? table.get(place - 1) : otherPlaces;
    }

    /**
     * Each player's place from a game's groups (best first; players in one group are tied and
     * share its place).
     *
     * @param dense false: the place after a tie skips the tied players (1, 1, 3), as for single
     *              players; true: groups are simply first, second, third (the two sides of a team game)
     */
    static Map<UUID, Integer> places(List<List<UUID>> groups, boolean dense) {
        Map<UUID, Integer> out = new LinkedHashMap<>();
        int place = 1;
        for (List<UUID> group : groups) {
            int added = 0;
            for (UUID id : group) {
                if (out.putIfAbsent(id, place) == null) {
                    added++;
                }
            }
            if (added > 0) {
                place += dense ? 1 : added;
            }
        }
        return out;
    }

    /** How many times a player took this place in the games played so far. */
    private static int count(List<Integer> places, int place) {
        int n = 0;
        if (places != null) {
            for (int p : places) {
                if (p == place) {
                    n++;
                }
            }
        }
        return n;
    }

    /**
     * Better first: more stars (when the session has them), then more chips or points, then more first
     * places, then more second, then more third. 0 = level.
     */
    static int compare(UUID a, UUID b, Map<UUID, Integer> stars, Map<UUID, Integer> totals, Map<UUID, List<Integer>> places) {
        int c = Integer.compare(stars.getOrDefault(b, 0), stars.getOrDefault(a, 0));
        if (c == 0) {
            c = Integer.compare(totals.getOrDefault(b, 0), totals.getOrDefault(a, 0));
        }
        for (int place = 1; c == 0 && place <= 3; place++) {
            c = Integer.compare(count(places.get(b), place), count(places.get(a), place));
        }
        return c;
    }

    /** Everyone, best first. Players who are level in everything are listed by name. */
    static List<UUID> ranking(Map<UUID, Integer> stars, Map<UUID, Integer> totals, Map<UUID, List<Integer>> places, Map<UUID, String> names) {
        List<UUID> order = new ArrayList<>(names.keySet());
        order.sort(((Comparator<UUID>) (a, b) -> compare(a, b, stars, totals, places))
                .thenComparing(id -> names.getOrDefault(id, ""), String.CASE_INSENSITIVE_ORDER));
        return order;
    }

    /** The position of each player in a ranking: players who are level in everything share one (1, 1, 3). */
    static Map<UUID, Integer> positions(List<UUID> ranking, Map<UUID, Integer> stars, Map<UUID, Integer> totals,
                                        Map<UUID, List<Integer>> places) {
        Map<UUID, Integer> out = new LinkedHashMap<>();
        for (int i = 0; i < ranking.size(); i++) {
            UUID id = ranking.get(i);
            out.put(id, i > 0 && compare(ranking.get(i - 1), id, stars, totals, places) == 0 ? out.get(ranking.get(i - 1)) : i + 1);
        }
        return out;
    }

    /** What a player's next star costs: the first costs {@code first}, each one after costs {@code step} more than the last. */
    static int starCost(int first, int step, int alreadyBought) {
        return Math.max(1, first + step * Math.max(0, alreadyBought));
    }

    /** How many stars these chips buy, one after another at the rising cost. */
    static int affordable(int chips, int first, int step, int alreadyBought) {
        int n = 0;
        while (chips >= starCost(first, step, alreadyBought + n)) {
            chips -= starCost(first, step, alreadyBought + n);
            n++;
        }
        return n;
    }

    /** What a winning bet returns: the stake times the payout, at least the stake itself. */
    static int winnings(int stake, double payout) {
        return (int) Math.max(stake, Math.round(stake * payout));
    }

    /** Everyone with the highest count above zero (a bonus star's winners; several when level). */
    static List<UUID> most(Map<UUID, Integer> counts) {
        int best = 0;
        for (int n : counts.values()) {
            best = Math.max(best, n);
        }
        List<UUID> out = new ArrayList<>();
        if (best > 0) {
            for (Map.Entry<UUID, Integer> e : counts.entrySet()) {
                if (e.getValue() == best) {
                    out.add(e.getKey());
                }
            }
        }
        return out;
    }

    static String ordinal(int n) {
        int tens = n % 100;
        if (tens >= 11 && tens <= 13) {
            return n + "th";
        }
        return n + switch (n % 10) {
            case 1 -> "st";
            case 2 -> "nd";
            case 3 -> "rd";
            default -> "th";
        };
    }
}
