package com.phuwmc.core.worlds;

import com.phuwmc.core.worlds.WorldFlags.Flag;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.StringReader;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldFlagsTest {

    @Test
    void everyFlagIsOnUnlessAWorldSwitchesItOff() {
        WorldFlags.Loaded l = WorldFlags.read(YamlConfiguration.loadConfiguration(new StringReader("""
                flags:
                  new-worlds: [falling-blocks, leaf-decay, fire]
                  worlds:
                    MyMap: [falling-blocks, Leaf_Decay, gravity]
                    plain: []
                """)));
        assertEquals(Set.of(Flag.FALLING_BLOCKS, Flag.LEAF_DECAY), l.off().get("mymap"));
        assertNull(l.off().get("plain"));
        assertEquals(EnumSet.of(Flag.FALLING_BLOCKS, Flag.LEAF_DECAY, Flag.FIRE), l.newWorlds());
        assertEquals(List.of("gravity"), l.unknown());
        WorldFlags flags = new WorldFlags();
        flags.use(l);
        assertEquals(Set.of(Flag.FALLING_BLOCKS, Flag.LEAF_DECAY), flags.off("MYMAP"));
        assertTrue(flags.off("another").isEmpty());
    }

    @Test
    void newWorldsStartWithFallingBlocksAndLeafDecayOff() {
        // The plugin's own file, and a server's file from before flags existed.
        WorldFlags.Loaded bundled = WorldFlags.read(YamlConfiguration.loadConfiguration(new File("src/main/resources/worlds.yml")));
        assertEquals(EnumSet.of(Flag.FALLING_BLOCKS, Flag.LEAF_DECAY), bundled.newWorlds());
        assertTrue(bundled.off().isEmpty(), "no existing world changes by itself");
        assertTrue(bundled.unknown().isEmpty());
        WorldFlags.Loaded old = WorldFlags.read(YamlConfiguration.loadConfiguration(new StringReader("title: Worlds\n")));
        assertEquals(EnumSet.of(Flag.FALLING_BLOCKS, Flag.LEAF_DECAY), old.newWorlds());
        WorldFlags.Loaded none = WorldFlags.read(YamlConfiguration.loadConfiguration(new StringReader("flags:\n  new-worlds: []\n")));
        assertTrue(none.newWorlds().isEmpty(), "[] = new worlds start like normal Minecraft");
    }

    @Test
    void theFileNamesEveryFlag() throws Exception {
        String text = java.nio.file.Files.readString(new File("src/main/resources/worlds.yml").toPath());
        for (Flag f : Flag.values()) {
            assertTrue(text.contains("#   " + f.id + " "), f.id + " is explained in worlds.yml");
            assertEquals(f, Flag.of(f.id));
        }
    }
}
