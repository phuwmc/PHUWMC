package com.phuwmc.core.minigames;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The arithmetic of a Nano Games session: places from a game's result, points for a place,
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

    /** party.yml scoring > rank-by: true = the most stars wins a session (coins break a tie), false = the most coins. */
    static volatile boolean starsFirst;

    /**
     * Better first: more coins, then more stars (games won outright), or the other way round with
     * {@link #starsFirst}; then more first places, then more second, then more third. 0 = level.
     */
    static int compare(UUID a, UUID b, Map<UUID, Integer> stars, Map<UUID, Integer> totals, Map<UUID, List<Integer>> places) {
        int byCoins = Integer.compare(totals.getOrDefault(b, 0), totals.getOrDefault(a, 0));
        int byStars = Integer.compare(stars.getOrDefault(b, 0), stars.getOrDefault(a, 0));
        int c = starsFirst ? byStars != 0 ? byStars : byCoins : byCoins != 0 ? byCoins : byStars;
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

    /** What a winning bet returns: the stake times the payout, at least the stake itself. */
    static int winnings(int stake, double payout) {
        return (int) Math.max(stake, Math.round(stake * payout));
    }

    /**
     * What a bet on each player pays per coin, before a session. records: {sessions won, sessions played} of everyone in
     * it. A newcomer counts as an average player, and a record says more the longer it is. share: how much of a fair
     * payout is paid (0.75: bets give back three quarters of what goes in, over time). At least 1.1, at most most.
     */
    static Map<UUID, Double> payouts(Map<UUID, int[]> records, double share, double most) {
        Map<UUID, Double> strength = new java.util.LinkedHashMap<>();
        double all = 0;
        for (Map.Entry<UUID, int[]> e : records.entrySet()) {
            double s = (Math.max(0, e.getValue()[0]) + 10.0 / records.size()) / (Math.max(0, e.getValue()[1]) + 10.0);
            strength.put(e.getKey(), s);
            all += s;
        }
        double sum = all;
        strength.replaceAll((id, s) -> Math.round(Math.max(1.1, Math.min(most, share * sum / s)) * 10) / 10.0);
        return strength;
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
