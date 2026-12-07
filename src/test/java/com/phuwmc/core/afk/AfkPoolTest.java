package com.phuwmc.core.afk;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Database;
import com.phuwmc.core.economy.CoinLedger;
import com.phuwmc.core.levels.LevelCurve;
import com.phuwmc.core.levels.Progression;
import com.phuwmc.core.levels.XpLedger;
import com.phuwmc.core.playtime.PlaytimeStore;
import org.bukkit.GameMode;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static com.phuwmc.core.core.Durations.HOUR;

import static org.junit.jupiter.api.Assertions.*;

class AfkPoolTest {

    @TempDir
    Path dir;

    @Test
    void dailyCapIsEnforcedInTheDatabaseAndSurvivesRestarts() throws Exception {
        UUID p = UUID.randomUUID();
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve("a.db"));
        assertTrue(db.open());
        for (int i = 0; i < 3; i++) {
            assertTrue(db.transaction(c -> AfkPool.claimDaily(c, p, "2026-12-08", 3)).get());
        }
        assertFalse(db.transaction(c -> AfkPool.claimDaily(c, p, "2026-12-08", 3)).get());
        db.close();
        Database again = new Database(Logger.getAnonymousLogger(), dir.resolve("a.db"));
        assertTrue(again.open());
        assertFalse(again.transaction(c -> AfkPool.claimDaily(c, p, "2026-12-08", 3)).get(), "a restart doesn't reset the day");
        assertTrue(again.transaction(c -> AfkPool.claimDaily(c, p, "2026-12-09", 3)).get(), "a new day starts again");
        assertTrue(again.transaction(c -> AfkPool.claimDaily(c, UUID.randomUUID(), "2026-12-08", 3)).get(), "per player");
        assertTrue(again.transaction(c -> AfkPool.claimDaily(c, p, "2026-12-08", 0)).get(), "0 = no limit");
        assertEquals(5, again.transaction(c -> AfkPool.prune(c, Long.MAX_VALUE)).get());
        again.close();
    }

    @Test
    void areaBoxRadiusAndSaving() throws Exception {
        PoolArea a = PoolArea.none().withPoint("world", 10.5, 64, 10.5, 90, 0);
        assertTrue(a.contains("world", 14, 64, 14, 4));
        assertFalse(a.contains("world", 16, 64, 10, 4));
        assertFalse(a.contains("world_nether", 10, 64, 10, 4));
        PoolArea box = a.withCorner(1, "world", 0, 60, 0).withCorner(2, "world", 20, 70, -5);
        assertTrue(box.hasBox());
        assertTrue(box.contains("world", 20.9, 70.5, -4.2, 4));
        assertFalse(box.contains("world", 21.1, 65, -1, 4));
        assertFalse(box.contains("world", 5, 71.0, -1, 4));
        Path f = dir.resolve("afk-pool.yml");
        Files.writeString(f, box.toYaml());
        YamlConfiguration y = new YamlConfiguration();
        y.load(f.toFile());
        PoolArea back = PoolArea.read(y);
        assertEquals("world", back.world());
        assertEquals(10.5, back.x());
        assertArrayEquals(new int[]{20, 70, -5}, back.corner2());
        assertFalse(back.withoutBox().hasBox());
        // A point in another world starts afresh (corners belong to the old world).
        assertFalse(box.withPoint("other", 0, 0, 0, 0, 0).hasBox());
    }

    @Test
    void boxAndRadiusIncludeTheirEdges() {
        // Radius is a box of (radius + 0.5) around the point, checked on each axis, edges included.
        PoolArea radius = PoolArea.none().withPoint("world", 10.5, 64, 10.5, 0, 0);
        assertTrue(radius.contains("world", 15.0, 64, 10.5, 4), "the +x face");
        assertTrue(radius.contains("world", 6.0, 68.5, 15.0, 4), "a corner of the radius box is inside");
        assertTrue(radius.contains("world", 10.5, 59.5, 10.5, 4), "the -y face");
        assertFalse(radius.contains("world", 15.01, 64, 10.5, 4), "just past +x");
        assertFalse(radius.contains("world", 10.5, 68.51, 10.5, 4), "just past +y");
        assertFalse(radius.contains("world", 10.5, 64, 5.99, 4), "just past -z");

        // Box corners are inclusive block coordinates. floor() decides the block, and the
        // corners may be given in either order.
        PoolArea box = PoolArea.none().withPoint("world", 10, 65, -2, 0, 0)
                .withCorner(1, "world", 20, 70, -5).withCorner(2, "world", 0, 60, 0);
        assertTrue(box.contains("world", 0.0, 60.0, 0.0, 4));
        assertTrue(box.contains("world", 20.999, 70.999, -5.0, 4), "the high corner's block");
        assertFalse(box.contains("world", -0.01, 65, -1, 4), "floors to the block before the low corner");
        assertFalse(box.contains("world", 0, 59.999, 0, 4), "the block below the floor");
        assertFalse(box.contains("world", 21.0, 65, -1, 4), "the next block past +x");
        assertFalse(box.contains("world", 10, 65, -6.0, 4));
        // -5.0 is block -5 (inside). -5.001 floors to -6 (outside).
        assertTrue(box.contains("world", 10, 65, -5.0, 4));
        assertFalse(box.contains("world", 10, 65, -5.001, 4));

        PoolArea negative = PoolArea.none().withPoint("world", -5, 0, 0, 0, 0)
                .withCorner(1, "world", -2, 0, 0).withCorner(2, "world", -8, 1, 1);
        assertTrue(negative.contains("world", -2.0, 0, 0, 1), "block -2");
        assertTrue(negative.contains("world", -1.01, 0, 0, 1), "-1.01 still floors to block -2");
        assertFalse(negative.contains("world", -1.0, 0, 0, 1), "block -1 is outside");
        assertTrue(negative.contains("world", -8.0, 1.999, 1.999, 1));
        assertFalse(negative.contains("world", -8.001, 0, 0, 1), "floors to block -9");
        assertFalse(negative.contains("world_nether", 10, 64, 10, 4));
    }

    @Test
    void poolSectionIsAddedOnceToAnOldAfkYml() throws Exception {
        String bundled = new String(getClass().getResourceAsStream("/afk.yml").readAllBytes());
        String old = bundled.substring(0, bundled.indexOf(AfkPoolUpgrade.MARKER)).replace("auto-afk-minutes: 5", "auto-afk-minutes: 9");
        String updated = AfkPoolUpgrade.withPoolSection(old, bundled);
        assertNotNull(updated);
        assertTrue(updated.contains("auto-afk-minutes: 9"), "the player's own values stay");
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(updated);
        assertEquals(600, y.getInt("pool.reward.interval-seconds"));
        assertEquals("replace", y.getString("pool.reward-mode"));
        assertEquals("auto", y.getString("pool.source"));
        assertNull(AfkPoolUpgrade.withPoolSection(updated, bundled), "only once");
        assertNull(AfkPoolUpgrade.withPoolSection("broken: [", bundled), "broken YAML is left alone");
    }

    @Test
    void creativeSpectatorFrozenAndDeadEarnNothing() {
        assertTrue(AfkPool.rewardsBlocked(true, false, true, GameMode.SURVIVAL, false), "dead");
        assertTrue(AfkPool.rewardsBlocked(false, false, true, GameMode.CREATIVE, false), "creative");
        assertTrue(AfkPool.rewardsBlocked(false, false, true, GameMode.SPECTATOR, false), "spectator");
        assertTrue(AfkPool.rewardsBlocked(false, false, true, GameMode.SURVIVAL, true), "frozen");
        assertTrue(AfkPool.rewardsBlocked(false, true, true, GameMode.SURVIVAL, false), "riding");
        assertTrue(AfkPool.rewardsBlocked(false, false, false, GameMode.SURVIVAL, false), "no permission");
        assertFalse(AfkPool.rewardsBlocked(false, false, true, GameMode.SURVIVAL, false));
        assertFalse(AfkPool.rewardsBlocked(false, false, true, GameMode.ADVENTURE, false));
    }

    @Test
    void rewardPaysTheConfiguredCoinsAndXpAndReplaceSkipsTheHourlyAfkReward() throws Exception {
        String bundled = new String(getClass().getResourceAsStream("/afk.yml").readAllBytes());
        YamlConfiguration defaults = new YamlConfiguration();
        defaults.loadFromString(bundled);
        AfkPool.Settings stack = AfkPool.Settings.from(new Cfg("afk.yml", defaults, defaults, w -> { }));
        assertEquals(1, stack.coins(), "afk.yml pool.reward.coins");
        assertEquals(5, stack.xp(), "afk.yml pool.reward.xp");
        assertEquals(AfkPool.Mode.REPLACE, stack.mode(), "the shipped default is replace");
        assertEquals(AfkPool.Source.AUTO, stack.source(), "the shipped pool.source is auto");

        YamlConfiguration custom = new YamlConfiguration();
        custom.loadFromString(bundled);
        custom.set("pool.reward.coins", 7);
        custom.set("pool.reward.xp", 11);
        custom.set("pool.reward-mode", "replace");
        AfkPool.Settings replace = AfkPool.Settings.from(new Cfg("afk.yml", custom, defaults, w -> { }));
        assertEquals(7, replace.coins());
        assertEquals(11, replace.xp());
        assertEquals(AfkPool.Mode.REPLACE, replace.mode());

        UUID p = UUID.randomUUID();
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve("pay.db"));
        assertTrue(db.open());
        LevelCurve curve = LevelCurve.defaults();
        Progression.Context ctx = new Progression.Context(true, 1_000_000L, true, curve, 100, 50, false, Map.of());
        Progression.Paid paid = db.transaction(c -> Progression.reward(c, p, stack.coins(), stack.xp(), "afk-pool", "AFK Pool", ctx)).get();
        assertEquals(1, paid.coins());
        assertEquals(5, paid.xp());
        assertEquals(1, db.query(c -> CoinLedger.balance(c, p)).get());
        assertEquals(5, db.query(c -> XpLedger.get(c, p).xp()).get());

        // PlaytimeModule.sample puts replace-mode pool time in its own bucket. save() passes that
        // bucket to PlaytimeStore as unrewarded AFK time, and does not pass it to XpLedger.
        PlaytimeStore.Rules rules = new PlaytimeStore.Rules(true, HOUR, 5, 1, 0.5, 1_000_000L);
        UUID stacking = UUID.randomUUID();
        UUID replacing = UUID.randomUUID();
        assertTrue(db.transaction(c -> PlaytimeStore.add(c, stacking, 0, 30 * HOUR / 60, 0, rules)).get().isEmpty());
        var stacked = db.query(c -> PlaytimeStore.totals(c, stacking)).get();
        assertEquals(30 * HOUR / 60, stacked.windowMs(), "stack: the half hour counts towards the AFK reward");
        assertTrue(db.transaction(c -> PlaytimeStore.add(c, replacing, 0, 0, 30 * HOUR / 60, rules)).get().isEmpty());
        var replaced = db.query(c -> PlaytimeStore.totals(c, replacing)).get();
        assertEquals(30 * HOUR / 60, replaced.totalMs(), "replace: it still counts as playtime");
        assertEquals(30 * HOUR / 60, replaced.afkMs());
        assertEquals(0, replaced.windowMs(), "replace: it does not count towards the hourly reward");
        var stackPay = db.transaction(c -> PlaytimeStore.add(c, stacking, 0, 30 * HOUR / 60, 0, rules)).get();
        assertEquals(1, stackPay.size());
        assertEquals(1, stackPay.get(0).amount(), "the AFK hourly amount, not the active one");
        assertTrue(db.transaction(c -> PlaytimeStore.add(c, replacing, 0, 0, 30 * HOUR / 60, rules)).get().isEmpty(),
                "a full hour in replace mode still pays no hourly reward");
        db.transaction(c -> XpLedger.addPlaytime(c, stacking, 0, 100, HOUR, 50, curve)).get();
        db.transaction(c -> XpLedger.addPlaytime(c, replacing, 0, 100, 0, 50, curve)).get();
        assertEquals(50, db.query(c -> XpLedger.get(c, stacking).xp()).get(), "stack: AFK XP for the hour");
        assertEquals(0, db.query(c -> XpLedger.get(c, replacing).xp()).get(), "replace: that hour is not AFK XP");
        db.close();
    }

    private static AfkPool.Settings settings(String yaml) throws Exception {
        String bundled = new String(AfkPoolTest.class.getResourceAsStream("/afk.yml").readAllBytes());
        YamlConfiguration defaults = new YamlConfiguration();
        defaults.loadFromString(bundled);
        YamlConfiguration user = new YamlConfiguration();
        user.loadFromString(yaml);
        return AfkPool.Settings.from(new Cfg("afk.yml", user, defaults, w -> warnings.add(w)));
    }

    private static final java.util.List<String> warnings = new java.util.ArrayList<>();

    @Test
    void rewardModeAndSourceAreReadAndBadValuesUseTheDefaults() throws Exception {
        warnings.clear();
        assertEquals(AfkPool.Mode.STACK, settings("pool:\n  reward-mode: stack\n").mode());
        assertEquals(AfkPool.Mode.REPLACE, settings("pool:\n  reward-mode: Replace\n").mode());
        assertEquals(AfkPool.Mode.REPLACE, settings("pool:\n  reward-mode: both\n").mode(), "unknown mode: the default");
        assertEquals(1, warnings.size());

        warnings.clear();
        assertEquals(AfkPool.Source.BOX, settings("pool:\n  source: box\n").source());
        assertEquals(AfkPool.Source.REGION, settings("pool:\n  source: Region\n").source());
        assertEquals(AfkPool.Source.FLAG, settings("pool:\n  source: flag\n").source());
        assertEquals(AfkPool.Source.AUTO, settings("pool:\n  source: everywhere\n").source(), "unknown source: auto");
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("pool.source"));
    }

    @Test
    void poolSourceChoosesWhichAreasCount() {
        // auto: the named region if one is set (and WorldGuard runs), otherwise the box; flagged regions always as well.
        assertEquals(new AfkPool.Areas(true, false, true), AfkPool.areasFor(AfkPool.Source.AUTO, false));
        assertEquals(new AfkPool.Areas(false, true, true), AfkPool.areasFor(AfkPool.Source.AUTO, true));
        // Explicit sources use exactly one kind.
        assertEquals(new AfkPool.Areas(true, false, false), AfkPool.areasFor(AfkPool.Source.BOX, true));
        assertEquals(new AfkPool.Areas(false, true, false), AfkPool.areasFor(AfkPool.Source.REGION, false));
        assertEquals(new AfkPool.Areas(false, false, true), AfkPool.areasFor(AfkPool.Source.FLAG, true));
    }

    @Test
    void replaceModeOnlyMovesAfkTimeInThePoolOutOfTheHourlyReward() {
        assertEquals(AfkPool.Bucket.POOL, AfkPool.bucket(true, true), "replace, AFK, in the pool");
        assertEquals(AfkPool.Bucket.AFK, AfkPool.bucket(false, true), "not replace or not in the pool: normal AFK time");
        assertEquals(AfkPool.Bucket.ACTIVE, AfkPool.bucket(true, false), "not AFK: active time, in the pool or not");
        assertEquals(AfkPool.Bucket.ACTIVE, AfkPool.bucket(false, false));
    }
}
