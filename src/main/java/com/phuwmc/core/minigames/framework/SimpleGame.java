package com.phuwmc.core.minigames.framework;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ConfigFile;
import com.phuwmc.core.core.ReloadResult;

import java.util.List;
import java.util.function.Function;

/**
 * The parts of a game type the shorter games share: an id, a settings file of its own read with
 * a parser, the arena's groups of points, 2 to 16 players (max-players in its file), and the
 * sidebar from its file's "scoreboard" section.
 *
 * @param <S> the game's settings
 */
public abstract class SimpleGame<S> implements GameType {

    private final String id;
    private final String fileName;
    private final Function<Cfg, S> parser;
    private ConfigFile file;
    private volatile S settings;
    private volatile int maxPlayers = 16;
    private volatile List<String> boardTitle = List.of(), boardLines = List.of();

    protected SimpleGame(String id, Function<Cfg, S> parser) {
        this.id = id;
        this.fileName = id + ".yml";
        this.parser = parser;
    }

    @Override
    public final String id() {
        return id;
    }

    @Override
    public int defaultMinPlayers() {
        return 2;
    }

    @Override
    public final int maxPlayers() {
        return maxPlayers;
    }

    public final S settings() {
        return settings;
    }

    @Override
    public final ReloadResult reload(PHUWMCCore plugin) {
        if (file == null) {
            file = new ConfigFile(plugin, fileName);
        }
        ConfigFile.Loaded<S> loaded = file.load(c -> {
            S s = parser.apply(c);
            maxPlayers = c.integer("max-players", 2, 100);
            boardTitle = List.of(c.string("scoreboard.title"));
            boardLines = List.copyOf(c.lines("scoreboard.lines"));
            return s;
        });
        if (loaded.value() != null) {
            settings = loaded.value();
        } else if (settings == null) {
            settings = file.loadBundled(parser);
        }
        return loaded.result();
    }

    @Override
    public final List<String> scoreboardTitle() {
        return boardTitle;
    }

    @Override
    public final List<String> scoreboardLines() {
        return boardLines;
    }
}
