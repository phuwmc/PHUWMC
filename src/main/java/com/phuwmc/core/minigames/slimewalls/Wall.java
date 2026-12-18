package com.phuwmc.core.minigames.slimewalls;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

/**
 * One slime wall, worked out without the server: which side it comes from, where its holes are and
 * how far across the platform it has got. Positions are platform blocks: {@code along} counts from
 * the side it comes from (0 = the first row of the platform), {@code across} along the wall.
 */
final class Wall {

    /** The sides a wall comes from: it moves away from that side. */
    enum Side {
        WEST(1, 0), EAST(-1, 0), NORTH(0, 1), SOUTH(0, -1);

        final int dx, dz;

        Side(int dx, int dz) {
            this.dx = dx;
            this.dz = dz;
        }

        Side opposite() {
            return switch (this) {
                case WEST -> EAST;
                case EAST -> WEST;
                case NORTH -> SOUTH;
                case SOUTH -> NORTH;
            };
        }

        /** Moving along x (from west or east): the wall then stands along z. */
        boolean alongX() {
            return dx != 0;
        }
    }

    final Side side;
    /** The blocks along the wall that are holes. */
    final Set<Integer> holes;
    /** The row it is on: below 0 = not on the platform yet. */
    int row;

    Wall(Side side, Set<Integer> holes, int row) {
        this.side = side;
        this.holes = Set.copyOf(holes);
        this.row = row;
    }

    /** How many holes the n-th wall (from 1) has: fewer as the walls go on, never under {@code min}. */
    static int holeCount(int n, int start, int fewerEvery, int min) {
        return Math.max(min, start - (n - 1) / Math.max(1, fewerEvery));
    }

    /** How wide each hole of the n-th wall is. */
    static int holeWidth(int n, int start, int narrowerEvery) {
        return Math.max(1, start - (n - 1) / Math.max(1, narrowerEvery));
    }

    /** Blocks a second for the n-th wall: {@code start}, times {@code growth} for each wall before it, up to {@code top}. */
    static double speed(int n, double start, double growth, double top) {
        return Math.min(top, start * Math.pow(growth, n - 1));
    }

    /**
     * Holes for a wall {@code length} blocks long, kept {@code margin} blocks in from each end (the
     * part of the platform that has crumbled away). Never more holes than fit; always at least one.
     */
    static Set<Integer> holes(Random random, int length, int margin, int count, int width) {
        int lo = margin, hi = length - margin; // usable [lo, hi)
        int usable = Math.max(1, hi - lo);
        width = Math.min(width, usable);
        Set<Integer> out = new TreeSet<>();
        List<Integer> starts = new ArrayList<>();
        for (int s = lo; s + width <= hi; s++) {
            starts.add(s);
        }
        java.util.Collections.shuffle(starts, random);
        for (int s : starts) {
            if (count <= 0) {
                break;
            }
            boolean free = true;
            for (int i = s - 1; i <= s + width; i++) {
                if (out.contains(i)) {
                    free = false;
                    break;
                }
            }
            if (free) {
                for (int i = s; i < s + width; i++) {
                    out.add(i);
                }
                count--;
            }
        }
        if (out.isEmpty()) {
            out.add(Math.max(0, Math.min(length - 1, lo)));
        }
        return out;
    }
}
