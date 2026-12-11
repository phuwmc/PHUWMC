package com.phuwmc.core.minigames.buildbattle;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScoresTest {

    private static final UUID A = new UUID(0, 1), B = new UUID(0, 2), C = new UUID(0, 3);

    @Test
    void aScoreIsTheAverageAndSomeoneWhoDoesNotVoteCountsAsTheMiddle() {
        assertEquals(4.0, Scores.score(Map.of(A, 5, B, 3), List.of(A, B)), 1e-9);
        // B didn't vote: (5 + 2.5) / 2. Not voting can't pull the build down to 0.
        assertEquals(3.75, Scores.score(Map.of(A, 5), List.of(A, B)), 1e-9);
        // A rating from someone who has left since isn't counted; nobody to vote = the middle.
        assertEquals(1.0, Scores.score(Map.of(A, 1, C, 5), List.of(A)), 1e-9);
        assertEquals(Scores.MIDDLE, Scores.score(Map.of(), List.of()), 1e-9);
        // Out-of-range numbers are held to 0..5.
        assertEquals(5.0, Scores.score(Map.of(A, 99), List.of(A)), 1e-9);
    }

    @Test
    void theRankingIsBestFirstAndTiesKeepTheirOrder() {
        assertEquals(List.of(B, A, C), Scores.ranking(List.of(A, B, C), Map.of(A, 3.0, B, 4.5, C, 1.0)));
        assertEquals(List.of(A, B, C), Scores.ranking(List.of(A, B, C), Map.of(A, 3.0, B, 3.0, C, 3.0)));
    }

    @Test
    void theThemeWithTheMostVotesWins() {
        assertEquals(2, Scores.winningTheme(5, List.of(2, 2, 0)));
        assertEquals(0, Scores.winningTheme(5, List.of()));
        assertEquals(1, Scores.winningTheme(3, List.of(1, 2, 1, 7, -1)));
    }

    @Test
    void aPlotIsASquareAroundItsMiddleFromTheFloorUp() {
        // 9 wide around x 310, z 0; floor at 64; 10 high.
        assertTrue(Scores.inPlot(310, 64, 0, 9, 10, 306, 64, -4));
        assertTrue(Scores.inPlot(310, 64, 0, 9, 10, 314, 73, 4));
        assertFalse(Scores.inPlot(310, 64, 0, 9, 10, 315, 64, 0), "one past the edge");
        assertFalse(Scores.inPlot(310, 64, 0, 9, 10, 310, 63, 0), "the floor itself can't be broken");
        assertFalse(Scores.inPlot(310, 64, 0, 9, 10, 310, 74, 0), "above the build height");
    }
}
