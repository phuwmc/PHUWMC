package com.phuwmc.core.minigames.framework;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * An arena: a named box in a world with numbered points in it. It knows nothing about any
 * game's rules. Which points it needs is decided by the game's {@link ArenaRequirements}.
 */
public final class Arena {

    private final String name;
    private final String game;
    private boolean enabled;
    private Pos corner1;
    private Pos corner2;
    /** group -> number -> place, e.g. "pillar" -> 1 -> ... */
    private final Map<String, Map<Integer, Pos>> points = new TreeMap<>();

    public Arena(String name, String game) {
        this.name = name;
        this.game = game.toLowerCase(Locale.ROOT);
    }

    public static boolean validName(String name) {
        return name != null && name.matches("[A-Za-z0-9_-]{1,32}");
    }

    public String name() {
        return name;
    }

    public String game() {
        return game;
    }

    public boolean enabled() {
        return enabled;
    }

    public void enabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Pos corner1() {
        return corner1;
    }

    public Pos corner2() {
        return corner2;
    }

    public void corner1(Pos p) {
        corner1 = p;
    }

    public void corner2(Pos p) {
        corner2 = p;
    }

    /** The arena's world: where its corners are, else where its first point is. Null when nothing is set. */
    public String world() {
        if (corner1 != null) {
            return corner1.world();
        }
        for (Map<Integer, Pos> group : points.values()) {
            for (Pos p : group.values()) {
                return p.world();
            }
        }
        return null;
    }

    public boolean hasBounds() {
        return corner1 != null && corner2 != null && corner1.world().equals(corner2.world());
    }

    public int minX() {
        return Math.min(corner1.blockX(), corner2.blockX());
    }

    public int maxX() {
        return Math.max(corner1.blockX(), corner2.blockX());
    }

    public int minY() {
        return Math.min(corner1.blockY(), corner2.blockY());
    }

    public int maxY() {
        return Math.max(corner1.blockY(), corner2.blockY());
    }

    public int minZ() {
        return Math.min(corner1.blockZ(), corner2.blockZ());
    }

    public int maxZ() {
        return Math.max(corner1.blockZ(), corner2.blockZ());
    }

    /** How many blocks the box holds. */
    public long volume() {
        return hasBounds() ? (long) (maxX() - minX() + 1) * (maxY() - minY() + 1) * (maxZ() - minZ() + 1) : 0;
    }

    public boolean contains(String world, double x, double y, double z) {
        return hasBounds() && corner1.world().equals(world)
                && x >= minX() && x < maxX() + 1 && y >= minY() && y < maxY() + 1 && z >= minZ() && z < maxZ() + 1;
    }

    public boolean contains(Pos p) {
        return p != null && contains(p.world(), p.x(), p.y(), p.z());
    }

    /** The group of points in a viewing room, where those who are out of the match stand. */
    public static final String VIEW = "view";

    public void point(String group, int number, Pos pos) {
        points.computeIfAbsent(group.toLowerCase(Locale.ROOT), g -> new TreeMap<>()).put(number, pos);
    }

    public boolean removePoint(String group, int number) {
        Map<Integer, Pos> g = points.get(group.toLowerCase(Locale.ROOT));
        return g != null && g.remove(number) != null;
    }

    /** The points of a group by number (empty when there are none). */
    public Map<Integer, Pos> points(String group) {
        Map<Integer, Pos> g = points.get(group.toLowerCase(Locale.ROOT));
        return g == null ? Map.of() : java.util.Collections.unmodifiableMap(g);
    }

    public Map<String, Map<Integer, Pos>> allPoints() {
        return java.util.Collections.unmodifiableMap(points);
    }

    /** How many players the arena holds: the smallest per-player group, capped at the game's maximum. */
    public int capacity(ArenaRequirements req, int gameMax) {
        int capacity = gameMax;
        for (ArenaRequirements.Group g : req.groups()) {
            if (g.perPlayer() && !(g.optional() && points(g.name()).isEmpty())) {
                capacity = Math.min(capacity, points(g.name()).size());
            }
        }
        return capacity;
    }

