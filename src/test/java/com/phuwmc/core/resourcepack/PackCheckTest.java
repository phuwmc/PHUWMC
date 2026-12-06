package com.phuwmc.core.resourcepack;

import com.phuwmc.core.core.Glyphs;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/** The pack check, against the owner's real pack and against packs broken on purpose. */
class PackCheckTest {

    private static final PackCheck.Format SERVER = new PackCheck.Format(97, 1);
    private static final String META = "{\"pack\":{\"min_format\":97,\"max_format\":97,\"description\":\"t\"}}";

    private static byte[] ownersPack() throws Exception {
        return Files.readAllBytes(Path.of("src/test/resources/packs/phuwmcpack.zip"));
    }

    static byte[] png(int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        img.setRGB(0, 0, 0xFFFFFFFF);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    static byte[] zip(Map<String, Object> files) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (var e : files.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue() instanceof byte[] b ? b : e.getValue().toString().getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    /** A small valid pack: one font, two images, a manifest. Tests then break one thing. */
    private static Map<String, Object> base() throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("pack.mcmeta", META);
        m.put("assets/phuwmc/font/ranks.json", "{\"providers\":["
                + "{\"type\":\"bitmap\",\"file\":\"phuwmc:font/admin.png\",\"height\":8,\"ascent\":8,\"chars\":[\"\\ue000\"]},"
                + "{\"type\":\"bitmap\",\"file\":\"phuwmc:font/bt.png\",\"height\":8,\"ascent\":8,\"chars\":[\"\\ue005\"]}]}");
        m.put("assets/phuwmc/textures/font/admin.png", png(39, 8));
        m.put("assets/phuwmc/textures/font/bt.png", png(18, 8));
        m.put("phuwmc-glyphs.json", "{\"font\":\"phuwmc:ranks\",\"glyphs\":[{\"name\":\"admin\",\"char\":\"\\ue000\"},"
                + "{\"name\":\"bt\",\"char\":\"\\ue005\"}]}");
        return m;
    }

    private static PackCheck.Result check(Map<String, Object> files) throws Exception {
        return PackCheck.check(zip(files), SERVER);
    }

    private static boolean has(PackCheck.Result r, PackCheck.Level level, String text) {
        return r.problems().stream().anyMatch(p -> p.level() == level && p.message().contains(text));
    }

    @Test
    void theOwnersPackIsValidAndHasAllItsGlyphs() throws Exception {
        PackCheck.Result r = PackCheck.check(ownersPack(), SERVER);
        assertFalse(r.fatal());
        assertEquals(List.of(), r.problems());
        assertEquals("97", r.formats());
        assertEquals(34, r.glyphs().size());
        assertEquals(PackCheck.MANIFEST, r.glyphSource());
        assertEquals(new Glyphs.Glyph("\ue005", Key.key("phuwmc", "ranks")), r.glyphs().get("bt"));
        for (String name : List.of("admin", "mod", "patron", "coin_gold", "check", "signal_full", "trophy_gold", "cross")) {
            assertTrue(r.glyphs().containsKey(name), name);
        }
    }

    @Test
    void aRankStudioExportCarriesTheServerLogoInBothSizes() throws Exception {
        // Exported by Rank Studio with its "Server logo" setting on (the default).
        PackCheck.Result r = PackCheck.check(Files.readAllBytes(Path.of("src/test/resources/packs/rank-studio-with-logo.zip")), SERVER);
        assertEquals(List.of(), r.problems());
        assertTrue(r.glyphs().containsKey("logo"));
        assertTrue(r.glyphs().containsKey("logo_hud"));
        assertTrue(r.glyphs().containsKey("admin"));
        // PHUWMC leaves a pack's own logo alone (the owner's wins), so nothing is added twice.
        PackFile original = PackFile.of(Files.readAllBytes(Path.of("src/test/resources/packs/rank-studio-with-logo.zip")), SERVER);
        PackExtras.Result merged = PackExtras.merge(original.bytes(), original.font(), original.glyphs().keySet(),
                List.of(new PackExtras.Glyph("logo", png(64, 64), 32, 8), new PackExtras.Glyph("logo_hud", png(64, 64), 24, 16)));
        assertTrue(merged.chars().isEmpty());
    }

    @Test
    void theOwnersPackStaysValidWithPhuwmcsLogoAndAFaceAdded() throws Exception {
        PackFile original = PackFile.of(ownersPack(), SERVER);
        byte[] merged = PackExtras.merge(original.bytes(), original.font(), original.glyphs().keySet(),
                List.of(new PackExtras.Glyph("logo", png(64, 64), 32, 8), new PackExtras.Glyph("logo_hud", png(64, 64), 24, 16)),
                Map.of("assets/phuwmc/textures/gui/sprites/hud/locator_bar_dot/face_1.png", png(8, 8),
                        "assets/phuwmc/waypoint_style/face_1.json", "{\"sprites\":[\"phuwmc:face_1\"]}".getBytes(StandardCharsets.UTF_8))).bytes();
        PackCheck.Result r = PackCheck.check(merged, SERVER);
        assertEquals(List.of(), r.problems());
        assertEquals(36, r.glyphs().size());
        assertTrue(r.glyphs().containsKey("logo"));
        assertTrue(r.glyphs().containsKey("logo_hud"));
        assertEquals(original.glyphs().get("bt"), r.glyphs().get("bt"));
    }

    @Test
    void aFormatForAnotherVersionIsAWarning() throws Exception {
        PackCheck.Result r = PackCheck.check(ownersPack(), new PackCheck.Format(98, 0));
        assertTrue(has(r, PackCheck.Level.WARNING, "this server's Minecraft uses format 98"), r.problems().toString());
        assertEquals(0, r.errors());
    }

    @Test
    void aRankStudioProjectFileIsExplained() {
        PackCheck.Result r = PackCheck.check("{\"format\":\"phuwmc-rankstudio\"}".getBytes(StandardCharsets.UTF_8), SERVER);
        assertTrue(r.fatal());
        assertTrue(r.problems().getFirst().message().contains("project file"), r.problems().toString());
    }

    @Test
    void notAZipOrEmptyIsFatal() {
        assertTrue(PackCheck.check(new byte[0], SERVER).fatal());
        assertTrue(PackCheck.check("hello, not a zip".getBytes(StandardCharsets.UTF_8), SERVER).fatal());
    }

    @Test
    void aPackZippedInsideAFolderIsFatalAndSaysSo() throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        base().forEach((k, v) -> m.put("phuwmcpack/" + k, v));
        PackCheck.Result r = check(m);
        assertTrue(r.fatal());
        assertTrue(r.problems().getFirst().message().contains("inside the folder 'phuwmcpack/'"), r.problems().toString());
    }

