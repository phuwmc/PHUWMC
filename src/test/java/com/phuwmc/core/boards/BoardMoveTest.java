package com.phuwmc.core.boards;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BoardMoveTest {

    private static void near(double[] want, double[] got) {
        assertArrayEquals(want, got, 1e-9);
    }

    @Test
    void compassAndUpDown() {
        near(new double[] {0, 0, -1}, BoardsModule.offset("north", 0));
        near(new double[] {1, 0, 0}, BoardsModule.offset("east", 90));
        near(new double[] {0, 1, 0}, BoardsModule.offset("up", 0));
        near(new double[] {0, -1, 0}, BoardsModule.offset("down", 0));
        assertNull(BoardsModule.offset("sideways", 0));
    }

    @Test
    void relativeToTheReader() {
        // Made looking south (yaw 0): readers stand south of it, looking north.
        near(new double[] {0, 0, -1}, BoardsModule.offset("forward", 0));
        near(new double[] {0, 0, 1}, BoardsModule.offset("back", 0));
        near(new double[] {1, 0, 0}, BoardsModule.offset("right", 0));
        near(new double[] {-1, 0, 0}, BoardsModule.offset("left", 0));
        // Made looking west (yaw 90): readers stand west, looking east; their right is south.
        near(new double[] {1, 0, 0}, BoardsModule.offset("forward", 90));
        near(new double[] {0, 0, 1}, BoardsModule.offset("right", 90));
    }

    @Test
    void facingWrapsRound() {
        assertEquals(-135f, BoardsModule.wrap(225f));
        assertEquals(90f, BoardsModule.wrap(90f));
        assertEquals(-180f, BoardsModule.wrap(180f));
        assertEquals(135f, BoardsModule.wrap(-225f));
    }
}
