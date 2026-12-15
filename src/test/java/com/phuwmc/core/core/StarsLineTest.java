package com.phuwmc.core.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** An edited sidebar still gets the stars line under its coins line, once. */
class StarsLineTest {

    @Test
    void goesUnderTheCoinsLineOfAnEditedSidebar() throws Exception {
        YamlConfiguration hud = new YamlConfiguration();
        hud.loadFromString("""
                sidebars:
                  main:
                    lines:
                      - "My own top line"
                      - "<gold>Coins: %coins%"
                      - "Bottom"
                  other:
                    lines:
                      - "No money here"
                """);
        assertEquals(1, DefaultsUpgrade.insertStarsLine(hud));
        assertEquals(List.of("My own top line", "<gold>Coins: %coins%", DefaultsUpgrade.STARS_LINE, "Bottom"),
                hud.getStringList("sidebars.main.lines"));
        assertEquals(List.of("No money here"), hud.getStringList("sidebars.other.lines"));
        // Already there: nothing changes.
        assertEquals(0, DefaultsUpgrade.insertStarsLine(hud));
    }
}
