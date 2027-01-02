package com.phuwmc.core.minigames.sabotage;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Where a vent lets a Saboteur out: on top of one in the floor, in front of one in a wall, under one in the ceiling. */
final class Vents {

    /** What the blocks round a vent are like. */
    interface Blocks {
        /** Feet fit here: air, a carpet, a closed trapdoor on the ground. */
        boolean free(int x, int y, int z);

        /** Nothing at all is here, so a head fits too. */
        boolean open(int x, int y, int z);

        /** Something to stand on top of. */
        boolean ground(int x, int y, int z);
    }

    /** The block a player's feet come in, and the way they look (null = as they did). */
    record Exit(int x, int y, int z, Float yaw) {
    }

    /** How far below a vent in a wall the floor may be. */
    private static final int WALL = 3, CEILING = 8;
    /** How far out of the wall: past a little duct with a roof, which nobody can stand in. */
    private static final int OUT = 3;
    private static final int[][] SIDES = {{0, 1}, {0, -1}, {1, 0}, {-1, 0}};

    private Vents() {
    }

    /** @param yaw the way the admin looked when they marked it: the room is behind that, so out of the wall is back towards them */
    static Exit exit(Blocks b, int x, int y, int z, float yaw) {
        if (b.ground(x, y, z) && fits(b, x, y + 1, z)) {
            return new Exit(x, y + 1, z, null);
        }
        double a = Math.toRadians(yaw), backX = Math.sin(a), backZ = -Math.cos(a);
        List<int[]> sides = new ArrayList<>(List.of(SIDES));
        sides.sort(Comparator.comparingDouble(s -> -(s[0] * backX + s[1] * backZ)));
        // A grate that is no full block (a trapdoor on the floor or on a wall): the same place, then beside it.
        for (int down = 0; down <= WALL && b.free(x, y, z); down++) {
            if (stands(b, x, y - down, z)) {
                return new Exit(x, y - down, z, null);
            }
        }
        for (int[] s : sides) {
            for (int out = 1; out <= OUT && b.free(x + s[0] * out, y, z + s[1] * out); out++) {
                for (int down = 0; down <= WALL && b.free(x + s[0] * out, y - down, z + s[1] * out); down++) {
                    if (stands(b, x + s[0] * out, y - down, z + s[1] * out)) {
                        return new Exit(x + s[0] * out, y - down, z + s[1] * out, (float) Math.toDegrees(Math.atan2(-s[0], s[1])));
                    }
                }
            }
        }
        for (int down = 1; down <= CEILING && b.free(x, y - down, z); down++) {
            if (stands(b, x, y - down, z)) {
                return new Exit(x, y - down, z, null);
            }
        }
        return new Exit(x, y + 1, z, null);
    }

    private static boolean fits(Blocks b, int x, int y, int z) {
        return b.free(x, y, z) && b.open(x, y + 1, z);
    }

    private static boolean stands(Blocks b, int x, int y, int z) {
        return fits(b, x, y, z) && b.ground(x, y - 1, z);
    }
}
