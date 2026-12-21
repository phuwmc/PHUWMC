package com.phuwmc.core.minigames.hunters;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.SimpleGame;

import java.util.List;

/**
 * Hunters vs Runners: everyone starts in the middle of a maze. The Runners get a head start to
 * find gold blocks (3 of 9 possible places, picked each match); the Hunter, fast and armoured,
 * must catch them all first. Every 30 seconds the Runners glow for a moment. Settings are in
 * hunters.yml.
 */
public final class HuntersGame extends SimpleGame<HuntersGame.Settings> {

    public static final String ID = "hunters";

    /**
     * @param headStart   seconds the Hunter is held while the Runners run
     * @param goldNeeded  gold blocks the Runners must find (each match picks this many of the gold points)
     * @param revealEvery seconds between two times the Runners glow
     * @param revealFor   how long they glow
     * @param hunterSpeed the Hunter's Speed level
     * @param damage      a Hunter's hit (20 = one hit kills)
     * @param playersPerHunter one Hunter per this many players (at least one)
     * @param goldCoins   coins on top for each gold block a Runner finds
     * @param marker      the block that marks a place gold can be: gold goes on top of it
     * @param cover       what goes on top of the marker blocks that get no gold this match
     */
    public record Settings(int startCountdown, int maxSeconds, int headStart, int goldNeeded, int revealEvery, int revealFor,
                           int hunterSpeed, double damage, int playersPerHunter, long goldCoins,
                           org.bukkit.Material marker, org.bukkit.Material cover, int nightTime,
                           com.phuwmc.core.minigames.framework.Dread.Settings dread, boolean locatorBar) {

        static Settings from(Cfg c) {
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 60, 3600),
                    c.integer("head-start-seconds", 0, 120), c.integer("gold-blocks", 1, 20), c.integer("reveal.every-seconds", 5, 600),
                    c.integer("reveal.seconds", 1, 60), c.integer("hunter.speed", 0, 5), c.decimal("hunter.damage", 1.0, 1000.0),
                    c.integer("hunter.one-per-players", 2, 100), c.integer("bonus-coins.per-gold-block", 0, 10_000),
                    block(c, "gold-places.marker", org.bukkit.Material.YELLOW_CONCRETE), block(c, "gold-places.others-get", org.bukkit.Material.STONE),
                    c.integer("night-time", -1, 23_999), com.phuwmc.core.minigames.framework.Dread.Settings.from(c, "creepy-sounds"), c.bool("locator-bar"));
        }

        private static org.bukkit.Material block(Cfg c, String path, org.bukkit.Material fallback) {
            org.bukkit.Material m = org.bukkit.Material.matchMaterial(c.string(path).trim());
            if (m == null || !m.isBlock()) {
                c.warn(path + ": \"" + c.string(path) + "\" is not a block. Using " + fallback.name() + ".");
                return fallback;
            }
            return m;
        }
    }

    public HuntersGame() {
        super(ID, Settings::from);
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("spawn", 1, false, false),
                new ArenaRequirements.Group("gold", 0, false, true), new ArenaRequirements.Group("hunter", 0, false, true)), true);
    }

    @Override
    public java.util.List<com.phuwmc.core.minigames.framework.BetSide> betSides() {
        return java.util.List.of(
                new com.phuwmc.core.minigames.framework.BetSide("hunters", "<#FF5555>Hunters", org.bukkit.Material.IRON_SWORD),
                new com.phuwmc.core.minigames.framework.BetSide("runners", "<#55FF55>Runners", org.bukkit.Material.FEATHER));
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new HuntersMatch(minigames, this, arena);
    }
}
