package com.phuwmc.core.minigames.sabotage;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Where a vent lets someone out. In these rooms the floor is at y 64 and below, and the rest is air unless said. */
class VentsTest {

    private static Vents.Blocks room(Predicate<int[]> solid, Set<String> low) {
        return new Vents.Blocks() {
            @Override
            public boolean free(int x, int y, int z) {
                return !ground(x, y, z) || low.contains(x + "," + y + "," + z);
            }

            @Override
            public boolean open(int x, int y, int z) {
                return !ground(x, y, z) && !low.contains(x + "," + y + "," + z);
            }

            @Override
            public boolean ground(int x, int y, int z) {
                return !low.contains(x + "," + y + "," + z) && (y <= 64 || solid.test(new int[]{x, y, z}));
            }
        };
    }

    private static String at(Vents.Blocks b, int x, int y, int z, float yaw) {
        Vents.Exit e = Vents.exit(b, x, y, z, yaw);
        return e.x() + " " + e.y() + " " + e.z() + (e.yaw() == null ? "" : " " + Math.round(e.yaw()));
    }

    @Test
    void inTheFloorOnTop() {
        assertEquals("0 65 0", at(room(b -> false, Set.of()), 0, 64, 0, 0));
        // A trapdoor lying on the floor: in its place, not in the air above it.
        assertEquals("0 65 0", at(room(b -> false, Set.of("0,65,0")), 0, 65, 0, 0));
    }

    @Test
    void inAWallOutOfIt() {
        // A wall along x at z 5. Marked by someone who looked south at it (yaw 0): out to the north, looking north.
        Vents.Blocks wall = room(b -> b[2] == 5, Set.of());
        assertEquals("0 65 4 180", at(wall, 0, 65, 5, 0).replace("-180", "180"));
        // Marked from the other side, it leads out there.
        assertEquals("0 65 6 0", at(wall, 0, 65, 5, 180));
        // Two blocks up the wall: down on the floor in front of it.
        assertEquals("0 65 6 0", at(wall, 0, 67, 5, 180));
        // That side is filled up: the other one.
        assertEquals("0 65 4 180", at(room(b -> b[2] >= 5, Set.of()), 0, 65, 5, 180).replace("-180", "180"));
    }

    /** The owner's vents: a black block at the bottom of a wall, and before it a little duct with a trapdoor as its roof. */
    @Test
    void pastALittleDuct() {
        assertEquals("0 65 3 180", at(room(b -> b[2] == 5, Set.of("0,66,4")), 0, 65, 5, 0).replace("-180", "180"));
    }

    @Test
    void inTheCeilingUnderIt() {
        assertEquals("0 65 0", at(room(b -> b[1] >= 69, Set.of()), 0, 69, 0, 0));
    }

    @Test
    void nowhereToGoStaysAsItWas() {
        assertEquals("0 70 0", at(room(b -> true, Set.of()), 0, 69, 0, 0));
    }
}
