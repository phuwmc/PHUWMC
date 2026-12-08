package com.phuwmc.core.challenges;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Progress for the one open challenge. The first player to reach the goal wins, and later progress is ignored. */
public final class ChallengeProgress {

    public enum Result { IGNORED, ADVANCED, WON }

    /** Travel distance is a sum of small steps, so the goal is "reached" a fraction early rather than never. */
    private static final double EPSILON = 1.0e-4;

    private final Map<UUID, Double> scores = new HashMap<>();
    private boolean closed;
    private UUID winner;

    public Result add(UUID player, double amount, double goal) {
        if (closed || player == null || amount <= 0 || goal <= 0) {
            return Result.IGNORED;
        }
        double total = scores.merge(player, amount, Double::sum);
        if (total + EPSILON < goal) {
            return Result.ADVANCED;
        }
        scores.put(player, goal);
        closed = true;
        winner = player;
        return Result.WON;
    }

    public double score(UUID player) {
        return scores.getOrDefault(player, 0.0);
    }

    public boolean closed() {
        return closed;
    }

    public UUID winner() {
        return winner;
    }
}
