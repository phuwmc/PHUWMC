package com.phuwmc.core.challenges;

import java.util.Map;

/**
 * How many results one craft click produces. A normal click is one craft.
 * A shift-click is as many as the grid can pay for. An empty grid falls back to one craft,
 * which is what we see if the ingredients were already taken.
 */
public final class CraftCounter {

    private CraftCounter() {
    }

    public static int results(int resultAmount, boolean shiftClick, Map<String, Integer> needed, Map<String, Integer> available) {
        int one = Math.max(1, resultAmount);
        if (!shiftClick || needed == null || needed.isEmpty()) {
            return one;
        }
        int crafts = Integer.MAX_VALUE;
        for (Map.Entry<String, Integer> entry : needed.entrySet()) {
            int each = entry.getValue() == null ? 0 : entry.getValue();
            if (each <= 0) {
                continue;
            }
            int have = available == null ? 0 : available.getOrDefault(entry.getKey(), 0);
            crafts = Math.min(crafts, have / each);
        }
        if (crafts == Integer.MAX_VALUE || crafts <= 0) {
            return one;
        }
        return crafts * one;
    }
}
