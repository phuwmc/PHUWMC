package com.phuwmc.core.core;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The scoreboards, tags and 500 levels of 3.101.0 in a server's own files, once. A setting that still is what some version of
 * the plugin shipped (upgrades/new-look/known.yml has them all) becomes the new one; anything else is the owner's and stays.
 * <p>
 * Settings that only make sense together change together: a title whose picture hangs over the first line comes with the lines
 * that leave that one empty, and 500 levels with the curve that goes with them.
 */
public final class NewLook {

    /** changed: settings that got the new value. kept: settings that are the owner's own. */
    public record Result(List<String> changed, List<String> kept) {
    }

    private NewLook() {
    }

    /** Before the files are loaded. id: the folder in upgrades/ with its known.yml. */
    static void run(JavaPlugin plugin, String id) {
        YamlConfiguration known = DefaultsUpgrade.resource(plugin, "upgrades/" + id + "/known.yml");
        if (known == null) {
            return;
        }
        Map<String, List<Map<?, ?>>> files = new LinkedHashMap<>();
        known.getMapList("groups").forEach(g -> files.computeIfAbsent(String.valueOf(g.get("file")), k -> new ArrayList<>()).add(g));
        files.forEach((name, groups) -> {
            File file = new File(plugin.getDataFolder(), name);
            YamlConfiguration fresh = DefaultsUpgrade.resource(plugin, name);
            if (!file.exists() || fresh == null) {
                return; // a file that isn't there is written new
            }
            try {
                YamlConfiguration user = new YamlConfiguration();
                user.load(file);
                Result r = apply(user, fresh, groups);
                if (name.equals("level-rewards.yml")) {
                    r.changed().addAll(rewards(user, fresh));
                }
                if (!r.changed().isEmpty()) {
                    AsyncWriter.atomicWrite(file.toPath(), user.saveToString());
                    plugin.getLogger().info(name + ": new defaults for " + String.join(", ", r.changed()) + ".");
                }
                if (!r.kept().isEmpty()) {
                    plugin.getLogger().info(name + ": " + String.join(", ", r.kept()) + " is your own, so it stays as it is. To get the new one, take it out of the file and restart.");
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Could not bring " + name + " up to date: " + e.getMessage());
            }
        });
    }

    /** Visible for tests. Each group: "need" (all of them must be old defaults, or nothing changes) and "also" (changed with them when it is one). */
    public static Result apply(YamlConfiguration user, YamlConfiguration fresh, List<Map<?, ?>> groups) {
        Result out = new Result(new ArrayList<>(), new ArrayList<>());
        for (Map<?, ?> group : groups) {
            List<String> own = new ArrayList<>();
            for (Map<?, ?> k : settings(group, "need")) {
                if (!shipped(user, fresh, k)) {
                    own.add(key(k));
                }
            }
            if (!own.isEmpty()) {
                out.kept().addAll(own);
                continue;
            }
            for (String kind : List.of("need", "also")) {
                for (Map<?, ?> k : settings(group, kind)) {
                    String key = key(k);
                    if (user.isSet(key) && shipped(user, fresh, k) && !plain(user.get(key)).equals(plain(fresh.get(key)))) {
                        set(user, key, fresh.get(key));
                        out.changed().add(key);
                    }
                }
            }
        }
        return out;
    }

    /** The rewards above level 50 that level-rewards.yml doesn't have yet. None for an owner who took the rewards out. */
    static List<String> rewards(YamlConfiguration user, YamlConfiguration fresh) {
        List<String> added = new ArrayList<>();
        ConfigurationSection mine = user.getConfigurationSection("rewards"), theirs = fresh.getConfigurationSection("rewards");
        if (mine == null || theirs == null || mine.getKeys(false).isEmpty()) {
            return added;
        }
        for (String level : theirs.getKeys(false)) {
            if (Integer.parseInt(level) > 50 && !mine.contains(level)) {
                set(user, "rewards." + level, theirs.get(level));
                added.add("rewards." + level);
            }
        }
        return added;
    }

    private static List<Map<?, ?>> settings(Map<?, ?> group, String kind) {
        List<Map<?, ?>> out = new ArrayList<>();
        if (group.get(kind) instanceof List<?> list) {
            list.forEach(o -> out.add((Map<?, ?>) o));
        }
        return out;
    }

    private static String key(Map<?, ?> setting) {
        return String.valueOf(setting.get("key"));
    }

    /** Whether the user has an old default there, the new one, or nothing (then the plugin's own is used anyway). */
    private static boolean shipped(YamlConfiguration user, YamlConfiguration fresh, Map<?, ?> setting) {
        String key = key(setting);
        Object now = plain(user.get(key));
        return !user.isSet(key) || now.equals(plain(fresh.get(key)))
                || setting.get("known") instanceof List<?> known && known.stream().anyMatch(k -> plain(k).equals(now));
    }

    private static void set(YamlConfiguration user, String key, Object value) {
        if (value instanceof ConfigurationSection s) {
            user.set(key, null); // not the old entries and the new ones together
            user.createSection(key, s.getValues(false));
        } else {
            user.set(key, value);
        }
    }

    /** The same value in the same shape, whether it was read as a section, a map, a whole number or not. */
    private static Object plain(Object o) {
        if (o instanceof ConfigurationSection s) {
            return plain(s.getValues(false));
        }
        if (o instanceof Map<?, ?> m) {
            Map<String, Object> out = new TreeMap<>();
            m.forEach((k, v) -> out.put(String.valueOf(k), plain(v)));
            return out;
        }
        if (o instanceof List<?> l) {
            return l.stream().map(NewLook::plain).toList();
        }
        return o instanceof Number n ? (Object) n.doubleValue() : String.valueOf(o);
    }
}
