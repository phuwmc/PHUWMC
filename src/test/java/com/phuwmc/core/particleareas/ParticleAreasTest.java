package com.phuwmc.core.particleareas;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ParticleAreasTest {

    @Test
    void cornersAreReadWithSpacesOrCommas() {
        assertArrayEquals(new int[] {358, 109, 359}, ParticleAreasModule.corner("358 109 359"));
        assertArrayEquals(new int[] {-4, 64, 10}, ParticleAreasModule.corner(" -4, 64, 10 "));
        assertNull(ParticleAreasModule.corner("358 109"));
        assertNull(ParticleAreasModule.corner("a b c"));
    }
}
