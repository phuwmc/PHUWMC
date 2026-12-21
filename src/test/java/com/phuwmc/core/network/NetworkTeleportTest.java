package com.phuwmc.core.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NetworkTeleportTest {

    @Test
    void onlyPlainPlayerTeleportsAreCaught() {
        assertArrayEquals(new String[]{null, "Ana"}, NetworkTeleport.parse("/tp Ana"));
        assertArrayEquals(new String[]{"Ben", "Ana"}, NetworkTeleport.parse("/minecraft:teleport Ben  Ana"));
        assertArrayEquals(new String[]{null, "Ana"}, NetworkTeleport.parse("/TP Ana"));
        // Coordinates, selectors and other commands are Minecraft's business.
        assertNull(NetworkTeleport.parse("/tp 10 64 10"));
        assertNull(NetworkTeleport.parse("/tp @a Ana"));
        assertNull(NetworkTeleport.parse("/tp Ana ~ ~1 ~"));
        assertNull(NetworkTeleport.parse("/tpa Ana"));
        assertNull(NetworkTeleport.parse("/tp"));
    }

    @Test
    void aStatusCarriesWhoIsThereWithTheirIds() {
        Network.Status s = Network.parse("games", 5L,
                "{\"players\":[\"Ana\"],\"ids\":{\"Ana\":\"d0871689-0000-0000-0000-000000000001\"},\"data\":{}}");
        assertEquals("d0871689-0000-0000-0000-000000000001", s.ids().get("Ana"));
        // A status written by an older version has no ids: nobody is listed by id, nothing breaks.
        assertEquals(0, Network.parse("games", 5L, "{\"players\":[\"Ana\"],\"data\":{}}").ids().size());
    }
}
