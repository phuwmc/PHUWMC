package com.phuwmc.core.minigames.sabotage;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RoomsTest {

    private static Rooms rooms() {
        Map<Integer, int[]> c = new HashMap<>();
        c.put(1, new int[]{0, 64, 0});
        c.put(2, new int[]{9, 68, 9});       // Reactor
        c.put(3, new int[]{20, 64, 0});
        c.put(4, new int[]{29, 68, 9});      // Electrical
        c.put(5, new int[]{2, 64, 2});
        c.put(6, new int[]{4, 68, 4});       // a control booth inside the Reactor room
        c.put(7, new int[]{40, 64, 0});      // no partner: not a room
        return new Rooms(c, List.of("Reactor", "Electrical"));
    }

    @Test
    void aPlaceIsInTheRoomWhoseBoxHoldsItAndInNoneInACorridor() {
        Rooms r = rooms();
        assertEquals(3, r.all().size());
        assertEquals("Reactor", r.at(7.5, 65, 7.5));
        assertEquals("Electrical", r.at(20.0, 64, 9.9));
        assertEquals("", r.at(15, 65, 5), "between the two");
        assertEquals("", r.at(7.5, 70, 7.5), "above it");
    }

    @Test
    void whereTwoOverlapTheSmallerOneAndARoomWithoutANameIsNumbered() {
        Rooms r = rooms();
        assertEquals("Room 3", r.at(3.5, 65, 3.5), "the booth inside the Reactor room, which has no name in the list");
    }

    @Test
    void aReportSaysWhereTheBodyIsAndWhileWarmWhereSomeoneWent() {
        assertEquals("still warm, in Reactor. Someone went towards Electrical", Rooms.report("still warm", true, "Reactor", "Electrical"));
        assertEquals("still warm, in Reactor", Rooms.report("still warm", true, "Reactor", "Reactor"), "they stayed: nothing to say");
        assertEquals("a little while ago, in Reactor", Rooms.report("a little while ago", false, "Reactor", "Electrical"), "no longer warm: the trail is gone");
        assertEquals("still warm", Rooms.report("still warm", true, "", ""), "a map with no rooms marked");
    }
}
