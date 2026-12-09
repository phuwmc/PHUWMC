package com.phuwmc.core.hud;

import com.phuwmc.core.core.Cfg;
import com.phuwmc.core.core.ui.UiAssets;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** hud.yml's hotbar HUD: the bundled layouts load cleanly, and an old hud.yml without the section still gets them. */
class HotbarSettingsTest {

    private static YamlConfiguration bundled() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.load(new File("src/main/resources/hud.yml"));
        return y;
    }

    @Test
    void theBundledLayoutsLoadWithoutWarnings() throws Exception {
        List<String> warnings = new ArrayList<>();
        YamlConfiguration b = bundled();
        HudSettings s = HudSettings.from(new Cfg("hud.yml", b, b, warnings::add));
        assertEquals(List.of(), warnings);
        HudSettings.Hotbar hb = s.hotbar();
        assertTrue(hb.enabled());
        assertEquals("classic", hb.defaultLayout());
        assertEquals(List.of("classic", "minimal", "strip"), List.copyOf(hb.layouts().keySet()));
        UiAssets ui = UiAssets.load(path -> {
            try {
                return new FileInputStream(new File("src/main/resources", path));
            } catch (java.io.IOException e) {
                return null;
            }
        });
        for (HudSettings.Layout l : hb.layouts().values()) {
            assertFalse(l.elements().isEmpty(), l.id());
            for (HudSettings.Element e : l.elements()) {
                assertTrue(e.row() >= 0 && e.row() <= 3);
                for (HudSettings.Face f : e.faces()) {
                    assertTrue(f.icon().isEmpty() || ui.hasIcon(f.icon()), l.id() + "." + e.id() + ": " + f.icon());
                }
            }
        }
        // The rotating panel has several faces; the level panel has a bar.
        HudSettings.Layout classic = hb.layouts().get("classic");
        assertTrue(classic.elements().stream().anyMatch(e -> e.faces().size() > 1));
        assertTrue(classic.elements().stream().anyMatch(e -> !e.faces().getFirst().bar().isEmpty()));
    }

    @Test
    void anOlderHudFileGetsTheBuiltInHotbarHud() throws Exception {
        List<String> warnings = new ArrayList<>();
        YamlConfiguration old = new YamlConfiguration();
        old.loadFromString("update-interval-ticks: 20\nsidebars: {}\n");
        HudSettings s = HudSettings.from(new Cfg("hud.yml", old, bundled(), warnings::add));
        assertEquals(List.of(), warnings);
        assertTrue(s.hotbar().enabled());
        assertTrue(s.hotbar().layouts().containsKey("classic"));
    }

    @Test
    void mistakesFallBackWithAWarning() throws Exception {
        List<String> warnings = new ArrayList<>();
        YamlConfiguration user = new YamlConfiguration();
        user.loadFromString("hotbar-hud:\n  default-layout: nope\n  layouts:\n    mine:\n      a: {anchor: sideways, row: 7, icon: icon_home, text: hi, color: notacolour}\n");
        HudSettings s = HudSettings.from(new Cfg("hud.yml", user, bundled(), warnings::add));
        assertEquals(4, warnings.size(), warnings.toString());
        assertEquals("mine", s.hotbar().defaultLayout());
        HudSettings.Element e = s.hotbar().layouts().get("mine").elements().getFirst();
        assertEquals("left", e.anchor());
        assertEquals(0, e.row());
    }
}
