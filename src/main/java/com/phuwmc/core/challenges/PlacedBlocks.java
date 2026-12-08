package com.phuwmc.core.challenges;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Blocks a player put down during the current challenge. Breaking one of these, or
 * picking up what it drops, is not progress. Coordinates are keyed by world id, so a
 * renamed world still matches.
 */
public final class PlacedBlocks {

    private final Set<String> at = new HashSet<>();

    public void add(UUID world, int x, int y, int z) {
        if (world != null) {
            at.add(key(world, x, y, z));
        }
    }

    public boolean contains(UUID world, int x, int y, int z) {
        return world != null && at.contains(key(world, x, y, z));
    }

    public void remove(UUID world, int x, int y, int z) {
        if (world != null) {
            at.remove(key(world, x, y, z));
        }
    }

    /**
     * Moves any tracked blocks in {@code blocks} by the offset. The blocks furthest along
     * the move are applied first, and every old coordinate is cleared before the new ones
     * are written, so a chain does not erase a neighbour's mark. A later natural block in
     * an old cell can count.
     */
    public void shift(UUID world, List<int[]> blocks, int dx, int dy, int dz) {
        if (world == null || blocks == null || (dx == 0 && dy == 0 && dz == 0)) {
            return;
        }
        List<int[]> moving = new ArrayList<>();
        for (int[] block : blocks) {
            if (block != null && block.length >= 3 && contains(world, block[0], block[1], block[2])) {
                moving.add(new int[] {block[0], block[1], block[2]});
            }
        }
        moving.sort((a, b) -> Integer.compare(
                b[0] * dx + b[1] * dy + b[2] * dz,
                a[0] * dx + a[1] * dy + a[2] * dz));
        for (int[] block : moving) {
            remove(world, block[0], block[1], block[2]);
        }
        for (int[] block : moving) {
            add(world, block[0] + dx, block[1] + dy, block[2] + dz);
        }
    }

    public void clear() {
        at.clear();
    }

    public int size() {
        return at.size();
    }

    static String key(UUID world, int x, int y, int z) {
        return world.toString() + ":" + x + ":" + y + ":" + z;
    }
}
