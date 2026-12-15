package com.phuwmc.core.cosmetics;

import com.phuwmc.core.cosmetics.CosmeticsSettings.Kind;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CosmeticsSettingsTest {

    private static YamlConfiguration bundled() {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/cosmetics.yml"));
    }

    @Test
    void theBundledFileHasTheMockupsEffectsAndCages() {
        List<String> warnings = new ArrayList<>();
        CosmeticsSettings s = CosmeticsSettings.parse(bundled(), bundled(), warnings);
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertEquals(List.of("fireworks", "lightning", "firework-show", "totem", "helix", "dragon"), List.copyOf(s.winEffects().keySet()));
        assertEquals(List.of(0L, 500L, 800L, 1000L, 1500L, 2500L), s.winEffects().values().stream().map(CosmeticsSettings.Cosmetic::price).toList());
        assertEquals(List.of("none", "blood", "hearts", "flames", "souls", "confetti", "lightning", "explosion", "ender"),
                List.copyOf(s.killEffects().keySet()));
        assertEquals("none", s.first(Kind.KILL).key());
        assertTrue(CosmeticsSettings.KILL_EFFECTS.containsAll(s.killEffects().keySet()));
        assertEquals(List.of("glass", "tinted", "ice", "honey", "slime", "amethyst", "gold"), List.copyOf(s.cages().keySet()));
        assertEquals(0, s.cages().get("glass").price());
        assertEquals(400, s.cages().get("ice").price());
        assertEquals(Material.PACKED_ICE, s.cages().get("ice").block());
        assertEquals(Material.PACKED_ICE, s.cages().get("ice").icon(), "a cage's icon is its block");
        assertEquals("fireworks", s.first(Kind.WIN).key());
        assertEquals("glass", s.first(Kind.CAGE).key());
        assertTrue(CosmeticsSettings.EFFECTS.containsAll(s.winEffects().keySet()));
        assertTrue(s.winEffects().size() <= 9 && s.killEffects().size() <= 9 && s.cages().size() <= 9, "each page shows one row");
    }

    @Test
    void theBundledFileHasThirtyTrailsAndNone() {
        List<String> warnings = new ArrayList<>();
        CosmeticsSettings s = CosmeticsSettings.parse(bundled(), bundled(), warnings);
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertEquals(31, s.trails().size());
        assertEquals("none", s.first(Kind.TRAIL).key());
        assertEquals(0, s.trails().get("none").price());
        assertEquals(CosmeticsSettings.TRAILS, s.trails().keySet(), "every built-in trail is in the bundled file, and nothing else");
        // Every trail but "none" has a way to be drawn.
        for (String key : s.trails().keySet()) {
            assertTrue(key.equals("none") || Trails.STYLES.containsKey(key), key);
        }
        assertEquals(CosmeticsSettings.TRAILS.size() - 1, Trails.STYLES.size());
        // Four rarities by price.
        assertEquals(java.util.Set.of(300L, 800L, 1500L, 2500L),
                new java.util.HashSet<>(s.trails().values().stream().filter(c -> c.price() > 0).map(CosmeticsSettings.Cosmetic::price).toList()));
        assertFalse(s.trailOptions().inGames(), "trails don't show inside games unless the owner allows it");
        assertEquals(48, s.trailOptions().range());
        assertEquals(2, s.trailOptions().everyTicks());
    }

    @Test
    void anUnknownTrailIsSkipped() throws Exception {
        YamlConfiguration user = new YamlConfiguration();
        user.loadFromString("""
                trails:
                  none:
                    name: None
                    price: 0
                  lasers:
                    name: Lasers
                    price: 10
                  flame:
                    name: Hot
                    icon: BLAZE_POWDER
                    price: 5
                """);
        List<String> warnings = new ArrayList<>();
        CosmeticsSettings s = CosmeticsSettings.parse(user, bundled(), warnings);
        assertEquals(List.of("none", "flame"), List.copyOf(s.trails().keySet()));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("trails.lasers")), warnings.toString());
    }

    @Test
    void unknownEffectsAndBadBlocksAreSkipped() throws Exception {
        YamlConfiguration user = new YamlConfiguration();
        user.loadFromString("""
                win-effects:
                  confetti:
                    name: Confetti
                    price: 10
                  lightning:
                    name: Zap
                    icon: NOT_AN_ITEM
                    price: -5
                cages:
                  air:
                    block: AIR
                  wood:
                    name: Wood
                    block: OAK_PLANKS
                    price: 50
                """);
        List<String> warnings = new ArrayList<>();
        CosmeticsSettings s = CosmeticsSettings.parse(user, bundled(), warnings);
        assertEquals(List.of("lightning"), List.copyOf(s.winEffects().keySet()));
        assertEquals("Zap", s.winEffects().get("lightning").name());
        assertEquals(Material.PAPER, s.winEffects().get("lightning").icon());
        assertEquals(0, s.winEffects().get("lightning").price());
        assertEquals(List.of("wood"), List.copyOf(s.cages().keySet()));
        assertEquals(4, warnings.size(), warnings.toString());
    }

    @Test
    void flagNames() {
        assertEquals("cosmetic:win:lightning", CosmeticsModule.owned(Kind.WIN, "lightning"));
        assertEquals("cosmetic-chosen:cage:", CosmeticsModule.chosenPrefix(Kind.CAGE));
        assertFalse(CosmeticsModule.chosenPrefix(Kind.WIN).startsWith("cosmetic:"), "picks are never mistaken for purchases");
    }
}
