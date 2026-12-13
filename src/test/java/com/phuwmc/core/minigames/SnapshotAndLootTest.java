package com.phuwmc.core.minigames;

import com.phuwmc.core.minigames.framework.ArenaSnapshot;
import com.phuwmc.core.minigames.pillars.LootTable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SnapshotAndLootTest {

    /** A box past the old 16,000,000 limit used to save and then fail to load, which switched the arena off. */
    @Test
    void aBoxAsBigAsTheOwnersComesBackFromDisk(@TempDir Path dir) throws Exception {
        ArenaSnapshot.Builder b = new ArenaSnapshot.Builder("arenas", 0, 0, 0, 397, 151, 395);
        b.set(0, 0, 0, "minecraft:air");
        b.set(396, 150, 394, "minecraft:stone");
        java.io.File f = dir.resolve("arenas/Big.blocks").toFile();
        b.build().write(f);
        ArenaSnapshot back = ArenaSnapshot.read(f);
        assertEquals(397 * 151 * 395, back.volume());
        assertEquals("minecraft:stone", back.at(396, 150, 394));
        assertEquals("minecraft:air", back.at(5, 5, 5));
    }

    /** A copy saved before a corner was moved can't put the arena back, so it has to be told apart cheaply. */
    @Test
    void aSavedCopyFitsOnlyTheBoxItWasSavedFor(@TempDir Path dir) throws Exception {
        ArenaSnapshot.Builder b = new ArenaSnapshot.Builder("arenas", -3, 60, 5, 7, 20, 9);
        b.set(-3, 60, 5, "minecraft:stone");
        java.io.File f = dir.resolve("arenas/Fit.blocks").toFile();
        b.build().write(f);
        com.phuwmc.core.minigames.framework.Arena a = new com.phuwmc.core.minigames.framework.Arena("Fit", "buildbattle");
        a.corner1(new com.phuwmc.core.minigames.framework.Pos("arenas", -3, 60, 5, 0f, 0f));
        a.corner2(new com.phuwmc.core.minigames.framework.Pos("arenas", 3, 79, 13, 0f, 0f));
        assertTrue(ArenaSnapshot.fits(f, a));
        assertTrue(ArenaSnapshot.read(f).matches(a));
        // A corner is moved one block: the copy is for the old box.
        a.corner2(new com.phuwmc.core.minigames.framework.Pos("arenas", 3, 79, 14, 0f, 0f));
        assertFalse(ArenaSnapshot.fits(f, a));
        // No file, and a file that isn't a copy at all.
        assertFalse(ArenaSnapshot.fits(dir.resolve("arenas/None.blocks").toFile(), a));
        java.io.File junk = dir.resolve("arenas/Junk.blocks").toFile();
        java.nio.file.Files.writeString(junk.toPath(), "not a snapshot");
        assertFalse(ArenaSnapshot.fits(junk, a));
    }

    @Test
    void aBoxTooBigToReadBackCantBeSavedEither() {
        assertThrows(IllegalArgumentException.class, () -> new ArenaSnapshot.Builder("arenas", 0, 0, 0, 400, 320, 400));
    }

    @Test
    void aSnapshotComesBackExactlyFromDisk(@TempDir Path dir) throws Exception {
        ArenaSnapshot.Builder b = new ArenaSnapshot.Builder("arenas", -3, 60, 5, 7, 20, 9);
        Random r = new Random(7);
        String[] kinds = {"minecraft:air", "minecraft:stone", "minecraft:oak_stairs[facing=north,half=bottom]", "minecraft:water[level=0]"};
        Map<String, String> expected = new HashMap<>();
        for (int x = -3; x < 4; x++) {
            for (int z = 5; z < 14; z++) {
                for (int y = 60; y < 80; y++) {
                    String kind = r.nextInt(10) < 7 ? kinds[0] : kinds[1 + r.nextInt(3)];
                    b.set(x, y, z, kind);
                    expected.put(x + "," + y + "," + z, kind);
                }
            }
        }
        ArenaSnapshot s = b.build();
        File f = dir.resolve("arenas/Sky.blocks").toFile();
        s.write(f);
        ArenaSnapshot back = ArenaSnapshot.read(f);
        assertEquals(7 * 20 * 9, back.volume());
        assertEquals("arenas", back.world);
        assertEquals(4, back.palette().size());
        for (Map.Entry<String, String> e : expected.entrySet()) {
            String[] p = e.getKey().split(",");
            assertEquals(e.getValue(), back.at(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])), e.getKey());
        }
        assertTrue(f.length() < 2000, "run-length + gzip keeps it small: " + f.length());
        Files.writeString(dir.resolve("arenas/Bad.blocks"), "not a snapshot");
        assertThrows(java.io.IOException.class, () -> ArenaSnapshot.read(dir.resolve("arenas/Bad.blocks").toFile()));
    }

    @Test
    void lootEntriesAreReadAndBadOnesExplained() {
        List<String> problems = new ArrayList<>();
        assertEquals(new LootTable.Entry("OAK_PLANKS", 8, 16, 3), LootTable.parse("oak_planks 8-16 weight=3", problems));
        assertEquals(new LootTable.Entry("ENDER_PEARL", 1, 1, 1), LootTable.parse("minecraft:ender_pearl", problems));
        assertEquals(new LootTable.Entry("TNT", 2, 2, 1), LootTable.parse("TNT 2", problems));
        assertTrue(problems.isEmpty());
        assertNull(LootTable.parse("TNT lots", problems));
        assertNull(LootTable.parse("TNT 5-2", problems));
        assertNull(LootTable.parse("TNT 0", problems));
        assertEquals(3, problems.size());
        assertTrue(LootTable.alwaysBanned("COMMAND_BLOCK") && LootTable.alwaysBanned("BARRIER") && LootTable.alwaysBanned("ZOMBIE_SPAWN_EGG")
                && LootTable.alwaysBanned("REPEATING_COMMAND_BLOCK") && !LootTable.alwaysBanned("TNT"));
    }

    @Test
    void rollsFollowTheWeightsAndAmounts() {
        LootTable table = new LootTable(List.of(
                new LootTable.Category("blocks", 75, List.of(new LootTable.Entry("OAK_PLANKS", 8, 16, 1))),
                new LootTable.Category("rare", 25, List.of(new LootTable.Entry("ENDER_PEARL", 1, 1, 3), new LootTable.Entry("TNT", 1, 2, 1))),
                new LootTable.Category("off", 0, List.of(new LootTable.Entry("DIAMOND", 1, 1, 1))),
                new LootTable.Category("empty", 50, List.of())));
        assertEquals(2, table.categories().size(), "categories with no weight or no items are left out");
        Random r = new Random(42);
        Map<String, Integer> seen = new HashMap<>();
        for (int i = 0; i < 20000; i++) {
            LootTable.Roll roll = table.roll(r);
            assertNotNull(roll);
            seen.merge(roll.item(), 1, Integer::sum);
            if (roll.item().equals("OAK_PLANKS")) {
                assertTrue(roll.amount() >= 8 && roll.amount() <= 16);
            }
        }
        assertEquals(0.75, seen.get("OAK_PLANKS") / 20000.0, 0.02);
        assertEquals(0.1875, seen.get("ENDER_PEARL") / 20000.0, 0.02);
        assertEquals(0.0625, seen.get("TNT") / 20000.0, 0.02);
        assertNull(seen.get("DIAMOND"));
        assertTrue(new LootTable(List.of()).isEmpty());
        assertNull(new LootTable(List.of()).roll(r));
    }
}
