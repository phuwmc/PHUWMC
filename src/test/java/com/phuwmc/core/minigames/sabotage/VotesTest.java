package com.phuwmc.core.minigames.sabotage;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class VotesTest {

    private static final UUID A = UUID.randomUUID(), B = UUID.randomUUID(), C = UUID.randomUUID(), D = UUID.randomUUID(), E = UUID.randomUUID();

    private static Map<UUID, UUID> votes(UUID... pairs) {
        Map<UUID, UUID> m = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put(pairs[i], pairs[i + 1]);
        }
        return m;
    }

    @Test
    void theMostVotesIsEjected() {
        assertEquals(D, Votes.ejected(votes(A, D, B, D, C, D, D, A)));
        assertEquals(3, Votes.votesFor(votes(A, D, B, D, C, D, D, A), D));
    }

    @Test
    void aTieEjectsNobody() {
        assertNull(Votes.ejected(votes(A, C, B, C, C, A, D, A)));
    }

    @Test
    void asManySkipsAsTheMostVotesEjectsNobody() {
        assertNull(Votes.ejected(votes(A, null, B, null, C, D, D, E)));
        assertNull(Votes.ejected(votes(A, null, B, null, C, D, E, D)), "two skips against two votes");
        assertEquals(D, Votes.ejected(votes(A, null, B, D, C, D, E, D)), "three votes beat one skip");
    }

    @Test
    void nobodyVotingEjectsNobody() {
        assertNull(Votes.ejected(new HashMap<>()));
        assertNull(Votes.ejected(votes(A, null)));
    }

    @Test
    void aBodyTellsLessWithTime() {
        assertEquals(Votes.Evidence.FRESH, Votes.evidence(4, 15, 40));
        assertEquals(Votes.Evidence.FRESH, Votes.evidence(15, 15, 40));
        assertEquals(Votes.Evidence.RECENT, Votes.evidence(16, 15, 40));
        assertEquals(Votes.Evidence.COLD, Votes.evidence(41, 15, 40));
    }
}
