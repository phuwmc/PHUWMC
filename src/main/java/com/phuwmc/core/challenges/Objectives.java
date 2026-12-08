package com.phuwmc.core.challenges;

import java.util.List;

/**
 * One rolled objective, and the plain signal a listener turns a game event into.
 * Matching stays here so a new type is a new id plus a signal, not a new scoring path.
 */
public final class Objectives {

    private Objectives() {
    }

    /** @param goal how much progress finishes it (jumps, blocks, items, or blocks travelled) */
    public record Objective(String id, String type, String label, double goal, List<String> targets) {
    }

    /**
     * @param target  block, item or entity id, lowercase, or null when the type has no target
     * @param hostile the entity is hostile; kill objectives can ask for {@code hostile} instead of one mob
     */
    public record Signal(String type, String target, boolean hostile, double amount) {
    }

    /** How much this signal adds, or 0 when it is the wrong type or the wrong target. */
    public static double progress(Objective objective, Signal signal) {
        if (objective == null || signal == null || signal.amount() <= 0 || !objective.type().equals(signal.type())) {
            return 0;
        }
        if (!accepts(objective.targets(), signal)) {
            return 0;
        }
        return signal.amount();
    }

    static boolean accepts(List<String> targets, Signal signal) {
        if (targets == null || targets.isEmpty()) {
            return true;
        }
        for (String target : targets) {
            if (target.equals("any")) {
                return true;
            }
            if (signal.target() != null && target.equals(signal.target())) {
                return true;
            }
            if (signal.hostile() && target.equals("hostile")) {
                return true;
            }
        }
        return false;
    }
}
