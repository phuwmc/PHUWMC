package com.phuwmc.core.minigames.framework;

import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;

/**
 * The locator bar (the row of dots above the hotbar that points at other players). In a game where
 * finding people is the game (Murder Mystery, Hunters vs Runners, Hide and Seek) it gives everyone away,
 * so a player of such a game is taken off everybody's bar while they play and put back afterwards.
 * Done per player (how far away they can be seen from), so the other games in the same world keep theirs.
 */
public final class Locator {

    private Locator() {
    }

    /** Off everyone's locator bar. */
    public static void hide(Player p) {
        AttributeInstance range = p.getAttribute(Attribute.WAYPOINT_TRANSMIT_RANGE);
        if (range != null) {
            range.setBaseValue(0.0);
        }
    }

    /** Back on the locator bar, as Minecraft has it. */
    public static void show(Player p) {
        AttributeInstance range = p.getAttribute(Attribute.WAYPOINT_TRANSMIT_RANGE);
        if (range != null && range.getBaseValue() != range.getDefaultValue()) {
            range.setBaseValue(range.getDefaultValue());
        }
    }
}
