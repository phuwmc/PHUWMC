package com.phuwmc.core.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProxyNameTest {

    @Test
    void theProxysNameWinsOverTheOneInTheConfig() {
        assertEquals("games", NetworkSettings.effectiveName("lobby", "Games"));
        assertEquals("lobby", NetworkSettings.effectiveName(" Lobby ", ""), "nothing learned yet: the config's name, tidied");
        assertEquals("lobby", NetworkSettings.effectiveName("lobby", null));
    }

    @Test
    void aGameServerLeftOnTheDefaultNameStopsBeingTheLobbyOnceItIsNamed() {
        NetworkSettings wrong = new NetworkSettings(true, "lobby", "lobby", "games", true, true, "", java.util.Map.of(), false, java.util.Set.of(), true, true, true);
        assertTrue(wrong.isLobby());
        assertFalse(wrong.runsGames());
        NetworkSettings right = wrong.withThisServer("Games");
        assertEquals("games", right.thisServer());
        assertFalse(right.isLobby());
        assertTrue(right.runsGames());
        assertEquals("lobby", right.lobby(), "nothing else changes");
    }
}
