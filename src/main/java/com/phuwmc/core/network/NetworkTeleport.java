package com.phuwmc.core.network;

import com.phuwmc.core.PHUWMCCore;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * /tp to a player on another server of the network. Minecraft's own /tp only knows the players of the
 * server it runs on, so "/tp Name" and "/tp Who Name" are caught here when one of the two is elsewhere:
 * the player who moves is sent to the other server with a note, and put next to the target on arrival.
 * Everything else about /tp (coordinates, selectors, two players on this server) is left to Minecraft,
 * with Minecraft's own permission.
 */
public final class NetworkTeleport implements Listener {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final List<String> COMMANDS = List.of("tp", "teleport", "minecraft:tp", "minecraft:teleport");

    private final PHUWMCCore plugin;
    private final Network network;

    public NetworkTeleport(PHUWMCCore plugin, Network network) {
        this.plugin = plugin;
        this.network = network;
        network.onArrival("tp", this::arrived);
        // Another server asks for one of this server's players to be moved to someone.
        network.on("tp", e -> {
            Player who = e.uuid() == null ? null : plugin.getServer().getPlayer(e.uuid());
            if (who != null && e.data() != null) {
                move(who, e.data());
            }
        });
    }

    /** What a typed command asks for: who moves (null = the sender) and to whom; null if it isn't "/tp name [name]". */
    static String[] parse(String message) {
        String[] parts = message.trim().split("\\s+");
        if (parts.length < 2 || parts.length > 3 || !parts[0].startsWith("/")
                || !COMMANDS.contains(parts[0].substring(1).toLowerCase(Locale.ROOT))) {
            return null;
        }
        for (int i = 1; i < parts.length; i++) {
            if (!NAME.matcher(parts[i]).matches()) {
                return null;
            }
        }
        return parts.length == 2 ? new String[]{null, parts[1]} : new String[]{parts[1], parts[2]};
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!network.active()) {
            return;
        }
        String[] asked = parse(event.getMessage());
        if (asked == null) {
            return;
        }
        Player sender = event.getPlayer();
        Player whoHere = asked[0] == null ? sender : plugin.getServer().getPlayerExact(asked[0]);
        Player toHere = plugin.getServer().getPlayerExact(asked[1]);
        Network.Remote whoThere = whoHere == null ? network.elsewhere(asked[0]) : null;
        Network.Remote toThere = toHere == null ? network.elsewhere(asked[1]) : null;
        if (whoThere == null && toThere == null) {
            return; // both here, or someone Minecraft will say it can't find
        }
        if ((whoHere == null && whoThere == null) || (toHere == null && toThere == null)) {
            return; // one of them is nowhere: Minecraft's own "No player was found"
        }
        if (!plugin.teleports().mayUseStaffTp(sender)) {
            return; // Minecraft refuses it
        }
        event.setCancelled(true);
        String target = toHere != null ? toHere.getName() : toThere.name();
        if (whoHere != null) {
            move(whoHere, target);
            if (whoHere != sender) {
                plugin.messages().send(sender, "network.tp-sent", Placeholder.unparsed("player", whoHere.getName()),
                        Placeholder.unparsed("target", target));
            }
        } else {
            network.publish(whoThere.server(), "tp", whoThere.uuid(), target);
            plugin.messages().send(sender, "network.tp-sent", Placeholder.unparsed("player", whoThere.name()),
                    Placeholder.unparsed("target", target));
        }
        plugin.getLogger().info("[Network] " + sender.getName() + " teleported " + (whoHere != null ? whoHere.getName() : whoThere.name())
                + " to " + target + " (across servers).");
    }

    /** Sends a staff member to a player on another server (the moderation menu's teleport). False if they aren't there. */
    public boolean goTo(Player staff, String name) {
        if (!network.active() || network.elsewhere(name) == null) {
            return false;
        }
        move(staff, name);
        return true;
    }

    /** Puts {@code who} (on this server) next to the named player, wherever on the network that player is. */
    private void move(Player who, String name) {
        Player here = plugin.getServer().getPlayerExact(name);
        if (here != null) {
            plugin.teleports().notForBack(who);
            who.teleportAsync(here.getLocation());
            return;
        }
        Network.Remote there = network.elsewhere(name);
        if (there == null) {
            plugin.messages().send(who, "network.tp-gone", Placeholder.unparsed("player", name));
            return;
        }
        plugin.messages().send(who, "network.tp-going", Placeholder.unparsed("player", there.name()),
                Placeholder.unparsed("server", network.settings().display(there.server())));
        network.sendWithNote(who, there.server(), "tp", there.name());
    }

    private void arrived(Player p, String name) {
        UUID id = p.getUniqueId();
        // After this server's own arrival teleport (spawn.yml join delay).
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            Player who = plugin.getServer().getPlayer(id);
            if (who == null || name == null) {
                return;
            }
            Player to = plugin.getServer().getPlayerExact(name);
            if (to == null) {
                plugin.messages().send(who, "network.tp-gone", Placeholder.unparsed("player", name));
                return;
            }
            plugin.teleports().notForBack(who);
            who.teleportAsync(to.getLocation());
        }, 20L);
    }
}
