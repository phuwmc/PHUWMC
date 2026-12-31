package com.phuwmc.core.spawn;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SpawnPadTest {

    @Test
    void aPadIsAroundWhereSomeoneStood() {
        assertEquals(9, SpawnModule.firstOfPad(10.0, 2), "in the middle of a 2x2: blocks 9 and 10");
        assertEquals(9, SpawnModule.firstOfPad(9.8, 2), "a little off is the same four");
        assertEquals(9, SpawnModule.firstOfPad(10.3, 2));
        assertEquals(10, SpawnModule.firstOfPad(10.5, 2), "in the middle of a block: that block and the next");
        assertEquals(-1, SpawnModule.firstOfPad(0.1, 2));
        assertEquals(-6, SpawnModule.firstOfPad(-5.2, 2), "and west of zero");
        assertEquals(9, SpawnModule.firstOfPad(10.5, 3), "3x3: one block to each side");
        assertEquals(10, SpawnModule.firstOfPad(10.9, 1), "1: only the block itself");
    }
}
