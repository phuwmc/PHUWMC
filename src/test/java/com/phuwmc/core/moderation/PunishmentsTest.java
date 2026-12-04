package com.phuwmc.core.moderation;

import com.phuwmc.core.core.Database;
import com.phuwmc.core.moderation.Punishments.Type;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static com.phuwmc.core.core.Durations.DAY;
import static com.phuwmc.core.core.Durations.HOUR;
import static org.junit.jupiter.api.Assertions.*;

class PunishmentsTest {

    @TempDir
    Path dir;

    @Test
    void historyKeepsExpiredReplacedAndLiftedPunishments() throws Exception {
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve("m.db"));
        assertTrue(db.open());
        UUID p = UUID.randomUUID(), mod = UUID.randomUUID();
        long t0 = 1_000_000_000_000L;
        db.transaction(c -> Punishments.add(c, p, "Griefer", Type.WARN, "spam", mod, "Mod", t0, null)).get();
        db.transaction(c -> Punishments.add(c, p, "Griefer", Type.MUTE, "spam", mod, "Mod", t0, t0 + HOUR)).get();
        db.transaction(c -> Punishments.add(c, p, "Griefer", Type.BAN, "griefing", mod, "Mod", t0, t0 + DAY)).get();
        // Banned again while banned: the old one is "replaced".
        var second = db.transaction(c -> Punishments.add(c, p, "Griefer", Type.BAN, "griefing again", null, "CONSOLE", t0 + 10, null)).get();
        assertTrue(second.permanent());
        assertEquals(second.id(), db.query(c -> Punishments.active(c, p, Type.BAN, t0 + 2 * DAY)).get().id(),
                "a permanent ban stays active");
        // Two hours later the mute has run out.
        var expired = db.transaction(c -> Punishments.expire(c, t0 + 2 * HOUR)).get();
        assertEquals(1, expired.size());
        assertEquals(Type.MUTE, expired.get(0).type());
        assertNull(db.query(c -> Punishments.active(c, p, Type.MUTE, t0 + 2 * HOUR)).get());
        // Lifted by staff.
        assertNotNull(db.transaction(c -> Punishments.end(c, p, Type.BAN, "Admin", "lifted: appeal accepted", t0 + 3 * HOUR)).get());
        assertNull(db.transaction(c -> Punishments.end(c, p, Type.BAN, "Admin", "again", t0 + 3 * HOUR)).get(),
                "nothing to lift twice");
        var history = db.query(c -> Punishments.history(c, p, 0, 50)).get();
        assertEquals(4, history.size(), "every action stays in the history");
        assertEquals("lifted: appeal accepted", history.get(0).endNote());
        assertEquals("replaced", history.stream().filter(e -> e.reason().equals("griefing")).findFirst().orElseThrow().endNote());
        assertEquals("expired", history.stream().filter(e -> e.type() == Type.MUTE).findFirst().orElseThrow().endNote());
        assertEquals(t0 + HOUR, history.stream().filter(e -> e.type() == Type.MUTE).findFirst().orElseThrow().ended(),
                "an expired punishment ends at its expiry time");
        assertTrue(db.query(c -> Punishments.allActive(c, t0 + 3 * HOUR)).get().isEmpty());
        int[] counts = db.query(c -> Punishments.counts(c, p)).get();
        assertEquals(2, counts[Type.BAN.ordinal()]);
        assertEquals(4, counts[counts.length - 1]);
        db.close();
    }

    @Test
    void pendingActionsAreTakenOnce() throws Exception {
        Database db = new Database(Logger.getAnonymousLogger(), dir.resolve("p.db"));
        assertTrue(db.open());
        UUID p = UUID.randomUUID();
        db.transaction(c -> {
            Punishments.addPending(c, p, "banish", "Admin", 1);
            Punishments.addPending(c, p, "warn:5", "be nice", 2);
            return null;
        }).get();
        assertEquals(2, db.transaction(c -> Punishments.takePending(c, p)).get().size());
        assertTrue(db.transaction(c -> Punishments.takePending(c, p)).get().isEmpty());
        db.transaction(c -> {
            Punishments.setVanished(c, p, true, 1);
            return null;
        }).get();
        assertEquals(1, db.query(Punishments::vanished).get().size());
        db.close();
    }
}
