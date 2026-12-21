package com.phuwmc.core.core;

import com.phuwmc.core.PHUWMCCore;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The last finished Nano Games session's top lists, for holograms:
 * <pre>
 *   %top_stars_match_1_name%  %top_stars_match_1_value%  %top_stars_match_1_head%
 *   %top_kills_match_1_...%   %top_coins_match_1_...%    (1 to 10)
 * </pre>
 * They change when a session ends and are kept in data/last-match.yml, so they are still there after a restart.
 */
public final class MatchTops {

    public static final List<String> BOARDS = List.of("stars", "kills", "coins");

    /** One player's session, in the order the session ranked them. */
    public record Entry(String name, long stars, long kills, long coins) {
        long of(String board) {
            return switch (board) {
                case "stars" -> stars;
                case "kills" -> kills;
                default -> coins;
            };
        }
    }

    public record Row(String name, long value) {
    }

    private final PHUWMCCore plugin;
    private final File file;
    private volatile Map<String, List<Row>> tops = Map.of();

    public MatchTops(PHUWMCCore plugin) {
        this.plugin = plugin;
        this.file = new File(new File(plugin.getDataFolder(), "data"), "last-match.yml");
    }

    /** A board's list: the most first, players with nothing left out, ties in the session's own order. */
    public static List<Row> top(List<Entry> players, String board, int size) {
        List<Row> rows = new ArrayList<>();
        for (Entry e : players) {
            if (e.of(board) > 0) {
                rows.add(new Row(e.name(), e.of(board)));
            }
        }
        rows.sort(Comparator.comparingLong(Row::value).reversed()); // a stable sort: ties keep their order
        return List.copyOf(rows.subList(0, Math.min(size, rows.size())));
    }

    public void start() {
        load();
        Placeholders ph = plugin.placeholders();
        for (String board : BOARDS) {
            for (int i = 1; i <= Leaderboards.SIZE; i++) {
                int place = i - 1;
                String key = "top_" + board + "_match_" + i;
                ph.register(key + "_name", p -> {
                    List<Row> r = tops.getOrDefault(board, List.of());
                    return place < r.size() ? Text.escape(r.get(place).name()) : "-";
                });
                ph.register(key + "_value", p -> {
                    List<Row> r = tops.getOrDefault(board, List.of());
                    return place < r.size() ? Currency.number(r.get(place).value()) : "";
                });
                ph.register(key + "_head", p -> {
                    List<Row> r = tops.getOrDefault(board, List.of());
                    return place < r.size() ? "<head:" + r.get(place).name() + ">" : "";
                });
            }
        }
    }

    /** A session ended: its lists replace the last one's. */
    public void record(List<Entry> players) {
        Map<String, List<Row>> next = new HashMap<>();
        YamlConfiguration yaml = new YamlConfiguration();
        for (String board : BOARDS) {
            List<Row> rows = top(players, board, Leaderboards.SIZE);
            next.put(board, rows);
            for (int i = 0; i < rows.size(); i++) {
                yaml.set(board + "." + (i + 1) + ".name", rows.get(i).name());
                yaml.set(board + "." + (i + 1) + ".value", rows.get(i).value());
            }
        }
        tops = Map.copyOf(next);
        try {
            file.getParentFile().mkdirs();
            com.phuwmc.core.core.AsyncWriter.atomicWrite(file.toPath(), yaml.saveToString());
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save data/last-match.yml: " + e.getMessage());
        }
    }

    private void load() {
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        Map<String, List<Row>> next = new HashMap<>();
        for (String board : BOARDS) {
            List<Row> rows = new ArrayList<>();
            ConfigurationSection s = yaml.getConfigurationSection(board);
            for (int i = 1; s != null && i <= Leaderboards.SIZE; i++) {
                String name = s.getString(i + ".name");
                if (name == null) {
                    break;
                }
                rows.add(new Row(name, s.getLong(i + ".value")));
            }
            next.put(board, List.copyOf(rows));
        }
        tops = Map.copyOf(next);
    }
}
