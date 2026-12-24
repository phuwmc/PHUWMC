package com.phuwmc.studio;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.studio.StudioServer.Refused;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The game of the week. It changes by itself on Sunday (Brisbane time): one of the games that can be played now and that
 * was not it lately. The servers read it from the network_flags row "game-week". The Discord bot posts it when a channel
 * is chosen (see {@link Club}); it is never a ping.
 */
final class Week {

    static final ZoneId ZONE = ZoneId.of("Australia/Brisbane");
    private static final int SUNDAY = 7;
    private static final long LAST_WEEKS = 6;

    private Week() {
    }

    static void createTables(Statement st) throws SQLException {
        st.execute("CREATE TABLE IF NOT EXISTS studio_weeks (id BIGINT AUTO_INCREMENT PRIMARY KEY, game VARCHAR(64) NOT NULL, times DOUBLE NOT NULL,"
                + " began BIGINT NOT NULL, ends BIGINT NOT NULL, posted TINYINT NOT NULL DEFAULT 0) DEFAULT CHARSET=utf8mb4");
    }

    record Settings(boolean on, int hour, double times, String channel) {
    }

    static Settings settings(Connection c) throws SQLException {
        try {
            JsonObject o = JsonParser.parseString(Outside.setting(c, "week")).getAsJsonObject();
            return new Settings(o.get("on").getAsBoolean(), o.get("hour").getAsInt(), o.get("times").getAsDouble(), o.get("channel").getAsString());
        } catch (RuntimeException e) {
            return new Settings(false, 12, 2, "");
        }
    }

    /** The games that can be played now, by id: from the server that runs them, because the lobby has no arenas. */
    static List<String> playable(Connection c) throws SQLException {
        String list = "";
        for (Map<String, Object> r : Reading.rows(c, "SELECT data AS data FROM server_status ORDER BY updated DESC")) {
            JsonObject data = Discord.statusData(r.get("data"));
            if (data.has("party.runs") && data.get("party.runs").getAsString().equals("true") && data.has("party.list")) {
                list = data.get("party.list").getAsString();
                break;
            }
        }
        List<String> out = new ArrayList<>();
        for (String one : list.split(",")) {
            if (one.matches("[a-z0-9_-]{1,40}:ready")) {
                out.add(one.substring(0, one.indexOf(':')));
            }
        }
        return out;
    }

    /** One that was not chosen lately; with few games the one that is longest ago. lately: the newest first. */
    static String choose(List<String> playable, List<String> lately, java.util.random.RandomGenerator random) {
        if (playable.isEmpty()) {
            return null;
        }
        List<String> left = new ArrayList<>(playable);
        for (String game : lately.stream().limit(LAST_WEEKS).toList()) {
            if (left.size() > 1) {
                left.remove(game);
            }
        }
        return left.get(random.nextInt(left.size()));
    }

    private static Map<String, Object> latest(Connection c) throws SQLException {
        List<Map<String, Object>> r = Reading.rows(c, "SELECT id AS id, game AS game, times AS times, began AS began, ends AS ends, posted AS posted FROM studio_weeks ORDER BY id DESC LIMIT 1");
        return r.isEmpty() ? null : r.get(0);
    }

    private static long next(Settings s, long now) {
        return Discord.due(SUNDAY, s.hour(), ZONE, now) + 7 * 24 * 3600_000L;
    }

    /** Every few seconds: a new game when the week is over. When no server can say which games there are, it waits. */
    static void tick(Connection c, long now) throws SQLException {
        Settings s = settings(c);
        if (!s.on()) {
            return;
        }
        Map<String, Object> w = latest(c);
        if (w != null && ((Number) w.get("ends")).longValue() > now) {
            return;
        }
        String game = choose(playable(c), lately(c), ThreadLocalRandom.current());
        if (game != null) {
            // The first one starts in the middle of a week, and is not news on Discord until Sunday.
            boolean sunday = now - Discord.due(SUNDAY, s.hour(), ZONE, now) < 24 * 3600_000L;
            begin(c, game, s, now, !sunday);
        }
    }

    private static List<String> lately(Connection c) throws SQLException {
        return Reading.rows(c, "SELECT game AS game FROM studio_weeks ORDER BY id DESC LIMIT 20").stream().map(r -> String.valueOf(r.get("game"))).toList();
    }

    private static void begin(Connection c, String game, Settings s, long now, boolean posted) throws SQLException {
        long ends = next(s, now);
        StudioServer.update(c, "UPDATE studio_weeks SET ends = ? WHERE ends > ?", now, now);
        StudioServer.update(c, "INSERT INTO studio_weeks (game, times, began, ends, posted) VALUES (?, ?, ?, ?, ?)", game, s.times(), now, ends, posted ? 1 : 0);
        flag(c, game, s.times(), now, ends);
    }

    private static void flag(Connection c, String game, double times, long from, long to) throws SQLException {
        JsonObject o = new JsonObject();
        o.addProperty("game", game);
        o.addProperty("times", times);
        o.addProperty("from", from);
        o.addProperty("to", to);
        StudioServer.update(c, "INSERT INTO network_flags (name, value, updated) VALUES ('game-week', ?, ?) ON DUPLICATE KEY UPDATE value = VALUES(value), updated = VALUES(updated)", o.toString(), from);
        Upkeep.event(c, System.currentTimeMillis(), "*", "game-week", "");
    }

