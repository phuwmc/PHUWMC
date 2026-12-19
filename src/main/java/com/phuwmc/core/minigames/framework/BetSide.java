package com.phuwmc.core.minigames.framework;

import org.bukkit.Material;

/**
 * A side players can bet on in Party Games, for a game whose players are on teams or have roles
 * (Red team, Murderer, Hunters...). {@code key} is what {@link Match#betWinner()} returns when this
 * side wins; {@code name} is MiniMessage.
 */
public record BetSide(String key, String name, Material icon) {

    /** The two teams of a red-against-blue game. */
    public static final java.util.List<BetSide> RED_BLUE = java.util.List.of(
            new BetSide("red", "<#FF5555>Red team", Material.RED_WOOL),
            new BetSide("blue", "<#5599FF>Blue team", Material.BLUE_WOOL));
}
