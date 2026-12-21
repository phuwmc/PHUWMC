package com.phuwmc.core.moderation;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The moderation history, in SQL. Every ban, mute, warning, kick, freeze and banish is
 * one row, kept forever. A ban, mute or freeze is active while "ended" is empty and it
 * hasn't expired; when it ends, ended/ended_by/end_note say when, by whom and why
 * ("expired", "lifted", "replaced").
 */
public final class Punishments {

    public enum Type {
        BAN, MUTE, WARN, KICK, FREEZE, BANISH;

        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        /** Types that last for a while (and can be active). */
        public boolean lasting() {
            return this == BAN || this == MUTE || this == FREEZE;
        }

        public static Type of(String id) {
            return valueOf(id.toUpperCase(java.util.Locale.ROOT));
        }
    }

    /** One history entry. expires null = permanent (or not applicable); ended null = not ended. */
    public record Entry(long id, UUID uuid, String name, Type type, String reason, UUID actorUuid, String actorName,
                        long created, Long expires, Long ended, String endedBy, String endNote) {

        public boolean permanent() {
            return expires == null;
        }

        public boolean activeAt(long now) {
            return type.lasting() && ended == null && (expires == null || expires > now);
        }

        public boolean expiredAt(long now) {
            return type.lasting() && ended == null && expires != null && expires <= now;
        }
    }

    private Punishments() {
    }

    static Entry read(ResultSet rs) throws SQLException {
        String actor = rs.getString("actor_uuid");
        long expires = rs.getLong("expires");
        boolean noExpiry = rs.wasNull();
        long ended = rs.getLong("ended");
        boolean notEnded = rs.wasNull();
        return new Entry(rs.getLong("id"), UUID.fromString(rs.getString("uuid")), rs.getString("name"),
                Type.of(rs.getString("type")), rs.getString("reason"), actor == null ? null : UUID.fromString(actor),
                rs.getString("actor_name"), rs.getLong("created"), noExpiry ? null : expires,
                notEnded ? null : ended, rs.getString("ended_by"), rs.getString("end_note"));
    }

