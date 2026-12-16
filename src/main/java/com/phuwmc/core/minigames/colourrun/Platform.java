package com.phuwmc.core.minigames.colourrun;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Where the platform is and how it moves, with no Minecraft in it: a square of {@code size} blocks
 * whose north-west corner is (x, z), kept inside a box, sliding one block at a time.
 */
final class Platform {

    /** North, east, south, west: the change in x and z of one step. */
    static final int[][] DIRS = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
    static final String[] NAMES = {"North", "East", "South", "West"};

    final int size, minX, maxX, minZ, maxZ;
    int x, z;
    /** The way it moves: an index into DIRS, or -1 before the first move. */
    int dir = -1;

    /** @param minX..maxZ the blocks the platform may cover (inclusive) */
    Platform(int size, int x, int z, int minX, int maxX, int minZ, int maxZ) {
        this.size = size;
        this.minX = minX;
        this.maxX = maxX;
        this.minZ = minZ;
        this.maxZ = maxZ;
        this.x = Math.max(minX, Math.min(x, maxX - size + 1));
        this.z = Math.max(minZ, Math.min(z, maxZ - size + 1));
    }

    boolean fits(int nx, int nz) {
        return nx >= minX && nz >= minZ && nx + size - 1 <= maxX && nz + size - 1 <= maxZ;
    }

    /** A new way to go: never the one it is going now, and one with at least 3 blocks of room ahead if there is any. */
    int pickTurn(Random random) {
        List<Integer> roomy = new ArrayList<>(), any = new ArrayList<>();
        for (int d = 0; d < 4; d++) {
            if (d == dir) {
                continue;
            }
            if (fits(x + DIRS[d][0], z + DIRS[d][1])) {
                any.add(d);
                if (fits(x + DIRS[d][0] * 3, z + DIRS[d][1] * 3)) {
                    roomy.add(d);
                }
            }
        }
        List<Integer> from = !roomy.isEmpty() ? roomy : !any.isEmpty() ? any : List.of(0, 1, 2, 3);
        return from.get(random.nextInt(from.size()));
    }

    /** One step the way it is going; at the edge it turns away first. True = it moved. */
    boolean step(Random random) {
        if (dir < 0 || !fits(x + DIRS[dir][0], z + DIRS[dir][1])) {
            dir = pickTurn(random);
        }
        int nx = x + DIRS[dir][0], nz = z + DIRS[dir][1];
        if (!fits(nx, nz)) {
            return false;
        }
        x = nx;
        z = nz;
        return true;
    }

    /** True when any part of a player (half as wide as {@code halfWidth} each way) is over the platform. */
    static boolean over(Platform p, double x, double z, double halfWidth) {
        return x + halfWidth > p.x && x - halfWidth < p.x + p.size && z + halfWidth > p.z && z - halfWidth < p.z + p.size;
    }

    boolean covers(int bx, int bz) {
        return bx >= x && bx < x + size && bz >= z && bz < z + size;
    }

    /** Blocks a second after this many seconds of moving. */
    static double speed(double start, double top, int rampSeconds, double movingSeconds) {
        return start + (top - start) * Math.min(1.0, Math.max(0.0, movingSeconds) / rampSeconds);
    }

    /** Which of {@code stages} colours goes with this speed: 0 at the start speed, the last at the top. */
    static int stage(double start, double top, double speed, int stages) {
        if (top <= start || stages <= 1) {
            return 0;
        }
        return Math.min(stages - 1, (int) Math.floor((speed - start) / (top - start) * stages));
    }
}
