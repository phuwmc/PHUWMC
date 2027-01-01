package com.phuwmc.core.parkour;

import com.phuwmc.core.core.Database;
import com.phuwmc.core.levels.LevelCurve;
import com.phuwmc.core.levels.Progression;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParkourTest {

    private static final Progression.Context CTX = new Progression.Context(true, 1_000_000_000L, true, LevelCurve.defaults(), 0, 0, false, Map.of());

    @TempDir
    Path dir;

    @Test
    void timesAreCutToHundredths() {
        assertEquals("0:09.99", Course.time(9_999));
        assertEquals("1:12.34", Course.time(72_345));
        assertEquals("61:00.00", Course.time(3_660_000));
        assertEquals("-0.51", Course.difference(-510));
        assertEquals("+1.20", Course.difference(1_209));
    }

    @Test
    void aCourseIsKeptInOrderAndHalfOneIsNone() {
        Course c = new Course("world", List.of(new Course.Plate(1, 70, -3), new Course.Plate(5, 80, 0), new Course.Plate(9, 75, 4)));
        YamlConfiguration y = new YamlConfiguration();
        c.write(y);
        assertEquals(c, Course.read(y));
        assertEquals(List.of("Start", "Checkpoint 1", "Finish"), List.of(c.name(0), c.name(1), c.name(2)));
        // Fallen: five below the lower one of the two plates they are between.
        assertEquals(65, c.floor(1, 5));
        assertTrue(c.near("world", 9.5, 75, 20, 24) && !c.near("world", 9.5, 75, 40, 24) && !c.near("games", 9.5, 75, 4, 24), "beside the course, or gone from it");
        assertEquals(70, c.floor(2, 5));
        y.set("plates", List.of("1 70 -3", "5 eighty 0"));
        assertNull(Course.read(y));
        assertNull(Course.read(new YamlConfiguration()));
    }

    @Test
    void theFastestRunCountsAndTheFirstFinishPaysOnce() throws Exception {
        Database db = new Database(Logger.getLogger("test"), dir.resolve("p.db"));
        assertTrue(db.open());
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        ParkourStore.Finish one = run(db, a, "Ana", List.of(5_000L, 21_000L), 1);
        assertTrue(one.best() && one.record());
        assertEquals(50, one.first().coins());
        ParkourStore.Finish same = run(db, b, "Ben", List.of(6_000L, 21_000L), 2);
        assertEquals(2, same.place(), "who ran it first stays in front");
        assertFalse(same.record());
        ParkourStore.Finish slower = run(db, a, "Ana", List.of(4_000L, 30_000L), 3);
        assertFalse(slower.best());
        assertNull(slower.first());
        ParkourStore.Finish faster = run(db, b, "Ben", List.of(6_000L, 19_990L), 4);
        assertTrue(faster.best() && faster.record());
        assertEquals(21_000, faster.before().time());
        assertEquals(new ParkourStore.Best("Ana", 21_000, List.of(5_000L, 21_000L), 2), db.query(c -> ParkourStore.best(c, a)).get());
        assertEquals(List.of("Ben", "Ana"), db.query(c -> ParkourStore.top(c, 10)).get().stream().map(ParkourStore.Best::name).toList());
        assertEquals(1, db.transaction(c -> ParkourStore.clear(c, b)).get());
        assertNull(run(db, b, "Ben", List.of(1L, 2L), 5).first(), "not paid again after the times were removed");
        assertEquals(2, db.transaction(c -> ParkourStore.clear(c, null)).get());
        db.close();
    }

    private static ParkourStore.Finish run(Database db, UUID id, String name, List<Long> splits, long now) throws Exception {
        return db.transaction(c -> ParkourStore.finish(c, id, name, splits, now, 50, 100, CTX)).get();
    }
}
