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
 * PHUWMC's database: SQLite (plugins/PHUWMC/data/phuwmc.db) for one server, or MySQL/MariaDB
 * (config.yml storage.type: mysql) shared by every server of a network. The SQL is written for
 * SQLite; with MySQL every statement passes through {@link Sql#toMySql} first.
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
            },
            // 17: a network of servers sharing this database. Ranks (players.yml before), messages between
            // the servers (read by the server named in target, or by every server when it is '*'), each
            // server's latest state, and where a player is going next ("join Nano Games" on the game server).
            new String[]{
                    "CREATE TABLE player_ranks (uuid TEXT PRIMARY KEY, name TEXT NOT NULL, rank_id TEXT, tags TEXT,"
                            + " updated INTEGER NOT NULL)",
                    "CREATE TABLE network_events (id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, origin TEXT NOT NULL,"
                            + " target TEXT NOT NULL, kind TEXT NOT NULL, uuid TEXT, data TEXT)",
                    "CREATE INDEX network_events_time ON network_events(time)",
                    "CREATE TABLE server_status (server TEXT PRIMARY KEY, updated INTEGER NOT NULL, data TEXT)",
                    "CREATE TABLE join_notes (uuid TEXT PRIMARY KEY, target TEXT NOT NULL, kind TEXT NOT NULL, data TEXT,"
                            + " created INTEGER NOT NULL)"
            },
            // 18: the settings files every server of a network keeps the same (network.shared-settings).
            new String[]{
                    "CREATE TABLE shared_files (path TEXT PRIMARY KEY, hash TEXT NOT NULL, content BLOB NOT NULL, origin TEXT NOT NULL,"
                            + " updated INTEGER NOT NULL)"
            },
            // 19: arena packs shared between the servers of a network (/minigames pack, unpack).
            new String[]{
                    "CREATE TABLE arena_packs (name TEXT PRIMARY KEY, game TEXT NOT NULL, content BLOB NOT NULL, origin TEXT NOT NULL,"
                            + " updated INTEGER NOT NULL)"
            },
            // 20: earlier versions of the shared settings files (/phuwmc shared undo).
            new String[]{
                    "CREATE TABLE shared_file_history (id INTEGER PRIMARY KEY AUTOINCREMENT, path TEXT NOT NULL, hash TEXT NOT NULL,"
                            + " content BLOB NOT NULL, origin TEXT NOT NULL, updated INTEGER NOT NULL)",
                    "CREATE INDEX shared_file_history_path ON shared_file_history(path)"
            },
            // 21: switches that hold for the whole network and survive a restart (maintenance mode).
            new String[]{
                    "CREATE TABLE network_flags (name TEXT PRIMARY KEY, value TEXT, updated INTEGER NOT NULL)"
            },
            // 22: WorldEdit clipboards that follow their builder from server to server (network: share-clipboards).
            new String[]{
                    "CREATE TABLE clipboards (uuid TEXT PRIMARY KEY, format TEXT NOT NULL, content BLOB NOT NULL, origin TEXT NOT NULL,"
                            + " updated INTEGER NOT NULL)"
            },
            // 23: which version of each shared settings file every server runs, for the Network Studio.
            new String[]{
                    "CREATE TABLE server_files (server TEXT NOT NULL, path TEXT NOT NULL, hash TEXT NOT NULL, updated INTEGER NOT NULL,"
                            + " PRIMARY KEY (server, path))"
            },
            // 24: daily quests and login streaks (quests.yml). Achievements are reward_flags rows, "achievement:<id>".
            new String[]{
                    "CREATE TABLE quest_days (day TEXT PRIMARY KEY, content TEXT NOT NULL)",
                    "CREATE TABLE quest_progress (uuid TEXT NOT NULL, day TEXT NOT NULL, slot INTEGER NOT NULL, have INTEGER NOT NULL,"
                            + " done INTEGER NOT NULL, seen TEXT NOT NULL, PRIMARY KEY (uuid, day, slot))",
                    "CREATE TABLE login_streaks (uuid TEXT PRIMARY KEY, last_day TEXT NOT NULL, streak INTEGER NOT NULL, best INTEGER NOT NULL)"
            },
            // 25: friends. state 1 = friends (a row from each to the other), 0 = uuid has asked friend.
            new String[]{
                    "CREATE TABLE friends (uuid TEXT NOT NULL, friend TEXT NOT NULL, state INTEGER NOT NULL, since INTEGER NOT NULL, PRIMARY KEY (uuid, friend))",
                    "CREATE INDEX friends_friend ON friends(friend)"
            },
            // 26: the build that won the latest Build Battle (/showcase). One row.
            new String[]{
                    "CREATE TABLE showcase (created INTEGER PRIMARY KEY, uuid TEXT, name TEXT NOT NULL, theme TEXT NOT NULL, score REAL NOT NULL, content BLOB NOT NULL)"
            },
            // 27: the fastest parkour run of everyone (/parkour). splits: ms at each checkpoint and the finish, "8120,15400,21050".
            new String[]{
                    "CREATE TABLE parkour_times (uuid TEXT PRIMARY KEY, name TEXT NOT NULL, best INTEGER NOT NULL, splits TEXT NOT NULL,"
                            + " achieved INTEGER NOT NULL, finished INTEGER NOT NULL)"
            }
    );

    /** Which database this is. */
    public enum Kind { SQLITE, MYSQL }

    private final Logger logger;
    private final Path file;
    private final Kind kind;
    private final String url;
    private final String user;
    private final String password;
    private final ExecutorService executor;
    private volatile Connection connection;
    private volatile String failure;

    public Database(Logger logger, Path file) {
        this(logger, file, Kind.SQLITE, null, null, null);
    }

    /**
     * A MySQL or MariaDB database. {@code file} is the local data/phuwmc.db, read once to bring an
     * existing server's data across ({@link #importFrom}).
     */
    public static Database mysql(Logger logger, Path file, String host, int port, String database, String user, String password) {
        String url = "jdbc:mariadb://" + host + ":" + port + "/" + database
                + "?useUnicode=true&characterEncoding=utf8&connectTimeout=10000&socketTimeout=60000&allowPublicKeyRetrieval=true";
        return new Database(logger, file, Kind.MYSQL, url, user, password);
    }

    private Database(Logger logger, Path file, Kind kind, String url, String user, String password) {
        this.logger = logger;
        this.file = file;
        this.kind = kind;
        this.url = url;
        this.user = user;
        this.password = password;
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
                if (kind == Kind.MYSQL) {
                    connection = connectMySql();
                    migrateMySql(connection);
                    return true;
                }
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
            logger.log(Level.SEVERE, (kind == Kind.MYSQL ? "Could not connect to the MySQL database (config.yml storage)."
                    : "Could not open data/phuwmc.db.") + " Coins, levels, ranks, stats and moderation won't load or save"
                    + " until this is fixed.", cause);
            closeQuietly();
            return false;
        }
    }

    /** The local database file (data/phuwmc.db); with MySQL, the one data is brought across from. */
    public Path file() {
        return file;
    }

    public Kind kind() {
        return kind;
    }

    /** Opens a MySQL/MariaDB connection whose statements are translated from SQLite's SQL. */
    private Connection connectMySql() throws SQLException {
        try {
            Driver driver = (Driver) Class.forName("org.mariadb.jdbc.Driver").getDeclaredConstructor().newInstance();
            Properties props = new Properties();
            props.setProperty("user", user == null ? "" : user);
            props.setProperty("password", password == null ? "" : password);
            Connection c = driver.connect(url, props);
            if (c == null) {
                throw new SQLException("The MariaDB driver refused the address in config.yml storage");
            }
            return Sql.translating(c);
        } catch (ReflectiveOperationException e) {
            throw new SQLException("The MariaDB driver (org.mariadb.jdbc) is not available", e);
        }
    }

    /** A MySQL connection of its own, for something long that must not hold up the server's other work. The caller closes it. */
    Connection apart() throws SQLException {
        return connectMySql();
    }

    /** Loads SQLite's driver directly, so it works whichever class loader provided it. */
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

    /**
     * The MySQL schema: the same tables, in MySQL's types, versioned in phuwmc_schema. MySQL can't
     * undo a half-made table change, so a step that fails is reported and the server stops using
     * the database until it is fixed.
     */
    static void migrateMySql(Connection c) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS phuwmc_schema (version INT NOT NULL) DEFAULT CHARSET=utf8mb4");
        }
        int version = 0;
        try (Statement s = c.createStatement(); var rs = s.executeQuery("SELECT version FROM phuwmc_schema")) {
            if (rs.next()) {
                version = rs.getInt(1);
            } else {
                try (Statement ins = c.createStatement()) {
                    ins.execute("INSERT INTO phuwmc_schema (version) VALUES (0)");
                }
            }
        }
        if (version > MIGRATIONS.size()) {
            throw new SQLException("The MySQL database was set up by a newer PHUWMC (schema " + version
                    + ", this version knows " + MIGRATIONS.size() + "). Update the plugin on every server.");
        }
        java.util.Set<String> keys = Sql.keyColumns(MIGRATIONS);
        for (int v = version; v < MIGRATIONS.size(); v++) {
            try (Statement s = c.createStatement()) {
                for (String sql : MIGRATIONS.get(v)) {
                    s.execute(Sql.toMySqlSchema(sql, keys));
                }
                s.execute("UPDATE phuwmc_schema SET version = " + (v + 1));
            } catch (SQLException e) {
                throw new SQLException("MySQL database upgrade to schema " + (v + 1) + " failed: " + e.getMessage(), e);
            }
        }
    }

    /** With MySQL: a lost connection (idle timeout, database restart) is opened again before the next task. */
    private Connection live() throws SQLException {
        Connection c = connection;
        if (kind == Kind.MYSQL && c != null && !c.isValid(3)) {
            logger.info("[Storage] The MySQL connection was closed; connecting again.");
            try {
                c.close();
            } catch (SQLException ignored) {
                // it's gone anyway
            }
            c = connectMySql();
            connection = c;
        }
        return c;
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
            Connection c;
            try {
                c = live();
            } catch (SQLException e) {
                future.completeExceptionally(e);
                return;
            }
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
