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
        List<String> names = new ArrayList<>(List.of("coin", "fade", Pictures.tag("bt", "x"), Pictures.tag("x", "Beta Tester"), Pictures.tag("event", "x")));
        for (String rank : List.of("Manager", "Staff", "Patron", "Guest")) {
            names.add("rank_" + Pictures.rank("x", rank));
            names.add("rank_icon_" + Pictures.rank("x", rank));
        }
        GAMES.forEach(g -> List.of("bronze", "silver", "gold", "diamond").forEach(t -> names.add(Pictures.mastery(g, t))));
        // The tags players earn, by the names in cosmetics.yml (beta is there already).
        var earned = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(new java.io.File("src/main/resources/cosmetics.yml")).getConfigurationSection("tags.earned");
        earned.getKeys(false).stream().filter(id -> !id.equals("beta")).forEach(id -> names.add("tag_" + id.replace('-', '_')));
        // What the scoreboards ask for (ScoreboardsTest has the other way round), and every team and role.
        names.addAll(Files.readAllLines(Path.of("pack/pictures.txt")).stream().filter(n -> n.startsWith("title_") || n.startsWith("label_") || n.startsWith("tab_")).toList());
        for (String role : List.of("red", "blue", "hunter", "murderer", "seeker", "saboteur", "detective", "runner", "hider", "innocent", "personnel")) {
            names.add("role_" + role);
        }
        try (ZipFile zip = new ZipFile("pack/nano-games-pack.zip")) {
            JsonObject lang = json(zip, "assets/nano/lang/en_us.json");
            Set<String> drawn = new HashSet<>();
            for (var p : json(zip, "assets/minecraft/font/default.json").getAsJsonArray("providers")) {
                JsonObject o = p.getAsJsonObject();
                if (o.get("type").getAsString().equals("space") || o.get("file").getAsString().contains("/loading/")) {
                    continue; // the teleport screen: see below
                }
                if (o.getAsJsonArray("chars").size() > 1) {
                    levels(zip, lang, o, drawn);
                    continue;
                }
                assertTrue(drawn.add(o.getAsJsonArray("chars").get(0).getAsString()), "one character, one picture");
                String file = o.get("file").getAsString().replace("nano:font/", "");
                assertArrayEquals(Files.readAllBytes(Path.of("pack/pictures", file)), zip.getInputStream(zip.getEntry("assets/nano/textures/font/" + file)).readAllBytes(),
                        file + " is not the one in pack/pictures: run python3 pack/build.py");
            }
            assertEquals(names.size() + 1000, drawn.size());
            for (String c : drawn) {
                assertTrue(c.codePointAt(0) >= 0x100000 && c.codePointCount(0, c.length()) == 1, "not where other packs (Nexo) have theirs");
            }
            for (String name : names) {
                String text = lang.get("nano." + name).getAsString();
                if (name.equals("tab_logo")) {
                    assertTrue(text.endsWith("\n\n\n\n"), "the cube has room under it");
                    text = text.strip();
                }
                assertTrue(text.startsWith("§f") && drawn.contains(text.substring(2)), name);
                assertEquals(text + " ", lang.get("nano." + name + ".s").getAsString());
            }
            assertNotNull(zip.getEntry("pack.mcmeta"));
            for (String bar : List.of("1", "2", "3", "4", "5", "unknown")) {
                assertNotNull(zip.getEntry("assets/minecraft/textures/gui/sprites/icon/ping_" + bar + ".png"), "the blue signal bars");
            }
        }
    }

    @Test
    void theTeleportScreenIsBlackWithTheLogoInEveryLanguage() throws Exception {
        try (ZipFile zip = new ZipFile("pack/nano-games-pack.zip")) {
            Set<String> chars = new HashSet<>();
            for (var p : json(zip, "assets/minecraft/font/default.json").getAsJsonArray("providers")) {
                JsonObject o = p.getAsJsonObject();
                if (o.get("type").getAsString().equals("space")) {
                    o.getAsJsonObject("advances").keySet().forEach(c -> assertTrue(chars.add(c), "one character, one use"));
                } else {
                    // Minecraft refuses the whole font when a picture is to stand higher than it is high.
                    assertTrue(o.get("ascent").getAsInt() <= o.get("height").getAsInt(), o.get("file").getAsString());
                    o.getAsJsonArray("chars").forEach(row -> row.getAsString().codePoints().forEach(c -> assertTrue(chars.add(Character.toString(c)), "one character, one use")));
                }
            }
            for (String language : List.of("en_us", "en_au", "en_gb", "de_de", "fr_fr", "es_es", "pt_br", "ru_ru", "zh_cn", "ja_jp")) {
                JsonObject words = json(zip, "assets/minecraft/lang/" + language + ".json");
                assertEquals(Set.of("multiplayer.downloadingTerrain", "connect.reconfiguring"), words.keySet());
                for (String key : words.keySet()) {
                    String text = words.get(key).getAsString();
                    assertTrue(text.startsWith("§f"), key);
                    text.substring(2).codePoints().forEach(c -> assertTrue(chars.contains(Character.toString(c)), key + " in " + language));
                }
            }
            for (int side = 0; side < 6; side++) {
                assertArrayEquals(Files.readAllBytes(Path.of("pack/loading/black.png")), zip.getInputStream(zip.getEntry("assets/minecraft/textures/gui/title/background/panorama_" + side + ".png")).readAllBytes());
            }
            for (String shader : List.of("text.vsh", "text.fsh")) {
                assertArrayEquals(Files.readAllBytes(Path.of("pack/loading", shader)), zip.getInputStream(zip.getEntry("rounded/assets/minecraft/shaders/core/" + shader)).readAllBytes());
            }
        }
    }

    @Test
    void thePackHasRoundCornersAndBothLinksGiveIt() throws Exception {
        assertArrayEquals(Files.readAllBytes(Path.of("pack/nano-games-pack.zip")), Files.readAllBytes(Path.of("pack/nano-games-pack-rounded.zip")));
        try (ZipFile round = new ZipFile("pack/nano-games-pack.zip")) {
            for (String shader : List.of("gui.vsh", "gui.fsh")) {
                assertArrayEquals(Files.readAllBytes(Path.of("pack/rounded", shader)), round.getInputStream(round.getEntry("rounded/assets/minecraft/shaders/core/" + shader)).readAllBytes());
            }
            JsonObject only = json(round, "pack.mcmeta").getAsJsonObject("overlays").getAsJsonArray("entries").get(0).getAsJsonObject();
            assertEquals(97, only.get("min_format").getAsInt(), "made for Minecraft 26.3, and not used on any other");
            assertEquals(97, only.get("max_format").getAsInt());
        }
    }

    /** One picture with the tags of all 500 levels, 25 across: level n is the n-th. */
    /** Every sound the pack names is in it, and each name hunters.yml tells the owner about is there. */
    @Test
    void stalkerSounds() throws Exception {
        try (ZipFile zip = new ZipFile("pack/nano-games-pack.zip")) {
            JsonObject sounds = json(zip, "assets/nanogames/sounds.json");
            assertEquals(Set.of("stalker.step", "stalker.step_hall", "stalker.twitch", "stalker.creak", "stalker.scream", "stalker.growl", "stalker.far"), sounds.keySet());
            for (String event : sounds.keySet()) {
                for (var s : sounds.getAsJsonObject(event).getAsJsonArray("sounds")) {
                    String file = s.getAsJsonObject().get("name").getAsString().replace("nanogames:", "") + ".ogg";
                    assertArrayEquals(Files.readAllBytes(Path.of("pack/sounds", file)), zip.getInputStream(zip.getEntry("assets/nanogames/sounds/" + file)).readAllBytes(), file);
                }
            }
            var named = java.util.regex.Pattern.compile("nanogames:(stalker\\.[a-z_]+)").matcher(Files.readString(Path.of("src/main/resources/games/hunters.yml")));
            while (named.find()) {
                assertTrue(sounds.has(named.group(1)), named.group(1));
            }
        }
    }

    private static void levels(ZipFile zip, JsonObject lang, JsonObject provider, Set<String> drawn) throws Exception {
        String file = provider.get("file").getAsString().replace("nano:font/", "");
        assertArrayEquals(Files.readAllBytes(Path.of("pack", file)), zip.getInputStream(zip.getEntry("assets/nano/textures/font/" + file)).readAllBytes(), file);
        String name = provider.get("height").getAsInt() == 9 ? "level_" : "level_small_";
        int level = 0;
        for (var row : provider.getAsJsonArray("chars")) {
            assertEquals(25, row.getAsString().codePointCount(0, row.getAsString().length()));
            for (int code : row.getAsString().codePoints().toArray()) {
                String c = Character.toString(code);
                assertTrue(drawn.add(c), "one character, one picture");
                level++;
                assertEquals("§f" + c, lang.get("nano." + name + level).getAsString());
                assertEquals("§f" + c + " ", lang.get("nano." + name + level + ".s").getAsString());
            }
        }
        assertEquals(Pictures.LEVELS, level);
    }

    @Test
    void levelsArePicturesWithTheirTextBehindThem() {
        for (int level : new int[]{1, 9, 10, 99, 100, 499, 500}) {
            Component tag = Text.parse(Pictures.level(level, "<#8A93A3>[" + level + "]</#8A93A3>", false)), small = Text.parse(Pictures.level(level, "[" + level + "]", true));
            assertEquals("[" + level + "]", Text.plain(tag));
            assertEquals("nano.level_" + level, pictures(tag).get(0).key());
            assertEquals("nano.level_small_" + level, pictures(small).get(0).key());
        }
        assertEquals("[501]", Pictures.level(501, "[501]", false), "no picture above 500");
    }

    @Test
    void aLevelStandsAgainstTheNextPictureAndApartFromWords() throws Exception {
        assertEquals("[9] MOD", Text.plain(Text.parse(Pictures.level(9, "[9]", false) + Pictures.gap(true) + "MOD")));
        assertEquals("[9] VIP", Text.plain(Text.parse(Pictures.level(9, "[9]", false) + Pictures.gap(false) + "VIP")));
        try (ZipFile zip = new ZipFile("pack/nano-games-pack.zip")) {
            assertEquals("", json(zip, "assets/nano/lang/en_us.json").get("nano.gap").getAsString());
        }
    }

    @Test
    void teamsAndRolesAreTags() {
        for (String role : List.of("Red", "Blue", "Hunter", "Murderer", "Seeker", "Saboteur", "Detective", "Runner", "Hider", "Innocent", "Personnel")) {
            Component tag = Text.parse("<role:'" + role + "'>");
            assertEquals(role, Text.plain(tag));
            assertEquals("nano.role_" + role.toLowerCase(java.util.Locale.ROOT), pictures(tag).get(0).key());
            assertNotNull(pictures(tag).get(0).color());
        }
        assertEquals("-", Text.plain(Text.parse("<role:''>")), "someone who only watches has none");
        assertEquals("Zombie", Text.plain(Text.parse("<role:'Zombie'>")));
        assertTrue(pictures(Text.parse("<role:'Zombie'>")).isEmpty());
    }

    @Test
    void aPlayersTextIsNeverAPicture() {
        for (String typed : List.of("<pic:rank_manager:'x'>", "<role:'Red'>", "<head:Phuw>", "<red>")) {
            assertEquals(typed, Text.plain(Text.parse("<gray>" + Text.escape(typed))));
        }
        assertEquals("<pic:rank_manager:'x'>", Text.plain(Text.parsePlayer("<pic:rank_manager:'x'>", true, true)));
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
