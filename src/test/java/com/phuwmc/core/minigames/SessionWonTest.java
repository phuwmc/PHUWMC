package com.phuwmc.core.minigames;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SessionWonTest {

    @Test
    void oneWinner() {
        assertEquals("🏆 **Alex** won the session with 120 coins, 3 stars! (5 games, 6 players)", PartyGames.sessionWon(List.of("Alex"), "120 coins, 3 stars", 5, 6));
    }

    @Test
    void underscoresStayAndSharedPlacesAreNamed() {
        assertEquals("🏆 **A\\_b\\_** and **Cy** won the session with 10 coins! (1 game, 2 players)", PartyGames.sessionWon(List.of("A_b_", "Cy"), "10 coins", 1, 2));
    }
}
