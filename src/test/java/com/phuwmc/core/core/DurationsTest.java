package com.phuwmc.core.core;

import org.junit.jupiter.api.Test;

import static com.phuwmc.core.core.Durations.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DurationsTest {

    @Test
    void parsesEveryUnit() {
        assertEquals(YEAR, parse("1y"));
        assertEquals(MONTH, parse("1m"));
        assertEquals(MONTH, parse("1mo"));
        assertEquals(WEEK, parse("1w"));
        assertEquals(DAY, parse("1d"));
        assertEquals(HOUR, parse("1h"));
        assertEquals(30 * MINUTE, parse("30min"));
        assertEquals(45 * SECOND, parse("45s"));
        assertEquals(2 * DAY, parse("2d"));
        assertEquals(3 * WEEK, parse("3w"));
    }

    @Test
    void combines() {
        assertEquals(WEEK + 2 * DAY, parse("1w2d"));
        assertEquals(2 * DAY + 5 * HOUR, parse("2d5h"));
        assertEquals(HOUR + 30 * MINUTE, parse("1h30min"));
        assertEquals(MONTH + MINUTE, parse("1m1min"), "m is months, min is minutes");
        assertEquals(2 * DAY + 5 * HOUR, parse("2D5H"), "case does not matter");
    }

    @Test
    void permanentAndInvalid() {
        assertEquals(PERMANENT, parse("perm"));
        assertEquals(PERMANENT, parse("permanent"));
        assertEquals(PERMANENT, parse("forever"));
        for (String bad : new String[]{"", "d", "1", "1x", "1d 2h", "-1d", "1.5h", "0d", "abc", "1dd", "101y", "griefing"}) {
            assertNull(parse(bad), bad);
        }
    }

    @Test
    void formats() {
        assertEquals("12d 4h 32m", format(12 * DAY + 4 * HOUR + 32 * MINUTE + 10 * SECOND));
        assertEquals("1h 0m", format(HOUR));
        assertEquals("45m", format(45 * MINUTE));
        assertEquals("30s", format(30 * SECOND));
        assertEquals("0m", format(0));
        assertEquals("1d", formatShort(DAY));
        assertEquals("1w2d", formatShort(WEEK + 2 * DAY));
        assertEquals("1h30min", formatShort(HOUR + 30 * MINUTE));
    }
}
