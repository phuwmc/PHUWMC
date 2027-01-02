package com.phuwmc.core.showcase;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AreaTest {

    /** The corners come in any order, and a build stands in the middle. */
    @Test
    void aBuildStandsInTheMiddle() {
        var a = ShowcaseModule.Area.of(20, 70, -5, 10, 64, 5);
        assertEquals(11, a.width());
        assertEquals(11, a.length());
        assertEquals(64, a.minY());
        assertEquals(10, a.fromX(11));
        assertEquals(11, a.fromX(9));
        assertEquals(-4, a.fromZ(9));
    }

    @Test
    void aBuildOfTheSameSizeFitsAndABiggerOneDoesNot() {
        var a = ShowcaseModule.Area.of(0, 64, 0, 10, 64, 10);
        assertTrue(a.holds(11, 11));
        assertFalse(a.holds(12, 11));
        assertFalse(a.holds(11, 12));
        assertTrue(a.has(10, 64, 10));
        assertFalse(a.has(11, 64, 10));
    }
}
