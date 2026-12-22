package com.phuwmc.core.minigames;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every minigame is listed, has its own settings file, and (since 3.0) no resource pack icon. */
class GameIconsTest {

    private static final List<String> GAMES = List.of("pillars", "sumo", "turfwars", "buildbattle", "ctw");
    /** The games added with Nano Games (only played in a session). */
    private static final List<String> PARTY_GAMES = List.of("tag", "blockparty", "ladder", "sniper", "murder", "hunters", "hide", "colourrun", "territory", "trivia", "trytodeath", "slimewalls", "snowdown", "sabotage");

    @Test
    void everyGameIsListedWithItsOwnFileAndNoPackIcon() {
        YamlConfiguration games = YamlConfiguration.loadConfiguration(new File("src/main/resources/minigames.yml"));
        assertEquals(GAMES.size() + PARTY_GAMES.size(), games.getConfigurationSection("games").getKeys(false).size(), "a new game is listed here");
        for (String id : PARTY_GAMES) {
            assertTrue(new File("src/main/resources/games/" + id + ".yml").isFile(), id + " has its own settings file");
        }
        for (String id : games.getConfigurationSection("games").getKeys(false)) {
            assertFalse(games.contains("games." + id + ".icon"), id + " still names a resource pack icon");
        }
    }

    @Test
    void theMenusNameNoPackIcons() {
        YamlConfiguration menus = YamlConfiguration.loadConfiguration(new File("src/main/resources/menus.yml"));
        for (String id : GAMES) {
            assertFalse(menus.contains("menus.game-" + id + ".glyph"), id);
            assertFalse(menus.contains("menus.game-" + id + ".items.about.icon"), id);
        }
    }
}
