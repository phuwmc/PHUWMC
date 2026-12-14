package com.phuwmc.core.minigames.blockparty;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.GameType;
import com.phuwmc.core.minigames.framework.Match;
import org.bukkit.Material;

import java.util.ArrayList;
import java.util.List;

/**
 * Block Party: a floor of coloured blocks. Each round one block is shown in everyone's hotbar;
 * when the time is up every other block disappears, and whoever isn't standing on the right one
 * falls and is out. Rounds get faster. The last player left wins. Settings are in blockparty.yml.
 */
public final class BlockPartyGame implements GameType {

    public static final String ID = "blockparty";

    /**
     * @param palette    the blocks the floor is made of
     * @param patch      the floor is painted in squares this many blocks wide
     * @param findFirst  seconds to find the block in the first round
     * @param findLess   how many seconds shorter that gets...
     * @param findEvery  ...every so many rounds
     * @param findLeast  and the shortest it gets
     * @param gap        seconds the rest of the floor is gone
     * @param maxRounds  the match ends after this many rounds (0 = when one player is left)
     */
    public record Settings(int startCountdown, int maxSeconds, int maxPlayers, List<Material> palette, int patch, int findFirst,
                           int findLess, int findEvery, int findLeast, int gap, int maxRounds, boolean pvp,
                           List<String> boardTitle, List<String> boardLines) {

        static Settings from(Cfg c) {
            List<Material> palette = new ArrayList<>();
            for (String name : c.lines("palette")) {
                Material m = Material.matchMaterial(name.trim());
                if (m == null || !m.isBlock() || !m.isSolid()) {
                    c.warn("palette: \"" + name + "\" is not a solid block. Left out.");
                } else if (!palette.contains(m)) {
                    palette.add(m);
                }
            }
            if (palette.size() < 2) {
                c.warn("palette needs at least two different blocks. Using the built-in ones.");
                palette = List.of(Material.RED_CONCRETE, Material.BLUE_CONCRETE, Material.LIME_CONCRETE, Material.YELLOW_CONCRETE);
            }
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 30, 3600),
                    c.integer("max-players", 2, 100), List.copyOf(palette), c.integer("patch-size", 1, 16),
                    c.integer("find-seconds.first", 2, 60), c.integer("find-seconds.shorter-by", 0, 30),
                    c.integer("find-seconds.every-rounds", 1, 100), c.integer("find-seconds.least", 1, 60),
                    c.integer("gap-seconds", 1, 30), c.integer("max-rounds", 0, 1000), c.bool("pvp"),
                    List.of(c.string("scoreboard.title")), List.copyOf(c.lines("scoreboard.lines")));
        }

        /** How long players have to find the block in this round (1 = the first). */
        public int findSeconds(int round) {
            return Math.max(findLeast, findFirst - findLess * ((Math.max(1, round) - 1) / findEvery));
        }
    }

    private ConfigFile file;
    private volatile Settings settings;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int defaultMinPlayers() {
        return 2;
    }

    @Override
    public int maxPlayers() {
        return settings == null ? 16 : settings.maxPlayers();
    }

    @Override
    public ArenaRequirements requirements() {
        // Two opposite corners of the floor: stand on the floor at each corner.
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("floor", 2, false, false)), true);
    }

    @Override
    public ReloadResult reload(PHUWMCCore plugin) {
        if (file == null) {
            file = new ConfigFile(plugin, "blockparty.yml");
        }
        ConfigFile.Loaded<Settings> loaded = file.load(Settings::from);
        if (loaded.value() != null) {
            settings = loaded.value();
        } else if (settings == null) {
            settings = file.loadBundled(Settings::from);
        }
        return loaded.result();
    }

    public Settings settings() {
        return settings;
    }

    @Override
    public List<String> scoreboardTitle() {
        return settings == null ? List.of() : settings.boardTitle();
    }

    @Override
    public List<String> scoreboardLines() {
        return settings == null ? List.of() : settings.boardLines();
    }

    @Override
    public Match createMatch(MinigamesModule minigames, Arena arena) {
        return new BlockPartyMatch(minigames, this, arena);
    }
}
