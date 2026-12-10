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
        Map<String, Animation> animations
) {

    /** Modules that were removed, and what replaced them (an old config.yml line is explained, not an error). */
    public static final Map<String, String> RETIRED = Map.of("votes",
            "voting was removed from PHUWMC in 1.0.1; use a voting plugin such as CustomVoting, with reward commands like"
            + " \"phuwmc reward %PLAYER% 15 50 vote\". This line can be deleted.");

    /** Modules that no longer exist; an old config.yml may still name them, which is fine. */
    private static final List<String> RETIRED_MODULES = List.of("studiolink", "seasonal");

    public static final List<String> MODULE_IDS = List.of("resourcepack", "ranks", "chat", "afk", "tab",
            "nametags", "motd", "holograms", "spawn", "messaging", "commands", "economy", "playtime", "moderation",
            "levels", "verification", "antispam", "community", "firstjoin", "announcements", "teams", "ambient", "locator", "hud", "sleep", "homes", "back", "graves", "tpa", "portals", "challenges", "deathmessages", "menus", "minigames", "inventories");

    /** Text that cycles through frames. Used anywhere as %animation:name%. */
    public record Animation(int intervalTicks, List<String> frames) {
        public String frame(long tick) {
            return frames.get((int) ((tick / intervalTicks) % frames.size()));
        }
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
        return new CoreSettings(Map.copyOf(modules), cfg.string("server-name"), Map.copyOf(animations));
    }
}
