package com.phuwmc.core.resourcepack;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackExtrasTest {

    private static byte[] zip(Map<String, String> files) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (var e : files.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static Map<String, byte[]> unzip(byte[] bytes) throws Exception {
        Map<String, byte[]> out = new HashMap<>();
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                out.put(e.getName(), z.readAllBytes());
            }
        }
        return out;
    }

    @Test
    void addsTheLogoToThePacksFontOnAFreeCharacter() throws Exception {
        String font = "{\"providers\":[{\"type\":\"bitmap\",\"file\":\"phuwmc:font/admin.png\",\"height\":9,\"ascent\":8,\"chars\":[\"\\ue8ff\"]}]}";
        byte[] pack = zip(Map.of("pack.mcmeta", "{}", "assets/phuwmc/font/ranks.json", font, "assets/phuwmc/textures/font/admin.png", "x"));
        byte[] png = {1, 2, 3};
        PackExtras.Result r = PackExtras.merge(pack, "phuwmc:ranks", Map.of("admin", "\ue8ff"),
                List.of(new PackExtras.Glyph("logo", png, 32, 8)));
        assertEquals("\ue8fe", r.chars().get("logo"), "U+E8FF is taken by the pack, so the next one down");
        Map<String, byte[]> files = unzip(r.bytes());
        assertArrayEquals(png, files.get("assets/phuwmc/textures/font/phuwmc_extra_logo.png"));
        String merged = new String(files.get("assets/phuwmc/font/ranks.json"), StandardCharsets.UTF_8);
        assertTrue(merged.contains("admin.png") && merged.contains("phuwmc_extra_logo.png"), merged);
        assertTrue(files.containsKey("pack.mcmeta") && files.containsKey("assets/phuwmc/textures/font/admin.png"));
        // The same input always gives the same bytes (so the checksum doesn't change for nothing).
        assertArrayEquals(r.bytes(), PackExtras.merge(pack, "phuwmc:ranks", Map.of("admin", "\ue8ff"),
                List.of(new PackExtras.Glyph("logo", png, 32, 8))).bytes());
    }

    @Test
    void theOwnersGlyphWithTheSameNameWins() throws Exception {
        byte[] pack = zip(Map.of("pack.mcmeta", "{}"));
        PackExtras.Result r = PackExtras.merge(pack, "phuwmc:ranks", Map.of("logo", "\ue000"),
                List.of(new PackExtras.Glyph("logo", new byte[]{1}, 32, 8)));
        assertTrue(r.chars().isEmpty());
        assertArrayEquals(pack, r.bytes());
    }
}
