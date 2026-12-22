package com.phuwmc.core.minigames.sabotage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Who is a Saboteur and who has won: the rules of Sabotage that need no server. */
public final class Roles {

    /** The two sides. */
    public enum Side { PERSONNEL, SABOTEURS }

    private Roles() {
    }

    /**
     * How many Saboteurs a match of so many players has: one up to {@code oneUpTo} players, two up to
     * {@code twoUpTo}, three above that. Never so many that they start level with the Personnel.
     */
    public static int saboteurs(int players, int oneUpTo, int twoUpTo) {
        int n = players <= oneUpTo ? 1 : players <= twoUpTo ? 2 : 3;
        while (n > 1 && n * 2 >= players - n + 1) {
            n--;
        }
        return Math.max(1, Math.min(n, Math.max(1, players - 1)));
    }

    /** Picks that many of the players at random. */
    public static Set<UUID> pick(List<UUID> players, int count, Random random) {
        List<UUID> shuffled = new ArrayList<>(players);
        Collections.shuffle(shuffled, random);
        return new LinkedHashSet<>(shuffled.subList(0, Math.max(0, Math.min(count, shuffled.size()))));
    }

    /**
     * Who has won, or null while the match goes on.
     *
     * @param personnel  Personnel still alive
     * @param saboteurs  Saboteurs still alive
     * @param tasksDone  every task is finished
     * @param meltdown   a critical sabotage ran out
     * @param timeUp     the match's time is over
     */
    public static Side winner(int personnel, int saboteurs, boolean tasksDone, boolean meltdown, boolean timeUp) {
        if (saboteurs <= 0) {
            return Side.PERSONNEL;
        }
        if (meltdown || saboteurs >= personnel) {
            return Side.SABOTEURS;
        }
        if (tasksDone) {
            return Side.PERSONNEL;
        }
        return timeUp ? Side.SABOTEURS : null;
    }
}
