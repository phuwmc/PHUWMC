package com.phuwmc.core.minigames.sabotage;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SabotageDeckTest {

    private static SabotageDeck deck() {
        return new SabotageDeck(20, 30, Map.of(SabotageDeck.Kind.POWER, 40, SabotageDeck.Kind.MELTDOWN, 45, SabotageDeck.Kind.DOORS, 12));
    }

    @Test
    void nothingStartsBeforeTheFirstIsAllowedAndOnlyOneRunsAtATime() {
        SabotageDeck d = deck();
        assertEquals(20, d.readyIn(0));
        assertFalse(d.start(SabotageDeck.Kind.POWER, 19));
        assertTrue(d.start(SabotageDeck.Kind.POWER, 20));
        assertEquals(SabotageDeck.Kind.POWER, d.active());
        assertEquals(-1, d.readyIn(25));
        assertFalse(d.start(SabotageDeck.Kind.DOORS, 25), "one at a time");
        assertEquals(35, d.left(25));
    }

    @Test
    void oneThatRunsOutIsOverAndTheNextWaitsForThePause() {
        SabotageDeck d = deck();
        d.start(SabotageDeck.Kind.DOORS, 20);
        assertEquals(SabotageDeck.Tick.NOTHING, d.tick(31));
        assertEquals(SabotageDeck.Tick.OVER, d.tick(32));
        assertNull(d.active());
        assertEquals(30, d.readyIn(32));
        assertFalse(d.start(SabotageDeck.Kind.POWER, 61));
        assertTrue(d.start(SabotageDeck.Kind.POWER, 62));
    }

    @Test
    void aMeltdownNobodyStopsFailsAndOneThatIsFixedDoesNot() {
        SabotageDeck d = deck();
        d.start(SabotageDeck.Kind.MELTDOWN, 20);
        assertEquals(SabotageDeck.Tick.NOTHING, d.tick(64));
        assertEquals(SabotageDeck.Tick.FAILED, d.tick(65));
        SabotageDeck fixed = deck();
        fixed.start(SabotageDeck.Kind.MELTDOWN, 20);
        fixed.stop(40);
        assertEquals(SabotageDeck.Tick.NOTHING, fixed.tick(65));
        assertEquals(30, fixed.readyIn(40));
    }

    @Test
    void afterAMeetingThePauseStartsAgain() {
        SabotageDeck d = deck();
        d.start(SabotageDeck.Kind.POWER, 20);
        d.stop(30);      // a body was reported
        d.rest(100);     // the meeting ended
        assertEquals(30, d.readyIn(100));
    }

    @Test
    void theReactorNeedsADifferentHandOnEveryPanelAtTheSameTime() {
        Map<Integer, long[]> held = new HashMap<>();
        held.put(1, new long[]{7, 50});
        assertFalse(SabotageDeck.reactorHeld(2, held, 51, 3), "one panel of two");
        assertTrue(SabotageDeck.reactorHeld(1, held, 51, 3), "a map with one panel needs one player");
        held.put(2, new long[]{7, 51});
        assertFalse(SabotageDeck.reactorHeld(2, held, 51, 3), "the same player on both does not count");
        held.put(2, new long[]{9, 51});
        assertTrue(SabotageDeck.reactorHeld(2, held, 52, 3));
        assertFalse(SabotageDeck.reactorHeld(2, held, 54, 3), "the first hand has let go by now");
        assertFalse(SabotageDeck.reactorHeld(0, held, 51, 3), "no panels: it can't be held");
    }
}
