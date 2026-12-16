package com.phuwmc.core.minigames.territory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Territory's floor, with no Minecraft in it: a grid of cells, each NOT_FLOOR (a wall, a gap,
 * anything that isn't white concrete), WHITE, or the index of the player who painted it.
 */
final class Floor {

    static final int NOT_FLOOR = -2, WHITE = -1;

    final int width, depth;
    final int[] cells;
    private final int[] counts;

    Floor(int width, int depth, int players) {
        this.width = width;
        this.depth = depth;
        this.cells = new int[width * depth];
        java.util.Arrays.fill(cells, NOT_FLOOR);
        this.counts = new int[players];
    }

    int at(int x, int z) {
        return x < 0 || z < 0 || x >= width || z >= depth ? NOT_FLOOR : cells[z * width + x];
    }

    void setWhite(int x, int z) {
        cells[z * width + x] = WHITE;
    }

    /** A player stands here: white becomes theirs (true), anything else stays as it is. */
    boolean paint(int x, int z, int player) {
        if (at(x, z) != WHITE) {
            return false;
        }
        cells[z * width + x] = player;
        counts[player]++;
        return true;
    }

    int count(int player) {
        return player < 0 || player >= counts.length ? 0 : counts[player];
    }

    /** What happened when a player was locked in: who did it, and the cells (by index) that changed hands. */
    record Lock(int victim, int by, List<Integer> cells) {
    }

    /**
     * Who is locked in now. A player is locked in when every other player's colour, together with
     * whatever isn't floor, cuts all of their territory off from the open part of the floor: the
     * area (of white and their own blocks) with the most white. With less white than {@code minOpen}
     * left in that area, or two such areas the same size, nobody is.
     *
     * @param alive the players who can still be locked in
     */
    List<Lock> lockedIn(Set<Integer> alive, int minOpen) {
        List<Lock> out = new ArrayList<>();
        for (int owner : alive) {
            if (counts[owner] == 0) {
                continue;
            }
            Lock l = lockOf(owner, minOpen);
            if (l != null) {
                out.add(l);
            }
        }
        return out;
    }

    private Lock lockOf(int owner, int minOpen) {
        int n = cells.length;
        int[] area = new int[n];
        java.util.Arrays.fill(area, -1);
        List<Integer> whites = new ArrayList<>();
        int[] queue = new int[n];
        for (int start = 0; start < n; start++) {
            if (area[start] >= 0 || !free(start, owner)) {
                continue;
            }
            int a = whites.size(), white = 0, head = 0, tail = 0;
            queue[tail++] = start;
            area[start] = a;
            while (head < tail) {
                int i = queue[head++];
                if (cells[i] == WHITE) {
                    white++;
                }
                int x = i % width, z = i / width;
                tail = visit(x + 1, z, owner, a, area, queue, tail);
                tail = visit(x - 1, z, owner, a, area, queue, tail);
                tail = visit(x, z + 1, owner, a, area, queue, tail);
                tail = visit(x, z - 1, owner, a, area, queue, tail);
            }
            whites.add(white);
        }
        int most = 0, mostAt = -1, same = 0;
        for (int a = 0; a < whites.size(); a++) {
            if (whites.get(a) > most) {
                most = whites.get(a);
                mostAt = a;
                same = 1;
            } else if (whites.get(a) == most) {
                same++;
            }
        }
        if (mostAt < 0 || most < minOpen || same > 1) {
            return null;
        }
        Set<Integer> pockets = new HashSet<>();
        for (int i = 0; i < n; i++) {
            if (cells[i] == owner) {
                if (area[i] == mostAt) {
                    return null;
                }
                pockets.add(area[i]);
            }
        }
        // The pocket goes to whoever has the most of the ring round it.
        List<Integer> inside = new ArrayList<>();
        Map<Integer, Integer> ring = new HashMap<>();
        for (int i = 0; i < n; i++) {
            if (area[i] < 0 || !pockets.contains(area[i])) {
                continue;
            }
            inside.add(i);
            int x = i % width, z = i / width;
            for (int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int v = at(x + d[0], z + d[1]);
                if (v >= 0 && v != owner) {
                    ring.merge(v, 1, Integer::sum);
                }
            }
        }
        // Most of the ring; on a tie, the lower player number (the earlier one in).
        int by = -1, share = 0;
        for (Map.Entry<Integer, Integer> e : ring.entrySet()) {
            if (e.getValue() > share || e.getValue() == share && e.getKey() < by) {
                share = e.getValue();
                by = e.getKey();
            }
        }
        return by < 0 ? null : new Lock(owner, by, inside);
    }

    private boolean free(int i, int owner) {
        return cells[i] == WHITE || cells[i] == owner;
    }

    private int visit(int x, int z, int owner, int a, int[] area, int[] queue, int tail) {
        if (x < 0 || z < 0 || x >= width || z >= depth) {
            return tail;
        }
        int i = z * width + x;
        if (area[i] >= 0 || !free(i, owner)) {
            return tail;
        }
        area[i] = a;
        queue[tail++] = i;
        return tail;
    }

    /** The cells of a lock change hands: they become the encloser's, and both counts follow. */
    void apply(Lock l) {
        for (int i : l.cells()) {
            int was = cells[i];
            if (was == l.by()) {
                continue;
            }
            if (was >= 0) {
                counts[was]--;
            }
            cells[i] = l.by();
            counts[l.by()]++;
        }
    }
}
