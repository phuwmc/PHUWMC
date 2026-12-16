package com.phuwmc.core.minigames.territory;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FloorTest {

    /** A 20 x 20 white floor. */
    private static Floor floor() {
        Floor f = new Floor(20, 20, 4);
        for (int x = 0; x < 20; x++) {
            for (int z = 0; z < 20; z++) {
                f.setWhite(x, z);
            }
        }
        return f;
    }

    private static void line(Floor f, int x0, int z0, int x1, int z1, int p) {
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                f.paint(x, z, p);
            }
        }
    }

    @Test
    void onlyWhiteIsPaintedAndEachBlockCountsOnce() {
        Floor f = floor();
        assertTrue(f.paint(3, 3, 0));
        assertFalse(f.paint(3, 3, 0), "the same block twice");
        assertFalse(f.paint(3, 3, 1), "someone else's colour stays theirs");
        assertEquals(1, f.count(0));
        assertEquals(0, f.count(1));
    }

    @Test
    void aRingRoundAPlayersTerritoryLocksThemInAndTheRingGetsTheBlocks() {
        Floor f = floor();
        line(f, 8, 8, 10, 10, 0);                   // player 0's patch
        line(f, 6, 6, 12, 6, 1);                    // player 1's ring
        line(f, 6, 12, 12, 12, 1);
        line(f, 6, 7, 6, 11, 1);
        line(f, 12, 7, 12, 11, 1);
        List<Floor.Lock> locks = f.lockedIn(Set.of(0, 1), 10);
        assertEquals(1, locks.size());
        assertEquals(0, locks.get(0).victim());
        assertEquals(1, locks.get(0).by());
        int before = f.count(1);
        f.apply(locks.get(0));
        assertEquals(0, f.count(0));
        assertEquals(before + 25, f.count(1), "the 5 x 5 inside the ring: 9 of player 0's and 16 white");
    }

    @Test
    void aRingWithAGapLocksNobodyIn() {
        Floor f = floor();
        line(f, 8, 8, 10, 10, 0);
        line(f, 6, 6, 12, 6, 1);
        line(f, 6, 12, 12, 12, 1);
        line(f, 6, 7, 6, 11, 1);
        line(f, 12, 7, 12, 9, 1);                   // a gap at (12, 10..11)
        assertTrue(f.lockedIn(Set.of(0, 1), 10).isEmpty());
    }

    @Test
    void theWallsAndTwoColoursTogetherLockACornerIn() {
        Floor f = floor();
        line(f, 0, 0, 2, 2, 0);                     // player 0 in the corner
        line(f, 0, 4, 4, 4, 1);                     // player 1 below it
        line(f, 4, 0, 4, 3, 2);                     // player 2 beside it
        List<Floor.Lock> locks = f.lockedIn(Set.of(0, 1, 2), 10);
        assertEquals(1, locks.size());
        assertEquals(0, locks.get(0).victim());
    }

    @Test
    void withHardlyAnyWhiteLeftNobodyMoreIsLockedIn() {
        Floor f = floor();
        line(f, 0, 0, 2, 2, 0);
        line(f, 0, 4, 4, 4, 1);
        line(f, 4, 0, 4, 3, 2);
        line(f, 5, 0, 19, 19, 3);                   // nearly everything else painted
        line(f, 0, 5, 4, 19, 3);
        assertTrue(f.lockedIn(Set.of(0, 1, 2), 10).isEmpty());
    }
}
