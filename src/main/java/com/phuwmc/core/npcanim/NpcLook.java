package com.phuwmc.core.npcanim;

/** Whether a player's crosshair is on an NPC: a ray against the NPC's box. */
final class NpcLook {

    private NpcLook() {
    }

    /** Distance along the ray to the box, or -1 when it misses. */
    static double ray(double ox, double oy, double oz, double dx, double dy, double dz,
                      double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        double tMin = 0, tMax = Double.MAX_VALUE;
        double[] o = {ox, oy, oz}, d = {dx, dy, dz}, lo = {minX, minY, minZ}, hi = {maxX, maxY, maxZ};
        for (int i = 0; i < 3; i++) {
            if (Math.abs(d[i]) < 1.0E-9) {
                if (o[i] < lo[i] || o[i] > hi[i]) {
                    return -1;
                }
                continue;
            }
            double t1 = (lo[i] - o[i]) / d[i], t2 = (hi[i] - o[i]) / d[i];
            tMin = Math.max(tMin, Math.min(t1, t2));
            tMax = Math.min(tMax, Math.max(t1, t2));
            if (tMin > tMax) {
                return -1;
            }
        }
        return tMin;
    }
}
