package com.phuwmc.core.launchpads;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SlimeSectionUpgradeTest {

    private static String bundled() throws Exception {
        return Files.readString(Path.of("src/main/resources/launchpads.yml"));
    }

    @Test
    void anOlderFileGetsTheSlimeSettingsAtTheEndOnce() throws Exception {
        String bundled = bundled();
        String old = bundled.substring(0, bundled.indexOf(SlimeSectionUpgrade.MARKER)).replace("up: ", "up: 9 # mine, was ");
        String updated = SlimeSectionUpgrade.withSlimeSection(old, bundled);
        assertNotNull(updated);
        assertTrue(updated.startsWith(old), "nothing already in the file changes");
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(updated);
        assertTrue(y.getBoolean("slime.enabled"));
        assertEquals("SLIME_BLOCK", y.getString("slime.block"));
        assertEquals("happy_villager", y.getString("slime.particles.particle"));
        assertNull(SlimeSectionUpgrade.withSlimeSection(updated, bundled), "a file that has slime: is left alone");
    }

    @Test
    void aBrokenFileIsNotTouched() throws Exception {
        assertNull(SlimeSectionUpgrade.withSlimeSection("enabled: [oops", bundled()));
    }
}
