package com.phuwmc.core.minigames.framework;

import java.util.List;

/**
 * How a game is shown: from the "games:" section of minigames.yml. A game listed there whose
 * code isn't in this build (a future game) is shown as coming soon and can't be joined.
 */
public record GameInfo(String id, String name, String icon, String material, List<String> description,
                       boolean enabled, int slot, int minPlayers, Results.Rewards rewards) {
}
