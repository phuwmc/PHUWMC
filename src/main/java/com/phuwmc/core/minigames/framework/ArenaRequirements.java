package com.phuwmc.core.minigames.framework;

import java.util.List;

/**
 * What a game needs an arena to have, in the framework's own terms: groups of numbered points
 * (Pillars of Fortune: "pillar" 1-8 and "cage" 1-8; a future BedWars: "bed", "generator"...).
 * The arena system stores and checks points without knowing what a game does with them.
 */
public record ArenaRequirements(List<Group> groups, boolean needsBounds) {

    /**
     * One group of points.
     *
     * @param name      the name used in commands and files, e.g. "pillar"
     * @param minimum   how many the arena needs before a match can run in it
     * @param perPlayer true when each player needs one (an arena then holds as many players as it has points)
     * @param optional  true when the group may be left out altogether (the game has a fallback)
     */
    public record Group(String name, int minimum, boolean perPlayer, boolean optional) {
    }

    public Group group(String name) {
        for (Group g : groups) {
            if (g.name().equalsIgnoreCase(name)) {
                return g;
            }
        }
        return null;
    }
}
