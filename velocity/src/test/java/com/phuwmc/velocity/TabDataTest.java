package com.phuwmc.velocity;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TabDataTest {

    private static final UUID PHUW = UUID.randomUUID(), BEN = UUID.randomUUID(), ANA = UUID.randomUUID(), STAFF = UUID.randomUUID();

    private static byte[] message(Object... idNameOrder) {
        StringBuilder sb = new StringBuilder("{\"players\":[");
        for (int i = 0; i < idNameOrder.length; i += 3) {
            sb.append(i > 0 ? "," : "").append("{\"u\":\"").append(idNameOrder[i]).append("\",\"n\":\"").append(idNameOrder[i + 1])
                    .append("\",\"d\":\"{\\\"text\\\":\\\"[RANK] ").append(idNameOrder[i + 1]).append("\\\"}\",\"o\":").append(idNameOrder[i + 2]).append("}");
        }
        return sb.append("]}").toString().getBytes(StandardCharsets.UTF_8);
    }

    private static Map<UUID, String> online() {
        Map<UUID, String> m = new LinkedHashMap<>();
        m.put(PHUW, "lobby");
        m.put(BEN, "lobby");
        m.put(ANA, "games");
        m.put(STAFF, "games"); // vanished: on the proxy, but the game server never lists them
        return m;
    }

    @Test
    void everyoneOnAnotherServerIsWantedAndNobodyFromTheViewersOwn() {
        TabData data = new TabData();
        assertTrue(data.accept("lobby", message(PHUW, "Phuw", 900, BEN, "Ben", 100)));
        assertTrue(data.accept("games", message(ANA, "Ana", 500)));
        assertEquals(Set.of(ANA), data.wanted(PHUW, "lobby", online()).keySet(), "the lobby's own players are listed by the lobby itself");
        assertEquals(Set.of(PHUW, BEN), data.wanted(ANA, "games", online()).keySet());
        assertEquals(500, data.wanted(PHUW, "lobby", online()).get(ANA).order());
        assertTrue(data.wanted(PHUW, "lobby", online()).get(ANA).display().contains("[RANK] Ana"));
        assertFalse(data.wanted(PHUW, "lobby", online()).containsKey(STAFF), "a vanished player is in nobody's list");
    }

    @Test
    void aPlayerWhoMovedIsNotShownFromWhereTheyWere() {
        TabData data = new TabData();
        data.accept("lobby", message(PHUW, "Phuw", 900, BEN, "Ben", 100));
        data.accept("games", message(ANA, "Ana", 500));
        Map<UUID, String> online = online();
        online.put(ANA, "lobby"); // Ana went back; the lobby has not listed her yet
        assertFalse(data.wanted(STAFF, "games", online).containsKey(ANA), "not until the lobby says how her line looks there");
        data.accept("lobby", message(PHUW, "Phuw", 900, BEN, "Ben", 100, ANA, "Ana", 500));
        data.accept("games", message());
        assertTrue(data.wanted(STAFF, "games", online).containsKey(ANA));
        assertTrue(data.wanted(PHUW, "lobby", online).isEmpty(), "everyone she can see is on her own server");
        data.forget(ANA);
        assertNull(data.line(ANA));
    }

    @Test
    void aMessageThatCantBeReadChangesNothing() {
        TabData data = new TabData();
        data.accept("games", message(ANA, "Ana", 500));
        assertFalse(data.accept("games", "not json".getBytes(StandardCharsets.UTF_8)));
        assertFalse(data.accept("games", "{\"players\":[{\"u\":\"nope\"}]}".getBytes(StandardCharsets.UTF_8)));
        assertEquals("Ana", data.line(ANA).name());
        assertEquals(Set.of(BEN), TabData.stale(Set.of(ANA, BEN), Set.of(ANA)));
    }
}
