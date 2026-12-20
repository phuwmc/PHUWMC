package com.phuwmc.core.minigames.ladder;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.SimpleGame;

import java.util.List;

/**
 * King of the Ladder: everyone starts at the bottom of a ladder with 3 snowballs. Climb, knock the
 * others off, and the first to ring the bell at the top wins. Falling to your death (or out of the
 * arena) is out. Settings are in ladder.yml.
 */
public final class LadderGame extends SimpleGame<LadderGame.Settings> {

    public static final String ID = "ladder";

    /**
     * @param reach      how close (blocks, from the eyes) a player must be to ring the bell
     * @param fallDamage falls hurt (and can put a player out)
     * @param fireDamage lava, fire and magma burn (and can put a player out)
     * @param pvp        punches hurt and push
     */
    public record Settings(int startCountdown, int maxSeconds, int snowballs, double reach, boolean fallDamage, boolean pvp, boolean fireDamage) {

        static Settings from(Cfg c) {
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 30, 3600),
                    c.integer("snowballs", 0, 64), c.decimal("bell-reach", 1.0, 6.0), c.bool("fall-damage"), c.bool("pvp"), c.bool("fire-damage"));
        }
    }

    public LadderGame() {
        super(ID, Settings::from);
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("spawn", 1, false, false),
                new ArenaRequirements.Group("bell", 1, false, false)), true);
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new LadderMatch(minigames, this, arena);
    }
}
