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

    @Test
    void theBundledChatColoursAreRealColoursAndFitTheShop() {
        List<String> warnings = new ArrayList<>();
        CosmeticsSettings s = CosmeticsSettings.parse(bundled(), bundled(), warnings);
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertEquals("none", s.first(Kind.CHAT).key());
        assertEquals(0, s.chatColors().get("none").price());
        assertEquals(Material.LIGHT_BLUE_DYE, s.chatColors().get("aqua").icon());
        assertEquals(Material.REDSTONE_BLOCK, s.chatColors().get("dark_red").icon());
        assertEquals(950, s.chatColors().get("aqua").price(), "forever");
        assertEquals(new CosmeticsSettings.ChatRental(100, 2), s.chatRental(), "or 100 coins for 2 days");
        assertTrue(s.chatRental().on());
        assertTrue(s.chatColors().size() - 1 <= CosmeticsModule.CHAT_SLOTS.length, "every colour has a place in the shop");
        for (String key : s.chatColors().keySet()) {
            assertTrue(key.equals("none") || net.kyori.adventure.text.format.NamedTextColor.NAMES.value(key) != null, key);
        }
    }

    @Test
    void aChatColourThatIsNotAMinecraftColourIsSkipped() {
        YamlConfiguration user = new YamlConfiguration();
        user.set("chat-colors.none.name", "None");
        user.set("chat-colors.rainbowish.name", "Nope");
        user.set("chat-colors.aqua.name", "AQUA");
        user.set("chat-colors.aqua.icon", "LIGHT_BLUE_DYE");
        user.set("chat-colors.aqua.price", 15);
        List<String> warnings = new ArrayList<>();
        CosmeticsSettings s = CosmeticsSettings.parse(user, bundled(), warnings);
        assertEquals(List.of("none", "aqua"), List.copyOf(s.chatColors().keySet()));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("rainbowish") && w.contains("not a Minecraft chat colour")), warnings.toString());
        assertEquals(15, s.chatColors().get("aqua").price());
    }

    @Test
    void theBundledHatsAndPetsAreAllInTheResourcePack() throws Exception {
        List<String> warnings = new ArrayList<>();
        CosmeticsSettings s = CosmeticsSettings.parse(bundled(), bundled(), warnings);
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertEquals("none", s.first(Kind.HAT).key());
        assertEquals("none", s.first(Kind.PET).key());
        assertEquals(28, s.hats().size());
        assertEquals(s.hats().size() - 1, s.hatModels().size(), "every hat but none has a model");
        assertEquals(PetRig.all().keySet(), s.petSpecs().keySet(), "every pet of the pack is for sale, and no other");
        try (var pack = new java.util.zip.ZipFile("pack/nano-games-pack.zip")) {
            for (String model : s.hatModels().values()) {
                for (String file : List.of("items/hat/" + model + ".json", "models/hat/" + model + ".json", "textures/item/hat/" + model + ".png")) {
                    assertNotNull(pack.getEntry("assets/nano/" + file), file + " is not in the pack: run pack/build.py");
                }
            }
            for (var pet : PetRig.all().entrySet()) {
                assertNotNull(pack.getEntry("assets/nano/items/pet/" + pet.getKey() + ".json"), pet.getKey());
                for (PetRig.Part part : pet.getValue().parts()) {
                    assertEquals(part.drawn(), pack.getEntry("assets/nano/items/pet/" + pet.getKey() + "/" + part.name() + ".json") != null, pet.getKey() + " " + part.name());
                }
            }
        }
        assertFalse(s.wear().hatsInGames(), "hats would give hiders and the Murderer away");
        assertFalse(s.wear().petsInGames());
        assertTrue(s.wear().seeOwnHat() && s.wear().onlyWithPack());
        assertEquals(3.0, s.wear().petFollow());
        assertEquals(12.0, s.wear().petTeleport());
    }

    @Test
    void aPetLooksWhereItIsTurnedAndStandsOnTheGround() {
        PetRig duck = PetRig.all().get("duckling");
        int head = duck.parts().stream().map(PetRig.Part::name).toList().indexOf("head");
        // Yaw 0 is south (z up), 90 is west (x down).
        var south = duck.pose(new PetRig.Motion(0, 0, 0, 0, 0)).get(head).at();
        assertTrue(south.z() > 0.02 && Math.abs(south.x()) < 0.01, south.toString());
        var west = duck.pose(new PetRig.Motion(90, 0, 0, 0, 0)).get(head).at();
        assertTrue(west.x() < -0.02 && Math.abs(west.z()) < 0.01, west.toString());
        for (PetRig rig : PetRig.all().values()) {
            for (var part : rig.pose(new PetRig.Motion(30, 1.2, 1, 3, 0))) {
                assertTrue(part == null || part.at().y() >= 0 && part.at().y() < 1.6, String.valueOf(part));
            }
            var still = rig.pose(new PetRig.Motion(0, 0, 0, 0, 0)).getFirst().at();
            assertTrue(rig.pose(new PetRig.Motion(0, 0, 0, 0, 0.5)).getFirst().at().y() > still.y() + 0.15, "it hops");
        }
    }

    @Test
    void legsOnEitherSideSwingTheOtherWay() {
        var m = new PetRig.Motion(0, Math.PI / 2, 1, 0, 0);
        assertEquals(-PetRig.moves("leg_a", m)[0], PetRig.moves("leg_b2", m)[0], 1e-4);
        assertEquals(PetRig.moves("leg_a2", m)[0], PetRig.moves("leg_a", m)[0], 1e-4);
        assertEquals(0, PetRig.moves("leg_a", new PetRig.Motion(0, 1, 0, 9, 0))[0], 1e-4, "standing still");
    }

    /** The file as it was in 3.113, on a server that has run that version: the way the owner's servers get 4.0. */
    @Test
    void aServersOwnFileGetsTheNewHatsAndPets() throws Exception {
        String before = java.nio.file.Files.readString(java.nio.file.Path.of("src/test/resources/cosmetics-3.113.yml"));
        String now = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/cosmetics.yml"));
        YamlConfiguration user = new YamlConfiguration();
        user.loadFromString(before);
        user.set("hats.none.name", "Bald");
        assertTrue(com.phuwmc.core.core.DefaultsUpgrade.customHats(user));
        var result = com.phuwmc.core.core.SettingsUpdater.update(user.saveToString(), now, before);
        assertNotNull(result.text(), result.skipped().toString());
        YamlConfiguration after = new YamlConfiguration();
        after.loadFromString(result.text());
        List<String> warnings = new ArrayList<>();
        CosmeticsSettings s = CosmeticsSettings.parse(after, bundled(), warnings);
        assertTrue(warnings.isEmpty(), warnings.toString());
        CosmeticsSettings fresh = CosmeticsSettings.parse(bundled(), bundled(), warnings);
        assertEquals(fresh.hats().keySet(), s.hats().keySet());
        assertEquals(fresh.hatModels(), s.hatModels());
        assertEquals(fresh.petSpecs(), s.petSpecs());
        assertEquals("Bald", s.first(Kind.HAT).name());
        assertEquals("none", s.first(Kind.PET).key());
        assertTrue(s.comingSoon().isEmpty() && s.wear().seeOwnHat() && s.wear().onlyWithPack());
        assertEquals(1.8, after.getDouble("wardrobe.walk-in"));
    }

    @Test
    void theOldPetsGoOnceAndWhatTheOwnerChangedStays() throws Exception {
        YamlConfiguration old = new YamlConfiguration();
        old.loadFromString("coming-soon: [hats, trails, pets]\npets:\n  none: {price: 0}\n  sheep: {mob: SHEEP, price: 300}\n  fox: {mob: FOX, price: 9}\n  snail: {mob: TURTLE, price: 800}\n"
                + "wear-options:\n  see-own-hat: false\n");
        assertTrue(com.phuwmc.core.core.DefaultsUpgrade.customHats(old));
        assertEquals(java.util.Set.of("none", "fox", "snail"), old.getConfigurationSection("pets").getKeys(false));
        assertEquals(List.of("trails"), old.getStringList("coming-soon"));
        assertTrue(old.getBoolean("wear-options.see-own-hat"));
        assertFalse(com.phuwmc.core.core.DefaultsUpgrade.customHats(old));
    }

    @Test
    void aKindIsComingSoonOnlyWhenTheFileSaysSo() {
        List<String> warnings = new ArrayList<>();
        // The bundled file, and a server's own file from before the setting existed (it has no coming-soon line).
        CosmeticsSettings s = CosmeticsSettings.parse(bundled(), bundled(), warnings);
        YamlConfiguration old = bundled();
        old.set("coming-soon", null);
        for (CosmeticsSettings each : List.of(s, CosmeticsSettings.parse(old, bundled(), warnings))) {
            assertTrue(each.comingSoon().isEmpty());
            assertFalse(each.soon(Kind.WIN) || each.soon(Kind.KILL) || each.soon(Kind.CAGE) || each.soon(Kind.CHAT) || each.soon(Kind.ARROW) || each.soon(Kind.TRAIL));
        }
        YamlConfiguration all = bundled();
        all.set("coming-soon", List.of());
        assertTrue(CosmeticsSettings.parse(all, bundled(), warnings).comingSoon().isEmpty(), "[] switches everything on");
        YamlConfiguration some = bundled();
        some.set("coming-soon", List.of("Chat-Colours", "pets", "capes"));
        CosmeticsSettings mixed = CosmeticsSettings.parse(some, bundled(), warnings);
        assertEquals(java.util.EnumSet.of(Kind.CHAT, Kind.PET), mixed.comingSoon());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("capes") && w.contains("not a kind of cosmetic")), warnings.toString());
    }

    @Test
    void aHatPieceSitsCentredOnTopOfTheHead() {
        CosmeticsSettings.HatPart brim = new CosmeticsSettings.HatPart(Material.BLACK_WOOL, true,
                new float[]{0, 0, 0}, new float[]{0.8f, 0.1f, 0.8f}, new float[]{0, 0, 0});
        org.bukkit.util.Transformation t = Hats.transform(brim);
        assertEquals(-0.4f, t.getTranslation().x(), 1e-5);
        assertEquals(0f, t.getTranslation().y(), 1e-5);
        assertEquals(-0.4f, t.getTranslation().z(), 1e-5);
        assertEquals(0.8f, t.getScale().x(), 1e-5);
        // A piece turned 45 degrees about y is still centred.
        CosmeticsSettings.HatPart turned = new CosmeticsSettings.HatPart(Material.GOLD_BLOCK, true,
                new float[]{0, 0.2f, 0}, new float[]{0.5f, 0.5f, 0.5f}, new float[]{0, 45, 0});
        org.bukkit.util.Transformation u = Hats.transform(turned);
        org.joml.Vector3f centre = new org.joml.Vector3f(0.5f, 0, 0.5f);
        u.getLeftRotation().transform(new org.joml.Vector3f(0.25f, 0, 0.25f), centre);
        centre.add(u.getTranslation());
        assertEquals(0f, centre.x(), 1e-5);
        assertEquals(0.2f, centre.y(), 1e-5);
        assertEquals(0f, centre.z(), 1e-5);
    }

    @Test
    void floatsReadAListOrOneNumber() {
        assertArrayEquals(new float[]{1f, 2f, 3f}, CosmeticsSettings.floats(List.of(1, 2, 3.0), 0f));
        assertArrayEquals(new float[]{0.5f, 0.5f, 0.5f}, CosmeticsSettings.floats(0.5, 0f));
        assertArrayEquals(new float[]{1f, 1f, 1f}, CosmeticsSettings.floats(null, 1f));
    }
}
