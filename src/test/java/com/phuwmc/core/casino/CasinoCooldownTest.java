package com.phuwmc.core.casino;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CasinoCooldownTest {

    @Test
    void aWaitStillRunningSurvivesARestartAndAFinishedOneIsDropped() throws Exception {
        UUID waiting = new UUID(0, 1), done = new UUID(0, 2);
        long now = 1_000_000L;
        String saved = CasinoModule.dumpCooldowns(Map.of(waiting, now + 43_200_000L, done, now - 5), now);
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(saved);
        assertEquals(Map.of(waiting, now + 43_200_000L), CasinoModule.readCooldowns(y, now + 1000));
        assertEquals(Map.of(), CasinoModule.readCooldowns(y, now + 43_200_001L));
    }
}
