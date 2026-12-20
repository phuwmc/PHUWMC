package com.phuwmc.core.economy;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

/**
 * Coin balances and their history, in SQL. Every method must run inside one database
 * transaction (Database.transaction), on the single database thread, so a transfer is
 * checked and applied in one step: coins can't be spent twice, created or lost.
 */
public final class CoinLedger {

    /** Why a payment didn't happen. */
    public enum Failure { NOT_ENOUGH, TOO_RICH }

    public static final class CoinException extends SQLException {
        public final Failure failure;

        public CoinException(Failure failure) {
            super(failure.name());
            this.failure = failure;
        }
    }

    /** Balances after a payment. */
    public record Paid(long fromBalance, long toBalance) {
    }

    private CoinLedger() {
    }

    public static long balance(Connection c, UUID id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT coins FROM balances WHERE uuid=?")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    /** Gives a new player their starting balance, once. */
    public static void open(Connection c, UUID id, long starting) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT OR IGNORE INTO balances(uuid, coins) VALUES(?, ?)")) {
            s.setString(1, id.toString());
            s.setLong(2, Math.max(0, starting));
            if (s.executeUpdate() > 0 && starting > 0) {
                log(c, "start", null, id, starting, "CONSOLE", "starting balance");
            }
        }
    }

    /** Moves coins from one player to another. Throws CoinException (and changes nothing) if it can't. */
    public static Paid transfer(Connection c, UUID from, UUID to, long amount, long maxBalance, String actor) throws SQLException {
        if (amount <= 0 || from.equals(to)) {
            throw new IllegalArgumentException("amount must be positive and players different");
        }
        // Only takes the coins if the balance covers them, in the same statement.
        try (PreparedStatement s = c.prepareStatement("UPDATE balances SET coins = coins - ? WHERE uuid = ? AND coins >= ?")) {
            s.setLong(1, amount);
            s.setString(2, from.toString());
            s.setLong(3, amount);
            if (s.executeUpdate() != 1) {
                throw new CoinException(Failure.NOT_ENOUGH);
            }
        }
        add(c, to, amount, maxBalance);
        log(c, "pay", from, to, amount, actor, null);
        return new Paid(balance(c, from), balance(c, to));
    }

    /** Creates coins for a player (staff /givecoins, playtime rewards). */
    public static long give(Connection c, UUID to, long amount, long maxBalance, String kind, String actor, String note) throws SQLException {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        add(c, to, amount, maxBalance);
        log(c, kind, null, to, amount, actor, note);
        return balance(c, to);
    }

    /** Takes coins from a player for something they bought (e.g. a team teleport). Throws NOT_ENOUGH (and changes nothing) if they can't pay. */
    public static long spend(Connection c, UUID from, long amount, String kind, String note) throws SQLException {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        try (PreparedStatement s = c.prepareStatement("UPDATE balances SET coins = coins - ? WHERE uuid = ? AND coins >= ?")) {
            s.setLong(1, amount);
            s.setString(2, from.toString());
            s.setLong(3, amount);
            if (s.executeUpdate() != 1) {
                throw new CoinException(Failure.NOT_ENOUGH);
            }
        }
        log(c, kind, from, null, amount, "CONSOLE", note);
        return balance(c, from);
    }

    /** What staff /takecoins or /setcoins did: how much was taken (or the change) and the new balance. */
    public record Adjusted(long before, long after) {
    }

    /** Staff /takecoins: takes up to amount (never below 0). Logged. */
    public static Adjusted take(Connection c, UUID from, long amount, String actor) throws SQLException {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        long before = balance(c, from);
        long taken = Math.min(before, amount);
        if (taken > 0) {
            try (PreparedStatement s = c.prepareStatement("UPDATE balances SET coins = coins - ? WHERE uuid = ? AND coins >= ?")) {
                s.setLong(1, taken);
                s.setString(2, from.toString());
                s.setLong(3, taken);
                if (s.executeUpdate() != 1) {
                    throw new CoinException(Failure.NOT_ENOUGH);
                }
            }
            log(c, "take", from, null, taken, actor, null);
        }
        return new Adjusted(before, balance(c, from));
    }

    /** Staff /setcoins: sets the balance exactly (0 to maxBalance). Logged with the old balance. */
    public static Adjusted set(Connection c, UUID id, long value, long maxBalance, String actor) throws SQLException {
        if (value < 0) {
            throw new IllegalArgumentException("value must be 0 or more");
        }
        if (value > maxBalance) {
            throw new CoinException(Failure.TOO_RICH);
        }
        try (PreparedStatement s = c.prepareStatement("INSERT OR IGNORE INTO balances(uuid, coins) VALUES(?, 0)")) {
            s.setString(1, id.toString());
            s.executeUpdate();
        }
        long before = balance(c, id);
        try (PreparedStatement s = c.prepareStatement("UPDATE balances SET coins = ? WHERE uuid = ?")) {
            s.setLong(1, value);
            s.setString(2, id.toString());
            s.executeUpdate();
        }
        log(c, "set", null, id, value, actor, "was " + before);
        return new Adjusted(before, value);
    }

    private static void add(Connection c, UUID to, long amount, long maxBalance) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT OR IGNORE INTO balances(uuid, coins) VALUES(?, 0)")) {
            s.setString(1, to.toString());
            s.executeUpdate();
        }
        try (PreparedStatement s = c.prepareStatement("UPDATE balances SET coins = coins + ? WHERE uuid = ? AND coins <= ? - ?")) {
            s.setLong(1, amount);
            s.setString(2, to.toString());
            s.setLong(3, maxBalance);
            s.setLong(4, amount);
            if (s.executeUpdate() != 1) {
                throw new CoinException(Failure.TOO_RICH);
            }
        }
    }

    static void log(Connection c, String kind, UUID from, UUID to, long amount, String actor, String note) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(
                "INSERT INTO coin_log(time, kind, from_uuid, to_uuid, amount, actor, note) VALUES(?,?,?,?,?,?,?)")) {
            s.setLong(1, System.currentTimeMillis());
            s.setString(2, kind);
            s.setString(3, from == null ? null : from.toString());
            s.setString(4, to == null ? null : to.toString());
            s.setLong(5, amount);
            s.setString(6, actor);
            s.setString(7, note);
            s.executeUpdate();
        }
    }
}
