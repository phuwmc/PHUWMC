package com.phuwmc.core.minigames.ctw;

import com.phuwmc.core.minigames.ctw.WoolRules.State;
import com.phuwmc.core.minigames.ctw.WoolRules.Team;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WoolRulesTest {

    private static final UUID RED_A = new UUID(0, 1), RED_B = new UUID(0, 2), BLUE_A = new UUID(0, 3), BLUE_B = new UUID(0, 4);

    @Test
    void onlyTheOtherTeamCanTakeAWoolAndOnlyOnePlayerCarriesIt() {
        WoolRules r = new WoolRules(3, 5);
        assertEquals(State.BASE, r.wool(Team.BLUE).state());
        assertFalse(r.take(Team.BLUE, BLUE_A, Team.BLUE), "your own wool can't be taken");
        assertTrue(r.take(Team.BLUE, RED_A, Team.RED));
        assertEquals(State.CARRIED, r.wool(Team.BLUE).state());
        assertEquals(RED_A, r.wool(Team.BLUE).carrier());
        assertFalse(r.take(Team.BLUE, RED_B, Team.RED), "two players can't hold the same wool");
        assertEquals(RED_A, r.wool(Team.BLUE).carrier());
        // The other wool is its own: Blue can take Red's meanwhile.
        assertTrue(r.take(Team.RED, BLUE_A, Team.BLUE));
        assertEquals(Team.BLUE, r.carriedBy(RED_A).owner());
        assertNull(r.carriedBy(RED_B));
    }

    @Test
    void aCaptureNeedsTheCarrierTheOtherTeamsWoolAndCountsOnce() {
        WoolRules r = new WoolRules(3, 5);
        assertEquals(-1, r.capture(Team.BLUE, RED_A, Team.RED), "nobody is carrying it: touching the base scores nothing");
        r.take(Team.BLUE, RED_A, Team.RED);
        assertEquals(-1, r.capture(Team.BLUE, RED_B, Team.RED), "a team mate who isn't carrying it can't score it");
        assertEquals(-1, r.capture(Team.BLUE, RED_A, Team.BLUE), "it can't be scored for its own team");
        assertEquals(1, r.capture(Team.BLUE, RED_A, Team.RED));
        assertEquals(-1, r.capture(Team.BLUE, RED_A, Team.RED), "the same wool can't be scored twice");
        assertEquals(1, r.score(Team.RED));
        assertEquals(0, r.score(Team.BLUE));
        assertEquals(1, r.captures(RED_A));
        // It is back at its base and can be taken again.
        assertEquals(State.BASE, r.wool(Team.BLUE).state());
        assertNull(r.wool(Team.BLUE).carrier());
        assertTrue(r.take(Team.BLUE, RED_B, Team.RED));
    }

    @Test
    void threeCapturesWinAndNothingCountsAfterThat() {
        WoolRules r = new WoolRules(3, 5);
        for (int i = 1; i <= 3; i++) {
            assertFalse(r.won(Team.RED));
            assertTrue(r.take(Team.BLUE, RED_A, Team.RED));
            assertEquals(i, r.capture(Team.BLUE, RED_A, Team.RED));
        }
        assertTrue(r.won(Team.RED));
        assertFalse(r.won(Team.BLUE));
        assertFalse(r.take(Team.BLUE, RED_A, Team.RED), "the winners can't take another");
        assertEquals(3, r.score(Team.RED));
    }

    @Test
    void aDroppedWoolCanBePickedUpOrGoesHomeAfterAWhile() {
        WoolRules r = new WoolRules(3, 5);
        assertFalse(r.drop(Team.BLUE), "nothing to drop while it is at its base");
        r.take(Team.BLUE, RED_A, Team.RED);
        assertTrue(r.drop(Team.BLUE));
        assertEquals(State.DROPPED, r.wool(Team.BLUE).state());
        assertNull(r.wool(Team.BLUE).carrier());
        assertEquals(-1, r.capture(Team.BLUE, RED_A, Team.RED), "a player who died with it can't score it");
        // A team mate picks it up where it lies.
        assertTrue(r.take(Team.BLUE, RED_B, Team.RED));
        assertTrue(r.drop(Team.BLUE));
        // Nobody touches it: back at its base after 30 seconds, not before.
        for (int s = 1; s < 30; s++) {
            assertFalse(r.dropSecond(Team.BLUE, 30), "second " + s);
        }
        assertEquals(29, r.wool(Team.BLUE).droppedFor());
        assertTrue(r.dropSecond(Team.BLUE, 30));
        assertEquals(State.BASE, r.wool(Team.BLUE).state());
        assertFalse(r.dropSecond(Team.BLUE, 30), "it isn't dropped any more");
        // Its own team sends it home; and 0 = it never goes home by itself.
        r.take(Team.BLUE, RED_A, Team.RED);
        r.drop(Team.BLUE);
        for (int s = 0; s < 500; s++) {
            assertFalse(r.dropSecond(Team.BLUE, 0));
        }
        assertTrue(r.home(Team.BLUE));
        assertFalse(r.home(Team.BLUE), "already there");
    }

    @Test
    void aPerfectRunIsEveryCaptureByOnePlayerInAMatchOfMoreThanFourOncePerPlayer() {
        WoolRules r = new WoolRules(3, 5);
        for (int i = 0; i < 2; i++) {
            r.take(Team.BLUE, RED_A, Team.RED);
            r.capture(Team.BLUE, RED_A, Team.RED);
            assertFalse(r.perfectRun(RED_A, 6), "not yet: " + (i + 1) + " of 3");
        }
        r.take(Team.BLUE, RED_A, Team.RED);
        r.capture(Team.BLUE, RED_A, Team.RED);
        assertFalse(r.perfectRun(RED_A, 4), "four players isn't more than four");
        assertTrue(r.perfectRun(RED_A, 5));
        assertFalse(r.perfectRun(RED_A, 5), "only once");
        assertTrue(r.hadPerfectRun(RED_A));
        assertFalse(r.hadPerfectRun(RED_B));

        // Two players sharing the captures: nobody has a perfect run.
        WoolRules shared = new WoolRules(3, 5);
        for (UUID who : new UUID[]{RED_A, RED_B, RED_A}) {
            shared.take(Team.BLUE, who, Team.RED);
            shared.capture(Team.BLUE, who, Team.RED);
        }
        assertTrue(shared.won(Team.RED));
        assertFalse(shared.perfectRun(RED_A, 10));
        assertFalse(shared.perfectRun(RED_B, 10));
    }

    @Test
    void theFirstBowKillIsClaimedOnceWhicheverTeam() {
        WoolRules r = new WoolRules(3, 5);
        assertTrue(r.claimFirstBowKill(BLUE_B));
        assertFalse(r.claimFirstBowKill(RED_A));
        assertFalse(r.claimFirstBowKill(BLUE_B));
        assertTrue(r.hasFirstBowKill(BLUE_B));
        assertFalse(r.hasFirstBowKill(RED_A));
    }

    @Test
    void aKitLineIsAnItemAndAnAmount() {
        assertEquals(new CtwGame.KitItem("IRON_SWORD", 1), CtwGame.KitItem.parse("IRON_SWORD"));
        assertEquals(new CtwGame.KitItem("ARROW", 64), CtwGame.KitItem.parse("  arrow   64 "));
        assertEquals(new CtwGame.KitItem("COOKED_BEEF", 32), CtwGame.KitItem.parse("minecraft:cooked_beef 32"));
        assertNull(CtwGame.KitItem.parse("ARROW lots"));
        assertNull(CtwGame.KitItem.parse("ARROW 0"));
        assertNull(CtwGame.KitItem.parse("ARROW 64 extra"));
        assertNull(CtwGame.KitItem.parse(""));
        assertNull(CtwGame.KitItem.parse("64 ARROW"));
    }
}
