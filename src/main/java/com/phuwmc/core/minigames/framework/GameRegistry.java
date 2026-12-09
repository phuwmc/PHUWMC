package com.phuwmc.core.minigames.framework;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** The games this build can run. A new game is one {@link #register} call. */
public final class GameRegistry {

    private final Map<String, GameType> games = new LinkedHashMap<>();

    public void register(GameType game) {
        String id = game.id().toLowerCase(Locale.ROOT);
        if (!id.matches("[a-z0-9_-]{1,32}")) {
            throw new IllegalArgumentException("A game id is lower-case letters, digits, _ or -: " + game.id());
        }
        if (games.putIfAbsent(id, game) != null) {
            throw new IllegalStateException("Game " + id + " is already registered");
        }
    }

    public GameType get(String id) {
        return id == null ? null : games.get(id.toLowerCase(Locale.ROOT));
    }

    public Collection<GameType> all() {
        return Collections.unmodifiableCollection(games.values());
    }

    /** Whether players can join: the code exists and minigames.yml has it switched on. */
    public boolean joinable(GameInfo info) {
        return info != null && info.enabled() && get(info.id()) != null;
    }
}
