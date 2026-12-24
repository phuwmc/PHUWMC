package com.phuwmc.core.quests;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import com.phuwmc.core.core.RewardFlags;
import com.phuwmc.core.levels.Progression;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Quests, streaks and achievements in the database, inside the caller's transaction. A thing is paid in the same one that marks it done. */
final class QuestStore {

    /** One of today's quests, as every server of the network has it. game is "" when it is not about one game. */
    record Daily(String id, String type, String game, int amount, long coins, long xp, String text) {

        /** Minutes are counted in seconds, so that short games add up. */
        int need() {
            return type.equals("minutes") ? amount * 60 : amount;
        }
    }

    /** A day's quests, and the games that could be played when it began. */
    record Day(List<Daily> quests, List<String> games) {
    }

    /** How far a player is with one of today's quests. */
    record Step(int have, boolean done) {
    }

    record Streak(int days, int best) {
        static final Streak NONE = new Streak(0, 0);
    }

    /** What a visit did. first: the first one today. */
    record Visit(boolean first, Streak streak, Progression.Paid paid) {
    }

    /** Something finished: a quest (its place in the day), all three, or an achievement. */
    record Done(int quest, boolean all, Goals.Goal goal, Progression.Paid paid) {
    }

    private QuestStore() {
    }

    // ---- The day ----------------------------------------------------------------------------

