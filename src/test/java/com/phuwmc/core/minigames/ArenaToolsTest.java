package com.phuwmc.core.minigames;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArenaToolsTest {

    @Test
    void aRingOfFourFacingTheMiddle() {
        // Standing at 0.5 64 0.5 and looking along +z (yaw 0): the first point is straight ahead.
        List<ArenaTools.RingPoint> ring = ArenaTools.ring(0.5, 64, 0.5, 4, 6, 0f, true);
        assertEquals(4, ring.size());
        assertEquals(0.5, ring.get(0).x());
        assertEquals(6.5, ring.get(0).z());
        assertEquals(64.0, ring.get(0).y());
        // It looks back at the middle: along -z, which is yaw 180 (or -180).
        assertEquals(180.0, Math.abs(ring.get(0).yaw()), 0.01);
        // Clockwise from above: the next one is to the west (-x), looking east (yaw -90).
        assertEquals(-5.5, ring.get(1).x());
        assertEquals(0.5, ring.get(1).z());
        assertEquals(-90.0, ring.get(1).yaw(), 0.01);
        assertEquals(-5.5, ring.get(2).z());
        assertEquals(0.0, ring.get(2).yaw(), 0.01);
        assertEquals(6.5, ring.get(3).x());
        assertEquals(90.0, ring.get(3).yaw(), 0.01);
    }

    @Test
    void facingOutIsTheOppositeWay() {
        List<ArenaTools.RingPoint> in = ArenaTools.ring(0.5, 64, 0.5, 8, 10, 37f, true);
        List<ArenaTools.RingPoint> out = ArenaTools.ring(0.5, 64, 0.5, 8, 10, 37f, false);
        for (int i = 0; i < 8; i++) {
            assertEquals(in.get(i).x(), out.get(i).x());
            assertEquals(in.get(i).z(), out.get(i).z());
            double turn = Math.abs(in.get(i).yaw() - out.get(i).yaw());
            assertEquals(180.0, turn, 0.11, "point " + i);
        }
    }

    @Test
    void everyPointIsTheMiddleOfABlockAndLooksAtTheCentre() {
        List<ArenaTools.RingPoint> ring = ArenaTools.ring(100.5, 70, -40.5, 12, 9, -75f, true);
        for (ArenaTools.RingPoint p : ring) {
            assertEquals(0.5, Math.abs(p.x() - Math.floor(p.x())), 1e-9);
            assertEquals(0.5, Math.abs(p.z() - Math.floor(p.z())), 1e-9);
            // One step the way it looks is nearer the centre than it is.
            double yaw = Math.toRadians(p.yaw());
            double nx = p.x() - Math.sin(yaw), nz = p.z() + Math.cos(yaw);
            assertTrue(Math.hypot(nx - 100.5, nz + 40.5) < Math.hypot(p.x() - 100.5, p.z() + 40.5));
            double dist = Math.hypot(p.x() - 100.5, p.z() + 40.5);
            assertTrue(dist > 8 && dist < 10, "about the radius: " + dist);
        }
        assertFalse(ArenaTools.overlaps(ring));
    }

    @Test
    void tooManyForTheRadiusIsNoticed() {
        assertTrue(ArenaTools.overlaps(ArenaTools.ring(0.5, 64, 0.5, 16, 1, 0f, true)));
        assertFalse(ArenaTools.overlaps(ArenaTools.ring(0.5, 64, 0.5, 8, 6, 0f, true)));
        assertEquals("6", ArenaTools.trim(6.0));
        assertEquals("6.5", ArenaTools.trim(6.5));
    }
}
