package com.phuwmc.core.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CalmTest {

    private static Calm.Settings bundled() throws Exception {
        try (var in = CalmTest.class.getResourceAsStream("/calm.yml")) {
            assertNotNull(in, "calm.yml is in the jar");
            YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            return new Calm.Settings(y.getBoolean("enabled"), Calm.globs(y.getStringList("hide")), Calm.globs(y.getStringList("actionbar")),
                    Calm.globs(y.getStringList("title")), Calm.globs(y.getStringList("explain-once")), y.getBoolean("quiet-in-games"), y.getBoolean("no-prefix-in-games"));
        }
    }

    @Test
    void aStarStandsForOnePartOfAKey() {
        assertTrue(Calm.glob("minigames.*.started").matcher("minigames.sumo.started").matches());
        assertFalse(Calm.glob("minigames.*.started").matcher("minigames.party.bets.started").matches(), "not across two parts");
        assertTrue(Calm.glob("minigames.*.out-*").matcher("minigames.pillars.out-void").matches());
        assertFalse(Calm.glob("minigames.*.out").matcher("minigames.pillars.out-void").matches());
        assertFalse(Calm.glob("minigames.countdown").matcher("minigames.countdown-started").matches());
    }

    @Test
    void theShippedFilePutsEachKindOfLineInItsPlace() throws Exception {
        Calm.Settings s = bundled();
        assertTrue(s.enabled());
        assertEquals(Calm.How.HIDE, s.how("minigames.countdown"));
        assertEquals(Calm.How.HIDE, s.how("minigames.sumo.starting"));
        assertEquals(Calm.How.HIDE, s.how("minigames.buildbattle.time-left"));
        assertEquals(Calm.How.TITLE, s.how("minigames.sumo.started"));
        assertEquals(Calm.How.TITLE, s.how("minigames.round.started"));
        assertEquals(Calm.How.TITLE, s.how("minigames.party.game"));
        assertEquals(Calm.How.TITLE, s.how("minigames.pillars.winner"));
        assertEquals(Calm.How.TITLE, s.how("minigames.murder.innocents-win"));
        assertEquals(Calm.How.ACTIONBAR, s.how("minigames.sumo.out-fell"));
        assertEquals(Calm.How.ACTIONBAR, s.how("minigames.turfwars.kill-coins"));
        assertEquals(Calm.How.ACTIONBAR, s.how("minigames.party.bet-placed"));
        // What a player reads back, or has to act on, stays in chat.
        for (String key : List.of("minigames.party.points", "minigames.party.results", "minigames.party.results-line", "minigames.party.results-you",
                "minigames.party.reward", "minigames.party.bet-won", "minigames.party.bet-self", "minigames.murder.you-murderer",
                "minigames.turfwars.your-team", "minigames.trivia.question", "minigames.you-left", "no-permission",
                "minigames.buildbattle.theme-vote", "minigames.buildbattle.rate", "minigames.party.starting")) {
            assertEquals(Calm.How.CHAT, s.how(key), key);
        }
        // The waiting lobby: who is here and the countdown are on the scoreboard.
        assertEquals(Calm.How.HIDE, s.how("minigames.joined"));
        assertEquals(Calm.How.HIDE, s.how("minigames.left"));
        assertTrue(s.noPrefixInGames());
        assertTrue(s.explainedOnce("minigames.sumo.started"));
        assertFalse(s.explainedOnce("minigames.buildbattle.build"), "the theme is new every time");
        assertTrue(s.quietInGames());
    }

    @Test
    void switchedOffEverythingIsChat() throws Exception {
        Calm.Settings on = bundled();
        Calm.Settings off = new Calm.Settings(false, on.hide(), on.actionbar(), on.title(), on.explainOnce(), true);
        assertEquals(Calm.How.CHAT, off.how("minigames.countdown"));
        assertEquals(Calm.How.CHAT, off.how("minigames.sumo.started"));
        assertFalse(off.explainedOnce("minigames.sumo.started"));
    }

    @Test
    void theFirstSentenceIsTheBigLine() {
        assertArrayEquals(new String[]{"FIGHT!", "Bare hands only. Push everyone else off the platform."},
                Calm.split("FIGHT! Bare hands only. Push everyone else off the platform."));
        assertArrayEquals(new String[]{"Game 1/5: Sumo", ""}, Calm.split("Game 1/5: Sumo"));
        assertArrayEquals(new String[]{"\u2605 Pia wins Sumo!", "(0 knock-outs, arena Ring)"}, Calm.split("\u2605 Pia wins Sumo! (0 knock-outs, arena Ring)"));
        assertArrayEquals(new String[]{"Time is up!", ""}, Calm.split(" Time is up! "));
        // Too long to read as a title: all of it is the small line.
        String longOne = "The game is over and nobody at all won this time around. Sorry.";
        assertArrayEquals(new String[]{"", longOne}, Calm.split(longOne));
    }
}
