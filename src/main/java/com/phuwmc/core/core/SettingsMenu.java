package com.phuwmc.core.core;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.gui.Items;
import com.phuwmc.core.core.gui.Menu;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * /phuwmc settings: the everyday switches as a menu, so config.yml doesn't have to be opened for them.
 * Every feature (module) can be switched on and off with a click, which changes its line in config.yml
 * and nothing else in the file, and starts or stops the feature at once. The bottom row has maintenance
 * mode, the setup check, the status screen and a reload.
 */
public final class SettingsMenu {

    private static final TagResolver NONE = TagResolver.empty();
    private static final Pattern MODULE = Pattern.compile("^  ([a-z]+): *(true|false)\\s*(#.*)?$");

    private SettingsMenu() {
    }

    /** What each module is, from the comment above its line in the plugin's own config.yml. */
    public static Map<String, String> descriptions(String bundledConfig) {
        Map<String, String> out = new LinkedHashMap<>();
        boolean inside = false;
        List<String> comment = new ArrayList<>();
        for (String line : bundledConfig.replace("\r\n", "\n").split("\n")) {
            if (!inside) {
                inside = line.startsWith("modules:");
                continue;
            }
            if (!line.isBlank() && !line.startsWith(" ")) {
                break;
            }
            String t = line.trim();
            if (t.startsWith("#")) {
                comment.add(t.substring(1).trim());
                continue;
            }
            Matcher m = MODULE.matcher(line);
            if (m.matches()) {
                out.put(m.group(1), String.join(" ", comment));
            }
            comment.clear();
        }
        return out;
    }

