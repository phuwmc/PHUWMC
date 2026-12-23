package com.phuwmc.studio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BroadcastsTest {

    private static final long MINUTE = 60_000L;

    @Test
    void aRepeatedAnnouncementKeepsItsTimes() {
        assertEquals(0, Broadcasts.next(1000, 0, 5000), "once is once");
        assertEquals(1000 + 60 * MINUTE, Broadcasts.next(1000, 60, 1000));
        assertEquals(1000 + 60 * MINUTE, Broadcasts.next(1000, 60, 4000), "sent a few seconds late, the next is still on time");
        assertEquals(1000 + 180 * MINUTE, Broadcasts.next(1000, 60, 1000 + 130 * MINUTE), "times missed while the Studio was off are not caught up");
    }

    @Test
    void anOldAnnouncementIsNotSent() {
        assertFalse(Broadcasts.tooLate(0, 9 * MINUTE));
        assertTrue(Broadcasts.tooLate(0, 11 * MINUTE));
    }
}
