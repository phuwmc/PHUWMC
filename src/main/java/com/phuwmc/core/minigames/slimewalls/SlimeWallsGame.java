package com.phuwmc.core.minigames.slimewalls;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.SimpleGame;
import org.bukkit.Material;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Slime Walls: walls of slime blocks slide across a flat platform, one after another, each with
 * holes in it. Stand in a hole and the wall passes over you; anyone it touches is pushed off and is
 * out. The walls get faster, their holes fewer and smaller, and later walls come from any side.
 * Every few walls a random event (speed, slowness, jump boost, blindness, a double wall, a
 * crumbling platform, snowballs, a wall from behind) shakes things up. Last one standing wins;
 * the number of walls each player survives is their score (their record is the best one).
 * Settings are in slimewalls.yml.
 */
public final class SlimeWallsGame extends SimpleGame<SlimeWallsGame.Settings> {

    public static final String ID = "slimewalls";

    /** Every random event, in the order slimewalls.yml lists them. */
    static final List<String> EVENTS = List.of("speed", "slowness", "jump", "blindness", "double", "shrink", "snowballs", "reverse");

    public record Settings(int startCountdown, int maxSeconds, Material block, int height, double speedStart, double speedGrowth,
                           double speedTop, double pauseSeconds, Wall.Side firstSide, int anySideFrom, int holesStart, int holesFewerEvery,
                           int holesMin, int holeWidthStart, int holeNarrowerEvery, int eventEvery, Set<String> events, int outBelow) {

        static Settings from(Cfg c) {
            Material block = Material.matchMaterial(c.string("wall.block").trim().toUpperCase(Locale.ROOT));
            if (block == null || !block.isBlock() || !block.isSolid()) {
                c.warn("wall.block: \"" + c.string("wall.block") + "\" is not a solid block. Using SLIME_BLOCK.");
                block = Material.SLIME_BLOCK;
            }
            Wall.Side first;
            try {
                first = Wall.Side.valueOf(c.string("walls.first-side").trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                c.warn("walls.first-side: \"" + c.string("walls.first-side") + "\" is not west, east, north or south. Using west.");
                first = Wall.Side.WEST;
            }
            Set<String> events = new LinkedHashSet<>();
            for (String e : EVENTS) {
                if (c.bool("events." + e)) {
                    events.add(e);
                }
            }
            double start = c.decimal("speed.start", 0.25, 10.0);
            return new Settings(c.integer("start-countdown-seconds", 3, 60), c.integer("max-seconds", 30, 3600), block,
                    c.integer("wall.height", 2, 8), start, c.decimal("speed.growth", 1.0, 2.0),
                    Math.max(start, c.decimal("speed.top", 0.25, 10.0)), c.decimal("walls.pause-seconds", 0.0, 30.0), first,
                    c.integer("walls.any-side-from", 1, 1000), c.integer("holes.start", 1, 10), c.integer("holes.fewer-every", 1, 100),
                    c.integer("holes.least", 1, 10), c.integer("holes.width-start", 1, 10), c.integer("holes.narrower-every", 1, 100),
                    c.integer("events.every", 0, 100), Set.copyOf(events), c.integer("out-below-blocks", 1, 64));
        }
    }

    public SlimeWallsGame() {
        super(ID, Settings::from);
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("floor", 1, false, false)), true);
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new SlimeWallsMatch(minigames, this, arena);
    }
}
