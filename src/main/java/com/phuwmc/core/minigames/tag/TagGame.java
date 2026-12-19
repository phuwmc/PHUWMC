package com.phuwmc.core.minigames.tag;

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
 * Tag: one player is IT and glows. They have 30 seconds to tag someone else (a punch or an
 * arrow); if the time runs out they are out and someone else becomes IT. The last player left
 * wins. Settings are in tag.yml.
 */
public final class TagGame implements GameType {

    public static final String ID = "tag";

    /**
     * @param tagSeconds how long the player who is IT has to tag someone
     * @param speed      everyone's Speed level (0 = none)
     * @param itSpeed    how many levels faster the player who is IT is
     * @param bow        everyone has a bow that never runs out (an arrow from the player who is IT tags)
     * @param snowball   whoever becomes IT gets one snowball that tags whoever it hits
     */
    public record Settings(int startCountdown, int maxSeconds, int tagSeconds, int speed, int itSpeed, boolean glow, boolean bow,
                           boolean snowball, int maxPlayers, List<String> boardTitle, List<String> boardLines) {

        static Settings from(Cfg c) {
            return new Settings(c.integer("start-countdown-seconds", 1, 60), c.integer("max-seconds", 30, 3600),
                    c.integer("tag-seconds", 5, 600), c.integer("speed.everyone", 0, 10), c.integer("speed.it-extra", 0, 10),
                    c.bool("it-glows"), c.bool("bow"), c.bool("it-snowball"), c.integer("max-players", 2, 100),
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
        return settings == null ? 16 : settings.maxPlayers();
    }

    @Override
    public ArenaRequirements requirements() {
        return new ArenaRequirements(List.of(new ArenaRequirements.Group("spawn", 1, false, false)), true);
    }

    @Override
    public ReloadResult reload(PHUWMCCore plugin) {
        if (file == null) {
            file = new ConfigFile(plugin, "tag.yml");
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
        return new TagMatch(minigames, this, arena);
    }
}
