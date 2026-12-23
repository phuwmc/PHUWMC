package com.phuwmc.core.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoostsTest {

    private static final long HOUR = 3600_000L, DAY = 24 * HOUR;

    @Test
    void onceIsOnBetweenItsTwoTimes() {
        Boosts.Boost b = new Boosts.Boost("1", "Double coins", 2, 1, 10 * HOUR, 13 * HOUR, 0);
        assertFalse(b.on(10 * HOUR - 1));
        assertTrue(b.on(10 * HOUR));
        assertTrue(b.on(13 * HOUR - 1));
        assertFalse(b.on(13 * HOUR));
        assertFalse(b.on(8 * DAY));
    }

    @Test
    void everyWeekComesBackAtTheSameTime() {
        Boosts.Boost b = new Boosts.Boost("1", "Weekend", 2, 2, 10 * HOUR, 13 * HOUR, 7);
        assertTrue(b.on(7 * DAY + 11 * HOUR));
        assertTrue(b.on(70 * DAY + 10 * HOUR));
        assertFalse(b.on(7 * DAY + 13 * HOUR));
        assertFalse(b.on(DAY + 11 * HOUR));
        assertEquals(7 * DAY + 10 * HOUR, b.start(DAY));
    }

    @Test
    void whatMakesNoSenseIsLeftOut() {
        String good = "{\"id\":\"a\",\"name\":\"x\",\"coins\":2,\"xp\":1,\"from\":1,\"to\":2,\"repeatDays\":0}";
        assertEquals(1, Boosts.parse("[" + good + "," + good.replace("\"coins\":2", "\"coins\":500") + "," + good.replace("\"to\":2", "\"to\":0") + "]").size());
        assertTrue(Boosts.parse("oops").isEmpty());
        assertTrue(Boosts.parse(null).isEmpty());
    }
}
