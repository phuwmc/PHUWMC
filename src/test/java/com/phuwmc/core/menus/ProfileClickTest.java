package com.phuwmc.core.menus;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProfileClickTest {

    private static ProfileClick.Settings settings(boolean enabled, ProfileClick.When when) {
        return new ProfileClick.Settings(enabled, true, when, "profile");
    }

    // allowed(settings, targetIsNpc, canSeeTarget, viewerInGame, targetInGame, spectator, sneaking)

    @Test
    void aNormalClickOnAPlayerYouCanSeeIsAllowed() {
        assertTrue(ProfileClick.allowed(settings(true, ProfileClick.When.NO_DAMAGE), false, true, false, false, false, false));
        assertTrue(ProfileClick.allowed(settings(true, ProfileClick.When.ALWAYS), false, true, false, false, false, true));
    }

    @Test
    void nothingOpensWhenSwitchedOffOrForNpcsHiddenPlayersGamesAndSpectators() {
        ProfileClick.Settings on = settings(true, ProfileClick.When.NO_DAMAGE);
        assertFalse(ProfileClick.allowed(settings(false, ProfileClick.When.ALWAYS), false, true, false, false, false, false));
        assertFalse(ProfileClick.allowed(on, true, true, false, false, false, false), "another plugin's NPC");
        assertFalse(ProfileClick.allowed(on, false, false, false, false, false, false), "a vanished or hidden player");
        assertFalse(ProfileClick.allowed(on, false, true, true, false, false, false), "the viewer is in a minigame");
        assertFalse(ProfileClick.allowed(on, false, true, false, true, false, false), "the target is in a minigame");
        assertFalse(ProfileClick.allowed(on, false, true, false, false, true, false), "a spectator");
    }

    @Test
    void sneakingModeNeedsSneaking() {
        ProfileClick.Settings sneak = settings(true, ProfileClick.When.SNEAKING);
        assertFalse(ProfileClick.allowed(sneak, false, true, false, false, false, false));
        assertTrue(ProfileClick.allowed(sneak, false, true, false, false, false, true));
    }
}
