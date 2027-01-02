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
 * bodies, the emergency button, meetings with a vote, three sabotages and the vents.)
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
                           int tasksEach, int shivCooldown, int shivFirst, Meeting meeting, Facility facility,
                           java.util.Map<String, String> sounds, int coinsPerTask, int coinsPerRightVote, int coinsPerElimination,
                           List<String> roomNames, boolean posts, Lighting lights, boolean sharedTasks) {

        static Settings from(Cfg c) {
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 10, 7200),
                    c.integer("saboteurs.one-up-to-players", 1, 100), c.integer("saboteurs.two-up-to-players", 1, 100),
                    c.bool("result.names-the-saboteurs"), c.integer("night-time", -1, 23_999), c.bool("locator-bar"),
                    c.integer("tasks.per-player", 0, 20), c.integer("shiv.cooldown-seconds", 0, 600), c.integer("shiv.first-after-seconds", 0, 600),
                    new Meeting(c.integer("meeting.intro-seconds", 1, 60), c.integer("meeting.discussion-seconds", 1, 600),
                            c.integer("meeting.voting-seconds", 3, 600), c.integer("meeting.result-seconds", 1, 60), c.bool("meeting.votes-are-shown"),
                            c.bool("meeting.ejection-shows-the-role"), c.integer("button.uses-per-player", 0, 20),
                            c.integer("button.first-after-seconds", 0, 600), c.integer("button.seconds-between-meetings", 0, 600),
                            c.integer("bodies.fresh-for-seconds", 0, 600), c.integer("bodies.recent-for-seconds", 0, 3600),
                            c.integer("rooms.trail-seconds", 1, 60)),
                    new Facility(c.bool("sabotages.enabled"), c.integer("sabotages.first-after-seconds", 0, 3600), c.integer("sabotages.seconds-between", 0, 3600),
                            c.integer("sabotages.power-failure.lasts-seconds", 3, 600), c.integer("sabotages.reactor-meltdown.seconds-to-fix", 5, 600),
                            c.integer("sabotages.reactor-meltdown.hold-seconds", 1, 30), c.integer("sabotages.door-lockdown.lasts-seconds", 1, 120),
                            c.integer("sabotages.door-lockdown.within-blocks", 1, 200), doorBlock(c), c.integer("vents.seconds-between-uses", 0, 120)),
                    readSounds(c), c.integer("coins.per-task", 0, 100_000), c.integer("coins.per-right-vote", 0, 100_000), c.integer("coins.per-elimination", 0, 100_000),
                    c.lines("rooms.names").stream().map(String::trim).toList(), c.bool("rooms.posts"),
                    new Lighting(c.bool("lights.on-in-a-match"), c.bool("lights.flicker"), c.integer("lights.seconds-between", 1, 600),
                            c.integer("lights.within-blocks", 2, 64), c.bool("lights.out-in-a-power-failure"), c.bool("lights.redstone-torches-flicker-in-a-power-failure")), c.bool("tasks.shared"));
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
                          int cooldown, int fresh, int recent, int trail) {
    }

    /**
     * The sabotages and the vents.
     *
     * @param firstAfter seconds from the start before the first sabotage
     * @param pause      seconds after one ends before the next
     * @param holdSeconds how close together the reactor panels must be pressed to count as held at once
     * @param doorRadius the doors within this many blocks of the Saboteur shut (the nearest one, if none is that close)
     */
    public record Facility(boolean enabled, int firstAfter, int pause, int powerSeconds, int meltdownSeconds, int holdSeconds, int doorSeconds,
                           int doorRadius, Material doorBlock, int ventSeconds) {
    }

    /**
     * The lamps of the facility.
     *
     * @param on      every redstone lamp and copper bulb in the arena is on during a match, powered or not
     * @param seconds about how often a light near each player flickers
     * @param within  how near
     */
    public record Lighting(boolean on, boolean flicker, int seconds, int within, boolean outInPowerFailure, boolean torches) {
    }

    /** The events that have a sound of their own (sounds: in sabotage.yml). */
    public static final List<String> SOUND_EVENTS = List.of("eliminated", "meeting", "task-done", "power-failure", "power-back", "meltdown-alarm", "reactor-safe", "doors-shut", "doors-open", "vent", "light-flicker");

    private static java.util.Map<String, String> readSounds(Cfg c) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        for (String event : SOUND_EVENTS) {
            out.put(event, c.string("sounds." + event).trim().toLowerCase(java.util.Locale.ROOT));
        }
        return java.util.Collections.unmodifiableMap(out);
    }

    private static Material doorBlock(Cfg c) {
        Material m = Material.matchMaterial(c.string("sabotages.door-lockdown.block").trim());
        if (m == null || !m.isBlock() || m.isAir()) {
            c.warn("sabotages.door-lockdown.block: \"" + c.string("sabotages.door-lockdown.block") + "\" is not a block. Using IRON_BARS.");
            return Material.IRON_BARS;
        }
        return m;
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
            // (what belongs to a console is asked for right after it)
            if (kind == TaskBoard.Kind.CODE) {
                groups.add(new ArenaRequirements.Group("code-key", 0, false, true));    // the nine buttons of a keypad, 1 to 9 (10 to 18: the second keypad)
            } else if (kind == TaskBoard.Kind.VALVE) {
                groups.add(new ArenaRequirements.Group("valve-wheel", 0, false, true)); // the three wheels of a valve console (4 to 6: the second)
            }
        }
        groups.add(new ArenaRequirements.Group("meeting", 0, false, true)); // where everyone is brought for a meeting (else the spawn)
        groups.add(new ArenaRequirements.Group("button", 0, false, true));  // the emergency button
        groups.add(new ArenaRequirements.Group("fix-power", 0, false, true));   // the Electrical panel that ends a power failure
        groups.add(new ArenaRequirements.Group("fix-reactor", 0, false, true)); // the reactor panels (two: held by two players at once)
        groups.add(new ArenaRequirements.Group("door", 0, false, true));        // two corner blocks per doorway
        groups.add(new ArenaRequirements.Group("vent", 0, false, true));        // pairs: 1 leads to 2, 3 to 4...
        groups.add(new ArenaRequirements.Group("room", 0, false, true));        // two corners per room, named in order by rooms: names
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
