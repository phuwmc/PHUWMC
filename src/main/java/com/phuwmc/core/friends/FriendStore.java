package com.phuwmc.core.friends;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Friends in the database: a row from each to the other once they are, and one row (state 0) while one has only asked. */
final class FriendStore {

    static final int MOST = 100;

    /** How things stand with someone. */
    enum Link { FRIEND, SENT, ASKED }

    enum Result { ASKED, FRIENDS, ALREADY, ALREADY_ASKED, FULL, THEY_ARE_FULL, GONE }

    /** Someone a player is friends with, asked, or was asked by. */
    record Friend(UUID id, String name, Link link, long since) {
    }

    private FriendStore() {
    }

    static Map<UUID, Friend> of(Connection c, UUID me) throws SQLException {
        Map<UUID, Friend> out = new LinkedHashMap<>();
        String sql = "SELECT f.friend, p.name, f.state, f.since FROM friends f LEFT JOIN players p ON p.uuid = f.friend WHERE f.uuid = ? ORDER BY f.since";
        try (PreparedStatement s = c.prepareStatement(sql)) {
            s.setString(1, me.toString());
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    UUID id = UUID.fromString(rs.getString(1));
                    out.put(id, new Friend(id, rs.getString(2) == null ? "?" : rs.getString(2), rs.getInt(3) == 1 ? Link.FRIEND : Link.SENT, rs.getLong(4)));
                }
            }
        }
        try (PreparedStatement s = c.prepareStatement("SELECT f.uuid, p.name, f.since FROM friends f LEFT JOIN players p ON p.uuid = f.uuid WHERE f.friend = ? AND f.state = 0 ORDER BY f.since")) {
            s.setString(1, me.toString());
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    UUID id = UUID.fromString(rs.getString(1));
                    out.putIfAbsent(id, new Friend(id, rs.getString(2) == null ? "?" : rs.getString(2), Link.ASKED, rs.getLong(3)));
                }
            }
        }
        return out;
    }

    private static Integer state(Connection c, UUID from, UUID to) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT state FROM friends WHERE uuid = ? AND friend = ?")) {
            s.setString(1, from.toString());
            s.setString(2, to.toString());
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getInt(1) : null;
            }
        }
    }

    private static int count(Connection c, UUID id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM friends WHERE uuid = ?")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    private static void put(Connection c, UUID from, UUID to, int state, long now) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("DELETE FROM friends WHERE uuid = ? AND friend = ?")) {
            s.setString(1, from.toString());
            s.setString(2, to.toString());
            s.executeUpdate();
        }
        try (PreparedStatement s = c.prepareStatement("INSERT INTO friends (uuid, friend, state, since) VALUES (?, ?, ?, ?)")) {
            s.setString(1, from.toString());
            s.setString(2, to.toString());
            s.setInt(3, state);
            s.setLong(4, now);
            s.executeUpdate();
        }
    }

    /** Asks someone, or says yes when they asked first. */
    static Result add(Connection c, UUID me, UUID them, long now) throws SQLException {
        Integer mine = state(c, me, them), theirs = state(c, them, me);
        if (mine != null && mine == 1) {
            return Result.ALREADY;
        }
        // The row of asking counts too, so nobody can ask the whole server.
        if (mine == null && count(c, me) >= MOST) {
            return Result.FULL;
        }
        if (theirs != null) {
            put(c, me, them, 1, now);
            put(c, them, me, 1, now);
            return Result.FRIENDS;
        }
        if (mine != null) {
            return Result.ALREADY_ASKED;
        }
        if (count(c, them) >= MOST) {
            return Result.THEY_ARE_FULL;
        }
        put(c, me, them, 0, now);
        return Result.ASKED;
    }

    /** Says yes, and only that: a request that was taken back is gone, and its old button asks nothing. */
    static Result accept(Connection c, UUID me, UUID them, long now) throws SQLException {
        Integer mine = state(c, me, them);
        return (mine == null || mine != 1) && state(c, them, me) == null ? Result.GONE : add(c, me, them, now);
    }

    /** Ends it from both sides: friends, one's own request, or theirs. Whether there was anything. */
    static boolean remove(Connection c, UUID me, UUID them) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("DELETE FROM friends WHERE (uuid = ? AND friend = ?) OR (uuid = ? AND friend = ?)")) {
            s.setString(1, me.toString());
            s.setString(2, them.toString());
            s.setString(3, them.toString());
            s.setString(4, me.toString());
            return s.executeUpdate() > 0;
        }
    }
}
