package com.phuwmc.core.network;

import com.phuwmc.core.network.SharedSettings.Row;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class OwnVersionTest {

    @Test
    void aServersOwnVersionGoesBeforeTheSharedOne() {
        Map<String, Row> all = new LinkedHashMap<>();
        all.put("@games/afk.yml", new Row("own", "studio", false, null));
        all.put("@games/gone.yml", new Row("x", "studio", false, null));
        all.put("afk.yml", new Row("all", "lobby", false, null));
        all.put("games/sumo.yml", new Row("sumo", "lobby", false, null));
        Map<String, Row> games = SharedSettings.mine(all, "games"), lobby = SharedSettings.mine(all, "lobby");
        assertEquals("own", games.get("afk.yml").hash());
        assertEquals("@games/afk.yml", games.get("afk.yml").stored("afk.yml"));
        assertEquals("all", lobby.get("afk.yml").hash());
        assertEquals("afk.yml", lobby.get("afk.yml").stored("afk.yml"));
        assertEquals(Set.of("afk.yml", "games/sumo.yml"), games.keySet());
        assertEquals(Set.of("afk.yml", "games/sumo.yml"), lobby.keySet());
    }

    @Test
    void anOlderServerLeavesOwnVersionsAlone() {
        assertFalse(SharedSettings.isShared("@games/afk.yml", Set.of()));
        assertFalse(SharedSettings.isShared("@games/games/sumo.yml", Set.of()));
    }
}
