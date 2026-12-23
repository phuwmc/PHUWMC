package com.phuwmc.core.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Shared chat has no server name in front, unless the owner wrote their own. */
class ChatTagUpgradeTest {

    private static YamlConfiguration yml(String path) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/" + path));
    }

    @Test
    void theOldDefaultGoesAndAnOwnTagStays() {
        YamlConfiguration old = yml("upgrades/no-chat-tag/config.yml");
        YamlConfiguration untouched = yml("upgrades/no-chat-tag/config.yml");
        assertEquals(1, DefaultsUpgrade.upgrade(untouched, old, yml("config.yml")));
        assertEquals("", untouched.getString("network.chat-tag"));

        YamlConfiguration own = new YamlConfiguration();
        own.set("network.chat-tag", "<gray><server> ");
        assertEquals(0, DefaultsUpgrade.upgrade(own, old, yml("config.yml")));
        assertEquals("<gray><server> ", own.getString("network.chat-tag"));
    }
}
