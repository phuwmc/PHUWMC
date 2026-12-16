package com.phuwmc.core.minigames.colourrun;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlatformTest {

    @Test
    void itNeverLeavesItsBoxHoweverLongItRuns() {
        Platform p = new Platform(6, 0, 0, 0, 20, 0, 20);
        Random r = new Random(7);
        for (int i = 0; i < 5000; i++) {
            if (i % 3 == 0) {
                p.dir = p.pickTurn(r);
            }
            p.step(r);
            assertTrue(p.fits(p.x, p.z), "step " + i + " at " + p.x + "," + p.z);
        }
    }

    @Test
    void aTurnIsAlwaysANewWay() {
        Platform p = new Platform(6, 7, 7, 0, 20, 0, 20);
        Random r = new Random(3);
        for (int i = 0; i < 200; i++) {
            int before = p.dir;
            p.dir = p.pickTurn(r);
            assertNotEquals(before, p.dir);
        }
    }

    @Test
    void aPlatformSetTooNearTheEdgeIsMovedInside() {
        Platform p = new Platform(6, 18, -3, 0, 20, 0, 20);
        assertEquals(15, p.x);
        assertEquals(0, p.z);
    }

    @Test
    void theSpeedRampsFromStartToTopAndTheColourFollows() {
        assertEquals(1.0, Platform.speed(1, 4, 60, 0), 1e-9);
        assertEquals(2.5, Platform.speed(1, 4, 60, 30), 1e-9);
        assertEquals(4.0, Platform.speed(1, 4, 60, 600), 1e-9);
        assertEquals(0, Platform.stage(1, 4, 1.0, 4));
        assertEquals(2, Platform.stage(1, 4, 2.5, 4));
        assertEquals(3, Platform.stage(1, 4, 4.0, 4));
    }

    @Test
    void aPlayerHalfOverTheEdgeIsStillOnIt() {
        Platform p = new Platform(6, 10, 10, 0, 40, 0, 40);
        assertTrue(Platform.over(p, 12.5, 12.5, 0.3));
        assertTrue(Platform.over(p, 9.8, 12.5, 0.3), "a toe over the west edge");
        org.junit.jupiter.api.Assertions.assertFalse(Platform.over(p, 9.6, 12.5, 0.3), "fully past the west edge");
        org.junit.jupiter.api.Assertions.assertFalse(Platform.over(p, 12.5, 16.4, 0.3), "fully past the south edge");
    }
}
