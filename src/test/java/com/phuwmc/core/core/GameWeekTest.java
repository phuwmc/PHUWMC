package com.phuwmc.core.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameWeekTest {

    @Test
    void theWeekIsReadAndKeptToItsTime() {
        GameWeek.Week w = GameWeek.parse("{\"game\":\"sumo\",\"times\":2.0,\"from\":100,\"to\":200}");
        assertEquals("sumo", w.game());
        assertEquals(2.0, w.times());
        assertFalse(w.on(99));
        assertTrue(w.on(100));
        assertFalse(w.on(200));
    }

    @Test
    void whatMakesNoSenseIsNoWeek() {
        assertNull(GameWeek.parse(null));
        assertNull(GameWeek.parse("oops"));
        assertNull(GameWeek.parse("{\"game\":\"sumo\",\"times\":50,\"from\":1,\"to\":2}"));
        assertNull(GameWeek.parse("{\"game\":\"sumo\",\"times\":2,\"from\":2,\"to\":1}"));
        assertNull(GameWeek.parse("{\"times\":2,\"from\":1,\"to\":2}"));
    }
}