    static Day day(Connection c, String day) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT content FROM quest_days WHERE day = ?")) {
            s.setString(1, day);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? parse(rs.getString(1)) : null;
            }
        }
    }

    static Day parse(String json) {
        try {
            Day d = new Gson().fromJson(json, Day.class);
            return d == null || d.quests() == null ? null : new Day(d.quests(), d.games() == null ? List.of() : d.games());
        } catch (JsonSyntaxException e) {
            return null;
        }
    }

    /** Saves the day unless another server was first; the one that counts is returned. */
    static Day begin(Connection c, String day, Day mine) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT OR IGNORE INTO quest_days (day, content) VALUES (?, ?)")) {
            s.setString(1, day);
            s.setString(2, new Gson().toJson(mine));
            s.executeUpdate();
        }
        return day(c, day);
    }

    /** The games of the last day on which a server knew them. */
    static List<String> lastGames(Connection c) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT content FROM quest_days ORDER BY day DESC LIMIT 30"); ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                Day d = parse(rs.getString(1));
                if (d != null && !d.games().isEmpty()) {
                    return d.games();
                }
            }
        }
        return List.of();
    }

    /** One of each size, none of them yesterday's. The same day and lists always give the same quests. */
    static List<Daily> pick(QuestSettings s, String day, Set<String> yesterday, Map<String, String> games) {
        Random random = new Random(day.hashCode() * 31L);
        List<Daily> out = new ArrayList<>();
        Set<String> types = new HashSet<>();
        for (String size : QuestSettings.SIZES) {
            List<QuestSettings.Quest> all = s.daily().getOrDefault(size, List.of()).stream().filter(q -> !q.type().equals("play-game") || !games.isEmpty()).toList();
            // Not yesterday's and not twice the same sort on a day, as far as there are others.
            List<QuestSettings.Quest> left = all.stream().filter(q -> !yesterday.contains(q.id()) && !types.contains(q.type())).toList();
            if (left.isEmpty()) {
                left = all.stream().filter(q -> !yesterday.contains(q.id())).toList();
            }
            if (left.isEmpty()) {
                left = all;
            }
            if (left.isEmpty()) {
                continue;
            }
            QuestSettings.Quest q = left.get(random.nextInt(left.size()));
            types.add(q.type());
            String game = q.type().equals("play-game") ? games.keySet().stream().sorted().toList().get(random.nextInt(games.size())) : "";
            out.add(new Daily(q.id(), q.type(), game, q.amount(), q.coins(), q.xp(), q.text().replace("<game>", games.getOrDefault(game, game))));
        }
        return out;
    }

    // ---- Quests -----------------------------------------------------------------------------

    static List<Step> steps(Connection c, UUID id, String day, int quests) throws SQLException {
        Step[] out = new Step[quests];
        Arrays.fill(out, new Step(0, false));
        try (PreparedStatement s = c.prepareStatement("SELECT slot, have, done FROM quest_progress WHERE uuid = ? AND day = ?")) {
            s.setString(1, id.toString());
            s.setString(2, day);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    if (rs.getInt(1) >= 0 && rs.getInt(1) < quests) {
                        out[rs.getInt(1)] = new Step(rs.getInt(2), rs.getInt(3) == 1);
                    }
                }
            }
        }
        return List.of(out);
    }

    /** What a player just did, by type of quest: how much of it. game: which game, for "play-game" and "different". */
    static List<Done> count(Connection c, UUID id, String day, List<Daily> quests, Map<String, Integer> did, String game, QuestSettings s, Progression.Context ctx) throws SQLException {
        List<Done> out = new ArrayList<>();
        for (int i = 0; i < quests.size(); i++) {
            Daily q = quests.get(i);
            int more = q.type().equals("play-game") && !q.game().equals(game) ? 0 : did.getOrDefault(q.type().equals("play-game") || q.type().equals("different") ? "play" : q.type(), 0);
            if (more <= 0) {
                continue;
            }
            try (PreparedStatement p = c.prepareStatement("INSERT OR IGNORE INTO quest_progress (uuid, day, slot, have, done, seen) VALUES (?, ?, ?, 0, 0, '')")) {
                p.setString(1, id.toString());
                p.setString(2, day);
                p.setInt(3, i);
                p.executeUpdate();
            }
            int have;
            boolean done;
            String seen;
            try (PreparedStatement p = c.prepareStatement("SELECT have, done, seen FROM quest_progress WHERE uuid = ? AND day = ? AND slot = ?")) {
                p.setString(1, id.toString());
                p.setString(2, day);
                p.setInt(3, i);
                try (ResultSet rs = p.executeQuery()) {
                    rs.next();
                    have = rs.getInt(1);
                    done = rs.getInt(2) == 1;
                    seen = rs.getString(3) == null ? "" : rs.getString(3);
                }
            }
            if (done) {
                continue;
            }
            if (q.type().equals("different")) {
                Set<String> games = new LinkedHashSet<>(seen.isEmpty() ? List.of() : List.of(seen.split(",")));
                if (!games.add(game)) {
                    continue;
                }
                seen = String.join(",", games);
                have = games.size();
            } else {
                have += more;
            }
            boolean now = have >= q.need();
            // done = 0 once more, so that two servers can never both pay it.
            try (PreparedStatement p = c.prepareStatement("UPDATE quest_progress SET have = ?, done = ?, seen = ? WHERE uuid = ? AND day = ? AND slot = ? AND done = 0")) {
                p.setInt(1, Math.min(have, q.need()));
                p.setInt(2, now ? 1 : 0);
                p.setString(3, seen);
                p.setString(4, id.toString());
                p.setString(5, day);
                p.setInt(6, i);
                if (p.executeUpdate() == 0) {
                    continue;
                }
            }
            if (now) {
                out.add(new Done(i, false, null, Progression.earn(c, id, q.coins(), q.xp(), "quest", q.text(), ctx)));
            }
        }
        if (!out.isEmpty() && quests.size() > 1 && steps(c, id, day, quests.size()).stream().allMatch(Step::done) && RewardFlags.claim(c, id, "quests-all:" + day)) {
            out.add(new Done(-1, true, null, Progression.earn(c, id, s.allCoins(), s.allXp(), "quest", "All of the day's quests", ctx)));
        }
        return out;
    }

    // ---- Streaks ----------------------------------------------------------------------------

    static Streak streak(Connection c, UUID id, String day) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT last_day, streak, best FROM login_streaks WHERE uuid = ?")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                if (!rs.next()) {
                    return Streak.NONE;
                }
                // One that was broken is over from the moment the day was missed.
                boolean going = rs.getString(1).equals(day) || rs.getString(1).equals(LocalDate.parse(day).minusDays(1).toString());
                return new Streak(going ? rs.getInt(2) : 0, rs.getInt(3));
            }
        }
    }

    static Visit visit(Connection c, UUID id, String day, QuestSettings s, Progression.Context ctx) throws SQLException {
        Streak before = streak(c, id, day);
        int days = before.days() + 1;
        try (PreparedStatement p = c.prepareStatement("INSERT OR IGNORE INTO login_streaks (uuid, last_day, streak, best) VALUES (?, '2000-01-01', 0, 0)")) {
            p.setString(1, id.toString());
            p.executeUpdate();
        }
        try (PreparedStatement p = c.prepareStatement("UPDATE login_streaks SET last_day = ?, streak = ?, best = ? WHERE uuid = ? AND last_day < ?")) {
            p.setString(1, day);
            p.setInt(2, days);
            p.setInt(3, Math.max(days, before.best()));
            p.setString(4, id.toString());
            p.setString(5, day);
            if (p.executeUpdate() == 0) {
                return new Visit(false, before, null); // was here today already, on this server or another
            }
        }
        long coins = s.streakPay(days);
        return new Visit(true, new Streak(days, Math.max(days, before.best())), coins > 0 ? Progression.reward(c, id, coins, 0, "streak", days + (days == 1 ? " day" : " days in a row"), ctx) : null);
    }

    // ---- Achievements -----------------------------------------------------------------------

    static Goals.Facts facts(Connection c, UUID id) throws SQLException {
        Map<String, Goals.Game> games = new HashMap<>();
        try (PreparedStatement s = c.prepareStatement("SELECT game, played, wins, kills, play_ms FROM minigame_stats WHERE uuid = ?")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    games.put(rs.getString(1), new Goals.Game(rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5)));
                }
            }
        }
        return new Goals.Facts(games, number(c, "SELECT total_ms FROM playtime WHERE uuid = ?", id), (int) number(c, "SELECT level FROM levels WHERE uuid = ?", id),
                (int) number(c, "SELECT best FROM login_streaks WHERE uuid = ?", id), number(c, "SELECT COUNT(*) FROM quest_progress WHERE done = 1 AND uuid = ?", id));
    }

    private static long number(Connection c, String sql, UUID id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    /** The ids of the achievements a player has. */
    static Set<String> earned(Connection c, UUID id) throws SQLException {
        Set<String> out = new HashSet<>();
        try (PreparedStatement s = c.prepareStatement("SELECT reward FROM reward_flags WHERE uuid = ? AND reward LIKE 'achievement:%'")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    out.add(rs.getString(1).substring("achievement:".length()));
                }
            }
        }
        return out;
    }

    /** Pays every achievement that is reached and was not paid yet. */
    static List<Done> achieve(Connection c, UUID id, List<Goals.Goal> goals, Set<String> playable, QuestSettings s, Progression.Context ctx) throws SQLException {
        Set<String> have = earned(c, id);
        Goals.Facts facts = facts(c, id);
        List<Done> out = new ArrayList<>();
        for (Goals.Goal g : goals) {
            if (!have.contains(g.id()) && Goals.have(g, s, facts, playable) >= g.need() && RewardFlags.claim(c, id, g.flag())) {
                out.add(new Done(-1, false, g, Progression.reward(c, id, g.coins(), g.xp(), "achievement", g.name(), ctx)));
            }
        }
        return out;
    }
}
