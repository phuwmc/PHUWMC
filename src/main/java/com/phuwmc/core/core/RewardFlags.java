package com.phuwmc.core.core;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

/**
 * Rewards that may only ever be paid once per player ("first-join", "verification",
 * "level:10"...). Claim the flag inside the same transaction that pays the reward:
 * if anything fails, both roll back, and a second claim can never succeed.
 */
public final class RewardFlags {

    private RewardFlags() {
    }

    /** @return true the first time for this player and reward, false every time after */
    public static boolean claim(Connection c, UUID uuid, String reward) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("INSERT OR IGNORE INTO reward_flags(uuid, reward, time) VALUES(?,?,?)")) {
            s.setString(1, uuid.toString());
            s.setString(2, reward);
            s.setLong(3, System.currentTimeMillis());
            return s.executeUpdate() == 1;
        }
    }

    /** Every reward of this player whose name starts like this. */
    public static java.util.Set<String> all(Connection c, UUID uuid, String start) throws SQLException {
        java.util.Set<String> out = new java.util.HashSet<>();
        try (PreparedStatement s = c.prepareStatement("SELECT reward FROM reward_flags WHERE uuid=?")) {
            s.setString(1, uuid.toString());
            try (ResultSet rs = s.executeQuery()) {
                while (rs.next()) {
                    if (rs.getString(1).startsWith(start)) {
                        out.add(rs.getString(1));
                    }
                }
            }
        }
        return out;
    }

    public static boolean has(Connection c, UUID uuid, String reward) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("SELECT 1 FROM reward_flags WHERE uuid=? AND reward=?")) {
            s.setString(1, uuid.toString());
            s.setString(2, reward);
            try (ResultSet rs = s.executeQuery()) {
                return rs.next();
            }
        }
    }
}
