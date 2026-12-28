package com.phuwmc.core.parkour;

import com.phuwmc.core.core.RewardFlags;
import com.phuwmc.core.levels.Progression;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/** Everyone's fastest run (table parkour_times). */
final class ParkourStore {

    /** splits: the time at each checkpoint of the best run, then the finish. */
    record Best(String name, long time, List<Long> splits, int finished) {
    }

    /** What a finished run did. before: their best until now, or null. place: of their best now. record: it is the fastest of all. */
    record Finish(boolean best, Best before, int place, boolean record, Progression.Paid first) {
    }

    private ParkourStore() {
    }

    private static List<Long> splits(String s) {
        return s.isEmpty() ? List.of() : Arrays.stream(s.split(",")).map(Long::parseLong).toList();
    }

    static Best best(Connection c, UUID id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT name, best, splits, finished FROM parkour_times WHERE uuid = ?")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? new Best(rs.getString(1), rs.getLong(2), splits(rs.getString(3)), rs.getInt(4)) : null;
            }
        }
    }

    static List<Best> top(Connection c, int most) throws SQLException {
        List<Best> out = new ArrayList<>();
        try (PreparedStatement s = c.prepareStatement("SELECT name, best, splits, finished FROM parkour_times ORDER BY best, achieved LIMIT ?")) {
            s.setInt(1, most);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    out.add(new Best(rs.getString(1), rs.getLong(2), splits(rs.getString(3)), rs.getInt(4)));
                }
            }
        }
        return out;
    }

    /** Who ran the same time earlier stays in front. */
    static int place(Connection c, UUID id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM parkour_times o JOIN parkour_times m ON m.uuid = ?"
                + " WHERE o.best < m.best OR (o.best = m.best AND o.achieved < m.achieved)")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getInt(1) + 1 : 1;
            }
        }
    }

    static Finish finish(Connection c, UUID id, String name, List<Long> splits, long now, long coins, long xp, Progression.Context ctx) throws SQLException {
        long time = splits.get(splits.size() - 1);
        Best before = best(c, id);
        boolean best = before == null || time < before.time();
        String line = splits.stream().map(String::valueOf).collect(Collectors.joining(","));
        if (before == null) {
            try (PreparedStatement s = c.prepareStatement("INSERT INTO parkour_times (uuid, name, best, splits, achieved, finished) VALUES (?, ?, ?, ?, ?, 1)")) {
                s.setString(1, id.toString());
                s.setString(2, name);
                s.setLong(3, time);
                s.setString(4, line);
                s.setLong(5, now);
                s.executeUpdate();
            }
        } else {
            try (PreparedStatement s = c.prepareStatement(best ? "UPDATE parkour_times SET name = ?, finished = finished + 1, best = ?, splits = ?, achieved = ? WHERE uuid = ?"
                    : "UPDATE parkour_times SET name = ?, finished = finished + 1 WHERE uuid = ?")) {
                s.setString(1, name);
                if (best) {
                    s.setLong(2, time);
                    s.setString(3, line);
                    s.setLong(4, now);
                }
                s.setString(best ? 5 : 2, id.toString());
                s.executeUpdate();
            }
        }
        Progression.Paid first = (coins > 0 || xp > 0) && RewardFlags.claim(c, id, "parkour:first")
                ? Progression.reward(c, id, coins, xp, "parkour", "First parkour finish", ctx) : null;
        int place = place(c, id);
        return new Finish(best, before, place, best && place == 1, first);
    }

    /** Removes one player's time, or (id null) everyone's. The reward for the first finish is not paid again. */
    static int clear(Connection c, UUID id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(id == null ? "DELETE FROM parkour_times" : "DELETE FROM parkour_times WHERE uuid = ?")) {
            if (id != null) {
                s.setString(1, id.toString());
            }
            return s.executeUpdate();
        }
    }
}
