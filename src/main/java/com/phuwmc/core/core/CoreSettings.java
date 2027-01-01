package com.phuwmc.core.core;

import org.bukkit.configuration.ConfigurationSection;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Snapshot of config.yml. */
public record CoreSettings(
        Map<String, Boolean> modules,
        String serverName,
        Map<String, Animation> animations,
        double backupEveryHours,
        int backupKeep,
        Storage storage,
        com.phuwmc.core.network.NetworkSettings network,
        boolean testServer,
        Storage networkStorage,
        DiscordAlerts.Settings discord,
        Restarts.Settings restarts
) {

    /** config.yml storage: SQLite (one server) or a MySQL/MariaDB database shared by a network. */
    public record Storage(boolean mysql, String host, int port, String database, String user, String password) {
        @Override
        public String toString() {
            return mysql ? "MySQL " + user + "@" + host + ":" + port + "/" + database : "SQLite data/phuwmc.db";
        }
    }

    /** Modules that were removed, and what replaced them (an old config.yml line is explained, not an error). */
    public static final Map<String, String> RETIRED = Map.of("votes",
            "voting was removed from PHUWMC in 1.0.1; use a voting plugin such as CustomVoting, with reward commands like"
            + " \"phuwmc reward %PLAYER% 15 50 vote\". This line can be deleted.");

    /** Modules that no longer exist; an old config.yml may still name them, which is fine. */
    private static final List<String> RETIRED_MODULES = List.of("studiolink", "seasonal", "messaging", "npcanimations", "locator",
            // 3.0: no resource pack any more (and so no floating logos; music came back in 3.9 as .nbs songs, the teleport fade in 3.102).
            "resourcepack", "logos");

    public static final List<String> MODULE_IDS = List.of("ranks", "chat", "afk", "tab",
            "nametags", "motd", "holograms", "spawn", "commands", "economy", "playtime", "moderation",
            "levels", "verification", "antispam", "community", "firstjoin", "announcements", "teams", "ambient", "hud", "sleep", "homes", "back", "graves", "tpa", "portals", "challenges", "quests", "mastery", "friends", "showcase", "deathmessages", "menus", "minigames", "inventories", "launchpads", "transitions", "cosmetics", "casino", "weathertime", "arrows", "hubitems", "coinparty", "boards", "parkour", "particleareas", "music", "worlds");

    /** Text that cycles through frames. Used anywhere as %animation:name%. */
    public record Animation(int intervalTicks, List<String> frames) {
        public String frame(long tick) {
            return frames.get((int) ((tick / intervalTicks) % frames.size()));
        }
    }

    /**
     * config.yml with one module switched on or off: its line under "modules:" is changed (or
     * added there), and nothing else in the file is touched. Null when there is no modules section.
     */
    public static String withModule(String text, String id, boolean on) {
        String[] lines = text.split("\n", -1);
        int section = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].startsWith("modules:")) {
                section = i;
                break;
            }
        }
        if (section < 0 || !MODULE_IDS.contains(id)) {
            return null;
        }
        int end = lines.length;
        for (int i = section + 1; i < lines.length; i++) {
            String line = lines[i];
            if (!line.isEmpty() && !Character.isWhitespace(line.charAt(0)) && line.charAt(0) != '#') {
                end = i;
                break;
            }
            if (line.matches("\\s+" + java.util.regex.Pattern.quote(id) + ":\\s*(true|false)\\s*(#.*)?\\r?")) {
                lines[i] = line.replaceFirst(":\\s*(true|false)", ": " + on);
                return String.join("\n", lines);
            }
        }
        // Not listed yet: add it as the last line of the section (before the blank lines that close it).
        int at = end;
        while (at > section + 1 && lines[at - 1].isBlank()) {
            at--;
        }
        java.util.List<String> out = new java.util.ArrayList<>(java.util.List.of(lines));
        out.add(at, "  " + id + ": " + on);
        return String.join("\n", out);
    }

    public boolean moduleEnabled(String id) {
        return modules.getOrDefault(id, false);
    }

    public static CoreSettings from(Cfg cfg) {
        Map<String, Boolean> modules = new LinkedHashMap<>();
        for (String id : MODULE_IDS) {
            modules.put(id, cfg.bool("modules." + id));
        }
        ConfigurationSection section = cfg.section("modules");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                if (RETIRED.containsKey(key)) {
                    cfg.warn("modules." + key + ": " + RETIRED.get(key));
                } else if (!MODULE_IDS.contains(key) && !RETIRED_MODULES.contains(key)) {
                    cfg.warn("modules." + key + " is not a module. Valid modules: " + String.join(", ", MODULE_IDS));
                }
            }
        }

        Map<String, Animation> animations = new HashMap<>();
        ConfigurationSection anims = cfg.section("animations");
        if (anims != null) {
            for (String name : anims.getKeys(false)) {
                String path = "animations." + name;
                List<String> frames = Cfg.linesFrom(cfg.user(), path + ".frames");
                int interval = cfg.user().getInt(path + ".interval-ticks", 20);
                if (frames == null || frames.isEmpty()) {
                    cfg.warn(path + ".frames needs at least one frame. Skipping this animation.");
                    continue;
                }
                if (interval < 1) {
                    cfg.warn(path + ".interval-ticks must be 1 or more. Using 20.");
                    interval = 20;
                }
                animations.put(name.toLowerCase(Locale.ROOT), new Animation(interval, frames));
            }
        }
        // A test server keeps its own data in data/phuwmc.db and stays out of the network, whatever storage and
        // network say; the network's database is only used to send arena packs.
        boolean test = cfg.bool("test-server");
        Storage configured = storage(cfg);
        Storage used = test ? new Storage(false, configured.host(), configured.port(), configured.database(), configured.user(), configured.password())
                : configured;
        return new CoreSettings(Map.copyOf(modules), cfg.string("server-name"), Map.copyOf(animations),
                cfg.decimal("backups.every-hours", 0, 24 * 365), cfg.integer("backups.keep", 1, 1000), used,
                test ? com.phuwmc.core.network.NetworkSettings.off() : com.phuwmc.core.network.NetworkSettings.from(cfg), test, configured,
                DiscordAlerts.Settings.from(cfg), Restarts.Settings.from(cfg));
    }

    static Storage storage(Cfg cfg) {
        String type = cfg.string("storage.type").trim().toLowerCase(Locale.ROOT);
        boolean mysql = type.equals("mysql") || type.equals("mariadb");
        if (!mysql && !type.equals("sqlite")) {
            cfg.warn("storage.type should be sqlite or mysql. Using sqlite.");
        }
        String host = cfg.string("storage.host").trim();
        String database = cfg.string("storage.database").trim();
        if (mysql && (host.isEmpty() || database.isEmpty())) {
            cfg.warn("storage.type is mysql, but storage.host or storage.database is empty. Using sqlite until they are filled in.");
            mysql = false;
        }
        return new Storage(mysql, host, cfg.integer("storage.port", 1, 65535), database, cfg.string("storage.user"),
                cfg.string("storage.password"));
    }
}
