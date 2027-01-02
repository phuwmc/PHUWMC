package com.phuwmc.core.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.network.Network;
import io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.resource.ResourcePackInfo;
import net.kyori.adventure.resource.ResourcePackRequest;
import net.kyori.adventure.resource.ResourcePackStatus;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

import java.net.URI;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The network's resource pack, chosen in the Network Studio: players are asked to load it as they join, and again when
 * a new one is put up. Nothing in PHUWMC needs it. Off until one is set.
 */
public final class PackSender implements Listener {

    static final String FLAG = "resource-pack";
    /** Always the same, so a new pack takes the old one's place in the game instead of going on top. */
    private static final UUID ID = UUID.fromString("6e616e6f-6761-4d65-8073-7061636b0001");

    /** sha1 may be empty (a link without one): the game then can't tell a new pack from the one it kept. */
    record Pack(String url, String sha1, boolean required, String prompt) {
        /** Null when it is off, or not something to send to a player. */
        static Pack parse(String json) {
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                String url = o.get("url").getAsString(), sha1 = o.get("sha1").getAsString();
                String scheme = URI.create(url).getScheme();
                return o.get("on").getAsBoolean() && ("https".equals(scheme) || "http".equals(scheme)) && sha1.matches("([0-9a-f]{40})?")
                        ? new Pack(url, sha1, o.get("required").getAsBoolean(), o.get("prompt").getAsString()) : null;
            } catch (RuntimeException e) {
                return null;
            }
        }
    }

    private static final Set<UUID> HAVE = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Whether this player's game has the pack: for what would look broken without it. */
    public static boolean has(Player p) {
        return HAVE.contains(p.getUniqueId());
    }

    private final PHUWMCCore plugin;
    private volatile Pack pack;
    private final AtomicInteger loaded = new AtomicInteger(), declined = new AtomicInteger(), failed = new AtomicInteger();

    public PackSender(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    public void start(Network network) {
        network.on(FLAG, e -> read(true));
        network.statusPart("pack", () -> Map.of("sha1", pack == null ? "" : pack.sha1(), "loaded", loaded.toString(), "declined", declined.toString(), "failed", failed.toString()));
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        read(false);
        plugin.getServer().getScheduler().runTaskTimer(plugin, () -> read(true), 1200L, 1200L);
    }

    private void read(boolean tell) {
        if (plugin.database() == null || !plugin.database().isOpen()) {
            return;
        }
        plugin.database().query(c -> {
            try (PreparedStatement st = c.prepareStatement("SELECT value FROM network_flags WHERE name = ?")) {
                st.setString(1, FLAG);
                try (ResultSet rs = st.executeQuery()) {
                    return rs.next() ? rs.getString(1) : "";
                }
            }
        }).thenAccept(json -> plugin.sync(() -> {
            Pack before = pack, now = Pack.parse(json);
            readLink(now);
            if (java.util.Objects.equals(before, now)) {
                return;
            }
            pack = now;
            loaded.set(0);
            declined.set(0);
            failed.set(0);
            plugin.getLogger().info("[Resource pack] " + (now == null ? "Off." : "On: " + now.url()));
            if (!tell) {
                return;
            }
            for (Player p : plugin.getServer().getOnlinePlayers()) {
                if (now != null) {
                    send(p, now, fingerprint(now));
                } else {
                    p.removeResourcePack(ID);
                }
            }
        }));
    }

    /** The fingerprint to send: the pack's own, or the one worked out from what its link gives. */
    private String fingerprint(Pack now) {
        return now.sha1().isEmpty() && now.url().equals(linkUrl) ? linkSha1 : now.sha1();
    }

    private void send(Player p, Pack now, String sha1) {
        p.setResourcePack(ID, now.url(), sha1.isEmpty() ? null : HexFormat.of().parseHex(sha1),
                now.prompt().isBlank() ? null : Text.parse(now.prompt()), now.required());
    }

    private static final long LINK_AGAIN = 10 * 60_000L, MOST_BYTES = 250L * 1024 * 1024;
    private volatile String linkUrl = "", linkSha1 = "";
    private volatile long linkRead;
    private final java.util.concurrent.atomic.AtomicBoolean reading = new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * A pack given as a link has no fingerprint, and without one nobody can tell that a player already has it: it would be
     * loaded again at every change of server. So the server works it out from the file, now and then, as the file may change.
     */
    private void readLink(Pack now) {
        if (now == null || !now.sha1().isEmpty() || now.url().equals(linkUrl) && System.currentTimeMillis() - linkRead < LINK_AGAIN
                || !reading.compareAndSet(false, true)) {
            return;
        }
        Thread.ofVirtual().start(() -> {
            try (var http = java.net.http.HttpClient.newBuilder().followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
                    .connectTimeout(java.time.Duration.ofSeconds(15)).build()) {
                var answer = http.send(java.net.http.HttpRequest.newBuilder(URI.create(now.url())).timeout(java.time.Duration.ofMinutes(2)).build(),
                        java.net.http.HttpResponse.BodyHandlers.ofInputStream());
                var digest = java.security.MessageDigest.getInstance("SHA-1");
                long size = 0;
                try (var in = answer.body()) {
                    byte[] part = new byte[1 << 16];
                    for (int n; answer.statusCode() == 200 && size <= MOST_BYTES && (n = in.read(part)) > 0; size += n) {
                        digest.update(part, 0, n);
                    }
                }
                if (answer.statusCode() == 200 && size > 0 && size <= MOST_BYTES) {
                    linkSha1 = HexFormat.of().formatHex(digest.digest());
                    linkUrl = now.url();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                plugin.getLogger().warning("[Resource pack] Its link could not be read, so players load it at every change of server: " + e);
            } finally {
                linkRead = System.currentTimeMillis();
                reading.set(false);
            }
        });
    }

    /** How long the loading screen waits for the pack: time to answer Minecraft's question and to download it. */
    private static final long WAIT_SECONDS = 40;
    /** Who was dealt with on the loading screen, and needs nothing when they arrive. */
    private final Set<UUID> ready = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * On the loading screen, also the one between two servers. The game keeps its packs until the player leaves the network
     * (read in 26.3's own code), and Velocity knows which ones they have: a pack with the same fingerprint is not passed on,
     * and it answers "loaded" by itself. So someone who comes from the other server notices nothing. Nothing may be cleared
     * here: that is what made the game unload the pack and load it again.
     * This is not the server's own thread, so waiting holds up nobody else.
     */
    @EventHandler
    public void onLoading(AsyncPlayerConnectionConfigureEvent event) {
        Pack now = pack;
        UUID who = event.getConnection().getProfile().getId();
        if (now == null || who == null) {
            return;
        }
        ready.remove(who);
        HAVE.remove(who);
        CompletableFuture<ResourcePackStatus> answer = new CompletableFuture<>();
        Audience player = event.getConnection().getAudience();
        try {
            player.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                    .packs(ResourcePackInfo.resourcePackInfo(ID, URI.create(now.url()), fingerprint(now)))
                    .prompt(now.prompt().isBlank() ? null : Text.parse(now.prompt())).required(now.required())
                    .callback((id, status, audience) -> {
                        if (!status.intermediate()) {
                            answer.complete(status);
                        }
                    }).build());
            switch (answer.get(WAIT_SECONDS, TimeUnit.SECONDS)) {
                case SUCCESSFULLY_LOADED -> {
                    loaded.incrementAndGet();
                    ready.add(who);
                    HAVE.add(who);
                }
                case DECLINED -> {
                    declined.incrementAndGet();
                    ready.add(who);
                }
                default -> again.add(who); // tried once more when they arrive
            }
        } catch (TimeoutException e) {
            // no answer: they go in, and are asked again there
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | RuntimeException e) {
            plugin.getLogger().warning("[Resource pack] It could not be sent on the loading screen: " + e);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (ready.remove(event.getPlayer().getUniqueId())) {
            return;
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Player p = event.getPlayer();
            Pack now = pack;
            if (now != null && p.isOnline()) {
                send(p, now, again.contains(p.getUniqueId()) ? now.sha1() : fingerprint(now));
            }
        }, 10L);
    }

    /** Whose download failed once and was tried again. */
    private final Set<UUID> again = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent event) {
        Player p = event.getPlayer();
        boolean mine = ID.equals(event.getID());
        switch (event.getStatus()) {
            case SUCCESSFULLY_LOADED -> {
                if (mine) {
                    loaded.incrementAndGet();
                    HAVE.add(p.getUniqueId());
                    again.remove(p.getUniqueId());
                }
                redraw(p);
            }
            case DECLINED -> {
                if (mine) {
                    HAVE.remove(p.getUniqueId());
                    declined.incrementAndGet();
                }
                redraw(p);
            }
            case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD -> {
                redraw(p);
                if (!mine) {
                    return;
                }
                if (again.add(p.getUniqueId())) {
                    plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                        // Without a worked-out fingerprint: the file behind a link may just have changed.
                        if (pack != null && p.isOnline()) {
                            send(p, pack, pack.sha1());
                        }
                    }, 100L);
                    return;
                }
                failed.incrementAndGet();
                plugin.getLogger().warning("[Resource pack] " + p.getName() + " could not load the pack, also not the second time (" + event.getStatus() + "). They see words instead of pictures."
                        + (pack == null ? "" : " It comes from " + pack.url()));
            }
            default -> { }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        ready.remove(event.getPlayer().getUniqueId());
        again.remove(event.getPlayer().getUniqueId());
    }

    /**
     * The game works out a floating text (a name over a head, a hologram) only once, when it first gets it. One that came before the pack was there keeps showing empty boxes, so this player
     * is given every floating text they see once more.
     */
    private void redraw(Player p) {
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) {
                return;
            }
            for (TextDisplay d : p.getWorld().getEntitiesByClass(TextDisplay.class)) {
                if (p.canSee(d) && d.getTrackedBy().contains(p)) {
                    p.hideEntity(plugin, d);
                    p.showEntity(plugin, d);
                }
            }
        }, 2L);
    }
}
