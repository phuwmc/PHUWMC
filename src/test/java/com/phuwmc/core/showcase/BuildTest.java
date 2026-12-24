package com.phuwmc.core.showcase;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildTest {

    @Test
    void aBuildComesBackAsItWas() throws IOException {
        Build b = new Build(5, 9, 7);
        for (int x = 0; x < 5; x++) {
            for (int z = 0; z < 7; z++) {
                b.set(x, 0, z, "minecraft:grass_block[snowy=false]");
            }
        }
        b.set(4, 3, 6, "minecraft:oak_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]");
        assertEquals(4, b.height());
        Build again = Build.read(b.trimmed().bytes());
        assertEquals(4, again.sizeY);
        for (int x = 0; x < 5; x++) {
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 7; z++) {
                    assertEquals(b.get(x, y, z), again.get(x, y, z));
                }
            }
        }
        assertEquals(0, new Build(3, 3, 3).height());
    }

    @Test
    void aDamagedOneIsRefused() throws IOException {
        byte[] good = new Build(3, 3, 3).bytes();
        assertThrows(IOException.class, () -> Build.read(Arrays.copyOf(good, good.length / 2)));
        assertThrows(IOException.class, () -> Build.read(new byte[]{1, 2, 3}));
        assertThrows(IllegalArgumentException.class, () -> new Build(1000, 1000, 1000));
    }

    @Test
    void whatCouldHurtTheLobbyIsLeftOut() {
        for (String bad : new String[]{"minecraft:lava[level=0]", "minecraft:fire", "minecraft:nether_portal[axis=x]", "minecraft:end_gateway", "minecraft:command_block", "minecraft:spawner", "minecraft:tnt[unstable=false]"}) {
            assertFalse(ShowcaseModule.safe(bad), bad);
        }
        for (String good : new String[]{"minecraft:stone", "minecraft:water[level=0]", "minecraft:campfire[lit=true]", "minecraft:magma_block"}) {
            assertTrue(ShowcaseModule.safe(good), good);
        }
    }
}
