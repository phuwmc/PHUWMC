package com.phuwmc.core.arrows;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;

import static org.junit.jupiter.api.Assertions.*;

class ArrowsTest {

    private static ArrowsModule.Settings bundled() {
        return ArrowsModule.parse(YamlConfiguration.loadConfiguration(new File("src/main/resources/arrows.yml")));
    }

    @Test
    void theBundledSettingsMakeArrowsFasterInMinigames() {
        ArrowsModule.Settings s = bundled();
        assertTrue(s.enabled());
        assertFalse(s.everywhere(), "only in minigames by default");
        assertEquals(1.4, s.speed(0), 1e-9, "every bow shot is faster");
        assertEquals(1.68, s.speed(1), 1e-9);
        assertEquals(2.24, s.speed(3), 1e-9);
        assertEquals(2.5, s.speed(5), 1e-9, "capped at max-speed");
        assertTrue(s.speed(5) > s.speed(4) || s.speed(4) == s.max(), "more Power is never slower");
        assertEquals(1.3, s.thrown(), 1e-9);
        assertFalse(s.pearls());
        assertTrue(s.hits(), "snowballs and eggs hit players, server wide");
        assertEquals(0.4, s.hitKnockback(), 1e-9);
        assertEquals(0.0, s.hitDamage(), 1e-9);
        assertTrue(s.hitsInMinigames());
    }

    @Test
    void keepDamageCancelsTheExtraSpeedSDamage() {
        ArrowsModule.Settings s = bundled();
        // Minecraft multiplies damage by speed on hit; keep-damage divides it back out.
        for (int power = 0; power <= 5; power++) {
            double speed = s.speed(power);
            assertEquals(1.0, speed * s.damage(power, speed), 1e-9, "Power " + power);
        }
    }

    @Test
    void settingsAreKeptInRange() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString("""
                where: everywhere
                speed-per-power-level: 50
                base-speed: 0
                max-speed: 99
                keep-damage: false
                damage-per-power-level: 0.1
                skip-games: [TurfWars]
                """);
        ArrowsModule.Settings s = ArrowsModule.parse(y);
        assertTrue(s.everywhere());
        assertEquals(5, s.max(), 1e-9);
        assertEquals(0.2, s.base(), 1e-9);
        assertEquals(2, s.perLevel(), 1e-9);
        assertTrue(s.skipGames().contains("turfwars"));
        assertEquals(1.5, s.damage(5, 3.0), 1e-9, "no keep-damage: only the extra 10% a level");
    }
}
