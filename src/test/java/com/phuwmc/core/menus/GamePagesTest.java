package com.phuwmc.core.menus;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Games without their own statistics and leaderboard pages get Sumo's, made for them. */
class GamePagesTest {

    @Test
    void sumosPagesAreCopiedForAnotherGame() throws Exception {
        YamlConfiguration menus = new YamlConfiguration();
        menus.load(new File("src/main/resources/menus.yml"));
        MenuSettings.gameIcons = Map.of("murder", "IRON_SWORD");
        ConfigurationSection stats = MenuSettings.forGame(menus.getConfigurationSection("menus.minigame-stats-sumo"), "murder");
        assertNotNull(stats);
        assertEquals("%minigame_murder_name% stats", stats.getString("title"));
        assertEquals("IRON_SWORD", stats.getString("items.game.material"));
        assertEquals("%minigame_murder_played%", stats.getStringList("items.played.lore").get(0).replace("<white>", ""));
        assertEquals("menu murder-top-wins", stats.getStringList("items.top.click").get(0));
        assertEquals("<primary><bold>Kills", stats.getString("items.kills.name"));
        ConfigurationSection top = MenuSettings.forGame(menus.getConfigurationSection("menus.sumo-top-kills"), "murder");
        assertEquals("minigame-top-kills-murder", top.getString("content.type"));
        assertFalse(new YamlConfiguration() {{ set("x", top); }}.saveToString().toLowerCase().contains("sumo"), "nothing of Sumo is left");
        MenuSettings.gameIcons = Map.of();
    }
}
