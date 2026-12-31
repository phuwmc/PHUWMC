package com.phuwmc.core.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.network.Network;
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
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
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
            Player p = event.getPlayer();
            if (pack == null || !p.isOnline()) {
                return;
            }
            // The game drops every pack when it changes server, but Velocity remembers them as loaded: it would keep this one
            // back and answer "loaded" by itself. Taking all of them away first makes it forget.
            p.clearResourcePacks();
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (pack != null && p.isOnline()) {
                    send(p, pack);
                }
            }, 5L);
        }, 5L);
    }

    /** Whose download failed once and was tried again. */
    private final Set<UUID> again = new HashSet<>();

    @EventHandler
    public void onStatus(PlayerResourcePackStatusEvent event) {
        Player p = event.getPlayer();
        boolean mine = ID.equals(event.getID());
        switch (event.getStatus()) {
            case SUCCESSFULLY_LOADED -> {
                if (mine) {
                    loaded.incrementAndGet();
                    again.remove(p.getUniqueId());
                }
                redraw(p);
            }
            case DECLINED -> {
                if (mine) {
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
                        if (pack != null && p.isOnline()) {
                            send(p, pack);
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
        again.remove(event.getPlayer().getUniqueId());
    }

    /**
     * The game drops the pack when a player changes server, and works out a floating text (a name over a head, a hologram)
     * only once, when it first gets it. One that came before the pack was there keeps showing empty boxes, so this player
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