    /** Notes where an action came from ("command" or "gui"). */
    public static void setVia(Connection c, long id, String via) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("UPDATE punishments SET via=? WHERE id=?")) {
            s.setString(1, via);
            s.setLong(2, id);
            s.executeUpdate();
        }
    }

    /**
     * Records a punishment. For bans, mutes and freezes, any active one of the same type for
     * the player is ended first ("replaced"), so a player has at most one of each.
     */
    public static Entry add(Connection c, UUID uuid, String name, Type type, String reason, UUID actorUuid,
                            String actorName, long now, Long expires) throws SQLException {
        if (type.lasting()) {
            end(c, uuid, type, actorName, "replaced", now);
        }
        try (PreparedStatement s = c.prepareStatement("INSERT INTO punishments(uuid, name, type, reason, actor_uuid,"
                + " actor_name, created, expires) VALUES(?,?,?,?,?,?,?,?)", java.sql.Statement.RETURN_GENERATED_KEYS)) {
            s.setString(1, uuid.toString());
            s.setString(2, name);
            s.setString(3, type.id());
            s.setString(4, reason);
            s.setString(5, actorUuid == null ? null : actorUuid.toString());
            s.setString(6, actorName);
            s.setLong(7, now);
            if (expires == null) {
                s.setNull(8, Types.INTEGER);
            } else {
                s.setLong(8, expires);
            }
            s.executeUpdate();
            long id;
            try (ResultSet keys = s.getGeneratedKeys()) {
                keys.next();
                id = keys.getLong(1);
            }
            return new Entry(id, uuid, name, type, reason, actorUuid, actorName, now, expires, null, null, null);
        }
    }

    /** Ends the player's active punishment of that type. Returns the entry that was ended, or null. */
    public static Entry end(Connection c, UUID uuid, Type type, String by, String note, long now) throws SQLException {
        Entry active = active(c, uuid, type, now);
        if (active == null) {
            return null;
        }
        try (PreparedStatement s = c.prepareStatement("UPDATE punishments SET ended=?, ended_by=?, end_note=? WHERE id=?")) {
            s.setLong(1, now);
            s.setString(2, by);
            s.setString(3, note);
            s.setLong(4, active.id());
            s.executeUpdate();
        }
        return active;
    }

    /** The player's active ban, mute or freeze, or null. */
    public static Entry active(Connection c, UUID uuid, Type type, long now) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT * FROM punishments WHERE uuid=? AND type=? AND ended IS NULL"
                + " AND (expires IS NULL OR expires > ?) ORDER BY created DESC LIMIT 1")) {
            s.setString(1, uuid.toString());
            s.setString(2, type.id());
            s.setLong(3, now);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? read(rs) : null;
            }
        }
    }

    /** Every active ban, mute and freeze (loaded into memory at startup). */
    public static List<Entry> allActive(Connection c, long now) throws SQLException {
        List<Entry> out = new ArrayList<>();
        try (PreparedStatement s = c.prepareStatement("SELECT * FROM punishments WHERE ended IS NULL"
                + " AND type IN ('ban','mute','freeze') AND (expires IS NULL OR expires > ?)")) {
            s.setLong(1, now);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    out.add(read(rs));
                }
            }
        }
        return out;
    }

    /** Marks punishments whose time is up as ended ("expired", at their expiry time). Returns them. */
    public static List<Entry> expire(Connection c, long now) throws SQLException {
        List<Entry> out = new ArrayList<>();
        try (PreparedStatement s = c.prepareStatement("SELECT * FROM punishments WHERE ended IS NULL"
                + " AND expires IS NOT NULL AND expires <= ?")) {
            s.setLong(1, now);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    out.add(read(rs));
                }
            }
        }
        try (PreparedStatement s = c.prepareStatement("UPDATE punishments SET ended=expires, ended_by='CONSOLE',"
                + " end_note='expired' WHERE ended IS NULL AND expires IS NOT NULL AND expires <= ?")) {
            s.setLong(1, now);
            s.executeUpdate();
        }
        return out;
    }

    /** A player's history, newest first. */
    public static List<Entry> history(Connection c, UUID uuid, int offset, int limit) throws SQLException {
        List<Entry> out = new ArrayList<>();
        try (PreparedStatement s = c.prepareStatement("SELECT * FROM punishments WHERE uuid=? ORDER BY created DESC, id DESC"
                + " LIMIT ? OFFSET ?")) {
            s.setString(1, uuid.toString());
            s.setInt(2, limit);
            s.setInt(3, offset);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    out.add(read(rs));
                }
            }
        }
        return out;
    }

    /** Recent actions on everyone, newest first; type null = every type. */
    public static List<Entry> recent(Connection c, Type type, int offset, int limit) throws SQLException {
        List<Entry> out = new ArrayList<>();
        String where = type == null ? "" : " WHERE type=?";
        try (PreparedStatement s = c.prepareStatement("SELECT * FROM punishments" + where
                + " ORDER BY created DESC, id DESC LIMIT ? OFFSET ?")) {
            int i = 1;
            if (type != null) {
                s.setString(i++, type.id());
            }
            s.setInt(i++, limit);
            s.setInt(i, offset);
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    out.add(read(rs));
                }
            }
        }
        return out;
    }

    public static int countRecent(Connection c, Type type) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT COUNT(*) FROM punishments" + (type == null ? "" : " WHERE type=?"))) {
            if (type != null) {
                s.setString(1, type.id());
            }
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    public static int[] counts(Connection c, UUID uuid) throws SQLException {
        int[] n = new int[Type.values().length + 1];
        try (PreparedStatement s = c.prepareStatement("SELECT type, COUNT(*) FROM punishments WHERE uuid=? GROUP BY type")) {
            s.setString(1, uuid.toString());
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    int count = rs.getInt(2);
                    n[Type.of(rs.getString(1)).ordinal()] = count;
                    n[n.length - 1] += count;
                }
            }
        }
        return n;
    }

    // ---- Things to do when an offline player next joins -------------------------------

    public static void addPending(Connection c, UUID uuid, String action, String data, long now) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT OR REPLACE INTO pending_actions(uuid, action, data, created)"
                + " VALUES(?,?,?,?)")) {
            s.setString(1, uuid.toString());
            s.setString(2, action);
            s.setString(3, data);
            s.setLong(4, now);
            s.executeUpdate();
        }
    }

    /** Takes (and deletes) everything waiting for this player: action -> data. */
    public static List<String[]> takePending(Connection c, UUID uuid) throws SQLException {
        List<String[]> out = new ArrayList<>();
        try (PreparedStatement s = c.prepareStatement("SELECT action, data FROM pending_actions WHERE uuid=? ORDER BY created")) {
            s.setString(1, uuid.toString());
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    out.add(new String[]{rs.getString(1), rs.getString(2)});
                }
            }
        }
        try (PreparedStatement s = c.prepareStatement("DELETE FROM pending_actions WHERE uuid=?")) {
            s.setString(1, uuid.toString());
            s.executeUpdate();
        }
        return out;
    }

    /** Drops one waiting action of this player (it has just been done). */
    public static void takePending(Connection c, UUID uuid, String action) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("DELETE FROM pending_actions WHERE uuid=? AND action=?")) {
            s.setString(1, uuid.toString());
            s.setString(2, action);
            s.executeUpdate();
        }
    }

    // ---- Vanish -----------------------------------------------------------------------

    public static List<UUID> vanished(Connection c) throws SQLException {
        List<UUID> out = new ArrayList<>();
        try (var rs = c.createStatement().executeQuery("SELECT uuid FROM vanished")) {
            while (rs.next()) {
                out.add(UUID.fromString(rs.getString(1)));
            }
        }
        return out;
    }

    public static void setVanished(Connection c, UUID uuid, boolean on, long now) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(on ? "INSERT OR IGNORE INTO vanished(uuid, since) VALUES(?, ?)"
                : "DELETE FROM vanished WHERE uuid=?")) {
            s.setString(1, uuid.toString());
            if (on) {
                s.setLong(2, now);
            }
            s.executeUpdate();
        }
    }
}
