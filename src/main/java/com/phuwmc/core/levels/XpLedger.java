package com.phuwmc.core.levels;

import com.phuwmc.core.core.Durations;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

/**
 * XP and levels in SQL. Every method runs inside the caller's transaction, so XP is saved
 * together with whatever earned it (playtime, a reward and its once-only flag).
 *
 * The stored level is recalculated from XP on every change, so a new curve in levels.yml
 * applies the next time a player gains XP (and {@link #recalculate} applies it at once).
 */
public final class XpLedger {

    /** What a change did. Levels are equal when the player didn't level up. */
    public record Change(long xpBefore, long xpAfter, int levelBefore, int levelAfter) {
        public boolean levelledUp() {
            return levelAfter > levelBefore;
        }

        public long gained() {
            return xpAfter - xpBefore;
        }
    }

    public record Stored(long xp, int level, long carryMs, boolean backfilled) {
    }

    private XpLedger() {
    }

    public static Stored get(Connection c, UUID id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT xp, level, carry_ms, backfilled FROM levels WHERE uuid=?")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? new Stored(rs.getLong(1), rs.getInt(2), rs.getLong(3), rs.getInt(4) != 0)
                        : new Stored(0, 1, 0, false);
            }
        }
    }

    private static void ensure(Connection c, UUID id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT OR IGNORE INTO levels(uuid) VALUES(?)")) {
            s.setString(1, id.toString());
            s.executeUpdate();
        }
    }

    /**
     * Adds XP (negative takes it away, never below 0) and logs it.
     *
     * @param source short tag for the log: "verification", "community", "admin", "level-reward"...
     */
    public static Change add(Connection c, UUID id, long amount, String source, String note, LevelCurve curve) throws SQLException {
        Change change = apply(c, id, amount, curve);
        if (change.gained() != 0) {
            log(c, id, change.gained(), source, note);
        }
        return change;
    }

    private static Change apply(Connection c, UUID id, long amount, LevelCurve curve) throws SQLException {
        ensure(c, id);
        Stored before = get(c, id);
        long after = Math.max(0, saturatedAdd(before.xp(), amount));
        int levelBefore = curve.levelFor(before.xp());
        int levelAfter = curve.levelFor(after);
        try (PreparedStatement s = c.prepareStatement("UPDATE levels SET xp=?, level=? WHERE uuid=?")) {
            s.setLong(1, after);
            s.setInt(2, levelAfter);
            s.setString(3, id.toString());
            s.executeUpdate();
        }
        return new Change(before.xp(), after, levelBefore, levelAfter);
    }

    /**
     * XP for active (not AFK) playtime. Time that doesn't add up to a whole XP point yet
     * is carried over, so nothing is lost between saves. Not logged per save (it would be
     * one row a minute per player); the playtime table is the record.
     */
    public static Change addPlaytime(Connection c, UUID id, long activeMs, long xpPerHour, LevelCurve curve) throws SQLException {
        return addPlaytime(c, id, activeMs, xpPerHour, 0, 0, curve);
    }

    /**
     * XP for playtime; AFK time counts at its own rate (usually 0). Also marks the player as
     * tracked, so a later backfill can never count this time a second time.
     */
    public static Change addPlaytime(Connection c, UUID id, long activeMs, long xpPerHour, long afkMs, long afkXpPerHour,
                                     LevelCurve curve) throws SQLException {
        ensure(c, id);
        try (PreparedStatement s = c.prepareStatement("UPDATE levels SET backfilled=1 WHERE uuid=? AND backfilled=0")) {
            s.setString(1, id.toString());
            s.executeUpdate();
        }
        if (afkMs > 0 && afkXpPerHour > 0 && xpPerHour > 0) {
            // AFK time as the active time that would give the same XP.
            activeMs += afkMs * afkXpPerHour / xpPerHour;
        }
        if (activeMs <= 0 || xpPerHour <= 0) {
            Stored s = get(c, id);
            int level = curve.levelFor(s.xp());
            return new Change(s.xp(), s.xp(), level, level);
        }
        Stored before = get(c, id);
        long carry = before.carryMs() + activeMs;
        // levels.yml caps xp-per-hour at 100,000, so this can't overflow for any real playtime.
        long gain = carry * xpPerHour / Durations.HOUR;
        // Time used by those XP points, rounded up so XP is never given early.
        long used = (gain * Durations.HOUR + xpPerHour - 1) / xpPerHour;
        long rest = Math.max(0, carry - used);
        try (PreparedStatement s = c.prepareStatement("UPDATE levels SET carry_ms=? WHERE uuid=?")) {
            s.setLong(1, rest);
            s.setString(2, id.toString());
            s.executeUpdate();
        }
        return apply(c, id, gain, curve);
    }

    /**
     * Once per player: XP for the active playtime recorded before levels existed.
     * Must run before any new playtime is added, so no time is counted twice.
     *
     * @return the change, or null if this player was already backfilled
     */
    public static Change backfill(Connection c, UUID id, long xpPerHour, LevelCurve curve) throws SQLException {
        ensure(c, id);
        if (get(c, id).backfilled()) {
            return null;
        }
        long active = 0;
        try (PreparedStatement s = c.prepareStatement("SELECT total_ms - afk_ms FROM playtime WHERE uuid=?")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                if (rs.next()) {
                    active = Math.max(0, rs.getLong(1));
                }
            }
        }
        try (PreparedStatement s = c.prepareStatement("UPDATE levels SET backfilled=1 WHERE uuid=?")) {
            s.setString(1, id.toString());
            s.executeUpdate();
        }
        if (active <= 0 || xpPerHour <= 0) {
            return null;
        }
        Change change = addPlaytime(c, id, active, xpPerHour, curve);
        if (change.gained() > 0) {
            log(c, id, change.gained(), "backfill", Durations.format(active) + " of active playtime before levels");
        }
        return change;
    }

    /** Sets a player's XP (admin). */
    public static Change set(Connection c, UUID id, long xp, String note, LevelCurve curve) throws SQLException {
        ensure(c, id);
        long current = get(c, id).xp();
        return add(c, id, Math.max(0, xp) - current, "admin", note, curve);
    }

    /** Recalculates every stored level after the curve changed. @return rows changed */
    public static int recalculate(Connection c, LevelCurve curve) throws SQLException {
        int changed = 0;
        try (PreparedStatement q = c.prepareStatement("SELECT uuid, xp, level FROM levels");
             PreparedStatement u = c.prepareStatement("UPDATE levels SET level=? WHERE uuid=?");
             ResultSet rs = q.executeQuery()) {
            while (rs.next()) {
                int level = curve.levelFor(rs.getLong(2));
                if (level != rs.getInt(3)) {
                    u.setInt(1, level);
                    u.setString(2, rs.getString(1));
                    u.executeUpdate();
                    changed++;
                }
            }
        }
        return changed;
    }

    public record Entry(int rank, UUID uuid, String name, long xp, int level) {
    }

    /** Highest XP first. */
    public static java.util.List<Entry> top(Connection c, int offset, int limit) throws SQLException {
        java.util.List<Entry> out = new java.util.ArrayList<>();
        try (PreparedStatement s = c.prepareStatement("SELECT l.uuid, p.name, l.xp, l.level FROM levels l"
                + " LEFT JOIN players p ON p.uuid = l.uuid WHERE l.xp > 0 ORDER BY l.xp DESC, l.uuid LIMIT ? OFFSET ?")) {
            s.setInt(1, limit);
            s.setInt(2, offset);
            try (ResultSet rs = s.executeQuery()) {
                int rank = offset;
                while (rs.next()) {
                    String uuid = rs.getString(1);
                    out.add(new Entry(++rank, UUID.fromString(uuid), rs.getString(2) == null ? uuid : rs.getString(2),
                            rs.getLong(3), rs.getInt(4)));
                }
            }
        }
        return out;
    }

    private static void log(Connection c, UUID id, long amount, String source, String note) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT INTO xp_log(time, uuid, amount, source, note) VALUES(?,?,?,?,?)")) {
            s.setLong(1, System.currentTimeMillis());
            s.setString(2, id.toString());
            s.setLong(3, amount);
            s.setString(4, source);
            s.setString(5, note);
            s.executeUpdate();
        }
    }

    private static long saturatedAdd(long a, long b) {
        long r = a + b;
        if (((a ^ r) & (b ^ r)) < 0) {
            return b > 0 ? Long.MAX_VALUE : Long.MIN_VALUE;
        }
        return r;
    }
}
