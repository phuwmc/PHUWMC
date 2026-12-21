package com.phuwmc.core.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TestServerTest {

    private static CoreSettings settings(boolean test) {
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        YamlConfiguration user = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        user.set("test-server", test);
        user.set("storage.type", "mysql");
        user.set("storage.host", "db.example.com");
        user.set("storage.database", "s1_games");
        user.set("storage.user", "u1");
        user.set("network.enabled", true);
        user.set("network.this-server", "test");
        List<String> warnings = new ArrayList<>();
        CoreSettings s = CoreSettings.from(new Cfg("config.yml", user, bundled, warnings::add));
        assertTrue(warnings.isEmpty(), warnings.toString());
        return s;
    }

    @Test
    void aTestServerKeepsItsOwnDataAndStaysOutOfTheNetwork() {
        CoreSettings test = settings(true);
        assertTrue(test.testServer());
        assertFalse(test.storage().mysql(), "its player data is its own data/phuwmc.db, whatever storage says");
        assertFalse(test.network().enabled(), "no shared chat, settings or player data");
        assertTrue(test.networkStorage().mysql(), "the network's database is still known, for arena packs");
        assertEquals("s1_games", test.networkStorage().database());
    }

    @Test
    void anOrdinaryServerIsUnchangedAndTheShippedFileIsNotATestServer() {
        CoreSettings real = settings(false);
        assertFalse(real.testServer());
        assertTrue(real.storage().mysql());
        assertTrue(real.network().enabled());
        YamlConfiguration bundled = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        assertFalse(bundled.getBoolean("test-server", true), "test-server: false is in the shipped config.yml");
    }
}
