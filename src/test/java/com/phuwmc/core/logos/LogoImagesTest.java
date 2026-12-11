package com.phuwmc.core.logos;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogoImagesTest {

    private static byte[] png(int w, int h) throws IOException {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(w - 1, h - 1, 0xFFFF0000);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    @Test
    void fileNamesBecomeNamesOnlyWhenTheyAreSafeInAPackPath() {
        assertEquals("sumo", LogoImages.nameOf("Sumo.PNG"));
        assertEquals("build-battle_2", LogoImages.nameOf("build-battle_2.png"));
        assertNull(LogoImages.nameOf("my logo.png"));
        assertNull(LogoImages.nameOf("../evil.png"));
        assertNull(LogoImages.nameOf("notes.txt"));
    }

    @Test
    void thePictureSitsInTheCornerOfAPowerOfTwoSquare() throws IOException {
        LogoImages.Image image = LogoImages.read("wide", png(156, 70));
        assertEquals(156, image.width());
        assertEquals(70, image.height());
        assertEquals(256, image.side());
        BufferedImage texture = ImageIO.read(new ByteArrayInputStream(image.texture()));
        assertEquals(256, texture.getWidth());
        assertEquals(256, texture.getHeight());
        assertEquals(0xFFFF0000, texture.getRGB(155, 69), "the picture is at the top left, unscaled");
        assertEquals(0, texture.getRGB(200, 200) >>> 24, "the rest is see-through");
        assertEquals(16, LogoImages.read("tiny", png(3, 5)).side());
        assertEquals(64, LogoImages.read("exact", png(64, 64)).side());
    }

    @Test
    void sizesAreBlocksWide() throws IOException {
        LogoImages.Image wide = LogoImages.read("wide", png(200, 100));
        assertEquals(8f, wide.scaleFor(8), 1e-6, "the long side is the width: scale is the width");
        assertEquals(4.0, wide.heightFor(8), 1e-9);
        LogoImages.Image tall = LogoImages.read("tall", png(50, 100));
        assertEquals(8f, tall.scaleFor(4), 1e-6, "4 wide and twice as tall: the model's long side is 8 blocks");
        assertEquals(8.0, tall.heightFor(4), 1e-9);
    }

    @Test
    void picturesThatCantBeUsedSayWhy() {
        assertTrue(assertThrows(IOException.class, () -> LogoImages.read("big", png(600, 20))).getMessage().contains("512"));
        assertTrue(assertThrows(IOException.class, () -> LogoImages.read("text", "hello".getBytes(StandardCharsets.UTF_8))).getMessage().contains("PNG"));
    }

    @Test
    void theModelIsOneSheetPerPixelOfThicknessDrawnOnBothSides() throws IOException {
        LogoImages.Image image = LogoImages.read("wide", png(128, 64));
        Map<String, byte[]> files = LogoImages.files(image, 3);
        assertEquals(3, files.size());
        assertNotNull(files.get("assets/phuwmc/textures/item/logo/wide.png"));
        JsonObject item = JsonParser.parseString(new String(files.get("assets/phuwmc/items/logo/wide.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("phuwmc:item/logo/wide", item.getAsJsonObject("model").get("model").getAsString());
        JsonObject model = JsonParser.parseString(new String(files.get("assets/phuwmc/models/item/logo/wide.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("phuwmc:item/logo/wide", model.getAsJsonObject("textures").get("0").getAsString());
        JsonArray elements = model.getAsJsonArray("elements");
        assertEquals(3, elements.size());
        JsonObject middle = elements.get(1).getAsJsonObject();
        JsonArray from = middle.getAsJsonArray("from"), to = middle.getAsJsonArray("to");
        assertEquals(0.0, from.get(0).getAsDouble(), 1e-6);
        assertEquals(16.0, to.get(0).getAsDouble(), 1e-6);
        assertEquals(4.0, from.get(1).getAsDouble(), 1e-6, "half as tall as wide, in the middle");
        assertEquals(12.0, to.get(1).getAsDouble(), 1e-6);
        assertEquals(8.0, from.get(2).getAsDouble(), 1e-6);
        assertEquals(8.0, to.get(2).getAsDouble(), 1e-6);
        assertEquals(0.125, elements.get(2).getAsJsonObject().getAsJsonArray("from").get(2).getAsDouble() - 8.0, 1e-6, "sheets are one picture pixel apart");
        for (String face : new String[]{"north", "south"}) {
            JsonArray uv = middle.getAsJsonObject("faces").getAsJsonObject(face).getAsJsonArray("uv");
            assertEquals(16.0, uv.get(2).getAsDouble(), 1e-6, "128 of 128 texture pixels across");
            assertEquals(8.0, uv.get(3).getAsDouble(), 1e-6, "64 of 128 down");
        }
        assertEquals(LogoImages.MAX_THICKNESS, JsonParser.parseString(LogoImages.model(image, 99)).getAsJsonObject().getAsJsonArray("elements").size());
        assertEquals(1, JsonParser.parseString(LogoImages.model(image, 0)).getAsJsonObject().getAsJsonArray("elements").size());
    }

    @Test
    void theStarterPicturesAreInTheJarAndUsable() throws IOException {
        for (String name : LogosModule.BUNDLED) {
            try (InputStream in = getClass().getClassLoader().getResourceAsStream("logos/" + name + ".png")) {
                assertNotNull(in, name);
                LogoImages.Image image = LogoImages.read(name, in.readAllBytes());
                assertTrue(image.width() >= 100 && image.side() == 256, name + " " + image.width() + "x" + image.height());
            }
        }
    }
}
