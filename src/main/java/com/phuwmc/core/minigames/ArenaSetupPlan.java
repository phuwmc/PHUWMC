package com.phuwmc.core.minigames;

import com.phuwmc.core.minigames.framework.ArenaRequirements;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * What the arena guide (/minigames setup) asks for next. No server needed: the steps follow from what
 * the game needs of an arena ({@link ArenaRequirements}) and what the arena already has.
 * <p>
 * The order is always: two corners of the box, then each kind of point the game has, one point at a
 * time, then saving the blocks.
 */
final class ArenaSetupPlan {

    private ArenaSetupPlan() {
    }

    enum Kind { CORNER1, CORNER2, POINT, FINISH }

    /**
     * One step.
     *
     * @param group    the kind of point (POINT steps), else null
     * @param number   the number of the point being asked for
     * @param have     how many points of this kind are set
     * @param need     how many the game needs at least
     * @param most     how many it can take
     * @param optional the whole kind may be left out
     * @param text     what to do, in words
     * @param index    this step's place among the stages (1 = first corner), and {@code of} how many
     */
    record Step(Kind kind, String group, int number, int have, int need, int most, boolean optional, String text, int index, int of) {

        /** Whether the guide may go on to the next kind of point from here. */
        boolean mayGoOn() {
            return kind == Kind.POINT && (optional || have >= need);
        }
    }

    /** What to do for one point of a kind, and how many points that kind takes (0 = as many as wanted). */
    record Hint(String text, int exact) {
    }

