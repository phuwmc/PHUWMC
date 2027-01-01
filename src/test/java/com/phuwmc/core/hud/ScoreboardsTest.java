package com.phuwmc.core.hud;

import com.phuwmc.core.core.GameFiles;
import com.phuwmc.core.core.NewLook;
import com.phuwmc.core.core.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The picture scoreboards of the lobby and the 19 games, and how they reach a server that has older ones. */
class ScoreboardsTest {

    private static YamlConfiguration yml(String path) {
        return YamlConfiguration.loadConfiguration(new File("src/main/resources/" + path));
    }

    private static List<String> keys(Component c) {
        List<String> out = new ArrayList<>();
        if (c instanceof TranslatableComponent t) {
            out.add(t.key().replace("nano.", ""));
        }
        c.children().forEach(child -> out.addAll(keys(child)));
        return out;
    }

    /** The pictures a line asks for; every one must be in the pack, and the line must read as words without it. */
    private static void check(String where, String line, Set<String> pack, Set<String> used) {
        Component c = Text.parse(line);
        for (String key : keys(c)) {
            assertTrue(pack.contains(key), where + ": the pack has no " + key);
            used.add(key);
        }
        String words = Text.plain(c);
        assertFalse(words.isBlank() || words.contains("<") || words.contains("nano."), where + ": " + words);
    }

    @Test
    void everyGameHasItsPicturesAndReadsAsWordsWithoutThem() throws Exception {
        Set<String> pack = new HashSet<>(Files.readAllLines(Path.of("pack/pictures.txt"))), used = new HashSet<>();
        for (String file : GameFiles.NAMES) {
            YamlConfiguration y = yml("games/" + file);
            check(file, y.getString("scoreboard.title"), pack, used);
            List<String> lines = y.getStringList("scoreboard.lines");
            assertEquals("", lines.get(0), file + ": the title hangs over the first line");
            assertTrue(lines.size() <= yml("party.yml").getInt("scoreboard.max-lines"), file + " fits in a session");
            assertTrue(lines.get(lines.size() - 1).contains("%coins%"), file + ": coins are last");
            for (String line : lines.subList(1, lines.size())) {
                String[] sides = line.split(HudSettings.RIGHT);
                assertEquals(2, sides.length, file + ": a label and a value: " + line);
                for (String phase : line.contains("%mg_phase%_") ? List.of("Hiding", "Seeking") : List.of("")) {
                    check(file, sides[0].replace("%mg_phase%", phase), pack, used);
                }
                for (String role : List.of("Red", "Blue", "Hunter", "Runner", "Murderer", "Detective", "Innocent", "Seeker", "Hider", "Saboteur", "Personnel")) {
                    check(file, sides[1].replace("%mg_role%", role).replace("%mg_team%", role), pack, used);
                }
            }
        }
        // Hide and Seek before the start: no picture for that word, so the word.
        assertEquals("Starting", Text.plain(Text.parse(yml("games/hide.yml").getStringList("scoreboard.lines").get(1).split(HudSettings.RIGHT)[0].replace("%mg_phase%", "Starting"))));
        YamlConfiguration hud = yml("hud.yml");
        check("hud.yml", hud.getString("sidebars.main.title"), pack, used);
        List<String> lobby = hud.getStringList("sidebars.main.lines");
        assertEquals(12, lobby.size());
        for (int i = 0; i < lobby.size(); i++) {
            if (i % 3 == 0) {
                assertEquals("", lobby.get(i));
            } else {
                check("hud.yml", lobby.get(i), pack, used);
            }
        }
        pack.removeIf(p -> !p.matches("(title|label|role)_.*"));
        pack.removeAll(used);
        assertEquals(Set.of(), pack, "nothing in the pack for a scoreboard is left unused");
    }

