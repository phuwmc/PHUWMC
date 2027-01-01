package com.phuwmc.core.levels;

import com.phuwmc.core.core.Database;
import com.phuwmc.core.core.RewardFlags;
import com.phuwmc.core.economy.CoinLedger;
import com.phuwmc.core.playtime.PlaytimeStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

import static com.phuwmc.core.core.Durations.HOUR;
import static com.phuwmc.core.core.Durations.MINUTE;
import static org.junit.jupiter.api.Assertions.*;

class ProgressionTest {

    @TempDir
    Path dir;

    static final LevelCurve CURVE = LevelCurve.defaults();
    static final Map<Integer, Progression.Milestone> MILESTONES = Map.of(
            5, new Progression.Milestone(5, 25, 0, List.of(), List.of(), List.of()),
            10, new Progression.Milestone(10, 50, 0, List.of("x.y"), List.of(), List.of()));
    static final Progression.Context CTX = new Progression.Context(true, 1_000_000_000L, true, CURVE, 100, 0, true, MILESTONES);

    Database open(String name) {
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve(name));
        assertTrue(db.open());
        return db;
    }

    @Test
    void curveMatchesTheAgreedPace() {
        // Hours of active play at 100 XP an hour, from the plan: 5 h for 10, 31 for 50, 75 for 100, 281 for 250, 875 for 500.
        assertEquals(0, CURVE.totalFor(1));
        assertEquals(50, CURVE.totalFor(2));
        assertEquals(475, CURVE.totalFor(10));
        assertEquals(3075, CURVE.totalFor(50));
        assertEquals(7450, CURVE.totalFor(100));
        assertEquals(28075, CURVE.totalFor(250));
        assertEquals(87450, CURVE.totalFor(500));
        assertEquals(500, CURVE.maxLevel());
        assertEquals(1, CURVE.levelFor(0));
        assertEquals(1, CURVE.levelFor(49));
        assertEquals(2, CURVE.levelFor(50));
        assertEquals(499, CURVE.levelFor(87449));
        assertEquals(500, CURVE.levelFor(Long.MAX_VALUE));
        for (int l = 3; l <= 500; l++) {
            assertTrue(CURVE.costOf(l) >= CURVE.costOf(l - 1), "no level costs less than the last: " + l);
        }
        LevelCurve.Progress p = CURVE.progress(CURVE.totalFor(10) + 10);
        assertEquals(10, p.level());
        assertEquals(10, p.intoLevel());
        assertEquals(CURVE.costOf(11), p.needed());
        assertEquals(1.0, CURVE.progress(CURVE.totalFor(500)).fraction());
        LevelCurve custom = new LevelCurve(5, 100, 0, 1, 1, Map.of(3, 1000L));
        assertEquals(100, custom.costOf(2));
        assertEquals(1000, custom.costOf(3));
    }

    @Test
    void rankMultipliersBoostEarningsButNotGifts() throws Exception {
        UUID patron = UUID.randomUUID(), guest = UUID.randomUUID();
        Progression.Boost boost = new Progression.Boost() {
            public double coins(UUID id) {
                return id.equals(patron) ? 2.5 : 1.0;
            }

            public double xp(UUID id) {
                return id.equals(patron) ? 2.5 : 1.0;
            }
        };
        Progression.Context ctx = new Progression.Context(true, 1_000_000_000L, true, CURVE, 100, 0, false, Map.of(), boost);
        Database db = open("boost.db");
        Progression.Paid p = db.transaction(c -> Progression.earn(c, patron, 10, 8, "minigame", "test", ctx)).get();
        assertEquals(25, p.coins(), "a Patron earns 2.5x coins");
        assertEquals(20, p.xp(), "a Patron earns 2.5x XP");
        Progression.Paid g = db.transaction(c -> Progression.earn(c, guest, 10, 8, "minigame", "test", ctx)).get();
        assertEquals(10, g.coins());
        assertEquals(8, g.xp());
        Progression.Paid gift = db.transaction(c -> Progression.reward(c, patron, 10, 8, "first-join", "gift", ctx)).get();
        assertEquals(10, gift.coins(), "gifts are not multiplied");
        assertEquals(3, Progression.boosted(1, 2.5), "rounded");
        assertEquals(0, Progression.boosted(5, 0));
        assertEquals(1, new Progression.Context(true, 1, true, CURVE, 1, 0, false, Map.of()).boost().coins(patron));
        db.close();
    }

    @Test
    void playtimeXpCarriesPartialHoursAndIgnoresAfk() throws Exception {
        UUID p = UUID.randomUUID();
        Database db = open("a.db");
        // 59 one-minute saves of active play: 98 XP (1.666.. per minute, remainder carried).
        for (int i = 0; i < 59; i++) {
            db.transaction(c -> XpLedger.addPlaytime(c, p, MINUTE, 100, 30 * MINUTE, 0, CURVE)).get();
        }
        db.transaction(c -> XpLedger.addPlaytime(c, p, MINUTE, 100, CURVE)).get();
        assertEquals(100, db.query(c -> XpLedger.get(c, p).xp()).get(), "one active hour = 100 XP; AFK gives none");
        db.close();
    }

    @Test
    void backfillCountsEarlierActivePlaytimeOnce() throws Exception {
        UUID p = UUID.randomUUID();
        Database db = open("b.db");
        PlaytimeStore.Rules off = new PlaytimeStore.Rules(false, HOUR, 0, 0, 0.5, 1_000_000L);
        // 30 hours played before levels existed, 3 of them AFK.
        db.transaction(c -> PlaytimeStore.add(c, p, 27 * HOUR, 3 * HOUR, off)).get();
        XpLedger.Change first = db.transaction(c -> XpLedger.backfill(c, p, 100, CURVE)).get();
        assertEquals(2700, first.xpAfter());
        assertEquals(45, first.levelAfter());
        assertNull(db.transaction(c -> XpLedger.backfill(c, p, 100, CURVE)).get(), "never twice");
        // A player with no history who already earned playtime XP is never backfilled later.
        UUID q = UUID.randomUUID();
        db.transaction(c -> XpLedger.addPlaytime(c, q, HOUR, 100, CURVE)).get();
        db.transaction(c -> PlaytimeStore.add(c, q, HOUR, 0, off)).get();
        assertNull(db.transaction(c -> XpLedger.backfill(c, q, 100, CURVE)).get());
        assertEquals(100, db.query(c -> XpLedger.get(c, q).xp()).get());
        db.close();
    }

    @Test
    void milestonesPayOnceEvenAfterAReset() throws Exception {
        UUID p = UUID.randomUUID();
        Database db = open("c.db");
        // Jump straight past levels 5 and 10.
        Progression.Outcome o = db.transaction(c -> Progression.xp(c, p, CURVE.totalFor(11), "admin", null, CTX)).get();
        assertEquals(11, o.change().levelAfter());
        assertEquals(List.of(5, 10), o.milestones().stream().map(Progression.Milestone::level).toList());
        assertEquals(75, db.query(c -> CoinLedger.balance(c, p)).get());
        // Reset to 0 and level again: no second payment.
        db.transaction(c -> XpLedger.set(c, p, 0, "reset", CURVE)).get();
        Progression.Outcome again = db.transaction(c -> Progression.xp(c, p, CURVE.totalFor(11), "admin", null, CTX)).get();
        assertTrue(again.milestones().isEmpty());
        assertEquals(75, db.query(c -> CoinLedger.balance(c, p)).get());
        db.close();
    }

    @Test
    void levelsJumpedPastWhenTheCurveChangesArePaidOnce() throws Exception {
        UUID p = UUID.randomUUID(), q = UUID.randomUUID();
        Database db = open("jump.db");
        LevelCurve before = new LevelCurve(50, 100, 16, 1.5, 5, Map.of());
        Progression.Context old = new Progression.Context(true, 1_000_000_000L, true, before, 100, 0, false, MILESTONES);
        // Level 5 on the old curve, with its reward: 690 XP.
        db.transaction(c -> Progression.xp(c, p, before.totalFor(5), "admin", null, old)).get();
        assertEquals(25, db.query(c -> CoinLedger.balance(c, p)).get());
        // The new curve: the stored level follows, no XP is lost, and the level 10 reward comes once.
        assertEquals(1, db.transaction(c -> XpLedger.recalculate(c, CURVE)).get());
        assertEquals(before.totalFor(5), db.query(c -> XpLedger.get(c, p).xp()).get());
        assertTrue(db.query(c -> XpLedger.get(c, p).level()).get() > 10);
        assertEquals(0, db.transaction(c -> XpLedger.recalculate(c, CURVE)).get(), "nothing left to change");
        Progression.Outcome missed = db.transaction(c -> Progression.missed(c, p, CTX)).get();
        assertEquals(List.of(10), missed.milestones().stream().map(Progression.Milestone::level).toList());
        assertEquals(50, missed.milestoneCoins());
        assertEquals(75, db.query(c -> CoinLedger.balance(c, p)).get());
        assertTrue(db.transaction(c -> Progression.missed(c, p, CTX)).get().milestones().isEmpty(), "never twice");
        assertTrue(db.transaction(c -> Progression.missed(c, q, CTX)).get().milestones().isEmpty(), "a new player missed nothing");
        db.close();
    }

    @Test
    void theTitleComesEveryFiftyLevelsAndAtTheTop() {
        assertFalse(LevelsModule.big(48, 49, 50, 500));
        assertTrue(LevelsModule.big(49, 50, 50, 500));
        assertTrue(LevelsModule.big(48, 53, 50, 500), "jumping past it counts");
        assertFalse(LevelsModule.big(50, 51, 50, 500));
        assertTrue(LevelsModule.big(479, 480, 50, 480), "the highest level");
        assertTrue(LevelsModule.big(3, 4, 1, 500), "1: every level");
        assertFalse(LevelsModule.big(49, 50, 0, 500), "0: never");
        assertFalse(LevelsModule.big(50, 50, 50, 500));
    }

    @Test
    void theShippedFilesGoTo500() {
        var levels = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(new java.io.File("src/main/resources/levels.yml"));
        LevelCurve shipped = new LevelCurve(levels.getInt("max-level"), levels.getDouble("curve.base"), levels.getDouble("curve.factor"), levels.getDouble("curve.exponent"),
                levels.getInt("curve.round-to"), Map.of());
        for (int l : new int[]{2, 10, 250, 500}) {
            assertEquals(CURVE.totalFor(l), shipped.totalFor(l));
        }
        var rewards = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(new java.io.File("src/main/resources/level-rewards.yml"));
        assertEquals(List.of(25, 50, 75, 100, 150, 200, 300, 500, 600, 800, 1000, 1500, 1600, 1800, 2000, 2400, 5000),
                rewards.getConfigurationSection("rewards").getKeys(false).stream().map(k -> rewards.getInt("rewards." + k + ".coins")).toList());
        // Every level has a colour for who has no resource pack.
        for (int l = 1; l <= 500; l++) {
            int level = l;
            assertEquals(1, levels.getConfigurationSection("tiers").getKeys(false).stream().filter(k -> {
                String[] r = k.split("-");
                return level >= Integer.parseInt(r[0]) && level <= Integer.parseInt(r[r.length - 1]);
            }).count(), "level " + l);
        }
    }

    @Test
    void milestoneXpCanReachTheNextMilestone() throws Exception {
        Map<Integer, Progression.Milestone> chain = Map.of(
                2, new Progression.Milestone(2, 0, CURVE.totalFor(5), List.of(), List.of(), List.of()),
                5, new Progression.Milestone(5, 7, 0, List.of(), List.of(), List.of()));
        Progression.Context ctx = new Progression.Context(true, 1_000_000L, true, CURVE, 100, 0, true, chain);
        UUID p = UUID.randomUUID();
        Database db = open("d.db");
        Progression.Outcome o = db.transaction(c -> Progression.xp(c, p, CURVE.totalFor(2), "admin", null, ctx)).get();
        assertEquals(List.of(2, 5), o.milestones().stream().map(Progression.Milestone::level).toList());
        assertTrue(o.change().levelAfter() >= 5);
        assertEquals(1, o.change().levelBefore());
        assertEquals(7, o.milestoneCoins());
        db.close();
    }

    @Test
    void oneTimeRewardsCanNotBeClaimedTwiceConcurrently() throws Exception {
        UUID p = UUID.randomUUID();
        Database db = open("e.db");
        List<CompletableFuture<Progression.Paid>> clicks = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            clicks.add(db.transaction(c -> RewardFlags.claim(c, p, "verification")
                    ? Progression.reward(c, p, 25, 100, "verification", "accepted the rules", CTX)
                    : null));
        }
        int paid = 0;
        for (var f : clicks) {
            if (f.get() != null) {
                paid++;
            }
        }
        assertEquals(1, paid);
        assertEquals(25, db.query(c -> CoinLedger.balance(c, p)).get());
        assertEquals(100, db.query(c -> XpLedger.get(c, p).xp()).get());
        db.close();
    }

    @Test
    void rewardsWithoutEconomyOrLevelsPayNothingOfThatKind() throws Exception {
        UUID p = UUID.randomUUID();
        Database db = open("f.db");
        Progression.Context none = new Progression.Context(false, 0, false, CURVE, 0, 0, false, Map.of());
        Progression.Paid paid = db.transaction(c -> Progression.reward(c, p, 25, 100, "test", null, none)).get();
        assertEquals(0, paid.coins());
        assertEquals(0, paid.xp());
        assertEquals(0, db.query(c -> CoinLedger.balance(c, p)).get());
        db.close();
    }
}