    static String save(Connection c, JsonObject in, long now) throws SQLException {
        boolean on = StudioServer.text(in, "on").equals("true");
        long hour = StudioServer.number(in, "hour"), tenths = StudioServer.number(in, "times");
        String channel = StudioServer.text(in, "channel");
        if (hour < 0 || hour > 23 || !Set.of(15L, 20L, 30L).contains(tenths) || !channel.matches("\\d{0,20}")) {
            throw new Refused(400, "That is not an hour, an extra and a channel.");
        }
        JsonObject o = new JsonObject();
        o.addProperty("on", on);
        o.addProperty("hour", hour);
        o.addProperty("times", tenths / 10.0);
        o.addProperty("channel", channel);
        Outside.setting(c, "week", o.toString());
        Settings s = settings(c);
        Map<String, Object> w = latest(c);
        if (w != null && ((Number) w.get("ends")).longValue() > now) {
            // The one that is on keeps going with the new extra and end, or stops at once.
            long ends = on ? next(s, now) : now;
            StudioServer.update(c, "UPDATE studio_weeks SET ends = ?, times = ? WHERE id = ?", ends, s.times(), w.get("id"));
            long began = ((Number) w.get("began")).longValue();
            flag(c, String.valueOf(w.get("game")), s.times(), on ? began : now - 1, ends);
        }
        return on ? "On, changes on Sunday" : "Off";
    }

    static String pick(Connection c, JsonObject in, long now) throws SQLException {
        String game = StudioServer.text(in, "game");
        Settings s = settings(c);
        if (!s.on()) {
            throw new Refused(409, "Switch the game of the week on first.");
        }
        if (!playable(c).contains(game)) {
            throw new Refused(400, "That game can't be played right now.");
        }
        begin(c, game, s, now, true);
        return Outside.game(game) + " until Sunday";
    }

    static Map<String, Object> page(Connection c, long now) throws SQLException {
        Settings s = settings(c);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("on", s.on());
        out.put("hour", s.hour());
        out.put("times", Math.round(s.times() * 10));
        out.put("channel", s.channel());
        Map<String, Object> w = latest(c);
        boolean going = w != null && ((Number) w.get("ends")).longValue() > now;
        out.put("now", going ? Map.of("game", w.get("game"), "name", Outside.game(w.get("game")), "ends", w.get("ends")) : null);
        out.put("games", playable(c).stream().map(g -> Map.of("id", g, "name", Outside.game(g))).toList());
        out.put("before", Reading.rows(c, "SELECT game AS game, began AS began FROM studio_weeks WHERE ends <= ? ORDER BY id DESC LIMIT 6", now).stream()
                .map(r -> Map.of("name", Outside.game(r.get("game")), "began", r.get("began"))).toList());
        return out;
    }

    /** What goes on Discord for the game that is on, with last week's best player; null when none is on. */
    static Map<String, Object> embed(Connection c, long now) throws SQLException {
        Map<String, Object> w = latest(c);
        if (w == null || ((Number) w.get("ends")).longValue() <= now) {
            return null;
        }
        double times = ((Number) w.get("times")).doubleValue();
        StringBuilder text = new StringBuilder("**").append(Discord.escape(Outside.game(w.get("game")))).append("** pays **")
                .append(times == Math.rint(times) ? String.valueOf((long) times) : String.valueOf(times)).append(" times** the coins until <t:")
                .append(((Number) w.get("ends")).longValue() / 1000).append(":F>.");
        List<Map<String, Object>> last = Reading.rows(c, "SELECT game AS game, began AS began, ends AS ends FROM studio_weeks WHERE id < ? AND ends - began > 86400000 ORDER BY id DESC LIMIT 1", w.get("id"));
        if (!last.isEmpty()) {
            List<Map<String, Object>> best = Reading.rows(c, "SELECT p.name AS name, COUNT(*) AS n FROM minigame_matches m JOIN players p ON p.uuid = m.winner WHERE m.game = ? AND m.started >= ? AND m.started < ?"
                    + Outside.fair(now).replace("s.uuid", "p.uuid") + " GROUP BY p.uuid, p.name ORDER BY n DESC, p.name LIMIT 1", last.get(0).get("game"), last.get(0).get("began"), last.get(0).get("ends"));
            if (!best.isEmpty()) {
                text.append("\n\nBest at ").append(Discord.escape(Outside.game(last.get(0).get("game")))).append(" last week: **").append(Discord.escape(String.valueOf(best.get(0).get("name"))))
                        .append("** with ").append(best.get(0).get("n")).append(((Number) best.get(0).get("n")).longValue() == 1 ? " win" : " wins");
            }
        }
        return Map.of("title", "⭐ Game of the week", "description", text.toString(), "color", 0xFFAA00);
    }

    /** The game that is on and not posted yet, or 0. */
    static long toPost(Connection c, long now) throws SQLException {
        Map<String, Object> w = latest(c);
        return w == null || ((Number) w.get("ends")).longValue() <= now || ((Number) w.get("posted")).intValue() == 1 ? 0 : ((Number) w.get("id")).longValue();
    }
}
