package com.phuwmc.core.network;

import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import com.phuwmc.core.PHUWMCCore;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.messaging.PluginMessageListener;

/**
 * What the proxy calls this server, asked once a player is on (it can only be asked through a player).
 * Works whether or not config.yml network: is on, so the Lobby item and /lobby know if this is the lobby.
 */
public final class ProxyName implements Listener {

    private static final String CHANNEL = "BungeeCord";

    private final PHUWMCCore plugin;
    private volatile String name;
    private final PluginMessageListener listener;

    public ProxyName(PHUWMCCore plugin) {
        this.plugin = plugin;
        this.listener = (channel, player, message) -> {
            try {
                var in = ByteStreams.newDataInput(message);
                if (in.readUTF().equals("GetServer")) {
                    name = in.readUTF();
                    if (plugin.network() != null) {
                        plugin.network().learned(name); // also when the network is off: it is right the day it is switched on
                    }
                }
            } catch (RuntimeException ignored) {
                // another message on the same channel
            }
        };
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    /** The proxy's name for this server, or null (no proxy, or nobody has joined yet). */
    public String name() {
        return name;
    }

    /**
     * True when this server is known not to be the network's lobby: the proxy says so, or (before it
     * has answered) config.yml network: does. A server on its own is its own lobby.
     */
    public boolean awayFromLobby() {
        Network net = plugin.network();
        String lobby = net != null ? net.settings().lobby() : "lobby";
        String known = name;
        if (known != null) {
            return !known.equalsIgnoreCase(lobby);
        }
        return net != null && net.active() && !net.settings().isLobby();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (name != null) {
            return;
        }
        Player p = event.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (name != null || !p.isOnline()) {
                return;
            }
            try {
                var messenger = plugin.getServer().getMessenger();
                if (!messenger.isOutgoingChannelRegistered(plugin, CHANNEL)) {
                    messenger.registerOutgoingPluginChannel(plugin, CHANNEL);
                }
                messenger.unregisterIncomingPluginChannel(plugin, CHANNEL, listener);
                messenger.registerIncomingPluginChannel(plugin, CHANNEL, listener);
                ByteArrayDataOutput ask = ByteStreams.newDataOutput();
                ask.writeUTF("GetServer");
                p.sendPluginMessage(plugin, CHANNEL, ask.toByteArray());
            } catch (RuntimeException ignored) {
                // no proxy channel: a server on its own
            }
        }, 40L);
    }
}
