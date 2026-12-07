package com.phuwmc.core.afk;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What counts as activity for /afk and the AFK Pool. Swimming holds a movement key, so it is
 * activity and earns nothing. Drifting in water with no key held is not walking, so an idle
 * player keeps earning ({@link PoolTrackerTest#waterDriftStillPaysAndASwimStrokeDoesNot}).
 * Holding a key against a wall is the same as any other key: it counts with no change of block.
 */
class AfkInputTest {

    @Test
    void swimmingAndAKeyAgainstAWallCountWaterDriftDoesNot() {
        assertTrue(AfkModule.keyActivity(true, false, false, false, false, false, true), "swimming (forward + sprint)");
        assertTrue(AfkModule.keyActivity(true, false, false, false, false, false, false), "holding forward against a wall");
        assertTrue(AfkModule.keyActivity(false, false, false, false, false, true, false), "sneaking in place");
        assertFalse(AfkModule.keyActivity(false, false, false, false, false, false, false), "no key held");

        assertFalse(AfkModule.walked(false, false, true, false, false), "water drift");
        assertFalse(AfkModule.walked(false, false, false, true, false), "bubble column");
        assertFalse(AfkModule.walked(false, false, false, false, true), "lava drift");
        assertTrue(AfkModule.walked(false, true, true, false, false), "swimming through water");
        assertTrue(AfkModule.walked(false, false, false, false, false), "walking on land");
        assertFalse(AfkModule.walked(true, true, false, false, false), "a vehicle is never walking");
    }
}
