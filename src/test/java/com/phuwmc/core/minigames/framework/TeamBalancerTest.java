package com.phuwmc.core.minigames.framework;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TeamBalancerTest {

    private final Map<UUID, String> party = new HashMap<>();
    private final List<UUID> players = new ArrayList<>();

    /** Adds players: each argument is a party's size, 1 = someone on their own. */
    private void join(int... sizes) {
        for (int size : sizes) {
            String name = size == 1 ? null : "party" + players.size();
            for (int i = 0; i < size; i++) {
                UUID id = new UUID(0, players.size() + 1);
                players.add(id);
                if (name != null) {
                    party.put(id, name);
                }
            }
        }
    }

    private int[] sizes(Map<UUID, Integer> teams) {
        int[] n = new int[2];
        teams.values().forEach(t -> n[t]++);
        return n;
    }

    /** How many of the members of the party that starts at this player are on each side. */
    private int[] split(Map<UUID, Integer> teams, int firstPlayer) {
        String name = party.get(players.get(firstPlayer));
        int[] n = new int[2];
        for (UUID id : players) {
            if (name.equals(party.get(id))) {
                n[teams.get(id)]++;
            }
        }
        return n;
    }

    private Map<UUID, Integer> assign(boolean keep, int difference) {
        return TeamBalancer.assign(players, party::get, 2, keep, difference);
    }

    @Test
    void playersOnTheirOwnTakeTurnsAndTheFirstIsOnTheFirstTeam() {
        join(1, 1, 1, 1, 1);
        Map<UUID, Integer> teams = assign(true, 1);
        assertEquals(List.of(0, 1, 0, 1, 0), new ArrayList<>(teams.values()));
    }

    @Test
    void fourFriendsOfEightStayTogether() {
        join(1, 4, 1, 1, 1);
        Map<UUID, Integer> teams = assign(true, 1);
        assertEquals(4, sizes(teams)[0]);
        assertEquals(4, sizes(teams)[1]);
        int[] friends = split(teams, 1);
        assertTrue(friends[0] == 4 || friends[1] == 4, "the party of four is on one side");
    }

    @Test
    void fourFriendsOfSixAreSplitTwoAndTwoRatherThanFillingOneSide() {
        join(4, 1, 1);
        Map<UUID, Integer> teams = assign(true, 1);
        assertEquals(3, sizes(teams)[0]);
        assertEquals(3, sizes(teams)[1]);
        int[] friends = split(teams, 0);
        assertEquals(2, friends[0]);
        assertEquals(2, friends[1]);
    }

    @Test
    void aBiggerDifferenceCanBeAllowedToKeepAPartyWhole() {
        join(4, 1, 1);
        Map<UUID, Integer> teams = assign(true, 2);
        int[] friends = split(teams, 0);
        assertTrue(friends[0] == 4 || friends[1] == 4);
        assertEquals(4, Math.max(sizes(teams)[0], sizes(teams)[1]));
        assertEquals(2, Math.min(sizes(teams)[0], sizes(teams)[1]));
    }

    @Test
    void severalPartiesEachStayTogetherWhenTheSidesCanStillBeEven() {
        join(3, 2, 2, 1);
        Map<UUID, Integer> teams = assign(true, 1);
        assertEquals(4, sizes(teams)[0]);
        assertEquals(4, sizes(teams)[1]);
        for (int first : new int[]{0, 3, 5}) {
            int[] s = split(teams, first);
            assertTrue(s[0] == 0 || s[1] == 0, "party starting at player " + first + " is together: " + s[0] + "/" + s[1]);
        }
    }

    @Test
    void theSidesNeverDifferByMoreThanOneWhateverThePartiesAre() {
        int[][] cases = {{2}, {3}, {5, 1}, {2, 2, 2}, {7, 1}, {8, 8}, {3, 3, 3}, {6, 5, 4}, {2, 1, 1, 1}, {16}, {1}, {9, 2, 2, 2}};
        for (int[] c : cases) {
            players.clear();
            party.clear();
            join(c);
            Map<UUID, Integer> teams = assign(true, 1);
            int[] n = sizes(teams);
            assertEquals(players.size(), n[0] + n[1]);
            assertTrue(Math.abs(n[0] - n[1]) <= 1, java.util.Arrays.toString(c) + " gave " + n[0] + " v " + n[1]);
        }
    }

    @Test
    void aPartyThatHasToBeSplitIsSplitEvenly() {
        join(7, 1);
        Map<UUID, Integer> teams = assign(true, 1);
        int[] friends = split(teams, 0);
        assertEquals(1, Math.abs(friends[0] - friends[1]), "7 friends go 4 and 3, not 4 and 3 by chance: " + friends[0] + "/" + friends[1]);
        assertEquals(4, sizes(teams)[0]);
        assertEquals(4, sizes(teams)[1]);
    }

    @Test
    void withPartiesOffPlayersJustTakeTurns() {
        join(4, 1, 1);
        Map<UUID, Integer> teams = assign(false, 1);
        assertEquals(List.of(0, 1, 0, 1, 0, 1), new ArrayList<>(teams.values()));
    }
}
