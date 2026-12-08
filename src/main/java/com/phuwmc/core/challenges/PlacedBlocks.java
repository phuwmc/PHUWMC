package com.phuwmc.core.challenges;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Blocks a player put down during the current challenge. Breaking one of these, or
 * picking up what it drops, is not progress.
 */
public final class PlacedBlocks {

    private final Set<String> at = new HashSet<>();

    public void add(String world, int x, int y, int z) {
        if (world != null && !world.isBlank()) {
            at.add(key(world, x, y, z));
        }
    }

    public boolean contains(String world, int x, int y, int z) {
        return world != null && at.contains(key(world, x, y, z));
    }

    public void remove(String world, int x, int y, int z) {
        if (world != null) {
            at.remove(key(world, x, y, z));
        }
    }

    /**
     * Moves any tracked blocks in {@code blocks} by the offset. Old coordinates are dropped,
     * so a later natural block there can count.
     */
    public void shift(String world, List<int[]> blocks, int dx, int dy, int dz) {
        if (world == null || blocks == null) {
            return;
        }
        List<int[]> moving = new ArrayList<>();
        for (int[] block : blocks) {
            if (block != null && block.length >= 3 && contains(world, block[0], block[1], block[2])) {
                moving.add(block);
            }
        }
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

    static String key(String world, int x, int y, int z) {
        return world.toLowerCase(java.util.Locale.ROOT) + ":" + x + ":" + y + ":" + z;
    }
}
