package com.phuwmc.core.ranks;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RestrictedPermissionsTest {

    private static final List<RankModule.Restricted> RULES = List.of(
            new RankModule.Restricted("admin", 100, List.of("multiverse.", "plots."), List.of("multiverse.access.")));

    @Test
    void adminsGetThemAndEveryoneBelowIsDenied() {
        assertEquals(Boolean.TRUE, RankModule.restrictedValue(RULES, "multiverse.core.teleport", 100));
        assertEquals(Boolean.TRUE, RankModule.restrictedValue(RULES, "plots.use", 500), "a rank above Admin too");
        assertEquals(Boolean.FALSE, RankModule.restrictedValue(RULES, "plots.use", 50));
        assertEquals(Boolean.FALSE, RankModule.restrictedValue(RULES, "Multiverse.Core.Create", 0), "whatever the capitals");
        assertEquals(Boolean.FALSE, RankModule.restrictedValue(RULES, "plots.*", 0));
    }

    @Test
    void otherPermissionsAndExceptionsAreLeftAlone() {
        assertNull(RankModule.restrictedValue(RULES, "multiverse.access.world", 0));
        assertNull(RankModule.restrictedValue(RULES, "phuwmc.spawn", 0));
        assertNull(RankModule.restrictedValue(RULES, "mv.bypass.gamemode.arena", 0), "the game mode bypass PHUWMC gives is not one of them");
        assertNull(RankModule.restrictedValue(List.of(), "plots.use", 0));
    }
}
