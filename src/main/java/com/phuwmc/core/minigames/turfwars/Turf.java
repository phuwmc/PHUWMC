package com.phuwmc.core.minigames.turfwars;

/**
 * The floor of a Turf Wars arena as lines: one-block rows across the arena, numbered from the
 * red end (0) to the blue end (count - 1). Red owns the first {@link #red()} lines, Blue the last
 * {@link #blue()}; when the floor has an odd number of lines the one in the middle starts as
 * nobody's. A kill moves the front line: the killer's team takes lines, from the middle first.
 * No Bukkit here, so the rules can be tested on their own.
 */
public final class Turf {

    public enum Team {
        RED, BLUE;

        public Team other() {
            return this == RED ? BLUE : RED;
        }
    }

    /** Along which axis the lines are counted. */
    public enum Axis { X, Z }

    private final Axis axis;
    /** The block coordinate (on the axis) of line 0, and +1 or -1 going towards Blue. */
    private final int start, step;
    private final int count;
    private int red, blue;

    /**
     * @param min, max  the floor's extent along the axis (block coordinates, inclusive)
     * @param redLow    true when Red's spawn is at the low end of the axis
     */
    public Turf(Axis axis, int min, int max, boolean redLow) {
        this.axis = axis;
        int lo = Math.min(min, max), hi = Math.max(min, max);
        this.count = hi - lo + 1;
        this.start = redLow ? lo : hi;
        this.step = redLow ? 1 : -1;
        this.red = count / 2;
        this.blue = count / 2;
    }

    /** Works out the axis and which end is Red's from the two floor corners and the two spawns. */
    public static Turf of(int x1, int z1, int x2, int z2, double redX, double redZ, double blueX, double blueZ) {
        boolean alongX = Math.abs(redX - blueX) >= Math.abs(redZ - blueZ);
        return alongX ? new Turf(Axis.X, x1, x2, redX < blueX) : new Turf(Axis.Z, z1, z2, redZ < blueZ);
    }

    public Axis axis() {
        return axis;
    }

    public int count() {
        return count;
    }

    public int red() {
        return red;
    }

    public int blue() {
        return blue;
    }

    public int lines(Team team) {
        return team == Team.RED ? red : blue;
    }

    /** The line a block coordinate on the axis is in. Below 0 is behind Red's end, count and above behind Blue's. */
    public int line(int coordinate) {
        return (coordinate - start) * step;
    }

    /** The block coordinate on the axis of a line. */
    public int coordinate(int line) {
        return start + line * step;
    }

    /** Which team a line belongs to; null for the neutral middle. Behind each end counts as that team's. */
    public Team owner(int line) {
        if (line < red) {
            return Team.RED;
        }
        if (line >= count - blue) {
            return Team.BLUE;
        }
        return null;
    }

    /** +1 or -1: the way along the axis (in block coordinates) that leads home for a team. */
    public int homeward(Team team) {
        return team == Team.RED ? -step : step;
    }

    /**
     * A team takes lines (a kill). Returns the lines that changed hands, lowest first, as
     * {first, last}, or null when nothing changed (the other team had none left).
     */
    public int[] take(Team team, int lines) {
        if (lines <= 0 || lines(team.other()) == 0) {
            return null;
        }
        if (team == Team.RED) {
            int before = red;
            red = Math.min(count, red + lines);
            blue = Math.min(blue, count - red);
            return new int[]{before, red - 1};
        }
        int before = count - blue;
        blue = Math.min(count, blue + lines);
        red = Math.min(red, count - blue);
        return new int[]{count - blue, before - 1};
    }

    /**
     * A team's share of the floor as a whole percentage. While no line is neutral the two shares
     * always add up to exactly 100.
     */
    public int percent(Team team) {
        int redShare = Math.round(100f * red / count);
        if (team == Team.RED) {
            return redShare;
        }
        return red + blue == count ? 100 - redShare : Math.round(100f * blue / count);
    }

    /** Whether a team has lost all its turf. */
    public boolean wiped(Team team) {
        return lines(team) == 0;
    }
}
