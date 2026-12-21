package com.phuwmc.core.minigames.murder;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.SimpleGame;

import java.util.List;

/**
 * Murder Mystery: one secret Murderer with a sword that kills in one hit, one Detective with a bow
 * whose arrow kills the Murderer, and everyone else Innocent. Innocents pick up gold around the map;
 * 10 gold buys a wooden sword that knocks hard. The Murderer wins by killing everyone (or lasting
 * until the time is up), everyone else by killing the Murderer. Settings are in murder.yml.
 */
public final class MurderGame extends SimpleGame<MurderGame.Settings> {

    public static final String ID = "murder";

    /**
     * @param swordDelay    seconds before the Murderer gets their sword
     * @param reloadTicks   ticks the Detective waits between two shots
     * @param goldEvery     seconds between two gold ingots appearing
     * @param goldMax       most gold ingots lying around at once
     * @param goldNeeded    gold that buys the wooden sword
     * @param knockback     the wooden sword's Knockback level
     * @param murdererBonus coins for whoever kills the Murderer
     * @param misfireKills  whoever has the bow and shoots an Innocent dies instead
     */
    public record Settings(int startCountdown, int maxSeconds, int swordDelay, int reloadTicks, int goldEvery, int goldMax,
                           int goldNeeded, int knockback, long murdererBonus, boolean misfireKills, long murdererWins, long innocentsWin,
                           int nightTime, com.phuwmc.core.minigames.framework.Dread.Settings dread, boolean locatorBar) {

        static Settings from(Cfg c) {
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 60, 3600),
                    c.integer("murderer.sword-after-seconds", 0, 120), c.integer("detective.reload-ticks", 0, 400),
                    c.integer("gold.every-seconds", 1, 120), c.integer("gold.most-at-once", 0, 200), c.integer("gold.for-a-sword", 1, 64),
                    c.integer("gold.sword-knockback", 0, 10), c.integer("bonus-coins.kill-the-murderer", 0, 10_000),
                    c.bool("detective.shooting-an-innocent-kills-you"),
                    c.integer("bonus-coins.murderer-wins", 0, 10_000), c.integer("bonus-coins.innocents-win", 0, 10_000),
                    c.integer("night-time", -1, 23_999), com.phuwmc.core.minigames.framework.Dread.Settings.from(c, "creepy-sounds"), c.bool("locator-bar"));
        }
    }

    public MurderGame() {
        super(ID, Settings::from);
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("spawn", 1, false, false),
                new ArenaRequirements.Group("gold", 1, false, true)), true);
    }

    @Override
    public java.util.List<com.phuwmc.core.minigames.framework.BetSide> betSides() {
        return java.util.List.of(
                new com.phuwmc.core.minigames.framework.BetSide("murderer", "<#FF5555>Murderer", org.bukkit.Material.IRON_SWORD),
                new com.phuwmc.core.minigames.framework.BetSide("detective", "<#55E6FF>Detective", org.bukkit.Material.BOW),
                new com.phuwmc.core.minigames.framework.BetSide("innocents", "<#55FF55>Innocents", org.bukkit.Material.LIME_WOOL));
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new MurderMatch(minigames, this, arena);
    }
}
