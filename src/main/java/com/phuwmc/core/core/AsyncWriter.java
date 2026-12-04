package com.phuwmc.core.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Writes data files on one background thread, so saving never stalls the server.
 * Callers build the file content on the main thread (a consistent snapshot) and
 * hand over the finished text. Writes run in the order they were submitted.
 */
public final class AsyncWriter {

    private final Logger logger;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "PHUWMC-FileWriter");
        thread.setDaemon(true);
        return thread;
    });

    public AsyncWriter(Logger logger) {
        this.logger = logger;
    }

    public void write(Path file, String content) {
        if (executor.isShutdown()) {
            // During shutdown, write directly so nothing is lost.
            writeNow(file, content);
            return;
        }
        executor.execute(() -> writeNow(file, content));
    }

    private void writeNow(Path file, String content) {
        try {
            atomicWrite(file, content);
        } catch (IOException e) {
            logger.log(Level.SEVERE, "Could not save " + file.getFileName()
                    + ". The change is active in game but was NOT saved to disk.", e);
        }
    }

    /** Writes to a temporary file first, so a crash cannot leave the file half-written. */
    public static void atomicWrite(Path file, String content) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temp, content, StandardCharsets.UTF_8);
        try {
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Finishes pending writes. Called when the plugin is disabled. */
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(15, TimeUnit.SECONDS)) {
                logger.severe("Timed out waiting for data files to save.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
