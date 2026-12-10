package com.phuwmc.core.afk;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The AFK score: points a player has earned in the AFK Pool, kept for good in PHUWMC's database
 * (table afk_scores). Points are added in the same transaction as the pool reward they belong
 * to, so a reward that isn't paid adds nothing and one that is paid adds its points exactly once.
 */
public final class AfkScores {

    public record Entry(int place, UUID uuid, String name, long score) {
    }

    private AfkScores() {
    }

    /** Adds points to a player's score and returns the new total. */
    public static long add(Connection c, UUID id, long points) throws SQLException {
        if (points > 0) {
            try (PreparedStatement s = c.prepareStatement("INSERT INTO afk_scores (uuid, score) VALUES (?, ?)"
                    + " ON CONFLICT(uuid) DO UPDATE SET score = score + excluded.score")) {
                s.setString(1, id.toString());
                s.setLong(2, points);
                s.executeUpdate();
            }
        }
        return of(c, id);
    }

    public static long of(Connection c, UUID id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT score FROM afk_scores WHERE uuid = ?")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    /** The highest scores first; equal scores in a fixed order. */
    public static List<Entry> top(Connection c, int limit) throws SQLException {
        List<Entry> out = new ArrayList<>();
        try (PreparedStatement s = c.prepareStatement("SELECT a.uuid, p.name, a.score FROM afk_scores a"
                + " LEFT JOIN players p ON p.uuid = a.uuid WHERE a.score > 0 ORDER BY a.score DESC, a.uuid LIMIT ?")) {
            s.setInt(1, limit);
            try (ResultSet rs = s.executeQuery()) {
                int place = 0;
                while (rs.next()) {
                    String uuid = rs.getString(1);
                    out.add(new Entry(++place, UUID.fromString(uuid), rs.getString(2) == null ? uuid : rs.getString(2), rs.getLong(3)));
                }
            }
        }
        return out;
    }
}
