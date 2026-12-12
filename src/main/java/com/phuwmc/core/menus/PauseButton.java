package com.phuwmc.core.menus;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.World;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * A PHUWMC button on the pause screen (Esc). Minecraft adds the dialogs in the
 * {@code #minecraft:pause_screen_additions} tag there, and dialogs come from data packs, so
 * PHUWMC writes a small data pack into the main world's datapacks folder: one dialog with a
 * row of buttons that run commands (/menu, /profile...). Data packs are read when the server
 * starts, so a new or changed button shows after the next restart.
 */
final class PauseButton {

    /** menus.yml pause-button: on/off, the button's text, the window's title, and "Label | command" buttons. */
    record Settings(boolean enabled, String label, String title, int columns, List<String[]> buttons) {

        static Settings from(Cfg c) {
            List<String[]> buttons = new ArrayList<>();
            for (String line : c.lines("pause-button.buttons")) {
                String[] parts = line.split("\\|", 2);
                if (parts.length < 2 || parts[0].isBlank() || parts[1].isBlank()) {
                    c.warn("pause-button.buttons: \"" + line + "\" is not \"Label | command\". Left out.");
                    continue;
                }
                String command = parts[1].trim();
                buttons.add(new String[]{parts[0].trim(), command.startsWith("/") ? command.substring(1) : command});
            }
            if (buttons.isEmpty()) {
                buttons.add(new String[]{"Menu", "menu"});
            }
            return new Settings(c.bool("pause-button.enabled"), c.string("pause-button.label"), c.string("pause-button.title"),
                    c.integer("pause-button.columns", 1, 4), List.copyOf(buttons));
        }
    }

    static final String PACK = "phuwmc";

    private PauseButton() {
    }

    /** The data pack's files (path inside the pack -> text). */
    static Map<String, String> files(Settings s, int dataFormat) {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("pack.mcmeta", "{\"pack\":{\"description\":\"PHUWMC: the pause screen button\",\"pack_format\":" + dataFormat
                + ",\"min_format\":" + dataFormat + ",\"max_format\":" + dataFormat + "}}\n");
        JsonObject dialog = new JsonObject();
        dialog.addProperty("type", "minecraft:multi_action");
        dialog.add("title", json(s.title()));
        dialog.add("external_title", json(s.label()));
        dialog.addProperty("columns", s.columns());
        JsonArray actions = new JsonArray();
        for (String[] b : s.buttons()) {
            JsonObject button = new JsonObject();
            button.add("label", json(b[0]));
            JsonObject action = new JsonObject();
            action.addProperty("type", "run_command");
            action.addProperty("command", b[1]);
            button.add("action", action);
            actions.add(button);
        }
        dialog.add("actions", actions);
        out.put("data/phuwmc/dialog/pause.json", dialog + "\n");
        out.put("data/minecraft/tags/dialog/pause_screen_additions.json", "{\"values\":[\"phuwmc:pause\"]}\n");
        return out;
    }

    private static com.google.gson.JsonElement json(String miniMessage) {
        return JsonParser.parseString(GsonComponentSerializer.gson().serialize(Text.parse(miniMessage)));
    }

    /**
     * Writes (or with the button off, removes) the data pack in the world's datapacks folder.
     * Returns true when something on disk changed, so a restart is needed to see it.
     */
    static boolean write(Path datapacks, Settings s, int dataFormat, Logger log) throws IOException {
        Path root = datapacks.resolve(PACK);
        if (!s.enabled()) {
            if (!Files.exists(root)) {
                return false;
            }
            try (Stream<Path> walk = Files.walk(root)) {
                for (Path p : (Iterable<Path>) walk.sorted(Comparator.reverseOrder())::iterator) {
                    Files.delete(p);
                }
            }
            return true;
        }
        boolean changed = false;
        for (Map.Entry<String, String> e : files(s, dataFormat).entrySet()) {
            Path file = root.resolve(e.getKey());
            String now = Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : null;
            if (!e.getValue().equals(now)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, e.getValue(), StandardCharsets.UTF_8);
                changed = true;
            }
        }
        return changed;
    }

    /** The data pack format of this server's Minecraft (version.json in the server jar), or -1. */
    static int dataFormat() {
        for (ClassLoader loader : new ClassLoader[]{org.bukkit.Bukkit.class.getClassLoader(),
                Thread.currentThread().getContextClassLoader(), ClassLoader.getSystemClassLoader()}) {
            if (loader == null) {
                continue;
            }
            try (InputStream in = loader.getResourceAsStream("version.json")) {
                if (in != null) {
                    int f = dataFormat(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                    if (f > 0) {
                        return f;
                    }
                }
            } catch (Exception ignored) {
                // the next class loader
            }
        }
        return -1;
    }

    /** "pack_version": {"data_major": 88, ...} (1.21.9+) or {"data": 71} (older). */
    static int dataFormat(String versionJson) {
        JsonObject root = JsonParser.parseString(versionJson).getAsJsonObject();
        if (!root.has("pack_version") || !root.get("pack_version").isJsonObject()) {
            return -1;
        }
        JsonObject pv = root.getAsJsonObject("pack_version");
        if (pv.has("data_major")) {
            return pv.get("data_major").getAsInt();
        }
        return pv.has("data") ? pv.get("data").getAsInt() : -1;
    }

    /**
     * The main world's datapacks folder: &lt;world container&gt;/&lt;level name&gt;/datapacks. (Not the
     * world's own folder, which on newer versions can be a dimension folder inside it.)
     */
    static Path datapacks(World main) {
        return org.bukkit.Bukkit.getWorldContainer().toPath().resolve(main.getName()).resolve("datapacks");
    }
}
