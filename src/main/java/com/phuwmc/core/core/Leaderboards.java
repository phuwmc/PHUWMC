package com.phuwmc.core.core;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.levels.XpLedger;
import com.phuwmc.core.playtime.PlaytimeStore;

import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Top-10 placeholders for leaderboard holograms, worked out from the database every minute:
 * <pre>
 *   %top_coins_1_name%  %top_coins_1_value%  %top_coins_1_head%
 *   %top_level_1_...%   %top_playtime_1_...%   %top_afk_1_...% (the AFK score: time in the AFK Pool)   (1 to 10)
 *   %top_stars_1_...%   %top_kills_1_...%   %top_wins_1_...%   (all time: Party Games stars, kills in every game, sessions won)
 *   %topteam_1_head%    (the team leader's face; the team placeholders are the teams module's)
 * </pre>
 * {@code _head} is the player's face ({@code <head:Name>}, Minecraft 1.21.9+, no pack needed).
 */
public final class Leaderboards {

    public static final int SIZE = 10;

    record Row(String name, String value, Long coins) {
    }

    private final PHUWMCCore plugin;
    private volatile List<Row> coins = List.of(), levels = List.of(), playtime = List.of(), afk = List.of(),
            stars = List.of(), kills = List.of(), wins = List.of(), territories = List.of();

    public Leaderboards(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    public void start() {
        Placeholders ph = plugin.placeholders();
        for (String board : List.of("coins", "level", "playtime", "afk", "stars", "kills", "wins", "territories")) {
            for (int i = 1; i <= SIZE; i++) {
                int place = i - 1;
                ph.register("top_" + board + "_" + i + "_name", p -> {
                    List<Row> r = rows(board);
                    return place < r.size() ? Text.escape(r.get(place).name()) : "-";
                });
                ph.register("top_" + board + "_" + i + "_value", p -> {
                    List<Row> r = rows(board);
                    if (place >= r.size()) {
                        return "";
                    }
                    Row row = r.get(place);
                    // Keep <coin> in the value. The line that draws it picks the glyph or the fallback.
                    return row.coins == null ? row.value : Currency.display(row.coins);
                });
                ph.register("top_" + board + "_" + i + "_head", p -> {
                    List<Row> r = rows(board);
                    return place < r.size() ? "<head:" + r.get(place).name() + ">" : "";
                });
            }
        }
        for (int i = 1; i <= SIZE; i++) {
            int place = i - 1;
            ph.register("topteam_" + i + "_head", p -> {
                var teams = plugin.teams();
                if (teams == null || place >= teams.ranking().size()) {
                    return "";
                }
                return "<head:" + teams.leaderName(teams.ranking().get(place).teamId()) + ">";
            });
        }
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::refresh, 100L, 1200L);
    }

    private List<Row> rows(String board) {
        return switch (board) {
            case "coins" -> coins;
            case "level" -> levels;
            case "afk" -> afk;
            case "stars" -> stars;
            case "kills" -> kills;
            case "wins" -> wins;
            case "territories" -> territories;
            default -> playtime;
        };
    }

    /** Reads the top-10 lists (off the main thread). */
    public void refresh() {
        if (!plugin.database().isOpen()) {
            return;
        }
        plugin.database().query(c -> {
            List<Row> co = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement("SELECT b.uuid, p.name, b.coins FROM balances b"
                    + " LEFT JOIN players p ON p.uuid = b.uuid WHERE b.coins > 0 ORDER BY b.coins DESC, b.uuid LIMIT ?")) {
                s.setInt(1, SIZE);
                try (var rs = s.executeQuery()) {
                    while (rs.next()) {
                        co.add(new Row(name(rs.getString(2), rs.getString(1)), "", rs.getLong(3)));
                    }
                }
            }
            List<Row> lv = new ArrayList<>();
            for (XpLedger.Entry e : XpLedger.top(c, 0, SIZE)) {
                lv.add(new Row(name(e.name(), e.uuid().toString()), String.valueOf(e.level()), null));
            }
            List<Row> pt = new ArrayList<>();
            for (PlaytimeStore.Entry e : PlaytimeStore.top(c, 0, SIZE)) {
                pt.add(new Row(name(e.name(), e.uuid().toString()), Durations.format(e.totalMs()), null));
            }
            List<Row> af = new ArrayList<>();
            for (com.phuwmc.core.afk.AfkScores.Entry e : com.phuwmc.core.afk.AfkScores.top(c, SIZE)) {
                af.add(new Row(name(e.name(), e.uuid().toString()), Durations.format(e.score() * 1000L), null));
            }
            // Party Games: stars (kept as the "captures" of the game "party"), sessions won, and kills in every game.
            stars = games(c, "party", "captures");
            wins = games(c, "party", "wins");
            kills = games(c, com.phuwmc.core.minigames.framework.Results.ALL, "kills");
            // Territory: every block a player held at the end of their matches, added up.
            territories = games(c, "territory", "captures");
            afk = List.copyOf(af);
            coins = List.copyOf(co);
            levels = List.copyOf(lv);
            playtime = List.copyOf(pt);
            return null;
        }).exceptionally(e -> {
            plugin.getLogger().warning("Could not read the leaderboards: " + e.getMessage());
            return null;
        });
    }

    private List<Row> games(java.sql.Connection c, String game, String by) {
        List<Row> out = new ArrayList<>();
        try {
            for (var t : com.phuwmc.core.minigames.framework.Results.top(c, game, by, SIZE)) {
                if (t.value() > 0) {
                    out.add(new Row(name(t.name(), t.name()), Currency.number(t.value()), null));
                }
            }
        } catch (java.sql.SQLException e) {
            // No minigame statistics yet: the list stays empty.
        }
        return List.copyOf(out);
    }

    private String name(String stored, String uuid) {
        if (stored != null && !stored.isEmpty() && !stored.equals(uuid)) {
            return stored;
        }
        try {
            return plugin.resolveName(UUID.fromString(uuid));
        } catch (IllegalArgumentException e) {
            return uuid;
        }
    }
}
