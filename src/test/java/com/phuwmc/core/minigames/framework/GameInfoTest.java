package com.phuwmc.core.minigames.framework;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GameInfoTest {

    private static GameInfo game(List<Integer> coins) {
        return new GameInfo("x", "X", "", "PAPER", List.of(), true, 0, 2, null, coins);
    }

    @Test
    void aGameWithoutItsOwnPlaceCoinsLeavesThemToPartyYml() {
        assertEquals(-1, game(List.of()).partyCoins(1));
        assertEquals(-1, new GameInfo("x", "X", "", "PAPER", List.of(), true, 0, 2, null).partyCoins(1));
    }

    @Test
    void itsOwnPlaceCoinsPayTheListedPlacesAndNothingAfter() {
        GameInfo g = game(List.of(50, 40, 30));
        assertEquals(50, g.partyCoins(1));
        assertEquals(30, g.partyCoins(3));
        assertEquals(0, g.partyCoins(4));
        assertEquals(0, g.partyCoins(0));
        assertEquals(0, game(List.of(0)).partyCoins(1));
    }
}
