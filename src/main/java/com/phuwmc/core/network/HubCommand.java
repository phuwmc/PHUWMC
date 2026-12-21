package com.phuwmc.core.network;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.CoreCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;

/** /hub (/lobby): to the lobby server of the network, or to spawn on the lobby itself (or without a network). */
public final class HubCommand extends CoreCommand {

    public HubCommand(PHUWMCCore plugin) {
        super(plugin, "hub", "Back to the lobby", List.of("lobby"), null, null);
    }

    @Override
    protected void run(CommandSender sender, String[] args) {
        Player p = requirePlayer(sender);
        if (p == null) {
            return;
        }
        Network net = plugin.network();
        if (net != null && net.active() && !net.settings().isLobby()) {
            var minigames = plugin.minigames();
            if (minigames != null && minigames.inSession(p.getUniqueId())) {
                // Leave the game properly first (items back, the match told), then go.
                p.performCommand("leave");
            }
            net.sendToLobby(p);
            return;
        }
        p.performCommand("spawn");
    }
}
