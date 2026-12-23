package com.phuwmc.core.network;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClipboardsTest {

    @Test
    void aClipboardCopiedOnTheOtherServerAMomentAgoIsCarriedOnce() {
        long now = 1_000_000_000L;
        assertTrue(Clipboards.carries(now - 5_000, now, "lobby", "games", null));
        assertFalse(Clipboards.carries(now - 5_000, now, "lobby", "games", now - 5_000), "the same one is not given twice");
        assertTrue(Clipboards.carries(now - 5_000, now, "lobby", "games", now - 90_000), "a newer copy is");
    }

    @Test
    void notTheirOwnServersAndNotYesterdays() {
        long now = 1_000_000_000L;
        assertFalse(Clipboards.carries(now - 5_000, now, "Games", "games", null), "saved on this very server: WorldEdit still has it");
        assertFalse(Clipboards.carries(now - Clipboards.FRESH_MS - 1, now, "lobby", "games", null), "older than half an hour");
        assertTrue(Clipboards.carries(now - Clipboards.FRESH_MS, now, "lobby", "games", null));
    }
}
