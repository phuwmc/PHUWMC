package com.phuwmc.core.casino;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CasinoDurationTest {

    @Test
    void aWaitIsToldInItsTwoBiggestParts() {
        assertEquals("9s", CasinoModule.duration(9));
        assertEquals("4m 12s", CasinoModule.duration(252));
        assertEquals("11h 59m", CasinoModule.duration(12 * 3600 - 48));
        assertEquals("12h 0m", CasinoModule.duration(12 * 3600));
        assertEquals("1d 3h", CasinoModule.duration(86_400 + 3 * 3600 + 59));
    }
}
