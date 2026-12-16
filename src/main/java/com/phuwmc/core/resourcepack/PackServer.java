package com.phuwmc.core.resourcepack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A tiny web server that hands the resource pack to Minecraft clients (the web server built into
 * Java, so no extra libraries). It serves only phuwmcpack.zip:
 * <ul>
 *   <li>{@code /<sha1>/phuwmcpack.zip}: that exact version (the link players are sent), and</li>
 *   <li>{@code /phuwmcpack.zip}: the current version.</li>
 * </ul>
 * When the pack changes, the previous versions stay downloadable for a few minutes, so a player who
 * was sent the old link while it changed still gets it. Everything else is 404.
 */
final class PackServer {

    /** How long an old version stays downloadable after a new one replaces it. */
    static final long KEEP_OLD_MS = 10 * 60 * 1000;

    private final HttpServer server;
    private final ExecutorService executor;
    private volatile PackFile current;
    /** sha1 -> {pack, replaced at (ms)} for versions that were replaced. */
    private final Map<String, Object[]> old = new LinkedHashMap<>();

    PackServer(String bindAddress, int port) throws IOException {
        InetSocketAddress address = bindAddress == null || bindAddress.isBlank()
                ? new InetSocketAddress(port) : new InetSocketAddress(bindAddress, port);
        server = HttpServer.create(address, 16);
        executor = Executors.newFixedThreadPool(2, runnable -> {
            Thread thread = new Thread(runnable, "PHUWMC-PackServer");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.createContext("/", this::handle);
        server.start();
    }

    int port() {
        return server.getAddress().getPort();
    }

    static String path(PackFile pack) {
        return path(pack, PackFile.NAME);
    }

    static String path(PackFile pack, String name) {
        return "/" + pack.sha1() + "/" + name;
    }

    /** The extras pack (url/external modes), served as /<sha1>/phuwmc-extras.zip next to the main pack. */
    private volatile PackFile extras;
    private final Map<String, Object[]> oldExtras = new LinkedHashMap<>();

    synchronized void setExtras(PackFile file) {
        PackFile before = extras;
        if (before != null && (file == null || !before.sha1().equals(file.sha1()))) {
            oldExtras.put(before.sha1(), new Object[]{before, System.currentTimeMillis()});
        }
        extras = file;
        if (file != null) {
            oldExtras.remove(file.sha1());
        }
    }

    synchronized void setPack(PackFile file) {
        PackFile before = current;
        if (before != null && (file == null || !before.sha1().equals(file.sha1()))) {
            old.put(before.sha1(), new Object[]{before, System.currentTimeMillis()});
        }
        current = file;
        if (file != null) {
            old.remove(file.sha1());
        }
    }

    void stop() {
        server.stop(0);
        executor.shutdownNow();
    }

    /** The version a request asks for, or null. */
    private synchronized PackFile find(String path) {
        long now = System.currentTimeMillis();
        for (Iterator<Object[]> it = old.values().iterator(); it.hasNext(); ) {
            if (now - (long) it.next()[1] > KEEP_OLD_MS) {
                it.remove();
            }
        }
        for (Iterator<Object[]> it = oldExtras.values().iterator(); it.hasNext(); ) {
            if (now - (long) it.next()[1] > KEEP_OLD_MS) {
                it.remove();
            }
        }
        String extrasName = ResourcePackModule.EXTRAS_NAME;
        PackFile ex = extras;
        if (ex != null && (path.equals("/" + extrasName) || path.equals(path(ex, extrasName)))) {
            return ex;
        }
        if (path.endsWith("/" + extrasName) && path.length() > extrasName.length() + 2) {
            Object[] o = oldExtras.get(path.substring(1, path.length() - extrasName.length() - 1));
            return o == null ? null : (PackFile) o[0];
        }
        PackFile now0 = current;
        if (now0 != null && (path.equals("/" + PackFile.NAME) || path.equals(path(now0)))) {
            return now0;
        }
        if (path.endsWith("/" + PackFile.NAME) && path.length() > PackFile.NAME.length() + 2) {
            String sha = path.substring(1, path.length() - PackFile.NAME.length() - 1);
            Object[] o = old.get(sha);
            return o == null ? null : (PackFile) o[0];
        }
        return null;
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            String method = exchange.getRequestMethod();
            PackFile pack = method.equals("GET") || method.equals("HEAD") ? find(exchange.getRequestURI().getPath()) : null;
            if (pack == null) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            String name = exchange.getRequestURI().getPath().endsWith("/" + ResourcePackModule.EXTRAS_NAME) ? ResourcePackModule.EXTRAS_NAME : PackFile.NAME;
            exchange.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + name + "\"");
            exchange.getResponseHeaders().set("Cache-Control", "no-cache");
            exchange.getResponseHeaders().set("X-PHUWMC-SHA1", pack.sha1());
            if (method.equals("HEAD")) {
                exchange.getResponseHeaders().set("Content-Length", String.valueOf(pack.bytes().length));
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            exchange.sendResponseHeaders(200, pack.bytes().length);
            try (OutputStream body = exchange.getResponseBody()) {
                body.write(pack.bytes());
            }
        }
    }
}
