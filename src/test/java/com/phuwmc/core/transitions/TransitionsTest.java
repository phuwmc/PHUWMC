package com.phuwmc.core.transitions;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;

import static org.junit.jupiter.api.Assertions.*;

class TransitionsTest {

    private static TransitionsModule.Settings bundled() {
        return TransitionsModule.parse(YamlConfiguration.loadConfiguration(new File("src/main/resources/teleport-fade.yml")));
    }

    @Test
    void commandAndPluginTeleportsFadeWhenFarOrToAnotherWorld() {
        TransitionsModule.Settings s = bundled();
        assertTrue(s.enabled());
        assertTrue(s.applies("COMMAND", 100));
        assertTrue(s.applies("PLUGIN", -1), "another world always fades");
        assertFalse(s.applies("COMMAND", 5), "a short hop doesn't");
        assertFalse(s.applies("ENDER_PEARL", 100));
        assertEquals(6, s.fadeOut());
        assertEquals(8, s.hold());
        assertEquals(12, s.fadeIn());
    }

    @Test
    void offMeansNoFade() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("enabled", false);
        assertFalse(TransitionsModule.parse(y).applies("COMMAND", 100));
    }
}
