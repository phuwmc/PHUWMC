package com.phuwmc.core.minigames.buildbattle;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Build Battle's arithmetic, apart from the game so it can be checked on its own. */
final class Scores {

    /** The rating a voter who didn't vote is counted as: the middle of 0 to 5, so skipping never hurts a rival. */
    static final double MIDDLE = 2.5;

    private Scores() {
    }

    /**
     * A build's score: the average of what every voter gave it, 0 (worst) to 5.
     *
     * @param given  the ratings that were cast, by voter
     * @param voters everyone who could have voted (the builder is never one of them)
     */
    static double score(Map<UUID, Integer> given, Collection<UUID> voters) {
        if (voters.isEmpty()) {
            return MIDDLE;
        }
        double sum = 0;
        for (UUID v : voters) {
            Integer g = given.get(v);
            sum += g == null ? MIDDLE : Math.max(0, Math.min(5, g));
        }
        return sum / voters.size();
    }

    /** The builders, best score first. Equal scores keep the order the builders were given in. */
    static List<UUID> ranking(List<UUID> builders, Map<UUID, Double> scores) {
        List<UUID> out = new ArrayList<>(builders);
        out.sort((a, b) -> Double.compare(scores.getOrDefault(b, 0.0), scores.getOrDefault(a, 0.0)));
        return out;
    }

    /** The theme with the most votes; the first of the options on a tie or with no votes. */
    static int winningTheme(int options, Collection<Integer> votes) {
        int[] count = new int[Math.max(1, options)];
        for (int v : votes) {
            if (v >= 0 && v < count.length) {
                count[v]++;
            }
        }
        int best = 0;
        for (int i = 1; i < count.length; i++) {
            if (count[i] > count[best]) {
                best = i;
            }
        }
        return best;
    }

    /** True when the block is inside the plot whose floor's middle is at (cx, floorY, cz). */
    static boolean inPlot(int cx, int floorY, int cz, int size, int height, int x, int y, int z) {
        return Area.around(cx, floorY, cz, size).contains(x, y, z, height);
    }

    /**
     * A plot's floor: the blocks a builder may build on and above, inclusive. Either selected with
     * /minigames setplot (any width and length, even sizes too), or plot.size around the plot point
     * (an even size has no middle block: the point's block is the one just past the middle).
     */
    record Area(int minX, int maxX, int minZ, int maxZ, int floorY) {

        static Area around(int blockX, int floorY, int blockZ, int size) {
            int below = size / 2, above = size - 1 - below;
            return new Area(blockX - below, blockX + above, blockZ - below, blockZ + above, floorY);
        }

        boolean contains(int x, int y, int z, int height) {
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ && y >= floorY && y < floorY + height;
        }

        double middleX() {
            return (minX + maxX + 1) / 2.0;
        }

        double middleZ() {
            return (minZ + maxZ + 1) / 2.0;
        }

        /** Half the longer side, for "how far out of the plot" checks. */
        double halfX() {
            return (maxX - minX + 1) / 2.0;
        }

        double halfZ() {
            return (maxZ - minZ + 1) / 2.0;
        }
    }
}
