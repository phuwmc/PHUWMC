package com.phuwmc.core.teams;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TeamScoreTest {

    @Test
    void scoreUsesAveragesSoSizeAloneDoesNotWin() {
        assertEquals(1500, TeamScore.score(10, 500, 100, 1));
        // One level is worth 100 coins with the default weights.
        assertEquals(TeamScore.score(11, 400, 100, 1), TeamScore.score(10, 500, 100, 1));
        assertTrue(TeamScore.score(20, 0, 100, 1) > TeamScore.score(10, 500, 100, 1));
    }

    @Test
    void names() {
        assertNull(TeamScore.nameProblem("Phuwers", 3, 16));
        assertNull(TeamScore.nameProblem("red_team-2", 3, 16));
        assertEquals("length", TeamScore.nameProblem("ab", 3, 16));
        assertEquals("length", TeamScore.nameProblem("a".repeat(17), 3, 16));
        assertEquals("characters", TeamScore.nameProblem("bad name", 3, 16));
        assertEquals("characters", TeamScore.nameProblem("<red>x", 3, 16));
    }
}
