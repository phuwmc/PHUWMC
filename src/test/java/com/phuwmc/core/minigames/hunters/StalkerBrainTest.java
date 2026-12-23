package com.phuwmc.core.minigames.hunters;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StalkerBrainTest {

    private static final HuntersGame.Stalker S = new HuntersGame.Stalker(true, 8, 1.15, 14.0, 3, 14.0, 8.0, 2.0, 20.0, 6, 4, Map.of(), "");

    @Test
    void oneStalkerForEveryEightPlayersAndAlwaysOne() {
        assertEquals(1, StalkerBrain.count(1, 8));
        assertEquals(1, StalkerBrain.count(7, 8));
        assertEquals(1, StalkerBrain.count(15, 8));
        assertEquals(2, StalkerBrain.count(16, 8));
        assertEquals(4, StalkerBrain.count(4, 0)); // a nonsense setting counts as one each
    }

    @Test
    void sprintingIsLoudSneakingAndStandingStillAreQuiet() {
        assertEquals(14.0, StalkerBrain.hearing(S, true, false, false));
        assertEquals(8.0, StalkerBrain.hearing(S, false, false, false));
        assertEquals(2.0, StalkerBrain.hearing(S, false, true, false));
        assertEquals(2.0, StalkerBrain.hearing(S, true, false, true));
    }

    @Test
    void itNoticesWhatItHearsOrSeesOrWhatGlows() {
        assertTrue(StalkerBrain.notices(7.9, 8.0, 20.0, false, false));
        assertFalse(StalkerBrain.notices(8.1, 8.0, 20.0, false, false));
        assertTrue(StalkerBrain.notices(19.0, 2.0, 20.0, true, false));
        assertFalse(StalkerBrain.notices(21.0, 2.0, 20.0, true, false));
        assertTrue(StalkerBrain.notices(60.0, 2.0, 20.0, false, true));
    }

    @Test
    void aHitNeverTakesAFullHealthBar() {
        assertEquals(14.0, StalkerBrain.hit(14.0, 20.0));
        assertEquals(19.0, StalkerBrain.hit(20.0, 20.0));
        assertEquals(19.0, StalkerBrain.hit(1000.0, 20.0));
    }

    @Test
    void itLeavesItsTargetWhenLostTooLongOrWhenAnotherIsClearlyCloser() {
        assertFalse(StalkerBrain.switches(true, 0, 6, 10.0, 8.0));
        assertTrue(StalkerBrain.switches(true, 0, 6, 10.0, 5.0));
        assertFalse(StalkerBrain.switches(false, 5_000, 6, 10.0, 9.0));
        assertTrue(StalkerBrain.switches(false, 6_500, 6, 10.0, 9.0));
    }

    @Test
    void fasterSettingIsAFasterMob() {
        assertTrue(StalkerBrain.attribute(1.15) > StalkerBrain.attribute(1.0));
        assertEquals(1.0, StalkerBrain.attribute(50.0));
    }
}
