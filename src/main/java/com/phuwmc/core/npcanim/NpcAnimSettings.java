package com.phuwmc.core.npcanim;

import com.phuwmc.core.core.Cfg;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** npc-animations.yml. */
public record NpcAnimSettings(boolean enabled, double reach, double lookTime, double cooldown, boolean cooldownPerNpc,
                              boolean lookAway, double speed, double viewRange, double blend, String greetingsFor,
                              boolean chips, boolean slash, boolean levitation, boolean leaves, boolean rebuild,
                              Map<String, Double> animSpeeds, Map<String, NpcConf> npcs) {

    /** One NPC: its idle loop (null: stands still), greetings to pick from (empty: none), speed (NaN: not set). */
    public record NpcConf(String name, String idle, List<String> greetings, double speed) {
    }

    public static NpcAnimSettings from(Cfg c, NpcAnimInfo info) {
        Map<String, Double> animSpeeds = new LinkedHashMap<>();
        ConfigurationSection anims = c.section("animations");
        if (anims != null) {
            for (String key : anims.getKeys(false)) {
                String name = key.toLowerCase(Locale.ROOT);
                if (info.get(name) == null) {
                    c.warn("animations." + key + " is not an animation (" + String.join(", ", info.all().keySet()) + "). Skipped.");
                    continue;
                }
                double s = anims.getDouble(key + ".speed", Double.NaN);
                if (!(s >= 0.1 && s <= 5)) {
                    c.warn("animations." + key + ".speed should be a number from 0.1 to 5. Skipped.");
                    continue;
                }
                animSpeeds.put(name, s);
            }
        }
        Map<String, NpcConf> npcs = new LinkedHashMap<>();
        ConfigurationSection section = c.section("npcs");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                ConfigurationSection s = section.getConfigurationSection(key);
                if (s == null) {
                    c.warn("npcs." + key + " should be a section with idle and greeting. Skipped.");
                    continue;
                }
                String idle = s.getString("idle", "guard").trim().toLowerCase(Locale.ROOT);
                if (idle.equals("none")) {
                    idle = null;
                } else if (info.get(idle) == null || !info.get(idle).idle()) {
                    c.warn("npcs." + key + ".idle should be " + String.join(", ", info.names(true)) + " or none. Using guard.");
                    idle = "guard";
                }
                List<String> raw = new ArrayList<>();
                if (s.isList("greeting")) {
                    s.getStringList("greeting").forEach(g -> raw.add(g.trim().toLowerCase(Locale.ROOT)));
                } else {
                    raw.add(s.getString("greeting", "wave").trim().toLowerCase(Locale.ROOT));
                }
                List<String> greetings = new ArrayList<>();
                for (String g : raw) {
                    if (g.equals("none") || g.isEmpty()) {
                        continue;
                    }
                    if (g.equals("random")) {
                        greetings.addAll(info.names(false));
                    } else if (info.get(g) != null) {
                        greetings.add(g);
                    } else {
                        c.warn("npcs." + key + ".greeting: \"" + g + "\" is not an animation (" + String.join(", ", info.names(false)) + "). Skipped.");
                    }
                }
                double speed = Double.NaN;
                if (s.isSet("speed")) {
                    double v = s.getDouble("speed", Double.NaN);
                    if (v >= 0.1 && v <= 5) {
                        speed = v;
                    } else {
                        c.warn("npcs." + key + ".speed should be a number from 0.1 to 5. Ignored.");
                    }
                }
                npcs.put(key.toLowerCase(Locale.ROOT), new NpcConf(key, idle, List.copyOf(greetings), speed));
            }
        }
        return new NpcAnimSettings(c.bool("enabled"), c.decimal("reach", 0.5, 16), c.decimal("look-time", 0, 10),
                c.decimal("cooldown", 0, 3600), c.choice("cooldown-per", "npc", "player").equals("npc"), c.bool("look-away"),
                c.decimal("speed", 0.1, 5), c.decimal("view-range", 8, 256), c.decimal("blend", 0, 2),
                c.choice("greetings-for", "auto", "looker", "everyone"),
                c.bool("effects.ground-chips"), c.bool("effects.slash"), c.bool("effects.levitation"), c.bool("effects.leaves"),
                c.bool("effects.rebuild"), Map.copyOf(animSpeeds), java.util.Collections.unmodifiableMap(npcs));
    }

    /**
     * Whether a greeting is played for everyone near the NPC, not just the player who looked.
     * "auto" decides by the BetterModel version: before 3.9 a greeting for one player is jerky
     * (parts stand still between updates), so everyone sees it; from 3.9 only the looker does.
     */
    public boolean greetEveryone(String betterModelVersion) {
        return switch (greetingsFor) {
            case "everyone" -> true;
            case "looker" -> false;
            default -> !smoothForOnePlayer(betterModelVersion);
        };
    }

    /** BetterModel 3.9 and later play an animation for one player smoothly. Unknown versions count as older. */
    static boolean smoothForOnePlayer(String version) {
        if (version == null) {
            return false;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d+)\\.(\\d+)").matcher(version.trim());
        if (!m.find()) {
            return false;
        }
        int major = Integer.parseInt(m.group(1)), minor = Integer.parseInt(m.group(2));
        return major > 3 || (major == 3 && minor >= 9);
    }

    /** The speed an animation plays at: the action's, else the NPC's, else the animation's, else the global one. */
    public double speedFor(String anim, NpcConf npc, Double actionSpeed) {
        if (actionSpeed != null && actionSpeed >= 0.1 && actionSpeed <= 5) {
            return actionSpeed;
        }
        if (npc != null && !Double.isNaN(npc.speed())) {
            return npc.speed();
        }
        Double s = animSpeeds.get(anim);
        return s != null ? s : speed;
    }
}
