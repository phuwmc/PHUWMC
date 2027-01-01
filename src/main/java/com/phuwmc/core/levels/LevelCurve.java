package com.phuwmc.core.levels;

import java.util.Map;

/**
 * How much XP each level needs. Level 1 is where everyone starts (0 XP).
 *
 * The XP to go from level L-1 to level L is
 * {@code round(base + factor * (L - 1) ^ exponent)} (rounded to round-to), unless levels.yml
 * overrides that level. With the defaults (50, 0.5, 1, 5) and 100 XP per active hour:
 * level 10 takes about 5 hours of active play, level 50 about 31, level 100 about 75 and level 500 about 875.
 */
public final class LevelCurve {

    private final int maxLevel;
    /** totals[L] = total XP needed to reach level L (totals[1] = 0). */
    private final long[] totals;

    public LevelCurve(int maxLevel, double base, double factor, double exponent, int roundTo, Map<Integer, Long> overrides) {
        this.maxLevel = Math.max(1, maxLevel);
        this.totals = new long[this.maxLevel + 1];
        int step = Math.max(1, roundTo);
        for (int level = 2; level <= this.maxLevel; level++) {
            Long fixed = overrides.get(level);
            long cost;
            if (fixed != null) {
                cost = fixed;
            } else {
                double raw = base + factor * Math.pow(level - 1, exponent);
                cost = Math.round(raw / step) * step;
            }
            totals[level] = totals[level - 1] + Math.max(1, cost);
        }
    }

    /** The default curve, as in the bundled levels.yml. */
    public static LevelCurve defaults() {
        return new LevelCurve(500, 50, 0.5, 1, 5, Map.of());
    }

    public int maxLevel() {
        return maxLevel;
    }

    /** Total XP needed to reach a level (level 1 = 0). */
    public long totalFor(int level) {
        if (level <= 1) {
            return 0;
        }
        return totals[Math.min(level, maxLevel)];
    }

    /** XP needed to go from level-1 to level. */
    public long costOf(int level) {
        return level <= 1 ? 0 : totalFor(level) - totalFor(level - 1);
    }

    /** The level a player with this much XP has. */
    public int levelFor(long xp) {
        int lo = 1, hi = maxLevel;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (totals[mid] <= xp) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return lo;
    }

    /** Progress inside the current level: XP gained since it, and XP the next level needs (0 at max level). */
    public Progress progress(long xp) {
        int level = levelFor(xp);
        if (level >= maxLevel) {
            return new Progress(level, xp, xp - totalFor(level), 0);
        }
        return new Progress(level, xp, xp - totalFor(level), costOf(level + 1));
    }

    public record Progress(int level, long xp, long intoLevel, long needed) {
        /** 0.0 to 1.0; 1.0 at the maximum level. */
        public double fraction() {
            return needed <= 0 ? 1.0 : Math.min(1.0, (double) intoLevel / needed);
        }

        public long remaining() {
            return Math.max(0, needed - intoLevel);
        }
    }
}
