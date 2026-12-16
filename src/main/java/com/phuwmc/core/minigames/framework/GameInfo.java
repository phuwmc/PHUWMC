package com.phuwmc.core.minigames.framework;

import java.util.List;

/**
 * How a game is shown: from the "games:" section of minigames.yml. A game listed there whose
 * code isn't in this build (a future game) is shown as coming soon and can't be joined.
 */
public record GameInfo(String id, String name, String icon, String material, List<String> description,
                       boolean enabled, int slot, int minPlayers, Results.Rewards rewards, List<Integer> partyCoins) {

    /** Without coins of its own for a Party Games session's places: party.yml's points are used. */
    public GameInfo(String id, String name, String icon, String material, List<String> description,
                    boolean enabled, int slot, int minPlayers, Results.Rewards rewards) {
        this(id, name, icon, material, description, enabled, slot, minPlayers, rewards, List.of());
    }

    /** What a place in this game pays in a Party Games session, or -1: party.yml's points decide. */
    public int partyCoins(int place) {
        if (partyCoins == null || partyCoins.isEmpty()) {
            return -1;
        }
        return place >= 1 && place <= partyCoins.size() ? Math.max(0, partyCoins.get(place - 1)) : 0;
    }
}
