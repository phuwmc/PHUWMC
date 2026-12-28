package com.phuwmc.core.minigames;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** party.yml games.avoid-repeats: the next session favours what the last ones didn't play. */
class RecentGamesTest {

    @Test
    void whatWasJustPlayedComesUpLess() {
        List<String> all = List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k", "l");
        RecentGames recent = new RecentGames();
        for (int i = 0; i < 6; i++) {
            recent.started(all.get(i), i == 0);
        }
        Random random = new Random(5);
        int again = 0, sessions = 2000;
        for (int n = 0; n < sessions; n++) {
            List<String> order = new ArrayList<>(all);
            RecentGames.shuffle(order, recent::weight, random);
            assertEquals(12, new java.util.HashSet<>(order).size());
            again += (int) order.subList(0, 6).stream().filter(recent::justPlayed).count();
        }
        double repeats = again / (double) sessions;
        assertTrue(repeats > 0.1 && repeats < 1.7, "a plain shuffle repeats 3 of 6: " + repeats);
    }

    @Test
    void itFadesOverThreeSessionsAndSurvivesARestart() {
        RecentGames recent = new RecentGames();
        recent.started("sumo", true);
        recent.started("tag", false);
        double last = recent.weight("sumo");
        recent.started("ctw", true);
        double before = recent.weight("sumo");
        recent = RecentGames.read(recent.write());
        assertTrue(recent.justPlayed("ctw") && !recent.justPlayed("sumo"));
        assertEquals(before, recent.weight("sumo"));
        assertTrue(last < before && before < 1);
        recent.started("a", true);
        recent.started("b", true);
        assertEquals(1, recent.weight("sumo"));
        assertEquals(1, RecentGames.read("sessions: nonsense: [").weight("sumo"), "a broken file is a fresh start");
    }

    @Test
    void aShortSessionHasDifferentGamesBeforeSecondMaps() {
        List<String[]> rounds = new ArrayList<>(List.of(new String[]{"sumo", "1"}, new String[]{"sumo", "2"}, new String[]{"tag", "3"}, new String[]{"ctw", "4"}));
        RecentGames.differentFirst(rounds);
        assertEquals(List.of("1", "3", "4", "2"), rounds.stream().map(r -> r[1]).toList());
    }
}
