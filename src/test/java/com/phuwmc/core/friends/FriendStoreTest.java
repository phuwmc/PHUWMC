package com.phuwmc.core.friends;

import com.phuwmc.core.core.Database;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FriendStoreTest {

    @TempDir
    Path dir;

    private Database db;

    private FriendStore.Result add(UUID a, UUID b) throws Exception {
        return db.transaction(c -> FriendStore.add(c, a, b, 5)).get();
    }

    private FriendStore.Link link(UUID a, UUID b) throws Exception {
        Map<UUID, FriendStore.Friend> all = db.query(c -> FriendStore.of(c, a)).get();
        return all.containsKey(b) ? all.get(b).link() : null;
    }

    @Test
    void askingYesAndNo() throws Exception {
        db = new Database(Logger.getAnonymousLogger(), dir.resolve("f.db"));
        assertTrue(db.open());
        UUID ana = UUID.randomUUID(), ben = UUID.randomUUID(), cas = UUID.randomUUID();
        assertEquals(FriendStore.Result.ASKED, add(ana, ben));
        assertEquals(FriendStore.Result.ALREADY_ASKED, add(ana, ben));
        assertEquals(FriendStore.Link.SENT, link(ana, ben));
        assertEquals(FriendStore.Link.ASKED, link(ben, ana));
        assertEquals(FriendStore.Result.FRIENDS, add(ben, ana));
        assertEquals(FriendStore.Link.FRIEND, link(ana, ben));
        assertEquals(FriendStore.Link.FRIEND, link(ben, ana));
        assertEquals(FriendStore.Result.ALREADY, add(ana, ben));
        // No to a request, and an end from either side.
        assertEquals(FriendStore.Result.ASKED, add(cas, ana));
        assertTrue(db.transaction(c -> FriendStore.remove(c, ana, cas)).get());
        assertEquals(null, link(cas, ana));
        assertTrue(db.transaction(c -> FriendStore.remove(c, ben, ana)).get());
        assertEquals(null, link(ana, ben));
        assertFalse(db.transaction(c -> FriendStore.remove(c, ben, ana)).get());
        // A yes to a request that was taken back asks nothing in return.
        assertEquals(FriendStore.Result.ASKED, add(ben, cas));
        assertTrue(db.transaction(c -> FriendStore.remove(c, ben, cas)).get());
        assertEquals(FriendStore.Result.GONE, db.transaction(c -> FriendStore.accept(c, cas, ben, 5)).get());
        assertEquals(null, link(ben, cas));
        assertEquals(null, link(cas, ben));
        assertEquals(FriendStore.Result.ASKED, add(ben, cas));
        assertEquals(FriendStore.Result.FRIENDS, db.transaction(c -> FriendStore.accept(c, cas, ben, 5)).get());
        assertEquals(FriendStore.Result.ALREADY, db.transaction(c -> FriendStore.accept(c, cas, ben, 5)).get());
        assertTrue(db.transaction(c -> FriendStore.remove(c, ben, cas)).get());
        // There is an end to how many can be asked.
        for (int i = 0; i < FriendStore.MOST; i++) {
            assertEquals(FriendStore.Result.ASKED, add(cas, UUID.randomUUID()));
        }
        assertEquals(FriendStore.Result.FULL, add(cas, ana));
        assertEquals(FriendStore.Result.THEY_ARE_FULL, add(ana, cas));
        db.close();
    }
}
