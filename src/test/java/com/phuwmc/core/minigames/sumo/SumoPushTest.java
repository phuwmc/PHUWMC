package com.phuwmc.core.minigames.sumo;

import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SumoPushTest {

    @Test
    void aPunchPushesTheWayThePuncherFaces() {
        Vector south = SumoMatch.push(0f, false, true, 1.0, 1.0);   // yaw 0 = facing south (+z)
        assertEquals(0.0, south.getX(), 1e-9);
        assertEquals(0.4, south.getZ(), 1e-9);
        assertEquals(0.4, south.getY(), 1e-9);
        Vector west = SumoMatch.push(90f, false, true, 1.0, 1.0);   // yaw 90 = facing west (-x)
        assertEquals(-0.4, west.getX(), 1e-9);
        assertEquals(0.0, west.getZ(), 1e-9);
    }

    @Test
    void moreKnockbackIsAFartherPushNeverAShorterOne() {
        double normal = SumoMatch.push(0f, false, true, 1.0, 1.0).getZ();
        double doubled = SumoMatch.push(0f, false, true, 2.0, 1.0).getZ();
        double suddenDeath = SumoMatch.push(0f, false, true, 3.0, 1.0).getZ();
        assertEquals(2 * normal, doubled, 1e-9);
        assertTrue(suddenDeath > doubled);
        assertTrue(SumoMatch.push(0f, true, true, 1.0, 1.0).getZ() > normal, "a sprinting punch goes farther");
        assertEquals(0.8, SumoMatch.push(0f, false, true, 1.0, 2.0).getY(), 1e-9);
        assertEquals(3.5, SumoMatch.push(0f, true, true, 5.0, 1.0).getZ(), 1e-9, "capped so nobody is flung out of the world");
    }
}
