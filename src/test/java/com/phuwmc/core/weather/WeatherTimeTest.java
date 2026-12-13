package com.phuwmc.core.weather;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class WeatherTimeTest {

    @Test
    void timesByNameOrTicks() {
        assertEquals(6000L, WeatherTimeModule.parseTime("noon"));
        assertEquals(18000L, WeatherTimeModule.parseTime("Midnight"));
        assertEquals(1000L, WeatherTimeModule.parseTime("day"));
        assertEquals(-1L, WeatherTimeModule.parseTime("cycle"));
        assertEquals(0L, WeatherTimeModule.parseTime("0"));
        assertEquals(23999L, WeatherTimeModule.parseTime(" 23999 "));
        assertNull(WeatherTimeModule.parseTime("24000"));
        assertNull(WeatherTimeModule.parseTime("-5"));
        assertNull(WeatherTimeModule.parseTime("teatime"));
    }
}
