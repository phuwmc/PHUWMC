package com.phuwmc.core.minigames.buildbattle;

import org.bukkit.Particle;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WinnerEffectTest {

    @Test
    void onlyParticlesThatNeedNothingExtraCanBeChosen() {
        assertEquals(Particle.FIREWORK, WinnerEffect.particle("firework"));
        assertEquals(Particle.HAPPY_VILLAGER, WinnerEffect.particle(" HAPPY_VILLAGER "));
        assertNull(WinnerEffect.particle("DUST"), "dust needs a colour");
        assertNull(WinnerEffect.particle("BLOCK"), "block needs a block");
        assertNull(WinnerEffect.particle("sparkles"));
        assertNull(WinnerEffect.particle(null));
    }

    @Test
    void theStyleIsSpiralFireworksOrBoth() {
        assertEquals(WinnerEffect.Style.SPIRAL, WinnerEffect.Style.of("spiral"));
        assertEquals(WinnerEffect.Style.FIREWORKS, WinnerEffect.Style.of("Fireworks"));
        assertEquals(WinnerEffect.Style.BOTH, WinnerEffect.Style.of("both"));
        assertNull(WinnerEffect.Style.of("confetti"));
    }

    /** The spiral is drawn around the plot, never through the build: every point is on the plot's edge circle. */
    @Test
    void theSpiralCirclesThePlotAndClimbsFromTheFloor() {
        double radius = 12.5, height = 14;
        for (int step = 0; step < 200; step++) {
            for (int stream = 0; stream < 2; stream++) {
                double[] at = WinnerEffect.spiral(step, stream, 2, radius, height, 40);
                assertEquals(radius, Math.hypot(at[0], at[2]), 1e-9);
                assertTrue(at[1] >= 0 && at[1] < height, "height " + at[1]);
            }
        }
        // The two streams are on opposite sides of the plot.
        double[] a = WinnerEffect.spiral(7, 0, 2, radius, height, 40), b = WinnerEffect.spiral(7, 1, 2, radius, height, 40);
        assertEquals(-a[0], b[0], 1e-9);
        assertEquals(-a[2], b[2], 1e-9);
        // It starts at the floor again after a lap.
        assertEquals(0.0, WinnerEffect.spiral(40, 0, 2, radius, height, 40)[1], 1e-9);
    }
}
