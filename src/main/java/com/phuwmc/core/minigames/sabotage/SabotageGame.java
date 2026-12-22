package com.phuwmc.core.minigames.sabotage;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.BetSide;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.SimpleGame;
import org.bukkit.Material;

import java.util.List;

/**
 * Sabotage: the players are the Personnel of a facility, and one to three of them are secretly
 * Saboteurs. The Personnel win by finishing their work or by voting every Saboteur out; the
 * Saboteurs win by getting level with them, by a sabotage nobody stops, or when the time runs out.
 * Settings are in games/sabotage.yml. (So far: the match, the roles, the work, and the Saboteurs'
 * Shiv. Bodies, meetings and sabotages come in the next versions.)
 */
public final class SabotageGame extends SimpleGame<SabotageGame.Settings> {

    public static final String ID = "sabotage";

    /**
     * @param startCountdown seconds everyone is held while they read their role
     * @param oneUpTo        one Saboteur up to this many players
     * @param twoUpTo        two up to this many; three above
     * @param revealOnEnd    the result names the Saboteurs
     */
    public record Settings(int startCountdown, int maxSeconds, int oneUpTo, int twoUpTo, boolean revealOnEnd, int nightTime, boolean locatorBar,
                           int tasksEach, int shivCooldown, int shivFirst) {

        static Settings from(Cfg c) {
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 10, 7200),
                    c.integer("saboteurs.one-up-to-players", 1, 100), c.integer("saboteurs.two-up-to-players", 1, 100),
                    c.bool("result.names-the-saboteurs"), c.integer("night-time", -1, 23_999), c.bool("locator-bar"),
                    c.integer("tasks.per-player", 0, 20), c.integer("shiv.cooldown-seconds", 0, 600), c.integer("shiv.first-after-seconds", 0, 600));
        }
    }

    public SabotageGame() {
        super(ID, Settings::from);
    }

    /** Fewer than five can't be played: four Personnel and one Saboteur. */
    @Override
    public int defaultMinPlayers() {
        return 5;
    }

    @Override
    public ArenaRequirements requirements() {
        List<ArenaRequirements.Group> groups = new java.util.ArrayList<>();
        groups.add(new ArenaRequirements.Group("spawn", 1, false, false));
        for (TaskBoard.Kind kind : TaskBoard.Kind.values()) {
            groups.add(new ArenaRequirements.Group(kind.group, 0, false, true)); // where each kind of work is done
        }
        return new ArenaRequirements(groups, true);
    }

    @Override
    public List<BetSide> betSides() {
        return List.of(new BetSide("personnel", "<white>Personnel", Material.IRON_PICKAXE),
                new BetSide("saboteurs", "<#FFAA00>Saboteurs", Material.TNT));
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new SabotageMatch(minigames, this, arena);
    }
}
