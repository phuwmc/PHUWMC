package com.phuwmc.core.minigames.sniper;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.SimpleGame;

import java.util.List;

/**
 * Sniper Rifles: Red against Blue, bows only, and an arrow kills in one hit. The last team with
 * anyone standing wins the round; the first team to win two rounds wins. The third round, if it
 * comes to that, is played with a speed boost. Settings are in sniper.yml.
 */
public final class SniperGame extends SimpleGame<SniperGame.Settings> {

    public static final String ID = "sniper";

    /**
     * @param roundsToWin  rounds a team needs to win the match (2 = best of three)
     * @param roundSeconds the longest a round lasts; then the team with more players standing wins it
     * @param between      seconds between two rounds
     * @param finalSpeed   Speed level everyone has in the deciding round (0 = none)
     * @param replays      how many times a round that ends level is played again before the match is a draw
     * @param shotCooldown ticks between two shots of one player (0 = Minecraft's own)
     */
    public record Settings(int startCountdown, int maxSeconds, int roundsToWin, int roundSeconds, int between, int finalSpeed,
                           int replays, int shotCooldown) {

        static Settings from(Cfg c) {
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 60, 3600),
                    c.integer("rounds-to-win", 1, 5), c.integer("round-seconds", 15, 600), c.integer("seconds-between-rounds", 1, 30),
                    c.integer("final-round-speed", 0, 5), c.integer("level-round-replays", 0, 5), c.integer("shot-cooldown-ticks", 0, 200));
        }
    }

    public SniperGame() {
        super(ID, Settings::from);
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("red", 1, false, false),
                new ArenaRequirements.Group("blue", 1, false, false)), true);
    }

    @Override
    public java.util.List<com.phuwmc.core.minigames.framework.BetSide> betSides() {
        return com.phuwmc.core.minigames.framework.BetSide.RED_BLUE;
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new SniperMatch(minigames, this, arena);
    }
}
