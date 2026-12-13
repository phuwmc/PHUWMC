package com.phuwmc.core.minigames;

import com.phuwmc.core.core.DefaultsUpgrade;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Each minigame has its own icon: in minigames.yml, in the pack, in its menus, and on a server that had the old ones. */
class GameIconsTest {

    private static final List<String> GAMES = List.of("pillars", "sumo", "turfwars", "buildbattle", "ctw");
    /** The games there were when the icons were introduced (the old minigames.yml the upgrade test uses). */
    private static final List<String> FIRST_GAMES = List.of("pillars", "sumo", "turfwars", "buildbattle");

    @Test
    void everyGameUsesItsOwnIconAndThePackHasIt() throws Exception {
        YamlConfiguration games = YamlConfiguration.loadConfiguration(new File("src/main/resources/minigames.yml"));
        String index = Files.readString(Path.of("src/main/resources/pack-extras/icons/index.json"));
        YamlConfiguration plain = YamlConfiguration.loadConfiguration(new File("src/main/resources/glyphs.yml"));
        assertEquals(GAMES.size(), games.getConfigurationSection("games").getKeys(false).size(), "a new game needs its own icon here");
        for (String id : GAMES) {
            String icon = "icon_" + id;
            assertEquals(icon, games.getString("games." + id + ".icon"));
            assertTrue(index.contains("\"" + icon + "\""), icon + " is in the pack's icon list");
            // Square, so it works as an item texture too; 32x32 holds the three-dimensional art.
            java.awt.image.BufferedImage art = javax.imageio.ImageIO.read(new File("src/main/resources/pack-extras/icons/" + icon + ".png"));
            assertEquals(32, art.getWidth(), icon);
            assertEquals(32, art.getHeight(), icon);
            assertTrue(plain.getKeys(true).stream().anyMatch(k -> k.endsWith("." + icon) || k.equals(icon)), icon + " has a plain symbol in glyphs.yml");
        }
    }

    @Test
    void theGamesOwnMenusShowItsIcon() {
        YamlConfiguration menus = YamlConfiguration.loadConfiguration(new File("src/main/resources/menus.yml"));
        for (String id : GAMES) {
            String icon = "icon_" + id;
            assertEquals(icon, menus.getString("menus.game-" + id + ".glyph"));
            assertEquals(icon, menus.getString("menus.game-" + id + ".items.about.icon"));
            assertEquals(icon, menus.getString("menus.arenas-" + id + ".glyph"));
            assertEquals(icon, menus.getString("menus.minigame-stats-" + id + ".items.game.icon"));
        }
    }

    @Test
    void anOldMinigamesFileMovesToTheNewIconsAndKeepsAnIconTheOwnerChose() {
        YamlConfiguration old = YamlConfiguration.loadConfiguration(new File("src/main/resources/upgrades/minigame-icons/minigames.yml"));
        YamlConfiguration fresh = YamlConfiguration.loadConfiguration(new File("src/main/resources/minigames.yml"));

        YamlConfiguration user = YamlConfiguration.loadConfiguration(new File("src/main/resources/upgrades/minigame-icons/minigames.yml"));
        assertEquals(4, DefaultsUpgrade.upgrade(user, old, fresh));
        for (String id : FIRST_GAMES) {
            assertEquals("icon_" + id, user.getString("games." + id + ".icon"));
        }

        YamlConfiguration custom = YamlConfiguration.loadConfiguration(new File("src/main/resources/upgrades/minigame-icons/minigames.yml"));
        custom.set("games.sumo.icon", "icon_heart");
        assertEquals(3, DefaultsUpgrade.upgrade(custom, old, fresh));
        assertEquals("icon_heart", custom.getString("games.sumo.icon"));
        assertEquals("icon_pillars", custom.getString("games.pillars.icon"));
    }
}
