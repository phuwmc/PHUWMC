package com.phuwmc.core.minigames;

import com.phuwmc.core.economy.CoinLedger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

/**
 * Party Games bets placed with players' real coins (party.yml betting.coins: balance).
 *
 * A stake leaves the player's balance when the bet is placed and is written to party_bets in the
 * same transaction, so the coins are always either in the balance or in that table. A settled bet
 * pays out and removes the row; a bet that was never played is refunded. Rows still there when the
 * plugin starts (the server stopped mid-session) are refunded then.
 */
final class PartyBets {

    private PartyBets() {
    }

    /** The coins staked by this player right now (0 if none). */
    static long staked(Connection c, UUID id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT stake FROM party_bets WHERE uuid = ?")) {
            s.setString(1, id.toString());
            try (ResultSet rs = s.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    /**
     * Sets this player's stake (a new bet replaces the old one: only the difference moves).
     * Throws CoinLedger.CoinException NOT_ENOUGH, changing nothing, if they can't afford it.
     *
     * @return the balance afterwards
     */
    static long stake(Connection c, UUID id, long stake, long maxBalance) throws SQLException {
        long old = staked(c, id);
        long delta = stake - old;
        long balance;
        if (delta > 0) {
            balance = CoinLedger.spend(c, id, delta, "party-bet", "Party Games bet");
        } else if (delta < 0) {
            balance = CoinLedger.give(c, id, -delta, Long.MAX_VALUE, "party-bet", "CONSOLE", "Party Games bet lowered");
        } else {
            balance = CoinLedger.balance(c, id);
        }
        write(c, id, stake);
        return balance;
    }

    /**
     * Ends this player's bet: pays {@code payout} coins (0 for a lost bet) and removes it. Pays
     * nothing if there was no bet (already settled), so it can never pay twice.
     *
     * @return the balance afterwards, or -1 if there was no bet
     */
    static long settle(Connection c, UUID id, long payout, String note) throws SQLException {
        if (staked(c, id) <= 0) {
            return -1;
        }
        write(c, id, 0);
        if (payout > 0) {
            return CoinLedger.give(c, id, payout, Long.MAX_VALUE, "party-bet", "CONSOLE", note);
        }
        return CoinLedger.balance(c, id);
    }

    /** Gives this player's stake back. @return the coins returned (0 if there was no bet). */
    static long refund(Connection c, UUID id) throws SQLException {
        long stake = staked(c, id);
        if (stake > 0) {
            write(c, id, 0);
            CoinLedger.give(c, id, stake, Long.MAX_VALUE, "party-bet", "CONSOLE", "Party Games bet refunded");
        }
        return stake;
    }

    /** At startup: every stake left from a session that never finished goes back. @return how many. */
    static int refundAll(Connection c) throws SQLException {
        java.util.List<UUID> ids = new java.util.ArrayList<>();
        try (PreparedStatement s = c.prepareStatement("SELECT uuid FROM party_bets WHERE stake > 0");
             ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                ids.add(UUID.fromString(rs.getString(1)));
            }
        }
        for (UUID id : ids) {
            refund(c, id);
        }
        return ids.size();
    }

    private static void write(Connection c, UUID id, long stake) throws SQLException {
        if (stake <= 0) {
            try (PreparedStatement s = c.prepareStatement("DELETE FROM party_bets WHERE uuid = ?")) {
                s.setString(1, id.toString());
                s.executeUpdate();
            }
            return;
        }
        try (PreparedStatement s = c.prepareStatement(
                "INSERT INTO party_bets (uuid, stake) VALUES (?, ?) ON CONFLICT(uuid) DO UPDATE SET stake = excluded.stake")) {
            s.setString(1, id.toString());
            s.setLong(2, stake);
            s.executeUpdate();
        }
    }
}
