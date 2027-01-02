package com.phuwmc.core.minigames.sabotage;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LightsTest {

    /** At most three flashes a second (the limit for people who are sensitive to flashing light), and it always ends with the light on. */
    @Test
    void aFlickerIsNeverAStrobe() {
        Random r = new Random(7);
        for (int i = 0; i < 5000; i++) {
            int[] s = Lights.steps(r);
            assertEquals(1, s.length % 2, "starts and ends with the light out, so it comes on again after it");
            assertTrue(s.length <= 5);
            for (int k = 0; k + 1 < s.length; k += 2) {
                assertTrue(s[k] >= 2 && s[k] + s[k + 1] >= Lights.CYCLE, "a flash every " + (s[k] + s[k + 1]) + " ticks");
            }
        }
        assertTrue(20.0 / Lights.CYCLE <= 3);
        for (int i = 0; i < 5000; i++) {
            assertTrue(Lights.torchTicks(r, true) + Lights.torchTicks(r, false) >= Lights.CYCLE);
        }
    }
}
