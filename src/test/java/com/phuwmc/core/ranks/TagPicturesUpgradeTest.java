package com.phuwmc.core.ranks;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class TagPicturesUpgradeTest {

    @TempDir
    Path dir;

    private YamlConfiguration upgraded(String text) throws Exception {
        Path file = dir.resolve("ranks.yml");
        Files.writeString(file, text);
        RanksUpgrade.apply(file.toFile(), Logger.getAnonymousLogger());
        return YamlConfiguration.loadConfiguration(file.toFile());
    }

    private static final String RANKS = "ranks:\n  owner:\n    display-name: \"&dManager\"\n    name-color: red\n  vip:\n    display-name: VIP\n    name-color: aqua\n";

    @Test
    void ranksGetTheirColourByNameAndOthersAreLeftAlone() throws Exception {
        YamlConfiguration y = upgraded(RANKS + "tags:\n  bt:\n    name: Builders\n    display: BT\n");
        assertEquals("#EE3F8E", y.getString("ranks.owner.name-color"));
        assertEquals("aqua", y.getString("ranks.vip.name-color"));
        assertEquals("BT", y.getString("tags.bt.display"));
        assertEquals("Booster", y.getString("tags.booster.name"));
        // Once: what the owner changes afterwards stays.
        y.set("ranks.owner.name-color", "gold");
        assertEquals("gold", upgraded(y.saveToString()).getString("ranks.owner.name-color"));
    }

    @Test
    void aFileWithoutTagsKeepsTheShippedOnes() throws Exception {
        assertFalse(upgraded(RANKS).contains("tags"));
    }
}
