package com.phuwmc.core.minigames.sabotage;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RolesTest {

    @Test
    void oneSaboteurForSmallMatchesTwoThenThree() {
        assertEquals(1, Roles.saboteurs(5, 6, 10));
        assertEquals(1, Roles.saboteurs(6, 6, 10));
        assertEquals(2, Roles.saboteurs(7, 6, 10));
        assertEquals(2, Roles.saboteurs(10, 6, 10));
        assertEquals(3, Roles.saboteurs(11, 6, 10));
        assertEquals(3, Roles.saboteurs(16, 6, 10));
    }

    @Test
    void neverSoManyThatTheMatchIsOverBeforeItStarts() {
        for (int players = 2; players <= 16; players++) {
            int s = Roles.saboteurs(players, 1, 1);
            assertTrue(s >= 1 && s < players - s || players <= 2, players + " players, " + s + " saboteurs");
            assertNull(players <= 2 ? null : Roles.winner(players - s, s, false, false, false), players + " players start with a winner");
        }
    }

    @Test
    void picksThatManyDifferentPlayers() {
        List<UUID> players = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            players.add(UUID.randomUUID());
        }
        Set<UUID> picked = Roles.pick(players, 3, new Random(4));
        assertEquals(3, picked.size());
        assertTrue(players.containsAll(picked));
        assertEquals(12, Roles.pick(players, 40, new Random(4)).size());
    }

    @Test
    void whoWins() {
        assertNull(Roles.winner(6, 2, false, false, false));
        assertEquals(Roles.Side.PERSONNEL, Roles.winner(6, 0, false, false, false), "every Saboteur gone");
        assertEquals(Roles.Side.PERSONNEL, Roles.winner(6, 2, true, false, false), "every task done");
        assertEquals(Roles.Side.SABOTEURS, Roles.winner(2, 2, false, false, false), "level numbers");
        assertEquals(Roles.Side.SABOTEURS, Roles.winner(2, 2, true, false, false), "level numbers beat the last task");
        assertEquals(Roles.Side.SABOTEURS, Roles.winner(6, 2, false, true, false), "a meltdown that ran out");
        assertEquals(Roles.Side.SABOTEURS, Roles.winner(6, 2, false, false, true), "time up");
        assertEquals(Roles.Side.PERSONNEL, Roles.winner(1, 0, false, false, true), "no Saboteur left, even at time up");
    }
}
