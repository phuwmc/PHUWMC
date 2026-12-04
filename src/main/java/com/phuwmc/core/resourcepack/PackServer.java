package com.phuwmc.core.resourcepack;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A tiny web server that hands the resource pack to Minecraft clients.
 * Uses the web server built into Java, so no extra libraries are needed.
 * It only ever serves the current pack, at /<sha1>.zip (and /pack.zip).
 * Everything else gets 404.
 */
final class PackServer {

    private final HttpServer server;
    private final ExecutorService executor;
    private final AtomicReference<PackFile> pack = new AtomicReference<>();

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

    void setPack(PackFile file) {
        pack.set(file);
    }

    void stop() {
        server.stop(0);
        executor.shutdownNow();
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            PackFile current = pack.get();
            String path = exchange.getRequestURI().getPath();
            String method = exchange.getRequestMethod();
            boolean match = current != null && (path.equals("/" + current.sha1() + ".zip") || path.equals("/pack.zip"));
            if (!match || !(method.equals("GET") || method.equals("HEAD"))) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            exchange.getResponseHeaders().set("Content-Type", "application/zip");
            exchange.getResponseHeaders().set("Cache-Control", "no-cache");
            if (method.equals("HEAD")) {
                exchange.getResponseHeaders().set("Content-Length", String.valueOf(current.bytes().length));
                exchange.sendResponseHeaders(200, -1);
                return;
            }
            exchange.sendResponseHeaders(200, current.bytes().length);
            try (OutputStream body = exchange.getResponseBody()) {
                body.write(current.bytes());
            }
        }
    }
}
