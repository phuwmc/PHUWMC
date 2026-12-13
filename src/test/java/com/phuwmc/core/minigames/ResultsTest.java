package com.phuwmc.core.minigames;

import com.phuwmc.core.core.Database;
import com.phuwmc.core.economy.CoinLedger;
import com.phuwmc.core.levels.LevelCurve;
import com.phuwmc.core.levels.Progression;
import com.phuwmc.core.levels.XpLedger;
import com.phuwmc.core.minigames.framework.Results;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResultsTest {

    static final Progression.Context CTX = new Progression.Context(true, 1_000_000_000L, true,
            LevelCurve.defaults(), 0, 0, false, Map.of());
    static final Results.Rewards REWARDS = new Results.Rewards(5, 20, 3, 10, 25, 100, 30, 7);

    @TempDir
    Path dir;

    private Database open(String name) {
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve(name));
        assertTrue(db.open());
        return db;
    }

    private static Results.MatchResult match(long playedMs, UUID winner, Results.PlayerResult... players) {
        return new Results.MatchResult("pillars", "Sky", 1000, 1000 + playedMs, playedMs, winner, List.of(players));
    }

    @Test
    void aMatchPaysEachPartOnceAndKeepsStatistics() throws Exception {
        Database db = open("a.db");
        UUID win = UUID.randomUUID(), lose = UUID.randomUUID(), quitter = UUID.randomUUID();
        Results.MatchResult r = match(120_000, win,
                new Results.PlayerResult(win, "Win", true, 2, false, 120_000),
                new Results.PlayerResult(lose, "Lose", false, 0, false, 80_000),
                new Results.PlayerResult(quitter, "Quit", false, 1, true, 10_000));
        List<Results.Paid> paid = db.transaction(c -> Results.save(c, r, REWARDS, CTX)).get();
        assertEquals(5 + 2 * 3 + 25, db.query(c -> CoinLedger.balance(c, win)).get(), "play + 2 kills + win");
        assertEquals(5, db.query(c -> CoinLedger.balance(c, lose)).get(), "play only");
        assertEquals(3, db.query(c -> CoinLedger.balance(c, quitter)).get(), "left while alive: the kill, but no play reward");
        assertEquals(20 + 20 + 100, db.query(c -> XpLedger.get(c, win).xp()).get());
        assertEquals(3, paid.size());
        Results.Stats w = db.query(c -> Results.stats(c, win, "pillars")).get();
        assertEquals(new Results.Stats(1, 1, 0, 2, 0, 1, 1, 120_000, 0, 0, 0, 0, 2 * 3), w, "the last number: coins paid for kills");
        Results.Stats l = db.query(c -> Results.stats(c, lose, "pillars")).get();
        assertEquals(new Results.Stats(1, 0, 1, 0, 1, 0, 0, 80_000), l);
        // A second match: the winner loses this one, so the streak resets but the best streak stays.
        Results.MatchResult second = match(60_000, lose,
                new Results.PlayerResult(win, "Win", false, 0, false, 30_000),
                new Results.PlayerResult(lose, "Lose", true, 1, false, 60_000));
        db.transaction(c -> Results.save(c, second, REWARDS, CTX)).get();
        Results.Stats w2 = db.query(c -> Results.stats(c, win, "pillars")).get();
        assertEquals(new Results.Stats(2, 1, 1, 2, 1, 0, 1, 150_000, 0, 0, 0, 0, 2 * 3), w2);
        assertEquals(50, w2.winPercent());
        List<Results.Top> top = db.query(c -> Results.top(c, "pillars", "kills", 10)).get();
        assertEquals(3, top.size());
        assertEquals(2, top.get(0).value());
        assertEquals(0, db.query(c -> Results.top(c, "pillars", "winrate", 10)).get().size(), "win rate needs 5 games");
        assertEquals(new Results.Stats(0, 0, 0, 0, 0, 0, 0, 0), db.query(c -> Results.stats(c, UUID.randomUUID(), "pillars")).get());
        db.close();
    }

    /**
     * Capture the Wool: each capture is worth as much again of the capturing player's own match XP and
     * coins, and a perfect run (500) and the first bow kill (100) are coins on top. Only that player is paid.
     */
    @Test
    void captureBonusesPayTheCapturingPlayerAShareOfTheirRewardsAndFlatCoinsOnce() throws Exception {
        Database db = open("ctw.db");
        UUID hero = UUID.randomUUID(), mate = UUID.randomUUID(), foe = UUID.randomUUID();
        // Hero: won, 2 kills, captured all three (3 x 1.0), a perfect run and the first bow kill. Mate: won, nothing else.
        db.transaction(c -> Results.save(c, new Results.MatchResult("ctw", "Isles", 1000, 301_000, 300_000, hero, List.of(
                new Results.PlayerResult(hero, "Hero", true, 2, false, 300_000, 1, Double.NaN, 0, 0, 3.0, 3.0, 500 + 100),
                new Results.PlayerResult(mate, "Mate", true, 0, false, 300_000, 1, Double.NaN, 0, 0, 0, 0, 0),
                new Results.PlayerResult(foe, "Foe", false, 1, false, 300_000, 0, Double.NaN, 0, 0, 1.0, 1.0, 0))), REWARDS, CTX)).get();
        long coins = 5 + 2 * 3 + 25, xp = 20 + 2 * 10 + 100;
        assertEquals(coins + 3 * coins + 600, db.query(c -> CoinLedger.balance(c, hero)).get(), "match coins, three times that again, 500 and 100");
        assertEquals(xp + 3 * xp, db.query(c -> XpLedger.get(c, hero).xp()).get(), "match XP and three times that again");
        assertEquals(5 + 25, db.query(c -> CoinLedger.balance(c, mate)).get(), "a team mate gets no capture bonus");
        assertEquals(20 + 100, db.query(c -> XpLedger.get(c, mate).xp()).get());
        // One capture on the losing side: as much again of what that player was paid (play + 1 kill).
        assertEquals(2 * (5 + 3), db.query(c -> CoinLedger.balance(c, foe)).get());
        assertEquals(2 * (20 + 10), db.query(c -> XpLedger.get(c, foe).xp()).get());
        // A match too short to count pays no bonus either.
        UUID quick = UUID.randomUUID(), q2 = UUID.randomUUID();
        db.transaction(c -> Results.save(c, new Results.MatchResult("ctw", "Isles", 1000, 6_000, 5_000, quick, List.of(
                new Results.PlayerResult(quick, "Quick", true, 0, false, 5_000, 1, Double.NaN, 0, 0, 3.0, 3.0, 600),
                new Results.PlayerResult(q2, "Q2", false, 0, false, 5_000, 0, Double.NaN, 0, 0, 0, 0, 0))), REWARDS, CTX)).get();
        assertEquals(0, db.query(c -> CoinLedger.balance(c, quick)).get());
    }

    @Test
    void aKillstreakPaysAShareOfTheMatchXpOnceAndTheBowAndStreakRecordsAreKept() throws Exception {
        Database db = open("streak.db");
        UUID ace = UUID.randomUUID(), other = UUID.randomUUID();
        // Ace: 5 kills in a row (the bonus, a quarter more XP), a 42.3-block hit. Other: 2 kills, no bonus.
        db.transaction(c -> Results.save(c, new Results.MatchResult("turfwars", "Turf", 1000, 121_000, 120_000, ace, List.of(
                new Results.PlayerResult(ace, "Ace", true, 5, false, 120_000, 1, Double.NaN, 5, 42.3, 0.25),
                new Results.PlayerResult(other, "Other", false, 2, false, 120_000, 2, Double.NaN, 2, 0, 0))), REWARDS, CTX)).get();
        long base = 20 + 5 * 10 + 100;
        assertEquals(base + Math.round(base * 0.25), db.query(c -> XpLedger.get(c, ace).xp()).get(), "play + 5 kills + win, and a quarter more");
        assertEquals(5 + 5 * 3 + 25, db.query(c -> CoinLedger.balance(c, ace)).get(), "the bonus is XP only");
        assertEquals(20 + 2 * 10, db.query(c -> XpLedger.get(c, other).xp()).get(), "no streak, no bonus");
        Results.Stats a = db.query(c -> Results.stats(c, ace, "turfwars")).get();
        assertEquals(5, a.bestKillstreak());
        assertEquals(42.3, a.longestHit(), 0.001);
        assertEquals(5 * 3, a.killCoins());
        // A second match with a shorter hit and streak: the records stay, the kill coins add up.
        db.transaction(c -> Results.save(c, new Results.MatchResult("turfwars", "Turf", 200_000, 321_000, 120_000, other, List.of(
                new Results.PlayerResult(ace, "Ace", false, 1, false, 120_000, 2, Double.NaN, 1, 10.0, 0),
                new Results.PlayerResult(other, "Other", true, 3, false, 120_000, 1, Double.NaN, 3, 55.6, 0))), REWARDS, CTX)).get();
        Results.Stats a2 = db.query(c -> Results.stats(c, ace, "turfwars")).get();
        assertEquals(5, a2.bestKillstreak());
        assertEquals(42.3, a2.longestHit(), 0.001);
        assertEquals(6 * 3, a2.killCoins());
        List<Results.Top> hits = db.query(c -> Results.top(c, "turfwars", "longest-hit", 10)).get();
        assertEquals(List.of(new Results.Top("" + other, 56), new Results.Top("" + ace, 42)), hits, "whole blocks, longest first");
        List<Results.Top> streaks = db.query(c -> Results.top(c, "turfwars", "killstreak", 10)).get();
        assertEquals(5, streaks.get(0).value());
        assertEquals(3, streaks.get(1).value());
        // Someone who never hit anyone with a bow isn't on that list.
        UUID melee = UUID.randomUUID();
        db.transaction(c -> Results.save(c, new Results.MatchResult("turfwars", "Turf", 400_000, 521_000, 120_000, melee, List.of(
                new Results.PlayerResult(melee, "Melee", true, 0, false, 120_000),
                new Results.PlayerResult(other, "Other", false, 0, false, 120_000))), REWARDS, CTX)).get();
        assertEquals(2, db.query(c -> Results.top(c, "turfwars", "longest-hit", 10)).get().size());
        assertEquals(2, db.query(c -> Results.top(c, "turfwars", "killstreak", 10)).get().size());
        db.close();
    }

    @Test
    void aMatchThatDoesNotCountPaysNoKillstreakBonus() throws Exception {
        Database db = open("streak-short.db");
        UUID ace = UUID.randomUUID(), other = UUID.randomUUID();
        // Too short to count: nothing is paid, so there is nothing to take a share of.
        db.transaction(c -> Results.save(c, new Results.MatchResult("turfwars", "Turf", 1000, 6_000, 5_000, ace, List.of(
                new Results.PlayerResult(ace, "Ace", true, 5, false, 5_000, 1, Double.NaN, 5, 30, 0.25),
                new Results.PlayerResult(other, "Other", false, 0, false, 5_000))), REWARDS, CTX)).get();
        assertEquals(0, db.query(c -> XpLedger.get(c, ace).xp()).get());
        assertEquals(0, db.query(c -> CoinLedger.balance(c, ace)).get());
        // The records are still kept (as the games played are).
        assertEquals(5, db.query(c -> Results.stats(c, ace, "turfwars")).get().bestKillstreak());
        db.close();
    }

    @Test
    void shortOrSoloMatchesPayNothingButStillCount() throws Exception {
        Database db = open("b.db");
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        // Too short (joined and left at once).
        db.transaction(c -> Results.save(c, match(5_000, a,
                new Results.PlayerResult(a, "A", true, 1, false, 5_000),
                new Results.PlayerResult(b, "B", false, 0, true, 2_000)), REWARDS, CTX)).get();
        // Alone.
        db.transaction(c -> Results.save(c, match(300_000, a, new Results.PlayerResult(a, "A", true, 0, false, 300_000)), REWARDS, CTX)).get();
        assertEquals(0, db.query(c -> CoinLedger.balance(c, a)).get(), "no farming by joining and leaving, or by playing alone");
        assertEquals(0, db.query(c -> CoinLedger.balance(c, b)).get());
        assertEquals(2, db.query(c -> Results.stats(c, a, "pillars")).get().played());
        // Kills beyond the cap aren't paid.
        UUID k = UUID.randomUUID();
        db.transaction(c -> Results.save(c, match(60_000, null,
                new Results.PlayerResult(k, "K", false, 50, false, 60_000),
                new Results.PlayerResult(b, "B", false, 0, false, 60_000)), REWARDS, CTX)).get();
        assertEquals(5 + 7 * 3, db.query(c -> CoinLedger.balance(c, k)).get());
        db.close();
    }

    @Test
    void secondAndThirdPlacePayAndTheTopThreeAndBestScoreAreKept() throws Exception {
        Database db = open("c.db");
        Results.Rewards rewards = new Results.Rewards(5, 20, 0, 0, 25, 100, 30, 0, 15, 60, 10, 40);
        UUID first = UUID.randomUUID(), second = UUID.randomUUID(), third = UUID.randomUUID(), fourth = UUID.randomUUID(), gone = UUID.randomUUID();
        db.transaction(c -> Results.save(c, new Results.MatchResult("buildbattle", "Plots", 1000, 121_000, 120_000, first, List.of(
                new Results.PlayerResult(first, "First", true, 0, false, 120_000, 1, 4.5),
                new Results.PlayerResult(second, "Second", false, 0, false, 120_000, 2, 3.0),
                new Results.PlayerResult(third, "Third", false, 0, false, 120_000, 3, 2.5),
                new Results.PlayerResult(fourth, "Fourth", false, 0, false, 120_000, 4, 1.0),
                new Results.PlayerResult(gone, "Gone", false, 0, true, 60_000, 0, Double.NaN))), rewards, CTX)).get();
        assertEquals(5 + 25, db.query(c -> CoinLedger.balance(c, first)).get(), "play + win, no second-place pay on top");
        assertEquals(5 + 15, db.query(c -> CoinLedger.balance(c, second)).get(), "play + second");
        assertEquals(5 + 10, db.query(c -> CoinLedger.balance(c, third)).get(), "play + third");
        assertEquals(5, db.query(c -> CoinLedger.balance(c, fourth)).get());
        assertEquals(0, db.query(c -> CoinLedger.balance(c, gone)).get());
        Results.Stats s1 = db.query(c -> Results.stats(c, first, "buildbattle")).get();
        assertEquals(1, s1.top3());
        assertEquals(4.5, s1.bestScore(), 1e-9);
        assertEquals(1, db.query(c -> Results.stats(c, third, "buildbattle")).get().top3());
        assertEquals(0, db.query(c -> Results.stats(c, fourth, "buildbattle")).get().top3());
        // A worse score later doesn't lower the best one; a two-player match is no top-three finish and pays no second place.
        db.transaction(c -> Results.save(c, new Results.MatchResult("buildbattle", "Plots", 200_000, 320_000, 120_000, second, List.of(
                new Results.PlayerResult(second, "Second", true, 0, false, 120_000, 1, 4.0),
                new Results.PlayerResult(first, "First", false, 0, false, 120_000, 2, 2.0))), rewards, CTX)).get();
        Results.Stats again = db.query(c -> Results.stats(c, first, "buildbattle")).get();
        assertEquals(1, again.top3());
        assertEquals(5 + 25 + 5, db.query(c -> CoinLedger.balance(c, first)).get(), "only the play reward for coming second of two");
        assertEquals(4.5, again.bestScore(), 1e-9);
        db.close();
    }
}
