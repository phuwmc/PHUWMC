package com.phuwmc.core.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * PHUWMC's SQLite database (plugins/PHUWMC/data/phuwmc.db).
 *
 * Every query runs on one dedicated thread with one connection. That makes every
 * task atomic with respect to every other task: two coin transfers can never run at
 * the same time, so a balance can't be spent twice. The main server thread never
 * waits for the disk; results come back as futures.
 *
 * The schema is versioned with SQLite's user_version: each entry in {@link #MIGRATIONS}
 * runs once, in order, inside a transaction.
 */
public final class Database {

    /** Work done with the connection. Throwing rolls a transaction back. */
    @FunctionalInterface
    public interface Task<T> {
        T run(Connection connection) throws SQLException;
    }

    /**
     * Schema changes, in order. Never edit an entry once released; add a new one.
     * Index 0 brings a new database to version 1, and so on.
     */
    static final List<String[]> MIGRATIONS = List.<String[]>of(
            // 1: players (names, flight state)
            new String[]{
                    "CREATE TABLE players (uuid TEXT PRIMARY KEY, name TEXT NOT NULL, name_lower TEXT NOT NULL,"
                            + " last_seen INTEGER NOT NULL DEFAULT 0, flying INTEGER NOT NULL DEFAULT 0)",
                    "CREATE INDEX players_name ON players(name_lower)"
            },
            // 2: playtime and coins
            new String[]{
                    "CREATE TABLE playtime (uuid TEXT PRIMARY KEY, total_ms INTEGER NOT NULL DEFAULT 0,"
                            + " afk_ms INTEGER NOT NULL DEFAULT 0, window_ms INTEGER NOT NULL DEFAULT 0,"
                            + " window_afk_ms INTEGER NOT NULL DEFAULT 0, rewards_paid INTEGER NOT NULL DEFAULT 0)",
                    "CREATE INDEX playtime_total ON playtime(total_ms DESC)",
                    "CREATE TABLE balances (uuid TEXT PRIMARY KEY, coins INTEGER NOT NULL DEFAULT 0 CHECK (coins >= 0))",
                    "CREATE TABLE coin_log (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, kind TEXT NOT NULL,"
                            + " from_uuid TEXT, to_uuid TEXT, amount INTEGER NOT NULL, actor TEXT NOT NULL, note TEXT)",
                    "CREATE INDEX coin_log_to ON coin_log(to_uuid, time)",
                    "CREATE INDEX coin_log_from ON coin_log(from_uuid, time)"
            },
            // 3: moderation history, vanish, actions waiting for a player to join
            new String[]{
                    "CREATE TABLE punishments (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL, name TEXT NOT NULL,"
                            + " type TEXT NOT NULL, reason TEXT NOT NULL, actor_uuid TEXT, actor_name TEXT NOT NULL,"
                            + " created INTEGER NOT NULL, expires INTEGER, ended INTEGER, ended_by TEXT, end_note TEXT)",
                    "CREATE INDEX punishments_player ON punishments(uuid, created DESC)",
                    "CREATE INDEX punishments_active ON punishments(type, ended)",
                    "CREATE TABLE vanished (uuid TEXT PRIMARY KEY, since INTEGER NOT NULL)",
                    "CREATE TABLE pending_actions (uuid TEXT NOT NULL, action TEXT NOT NULL, data TEXT,"
                            + " created INTEGER NOT NULL, PRIMARY KEY (uuid, action))"
            },
            // 4: verification, XP and levels, once-only rewards, community chat counter
            new String[]{
                    "CREATE TABLE verification (uuid TEXT PRIMARY KEY, name TEXT NOT NULL, verified_at INTEGER NOT NULL)",
                    "CREATE TABLE levels (uuid TEXT PRIMARY KEY, xp INTEGER NOT NULL DEFAULT 0 CHECK (xp >= 0),"
                            + " level INTEGER NOT NULL DEFAULT 1, carry_ms INTEGER NOT NULL DEFAULT 0,"
                            + " backfilled INTEGER NOT NULL DEFAULT 0)",
                    "CREATE INDEX levels_xp ON levels(xp DESC)",
                    "CREATE TABLE xp_log (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, uuid TEXT NOT NULL,"
                            + " amount INTEGER NOT NULL, source TEXT NOT NULL, note TEXT)",
                    "CREATE INDEX xp_log_player ON xp_log(uuid, time)",
                    // One row per reward that may only ever be paid once (first join, verification, level 10...).
                    "CREATE TABLE reward_flags (uuid TEXT NOT NULL, reward TEXT NOT NULL, time INTEGER NOT NULL,"
                            + " PRIMARY KEY (uuid, reward))",
                    "CREATE TABLE community (uuid TEXT PRIMARY KEY, progress INTEGER NOT NULL DEFAULT 0,"
                            + " total INTEGER NOT NULL DEFAULT 0, rewards INTEGER NOT NULL DEFAULT 0)"
            },
            // 5: where a moderation action came from (a command or the /moderation menus)
            new String[]{
                    "ALTER TABLE punishments ADD COLUMN via TEXT NOT NULL DEFAULT 'command'"
            },
            // 6: votes from vote sites; paid is when the reward was paid (NULL = waiting for the player)
            new String[]{
                    "CREATE TABLE votes (id INTEGER PRIMARY KEY AUTOINCREMENT, service TEXT NOT NULL, username TEXT NOT NULL,"
                            + " name_lower TEXT NOT NULL, uuid TEXT, address TEXT, vote_time TEXT NOT NULL,"
                            + " received INTEGER NOT NULL, protocol TEXT NOT NULL, paid INTEGER,"
                            + " UNIQUE (service, name_lower, vote_time))",
                    "CREATE INDEX votes_waiting ON votes(name_lower, paid)",
                    "CREATE INDEX votes_player ON votes(uuid, received)"
            },
            // 7: teams and their members (a player is in at most one team)
            new String[]{
                    "CREATE TABLE teams (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL,"
                            + " name_lower TEXT NOT NULL UNIQUE, leader TEXT NOT NULL, created INTEGER NOT NULL)",
                    "CREATE TABLE team_members (uuid TEXT PRIMARY KEY, team_id INTEGER NOT NULL, joined INTEGER NOT NULL)",
                    "CREATE INDEX team_members_team ON team_members(team_id)"
            },
            // 8: homes, and graves (the items a player dropped when they died, until collected)
            new String[]{
                    "CREATE TABLE homes (uuid TEXT NOT NULL, name TEXT NOT NULL, world TEXT NOT NULL, x REAL NOT NULL,"
                            + " y REAL NOT NULL, z REAL NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL, created INTEGER NOT NULL,"
                            + " PRIMARY KEY (uuid, name))",
                    "CREATE TABLE graves (id INTEGER PRIMARY KEY AUTOINCREMENT, owner TEXT NOT NULL, owner_name TEXT NOT NULL,"
                            + " world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL, items BLOB NOT NULL,"
                            + " item_count INTEGER NOT NULL, xp INTEGER NOT NULL, created INTEGER NOT NULL, expires INTEGER NOT NULL,"
                            + " placed INTEGER NOT NULL, claimed INTEGER, claimed_by TEXT, claim_note TEXT)",
                    "CREATE INDEX graves_owner ON graves(owner)",
                    "CREATE INDEX graves_open ON graves(claimed)"
            },
            // 9: minigames. Statistics per player and game, every match, and the rewards paid for it (once each).
            new String[]{
                    "CREATE TABLE minigame_stats (uuid TEXT NOT NULL, game TEXT NOT NULL, played INTEGER NOT NULL DEFAULT 0,"
                            + " wins INTEGER NOT NULL DEFAULT 0, losses INTEGER NOT NULL DEFAULT 0, kills INTEGER NOT NULL DEFAULT 0,"
                            + " deaths INTEGER NOT NULL DEFAULT 0, streak INTEGER NOT NULL DEFAULT 0, best_streak INTEGER NOT NULL DEFAULT 0,"
                            + " play_ms INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (uuid, game))",
                    "CREATE TABLE minigame_matches (id INTEGER PRIMARY KEY AUTOINCREMENT, game TEXT NOT NULL, arena TEXT NOT NULL,"
                            + " started INTEGER NOT NULL, ended INTEGER, players INTEGER NOT NULL, winner TEXT, result TEXT)",
                    "CREATE TABLE minigame_rewards (match_id INTEGER NOT NULL, uuid TEXT NOT NULL, kind TEXT NOT NULL,"
                            + " coins INTEGER NOT NULL DEFAULT 0, xp INTEGER NOT NULL DEFAULT 0, time INTEGER NOT NULL,"
                            + " PRIMARY KEY (match_id, uuid, kind))",
                    "CREATE INDEX minigame_stats_game ON minigame_stats(game)"
            },
            // 10: the AFK score (points earned in the AFK Pool).
            new String[]{
                    "CREATE TABLE afk_scores (uuid TEXT PRIMARY KEY, score INTEGER NOT NULL DEFAULT 0 CHECK (score >= 0))",
                    "CREATE INDEX afk_scores_top ON afk_scores(score DESC)"
            },
            // 11: player reports (/report), open until a staff member marks them handled.
            new String[]{
                    "CREATE TABLE reports (id INTEGER PRIMARY KEY AUTOINCREMENT, reporter TEXT NOT NULL, reporter_name TEXT NOT NULL,"
                            + " target TEXT NOT NULL, target_name TEXT NOT NULL, reason TEXT NOT NULL, created INTEGER NOT NULL,"
                            + " handled_by TEXT, handled_at INTEGER)",
                    "CREATE INDEX reports_open ON reports(handled_at, created DESC)"
            },
            // 12: minigame statistics: finishes in the top three, and a game's best score (Build Battle's rating).
            new String[]{
                    "ALTER TABLE minigame_stats ADD COLUMN top3 INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE minigame_stats ADD COLUMN best_score REAL NOT NULL DEFAULT 0"
            },
            // 13: minigame statistics: the best killstreak in one match, the longest bow hit (blocks),
            // and the coins paid for kills (Turf Wars).
            new String[]{
                    "ALTER TABLE minigame_stats ADD COLUMN best_killstreak INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE minigame_stats ADD COLUMN longest_hit REAL NOT NULL DEFAULT 0",
                    "ALTER TABLE minigame_stats ADD COLUMN kill_coins INTEGER NOT NULL DEFAULT 0"
            },
            // 14: minigame statistics: wool captured (Capture the Wool).
            new String[]{
                    "ALTER TABLE minigame_stats ADD COLUMN captures INTEGER NOT NULL DEFAULT 0"
            },
            // 15: coin parties waiting to be opened (/coinparty).
            new String[]{
                    "CREATE TABLE coin_parties (uuid TEXT PRIMARY KEY, count INTEGER NOT NULL DEFAULT 0 CHECK (count >= 0))"
            },
            // 16: Nano Games bets placed with real coins, until the game they are on is settled.
            new String[]{
                    "CREATE TABLE party_bets (uuid TEXT PRIMARY KEY, stake INTEGER NOT NULL CHECK (stake > 0))"
            }
    );

