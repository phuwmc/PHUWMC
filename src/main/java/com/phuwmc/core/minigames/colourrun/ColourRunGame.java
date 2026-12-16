package com.phuwmc.core.minigames.colourrun;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.Match;
import com.phuwmc.core.minigames.framework.SimpleGame;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Colour Run: everyone starts on a small platform over the void. After a short wait it starts to
 * slide, one block at a time, faster and faster, and turns a new way every few seconds without
 * warning. Fall off and you are out; the last one left wins. Settings are in colourrun.yml.
 */
public final class ColourRunGame extends SimpleGame<ColourRunGame.Settings> {

    public static final String ID = "colourrun";

    /**
     * @param size          the platform's width and length in blocks
     * @param stillSeconds  seconds after GO before the warning
     * @param warnSeconds   seconds between the warning and the first move
     * @param startSpeed    blocks a second when it starts moving
     * @param topSpeed      blocks a second at its fastest
     * @param rampSeconds   seconds of moving to go from start to top speed
     * @param turnMin       shortest time between turns, seconds
     * @param turnMax       longest time between turns, seconds
     * @param colours       the platform's blocks from slow to fast (one per speed stage)
     * @param fallBlocks    how far below the platform a player is out
     * @param pvp           punches push (they never hurt)
     */
    public record Settings(int startCountdown, int maxSeconds, int size, int stillSeconds, int warnSeconds, double startSpeed, double topSpeed,
                           int rampSeconds, double turnMin, double turnMax, List<Material> colours, int fallBlocks, boolean pvp) {

        static Settings from(Cfg c) {
            List<Material> colours = new ArrayList<>();
            for (String name : c.lines("colours")) {
                Material m = Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
                if (m == null || !m.isBlock() || !m.isSolid()) {
                    c.warn("colours: \"" + name + "\" is not a solid block. Left out.");
                } else {
                    colours.add(m);
                }
            }
            if (colours.isEmpty()) {
                colours = List.of(Material.LIME_CONCRETE, Material.YELLOW_CONCRETE, Material.ORANGE_CONCRETE, Material.RED_CONCRETE);
            }
            double start = c.decimal("speed.start", 0.25, 10.0);
            double turnMin = c.decimal("turns.shortest-seconds", 0.5, 30.0);
            return new Settings(c.integer("start-countdown-seconds", 3, 60), c.integer("max-seconds", 30, 3600),
                    c.integer("platform-size", 2, 15), c.integer("still-seconds", 0, 60), c.integer("warning-seconds", 0, 10),
                    start, Math.max(start, c.decimal("speed.top", 0.25, 10.0)), c.integer("speed.ramp-seconds", 1, 3600),
                    turnMin, Math.max(turnMin, c.decimal("turns.longest-seconds", 0.5, 30.0)), List.copyOf(colours),
                    c.integer("out-below-blocks", 1, 64), c.bool("pvp"));
        }
    }

    public ColourRunGame() {
        super(ID, Settings::from);
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("platform", 1, false, false)), true);
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new ColourRunMatch(minigames, this, arena);
    }
}