    /**
     * Everything that stops a match running here, in words an admin can act on. Empty = ready.
     * Worlds are checked by the caller (this class doesn't touch the server).
     */
    /**
     * Points of a group that share a block with an earlier one, as problems an admin can act on. For
     * points that each need a block of their own (Capture the Wool's monument slots: a captured wool stays in its slot).
     */
    public List<String> sharedBlocks(String group) {
        List<String> out = new ArrayList<>();
        Map<String, Integer> seen = new java.util.HashMap<>();
        for (Map.Entry<Integer, Pos> e : new java.util.TreeMap<>(points(group)).entrySet()) {
            Pos p = e.getValue();
            Integer first = seen.putIfAbsent(p.world() + ":" + p.blockX() + "," + p.blockY() + "," + p.blockZ(), e.getKey());
            if (first != null) {
                out.add(group + " " + e.getKey() + " is in the same block as " + group + " " + first
                        + ": each one needs a block of its own. Stand in a different block and use /minigames setpoint "
                        + name + " " + group + " " + e.getKey() + " again.");
            }
        }
        return out;
    }

    public List<String> problems(ArenaRequirements req, int gameMax) {
        List<String> out = new ArrayList<>();
        if (req.needsBounds()) {
            if (corner1 == null || corner2 == null) {
                out.add("The arena's box isn't set: stand at one corner and use /minigames setarena " + name
                        + " 1, then the opposite corner with 2.");
            } else if (!corner1.world().equals(corner2.world())) {
                out.add("The two corners are in different worlds (" + corner1.world() + " and " + corner2.world() + ").");
            }
        }
        for (ArenaRequirements.Group g : req.groups()) {
            Map<Integer, Pos> set = points(g.name());
            if (set.isEmpty() && g.optional()) {
                continue;
            }
            if (set.size() < g.minimum()) {
                out.add("It has " + set.size() + " " + g.name() + " point(s) and needs at least " + g.minimum()
                        + ": /minigames setpoint " + name + " " + g.name() + " <number>.");
            }
            for (Map.Entry<Integer, Pos> e : set.entrySet()) {
                if (e.getKey() < 1 || e.getKey() > gameMax && g.perPlayer()) {
                    out.add(g.name() + " " + e.getKey() + " is outside 1-" + gameMax + ".");
                }
                // A viewing room may be over the arena, but not somewhere else.
                boolean above = g.name().equals(VIEW) && hasBounds() && contains(new Pos(e.getValue().world(), e.getValue().x(),
                        Math.min(e.getValue().y(), maxY()), e.getValue().z(), 0f, 0f)) && e.getValue().y() < maxY() + 60;
                if (hasBounds() && !above && !contains(e.getValue())) {
                    out.add(g.name() + " " + e.getKey() + " (" + e.getValue().describe() + ") is outside the arena's box.");
                }
            }
            if (g.perPlayer()) {
                for (int i = 1; i <= set.size(); i++) {
                    if (!set.containsKey(i)) {
                        out.add(g.name() + " points should be numbered 1 to " + set.size() + " with no gaps; " + i + " is missing.");
                        break;
                    }
                }
            }
        }
        // Per-player groups must agree (8 pillars need 8 cages when cages are set).
        int expected = -1;
        String first = null;
        for (ArenaRequirements.Group g : req.groups()) {
            if (!g.perPlayer() || points(g.name()).isEmpty()) {
                continue;
            }
            if (expected == -1) {
                expected = points(g.name()).size();
                first = g.name();
            } else if (points(g.name()).size() != expected) {
                out.add("It has " + expected + " " + first + " point(s) but " + points(g.name()).size() + " "
                        + g.name() + " point(s); they should match.");
            }
        }
        return out;
    }
}
