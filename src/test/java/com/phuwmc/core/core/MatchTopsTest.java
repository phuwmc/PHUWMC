package com.phuwmc.core.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MatchTopsTest {

    private static final List<MatchTops.Entry> PLAYERS = List.of(
            new MatchTops.Entry("Ann", 2, 0, 300),
            new MatchTops.Entry("Bob", 2, 9, 250),
            new MatchTops.Entry("Cat", 0, 12, 400),
            new MatchTops.Entry("Dan", 0, 0, 0));

    @Test
    void theMostComesFirstAndTiesKeepTheSessionsOrder() {
        assertEquals(List.of(new MatchTops.Row("Ann", 2), new MatchTops.Row("Bob", 2)), MatchTops.top(PLAYERS, "stars", 10));
        assertEquals(List.of(new MatchTops.Row("Cat", 12), new MatchTops.Row("Bob", 9)), MatchTops.top(PLAYERS, "kills", 10));
    }

    @Test
    void aPlayerWithNothingIsLeftOutAndTheListIsCut() {
        assertEquals(List.of(new MatchTops.Row("Cat", 400), new MatchTops.Row("Ann", 300)), MatchTops.top(PLAYERS, "coins", 2));
        assertEquals(3, MatchTops.top(PLAYERS, "coins", 10).size());
    }
}
