package com.phuwmc.core.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.network.Network;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

import java.net.URI;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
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
                    send(p, now);
                } else {
                    p.removeResourcePack(ID);
                }
            }
        }));
    }

    private void send(Player p, Pack now) {
        p.setResourcePack(ID, now.url(), now.sha1().isEmpty() ? null : HexFormat.of().parseHex(now.sha1()),
                now.prompt().isBlank() ? null : Text.parse(now.prompt()), now.required());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (pack != null && event.getPlayer().isOnline()) {
                send(event.getPlayer(), pack);
            }
        }, 10L);
    }

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent event) {
        if (!ID.equals(event.getID())) {
            return;
        }
        switch (event.getStatus()) {
            case SUCCESSFULLY_LOADED -> loaded.incrementAndGet();
            case DECLINED -> declined.incrementAndGet();
            case FAILED_DOWNLOAD, INVALID_URL, FAILED_RELOAD -> failed.incrementAndGet();
            default -> { }
        }
    }
}
