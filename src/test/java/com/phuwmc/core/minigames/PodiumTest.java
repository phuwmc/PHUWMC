package com.phuwmc.core.minigames;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PodiumTest {

    private final UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID(), d = UUID.randomUUID();

    @Test
    void theWinnerIsFirstThenWhoeverLastedLongest() {
        // d went out first, then c, then b; a won.
        assertEquals(List.of(a, b, c), Podium.topThree(a, List.of(d, c, b)));
        assertEquals(List.of(a, b), Podium.topThree(a, List.of(b)), "a two-player match has two places");
        assertEquals(List.of(a), Podium.topThree(a, List.of()));
    }

    @Test
    void withoutAWinnerTheLastOutIsFirst() {
        assertEquals(List.of(b, c, d), Podium.topThree(null, List.of(a, d, c, b)));
        assertEquals(List.of(), Podium.topThree(null, List.of()));
    }

    @Test
    void nobodyStandsOnTwoPedestals() {
        assertEquals(List.of(a, b, c), Podium.topThree(a, List.of(c, b, a)));
    }

    @Test
    void onlyPlayersStillAtTheResultsAreaAreSentOn() {
        assertEquals(true, Podium.shouldReturn(true, 3));
        assertEquals(true, Podium.shouldReturn(true, 64));
        assertEquals(false, Podium.shouldReturn(true, 65), "someone who walked off is left alone");
        assertEquals(false, Podium.shouldReturn(false, 1), "someone in another world is left alone");
    }

    @Test
    void pedestalsAreKeptByGameAndPlace() {
        assertEquals("pillars.2", Podium.key("Pillars", 2));
        assertEquals("first", Podium.placeName(1));
        assertEquals("second", Podium.placeName(2));
        assertEquals("third", Podium.placeName(3));
    }
}
