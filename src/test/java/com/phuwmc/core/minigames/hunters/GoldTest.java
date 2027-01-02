package com.phuwmc.core.minigames.hunters;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GoldTest {

    @Test
    void aMatchWithFewerThanFivePlayersNeedsTwo() {
        assertEquals(2, HuntersGame.Settings.gold(2, 3, 5, 2));
        assertEquals(2, HuntersGame.Settings.gold(4, 3, 5, 2));
        assertEquals(3, HuntersGame.Settings.gold(5, 3, 5, 2));
        assertEquals(3, HuntersGame.Settings.gold(16, 3, 5, 2));
    }

    @Test
    void neverMoreThanUsualAndItCanBeSwitchedOff() {
        assertEquals(1, HuntersGame.Settings.gold(2, 1, 5, 2));
        assertEquals(3, HuntersGame.Settings.gold(2, 3, 0, 2));
    }
}
