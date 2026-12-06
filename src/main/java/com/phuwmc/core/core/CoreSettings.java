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

    public static final List<String> MODULE_IDS = List.of("resourcepack", "ranks", "chat", "afk", "tab",
            "nametags", "motd", "holograms", "spawn", "messaging", "commands", "economy", "playtime", "moderation",
            "levels", "verification", "antispam", "community", "firstjoin", "announcements", "votes", "teams", "ambient", "locator", "hud", "studiolink", "sleep", "homes", "back", "graves", "tpa", "portals");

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
                if (!MODULE_IDS.contains(key)) {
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