    private final Logger logger;
    private final Path file;
    private final ExecutorService executor;
    private volatile Connection connection;
    private volatile String failure;

    public Database(Logger logger, Path file) {
        this.logger = logger;
        this.file = file;
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "PHUWMC-Database");
            t.setDaemon(true);
            return t;
        });
    }

    /** Opens the database and applies migrations. Blocks (called once at startup). */
    public boolean open() {
        try {
            return executor.submit(() -> {
                Files.createDirectories(file.getParent());
                connection = connect("jdbc:sqlite:" + file.toAbsolutePath());
                try (Statement s = connection.createStatement()) {
                    s.execute("PRAGMA journal_mode=WAL");
                    s.execute("PRAGMA synchronous=NORMAL");
                    s.execute("PRAGMA foreign_keys=ON");
                    s.execute("PRAGMA busy_timeout=5000");
                }
                migrate(connection);
                return true;
            }).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            failure = cause.toString();
            logger.log(Level.SEVERE, "Could not open data/phuwmc.db. Features that store data (flight, and later"
                    + " playtime, coins and moderation) won't save until this is fixed.", cause);
            closeQuietly();
            return false;
        }
    }

    /** Loads SQLite's driver directly, so it works whichever class loader provided it. */
    /** The database file (data/phuwmc.db). */
    public Path file() {
        return file;
    }

    static Connection connect(String url) throws SQLException {
        try {
            Driver driver = (Driver) Class.forName("org.sqlite.JDBC").getDeclaredConstructor().newInstance();
            Connection c = driver.connect(url, new Properties());
            if (c == null) {
                throw new SQLException("SQLite driver refused " + url);
            }
            return c;
        } catch (ReflectiveOperationException e) {
            throw new SQLException("The SQLite driver (org.xerial:sqlite-jdbc) is not available", e);
        }
    }

    static void migrate(Connection c) throws SQLException {
        int version;
        try (Statement s = c.createStatement(); var rs = s.executeQuery("PRAGMA user_version")) {
            version = rs.next() ? rs.getInt(1) : 0;
        }
        if (version > MIGRATIONS.size()) {
            throw new SQLException("data/phuwmc.db was made by a newer PHUWMC (schema " + version
                    + ", this version knows " + MIGRATIONS.size() + "). Update the plugin.");
        }
        for (int v = version; v < MIGRATIONS.size(); v++) {
            boolean auto = c.getAutoCommit();
            c.setAutoCommit(false);
            try (Statement s = c.createStatement()) {
                for (String sql : MIGRATIONS.get(v)) {
                    s.execute(sql);
                }
                s.execute("PRAGMA user_version = " + (v + 1));
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw new SQLException("Database upgrade to schema " + (v + 1) + " failed: " + e.getMessage(), e);
            } finally {
                c.setAutoCommit(auto);
            }
        }
    }

    public boolean isOpen() {
        return connection != null;
    }

    /** Why the database is not available, or null. */
    public String failure() {
        return failure;
    }

    public int schemaVersion() {
        return MIGRATIONS.size();
    }

    /** Runs a task on the database thread. */
    public <T> CompletableFuture<T> query(Task<T> task) {
        return submit(task, false);
    }

    /** Runs a task in a transaction: everything it does is saved together, or not at all. */
    public <T> CompletableFuture<T> transaction(Task<T> task) {
        return submit(task, true);
    }

    private <T> CompletableFuture<T> submit(Task<T> task, boolean transaction) {
        CompletableFuture<T> future = new CompletableFuture<>();
        if (executor.isShutdown()) {
            future.completeExceptionally(new SQLException("The database is closed"));
            return future;
        }
        executor.execute(() -> {
            Connection c = connection;
            if (c == null) {
                future.completeExceptionally(new SQLException("The database is not available"
                        + (failure != null ? ": " + failure : "")));
                return;
            }
            try {
                if (!transaction) {
                    future.complete(task.run(c));
                    return;
                }
                c.setAutoCommit(false);
                try {
                    T result = task.run(c);
                    c.commit();
                    future.complete(result);
                } catch (SQLException | RuntimeException e) {
                    c.rollback();
                    throw e;
                } finally {
                    c.setAutoCommit(true);
                }
            } catch (Throwable e) {
                future.completeExceptionally(e);
            }
        });
        return future;
    }

    /** Finishes queued work (up to 10 seconds) and closes the connection. */
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                logger.warning("The database took too long to finish; some recent changes may not be saved.");
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        closeQuietly();
    }

    private void closeQuietly() {
        Connection c = connection;
        connection = null;
        if (c != null) {
            try {
                c.close();
            } catch (SQLException ignored) {
                // closing anyway
            }
        }
    }
}
