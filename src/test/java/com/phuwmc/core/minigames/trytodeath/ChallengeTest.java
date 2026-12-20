package com.phuwmc.core.minigames.trytodeath;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChallengeTest {

    private static Challenge magma(String points) {
        return new Challenge("magma", "MAGMA", "", 16, Set.of("hot_floor"), Set.of(Material.MAGMA_BLOCK), Set.of(), 0, false, false,
                List.of(), false, false, Set.of(Material.MAGMA_BLOCK), points);
    }

    @Test
    void onlyPlayedWhereItsBlocksAndPointsAre() {
        assertTrue(magma("").playable(Set.of(Material.MAGMA_BLOCK, Material.STONE), Set.of()));
        assertFalse(magma("").playable(Set.of(Material.STONE), Set.of()), "no magma built");
        assertFalse(magma("anvil").playable(Set.of(Material.MAGMA_BLOCK), Set.of()), "no anvil point");
        assertTrue(magma("anvil").playable(Set.of(Material.MAGMA_BLOCK), Set.of("anvil")));
    }

    @Test
    void eachRoundIsShorterDownToTheShortest() {
        Challenge c = magma("");
        assertEquals(16, c.secondsIn(1, 1, 6));
        assertEquals(12, c.secondsIn(5, 1, 6));
        assertEquals(6, c.secondsIn(40, 1, 6));
    }

    @Test
    void everyBundledChallengeHasSomethingToDo() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File("src/main/resources/games/trytodeath.yml"));
        var s = y.getConfigurationSection("challenges");
        assertTrue(s.getKeys(false).size() >= 15, "the brief's challenges: " + s.getKeys(false));
        for (String id : s.getKeys(false)) {
            var c = s.getConfigurationSection(id);
            boolean something = !c.getStringList("damage").isEmpty() || !c.getStringList("touch").isEmpty() || !c.getStringList("eat").isEmpty()
                    || c.getDouble("underwater-seconds") > 0 || c.getBoolean("void") || c.getBoolean("lightning");
            assertTrue(something, id);
            assertFalse(c.getString("title", "").isBlank(), id + " has a title");
        }
    }
}
