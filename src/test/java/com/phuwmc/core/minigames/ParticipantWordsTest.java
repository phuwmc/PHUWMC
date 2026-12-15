package com.phuwmc.core.minigames;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** "participant" for exactly one, "participants" for any other number; the words come from minigames.yml. */
class ParticipantWordsTest {

    @Test
    void oneAndEveryOtherNumber() {
        assertEquals("participant", MinigamesModule.participantWord(1, "participant", "participants"));
        assertEquals("participants", MinigamesModule.participantWord(0, "participant", "participants"));
        assertEquals("participants", MinigamesModule.participantWord(2, "participant", "participants"));
        assertEquals("player", MinigamesModule.participantWord(1, "player", "players"));
        assertEquals("players", MinigamesModule.participantWord(7, "player", "players"));
    }
}
