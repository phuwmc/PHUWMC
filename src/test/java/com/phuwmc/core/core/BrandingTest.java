package com.phuwmc.core.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrandingTest {

    @AfterEach
    void restore() {
        Branding.update(Map.of(), Map.of(
                "brand", List.of("#ED1C43", "#FF6F8A", "#ED1C43"),
                "prestige", List.of("#F5B841", "#FFE08A", "#F5B841")));
    }

    private static TextColor firstColor(Component c) {
        if (c.color() != null) {
            return c.color();
        }
        for (Component child : c.children()) {
            TextColor found = firstColor(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    @Test
    void paletteTagsColourText() {
        assertEquals(TextColor.fromHexString("#ED1C43"), firstColor(Text.parse("<primary>PHUWMC</primary>")));
        assertEquals(TextColor.fromHexString("#F5B841"), firstColor(Text.parse("<accent>25 Coins")));
        assertEquals(TextColor.fromHexString("#B3122F"), firstColor(Text.parse("<primary_dark>x")));
        assertEquals(TextColor.fromHexString("#B3122F"), firstColor(Text.parse("<primary-dark>x")));
        assertEquals("PHUWMC", Text.plain(Text.parse("<primary>PHUWMC</primary>")));
    }

    @Test
    void gradientTagsExpand() {
        assertEquals("<gradient:#ED1C43:#FF6F8A:#ED1C43>PHUWMC</gradient>", Branding.expandGradients("<brand>PHUWMC</brand>"));
        assertEquals("<bold><gradient:#ED1C43:#FF6F8A:#ED1C43:-0.5>P</gradient></bold>",
                Branding.expandGradients("<bold><brand:-0.5>P</brand></bold>"));
        assertEquals("<branding>", Branding.expandGradients("<branding>"));
        assertEquals("PHUWMC", Text.plain(Text.parse("<brand>PHUWMC</brand>")));
    }

    @Test
    void changingThePaletteRecolours() {
        Branding.update(Map.of("primary", "#00FF00"), Map.of("brand", List.of("#000000", "#FFFFFF")));
        assertEquals(TextColor.fromHexString("#00FF00"), firstColor(Text.parse("<primary>x")));
        assertEquals("<gradient:#000000:#FFFFFF>x</gradient>", Branding.expandGradients("<brand>x</brand>"));
        assertEquals("#F5B841", Branding.hex("accent"));
    }

    @Test
    void bundledFilesUseOnlyKnownTags() throws Exception {
        // Every default text must parse to something without leftover tags such as "<primary>".
        for (String name : List.of("messages.yml", "spawn.yml", "motd.yml", "config.yml", "tab.yml", "moderation.yml")) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(new File("src/main/resources/" + name));
            for (String key : yaml.getKeys(true)) {
                Object v = yaml.get(key);
                List<?> values = v instanceof List<?> l ? l : List.of(v);
                for (Object item : values) {
                    if (item instanceof String s) {
                        String plain = Text.plain(Text.parse(s));
                        for (String tag : List.of("<primary", "<brand", "<highlight", "<accent", "<success", "</brand")) {
                            assertFalse(plain.contains(tag), name + " " + key + " left a tag unparsed: " + plain);
                        }
                    }
                }
            }
        }
    }

    @Test
    void upgradeReplacesOnlyUntouchedDefaults() throws Exception {
        YamlConfiguration old = new YamlConfiguration();
        old.loadFromString("prefix: \"<aqua>old\"\nkept: \"same\"\nlist:\n  - a\n  - b\nedited: \"<aqua>x\"\n");
        YamlConfiguration fresh = new YamlConfiguration();
        fresh.loadFromString("prefix: \"<primary>new\"\nkept: \"same\"\nlist:\n  - c\nedited: \"<primary>x\"\n");
        YamlConfiguration user = new YamlConfiguration();
        user.loadFromString("prefix: \"<aqua>old\"\nkept: \"same\"\nlist:\n  - a\n  - b\nedited: \"<gold>mine\"\nextra: 1\n");
        assertEquals(2, DefaultsUpgrade.upgrade(user, old, fresh));
        assertEquals("<primary>new", user.getString("prefix"));
        assertEquals(List.of("c"), user.getStringList("list"));
        assertEquals("<gold>mine", user.getString("edited"));
        assertEquals(1, user.getInt("extra"));
    }

    @Test
    void realUpgradeTurnsOldMessagesRed() throws Exception {
        YamlConfiguration old = YamlConfiguration.loadConfiguration(new File("src/main/resources/upgrades/branding/messages.yml"));
        YamlConfiguration fresh = YamlConfiguration.loadConfiguration(new File("src/main/resources/messages.yml"));
        YamlConfiguration user = YamlConfiguration.loadConfiguration(new File("src/main/resources/upgrades/branding/messages.yml"));
        user.set("no-permission", "<red>Custom!");
        int n = DefaultsUpgrade.upgrade(user, old, fresh);
        assertTrue(n >= 40, "replaced " + n);
        assertEquals(fresh.getString("prefix"), user.getString("prefix"));
        assertEquals("<red>Custom!", user.getString("no-permission"));
        assertTrue(Files.exists(Path.of("src/main/resources/upgrades/branding/server-icon.png")));
    }
}
