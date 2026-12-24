package com.phuwmc.core.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PicturesTest {

    private static final List<String> GAMES = List.of("pillars", "sumo", "turfwars", "buildbattle", "ctw", "tag", "blockparty", "ladder", "sniper", "murder", "hunters", "hide",
            "colourrun", "territory", "trivia", "trytodeath", "slimewalls", "sabotage", "snowdown");

    @Test
    void thePackHasEveryPictureThePluginAsksFor() throws Exception {
        List<String> names = new ArrayList<>(List.of("coin", Pictures.tag("bt", "x"), Pictures.tag("x", "Beta Tester"), Pictures.tag("booster", "x"), Pictures.tag("event", "x")));
        for (String rank : List.of("Manager", "Staff", "Patron", "Guest")) {
            names.add("rank_" + Pictures.rank("x", rank));
            names.add("rank_icon_" + Pictures.rank("x", rank));
        }
        GAMES.forEach(g -> List.of("bronze", "silver", "gold", "diamond").forEach(t -> names.add(Pictures.mastery(g, t))));
        // The tags players earn, by the names in cosmetics.yml (beta is there already).
        var earned = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(new java.io.File("src/main/resources/cosmetics.yml")).getConfigurationSection("tags.earned");
        earned.getKeys(false).stream().filter(id -> !id.equals("beta")).forEach(id -> names.add("tag_" + id.replace('-', '_')));
        try (ZipFile zip = new ZipFile("pack/nano-games-pack.zip")) {
            JsonObject lang = json(zip, "assets/nano/lang/en_us.json");
            Set<String> drawn = new HashSet<>();
            for (var p : json(zip, "assets/minecraft/font/default.json").getAsJsonArray("providers")) {
                JsonObject o = p.getAsJsonObject();
                assertTrue(drawn.add(o.getAsJsonArray("chars").get(0).getAsString()), "one character, one picture");
                String file = o.get("file").getAsString().replace("nano:font/", "");
                assertArrayEquals(Files.readAllBytes(Path.of("pack/pictures", file)), zip.getInputStream(zip.getEntry("assets/nano/textures/font/" + file)).readAllBytes(),
                        file + " is not the one in pack/pictures: run python3 pack/build.py");
            }
            assertEquals(names.size(), drawn.size());
            for (String name : names) {
                String text = lang.get("nano." + name).getAsString();
                assertTrue(text.startsWith("§f") && drawn.contains(text.substring(2)), name);
                assertEquals(text + " ", lang.get("nano." + name + ".s").getAsString());
            }
            assertNotNull(zip.getEntry("pack.mcmeta"));
        }
    }

    private static JsonObject json(ZipFile zip, String path) throws Exception {
        return JsonParser.parseString(new String(zip.getInputStream(zip.getEntry(path)).readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static List<TranslatableComponent> pictures(Component c) {
        List<TranslatableComponent> out = new ArrayList<>();
        if (c instanceof TranslatableComponent t) {
            out.add(t);
        }
        c.children().forEach(child -> out.addAll(pictures(child)));
        return out;
    }

    @Test
    void withoutThePackThereAreWords() {
        List<Pictures.Part> parts = List.of(new Pictures.Part("mastery_sumo", "<#6FA0F0>Sumo Master", "Sumo Master"), new Pictures.Part("tag_bt", "<#2F8FE5>Build Team", "Build Team"),
                new Pictures.Part("rank_manager", "<#EE3F8E><bold>ADMIN</bold></#EE3F8E>", ""));
        Component row = Text.parse(Pictures.row(parts, true) + "<red>Phuw");
        assertEquals("Sumo Master Build Team ADMIN Phuw", Text.plain(row));
        assertEquals(List.of("nano.mastery_sumo", "nano.tag_bt", "nano.rank_manager.s"), pictures(row).stream().map(TranslatableComponent::key).toList(),
                "pictures stand together, and only the last has a space after it");
    }

    @Test
    void whatHasNoWordsLeavesNoGapWithoutThePack() {
        Component row = Text.parse(Pictures.row(List.of(new Pictures.Part("rank_guest", "", "")), true) + "Newbie");
        assertEquals("Newbie", Text.plain(row));
        assertEquals("", pictures(row).get(0).fallback());
        assertEquals("", Pictures.row(List.of(), true));
    }

    @Test
    void wordsAndPicturesMix() {
        String row = Pictures.row(List.of(new Pictures.Part("tag_bt", "It's <red>BT", ""), new Pictures.Part(null, "<red>VIP</red>", ""), new Pictures.Part("rank_patron", "PATRON", "")), false);
        assertEquals("It's BT VIP PATRON", Text.plain(Text.parse(row)));
        assertEquals(List.of("nano.tag_bt.s", "nano.rank_patron"), pictures(Text.parse(row)).stream().map(TranslatableComponent::key).toList());
    }

    @Test
    void ranksAreFoundByNameThenId() {
        assertEquals("manager", Pictures.rank("owner", "Manager"));
        assertEquals("staff", Pictures.rank("mod", "Helper"));
        assertNull(Pictures.rank("vip", "VIP"));
    }

    @Test
    void theCoinIsThePacksUntilTheOwnerChoosesAnother() {
        Component coin = Text.parse("<coin> 5");
        assertEquals("⛃ 5", Text.plain(coin));
        assertEquals("nano.coin", pictures(coin).get(0).key());
        assertEquals("<red>$</red>", Pictures.coin("<red>$</red>"));
    }
}
