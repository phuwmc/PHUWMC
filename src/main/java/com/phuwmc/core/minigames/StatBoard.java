package com.phuwmc.core.minigames;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.minigames.framework.Results;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Minigame statistics kept ready for menus and placeholders, so showing them never waits for
 * the database: each player's own numbers (read again when older than a few seconds, and after
 * each of their matches) and each game's top ten by wins and by kills (read once a minute).
 */
final class StatBoard {

    private static final long FRESH_MS = 15_000;
    static final int TOP = 10;
    static final List<String> BOARDS = List.of("wins", "kills", "longest-hit", "killstreak", "captures");
    /** The lists that cover every game together (Results.ALL). */
    static final List<String> ALL_BOARDS = List.of("longest-hit");

    private record Own(long at, Map<String, Results.Stats> byGame) {
    }

    private final PHUWMCCore plugin;
    private final MinigamesModule m;
    private final Map<UUID, Own> own = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> loading = ConcurrentHashMap.newKeySet();
    /** "pillars:wins" -> the list */
    private volatile Map<String, List<Results.Top>> tops = Map.of();

    StatBoard(PHUWMCCore plugin, MinigamesModule m) {
        this.plugin = plugin;
        this.m = m;
    }

    /** A player's numbers in a game. Zeros until they have been read the first time. */
    Results.Stats of(UUID id, String game) {
        Own o = own.get(id);
        if (o == null || System.currentTimeMillis() - o.at() > FRESH_MS) {
            load(id);
        }
        Results.Stats s = o == null ? null : o.byGame().get(game);
        return s != null ? s : new Results.Stats(0, 0, 0, 0, 0, 0, 0, 0);
    }

    /** Reads a player's numbers again now (their match has just been saved). */
    void refresh(UUID id) {
        own.computeIfPresent(id, (k, o) -> new Own(0, o.byGame()));
        load(id);
    }

    void forget(UUID id) {
        own.remove(id);
    }

    private void load(UUID id) {
        if (!plugin.database().isOpen() || !loading.add(id)) {
            return;
        }
        List<String> games = games();
        plugin.database().query(c -> {
            Map<String, Results.Stats> all = new HashMap<>();
            for (String game : games) {
                all.put(game, Results.stats(c, id, game));
            }
            return all;
        }).whenComplete((all, e) -> {
            if (e == null && all != null) {
                own.put(id, new Own(System.currentTimeMillis(), Map.copyOf(all)));
            }
            loading.remove(id);
        });
    }

    /** Every game, and Party Games (whose sessions are saved like a game of their own). */
    private List<String> games() {
        List<String> games = new java.util.ArrayList<>(m.settings().games().keySet());
        games.add(PartyGames.ID);
        return List.copyOf(games);
    }

    /** A game's top list by "wins" or "kills"; empty until it has been read. */
    List<Results.Top> top(String game, String by) {
        return tops.getOrDefault(game + ":" + by, List.of());
    }

    /** Reads every game's top lists (off the main thread). */
    void refreshTops() {
        if (!plugin.database().isOpen()) {
            return;
        }
        List<String> games = games();
        plugin.database().query(c -> {
            Map<String, List<Results.Top>> all = new HashMap<>();
            for (String game : games) {
                for (String by : BOARDS) {
                    all.put(game + ":" + by, List.copyOf(Results.top(c, game, by, TOP)));
                }
            }
            for (String by : ALL_BOARDS) {
                all.put(Results.ALL + ":" + by, List.copyOf(Results.top(c, Results.ALL, by, TOP)));
            }
            return all;
        }).whenComplete((all, e) -> {
            if (e == null && all != null) {
                tops = Map.copyOf(all);
            }
        });
    }
}
