package com.phuwmc.core.votes;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * Listens for votes from vote sites (Votifier v1 and v2) on its own threads. Each valid vote
 * is handed to {@code onVote} (off the main thread); nothing here touches the server.
 */
public final class VoteServer {

    /** How long a vote site may take to send its vote (generous: some hosts forward the port through a relay). */
    private static final int TIMEOUT_MS = 15000;
    /** Connections handled at the same time; more wait, so a flood can't use up threads. */
    private static final int MAX_CONCURRENT = 32;

    public record Settings(String host, int port, Map<String, String> tokens, PrivateKey v1Key, boolean v1Enabled,
                           boolean debug) {
    }

    private final Logger logger;
    private final Consumer<VoteProtocol.Vote> onVote;
    private final Semaphore slots = new Semaphore(MAX_CONCURRENT);
    private volatile Settings settings;
    private volatile ServerSocket socket;
    private volatile boolean running;

    public VoteServer(Logger logger, Settings settings, Consumer<VoteProtocol.Vote> onVote) {
        this.logger = logger;
        this.settings = settings;
        this.onVote = onVote;
    }

    /** Opens the port. Throws if it can't (in use, not allowed). */
    public void start() throws IOException {
        Settings s = settings;
        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(s.host().isBlank() ? new InetSocketAddress(s.port()) : new InetSocketAddress(s.host(), s.port()));
        socket = ss;
        running = true;
        Thread.ofPlatform().name("PHUWMC-Votes").daemon(true).start(this::acceptLoop);
    }

    /** New tokens or keys without reopening the port. */
    public void update(Settings s) {
        settings = s;
    }

    public void stop() {
        running = false;
        ServerSocket ss = socket;
        if (ss != null) {
            try {
                ss.close();
            } catch (IOException ignored) {
                // closing anyway
            }
        }
    }

    public int port() {
        ServerSocket ss = socket;
        return ss == null ? -1 : ss.getLocalPort();
    }

    private void acceptLoop() {
        while (running) {
            Socket client;
            try {
                client = socket.accept();
            } catch (SocketException e) {
                break; // closed by stop()
            } catch (IOException e) {
                if (running) {
                    logger.warning("[Votes] Could not accept a connection: " + e.getMessage());
                }
                continue;
            }
            try {
                slots.acquire();
            } catch (InterruptedException e) {
                closeQuietly(client);
                Thread.currentThread().interrupt();
                break;
            }
            Thread.ofVirtual().name("PHUWMC-Vote").start(() -> {
                try {
                    handle(client);
                } finally {
                    slots.release();
                    closeQuietly(client);
                }
            });
        }
    }

    private void handle(Socket client) {
        Settings s = settings;
        String from = client.getInetAddress().getHostAddress();
        long[] received = {0};
        try {
            client.setSoTimeout(TIMEOUT_MS);
            OutputStream out = client.getOutputStream();
            DataInputStream in = new DataInputStream(new java.io.FilterInputStream(client.getInputStream()) {
                @Override
                public int read() throws IOException {
                    int b = super.read();
                    if (b >= 0) {
                        received[0]++;
                    }
                    return b;
                }

                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    int n = super.read(b, off, len);
                    if (n > 0) {
                        received[0] += n;
                    }
                    return n;
                }
            });
            String challenge = VoteProtocol.challenge();
            out.write(VoteProtocol.greeting(challenge).getBytes(StandardCharsets.UTF_8));
            out.flush();
            if (s.debug()) {
                logger.info("[Votes] " + from + " connected; sent the Votifier greeting, waiting for the vote.");
            }

            int first = in.readUnsignedShort();
            VoteProtocol.Vote vote;
            if (first == VoteProtocol.V2_MAGIC) {
                int length = in.readUnsignedShort();
                byte[] body = in.readNBytes(length);
                if (body.length != length) {
                    throw new VoteProtocol.VoteException("Message ended early");
                }
                try {
                    vote = VoteProtocol.readV2(new String(body, StandardCharsets.UTF_8), challenge, s.tokens());
                } catch (VoteProtocol.VoteException e) {
                    out.write(VoteProtocol.errorReply(e.getMessage()).getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    throw e;
                }
                out.write(VoteProtocol.okReply().getBytes(StandardCharsets.UTF_8));
                out.flush();
            } else {
                if (!s.v1Enabled() || s.v1Key() == null) {
                    throw new VoteProtocol.VoteException("v1 votes are switched off");
                }
                byte[] block = new byte[256];
                block[0] = (byte) (first >> 8);
                block[1] = (byte) first;
                readFully(in, block, 2);
                vote = VoteProtocol.readV1(block, s.v1Key());
            }
            onVote.accept(vote);
        } catch (VoteProtocol.VoteException e) {
            logger.warning("[Votes] Refused a vote from " + from + ": " + e.getMessage());
        } catch (java.net.SocketTimeoutException e) {
            if (s.debug()) {
                logger.info("[Votes] " + from + " connected but sent no vote in " + TIMEOUT_MS / 1000 + " seconds (" + received[0]
                        + " bytes arrived). The vote site gave up, often because the token or public key it has doesn't match /vote setup.");
            }
        } catch (IOException e) {
            if (s.debug()) {
                logger.info("[Votes] Connection from " + from + " ended after " + received[0] + " bytes: " + e.getMessage()
                        + (received[0] == 0 ? " (the site closed it without sending a vote: check the token or public key it has)" : ""));
            }
        } catch (RuntimeException e) {
            logger.warning("[Votes] Error while reading a vote from " + from + ": " + e);
        }
    }

    private static void readFully(InputStream in, byte[] buf, int offset) throws IOException {
        int read = offset;
        while (read < buf.length) {
            int n = in.read(buf, read, buf.length - read);
            if (n < 0) {
                throw new IOException("message ended early");
            }
            read += n;
        }
    }

    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (IOException ignored) {
            // already closed
        }
    }
}
