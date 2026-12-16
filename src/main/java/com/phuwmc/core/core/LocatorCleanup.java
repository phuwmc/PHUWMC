package com.phuwmc.core.core;

import com.phuwmc.core.PHUWMCCore;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Locator heads are gone (2.16.0). A player whose face was on the locator bar still has that style
 * saved on them, and the pack no longer has the picture: the first time they join, their dot is put
 * back to Minecraft's own and their saved face (data/faces/) is deleted. With no faces left, this does nothing.
 */
public final class LocatorCleanup implements Listener {

    private final PHUWMCCore plugin;

    public LocatorCleanup(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        Path face = plugin.getDataFolder().toPath().resolve("data").resolve("faces").resolve(p.getUniqueId() + ".png");
        if (!Files.isRegularFile(face)) {
            return;
        }
        // A moment after joining, once the waypoint exists.
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) {
                return;
            }
            var console = plugin.getServer().getConsoleSender();
            plugin.getServer().dispatchCommand(console, "minecraft:waypoint modify " + p.getUniqueId() + " style reset");
            plugin.getServer().dispatchCommand(console, "minecraft:waypoint modify " + p.getUniqueId() + " color reset");
            try {
                Files.deleteIfExists(face);
            } catch (IOException e) {
                // Tried again at their next join.
            }
        }, 20L);
    }
}