    private static final Map<String, Hint> HINTS = Map.ofEntries(
            Map.entry("sumo.spawn", new Hint("stand where player <n> starts, facing the middle of the ring", 0)),
            Map.entry("pillars.pillar", new Hint("stand on top of pillar <n>, where its player starts", 0)),
            Map.entry("pillars.cage", new Hint("stand where the cage of player <n> should be", 0)),
            Map.entry("buildbattle.plot", new Hint("select the floor of plot <n> with the WorldEdit wand (left-click one corner of the floor,"
                    + " right-click the opposite corner)", 0)),
            Map.entry("blockparty.floor", new Hint("stand ON the dance floor at corner <n> of it (the two corners are opposite each other)", 2)),
            Map.entry("turfwars.floor", new Hint("stand ON the playing floor at corner <n> of it (the two corners are opposite each other)", 2)),
            Map.entry("turfwars.red", new Hint("stand where Red players appear", 0)),
            Map.entry("turfwars.blue", new Hint("stand where Blue players appear", 0)),
            Map.entry("sniper.red", new Hint("stand where Red players start", 0)),
            Map.entry("sniper.blue", new Hint("stand where Blue players start", 0)),
            Map.entry("ctw.red", new Hint("stand where Red players appear", 0)),
            Map.entry("ctw.blue", new Hint("stand where Blue players appear", 0)),
            Map.entry("ctw.redwool", new Hint("stand IN the spot where Red's wool block should sit (on Red's island)", 1)),
            Map.entry("ctw.bluewool", new Hint("stand IN the spot where Blue's wool block should sit (on Blue's island)", 1)),
            Map.entry("ctw.redmonument", new Hint("stand IN spot <n> of the three where Red places captured wool", 3)),
            Map.entry("ctw.bluemonument", new Hint("stand IN spot <n> of the three where Blue places captured wool", 3)),
            Map.entry("slimewalls.floor", new Hint("stand on the platform (its height is the floor)", 1)),
            Map.entry("colourrun.platform", new Hint("fly to where the MIDDLE of the platform should be, at the height players stand on it", 1)),
            Map.entry("ladder.spawn", new Hint("stand where players start, on the pad at the bottom", 0)),
            Map.entry("ladder.bell", new Hint("stand right by the bell at the top", 1)),
            Map.entry("hide.spawn", new Hint("stand where the Hiders start", 0)),
            Map.entry("hide.seeker", new Hint("stand where the Seekers start and are held", 0)),
            Map.entry("hunters.spawn", new Hint("stand where the Runners start, all together (one point is enough), on one side of the maze", 0)),
            Map.entry("hunters.hunter", new Hint("stand where the Stalker appears (or the Hunters start): the far side of the maze from where the Runners start", 0)),
            Map.entry("hunters.wall", new Hint("moving walls: right-click one corner block of a wall section that should open and close, then the"
                    + " opposite corner block. Every two clicks make one wall (this is click <n>); /minigames setup next when you have enough", 0)),
            Map.entry("hunters.view", new Hint("stand in your viewing area over the maze, where players who are out should appear (leave this out"
                    + " and they fly around the maze instead)", 0)),
            Map.entry("hunters.gold", new Hint("stand where a gold block can be (only needed if the arena has no yellow concrete markers)", 0)),
            Map.entry("sabotage.spawn", new Hint("stand where the players start, in the Central Hub", 0)),
            Map.entry("sabotage.meeting", new Hint("stand where player <n> stands in a meeting, round the table. /minigames setup next when you have enough"
                    + " (with none, meetings are held at the spawn)", 0)),
            Map.entry("sabotage.button", new Hint("right-click the emergency button: the block players click to call a meeting", 1)),
            Map.entry("sabotage.task-power", new Hint("Restore Power: right-click generator <n> (a block players will click). Three or more, in different rooms", 0)),
            Map.entry("sabotage.task-reactor", new Hint("Reactor Calibration: right-click console <n>, the block players click to start it", 0)),
            Map.entry("sabotage.task-data", new Hint("Data Transfer: right-click terminal <n>. Two or more, in different rooms: a drive is carried from one to another", 0)),
            Map.entry("sabotage.task-wiring", new Hint("Electrical Repair: right-click panel <n>", 0)),
            Map.entry("sabotage.task-code", new Hint("Security Verification: right-click keypad <n>", 0)),
            Map.entry("sabotage.task-valve", new Hint("Oxygen Regulation: right-click valve console <n>", 0)),
            Map.entry("sabotage.code-key", new Hint("A real keypad (optional): right-click its nine buttons in order, 1 to 9 (this is click <n>). They belong to keypad 1;"
                    + " clicks 10 to 18 are keypad 2's. With all nine marked, players press the real buttons instead of a menu", 0)),
            Map.entry("sabotage.valve-wheel", new Hint("Real valve wheels (optional): right-click the three wheels of valve console 1 (this is click <n>); clicks 4 to 6 are console 2's."
                    + " With all three marked, players turn the real wheels instead of a menu", 0)),
            Map.entry("sabotage.fix-power", new Hint("Power Failure: right-click the Electrical panel that brings the lights back (with none, a power failure only ends by itself)", 0)),
            Map.entry("sabotage.fix-reactor", new Hint("Reactor Meltdown: right-click reactor panel <n>. Mark two, a few blocks apart: two players must hold them at once."
                    + " With none, there is no meltdown", 0)),
            Map.entry("sabotage.door", new Hint("Door Lockdown: right-click one corner block of a doorway, then the opposite corner (this is click <n>; up to 5 by 5, 2 thick)."
                    + " The empty space between them fills while a door is shut", 0)),
            Map.entry("sabotage.vent", new Hint("Vents, for Saboteurs only: right-click a vent block, then the one it leads to (this is click <n>; 1 and 2 are a pair, 3 and 4...)", 0)),
            Map.entry("sabotage.room", new Hint("Rooms: right-click a block in one bottom corner of a room, then one in the opposite top corner (this is click <n>)."
                    + " Clicks 1 and 2 are the first name in rooms: names (games/sabotage.yml), 3 and 4 the second, and so on", 0)),
            Map.entry("murder.spawn", new Hint("stand where a player starts (several, spread over the map)", 0)),
            Map.entry("murder.gold", new Hint("stand where gold can appear (as many places as you like)", 0)),
            Map.entry("trytodeath.anvil", new Hint("stand high up over the spot where anvils fall from", 0)),
            Map.entry("trytodeath.bee", new Hint("stand where angry bees come out", 0)),
            Map.entry("trytodeath.lightning", new Hint("stand where lightning strikes", 0)));

