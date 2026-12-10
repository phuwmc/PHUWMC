package com.phuwmc.core.core.ui;

import com.phuwmc.core.core.Glyphs;
import com.phuwmc.core.resourcepack.PackCheck;
import com.phuwmc.core.resourcepack.PackExtras;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** PHUWMC's interface art: the pack files made from it are a valid pack, and the layout numbers add up. */
class UiAssetsTest {

    private static final PackCheck.Format SERVER = new PackCheck.Format(97, 1);

    private static InputStream resource(String path) {
        try {
            File f = new File("src/main/resources", path);
            return f.isFile() ? new FileInputStream(f) : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static UiAssets assets() throws IOException {
        return UiAssets.load(UiAssetsTest::resource);
    }

    private static byte[] zip(Map<String, byte[]> files) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("pack.mcmeta"));
            z.write("{\"pack\":{\"min_format\":97,\"max_format\":97,\"description\":\"t\"}}".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            for (var e : files.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    @Test
    void theInterfaceFilesAloneAreAValidPack() throws Exception {
        UiAssets ui = assets();
        PackCheck.Result check = PackCheck.check(zip(ui.files()), SERVER);
        assertFalse(check.fatal());
        // Nothing wrong with the files themselves. The one remark is that this pack names no glyphs,
        // which is right: the plugin names the interface glyphs itself.
        assertEquals(java.util.List.of(), check.problems().stream().map(PackCheck.Problem::message)
                .filter(m -> !m.contains("no glyphs PHUWMC can name")).toList());
    }

    @Test
    void addedToTheOwnersPackItChangesNothingOfTheirs() throws Exception {
        UiAssets ui = assets();
        byte[] owner = Files.readAllBytes(Path.of("src/test/resources/packs/phuwmcpack.zip"));
        PackCheck.Result before = PackCheck.check(owner, SERVER);
        byte[] merged = PackExtras.merge(owner, before.font(), before.glyphs().keySet(), java.util.List.of(), ui.files()).bytes();
        PackCheck.Result after = PackCheck.check(merged, SERVER);
        assertEquals(java.util.List.of(), after.problems().stream().map(PackCheck.Problem::message).toList());
        // The pack's own registry is exactly what it was: the interface glyphs are named by the plugin, not by the check.
        assertEquals(before.glyphs(), after.glyphs());
        assertEquals(before.glyphSource(), after.glyphSource());
    }

    @Test
    void everyIconIsAGlyphAndAnItem() throws Exception {
        UiAssets ui = assets();
        assertTrue(ui.icons().size() >= 60, "the icon set is there");
        Set<String> chars = new java.util.HashSet<>();
        for (String icon : ui.icons()) {
            assertTrue(icon.matches("icon_[a-z0-9_]{1,27}"), icon);
            Glyphs.Glyph g = ui.glyphs().get(icon);
            assertNotNull(g, icon);
            assertEquals(Ui.FONT, g.font());
            assertTrue(chars.add(g.chars()), icon + " shares a character");
            assertTrue(ui.files().containsKey("assets/phuwmc/textures/font/ui/" + icon + ".png"), icon);
            assertTrue(ui.files().containsKey("assets/phuwmc/items/ui/" + icon + ".json"), icon);
            assertTrue(ui.files().containsKey("assets/phuwmc/models/item/ui/" + icon + ".json"), icon);
            assertTrue(ui.files().containsKey("assets/phuwmc/textures/item/ui/" + icon + ".png"), icon);
        }
        assertTrue(ui.hasIcon("icon_home"));
        assertFalse(ui.hasIcon("home"));
        assertNull(ui.iconChar("nope"));
    }

    @Test
    void spacingAddsUpToTheDistanceAsked() {
        for (int px : new int[]{0, 1, -1, 7, -8, 169, -169, 177, -300, 4095}) {
            int sum = 0;
            String s = Ui.space(px);
            for (int i = 0; i < s.length(); i++) {
                int c = s.charAt(i);
                sum += c >= Ui.SPACE_MINUS ? -(1 << (c - Ui.SPACE_MINUS)) : 1 << (c - Ui.SPACE_PLUS);
            }
            assertEquals(px, sum, "space(" + px + ")");
        }
    }

    @Test
    void hudTextIsMeasuredInTheHudFont() throws Exception {
        UiAssets ui = assets();
        assertEquals("Lv 12", ui.hudText("Lv 12"));
        // Characters the HUD font can't draw never reach the client as boxes: they become '?', pack characters vanish.
        assertEquals("a?b", ui.hudText("a❤b"));
        assertEquals("ab", ui.hudText("ab"));
        // "Lv 12": L 6, v 6, space 4, 1 4, 2 6.
        assertEquals(6 + 6 + 4 + 4 + 6, ui.hudWidth("Lv 12"));
        assertEquals(0, ui.hudWidth(""));
    }

    @Test
    void aMenuTitleIsCapitalsCentredOnTheTab() throws Exception {
        UiAssets ui = assets();
        // "MENU": M 6, E 6, N 6, U 6 = 24 with the last gap, 23 drawn. Centre of the window is 88, the title starts at 8.
        assertEquals(Ui.space(80 - 23 / 2) + "MENU", ui.tabTitle("\uE001  Menu "));
        String longOne = ui.tabTitle("Pillars of Fortune and a great many other words");
        assertTrue(longOne.endsWith(".."), longOne);
        String text = longOne.replaceAll("[\\uF000-\\uF0FF]", "");
        assertTrue(ui.hudWidth(text) - 1 <= Ui.MENU_TAB_WIDTH - 10, text);
        assertTrue(ui.files().containsKey(Ui.TITLE_FONT_FILE));
        assertTrue(new String(ui.files().get(Ui.FONT_FILE), java.nio.charset.StandardCharsets.UTF_8).contains("\"height\":232"), "menu_6 is the window plus the tab");
    }

    @Test
    void theMenuBackgroundReturnsTheCursorToTheTitle() {
        // Back 8 to the window's edge, the 176-wide image advances 177, then back 169: the title starts where it always does.
        String s = UiAssets.menuBackground(6);
        assertTrue(s.contains(Character.toString(Ui.MENU_BG + 6)));
        int sum = 177;
        for (int i = 0; i < s.length(); i++) {
            int c = s.charAt(i);
            if (c >= Ui.SPACE_MINUS && c < Ui.SPACE_MINUS + 16) {
                sum -= 1 << (c - Ui.SPACE_MINUS);
            } else if (c >= Ui.SPACE_PLUS && c < Ui.SPACE_PLUS + 16) {
                sum += 1 << (c - Ui.SPACE_PLUS);
            }
        }
        assertEquals(0, sum);
    }
}
