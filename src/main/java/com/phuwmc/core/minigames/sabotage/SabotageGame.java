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
 * Settings are in games/sabotage.yml. (So far: the match, the roles, the work, the Saboteurs' Shiv,
 * bodies, the emergency button and meetings with a vote. Sabotages come in the next versions.)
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
                           int tasksEach, int shivCooldown, int shivFirst, Meeting meeting) {

        static Settings from(Cfg c) {
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 10, 7200),
                    c.integer("saboteurs.one-up-to-players", 1, 100), c.integer("saboteurs.two-up-to-players", 1, 100),
                    c.bool("result.names-the-saboteurs"), c.integer("night-time", -1, 23_999), c.bool("locator-bar"),
                    c.integer("tasks.per-player", 0, 20), c.integer("shiv.cooldown-seconds", 0, 600), c.integer("shiv.first-after-seconds", 0, 600),
                    new Meeting(c.integer("meeting.intro-seconds", 1, 60), c.integer("meeting.discussion-seconds", 1, 600),
                            c.integer("meeting.voting-seconds", 3, 600), c.integer("meeting.result-seconds", 1, 60), c.bool("meeting.votes-are-shown"),
                            c.bool("meeting.ejection-shows-the-role"), c.integer("button.uses-per-player", 0, 20),
                            c.integer("button.first-after-seconds", 0, 600), c.integer("button.seconds-between-meetings", 0, 600),
                            c.integer("bodies.fresh-for-seconds", 0, 600), c.integer("bodies.recent-for-seconds", 0, 3600)));
        }
    }

    /**
     * Meetings, the emergency button and what a body tells.
     *
     * @param votesPublic the result lists who voted for whom
     * @param revealsRole the result says which side the ejected player was on
     * @param callsEach   how often each player may press the emergency button in a match
     * @param firstAfter  seconds from the start before the button works
     * @param cooldown    seconds after a meeting before the button works again
     * @param fresh       a body reported within this many seconds is "still warm"; within {@code recent}, "a little while ago"
     */
    public record Meeting(int intro, int discussion, int voting, int result, boolean votesPublic, boolean revealsRole, int callsEach, int firstAfter,
                          int cooldown, int fresh, int recent) {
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
        groups.add(new ArenaRequirements.Group("meeting", 0, false, true)); // where everyone is brought for a meeting (else the spawn)
        groups.add(new ArenaRequirements.Group("button", 0, false, true));  // the emergency button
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
