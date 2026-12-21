package com.phuwmc.core.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

/**
 * Safe copies of the player database (data/phuwmc.db: coins, levels, cosmetics, stats...).
 *
 * <p>The database keeps its newest changes in a second file (phuwmc.db-wal) until they are folded
 * in, so copying phuwmc.db by itself while the server runs can miss them. A backup made here is one
 * complete file with everything in it, written by SQLite itself ({@code VACUUM INTO}) on the
 * database's own thread through a connection of its own, so it never clashes with a save.
 * Backups go to data/backups/ as phuwmc-YYYY-MM-DD_HH-MM-SS.db; only the newest {@code keep} are kept.
 */
public final class Backups {

    static final String PREFIX = "phuwmc-";
    static final String SUFFIX = ".db";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private Backups() {
    }

    /** The file name of a backup made at this time. Names sort by time. */
    static String nameFor(LocalDateTime when) {
        return PREFIX + STAMP.format(when) + SUFFIX;
    }

    /** The backups in a folder, oldest first. */
    static List<Path> list(Path dir) throws IOException {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return out;
        }
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(p -> {
                String n = p.getFileName().toString();
                return n.startsWith(PREFIX) && n.endsWith(SUFFIX) && Files.isRegularFile(p);
            }).sorted().forEach(out::add);
        }
        return out;
    }

    /** Deletes the oldest backups so that at most {@code keep} are left. Returns how many went. */
    static int prune(Path dir, int keep) throws IOException {
        List<Path> all = list(dir);
        int removed = 0;
        for (int i = 0; i < all.size() - Math.max(1, keep); i++) {
            Files.deleteIfExists(all.get(i));
            removed++;
        }
        return removed;
    }

    /** How old the newest backup is, in hours, or -1 when there is none. */
    public static double hoursSinceLast(Path dir) {
        try {
            List<Path> all = list(dir);
            if (all.isEmpty()) {
                return -1;
            }
            long modified = Files.getLastModifiedTime(all.get(all.size() - 1)).toMillis();
            return (System.currentTimeMillis() - modified) / 3_600_000.0;
        } catch (IOException e) {
            return -1;
        }
    }

    /**
     * Writes a complete copy of the database to {@code dir} and keeps the newest {@code keep}.
     * Completes with the new file, on the database thread.
     */
    public static CompletableFuture<Path> make(Database db, Path dir, int keep) {
        return db.query(c -> {
            try {
                Files.createDirectories(dir);
                Path out = dir.resolve(nameFor(LocalDateTime.now())).toAbsolutePath();
                // Its own short connection: the shared one may have a query still open, and SQLite
                // refuses VACUUM then. Run on the database thread, so no save happens at the same time.
                try (java.sql.Connection own = Database.connect("jdbc:sqlite:" + db.file().toAbsolutePath());
                     Statement st = own.createStatement()) {
                    st.execute("PRAGMA busy_timeout=5000");
                    st.execute("VACUUM INTO '" + out.toString().replace("'", "''") + "'");
                }
                prune(dir, keep);
                return out;
            } catch (IOException e) {
                throw new SQLException("Could not write to " + dir + ": " + e.getMessage(), e);
            }
        });
    }
}
