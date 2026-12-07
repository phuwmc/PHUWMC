package com.phuwmc.core.afk;

import com.phuwmc.core.core.Database;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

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
    void poolSectionIsAddedOnceToAnOldAfkYml() throws Exception {
        String bundled = new String(getClass().getResourceAsStream("/afk.yml").readAllBytes());
        String old = bundled.substring(0, bundled.indexOf(AfkPoolUpgrade.MARKER)).replace("auto-afk-minutes: 5", "auto-afk-minutes: 9");
        String updated = AfkPoolUpgrade.withPoolSection(old, bundled);
        assertNotNull(updated);
        assertTrue(updated.contains("auto-afk-minutes: 9"), "the player's own values stay");
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(updated);
        assertEquals(600, y.getInt("pool.reward.interval-seconds"));
        assertEquals("stack", y.getString("pool.reward-mode"));
        assertNull(AfkPoolUpgrade.withPoolSection(updated, bundled), "only once");
        assertNull(AfkPoolUpgrade.withPoolSection("broken: [", bundled), "broken YAML is left alone");
    }
}
