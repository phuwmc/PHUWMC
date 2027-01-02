package com.phuwmc.core.minigames.hunters;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MovingWallsTest {

    @Test
    void everyTwoPointsAreTheCornersOfOneWall() {
        List<MovingWalls.Box> boxes = MovingWalls.boxes(Map.of(1, new int[]{10, 65, 4}, 2, new int[]{10, 67, 2},
                3, new int[]{20, 65, 0}, 4, new int[]{22, 66, 0}));
        assertEquals(2, boxes.size());
        MovingWalls.Box first = boxes.get(0);
        assertEquals(9, first.blocks());
        assertTrue(first.contains(10, 66, 3));
        assertEquals(6, boxes.get(1).blocks());
        assertEquals("", MovingWalls.problem(Map.of(1, new int[]{10, 65, 4}, 2, new int[]{10, 67, 2})));
    }

    @Test
    void aPointWithoutItsPartnerMakesNoWall() {
        Map<Integer, int[]> points = Map.of(1, new int[]{0, 65, 0}, 2, new int[]{0, 66, 2}, 3, new int[]{9, 65, 9});
        assertEquals(1, MovingWalls.boxes(points).size());
        assertTrue(MovingWalls.problem(points).contains("wall point 3 has no partner"));
    }

    @Test
    void aWallThatIsTooBigIsLeftOut() {
        Map<Integer, int[]> wide = Map.of(1, new int[]{0, 65, 0}, 2, new int[]{7, 66, 0});
        assertEquals(0, MovingWalls.boxes(wide).size());
        assertEquals(1, MovingWalls.boxes(wide, MovingWalls.DOOR).size(), "a doorway may be wider");
        assertEquals("", MovingWalls.problem(wide, MovingWalls.DOOR));
        assertTrue(MovingWalls.problem(wide).contains("too big"));
        Map<Integer, int[]> thick = Map.of(1, new int[]{0, 65, 0}, 2, new int[]{2, 67, 2});
        assertEquals(0, MovingWalls.boxes(thick).size());
        assertEquals(1, MovingWalls.boxes(Map.of(1, new int[]{0, 65, 0}, 2, new int[]{4, 69, 1})).size());
    }
}
