package com.phuwmc.core.resourcepack;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BetterModelPackTest {

    @TempDir
    Path plugins;

    private static byte[] zip(Map<String, String> files) throws IOException {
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

    private static Map<String, String> sample() {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("pack.mcmeta", "{\"pack\":{\"pack_format\":1,\"description\":\"BetterModel\"}}");
        f.put("pack.png", "png");
        f.put("assets/bettermodel/models/item/a.json", "{}");
        f.put("assets/bettermodel/textures/item/a.png", "tex");
        f.put("bettermodel_old/assets/bettermodel/models/item/a.json", "{}");
        f.put("../evil.txt", "x");
        return f;
    }

    @Test
    void readsOnlyAssetsAndSkipsMetaAndOverlays() throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<>();
        int[] outside = {0};
        BetterModelPack.readZip(zip(sample()), out, outside);
        assertEquals(2, out.size());
        assertArrayEquals("tex".getBytes(StandardCharsets.UTF_8), out.get("assets/bettermodel/textures/item/a.png"));
        assertEquals(1, outside[0]);
    }

    @Test
    void defaultLocationIsBuildZipInPlugins() {
        BetterModelPack bm = new BetterModelPack(plugins);
        assertEquals(plugins.resolve("BetterModel/build.zip").normalize(), bm.location());
    }

    @Test
    void followsBetterModelConfig() throws IOException {
        Files.createDirectories(plugins.resolve("BetterModel"));
        Files.writeString(plugins.resolve("BetterModel/config.yml"), "pack-type: folder\nbuild-folder-location: BetterModel/out\n");
        BetterModelPack bm = new BetterModelPack(plugins);
        assertEquals(plugins.resolve("BetterModel/out").normalize(), bm.location());
        Files.writeString(plugins.resolve("BetterModel/config.yml"), "pack-type: none\n");
        assertNull(bm.location());
    }

    @Test
    void waitsForAStableFileThenReads() throws IOException {
        Path zip = plugins.resolve("BetterModel/build.zip");
        Files.createDirectories(zip.getParent());
        Files.write(zip, zip(sample()));
        BetterModelPack bm = new BetterModelPack(plugins);
        assertFalse(bm.refresh(true, false), "first sight of a new file waits one check");
        assertTrue(bm.refresh(true, false), "same file on the next check is read");
        assertEquals(2, bm.files().size());
        assertTrue(bm.state().ok());
        assertFalse(bm.refresh(true, false), "unchanged file is not read again");
        assertTrue(bm.refresh(false, false), "uninstalled: files are dropped");
        assertTrue(bm.files().isEmpty());
    }

    @Test
    void halfWrittenFileIsRetried() throws IOException {
        Path zip = plugins.resolve("BetterModel/build.zip");
        Files.createDirectories(zip.getParent());
        Files.write(zip, new byte[]{1, 2, 3});
        BetterModelPack bm = new BetterModelPack(plugins);
        assertFalse(bm.refresh(true, true));
        assertFalse(bm.state().ok());
        Files.write(zip, zip(sample()));
        assertTrue(bm.refresh(true, true));
        assertEquals(2, bm.files().size());
    }
}
