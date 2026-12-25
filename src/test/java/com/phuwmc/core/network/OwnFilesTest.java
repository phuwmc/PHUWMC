package com.phuwmc.core.network;

import com.phuwmc.core.network.SharedSettings.Row;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnFilesTest {

    @Test
    void hologramsTravelOnlyAsTheServersOwn() {
        Set<String> per = Set.of("holograms.yml", "spawn.yml"), own = Set.of("holograms.yml");
        assertTrue(SharedSettings.isOwn("holograms.yml", per));
        assertFalse(SharedSettings.isOwn("spawn.yml", per));
        assertFalse(SharedSettings.isOwn("boards.yml", per)); // the owner shares it with every server
        Map<String, Row> all = new LinkedHashMap<>();
        all.put("@games/holograms.yml", new Row("g", "games", false, null));
        all.put("@theme-3/tab.yml", new Row("t", "studio", false, null));
        all.put("holograms.yml", new Row("old", "lobby", false, null));
        all.put("tab.yml", new Row("tab", "lobby", false, null));
        assertEquals("g", SharedSettings.mine(all, "games", own).get("holograms.yml").hash());
        assertEquals("@games/holograms.yml", SharedSettings.mine(all, "games", own).get("holograms.yml").stored("holograms.yml"));
        assertEquals(Set.of("tab.yml"), SharedSettings.mine(all, "lobby", own).keySet());
        assertEquals("tab", SharedSettings.mine(all, "lobby", own).get("tab.yml").hash());
    }
}
