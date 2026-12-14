package com.phuwmc.core.launchpads;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SlimeHeightTest {

    @Test
    void theHeightsInTheFileAreAboutRight() {
        assertEquals(6, LaunchPadsModule.Slime.height(1.0), 0.5);
        assertEquals(12, LaunchPadsModule.Slime.height(1.5), 0.5);
        assertEquals(20, LaunchPadsModule.Slime.height(2.0), 0.5);
        assertEquals(40, LaunchPadsModule.Slime.height(3.0), 0.5);
    }
}
