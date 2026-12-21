package com.phuwmc.core.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SettingsUpdaterTest {

    private static final String SEP = "\u001F";

    private static final String NEW = """
            # The header of the file.

            # How many.
            count: 3

            # A new setting, with its comment
            # on two lines.
            limits:
              # per player
              each: 5
              all: 50

            names:
              # the first
              one: "One"
              two: "Two"
              # brand new
              three: "Three"
            list:
              - a
              - b
            """;

    private static final String OLD = """
            # The header of the file.

            # How many.
            count: 3

            names:
              # the first
              one: "One"
              two: "Two"
            list:
              - a
              - b
            """;

    @Test
    void aNewSettingIsAddedWithItsCommentsNextToItsNeighbours() {
        String mine = OLD.replace("count: 3", "count: 12   # my own number").replace("\"Two\"", "\"Deux\"");
        SettingsUpdater.Result r = SettingsUpdater.update(mine, NEW, OLD);
        assertNotNull(r.text(), r.skipped().toString());
        assertEquals(List.of("limits", "names.three"), r.added());
        String t = r.text();
        assertTrue(t.contains("count: 12   # my own number"), "the owner's line is untouched");
        assertTrue(t.contains("two: \"Deux\""));
        assertTrue(t.indexOf("# A new setting, with its comment") > t.indexOf("count: 12"), t);
        assertTrue(t.indexOf("limits:") < t.indexOf("names:"), "after count, before names: " + t);
        assertTrue(t.contains("  # per player\n  each: 5\n  all: 50"), t);
        assertTrue(t.contains("  two: \"Deux\"\n  # brand new\n  three: \"Three\"\nlist:"), t);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new java.io.StringReader(t));
        assertEquals(12, y.getInt("count"));
        assertEquals(5, y.getInt("limits.each"));
        assertEquals(List.of("a", "b"), y.getStringList("list"));
        // A second look finds nothing more to do.
        assertNull(SettingsUpdater.update(t, NEW, NEW).text());
        assertNull(SettingsUpdater.update(t, NEW, OLD).text());
    }

    @Test
    void whatTheOwnerTookOutStaysOut() {
        // names.one was in the last version too: its absence is the owner's choice.
        String mine = OLD.replace("  # the first\n  one: \"One\"\n", "");
        SettingsUpdater.Result r = SettingsUpdater.update(mine, NEW, OLD);
        assertEquals(List.of("limits", "names.three"), r.added());
        assertFalse(r.text().contains("one:"), r.text());
        // A whole section they removed is not rebuilt for a new setting inside it.
        String noNames = mine.substring(0, mine.indexOf("names:")) + mine.substring(mine.indexOf("list:"));
        SettingsUpdater.Result r2 = SettingsUpdater.update(noNames, NEW, OLD);
        assertEquals(List.of("limits"), r2.added());
        assertFalse(r2.text().contains("three"), r2.text());
    }

    @Test
    void theFirstTimeOnlyWholeTopLevelSettingsAreAdded() {
        String mine = OLD.replace("  two: \"Two\"\n", "");
        SettingsUpdater.Result r = SettingsUpdater.update(mine, NEW, null);
        assertEquals(List.of("limits"), r.added(), "names.two and names.three could be the owner's deletions: left alone");
        assertFalse(r.text().contains("three"));
    }

    @Test
    void windowsLineEndsFourSpaceIndentsAndFilesThatCantBeReadAreHandled() {
        String four = "names:\n    one: \"One\"\n    two: \"Two\"\ncount: 1\n";
        SettingsUpdater.Result r = SettingsUpdater.update(four.replace("\n", "\r\n"), NEW, OLD);
        assertNotNull(r.text(), r.skipped().toString());
        assertTrue(r.text().contains("    # brand new\n    three: \"Three\""), "the new line follows this file's own indent: " + r.text());
        assertNull(SettingsUpdater.update("names: [unclosed\n", NEW, OLD).text(), "a file with a mistake is left for its owner");
        SettingsUpdater.Result flow = SettingsUpdater.update("names: {one: \"One\"}\ncount: 1\nlimits: {each: 1}\nlist: []\n", NEW, OLD);
        assertNull(flow.text(), "nothing can be added inside {...} on one line");
        assertEquals(List.of("limits.all", "names.three"), flow.skipped());
    }

    /** Every file the plugin ships: take a setting out the way Bukkit would save it, and it comes back with its default. */
    @Test
    void anyMissingSettingOfAnyShippedFileComesBack() throws Exception {
        List<String> problems = new ArrayList<>();
        int tried = 0;
        for (String name : BundledConfigs.FILES) {
            String path = GameFiles.path(name);
            String bundled = Files.readString(new File("src/main/resources/" + path).toPath(), StandardCharsets.UTF_8);
            YamlConfiguration whole = SettingsUpdater.parse(bundled);
            assertNotNull(whole, path);
            List<String> keys = new ArrayList<>();
            for (String key : whole.getKeys(true)) {
                long depth = key.chars().filter(c -> c == SEP.charAt(0)).count();
                if (depth <= 1) {
                    keys.add(key);
                }
            }
            for (String key : keys) {
                if (key.equals("applied-upgrades")) {
                    continue; // a file's own record of what was done to it is never added
                }
                boolean top = !key.contains(SEP);
                if (!top && !whole.isConfigurationSection(key.substring(0, key.indexOf(SEP)))) {
                    continue;
                }
                YamlConfiguration without = SettingsUpdater.parse(bundled);
                without.set(key, null);
                if (!top && without.getConfigurationSection(key.substring(0, key.indexOf(SEP))) == null) {
                    continue; // it was the section's only setting: Bukkit drops the section with it
                }
                String user = without.saveToString();
                tried++;
                // A top-level one as on a first run; a nested one as new since the last version.
                SettingsUpdater.Result r = SettingsUpdater.update(user, bundled, top ? null : user);
                String shown = path + " " + key.replace(SEP, ".");
                if (r.text() == null || !r.added().equals(List.of(key.replace(SEP, ".")))) {
                    problems.add(shown + ": not added (" + r.added() + " / " + r.skipped() + ")");
                    continue;
                }
                YamlConfiguration after = SettingsUpdater.parse(r.text());
                for (String k : whole.getKeys(true)) {
                    if (!whole.isConfigurationSection(k) && !Objects.equals(whole.get(k), after.get(k))) {
                        problems.add(shown + ": " + k.replace(SEP, ".") + " differs afterwards");
                        break;
                    }
                }
            }
        }
        assertTrue(tried > 600, "tried " + tried);
        assertTrue(problems.isEmpty(), problems.size() + " of " + tried + ": " + problems.subList(0, Math.min(25, problems.size())));
    }
}
