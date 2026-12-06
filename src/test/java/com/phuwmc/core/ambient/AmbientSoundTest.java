package com.phuwmc.core.ambient;

import com.phuwmc.core.core.Cfg;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AmbientSoundTest {

    private static final YamlConfiguration BUNDLED =
            YamlConfiguration.loadConfiguration(new File("src/main/resources/ambient-sounds.yml"));

    @Test
    void bundledFileLoadsWithoutWorldGuard() {
        List<String> warnings = new ArrayList<>();
        List<AmbientSound> list = AmbientSound.readAll(new Cfg("ambient-sounds.yml", BUNDLED, BUNDLED, warnings::add));
        // The switched-off region example is skipped quietly when WorldGuard isn't there.
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertEquals(List.of("spawn-birds", "night-crickets"), list.stream().map(AmbientSound::id).toList());
        assertNull(list.getFirst().region());
    }

    @Test
    void anEnabledRegionSoundWithoutWorldGuardIsSkippedWithAWarning() throws Exception {
        YamlConfiguration user = new YamlConfiguration();
        user.loadFromString("""
                sounds:
                  wind:
                    world: world
                    region: spawn
                    sound: minecraft:item.elytra.flying
                """);
        List<String> warnings = new ArrayList<>();
        List<AmbientSound> list = AmbientSound.readAll(new Cfg("ambient-sounds.yml", user, BUNDLED, warnings::add));
        assertTrue(list.isEmpty());
        assertEquals(1, warnings.size());
        assertTrue(warnings.getFirst().contains("needs WorldGuard"), warnings.toString());
    }
}
