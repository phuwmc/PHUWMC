package com.phuwmc.core.minigames.turfwars;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TurfTest {

    @Test
    void theFloorStartsSplitDownTheMiddle() {
        Turf t = new Turf(Turf.Axis.X, 0, 39, true); // 40 lines
        assertEquals(40, t.count());
        assertEquals(20, t.red());
        assertEquals(20, t.blue());
        assertEquals(Turf.Team.RED, t.owner(19));
        assertEquals(Turf.Team.BLUE, t.owner(20));
        Turf odd = new Turf(Turf.Axis.X, 0, 40, true);
        assertNull(odd.owner(20), "an odd floor has a neutral middle line");
        assertEquals(Turf.Team.RED, odd.owner(19));
        assertEquals(Turf.Team.BLUE, odd.owner(21));
    }

    @Test
    void linesAreCountedFromRedsEndWhicheverWayTheArenaFaces() {
        Turf low = Turf.of(10, 0, 49, 9, 5, 4, 55, 4); // red spawn west of blue: along X, red at x=10
        assertEquals(Turf.Axis.X, low.axis());
        assertEquals(0, low.line(10));
        assertEquals(39, low.line(49));
        assertEquals(-1, low.line(9), "behind Red's end");
        assertEquals(Turf.Team.RED, low.owner(low.line(9)));
        assertEquals(-1, low.homeward(Turf.Team.RED));
        Turf high = Turf.of(0, 100, 9, 139, 4, 150, 4, 90); // red spawn south (high z): along Z, red at z=139
        assertEquals(Turf.Axis.Z, high.axis());
        assertEquals(0, high.line(139));
        assertEquals(39, high.line(100));
        assertEquals(139, high.coordinate(0));
        assertEquals(1, high.homeward(Turf.Team.RED), "red goes home towards higher z");
        assertEquals(Turf.Team.BLUE, high.owner(high.line(90)), "behind Blue's end counts as Blue's");
    }

    @Test
    void theSharesOfTheFloorAreWholePercentagesThatAddUpTo100() {
        Turf t = new Turf(Turf.Axis.X, 0, 39, true); // 40 lines
        assertEquals(50, t.percent(Turf.Team.RED));
        assertEquals(50, t.percent(Turf.Team.BLUE));
        t.take(Turf.Team.RED, 3); // 23 to 17: 57.5% and 42.5%
        assertEquals(58, t.percent(Turf.Team.RED));
        assertEquals(42, t.percent(Turf.Team.BLUE));
        for (int i = 0; i < 20; i++) {
            t.take(i % 3 == 0 ? Turf.Team.BLUE : Turf.Team.RED, 1 + i % 4);
            assertEquals(100, t.percent(Turf.Team.RED) + t.percent(Turf.Team.BLUE), "after take " + i);
            assertEquals(40, t.red() + t.blue());
        }
        t.take(Turf.Team.RED, 100);
        assertEquals(100, t.percent(Turf.Team.RED));
        assertEquals(0, t.percent(Turf.Team.BLUE));
        // An odd floor starts with a neutral middle line: 20 of 41 each, 49% and 49%.
        Turf odd = new Turf(Turf.Axis.X, 0, 40, true);
        assertEquals(49, odd.percent(Turf.Team.RED));
        assertEquals(49, odd.percent(Turf.Team.BLUE));
    }

    @Test
    void aKillTakesLinesFromTheMiddleAndTheGameEndsWhenATeamHasNone() {
        Turf t = new Turf(Turf.Axis.X, 0, 39, true);
        assertArrayEquals(new int[]{20, 21}, t.take(Turf.Team.RED, 2));
        assertEquals(22, t.red());
        assertEquals(18, t.blue());
        assertEquals(Turf.Team.RED, t.owner(21));
        assertArrayEquals(new int[]{19, 21}, t.take(Turf.Team.BLUE, 3));
        assertEquals(19, t.red());
        assertEquals(21, t.blue());
        t.take(Turf.Team.RED, 100);
        assertEquals(40, t.red());
        assertEquals(0, t.blue());
        assertTrue(t.wiped(Turf.Team.BLUE));
        assertNull(t.take(Turf.Team.RED, 1), "nothing left to take");
    }

    @Test
    void theNeutralLineGoesToWhoeverScoresFirst() {
        Turf t = new Turf(Turf.Axis.Z, 0, 40, false);
        assertArrayEquals(new int[]{20, 20}, t.take(Turf.Team.RED, 1));
        assertEquals(21, t.red());
        assertEquals(20, t.blue());
        assertArrayEquals(new int[]{20, 20}, t.take(Turf.Team.BLUE, 1));
        assertEquals(20, t.red());
        assertEquals(21, t.blue());
    }
}
