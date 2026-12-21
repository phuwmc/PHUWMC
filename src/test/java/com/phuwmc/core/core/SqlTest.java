package com.phuwmc.core.core;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SqlTest {

    @Test
    void insertOrIgnoreAndReplace() {
        assertEquals("INSERT IGNORE INTO reward_flags (uuid, reward, time) VALUES (?, ?, ?)",
                Sql.toMySql("INSERT OR IGNORE INTO reward_flags (uuid, reward, time) VALUES (?, ?, ?)"));
        assertEquals("REPLACE INTO x (a) VALUES (?)", Sql.toMySql("INSERT OR REPLACE INTO x (a) VALUES (?)"));
    }

    @Test
    void upsertsBecomeOnDuplicateKey() {
        assertEquals("INSERT INTO afk_scores (uuid, score) VALUES (?, ?) ON DUPLICATE KEY UPDATE score = score + VALUES(score)",
                Sql.toMySql("INSERT INTO afk_scores (uuid, score) VALUES (?, ?) ON CONFLICT(uuid) DO UPDATE SET score = score + excluded.score"));
        assertEquals("INSERT INTO coin_parties (uuid, count) VALUES (?, GREATEST(0, ?)) ON DUPLICATE KEY UPDATE count = GREATEST(0, count + VALUES(count))",
                Sql.toMySql("INSERT INTO coin_parties (uuid, count) VALUES (?, MAX(0, ?)) ON CONFLICT(uuid) DO UPDATE SET count = MAX(0, count + excluded.count)"));
        assertEquals("INSERT IGNORE INTO t (a) VALUES (?)", Sql.toMySql("INSERT INTO t (a) VALUES (?) ON CONFLICT(a) DO NOTHING"));
    }

    @Test
    void aggregatesAndQuotedTextAreLeftAlone() {
        String q = "SELECT MAX(id) FROM network_events WHERE note = 'MAX(1, 2)'";
        assertEquals(q, Sql.toMySql(q));
        assertEquals("SELECT GREATEST(best_score, MAX(x)) FROM t", Sql.toMySql("SELECT MAX(best_score, MAX(x)) FROM t"));
        assertEquals("SELECT CAST(ROUND(MAX(s.longest_hit)) AS SIGNED) FROM s",
                Sql.toMySql("SELECT CAST(ROUND(MAX(s.longest_hit)) AS INTEGER) FROM s"));
        String plain = "UPDATE balances SET coins = coins + ? WHERE uuid = ?";
        assertEquals(plain, Sql.toMySql(plain));
    }

    @Test
    void theSchemaUsesMySqlTypes() {
        Set<String> keys = Sql.keyColumns(Database.MIGRATIONS);
        assertTrue(keys.contains("players.uuid") && keys.contains("players.name_lower") && keys.contains("homes.name")
                && keys.contains("votes.vote_time"), keys.toString());
        assertEquals("CREATE TABLE coin_log (id BIGINT AUTO_INCREMENT PRIMARY KEY, time BIGINT NOT NULL, kind TEXT NOT NULL,"
                        + " from_uuid VARCHAR(191), to_uuid VARCHAR(191), amount BIGINT NOT NULL, actor TEXT NOT NULL, note TEXT)"
                        + " DEFAULT CHARSET=utf8mb4",
                Sql.toMySqlSchema("CREATE TABLE coin_log (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, kind TEXT NOT NULL,"
                        + " from_uuid TEXT, to_uuid TEXT, amount INTEGER NOT NULL, actor TEXT NOT NULL, note TEXT)", keys));
        assertEquals("ALTER TABLE punishments ADD COLUMN via VARCHAR(191) NOT NULL DEFAULT 'command'",
                Sql.toMySqlSchema("ALTER TABLE punishments ADD COLUMN via TEXT NOT NULL DEFAULT 'command'", keys));
        for (String[] step : Database.MIGRATIONS) {
            for (String sql : step) {
                String my = Sql.toMySqlSchema(sql, keys);
                assertFalse(my.contains("AUTOINCREMENT") || my.contains(" REAL") || my.contains(" INTEGER"), my);
            }
        }
    }
}
