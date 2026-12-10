package com.phuwmc.core.afk;

import com.phuwmc.core.core.Database;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AfkScoresTest {

    @TempDir
    Path dir;

    @Test
    void scoresAddUpPersistAndRankHighestFirst() throws Exception {
        Path file = dir.resolve("data").resolve("phuwmc.db");
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), none = UUID.randomUUID();
        Database db = new Database(Logger.getAnonymousLogger(), file);
        assertTrue(db.open());
        assertEquals(1L, db.transaction(c -> AfkScores.add(c, a, 1)).get());
        assertEquals(3L, db.transaction(c -> AfkScores.add(c, a, 2)).get());
        assertEquals(5L, db.transaction(c -> AfkScores.add(c, b, 5)).get());
        assertEquals(0L, db.transaction(c -> AfkScores.add(c, none, 0)).get(), "no points, no row");
        db.close();

        Database again = new Database(Logger.getAnonymousLogger(), file);
        assertTrue(again.open());
        assertEquals(3L, again.query(c -> AfkScores.of(c, a)).get(), "the score is still there after a restart");
        List<AfkScores.Entry> top = again.query(c -> AfkScores.top(c, 10)).get();
        assertEquals(2, top.size());
        assertEquals(b, top.get(0).uuid());
        assertEquals(5, top.get(0).score());
        assertEquals(1, top.get(0).place());
        assertEquals(a, top.get(1).uuid());
        again.close();
    }
}
