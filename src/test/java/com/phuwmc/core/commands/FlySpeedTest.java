package com.phuwmc.core.commands;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FlySpeedTest {

    @Test
    void oneIsNormalAndTwentyIsTheFastest() {
        assertEquals(0.1f, UtilityModule.flySpeedFor(1), 1e-6);
        assertEquals(1.0f, UtilityModule.flySpeedFor(20), 1e-6);
        float last = 0;
        for (int i = 1; i <= 20; i++) {
            float s = UtilityModule.flySpeedFor(i);
            assertTrue(s > last && s <= 1.0f, "level " + i);
            last = s;
        }
        // Out-of-range input is clamped (the command refuses it before this).
        assertEquals(1.0f, UtilityModule.flySpeedFor(99), 1e-6);
        assertEquals(0.1f, UtilityModule.flySpeedFor(0), 1e-6);
    }

    @Test
    void zeroNegativeAndFractionsAreRefused() {
        assertNull(UtilityModule.flySpeedLevel("0"));
        assertNull(UtilityModule.flySpeedLevel("-1"));
        assertNull(UtilityModule.flySpeedLevel("5.5"));
        assertNull(UtilityModule.flySpeedLevel("fast"));
        assertNull(UtilityModule.flySpeedLevel("25"));
        assertNull(UtilityModule.flySpeedLevel(""));
        assertEquals(5, UtilityModule.flySpeedLevel("5"));
        assertEquals(1, UtilityModule.flySpeedLevel("reset"));
        assertEquals(1, UtilityModule.flySpeedLevel("1"));
        assertEquals(20, UtilityModule.flySpeedLevel("20"));
    }
}
