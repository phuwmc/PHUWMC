package com.phuwmc.core.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseTest {

    @TempDir
    Path dir;

    @Test
    void createsTheSchemaAndReopens() throws Exception {
        Path file = dir.resolve("data").resolve("phuwmc.db");
        Database db = new Database(Logger.getAnonymousLogger(), file);
        assertTrue(db.open());
        int version = db.query(c -> {
            try (var rs = c.createStatement().executeQuery("PRAGMA user_version")) {
                return rs.getInt(1);
            }
        }).get();
        assertEquals(Database.MIGRATIONS.size(), version);
        db.close();
        Database again = new Database(Logger.getAnonymousLogger(), file);
        assertTrue(again.open(), "reopening an up-to-date database works");
        again.close();
    }

    @Test
    void failedTransactionsChangeNothing() throws Exception {
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve("t.db"));
        assertTrue(db.open());
        db.query(c -> c.createStatement().executeUpdate(
                "INSERT INTO players(uuid,name,name_lower) VALUES('a','A','a')")).get();
        var failing = db.transaction(c -> {
            try (PreparedStatement s = c.prepareStatement("UPDATE players SET name='B' WHERE uuid='a'")) {
                s.executeUpdate();
            }
            throw new java.sql.SQLException("boom");
        });
        assertThrows(Exception.class, failing::get);
        String name = db.query(c -> {
            try (var rs = c.createStatement().executeQuery("SELECT name FROM players WHERE uuid='a'")) {
                return rs.getString(1);
            }
        }).get();
        assertEquals("A", name, "the rolled-back change is gone");
        db.close();
    }
}
