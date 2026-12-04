package com.phuwmc.core.core;

import com.phuwmc.core.PHUWMCCore;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.sql.PreparedStatement;
import java.util.Locale;
import java.util.UUID;

/** Keeps the database's players table (UUID, last name, last seen) up to date, for leaderboards and history. */
public final class PlayerDirectory implements Listener {

    private final PHUWMCCore plugin;

    public PlayerDirectory(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    public void seen(Player player) {
        if (!plugin.database().isOpen()) {
            return;
        }
        UUID id = player.getUniqueId();
        String name = player.getName();
        long now = System.currentTimeMillis();
        plugin.database().query(c -> {
            try (PreparedStatement s = c.prepareStatement(
                    "INSERT INTO players(uuid, name, name_lower, last_seen) VALUES(?,?,?,?) ON CONFLICT(uuid) DO UPDATE"
                            + " SET name=excluded.name, name_lower=excluded.name_lower, last_seen=excluded.last_seen")) {
                s.setString(1, id.toString());
                s.setString(2, name);
                s.setString(3, name.toLowerCase(Locale.ROOT));
                s.setLong(4, now);
                return s.executeUpdate();
            }
        }).exceptionally(e -> {
            plugin.getLogger().warning("Could not record " + name + " in the database: " + e.getMessage());
            return 0;
        });
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        seen(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        seen(event.getPlayer());
    }
}
