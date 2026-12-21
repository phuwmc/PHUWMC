package com.phuwmc.core.minigames;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ArenaPacksTest {

    private static final String ARENA = """
            game: sumo
            enabled: true
            corner1:
              world: testworld
              x: 10.5
              y: 64.0
              z: -3.25
              yaw: 90.0
              pitch: 0.0
            corner2:
              world: testworld
              x: 20.0
              y: 70.0
              z: 5.0
              yaw: 0.0
              pitch: 0.0
            points:
              spawn:
                '1':
                  world: testworld
                  x: 12.5
                  y: 65.0
                  z: 0.5
                  yaw: -45.0
                  pitch: 10.0
            """;

    @Test
    void aPackHoldsTheArenaAndItsBlocksAndReadsBackTheSame() throws IOException {
        byte[] blocks = {1, 2, 3, 4, 5};
        ArenaPacks.Pack p = new ArenaPacks.Pack("Ring", "sumo", "testworld", 10, 64, -4, ARENA.getBytes(StandardCharsets.UTF_8), blocks);
        ArenaPacks.Pack back = ArenaPacks.unzip(ArenaPacks.zip(p));
        assertEquals("Ring", back.name());
        assertEquals("sumo", back.game());
        assertEquals("testworld", back.world());
        assertEquals(10, back.minX());
        assertEquals(64, back.minY());
        assertEquals(-4, back.minZ());
        assertArrayEquals(blocks, back.blocks());
        assertEquals(ARENA, new String(back.arena(), StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> ArenaPacks.unzip(new byte[]{1, 2, 3}), "any other file is refused");
    }

    @Test
    void unpackedSomewhereElseEveryPlaceMovesTogether() throws IOException {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new StringReader(ArenaPacks.moved(ARENA, "games", 100, -4, 1000)));
        assertEquals("sumo", y.getString("game"));
        assertEquals("games", y.getString("corner1.world"));
        assertEquals(110.5, y.getDouble("corner1.x"));
        assertEquals(60.0, y.getDouble("corner1.y"));
        assertEquals(996.75, y.getDouble("corner1.z"));
        assertEquals("games", y.getString("points.spawn.1.world"));
        assertEquals(112.5, y.getDouble("points.spawn.1.x"));
        assertEquals(1000.5, y.getDouble("points.spawn.1.z"));
        assertEquals(-45.0, y.getDouble("points.spawn.1.yaw"), "which way a player faces is kept");
        // Where it was: nothing changes but the file's own formatting.
        YamlConfiguration same = YamlConfiguration.loadConfiguration(new StringReader(ArenaPacks.moved(ARENA, "testworld", 0, 0, 0)));
        assertEquals(10.5, same.getDouble("corner1.x"));
        assertEquals(-3.25, same.getDouble("corner1.z"));
    }
}
