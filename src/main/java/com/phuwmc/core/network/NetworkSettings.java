package com.phuwmc.core.network;

import com.phuwmc.core.core.Cfg;
import org.bukkit.configuration.ConfigurationSection;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * config.yml network: servers behind Velocity that share one MySQL database.
 *
 * @param thisServer this server's name in velocity.toml
 * @param lobby      where players arrive, /hub goes, and players return to after a session
 * @param games      the server that runs Nano Games
 */
public record NetworkSettings(boolean enabled, String thisServer, String lobby, String games, boolean returnAfterSession,
                              boolean sharedChat, String chatTag, Map<String, String> names) {

    public static NetworkSettings off() {
        return new NetworkSettings(false, "", "", "", false, false, "", Map.of());
    }

    public static NetworkSettings from(Cfg cfg) {
        String self = name(cfg.string("network.this-server"));
        String lobby = name(cfg.string("network.lobby"));
        String games = name(cfg.string("network.games"));
        boolean on = cfg.bool("network.enabled");
        if (on && (self.isEmpty() || lobby.isEmpty() || games.isEmpty())) {
            cfg.warn("network: this-server, lobby and games all need a server name. The network is off until they're filled in.");
            on = false;
        }
        Map<String, String> names = new LinkedHashMap<>();
        ConfigurationSection section = cfg.section("network.names");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                names.put(name(key), section.getString(key, key));
            }
        }
        return new NetworkSettings(on, self, lobby, games, cfg.bool("network.return-after-session"),
                cfg.bool("network.shared-chat"), cfg.string("network.chat-tag"), Map.copyOf(names));
    }

    private static String name(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    /** This server runs Nano Games (or the network is off: every server runs its own). */
    public boolean runsGames() {
        return !enabled || thisServer.equals(games);
    }

    public boolean isLobby() {
        return !enabled || thisServer.equals(lobby);
    }

    /** How a server is called in chat and placeholders. */
    public String display(String server) {
        return names.getOrDefault(server, server);
    }
}
