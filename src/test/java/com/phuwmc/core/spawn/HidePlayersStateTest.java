package com.phuwmc.core.spawn;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HidePlayersStateTest {

    @Test
    void toggleSwitchesTheState() {
        HidePlayersState s = new HidePlayersState();
        UUID a = UUID.randomUUID();
        assertFalse(s.isHiding(a));
        assertTrue(s.toggle(a));
        assertTrue(s.isHiding(a));
        assertFalse(s.toggle(a));
        assertFalse(s.isHiding(a));
    }

    @Test
    void leavingOrJoiningClearsOnlyThatPlayer() {
        HidePlayersState s = new HidePlayersState();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        s.toggle(a);
        s.toggle(b);
        s.left(a); // quit or kick
        assertFalse(s.isHiding(a), "leaving the server resets /hideplayers");
        assertTrue(s.isHiding(b), "other players who hide others are not affected");
        s.joined(a);
        assertFalse(s.isHiding(a), "a new visit starts with everyone visible");
        s.joined(b);
        assertFalse(s.isHiding(b));
        assertTrue(s.viewers().isEmpty());
    }
}
