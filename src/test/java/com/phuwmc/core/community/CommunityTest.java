package com.phuwmc.core.community;

import com.phuwmc.core.core.Database;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class CommunityTest {

    @TempDir
    Path dir;

    @Test
    void everyFiftiethMessageEarnsOneRewardAndProgressSurvivesRestarts() throws Exception {
        UUID p = UUID.randomUUID();
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve("c.db"));
        assertTrue(db.open());
        int rewards = 0;
        for (int i = 0; i < 35; i++) {
            rewards += db.transaction(c -> CommunityModule.count(c, p, 50)).get()[1];
        }
        assertEquals(0, rewards);
        db.close();
        Database again = new Database(Logger.getAnonymousLogger(), dir.resolve("c.db"));
        assertTrue(again.open());
        assertEquals(35, again.query(c -> CommunityModule.progress(c, p)).get());
        for (int i = 0; i < 15; i++) {
            int[] r = again.transaction(c -> CommunityModule.count(c, p, 50)).get();
            rewards += r[1];
            if (i == 14) {
                assertEquals(0, r[0]);
                assertEquals(1, r[1]);
            }
        }
        assertEquals(1, rewards);
        for (int i = 0; i < 50; i++) {
            rewards += again.transaction(c -> CommunityModule.count(c, p, 50)).get()[1];
        }
        assertEquals(2, rewards);
        assertEquals(100, again.query(c -> {
            try (var rs = c.createStatement().executeQuery("SELECT total FROM community")) {
                return rs.getInt(1);
            }
        }).get());
        again.close();
    }
}
