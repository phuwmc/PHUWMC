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
 * @param lobby      where players arrive, /lobby goes, and players return to after a session
 * @param games      the server that runs Nano Games
 */
public record NetworkSettings(boolean enabled, String thisServer, String lobby, String games, boolean returnAfterSession,
                              boolean sharedChat, String chatTag, Map<String, String> names,
                              boolean sharedSettings, java.util.Set<String> perServer,
                              boolean reloadEverywhere, boolean shareArenas, boolean shareClipboards) {

    public static NetworkSettings off() {
        return new NetworkSettings(false, "", "", "", false, false, "", Map.of(), false, java.util.Set.of(), false, false, false);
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
                cfg.bool("network.shared-chat"), cfg.string("network.chat-tag"), Map.copyOf(names),
                cfg.bool("network.shared-settings.enabled"), perServer(cfg),
                cfg.bool("network.reload-everywhere"), cfg.bool("network.share-arenas"), cfg.bool("network.share-clipboards"));
    }

    /** network.shared-settings.per-server: the files that are never shared. config.yml never is, whatever the list says. */
    private static java.util.Set<String> perServer(Cfg cfg) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        out.add("config.yml");
        for (String file : cfg.lines("network.shared-settings.per-server")) {
            String f = file.trim().toLowerCase(Locale.ROOT).replace('\\', '/');
            if (!f.isEmpty()) {
                out.add(f.endsWith(".yml") ? f : f + ".yml");
            }
        }
        return java.util.Collections.unmodifiableSet(out);
    }

    /** The same settings under the name the proxy has for this server. */
    public NetworkSettings withThisServer(String name) {
        return new NetworkSettings(enabled, name(name), lobby, games, returnAfterSession, sharedChat, chatTag, names, sharedSettings, perServer,
                reloadEverywhere, shareArenas, shareClipboards);
    }

    /**
     * The name to go by: what the proxy last said (kept in data/proxy-name.yml), or config.yml's this-server
     * until it has said anything. Visible for tests.
     */
    public static String effectiveName(String configured, String learned) {
        String l = name(learned);
        return l.isEmpty() ? name(configured) : l;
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