    /**
     * config.yml with one module switched: only that line changes. Returns null when the module's line
     * isn't in the file (it then runs at the plugin's default, and is added to the file first).
     */
    public static String switched(String config, String module, boolean on) {
        String[] lines = config.split("\n", -1);
        boolean inside = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].endsWith("\r") ? lines[i].substring(0, lines[i].length() - 1) : lines[i];
            if (!inside) {
                inside = line.startsWith("modules:");
                continue;
            }
            if (!line.isBlank() && !line.startsWith(" ") && !line.startsWith("#")) {
                break;
            }
            Matcher m = MODULE.matcher(line);
            if (m.matches() && m.group(1).equals(module)) {
                String end = lines[i].endsWith("\r") ? "\r" : "";
                lines[i] = "  " + module + ": " + on + (m.group(3) == null ? "" : " " + m.group(3)) + end;
                return String.join("\n", lines);
            }
        }
        return null;
    }

    private static final Pattern SWITCH = Pattern.compile("^  ([a-z-]+): *(true|false)\\s*(#.*)?$");

    /**
     * config.yml with one true/false setting of a top-level section switched (network: return-after-session):
     * only that line changes. Returns null when the line isn't in the file.
     */
    public static String switched(String config, String section, String key, boolean on) {
        String[] lines = config.split("\n", -1);
        boolean inside = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].endsWith("\r") ? lines[i].substring(0, lines[i].length() - 1) : lines[i];
            if (!inside) {
                inside = line.startsWith(section + ":");
                continue;
            }
            if (!line.isBlank() && !line.startsWith(" ") && !line.startsWith("#")) {
                break;
            }
            Matcher m = SWITCH.matcher(line);
            if (m.matches() && m.group(1).equals(key)) {
                String end = lines[i].endsWith("\r") ? "\r" : "";
                lines[i] = "  " + key + ": " + on + (m.group(3) == null ? "" : " " + m.group(3)) + end;
                return String.join("\n", lines);
            }
        }
        return null;
    }

    private static List<String> wrap(String text, int width) {
        List<String> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (line.length() + word.length() + 1 > width && line.length() > 0) {
                out.add("<gray>" + Text.escape(line.toString()));
                line.setLength(0);
            }
            line.append(line.length() == 0 ? "" : " ").append(word);
        }
        if (line.length() > 0) {
            out.add("<gray>" + Text.escape(line.toString()));
        }
        return out;
    }

    public static void open(PHUWMCCore plugin, Player p) {
        Menu menu = new Menu(p, 6, Text.parse("<dark_gray>Settings"));
        menu.fill(Items.filler(Material.GRAY_STAINED_GLASS_PANE));
        Map<String, String> about = Map.of();
        try (var in = plugin.getResource("config.yml")) {
            about = in == null ? Map.of() : descriptions(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // the menu works without the descriptions
        }
        int slot = 0;
        for (String id : CoreSettings.MODULE_IDS) {
            if (slot >= 45) {
                break;
            }
            Module module = plugin.modules().get(id);
            boolean wanted = plugin.coreSettings().moduleEnabled(id);
            boolean running = module != null && module.isEnabled();
            List<String> lore = new ArrayList<>(wrap(about.getOrDefault(id, ""), 34));
            lore.removeIf(l -> l.equals("<gray>"));
            lore.add("");
            if (wanted && !running) {
                lore.add("<red>Switched on, but it did not start:");
                lore.add("<red>/phuwmc check says why.");
            }
            lore.add(wanted ? "<gray>Click to switch <red>off" : "<gray>Click to switch <green>on");
            Material icon = wanted ? (running ? Material.LIME_DYE : Material.ORANGE_DYE) : Material.GRAY_DYE;
            menu.set(slot++, Items.item(icon, (wanted ? "<green>" : "<red>") + id + (wanted ? ": on" : ": off"), lore, NONE), (who, click) -> {
                String result = toggle(plugin, id, !wanted);
                plugin.messages().sendText(who, result.startsWith("!") ? "error" : "success", result.startsWith("!") ? result.substring(1) : result);
                open(plugin, who);
            });
        }
        boolean maintenance = plugin.maintenance().on();
        menu.set(45, Items.item(maintenance ? Material.REDSTONE_BLOCK : Material.IRON_DOOR, "<gold>Maintenance mode: " + (maintenance ? "<red>ON" : "<green>off"),
                List.of("<gray>While it is on, only staff can join.", "", maintenance ? "<gray>Click to switch <green>off" : "<gray>Click to switch <red>on"), NONE), (who, click) -> {
            if (!who.hasPermission(Maintenance.USE)) {
                plugin.messages().send(who, "no-permission");
                return;
            }
            who.closeInventory();
            plugin.maintenance().set(who, !maintenance, "");
        });
        var network = plugin.network();
        if (network != null && network.choosesReturn()) {
            boolean back = network.returnAfterSession();
            menu.set(46, Items.item(back ? Material.ENDER_PEARL : Material.RED_BED, "<gold>After a session: " + (back ? "<white>back to the main lobby" : "<white>stay on this server"),
                    List.of("<gray>Where players go when a Nano Games", "<gray>session is over (after the podium).", "",
                            back ? "<gray>Click: they <white>stay here</white>, at the games hub" : "<gray>Click: they go <white>back to the main lobby"), NONE), (who, click) -> {
                Path file = plugin.getDataFolder().toPath().resolve("config.yml");
                try {
                    String after = switched(Files.readString(file, StandardCharsets.UTF_8), "network", "return-after-session", !back);
                    if (after == null) {
                        plugin.messages().sendText(who, "error", "config.yml has no <white>return-after-session</white> line under network:. Add \"  return-after-session: "
                                + !back + "\" there, then /phuwmc reload.");
                        return;
                    }
                    AsyncWriter.atomicWrite(file, after);
                } catch (IOException e) {
                    plugin.messages().sendText(who, "error", "config.yml could not be changed: " + Text.escape(String.valueOf(e.getMessage())));
                    return;
                }
                network.returnAfterSession(!back);
                plugin.messages().sendText(who, "success", "After a session, players now " + (!back ? "go back to the main lobby." : "stay on this server (at /minigames sethub)."));
                open(plugin, who);
            });
        }
        menu.set(47, Items.item(Material.SPYGLASS, "<aqua>Check the setup", List.of("<gray>What is wrong, what is still to set up,", "<gray>and what is fine (/phuwmc check)."), NONE), (who, click) -> {
            who.closeInventory();
            who.performCommand("phuwmc check");
        });
        menu.set(48, Items.item(Material.COMPASS, "<aqua>Status", List.of("<gray>Every server at a glance", "<gray>(/phuwmc status)."), NONE), (who, click) -> {
            who.closeInventory();
            who.performCommand("phuwmc status");
        });
        menu.set(49, Items.item(Material.WRITABLE_BOOK, "<aqua>Shared settings", List.of("<gray>Which files are the same on every", "<gray>server (/phuwmc shared)."), NONE), (who, click) -> {
            who.closeInventory();
            who.performCommand("phuwmc shared");
        });
        menu.set(51, Items.item(Material.CLOCK, "<yellow>Reload everything", List.of("<gray>Reads every settings file again", "<gray>(/phuwmc reload)."), NONE), (who, click) -> {
            who.closeInventory();
            who.performCommand("phuwmc reload");
        });
        menu.set(53, Items.item(Material.BARRIER, "<red>Close", List.of(), NONE), (who, click) -> who.closeInventory());
        menu.open(p);
    }

    /** Switches a module in config.yml and starts or stops it. A line starting with ! is a failure. */
    static String toggle(PHUWMCCore plugin, String id, boolean on) {
        Path file = plugin.getDataFolder().toPath().resolve("config.yml");
        try {
            String before = Files.readString(file, StandardCharsets.UTF_8);
            String after = switched(before, id, on);
            if (after == null) {
                return "!" + id + " has no line under modules: in config.yml. Add \"  " + id + ": " + on + "\" there, then /phuwmc reload.";
            }
            AsyncWriter.atomicWrite(file, after);
        } catch (IOException e) {
            return "!config.yml could not be changed: " + Text.escape(String.valueOf(e.getMessage()));
        }
        String result = plugin.reloadModule(id);
        return "<white>" + id + "</white> is now " + (on ? "<green>on</green>" : "<red>off</red>") + " <gray>(" + Text.escape(result) + ")";
    }
}
