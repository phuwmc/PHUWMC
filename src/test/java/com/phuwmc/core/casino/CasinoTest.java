package com.phuwmc.core.casino;

import com.phuwmc.core.core.Cfg;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CasinoTest {

    private static final SlotSpin.Timing TIMING = new SlotSpin.Timing(40, 18, 1, 7);

    private static CasinoSettings shipped(List<String> warnings) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File("src/main/resources/casino.yml"));
        return CasinoSettings.from(new Cfg("casino.yml", y, y, warnings::add), m -> true);
    }

    @Test
    void theShippedFileHasTheThreeBets() {
        List<String> warnings = new ArrayList<>();
        CasinoSettings s = shipped(warnings);
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertEquals(List.of(100L, 500L, 1000L), s.bets().stream().map(CasinoSettings.Bet::amount).toList());
        assertEquals(0.45, s.winChance(), 1e-9);
        assertEquals(6, s.symbols().size());
        assertEquals(Material.GOLD_BLOCK, s.bet("large").item());
        assertEquals(40, s.timing().firstStop());
        assertTrue(s.announce());
    }

    @Test
    void winsAreThreeOfTheSameAndLossesNever() {
        Random r = new Random(7);
        for (int i = 0; i < 2000; i++) {
            SlotSpin w = SlotSpin.plan(true, 6, TIMING, r);
            assertTrue(w.result[0] == w.result[1] && w.result[1] == w.result[2]);
            SlotSpin l = SlotSpin.plan(false, 6, TIMING, r);
            assertFalse(l.result[0] == l.result[1] && l.result[1] == l.result[2], "a loss never shows three of the same");
        }
    }

    @Test
    void theReelsStopOnThePlannedSymbols() {
        Random r = new Random(3);
        for (int i = 0; i < 500; i++) {
            SlotSpin s = SlotSpin.plan(r.nextBoolean(), 2 + r.nextInt(6), TIMING, r);
            int end = s.lastStop();
            for (int reel = 0; reel < SlotSpin.REELS; reel++) {
                assertTrue(s.stopped(reel, end));
                assertEquals(s.result[reel], s.plan_middle(reel, end), "reel " + reel + " stops with its symbol on the pay line");
                int[] w = s.window(reel, s.stepsDone(reel, end));
                assertNotEquals(w[1], w[0]);
                assertNotEquals(w[1], w[2]);
            }
            assertTrue(s.steps[0][s.steps[0].length - 1] < s.steps[1][s.steps[1].length - 1], "left reel stops first");
        }
    }

    @Test
    void theReelsSlowDown() {
        int[] t = SlotSpin.stepTicks(40, 1, 7);
        assertEquals(40, t[t.length - 1]);
        assertEquals(1, t[1] - t[0]);
        assertTrue(t[t.length - 1] - t[t.length - 2] >= 4, "the last steps are slow");
        for (int i = 1; i < t.length; i++) {
            assertTrue(t[i] > t[i - 1]);
        }
    }

    @Test
    void theWinChanceIsTheConfiguredOne() {
        Random r = new Random(11);
        int wins = 0, n = 20000;
        for (int i = 0; i < n; i++) {
            if (SlotSpin.plan(0.45, 6, TIMING, r).win) {
                wins++;
            }
        }
        assertEquals(0.45, wins / (double) n, 0.015);
        assertFalse(SlotSpin.plan(0.0, 6, TIMING, r).win);
        assertTrue(SlotSpin.plan(1.0, 6, TIMING, r).win);
    }

    @Test
    void theBetButtonsAreCentred() {
        assertArrayEquals(new int[]{11, 13, 15}, CasinoModule.layout(3));
        assertArrayEquals(new int[]{13}, CasinoModule.layout(1));
        assertArrayEquals(new int[]{10, 11, 12, 13, 14, 15, 16}, CasinoModule.layout(7));
        Set<Integer> slots = new HashSet<>();
        for (int[] reel : CasinoModule.REEL_SLOTS) {
            for (int slot : reel) {
                assertTrue(slots.add(slot));
            }
        }
    }
}
