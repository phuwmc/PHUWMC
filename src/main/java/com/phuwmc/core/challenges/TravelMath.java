package com.phuwmc.core.challenges;

/** Distance that counts as travelling. A single huge step is a teleport and counts as nothing. */
public final class TravelMath {

    private TravelMath() {
    }

    /**
     * @param horizontal ignore height, so a ladder or a drop is not a shortcut
     * @param maxStep    longer than this in one move is a teleport, ender pearl or chorus fruit
     * @return blocks to add, or 0
     */
    public static double step(double dx, double dy, double dz, boolean horizontal, double maxStep) {
        double dist = horizontal ? Math.hypot(dx, dz) : Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist <= 0 || dist > maxStep) {
            return 0;
        }
        return dist;
    }
}
