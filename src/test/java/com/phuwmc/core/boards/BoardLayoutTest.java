package com.phuwmc.core.boards;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BoardLayoutTest {

    private static List<BoardLayout.Entry> players(int n) {
        List<BoardLayout.Entry> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(new BoardLayout.Entry(new UUID(0, i), "P" + i, 100 - i));
        }
        return out;
    }

    @Test
    void topTenFillsEmptyPlaces() {
        List<BoardLayout.Row> rows = BoardLayout.rows(players(3), new UUID(9, 9), false);
        assertEquals(10, rows.size());
        assertEquals(1, rows.get(0).place());
        assertEquals("P2", rows.get(2).entry().name());
        assertNull(rows.get(3).entry());
        assertEquals(10, rows.get(9).place());
    }

    @Test
    void nearYouCentresOnTheViewer() {
        List<BoardLayout.Entry> all = players(50);
        List<BoardLayout.Row> rows = BoardLayout.rows(all, new UUID(0, 29), true);
        assertEquals(26, rows.get(0).place());
        assertTrue(rows.get(4).you(), "the viewer is 5th of the ten");
        assertEquals(30, rows.get(4).place());
        assertEquals(30, BoardLayout.placeOf(all, new UUID(0, 29)));
        // Near the top or bottom the window stays inside the list.
        assertEquals(1, BoardLayout.rows(all, new UUID(0, 1), true).get(0).place());
        assertEquals(41, BoardLayout.rows(all, new UUID(0, 49), true).get(0).place());
        // Not on the list: the top ten.
        assertEquals(1, BoardLayout.rows(all, new UUID(5, 5), true).get(0).place());
        assertEquals(0, BoardLayout.placeOf(all, new UUID(5, 5)));
    }

    @Test
    void widthsFollowMinecraftsFont() {
        assertEquals(6, BoardLayout.width('a', false));
        assertEquals(2, BoardLayout.width('i', false));
        assertEquals(3, BoardLayout.width('l', false));
        assertEquals(7, BoardLayout.width('a', true));
        assertEquals(4, BoardLayout.width(' ', true));
        assertEquals(6 + 2 + 6, BoardLayout.width("aia", false));
        assertEquals("....", BoardLayout.dots(9));
        assertEquals(".", BoardLayout.dots(-5));
    }

    @Test
    void minutesRoundUp() {
        assertEquals("1m", BoardsModule.minutes(0));
        assertEquals("18m", BoardsModule.minutes(17 * 60_000 + 1));
        assertEquals("1h 5m", BoardsModule.minutes(65 * 60_000));
    }
}
