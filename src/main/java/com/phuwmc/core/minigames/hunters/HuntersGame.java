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
     */
    public record Settings(int startCountdown, int maxSeconds, int headStart, int goldNeeded, int revealEvery, int revealFor,
                           int hunterSpeed, double damage, int playersPerHunter, long goldCoins) {

        static Settings from(Cfg c) {
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 60, 3600),
                    c.integer("head-start-seconds", 0, 120), c.integer("gold-blocks", 1, 20), c.integer("reveal.every-seconds", 5, 600),
                    c.integer("reveal.seconds", 1, 60), c.integer("hunter.speed", 0, 5), c.decimal("hunter.damage", 1.0, 1000.0),
                    c.integer("hunter.one-per-players", 2, 100), c.integer("bonus-coins.per-gold-block", 0, 10_000));
        }
    }

    public HuntersGame() {
        super(ID, Settings::from);
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("spawn", 1, false, false),
                new ArenaRequirements.Group("gold", 1, false, false)), true);
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new HuntersMatch(minigames, this, arena);
    }
}
