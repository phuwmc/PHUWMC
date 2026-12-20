package com.phuwmc.core.minigames;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** party.yml games.every-arena: a shuffled list of rounds keeps the same game apart where it can. */
class EveryArenaOrderTest {

    private static List<String[]> rounds(String... games) {
        List<String[]> out = new ArrayList<>();
        for (int i = 0; i < games.length; i++) {
            out.add(new String[] {games[i], games[i] + "-" + i});
        }
        return out;
    }

    @Test
    void theSameGameIsNotPlayedTwiceInARowWhenAnotherCanGoBetween() {
        List<String[]> r = rounds("sumo", "sumo", "tag", "ctw", "sumo", "tag");
        PartyGames.spreadOut(r);
        assertEquals(6, r.size(), "no round is lost");
        for (int i = 1; i < r.size(); i++) {
            assertNotEquals(r.get(i - 1)[0], r.get(i)[0], "round " + i);
        }
        assertEquals(3, r.stream().filter(x -> x[0].equals("sumo")).count(), "every arena still played once");
    }

    @Test
    void whenOnlyOneGameIsLeftItIsPlayedInARow() {
        List<String[]> r = rounds("tag", "sumo", "sumo", "sumo");
        PartyGames.spreadOut(r);
        assertEquals(4, r.size(), "nothing is dropped when sumo has to repeat");
        assertEquals(3, r.stream().filter(x -> x[0].equals("sumo")).count());
    }
}