    static Hint hint(String game, String group) {
        Hint h = HINTS.get(game + "." + group);
        if (h != null) {
            return h;
        }
        return group.equals("spawn") ? new Hint("stand where a player starts, facing the way they should look", 0)
                : new Hint("stand where " + group + " <n> goes", 0);
    }

    /** The kinds of point the guide asks for. Build Battle's two floor corners come with the plot itself. */
    static List<ArenaRequirements.Group> groups(ArenaRequirements req) {
        List<ArenaRequirements.Group> out = new ArrayList<>();
        for (ArenaRequirements.Group g : req.groups()) {
            if (!g.name().equals("floorfrom") && !g.name().equals("floorto")) {
                out.add(g);
            }
        }
        return out;
    }

    /** How many points a kind can take: one per player, a fixed number, or up to 64. */
    static int most(String game, ArenaRequirements.Group g, int maxPlayers) {
        int exact = hint(game, g.name()).exact();
        return g.perPlayer() ? Math.max(1, maxPlayers) : exact > 0 ? exact : 64;
    }

    /** The lowest number from 1 that isn't set yet. */
    static int firstFree(Set<Integer> set) {
        int n = 1;
        while (set.contains(n)) {
            n++;
        }
        return n;
    }

    /**
     * The step the guide is on.
     *
     * @param groupIndex which kind of point the admin has got to (kinds before it are done or were skipped)
     * @param points     the numbers already set of a kind
     */
    static Step step(String game, ArenaRequirements req, int maxPlayers, boolean corner1, boolean corner2, int groupIndex,
                     Function<String, Set<Integer>> points) {
        List<ArenaRequirements.Group> groups = groups(req);
        int of = 2 + groups.size() + 1;
        if (!corner1) {
            return new Step(Kind.CORNER1, null, 1, 0, 1, 1, false,
                    "left-click the block at one bottom corner of the arena", 1, of);
        }
        if (!corner2) {
            return new Step(Kind.CORNER2, null, 2, 0, 1, 1, false,
                    "left-click the block at the opposite corner, at the top: the box between the two is the arena", 2, of);
        }
        for (int i = Math.max(0, groupIndex); i < groups.size(); i++) {
            ArenaRequirements.Group g = groups.get(i);
            Set<Integer> set = points.apply(g.name());
            int most = most(game, g, maxPlayers);
            if (set.size() >= most) {
                continue; // full: nothing more to ask
            }
            int n = firstFree(set);
            int need = g.optional() ? 0 : Math.max(1, g.minimum());
            return new Step(Kind.POINT, g.name(), n, set.size(), need, most, g.optional(),
                    hint(game, g.name()).text().replace("<n>", String.valueOf(n)), 3 + i, of);
        }
        return new Step(Kind.FINISH, null, 0, 0, 0, 0, false, "saving the arena's blocks", of, of);
    }

    /** Where an unfinished arena is picked up again: the first kind of point that still needs some (or the end). */
    static int resumeAt(String game, ArenaRequirements req, boolean open, Function<String, Set<Integer>> points) {
        List<ArenaRequirements.Group> groups = groups(req);
        for (int i = 0; i < groups.size(); i++) {
            ArenaRequirements.Group g = groups.get(i);
            if (!g.optional() && points.apply(g.name()).size() < Math.max(1, g.minimum())) {
                return i;
            }
        }
        if (open) {
            return groups.size();
        }
        // Nothing it must have is missing, but it was never finished: the last kind that was being marked, so none after it is missed.
        int last = 0;
        for (int i = 0; i < groups.size(); i++) {
            if (!points.apply(groups.get(i).name()).isEmpty()) {
                last = i;
            }
        }
        return last;
    }

    /** The index of a kind of point among the ones the guide asks for (-1 = not one of them). */
    static int indexOf(ArenaRequirements req, String group) {
        List<ArenaRequirements.Group> groups = groups(req);
        for (int i = 0; i < groups.size(); i++) {
            if (groups.get(i).name().equalsIgnoreCase(group)) {
                return i;
            }
        }
        return -1;
    }
}
