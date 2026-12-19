package com.phuwmc.core.minigames.snowdown;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.SimpleGame;

import java.util.List;

/**
 * Snowdown: everyone for themselves, snowballs only. Every snowball that hits another player is a
 * point (and coins), as often as you like; fists do nothing. Whoever has the most hits when time
 * is up wins. Nobody is ever out. Settings are in snowdown.yml.
 */
public final class SnowdownGame extends SimpleGame<SnowdownGame.Settings> {

    public static final String ID = "snowdown";

    /**
     * @param snowballs   snowballs a player holds at most
     * @param unlimited   snowballs never run out: the stack is topped up after every throw
     * @param refill      without unlimited, snowballs given back each second, up to that
     * @param coinsPerHit coins for each hit (on top of the place a player finishes in)
     * @param maxPaidHits the most hits paid for in one match (0 = no limit)
     * @param knockback   a hit pushes the player hit, as a vanilla snowball does
     */
    public record Settings(int startCountdown, int maxSeconds, int snowballs, boolean unlimited, int refill, int coinsPerHit, int maxPaidHits,
                           boolean knockback) {

        static Settings from(Cfg c) {
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 20, 3600),
                    c.integer("snowballs.most", 1, 64), c.bool("snowballs.unlimited"), c.integer("snowballs.per-second", 0, 64),
                    c.integer("coins-per-hit", 0, 1000), c.integer("max-paid-hits", 0, 100000), c.bool("knockback"));
        }
    }

    public SnowdownGame() {
        super(ID, Settings::from);
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("spawn", 1, false, false)), true);
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new SnowdownMatch(minigames, this, arena);
    }
}
