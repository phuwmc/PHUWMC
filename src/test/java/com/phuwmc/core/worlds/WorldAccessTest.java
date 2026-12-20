package com.phuwmc.core.worlds;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldAccessTest {

    @Test
    void aWorldNotInWorldsYmlIsOpen() {
        assertTrue(WorldAccess.allowed(false, List.of(), "guest", List.of(), false), "arena worlds and others stay open");
    }

    @Test
    void everyoneRanksAndTags() {
        assertTrue(WorldAccess.allowed(true, List.of("*"), "guest", List.of(), false));
        assertTrue(WorldAccess.allowed(true, List.of("patron", "staff"), "Patron", List.of(), false), "rank ids ignore case");
        assertFalse(WorldAccess.allowed(true, List.of("patron", "staff"), "guest", List.of(), false));
        assertTrue(WorldAccess.allowed(true, List.of("bt"), "guest", List.of("bt"), false), "a tag lets its holder in");
        assertFalse(WorldAccess.allowed(true, List.of(), "staff", List.of(), false), "[] = staff only");
        assertTrue(WorldAccess.allowed(true, List.of(), "guest", List.of(), true), "the operator rank and bypass go everywhere");
    }

    @Test
    void namesAndToggling() {
        assertTrue(WorldAccess.validName("Creative_Plots-2"));
        assertFalse(WorldAccess.validName("my world"));
        assertFalse(WorldAccess.validName("../world"));
        assertFalse(WorldAccess.validName(""));
        assertEquals(List.of("guest", "patron"), WorldAccess.toggled(List.of("guest"), "Patron", true));
        assertEquals(List.of("guest"), WorldAccess.toggled(List.of("guest", "patron"), "PATRON", false));
    }
}
