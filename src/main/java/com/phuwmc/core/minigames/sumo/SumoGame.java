package com.phuwmc.core.minigames.sumo;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.ReloadResult;
import com.phuwmc.core.minigames.MinigamesModule;
import com.phuwmc.core.minigames.framework.Arena;
import com.phuwmc.core.minigames.framework.ArenaRequirements;
import com.phuwmc.core.minigames.framework.GameType;
import com.phuwmc.core.minigames.framework.Match;

import java.util.List;

/**
 * Sumo: 2 to 10 players on one platform, bare hands only. Punches push but never hurt; whoever
 * falls below the arena's box (or leaves it sideways) is out, and the last one standing wins.
 * Settings are in sumo.yml.
 */
public final class SumoGame implements GameType {

    public static final String ID = "sumo";

    /**
     * @param suddenAfter seconds of play before the knockback starts to grow (0 = never)
     * @param suddenEvery seconds between each step
     * @param suddenStep  how much stronger each step makes a punch (0.25 = a quarter more)
     * @param suddenMax   the strongest a punch gets, as a multiple of the normal one
     */
    public record Settings(int startCountdown, int maxSeconds, double horizontal, double vertical, int suddenAfter,
                           int suddenEvery, double suddenStep, double suddenMax, List<String> boardTitle, List<String> boardLines) {

        static Settings from(Cfg c) {
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 20, 3600),
                    c.decimal("knockback.horizontal", 0.2, 5.0), c.decimal("knockback.vertical", 0.2, 5.0),
                    c.integer("sudden-death.after-seconds", 0, 3600), c.integer("sudden-death.every-seconds", 1, 600),
                    c.decimal("sudden-death.step", 0.0, 2.0), c.decimal("sudden-death.max", 1.0, 6.0),
                    List.of(c.string("scoreboard.title")), List.copyOf(c.lines("scoreboard.lines")));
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
        // Where each player starts on the platform. The bottom of the arena's box is the "out" height.
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("spawn", 2, true, false)), true);
    }

    @Override
    public ReloadResult reload(PHUWMCCore plugin) {
        if (file == null) {
            file = new ConfigFile(plugin, "sumo.yml");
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
        return new SumoMatch(minigames, this, arena);
    }
}