    @Test
    void metaProblems() throws Exception {
        Map<String, Object> m = base();
        m.put("pack.mcmeta", "{\"pack\":{\"min_format\":97,\"max_format\":97}}");
        assertTrue(has(check(m), PackCheck.Level.ERROR, "no \"description\""));
        m.put("pack.mcmeta", "{\"pack\":{\"pack_format\":97,\"description\":\"x\"}}");
        assertTrue(has(check(m), PackCheck.Level.ERROR, "needs min_format and max_format"));
        m.put("pack.mcmeta", "{\"pack\":{\"min_format\":97,\"description\":\"x\"}}");
        assertTrue(has(check(m), PackCheck.Level.ERROR, "needs both min_format and max_format"));
        m.put("pack.mcmeta", "{\"pack\":{\"min_format\":[97,0],\"max_format\":[97,5],\"description\":\"x\"}}");
        assertEquals(List.of(), check(m).problems());
        m.put("pack.mcmeta", "{nope");
        assertTrue(check(m).fatal());
    }

    @Test
    void fontProblemsAreErrors() throws Exception {
        Map<String, Object> m = base();
        m.remove("assets/phuwmc/textures/font/bt.png");
        assertTrue(has(check(m), PackCheck.Level.ERROR, "assets/phuwmc/textures/font/bt.png isn't in the pack"));

        m = base();
        m.put("assets/phuwmc/font/ranks.json", "{\"providers\":[{\"type\":\"bitmap\",\"file\":\"phuwmc:font/admin.png\","
                + "\"height\":8,\"ascent\":9,\"chars\":[\"\\ue000\"]}]}");
        PackCheck.Result r = check(m);
        assertTrue(has(r, PackCheck.Level.ERROR, "ascent 9 is more than height 8"), r.problems().toString());
        // bt is no longer drawn by the font: its :bt: would be a box.
        assertTrue(has(r, PackCheck.Level.ERROR, "The glyph 'bt' uses U+E005"), r.problems().toString());

        m = base();
        m.put("assets/phuwmc/textures/font/admin.png", png(39, 7));
        m.put("assets/phuwmc/font/ranks.json", "{\"providers\":[{\"type\":\"bitmap\",\"file\":\"phuwmc:font/admin.png\","
                + "\"height\":8,\"ascent\":8,\"chars\":[\"\\ue000\",\"\\ue001\"]},"
                + "{\"type\":\"bitmap\",\"file\":\"phuwmc:font/bt.png\",\"height\":8,\"ascent\":8,\"chars\":[\"\\ue005\"]}]}");
        assertTrue(has(check(m), PackCheck.Level.ERROR, "can't be split into 1 x 2"));

        m = base();
        m.put("assets/phuwmc/font/ranks.json", "{\"providers\":[{\"type\":\"bitmap\",\"file\":\"phuwmc:font/admin.png\","
                + "\"height\":8,\"ascent\":8,\"chars\":[\"\\ue000\"]},"
                + "{\"type\":\"bitmap\",\"file\":\"phuwmc:font/bt.png\",\"height\":8,\"ascent\":8,\"chars\":[\"\\ue000\"]}]}");
        r = check(m);
        assertTrue(has(r, PackCheck.Level.WARNING, "U+E000 is drawn twice"), r.problems().toString());

        m = base();
        m.put("assets/phuwmc/font/ranks.json", "{\"providers\": [ {\"type\":\"bitmap\" ");
        assertTrue(has(check(m), PackCheck.Level.ERROR, "ranks.json is not valid JSON"));

        m = base();
        m.put("assets/phuwmc/textures/font/bt.png", "not a png");
        assertTrue(has(check(m), PackCheck.Level.ERROR, "bt.png is not a readable PNG"));
    }

