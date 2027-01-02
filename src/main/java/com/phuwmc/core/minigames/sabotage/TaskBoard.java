package com.phuwmc.core.minigames.sabotage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Which work each player is given: the part of Sabotage's tasks that needs no server. */
public final class TaskBoard {

    /** The kinds of work, and the arena point group that marks where each is done. */
    public enum Kind {
        POWER("Restore Power", "task-power", 2),
        REACTOR("Reactor Calibration", "task-reactor", 1),
        DATA("Data Transfer", "task-data", 2),
        WIRING("Electrical Repair", "task-wiring", 1),
        CODE("Security Verification", "task-code", 1),
        VALVE("Oxygen Regulation", "task-valve", 1);

        public final String title;
        public final String group;
        /** How many places of its kind a map needs before this work can be given. */
        public final int needs;

        Kind(String title, String group, int needs) {
            this.title = title;
            this.group = group;
            this.needs = needs;
        }
    }

    /**
     * One piece of work for one player.
     *
     * @param places the numbered places it uses, in order: the generators of a power route, a data drive's
     *               two terminals (from, to), or the one console of the other kinds
     */
    public record Job(Kind kind, List<Integer> places) {
    }

    private TaskBoard() {
    }

    /** The most generators one power route visits. */
    static final int ROUTE = 3;

    /**
     * Deals a player their work: as many jobs as asked, of as many different kinds as the map has places
     * for, and a kind twice only when there are more jobs than kinds.
     *
     * @param places the numbered places of each kind the map has
     */
    public static List<Job> deal(Map<Kind, List<Integer>> places, int count, Random random) {
        return deal(places, count, random, Map.of());
    }

    /**
     * The same, for a player with a post: where their post has a place for a kind of work, that place is the
     * one they are given (a power route and a data drive start there and go on elsewhere).
     *
     * @param post the places of each kind that are in the player's own room
     */
    public static List<Job> deal(Map<Kind, List<Integer>> places, int count, Random random, Map<Kind, ? extends java.util.Collection<Integer>> post) {
        List<Kind> kinds = new ArrayList<>();
        for (Kind k : Kind.values()) {
            if (places.getOrDefault(k, List.of()).size() >= k.needs) {
                kinds.add(k);
            }
        }
        List<Job> out = new ArrayList<>();
        if (kinds.isEmpty()) {
            return out;
        }
        List<Kind> round = new ArrayList<>();
        while (out.size() < count) {
            if (round.isEmpty()) {
                round.addAll(kinds);
                Collections.shuffle(round, random);
            }
            Kind kind = round.remove(0);
            List<Integer> at = new ArrayList<>(places.get(kind));
            Collections.shuffle(at, random);
            java.util.Collection<Integer> mine = post.get(kind);
            if (mine != null && !mine.isEmpty()) {
                at.sort(java.util.Comparator.comparing(n -> !mine.contains(n))); // (stable: the post's places first, the rest still shuffled)
            }
            out.add(new Job(kind, List.copyOf(switch (kind) {
                case POWER -> at.subList(0, Math.min(ROUTE, at.size()));
                case DATA -> at.subList(0, 2);
                default -> at.subList(0, 1);
            })));
        }
        return out;
    }

    /**
     * The whole sets among numbered points that come in sets: with 9 to a set, points 1 to 9 are set 1,
     * 10 to 18 set 2... A set with a point missing is left out (that console keeps its menu).
     */
    public static java.util.Set<Integer> wholeSets(java.util.Collection<Integer> points, int perSet) {
        java.util.Set<Integer> out = new java.util.TreeSet<>();
        java.util.Set<Integer> have = new java.util.HashSet<>(points);
        for (int n : points) {
            int set = (n - 1) / perSet + 1;
            boolean whole = true;
            for (int i = (set - 1) * perSet + 1; i <= set * perSet; i++) {
                whole &= have.contains(i);
            }
            if (whole) {
                out.add(set);
            }
        }
        return out;
    }

    /** How far the work is, from 0 to 1 (1 when there is none to do, so nothing waits on it). */
    public static float progress(int done, int total) {
        return total <= 0 ? 0f : Math.max(0f, Math.min(1f, done / (float) total));
    }

    /** Whether the work wins the match: there is some, and all of it is done. */
    public static boolean allDone(int done, int total) {
        return total > 0 && done >= total;
    }

    /** The share of one of {@code people} in what is left, rounded up. */
    public static int share(int left, int people) {
        return people <= 1 ? left : Math.min(left, (left + people - 1) / people);
    }

    /** What is left to do, each kind once and with how often: "Restore Power x2". */
    public static List<String> titles(List<Kind> kinds) {
        List<String> out = new ArrayList<>();
        for (Kind k : Kind.values()) {
            long n = kinds.stream().filter(x -> x == k).count();
            if (n > 0) {
                out.add(k.title + (n > 1 ? " x" + n : ""));
            }
        }
        return out;
    }

    /** In words for the player: "Restore Power (generators 3, 1, 2)". */
    public static String describe(Job job) {
        return job.kind().title + switch (job.kind()) {
            case POWER -> " (generators " + String.join(", ", job.places().stream().map(String::valueOf).toList()) + ", in that order)";
            case DATA -> " (terminal " + job.places().get(0) + " to terminal " + job.places().get(1) + ")";
            default -> " (console " + job.places().get(0) + ")";
        };
    }
}
