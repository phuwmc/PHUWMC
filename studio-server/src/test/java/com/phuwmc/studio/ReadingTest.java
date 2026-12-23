package com.phuwmc.studio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReadingTest {

    @Test
    void onlyTheServerThatSaysItRunsTheSessionsIsAsked() {
        assertTrue(Reading.runsGames("{\"players\":[],\"data\":{\"party.runs\":\"true\",\"party.status\":\"Open\"}}"));
        assertFalse(Reading.runsGames("{\"players\":[],\"data\":{\"party.runs\":\"false\",\"party.status\":\"Open\"}}"));
        assertFalse(Reading.runsGames("{\"players\":[],\"data\":{\"party.status\":\"Open\"}}"), "an older version does not say");
        assertFalse(Reading.runsGames("not json"));
        assertFalse(Reading.runsGames(null));
    }

    @Test
    void nothingButTheFiveSessionActionsCanBeAsked() {
        assertTrue(Reading.ACTIONS.contains("skip"));
        assertFalse(Reading.ACTIONS.contains("op Someone"));
    }
}
