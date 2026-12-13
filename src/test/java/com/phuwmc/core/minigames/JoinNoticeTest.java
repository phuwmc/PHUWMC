package com.phuwmc.core.minigames;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JoinNoticeTest {

    /** Reconnecting doesn't repeat the "a game is on" message until the cooldown has passed. */
    @Test
    void aPlayerIsToldOnceAndAgainOnlyAfterTheCooldown() {
        long now = 1_000_000L;
        assertTrue(MinigamesModule.joinNoticeDue(null, now, 600), "never told");
        assertFalse(MinigamesModule.joinNoticeDue(now - 5_000, now, 600), "told 5 seconds ago");
        assertFalse(MinigamesModule.joinNoticeDue(now - 599_000, now, 600));
        assertTrue(MinigamesModule.joinNoticeDue(now - 600_000, now, 600), "the cooldown has passed");
        assertTrue(MinigamesModule.joinNoticeDue(now - 1, now, 0), "cooldown 0 = every time");
    }
}
