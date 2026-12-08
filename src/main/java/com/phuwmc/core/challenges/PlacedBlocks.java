package com.phuwmc.core.challenges;

import java.util.HashSet;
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
