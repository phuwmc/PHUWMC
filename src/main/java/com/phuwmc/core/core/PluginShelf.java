package com.phuwmc.core.core;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.network.Network;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * The plugins of this server, for the Network Studio, and taking one off or putting it back. A plugin that is
 * taken off has its jar moved to plugins/removed: nothing is deleted, its own folder stays, and it keeps running
 * until the server restarts. No new plugin can be brought in this way: only what is already in those two folders.
 */
public final class PluginShelf {

    private final PHUWMCCore plugin;
    private volatile String list = "", off = "";

    public PluginShelf(PHUWMCCore plugin) {
        this.plugin = plugin;
    }

    public void start(Network network) {
        network.on("plugin-shelf", e -> {
            String[] parts = e.data() == null ? new String[0] : e.data().split(":", 3);
            if (parts.length != 3 || !e.origin().equals("studio")) {
                return;
            }
            String problem = parts[1].equals("remove") ? remove(parts[2]) : parts[1].equals("back") ? back(parts[2]) : "This server does not know how to do that.";
            plugin.getLogger().info("[Plugins] The Network Studio asked to " + (parts[1].equals("remove") ? "remove " : "put back ") + parts[2] + ": "
                    + (problem == null ? "done, from the next restart." : problem));
            look();
            network.publish("plugin-shelf-done", null, parts[0] + ":" + (problem == null ? "yes:" + parts[2] + (parts[1].equals("remove") ? " is off" : " is back")
                    + " from the next restart." : "no:" + problem));
        });
        network.statusPart("plugins", () -> Map.of("list", list, "off", off));
        // Every plugin has loaded by the first tick.
        plugin.getServer().getScheduler().runTask(plugin, this::look);
    }

    private Path folder() {
        return plugin.getServer().getPluginsFolder().toPath();
    }

    private Path shelf() {
        return folder().resolve("removed");
    }

    /** "name|version|state|needed by;..." where state is on, or off when its jar is gone and it only runs until the restart. */
    private void look() {
        TreeSet<String> jars = new TreeSet<>(names(folder()));
        List<String> out = new ArrayList<>();
        for (Plugin p : plugin.getServer().getPluginManager().getPlugins()) {
            out.add(clean(p.getName()) + "|" + clean(p.getPluginMeta().getVersion()) + "|" + (jars.contains(p.getName()) ? "on" : "off") + "|" + String.join(",", neededBy(p.getName(), jars)));
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        list = String.join(";", out);
        off = String.join(";", names(shelf()).stream().map(PluginShelf::clean).toList());
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("[|;,]", " ");
    }

    /** Plugins that need this one and are staying: one whose own jar was taken off doesn't count. */
    private List<String> neededBy(String name, java.util.Set<String> jars) {
        List<String> out = new ArrayList<>();
        for (Plugin p : plugin.getServer().getPluginManager().getPlugins()) {
            if (jars.contains(p.getName()) && p.getPluginMeta().getPluginDependencies().contains(name)) {
                out.add(p.getName());
            }
        }
        return out;
    }

    private static List<String> names(Path folder) {
        List<String> out = new ArrayList<>();
        for (Path jar : jars(folder)) {
            String[] is = Updates.nameAndVersion(jar);
            if (is != null && !is[0].isEmpty()) {
                out.add(is[0]);
            }
        }
        return out;
    }

    private static List<Path> jars(Path folder) {
        List<Path> out = new ArrayList<>();
        if (Files.isDirectory(folder)) {
            try (DirectoryStream<Path> found = Files.newDirectoryStream(folder, "*.jar")) {
                found.forEach(out::add);
            } catch (IOException e) {
                return out;
            }
        }
        return out;
    }

    /** The jar of the plugin with this name. A name is only ever compared, never used as part of a path. */
    static Path jarOf(Path folder, String name) {
        for (Path jar : jars(folder)) {
            String[] is = Updates.nameAndVersion(jar);
            if (is != null && is[0].equals(name)) {
                return jar;
            }
        }
        return null;
    }

    private String remove(String name) {
        if (name.equals(plugin.getName())) {
            return "PHUWMC can't remove itself.";
        }
        List<String> needed = neededBy(name, new TreeSet<>(names(folder())));
        if (!needed.isEmpty()) {
            return name + " is needed by " + String.join(", ", needed) + ".";
        }
        return move(folder(), shelf(), name, "There is no jar of " + name + " in the plugins folder.");
    }

    private String back(String name) {
        if (jarOf(folder(), name) != null) {
            return name + " is already in the plugins folder.";
        }
        return move(shelf(), folder(), name, name + " is not in plugins/removed.");
    }

    static String move(Path from, Path to, String name, String missing) {
        Path jar = jarOf(from, name);
        if (jar == null) {
            return missing;
        }
        try {
            Files.createDirectories(to);
            Files.move(jar, to.resolve(jar.getFileName()), StandardCopyOption.REPLACE_EXISTING);
            return null;
        } catch (IOException e) {
            return "The file could not be moved: " + e.getMessage();
        }
    }
}
