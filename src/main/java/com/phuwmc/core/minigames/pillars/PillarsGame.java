package com.phuwmc.core.minigames.pillars;

import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.GameType;

import java.util.List;

/**
 * Pillars of Fortune, Solo: up to 8 players, each on their own pillar, random items on a
 * timer, last one alive wins. This class is what the framework needs to know about it; the
 * match itself is built in later stages.
 */
public final class PillarsGame implements GameType {

    public static final String ID = "pillars";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int defaultMinPlayers() {
        return 2;
    }

    @Override
    public int maxPlayers() {
        return 8;
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(
                // Where each player stands on top of their pillar.
                new ArenaRequirements.Group("pillar", 2, true, false),
                // Where each starting cage is built. Left out = the cage is built around the pillar point.
                new ArenaRequirements.Group("cage", 2, true, true)), true);
    }
}
