package com.phuwmc.core.inventories;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WorldGroupsTest {

    @Test
    void worldsFindTheirGroup() {
        Map<String, List<String>> g = new LinkedHashMap<>();
        g.put("Survival", List.of("world*"));
        g.put("lobby", List.of("world_lobby", "Hub"));
        WorldGroups groups = new WorldGroups(g);
        assertEquals("survival", groups.of("world"));
        assertEquals("survival", groups.of("world_nether"));
        assertEquals("lobby", groups.of("world_lobby"), "an exact name wins over a pattern in an earlier group");
        assertEquals("lobby", groups.of("hub"), "names match whatever their case");
        assertEquals("default", groups.of("arenas"), "a world in no group is in default");
        assertEquals("default", new WorldGroups(Map.of()).of("world"));
    }
}