    @Test
    void withoutTheManifestGlyphNamesComeFromTheFonts() throws Exception {
        Map<String, Object> m = base();
        m.remove("phuwmc-glyphs.json");
        m.put("assets/minecraft/font/default.json", "{\"providers\":[{\"type\":\"bitmap\",\"file\":\"minecraft:font/custom/heart-red.png\","
                + "\"height\":9,\"ascent\":8,\"chars\":[\"\\ue100\"]}]}");
        m.put("assets/minecraft/textures/font/custom/heart-red.png", png(9, 9));
        m.put("assets/phuwmc/textures/Bad Name.png", png(1, 1));
        PackCheck.Result r = check(m);
        assertEquals(Map.of("admin", new Glyphs.Glyph("\ue000", Key.key("phuwmc:ranks")),
                "bt", new Glyphs.Glyph("\ue005", Key.key("phuwmc:ranks")),
                "heart-red", new Glyphs.Glyph("\ue100", Key.key("minecraft:default"))), r.glyphs());
        assertEquals("the pack's fonts (image file names)", r.glyphSource());
        assertTrue(has(r, PackCheck.Level.WARNING, "capital letters, spaces"), r.problems().toString());
    }

    @Test
    void soundsAndModelsThatPointAtMissingFiles() throws Exception {
        Map<String, Object> m = base();
        m.put("assets/phuwmc/sounds.json", "{\"ambient.wind\":{\"sounds\":[\"phuwmc:ambient/wind\"]}}");
        m.put("assets/phuwmc/models/item/coin.json", "{\"textures\":{\"layer0\":\"phuwmc:item/coin\"}}");
        PackCheck.Result r = check(m);
        assertTrue(has(r, PackCheck.Level.WARNING, "phuwmc:ambient/wind"), r.problems().toString());
        assertTrue(has(r, PackCheck.Level.WARNING, "phuwmc:item/coin"), r.problems().toString());
        m.put("assets/phuwmc/sounds/ambient/wind.ogg", "x");
        m.put("assets/phuwmc/textures/item/coin.png", png(16, 16));
        assertEquals(List.of(), check(m).problems());
    }

    @Test
    void serverFormatFromVersionJson() {
        assertEquals(new PackCheck.Format(97, 1), ServerPackFormat.parse(
                "{\"id\":\"26.3\",\"pack_version\":{\"resource_major\":97,\"resource_minor\":1,\"data_major\":101,\"data_minor\":0}}"));
        assertEquals(new PackCheck.Format(46, 0), ServerPackFormat.parse("{\"pack_version\":{\"resource\":46,\"data\":48}}"));
        assertEquals(new PackCheck.Format(15, 0), ServerPackFormat.parse("{\"pack_version\":15}"));
        assertNull(ServerPackFormat.parse("{\"id\":\"x\"}"));
    }
}
