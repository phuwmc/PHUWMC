package com.phuwmc.core.menus;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Brings the menus of an existing menus.yml up to date, once. A menu in the server's file
 * replaces the built-in one, so without this a server would keep the menus of the version it
 * first ran. Each menu that is still exactly as an earlier PHUWMC shipped it is replaced with
 * the new built-in one; a menu the owner has changed is left alone (and named in the log).
 * The rest of the file (the theme, the owner's own menus, comments) is not touched.
 */
public final class MenusUpgrade {

    public static final String ID = "menus-25";
    /** The menus.yml of earlier versions, inside the jar. */
    private static final List<String> OLD = List.of("upgrades/menus-3/menus-1.yml", "upgrades/menus-3/menus-2.yml",
            "upgrades/menus-3/menus-3.yml", "upgrades/menus-3/menus-4.yml", "upgrades/menus-3/menus-5.yml", "upgrades/menus-3/menus-6.yml",
            "upgrades/menus-3/menus-7.yml", "upgrades/menus-3/menus-8.yml", "upgrades/menus-3/menus-9.yml",
            "upgrades/menus-3/menus-10.yml", "upgrades/menus-3/menus-11.yml", "upgrades/menus-3/menus-12.yml",
            "upgrades/menus-3/menus-13.yml", "upgrades/menus-3/menus-14.yml",
            "upgrades/menus-3/menus-15.yml", "upgrades/menus-3/menus-16.yml", "upgrades/menus-3/menus-17.yml",
            "upgrades/menus-3/menus-18.yml", "upgrades/menus-3/menus-19.yml", "upgrades/menus-3/menus-20.yml",
            "upgrades/menus-3/menus-21.yml", "upgrades/menus-3/menus-22.yml", "upgrades/menus-3/menus-23.yml",
            "upgrades/menus-3/menus-24.yml", "upgrades/menus-3/menus-25.yml");

    private MenusUpgrade() {
    }

    /** Run before the files are loaded, and before anything else rewrites menus.yml. */
    public static void apply(JavaPlugin plugin) {
        File record = new File(plugin.getDataFolder(), "data/applied-upgrades.yml");
        YamlConfiguration applied = YamlConfiguration.loadConfiguration(record);
        List<String> done = new ArrayList<>(applied.getStringList("applied"));
        if (done.contains(ID)) {
            return;
        }
        File file = new File(plugin.getDataFolder(), "menus.yml");
        try {
            if (file.exists()) {
                String fresh = read(plugin, "menus.yml");
                List<String> old = new ArrayList<>();
                for (String path : OLD) {
                    String text = read(plugin, path);
                    if (text != null) {
                        old.add(text);
                    }
                }
                String user = Files.readString(file.toPath(), StandardCharsets.UTF_8);
                Result result = fresh == null ? null : upgrade(user, old, fresh);
                if (result != null && !result.text().equals(user)) {
                    com.phuwmc.core.core.AsyncWriter.atomicWrite(file.toPath(), result.text());
                    plugin.getLogger().info("menus.yml: updated " + result.replaced().size() + " menu(s) to this version's ("
                            + String.join(", ", result.replaced()) + ").");
                }
                if (result != null && !result.kept().isEmpty()) {
                    plugin.getLogger().info("menus.yml: kept your own version of " + String.join(", ", result.kept())
                            + ". To get this version's, delete that menu from menus.yml and run /phuwmc reload menus.");
                }
            }
            done.add(ID);
            applied.set("applied", done);
            record.getParentFile().mkdirs();
            com.phuwmc.core.core.AsyncWriter.atomicWrite(record.toPath(), applied.saveToString());
        } catch (Exception e) {
            plugin.getLogger().warning("Could not update menus.yml to this version's menus (" + e.getMessage() + "). It is used as it is.");
        }
    }

    private static String read(JavaPlugin plugin, String path) throws java.io.IOException {
        try (InputStream in = plugin.getResource(path)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    public record Result(String text, List<String> replaced, List<String> kept) {
    }

    /**
     * @param user  the server's menus.yml
     * @param old   earlier built-in files
     * @param fresh this version's built-in file
     * @return the new text and what happened to each menu, or null when the server's file can't be read as YAML
     */
    public static Result upgrade(String user, List<String> old, String fresh) {
        YamlConfiguration userYaml = parse(user), freshYaml = parse(fresh);
        if (userYaml == null || freshYaml == null) {
            return null;
        }
        List<YamlConfiguration> oldYaml = new ArrayList<>();
        for (String text : old) {
            YamlConfiguration y = parse(text);
            if (y != null) {
                oldYaml.add(y);
            }
        }
        Map<String, String> freshBlocks = blocks(fresh);
        String text = user;
        List<String> replaced = new ArrayList<>(), kept = new ArrayList<>();
        for (String id : blocks(user).keySet()) {
            Object mine = plain(userYaml.get("menus." + id));
            Object now = plain(freshYaml.get("menus." + id));
            String block = freshBlocks.get(id);
            if (mine == null || now == null || block == null || mine.equals(now)) {
                continue; // the owner's own menu, or already this version's
            }
            boolean untouched = false;
            for (YamlConfiguration y : oldYaml) {
                untouched |= mine.equals(plain(y.get("menus." + id)));
            }
            if (!untouched) {
                kept.add(id);
                continue;
            }
            String current = blocks(text).get(id);
            if (current != null) {
                text = text.replace(current, block);
                replaced.add(id);
            }
        }
        return new Result(text, replaced, kept);
    }

    private static YamlConfiguration parse(String text) {
        YamlConfiguration y = new YamlConfiguration();
        try {
            y.loadFromString(text);
            return y;
        } catch (Exception e) {
            return null;
        }
    }

    /** A section as plain maps and lists, so two of them can be compared whatever file they came from. */
    private static Object plain(Object value) {
        if (value instanceof ConfigurationSection section) {
            Map<String, Object> out = new TreeMap<>();
            for (String key : section.getKeys(false)) {
                out.put(key, plain(section.get(key)));
            }
            return out;
        }
        return value;
    }

    /**
     * The text of each menu under "menus:", by name: from its "  name:" line to its last line.
     * Blank lines and comments after a menu belong to what follows, not to the menu.
     */
    static Map<String, String> blocks(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        String[] lines = text.split("\n", -1);
        int start = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].startsWith("menus:")) {
                start = i + 1;
                break;
            }
        }
        if (start < 0) {
            return out;
        }
        String id = null;
        int from = -1, last = -1;
        for (int i = start; i <= lines.length; i++) {
            String line = i < lines.length ? lines[i] : "end:";
            boolean topLevel = !line.isEmpty() && !Character.isWhitespace(line.charAt(0)) && line.charAt(0) != '#';
            boolean key = line.matches(" {2}[A-Za-z0-9_'\"-]+:\\s*(#.*)?");
            if (topLevel || key) {
                if (id != null) {
                    out.put(id, String.join("\n", java.util.Arrays.copyOfRange(lines, from, last + 1)));
                }
                id = null;
                if (topLevel) {
                    break;
                }
                id = line.trim().replaceAll(":\\s*(#.*)?$", "").replace("'", "").replace("\"", "");
                from = i;
                last = i;
            } else if (id != null && !line.isBlank() && !line.trim().startsWith("#")) {
                last = i;
            } else if (id != null && line.trim().startsWith("#") && line.startsWith("    ")) {
                last = i; // a comment inside the menu (indented deeper than its name)
            }
        }
        return out;
    }
}
