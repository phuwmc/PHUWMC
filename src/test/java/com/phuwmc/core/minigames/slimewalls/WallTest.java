package com.phuwmc.core.minigames.slimewalls;

import org.junit.jupiter.api.Test;

import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WallTest {

    @Test
    void wallsGetFasterUpToTheTop() {
        assertEquals(1.0, Wall.speed(1, 1.0, 1.1, 4.0), 1e-9);
        assertEquals(1.21, Wall.speed(3, 1.0, 1.1, 4.0), 1e-9);
        assertEquals(4.0, Wall.speed(40, 1.0, 1.1, 4.0), 1e-9);
    }

    @Test
    void holesGetFewerAndNarrower() {
        assertEquals(3, Wall.holeCount(1, 3, 5, 1));
        assertEquals(3, Wall.holeCount(5, 3, 5, 1));
        assertEquals(2, Wall.holeCount(6, 3, 5, 1));
        assertEquals(1, Wall.holeCount(30, 3, 5, 1));
        assertEquals(3, Wall.holeWidth(7, 3, 7));
        assertEquals(2, Wall.holeWidth(8, 3, 7));
        assertEquals(1, Wall.holeWidth(100, 3, 7));
    }

    @Test
    void holesFitInsideTheWallAndAwayFromTheCrumbledEdge() {
        Random r = new Random(7);
        for (int i = 0; i < 200; i++) {
            Set<Integer> h = Wall.holes(r, 11, 2, 3, 2);
            assertFalse(h.isEmpty());
            for (int x : h) {
                assertTrue(x >= 2 && x < 9, "hole " + x + " is inside the uncrumbled part");
            }
            assertTrue(h.size() <= 6);
        }
        assertEquals(1, Wall.holes(r, 3, 0, 5, 1).size() >= 1 ? 1 : 0, "a tiny wall still gets a hole");
        assertFalse(Wall.holes(r, 1, 0, 1, 3).isEmpty());
    }

    @Test
    void sides() {
        assertEquals(Wall.Side.EAST, Wall.Side.WEST.opposite());
        assertTrue(Wall.Side.WEST.alongX());
        assertFalse(Wall.Side.NORTH.alongX());
    }
}