    @Test
    void theTabListHasALineForEveryGameAndNeverARole() throws Exception {
        Set<String> pack = new HashSet<>(Files.readAllLines(Path.of("pack/pictures.txt"))), used = new HashSet<>();
        YamlConfiguration tab = yml("tab.yml");
        var lines = tab.getConfigurationSection("header.game-lines");
        assertEquals(GameFiles.NAMES.stream().map(n -> n.replace(".yml", "")).collect(java.util.stream.Collectors.toSet()), lines.getKeys(false));
        for (String game : lines.getKeys(false)) {
            String line = lines.getString(game);
            assertFalse(line.contains("role") || line.contains("team"), game);
            assertEquals(line.strip(), line, game + ": a space at an end would push it off the middle");
            for (String phase : List.of("Hiding", "Seeking")) {
                check(game, line.replace("%mg_phase%", phase), pack, used);
            }
            assertEquals(3, keys(Text.parse(line.replace("%mg_phase%", "Hiding"))).size(), game + ": three stats (" + line + ")");
        }
        List<String> header = tab.getStringList("header.lines");
        assertEquals(List.of("tab_logo"), keys(Text.parse(header.get(0))));
        assertEquals("", Text.plain(Text.parse(header.get(0))), "no hole without the pack");
        assertEquals("NANOGAMES", Text.plain(Text.parse(header.get(1))));
        check("tab.yml", header.get(2), pack, used);
    }

    private static List<Map<?, ?>> groups(String file) {
        return yml("upgrades/new-look/known.yml").getMapList("groups").stream().filter(g -> file.equals(g.get("file"))).toList();
    }

    @Test
    void whatWasShippedBecomesTheNewOne() throws Exception {
        List<Map<?, ?>> all = new ArrayList<>(yml("upgrades/new-look/known.yml").getMapList("groups"));
        all.addAll(yml("upgrades/level-gap/known.yml").getMapList("groups"));
        for (Map<?, ?> g : all) {
            String file = String.valueOf(g.get("file"));
            YamlConfiguration fresh = yml(file), user = new YamlConfiguration();
            for (String kind : List.of("need", "also")) {
                for (Object o : g.get(kind) instanceof List<?> keys ? keys : List.of()) {
                    Map<?, ?> k = (Map<?, ?>) o;
                    List<Object> known = new ArrayList<>((List<?>) k.get("known"));
                    Object old = known.stream().filter(v -> !String.valueOf(v).equals(String.valueOf(fresh.get(String.valueOf(k.get("key")))))).findFirst().orElse(known.get(0)); // some stayed the same
                    if (old instanceof Map<?, ?> m) {
                        m.forEach((a, b) -> user.set(k.get("key") + "." + a, b));
                    } else {
                        user.set(String.valueOf(k.get("key")), old);
                    }
                }
            }
            YamlConfiguration read = new YamlConfiguration();
            read.loadFromString(user.saveToString());
            NewLook.Result r = NewLook.apply(read, fresh, List.of(g));
            assertEquals(List.of(), r.kept(), file);
            assertFalse(r.changed().isEmpty(), file);
            YamlConfiguration again = new YamlConfiguration();
            again.loadFromString(read.saveToString());
            for (String key : r.changed()) {
                assertEquals(shape(fresh.get(key)), shape(again.get(key)), file + " " + key);
            }
            assertEquals(List.of(), NewLook.apply(again, fresh, List.of(g)).changed(), file + ": nothing the second time");
        }
    }

    private static String shape(Object o) {
        return o instanceof org.bukkit.configuration.ConfigurationSection s ? new java.util.TreeMap<>(s.getValues(true)).toString() : o instanceof Number n ? "" + n.doubleValue() : String.valueOf(o);
    }

    @Test
    void whatTheOwnerChangedStays() {
        YamlConfiguration hud = yml("hud.yml"), mine = new YamlConfiguration();
        mine.set("sidebars.main.title", "<gold><bold>   NANOGAMES   ");
        mine.set("sidebars.main.lines", List.of("", "my own line"));
        NewLook.Result r = NewLook.apply(mine, hud, groups("hud.yml"));
        assertEquals(List.of("sidebars.main.lines"), r.kept());
        assertEquals(List.of(), r.changed(), "the title stays with the lines it was made for");

        YamlConfiguration levels = new YamlConfiguration();
        levels.set("max-level", 50);
        levels.set("curve.base", 200); // his own
        levels.set("curve.factor", 16);
        levels.set("curve.exponent", 1.5);
        levels.set("curve.round-to", 5);
        NewLook.apply(levels, yml("levels.yml"), groups("levels.yml"));
        assertEquals(50, levels.getInt("max-level"), "500 levels only with the curve that goes with them");
        assertEquals(16, levels.getInt("curve.factor"));
    }
}
