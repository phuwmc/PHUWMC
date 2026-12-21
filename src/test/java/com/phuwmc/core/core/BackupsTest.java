package com.phuwmc.core.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.LocalDateTime;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackupsTest {

    @TempDir
    Path dir;

    @Test
    void namesSortByTime() {
        String a = Backups.nameFor(LocalDateTime.of(2026, 12, 9, 23, 59, 0));
        String b = Backups.nameFor(LocalDateTime.of(2026, 12, 10, 0, 0, 0));
        assertEquals("phuwmc-2026-12-09_23-59-00.db", a);
        assertTrue(a.compareTo(b) < 0, "an earlier backup sorts first");
    }

    @Test
    void pruneKeepsTheNewestAndLeavesOtherFilesAlone() throws Exception {
        for (int day = 1; day <= 9; day++) {
            Files.writeString(dir.resolve(Backups.nameFor(LocalDateTime.of(2026, 12, day, 4, 0, 0))), "x");
        }
        Files.writeString(dir.resolve("notes.txt"), "mine");
        assertEquals(2, Backups.prune(dir, 7));
        List<Path> left = Backups.list(dir);
        assertEquals(7, left.size());
        assertEquals("phuwmc-2026-12-03_04-00-00.db", left.get(0).getFileName().toString(), "the two oldest went");
        assertTrue(Files.exists(dir.resolve("notes.txt")), "files that aren't backups are never touched");
        assertEquals(0, Backups.prune(dir, 7));
    }

    @Test
    void noBackupsYetMeansMakeOne() {
        assertEquals(-1, Backups.hoursSinceLast(dir.resolve("missing")));
    }

    @Test
    void aBackupHoldsChangesStillWaitingInTheWalFile() throws Exception {
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve("data").resolve("phuwmc.db"));
        assertTrue(db.open());
        db.query(c -> c.createStatement().executeUpdate(
                "INSERT INTO players(uuid,name,name_lower) VALUES('u1','Steve','steve')")).get();
        Path backups = dir.resolve("data").resolve("backups");
        Path made = Backups.make(db, backups, 7).get();
        assertTrue(Files.isRegularFile(made));
        assertTrue(Backups.hoursSinceLast(backups) >= 0 && Backups.hoursSinceLast(backups) < 1);
        // The copy opens on its own and has the new row (it was only in phuwmc.db-wal so far).
        try (var c = DriverManager.getConnection("jdbc:sqlite:" + made);
             var rs = c.createStatement().executeQuery("SELECT name FROM players WHERE uuid='u1'")) {
            assertTrue(rs.next());
            assertEquals("Steve", rs.getString(1));
        }
        db.close();
    }
}
