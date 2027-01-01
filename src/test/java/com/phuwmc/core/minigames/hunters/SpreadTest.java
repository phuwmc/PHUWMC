package com.phuwmc.core.minigames.hunters;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpreadTest {

    @Test
    void theFirstOnesAreRandomAndFarApart() {
        Set<Set<Integer>> seen = new HashSet<>();
        for (int seed = 0; seed < 200; seed++) {
            List<Integer> places = new ArrayList<>(List.of(0, 3, 6, 30, 33, 36, 60, 63, 66));
            Collections.shuffle(places, new Random(seed));
            List<Integer> out = Spread.first(places, 3, 25, (a, b) -> Math.abs(a - b));
            assertEquals(new HashSet<>(places), new HashSet<>(out), "none lost");
            assertEquals(places.size(), out.size());
            List<Integer> three = new ArrayList<>(out.subList(0, 3));
            Collections.sort(three);
            assertTrue(three.get(1) - three.get(0) >= 24 && three.get(2) - three.get(1) >= 24, three.toString());
            seen.add(Set.copyOf(three));
        }
        assertTrue(seen.size() > 5, "not the same ones every match: " + seen);
    }

    @Test
    void aSmallMazeStillHasAllItsGold() {
        List<Integer> out = Spread.first(List.of(1, 2, 3, 4, 5), 3, 25, (a, b) -> Math.abs(a - b));
        assertEquals(5, out.size());
        List<Integer> three = new ArrayList<>(out.subList(0, 3));
        Collections.sort(three);
        assertTrue(three.get(1) - three.get(0) >= 1);
    }
}
