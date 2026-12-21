package com.phuwmc.core.tools;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacementWandTest {

    @Test
    void aNudgeGoesAlongTheAxisTheLookIsClosestTo() {
        assertArrayEquals(new double[]{1, 0, 0}, PlacementWand.axis(0.9, 0.1, 0.3));
        assertArrayEquals(new double[]{0, 0, -1}, PlacementWand.axis(0.2, -0.1, -0.8));
        assertArrayEquals(new double[]{0, 1, 0}, PlacementWand.axis(0.2, 0.9, 0.1), "looking up nudges up");
        assertArrayEquals(new double[]{0, -1, 0}, PlacementWand.axis(0.0, -1.0, 0.0));
    }

    @Test
    void scrollingToTheSlotBeforeIsAway() {
        assertTrue(PlacementWand.scrolledAway(4, 3));
        assertFalse(PlacementWand.scrolledAway(4, 5));
        assertTrue(PlacementWand.scrolledAway(0, 8), "wrapping round the hotbar");
        assertFalse(PlacementWand.scrolledAway(8, 0));
    }

    @Test
    void aNewThingGetsTheFirstFreeName() {
        assertEquals("holo1", PlacementWand.freeName("holo", n -> false));
        assertEquals("holo3", PlacementWand.freeName("holo", Set.of("holo1", "holo2")::contains));
    }
}
