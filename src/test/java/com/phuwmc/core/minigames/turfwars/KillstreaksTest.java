package com.phuwmc.core.minigames.turfwars;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KillstreaksTest {

    private final UUID a = UUID.randomUUID(), b = UUID.randomUUID();

    @Test
    void theBonusUnlocksAtExactlyFiveKillsInARow() {
        Killstreaks s = new Killstreaks(5);
        for (int i = 1; i <= 4; i++) {
            assertFalse(s.kill(a), "kill " + i);
        }
        assertFalse(s.bonus(a));
        assertTrue(s.kill(a), "the fifth kill in a row");
        assertTrue(s.bonus(a));
        assertEquals(5, s.current(a));
        assertFalse(s.bonus(b), "only the player who did it");
    }

    @Test
    void dyingEndsTheStreakButNotTheBonus() {
        Killstreaks s = new Killstreaks(5);
        for (int i = 0; i < 5; i++) {
            s.kill(a);
        }
        s.death(a);
        assertEquals(0, s.current(a));
        assertEquals(5, s.best(a));
        assertTrue(s.bonus(a), "the bonus is kept for the rest of the match");
    }

    @Test
    void theBonusIsNeverUnlockedTwice() {
        Killstreaks s = new Killstreaks(5);
        int unlocked = 0;
        for (int i = 0; i < 12; i++) {
            unlocked += s.kill(a) ? 1 : 0; // 10 in a row is not a second bonus
        }
        s.death(a);
        for (int i = 0; i < 5; i++) {
            unlocked += s.kill(a) ? 1 : 0; // nor is a second streak of five
        }
        assertEquals(1, unlocked);
        assertEquals(12, s.best(a));
        assertEquals(5, s.current(a));
    }

    @Test
    void aDeathBeforeTheFifthKillStartsTheCountAgain() {
        Killstreaks s = new Killstreaks(5);
        for (int i = 0; i < 4; i++) {
            s.kill(a);
        }
        s.death(a);
        for (int i = 0; i < 4; i++) {
            assertFalse(s.kill(a), "four more is not five in a row");
        }
        assertFalse(s.bonus(a));
        assertTrue(s.kill(a));
        assertEquals(5, s.best(a));
    }

    @Test
    void killsByOthersAndDeathsOfOthersDoNotCount() {
        Killstreaks s = new Killstreaks(5);
        for (int i = 0; i < 4; i++) {
            s.kill(a);
        }
        s.kill(b);
        s.death(b);
        assertEquals(4, s.current(a));
        assertTrue(s.kill(a));
    }

    @Test
    void withTheStreakSetToZeroThereIsNoBonus() {
        Killstreaks s = new Killstreaks(0);
        for (int i = 0; i < 20; i++) {
            assertFalse(s.kill(a));
        }
        assertFalse(s.bonus(a));
        assertEquals(20, s.best(a), "the streak is still counted for the statistics");
    }

    @Test
    void distancesAreShownAsWholeBlocks() {
        assertEquals(42, Killstreaks.blocks(42.3));
        assertEquals(43, Killstreaks.blocks(42.5));
        assertEquals(1, Killstreaks.blocks(0.2), "point blank is still a block");
        assertEquals("0.25", Killstreaks.bonusText(0.25));
        assertEquals("0.5", Killstreaks.bonusText(0.5));
        assertEquals("1", Killstreaks.bonusText(1.0));
    }
}
