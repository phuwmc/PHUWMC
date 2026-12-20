package com.phuwmc.core.minigames.buildbattle;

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
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Build Battle: 2 to 16 players, each on their own plot. Everyone votes for a theme, builds it
 * in Creative mode, then visits every plot and rates it; the best score wins. Settings are in
 * buildbattle.yml.
 */
public final class BuildBattleGame implements GameType {

    /** The point groups /minigames setplot writes: the two corners of a plot's floor. */
    public static final String FLOOR_FROM = "floorfrom", FLOOR_TO = "floorto";

    public static final String ID = "buildbattle";

    /** One of the six ratings a build can be given, worst first. */
    public record Rating(String name, Material item) {
    }

    /**
     * @param plotSize   a plot's width and length in blocks, for plots not selected with /minigames setplot
     * @param plotHeight how high a player can build above the plot's floor
     * @param flyRoom    blocks a builder may fly past their plot's edges and build height before being
     *                   brought back (-1 = never brought back while building)
     */
    public record Settings(int startCountdown, int themeVoteSeconds, int themeChoices, int buildSeconds, int voteSeconds,
                           int plotSize, int plotHeight, List<String> themes, List<Rating> ratings, List<Pattern> banned,
                           List<String> boardTitle, List<String> boardLines, int maxEntities, WinnerEffect.Settings winnerEffect,
                           int flyRoom) {

        static Settings from(Cfg c) {
            String mode = "modes.classic.";
            List<String> themes = new ArrayList<>();
            for (String t : c.lines("themes")) {
                if (!t.isBlank() && !themes.contains(t.trim())) {
                    themes.add(t.trim());
                }
            }
            if (themes.isEmpty()) {
                c.warn("themes: the list is empty. Using \"Anything\".");
                themes.add("Anything");
            }
            List<Rating> ratings = new ArrayList<>();
            for (String line : c.lines("ratings")) {
                // "Name | MATERIAL"
                String[] parts = line.split("\\|", 2);
                Material m = parts.length < 2 ? null : Material.matchMaterial(parts[1].trim());
                if (m == null || !m.isItem() || parts[0].isBlank()) {
                    c.warn("ratings: \"" + line + "\" is not \"Name | ITEM\". Left out.");
                    continue;
                }
                ratings.add(new Rating(parts[0].trim(), m));
            }
            if (ratings.size() != 6) {
                c.warn("ratings: there must be six, worst first (found " + ratings.size() + "). Using the built-in ones.");
                ratings = List.of(new Rating("Super Poop", Material.BROWN_TERRACOTTA), new Rating("Poop", Material.RED_TERRACOTTA),
                        new Rating("OK", Material.ORANGE_TERRACOTTA), new Rating("Good", Material.YELLOW_TERRACOTTA),
                        new Rating("Epic", Material.LIME_TERRACOTTA), new Rating("Legendary", Material.LIGHT_BLUE_TERRACOTTA));
            }
            List<Pattern> banned = new ArrayList<>();
            for (String b : c.lines("banned")) {
                if (!b.isBlank()) {
                    banned.add(Pattern.compile(Pattern.quote(b.trim().toUpperCase(Locale.ROOT)).replace("*", "\\E.*\\Q")));
                }
            }
            int size = c.integer("plot.size", 5, 65);
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer(mode + "theme-vote-seconds", 3, 120),
                    c.integer(mode + "theme-choices", 2, 5), c.integer(mode + "build-seconds", 10, 3600),
                    c.integer(mode + "vote-seconds-per-plot", 3, 120), size,
                    c.integer("plot.height", 4, 250), List.copyOf(themes), List.copyOf(ratings), List.copyOf(banned),
                    List.of(c.string("scoreboard.title")), List.copyOf(c.lines("scoreboard.lines")), c.integer("plot.max-entities", 0, 1000),
                    winnerEffect(c), c.integer("plot.fly-room", -1, 200));
        }

        private static WinnerEffect.Settings winnerEffect(Cfg c) {
            WinnerEffect.Style style = WinnerEffect.Style.of(c.string("winner-effect.style"));
            if (style == null) {
                c.warn("winner-effect.style: \"" + c.string("winner-effect.style") + "\" should be spiral, fireworks or both. Using both.");
                style = WinnerEffect.Style.BOTH;
            }
            return new WinnerEffect.Settings(c.bool("winner-effect.enabled"), style,
                    particle(c, "winner-effect.particle", org.bukkit.Particle.HAPPY_VILLAGER),
                    particle(c, "winner-effect.burst-particle", org.bukkit.Particle.FIREWORK),
                    c.integer("winner-effect.seconds", 0, 60), c.integer("winner-effect.amount", 1, 40));
        }

        private static org.bukkit.Particle particle(Cfg c, String path, org.bukkit.Particle fallback) {
            org.bukkit.Particle p = WinnerEffect.particle(c.string(path));
            if (p == null) {
                c.warn(path + ": \"" + c.string(path) + "\" is not a particle that can be used here (it must be one of Minecraft's"
                        + " particles that needs no colour, block or item, like FIREWORK or HAPPY_VILLAGER). Using " + fallback.name() + ".");
                return fallback;
            }
            return p;
        }

        /** True for a block or item nobody may place or use in a build. */
        public boolean banned(Material m) {
            String name = m.name();
            for (Pattern p : banned) {
                if (p.matcher(name).matches()) {
                    return true;
                }
            }
            return false;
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
        return maxPlayers;
    }

    /** max-players in the game's file (16 when it isn't set). */
    private volatile int maxPlayers = 16;

    @Override
    public ArenaRequirements requirements() {
        // One plot per player: the point is the middle of the plot's floor, where its builder stands.
        // floorfrom/floorto n: the two corners of plot n's floor, set together by /minigames setplot (optional).
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("plot", 2, true, false),
                new ArenaRequirements.Group(FLOOR_FROM, 0, false, true), new ArenaRequirements.Group(FLOOR_TO, 0, false, true)), true);
    }

    @Override
    public ReloadResult reload(PHUWMCCore plugin) {
        if (file == null) {
            file = new ConfigFile(plugin, "buildbattle.yml");
        }
        ConfigFile.Loaded<Settings> loaded = file.load(c -> {
            maxPlayers = c.integer("max-players", 2, 100);
            return Settings.from(c);
        });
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
        return new BuildBattleMatch(minigames, this, arena);
    }
}
