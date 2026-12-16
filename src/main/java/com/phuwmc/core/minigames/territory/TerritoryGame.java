package com.phuwmc.core.minigames.territory;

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
 * Territory: everyone paints the white concrete floor they walk on in their own colour. Lock a
 * player's territory in (other colours and the walls all round it) and they're out; when time is
 * up, the most blocks wins. Settings are in territory.yml.
 */
public final class TerritoryGame extends SimpleGame<TerritoryGame.Settings> {

    public static final String ID = "territory";

    public record Settings(int startCountdown, int maxSeconds, Material floor, List<Material> colours, int speed,
                           boolean lockIn, int lockCheckTicks, int minOpen, boolean pvp) {

        static Settings from(Cfg c) {
            Material floor = Material.matchMaterial(c.string("floor").trim().toUpperCase(Locale.ROOT));
            if (floor == null || !floor.isBlock()) {
                c.warn("floor: \"" + c.string("floor") + "\" is not a block. WHITE_CONCRETE is used.");
                floor = Material.WHITE_CONCRETE;
            }
            List<Material> colours = new ArrayList<>();
            for (String name : c.lines("colours")) {
                Material m = Material.matchMaterial(name.trim().toUpperCase(Locale.ROOT));
                if (m == null || !m.isBlock() || !m.isSolid() || m == floor || colours.contains(m)) {
                    c.warn("colours: \"" + name + "\" is not a solid block of its own (and not the floor). Left out.");
                } else {
                    colours.add(m);
                }
            }
            if (colours.size() < 2) {
                c.warn("colours: at least two are needed. The defaults are used.");
                colours = List.of(Material.RED_CONCRETE, Material.BLUE_CONCRETE, Material.LIME_CONCRETE, Material.YELLOW_CONCRETE);
            }
            return new Settings(c.integer("start-countdown-seconds", 3, 60), c.integer("max-seconds", 30, 1800), floor, List.copyOf(colours),
                    c.integer("speed-boost", 0, 5), c.bool("lock-in.enabled"), Math.max(5, (int) Math.round(c.decimal("lock-in.check-seconds", 0.25, 10.0) * 20)),
                    c.integer("lock-in.min-open-blocks", 0, 100_000), c.bool("pvp"));
        }
    }

    public TerritoryGame() {
        super(ID, Settings::from);
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("spawn", 1, false, false)), true);
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new TerritoryMatch(minigames, this, arena);
    }
}
