package com.phuwmc.core.network;

import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.util.List;
import java.util.UUID;

/**
 * /lobby: to the lobby server of the network, or to spawn when this is the lobby (or there is no proxy).
 * It works behind Velocity even when config.yml network: is off or names this server wrongly: the proxy
 * is asked what it calls this server, and the player is sent on unless that is the lobby.
 */
public final class LobbyCommand extends CoreCommand {

    private static final String CHANNEL = "BungeeCord";
    /** Ticks to wait for the proxy's answer before treating this as a server on its own. */
    private static final long WAIT = 10L;

    public LobbyCommand(PHUWMCCore plugin) {
        super(plugin, "lobby", "Back to the lobby", List.of(), null, null);
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        Player p = requirePlayer(sender);
        if (p == null) {
            return;
        }
        Network net = plugin.network();
        String lobby = net != null ? net.settings().lobby() : plugin.getConfig().getString("network.lobby", "lobby");
        if (net != null && net.active()) {
            String known = net.velocityName();
            boolean sure = known != null && known.equalsIgnoreCase(net.settings().thisServer());
            if (!net.settings().isLobby()) {
                if (!leaveGame(p)) {
                    net.sendToLobby(p); // (/leave has sent them already otherwise)
                }
                return;
            }
            if (sure) {
                p.performCommand("spawn"); // this is the lobby, and Velocity agrees
                return;
            }
        }
        askProxy(p, lobby);
    }

    /** Leave a game properly first (items back, the match told), then go. True when that has already sent them on their way. */
    private boolean leaveGame(Player p) {
        var minigames = plugin.minigames();
        if (minigames == null || !minigames.inSession(p.getUniqueId())) {
            return false;
        }
        Network net = plugin.network();
        boolean goes = net != null && net.returnsToLobby() && !minigames.staysAfterLeaving(p);
        p.performCommand("leave");
        return goes && !minigames.inSession(p.getUniqueId()); // still in something: /leave did nothing
    }

    /** Asks the proxy what this server is called; the answer decides between the lobby server and spawn. */
    private void askProxy(Player p, String lobby) {
        UUID id = p.getUniqueId();
        var messenger = plugin.getServer().getMessenger();
        boolean[] answered = {false};
        PluginMessageListener[] mine = new PluginMessageListener[1];
        Runnable stop = () -> {
            try {
                messenger.unregisterIncomingPluginChannel(plugin, CHANNEL, mine[0]);
            } catch (IllegalArgumentException ignored) {
                // already gone
            }
        };
        mine[0] = (channel, player, message) -> {
            if (answered[0] || !player.getUniqueId().equals(id)) {
                return;
            }
            String name;
            try {
                var in = ByteStreams.newDataInput(message);
                if (!in.readUTF().equals("GetServer")) {
                    return;
                }
                name = in.readUTF();
            } catch (RuntimeException e) {
                return; // some other message on the channel
            }
            answered[0] = true;
            stop.run();
            if (name.equalsIgnoreCase(lobby)) {
                player.performCommand("spawn");
                return;
            }
            leaveGame(player);
            ByteArrayDataOutput out = ByteStreams.newDataOutput();
            out.writeUTF("Connect");
            out.writeUTF(lobby);
            player.sendPluginMessage(plugin, CHANNEL, out.toByteArray());
        };
        try {
            if (!messenger.isOutgoingChannelRegistered(plugin, CHANNEL)) {
                messenger.registerOutgoingPluginChannel(plugin, CHANNEL);
            }
            messenger.registerIncomingPluginChannel(plugin, CHANNEL, mine[0]);
            ByteArrayDataOutput ask = ByteStreams.newDataOutput();
            ask.writeUTF("GetServer");
            p.sendPluginMessage(plugin, CHANNEL, ask.toByteArray());
        } catch (RuntimeException e) {
            p.performCommand("spawn");
            return;
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (answered[0]) {
                return;
            }
            answered[0] = true;
            stop.run();
            Player still = plugin.getServer().getPlayer(id);
            if (still != null) {
                still.performCommand("spawn"); // no proxy answered: a server on its own
            }
        }, WAIT);
    }
}
