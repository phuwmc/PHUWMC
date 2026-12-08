package com.phuwmc.core.afk;

import org.bukkit.configuration.file.YamlConfiguration;

import java.util.List;

/**
 * Where the AFK Pool is, as set with /setafkpool (saved in data/afk-pool.yml):
 * the world, the point /afkpool teleports to, and optionally two corners of a box.
 * Without corners the area is a box of {@code radius} blocks around the point.
 * (A WorldGuard region in afk.yml, when set, is checked by the caller instead of the box.)
 */
public record PoolArea(String world, double x, double y, double z, float yaw, float pitch, int[] corner1, int[] corner2) {

    public static final String HEADER = """
            AFK Pool location, set in game with /setafkpool (see afk.yml for the settings).
              world, x, y, z, yaw, pitch   where /afkpool teleports to (/setafkpool)
              pos1, pos2                   corners of the pool area (/setafkpool pos1, /setafkpool pos2)
            Without pos1 and pos2 the area is a box of pool.radius blocks around the point,
            unless pool.region in afk.yml names a WorldGuard region.""";

    public boolean hasPoint() {
        return world != null && !world.isEmpty();
    }

    public boolean hasBox() {
        return corner1 != null && corner2 != null;
    }

    /** Whether a block position is inside the box (corners inclusive) or within radius of the point. */
    public boolean contains(String inWorld, double px, double py, double pz, int radius) {
        if (!hasPoint() || !world.equalsIgnoreCase(inWorld)) {
            return false;
        }
        if (hasBox()) {
            int bx = (int) Math.floor(px), by = (int) Math.floor(py), bz = (int) Math.floor(pz);
            return bx >= Math.min(corner1[0], corner2[0]) && bx <= Math.max(corner1[0], corner2[0])
                    && by >= Math.min(corner1[1], corner2[1]) && by <= Math.max(corner1[1], corner2[1])
                    && bz >= Math.min(corner1[2], corner2[2]) && bz <= Math.max(corner1[2], corner2[2]);
        }
        return Math.abs(px - x) <= radius + 0.5 && Math.abs(pz - z) <= radius + 0.5 && Math.abs(py - y) <= radius + 0.5;
    }

    public PoolArea withPoint(String w, double nx, double ny, double nz, float nyaw, float npitch) {
        boolean sameWorld = hasPoint() && world.equalsIgnoreCase(w);
        return new PoolArea(w, nx, ny, nz, nyaw, npitch, sameWorld ? corner1 : null, sameWorld ? corner2 : null);
    }

    public PoolArea withCorner(int which, String w, int bx, int by, int bz) {
        int[] c = {bx, by, bz};
        if (!hasPoint() || !world.equalsIgnoreCase(w)) {
            // A corner in another world starts a new pool there (the point is the corner until set).
            return new PoolArea(w, bx + 0.5, by, bz + 0.5, 0, 0, which == 1 ? c : null, which == 2 ? c : null);
        }
        return new PoolArea(world, x, y, z, yaw, pitch, which == 1 ? c : corner1, which == 2 ? c : corner2);
    }

    public PoolArea withoutBox() {
        return new PoolArea(world, x, y, z, yaw, pitch, null, null);
    }

    public static PoolArea none() {
        return new PoolArea("", 0, 0, 0, 0, 0, null, null);
    }

    public static PoolArea read(YamlConfiguration y) {
        String w = y.getString("world", "");
        return new PoolArea(w == null ? "" : w, y.getDouble("x"), y.getDouble("y"), y.getDouble("z"),
                (float) y.getDouble("yaw"), (float) y.getDouble("pitch"), corner(y, "pos1"), corner(y, "pos2"));
    }

    private static int[] corner(YamlConfiguration y, String path) {
        List<Integer> l = y.getIntegerList(path);
        return l.size() == 3 ? new int[]{l.get(0), l.get(1), l.get(2)} : null;
    }

    public String toYaml() {
        YamlConfiguration out = new YamlConfiguration();
        out.options().setHeader(List.of(HEADER.split("\n")));
        if (hasPoint()) {
            out.set("world", world);
            out.set("x", round(x));
            out.set("y", round(y));
            out.set("z", round(z));
            out.set("yaw", (double) Math.round(yaw * 10) / 10.0);
            out.set("pitch", (double) Math.round(pitch * 10) / 10.0);
        }
        if (corner1 != null) {
            out.set("pos1", List.of(corner1[0], corner1[1], corner1[2]));
        }
        if (corner2 != null) {
            out.set("pos2", List.of(corner2[0], corner2[1], corner2[2]));
        }
        return out.saveToString();
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
