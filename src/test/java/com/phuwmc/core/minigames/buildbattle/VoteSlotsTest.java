package com.phuwmc.core.minigames.buildbattle;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VoteSlotsTest {

    @Test
    void voteItemsSitInTheMiddleOfTheHotbar() {
        assertEquals(4, BuildBattleMatch.first(1), "one paper: the middle slot");
        assertEquals(3, BuildBattleMatch.first(3), "three: slots 4 to 6");
        assertEquals(2, BuildBattleMatch.first(5), "five: slots 3 to 7");
        assertEquals(1, BuildBattleMatch.first(6), "six ratings: slots 2 to 7");
        assertEquals(0, BuildBattleMatch.first(9));
        assertEquals(0, BuildBattleMatch.first(12));
    }
}
