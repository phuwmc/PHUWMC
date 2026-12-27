package com.phuwmc.core.menus;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MenusUpgradeTest {

    /** The main menu of a menus.yml. */
    private static String got(String text) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(text);
        return y.getConfigurationSection("menus.main").getValues(true).toString();
    }

    private static String file(String path) throws Exception {
        return Files.readString(new File("src/main/resources", path).toPath());
    }

    @Test
    void anUntouchedOldFileBecomesThisVersions() throws Exception {
        String fresh = file("menus.yml");
        List<String> old = List.of(file("upgrades/menus-3/menus-1.yml"), file("upgrades/menus-3/menus-2.yml"),
                file("upgrades/menus-3/menus-3.yml"), file("upgrades/menus-3/menus-4.yml"), file("upgrades/menus-3/menus-5.yml"));
        for (String user : old) {
            MenusUpgrade.Result r = MenusUpgrade.upgrade(user, old, fresh);
            assertTrue(r.kept().isEmpty(), r.kept().toString());
            assertTrue(r.replaced().contains("main"), r.replaced().toString());
            assertFalse(got(r.text()).contains("menu ranks"), "the Ranks button is gone from an unedited main menu");
            YamlConfiguration got = new YamlConfiguration(), want = new YamlConfiguration();
            got.loadFromString(r.text());
            want.loadFromString(fresh);
            for (String id : MenusUpgrade.blocks(user).keySet()) {
                if (want.getConfigurationSection("menus." + id) == null) {
                    continue; // a menu this version no longer has (ranks) is left in the owner's file, unreachable
                }
                assertEquals(want.getConfigurationSection("menus." + id).getValues(true).toString(),
                        got.getConfigurationSection("menus." + id).getValues(true).toString(), id);
            }
            assertFalse(r.text().contains("run hud hotbar"));
            assertTrue(r.text().contains("toggle sidebar"));
            assertTrue(r.text().contains("%invite_can%"));
            assertTrue(MenusUpgrade.upgrade(r.text(), old, fresh).replaced().isEmpty(), "nothing left to do the second time");
        }
    }

    @Test
    void theLastVersionsGetTheRewardsButton() throws Exception {
        String fresh = file("menus.yml");
        List<String> old = List.of(file("upgrades/menus-3/menus-21.yml"), file("upgrades/menus-3/menus-22.yml"), file("upgrades/menus-3/menus-23.yml"));
        for (String user : old) {
            MenusUpgrade.Result r = MenusUpgrade.upgrade(user, old, fresh);
            assertTrue(r.kept().isEmpty(), r.kept().toString());
            assertTrue(got(r.text()).contains("command rewards"));
        }
    }

    @Test
    void aMenuTheOwnerChangedIsKeptAndTheirOwnMenusAreNotTouched() throws Exception {
        String fresh = file("menus.yml");
        List<String> old = List.of(file("upgrades/menus-3/menus-2.yml"));
        String user = old.get(0).replace("title: \"Settings\"", "title: \"My settings\"")
                + "\n  mine:\n    title: \"Mine\"\n    rows: 1\n    items:\n      a:\n        slot: 0\n        name: \"A\"\n";
        MenusUpgrade.Result r = MenusUpgrade.upgrade(user, old, fresh);
        assertEquals(List.of("settings"), r.kept());
        assertTrue(r.text().contains("title: \"My settings\""));
        assertTrue(r.text().contains("run hud hotbar"), "their settings menu is as they left it");
        assertTrue(r.text().contains("  mine:\n    title: \"Mine\""));
        assertTrue(r.replaced().contains("teams"));
        assertFalse(r.replaced().contains("mine"));
        YamlConfiguration got = new YamlConfiguration();
        got.loadFromString(r.text());
        assertEquals("Mine", got.getString("menus.mine.title"));
        assertEquals(old.get(0).substring(0, old.get(0).indexOf("menus:")), r.text().substring(0, r.text().indexOf("menus:")),
                "the theme and the comments above the menus stay");
    }

    @Test
    void menusAreFoundByTheirNameLines() {
        String text = "theme:\n  title: x\nmenus:\n\n  # About a\n  a:\n    rows: 1\n    # inside a\n    items: {}\n\n  # About b\n  b:\n    rows: 2\nother: 1\n";
        Map<String, String> b = MenusUpgrade.blocks(text);
        assertEquals(List.of("a", "b"), List.copyOf(b.keySet()));
        assertEquals("  a:\n    rows: 1\n    # inside a\n    items: {}", b.get("a"));
        assertEquals("  b:\n    rows: 2", b.get("b"));
        assertNull(MenusUpgrade.upgrade("a: [", List.of(), text));
    }
}
