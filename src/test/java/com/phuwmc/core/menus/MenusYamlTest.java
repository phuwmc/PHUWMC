package com.phuwmc.core.menus;

import com.phuwmc.core.core.ui.UiAssets;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bundled menus.yml: every button points somewhere real. No dead buttons ship. */
class MenusYamlTest {

    private static final Set<String> VERBS = Set.of("menu", "back", "close", "refresh", "command", "run", "toggle", "module", "ask", "confirm", "console", "message", "suggest");

    @Test
    void everyBundledButtonIsWiredUp() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(new File("src/main/resources/menus.yml"));
        UiAssets ui = UiAssets.load(path -> {
            try {
                return new FileInputStream(new File("src/main/resources", path));
            } catch (java.io.IOException e) {
                return null;
            }
        });
        ConfigurationSection menus = yaml.getConfigurationSection("menus");
        List<String> problems = new ArrayList<>();
        assertTrue(menus.contains("main"), "there is a main menu");
        for (String id : menus.getKeys(false)) {
            ConfigurationSection m = menus.getConfigurationSection(id);
            int size = m.getInt("rows") * 9;
            if (size < 9 || size > 54) {
                problems.add(id + ": rows");
            }
            String glyph = m.getString("glyph", "");
            if (!glyph.isEmpty() && !ui.hasIcon(glyph) && !ui.hasIcon("icon_" + glyph)) {
                problems.add(id + ": glyph " + glyph + " is not a PHUWMC Icon");
            }
            List<ConfigurationSection> buttons = new ArrayList<>();
            ConfigurationSection items = m.getConfigurationSection("items");
            if (items != null) {
                // Buttons that are always shown must not share a slot (show-if / hide-if / who pairs may).
                Set<Integer> fixed = new HashSet<>();
                for (String key : items.getKeys(false)) {
                    ConfigurationSection b = items.getConfigurationSection(key);
                    buttons.add(b);
                    int slot = b.getInt("slot", -1);
                    if (slot < 0 || slot >= size) {
                        problems.add(id + "." + key + ": slot " + slot + " is outside the menu");
                    }
                    boolean conditional = b.contains("show-if") || b.contains("hide-if") || b.contains("who");
                    if (!conditional && !fixed.add(slot)) {
                        problems.add(id + "." + key + ": slot " + slot + " is used twice");
                    }
                    if (b.getString("name", "").isBlank()) {
                        problems.add(id + "." + key + ": no name");
                    }
                }
            }
            ConfigurationSection content = m.getConfigurationSection("content");
            if (content != null) {
                if (!MenuSettings.CONTENT.contains(content.getString("type", ""))
                        && !content.getString("type", "").matches("minigame-(top-(wins|kills|longest-hit|killstreak|captures)|arenas)-[a-z0-9_]+")) {
                    problems.add(id + ": unknown list type " + content.getString("type"));
                }
                if (content.getConfigurationSection("item") == null) {
                    problems.add(id + ": the list has no item template");
                } else {
                    buttons.add(content.getConfigurationSection("item"));
                }
            }
            for (ConfigurationSection b : buttons) {
                String icon = b.getString("icon", "");
                if (!icon.isEmpty() && !ui.hasIcon(icon) && !ui.hasIcon("icon_" + icon)) {
                    problems.add(id + "." + b.getName() + ": icon " + icon + " is not a PHUWMC Icon");
                }
                for (String path : List.of("click", "right-click")) {
                    for (String action : b.getStringList(path)) {
                        String[] parts = action.trim().split("\\s+", 2);
                        if (!VERBS.contains(parts[0])) {
                            problems.add(id + "." + b.getName() + ": \"" + action + "\" is not something a click can do");
                        }
                        // menu minigame-stats-<id>: one page per game, checked below for every game in minigames.yml.
                        if (parts[0].equals("menu") && (parts.length < 2 || !menus.contains(parts[1]) && !parts[1].equals("minigame-stats-<id>"))) {
                            problems.add(id + "." + b.getName() + ": opens a menu that doesn't exist: " + action);
                        }
                    }
                }
            }
        }
        assertEquals(List.of(), problems);
    }

    @Test
    void everyGameHasItsOwnStatsPage() throws Exception {
        YamlConfiguration menus = new YamlConfiguration();
        menus.load(new File("src/main/resources/menus.yml"));
        YamlConfiguration games = new YamlConfiguration();
        games.load(new File("src/main/resources/minigames.yml"));
        // The games added with Party Games are only played in a session and have no pages of their own.
        for (String id : games.getConfigurationSection("games").getKeys(false)) {
            if (!menus.contains("menus.game-" + id)) {
                continue;
            }
            assertTrue(menus.contains("menus.minigame-stats-" + id), "menus.yml has minigame-stats-" + id);
        }
    }

    @Test
    void everyMenuCanBeReachedFromTheMainMenu() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.load(new File("src/main/resources/menus.yml"));
        ConfigurationSection menus = yaml.getConfigurationSection("menus");
        Set<String> seen = new HashSet<>();
        List<String> todo = new ArrayList<>(List.of("main"));
        while (!todo.isEmpty()) {
            String id = todo.removeLast();
            if (!seen.add(id)) {
                continue;
            }
            ConfigurationSection m = menus.getConfigurationSection(id);
            List<ConfigurationSection> buttons = new ArrayList<>();
            if (m.isConfigurationSection("items")) {
                m.getConfigurationSection("items").getKeys(false).forEach(k -> buttons.add(m.getConfigurationSection("items." + k)));
            }
            if (m.isConfigurationSection("content.item")) {
                buttons.add(m.getConfigurationSection("content.item"));
            }
            for (ConfigurationSection b : buttons) {
                List<String> actions = new ArrayList<>(b.getStringList("click"));
                actions.addAll(b.getStringList("right-click"));
                for (String action : actions) {
                    if (action.equals("menu minigame-stats-<id>")) {
                        // The stats list opens each game's own stats page.
                        menus.getKeys(false).stream().filter(k -> k.startsWith("minigame-stats-")).forEach(todo::add);
                    } else if (action.startsWith("menu ")) {
                        todo.add(action.substring(5).trim());
                    }
                    // The games list opens each game's own page (game-<id>) through /minigames open <id>.
                    if (action.equals("command minigames open <id>")) {
                        menus.getKeys(false).stream().filter(k -> k.startsWith("game-")).forEach(todo::add);
                    }
                }
            }
        }
        // The staff's live-games list is opened from /mod, never from the players' menu.
        assertFalse(seen.contains("live-games"), "/menu has no way into the staff menus");
        seen.add("live-games");
        // The list of games to watch is /spectate.
        assertFalse(seen.contains("spectate"), "/menu has no way into the spectate list");
        seen.add("spectate");
        // The admin menu is /phuwmc, for those who run the plugin.
        assertFalse(seen.contains("admin"), "/menu has no way into the admin menu");
        seen.add("admin");
        // The report list is /report.
        assertFalse(seen.contains("report"), "/menu has no way into the report list");
        seen.add("report");
        // A game's arena list is only for admins: /join <game> opens it when they may pick the arena.
        menus.getKeys(false).stream().filter(k -> k.startsWith("arenas-")).forEach(k -> {
            assertFalse(seen.contains(k), "/menu has no way into the arena lists (players don't pick maps)");
            seen.add(k);
        });
        assertEquals(menus.getKeys(false), seen, "a menu nobody can open from /menu");
    }
}
