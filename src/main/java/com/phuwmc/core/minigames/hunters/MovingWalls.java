package com.phuwmc.core.minigames.hunters;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Which blocks the moving walls of a maze are. An arena's "wall" points come in pairs: 1 and 2 are the
 * opposite corner blocks of the first wall section, 3 and 4 of the second, and so on.
 */
public final class MovingWalls {

    /** The most a wall section can be: 5 by 5 and 2 thick, in any direction. */
    static final int LONG = 5, THICK = 2;
    /** The same for a doorway in Sabotage, which is often a wide gate. */
    public static final int DOOR = 9;

    private MovingWalls() {
    }

    /** One wall section: a box of blocks, and the numbers of the two points that made it. */
    public record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int first) {

        public int blocks() {
            return (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        }

        public boolean contains(int x, int y, int z) {
            return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }
    }

    /** The wall sections of an arena, from its wall points (block positions by number). Pairs that are not whole or too big are left out. */
    public static List<Box> boxes(Map<Integer, int[]> points) {
        return boxes(points, LONG);
    }

    /** @param most how wide and how high a section may be */
    public static List<Box> boxes(Map<Integer, int[]> points, int most) {
        List<Box> out = new ArrayList<>();
        TreeMap<Integer, int[]> sorted = new TreeMap<>(points);
        for (Map.Entry<Integer, int[]> e : sorted.entrySet()) {
            int n = e.getKey();
            int[] a = e.getValue(), b = sorted.get(n + 1);
            if (n % 2 == 0 || b == null) {
                continue;
            }
            Box box = new Box(Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2]),
                    Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2]), n);
            if (fits(box, most)) {
                out.add(box);
            }
        }
        return out;
    }

    /** Whether a section is small enough: two of its sides up to {@code most} and the third up to 2. */
    static boolean fits(Box b, int most) {
        int[] sides = {b.maxX() - b.minX() + 1, b.maxY() - b.minY() + 1, b.maxZ() - b.minZ() + 1};
        java.util.Arrays.sort(sides);
        return sides[0] <= THICK && sides[1] <= most && sides[2] <= most;
    }

    /** What is wrong with the wall points, in words for the console ("" = nothing). */
    public static String problem(Map<Integer, int[]> points) {
        return problem(points, LONG);
    }

    public static String problem(Map<Integer, int[]> points, int most) {
        TreeMap<Integer, int[]> sorted = new TreeMap<>(points);
        List<String> out = new ArrayList<>();
        for (int n : sorted.keySet()) {
            int partner = n % 2 == 1 ? n + 1 : n - 1;
            if (!sorted.containsKey(partner)) {
                out.add("wall point " + n + " has no partner (point " + partner + " is the other corner)");
            } else if (n % 2 == 1) {
                int[] a = sorted.get(n), b = sorted.get(partner);
                Box box = new Box(Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2]),
                        Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2]), n);
                if (!fits(box, most)) {
                    out.add("the wall of points " + n + " and " + partner + " is too big (at most " + most + " by " + most + " and " + THICK + " thick)");
                }
            }
        }
        return String.join("; ", out);
    }
}
