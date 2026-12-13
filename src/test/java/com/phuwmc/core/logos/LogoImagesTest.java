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

    private static JsonObject modelOf(LogoImages.Image image, int thickness) {
        return JsonParser.parseString(LogoImages.model(image, thickness)).getAsJsonObject();
    }

    private static double[] box(JsonObject element) {
        JsonArray f = element.getAsJsonArray("from"), t = element.getAsJsonArray("to");
        return new double[]{f.get(0).getAsDouble(), f.get(1).getAsDouble(), f.get(2).getAsDouble(),
                t.get(0).getAsDouble(), t.get(1).getAsDouble(), t.get(2).getAsDouble()};
    }

    @Test
    void theFilesAreATextureAModelAndAnItem() throws IOException {
        LogoImages.Image image = LogoImages.read("wide", png(128, 64));
        Map<String, byte[]> files = LogoImages.files(image, 3);
        assertEquals(3, files.size());
        assertNotNull(files.get("assets/phuwmc/textures/item/logo/wide.png"));
        JsonObject item = JsonParser.parseString(new String(files.get("assets/phuwmc/items/logo/wide.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("phuwmc:item/logo/wide", item.getAsJsonObject("model").get("model").getAsString());
        JsonObject model = JsonParser.parseString(new String(files.get("assets/phuwmc/models/item/logo/wide.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals("phuwmc:item/logo/wide", model.getAsJsonObject("textures").get("0").getAsString());
    }

    @Test
    void solidPixelsArePushedOutWithSidesInTheirOwnColours() throws IOException {
        // 4 x 2 pixels, see-through except a 2-pixel bar at the top middle.
        BufferedImage picture = new BufferedImage(4, 2, BufferedImage.TYPE_INT_ARGB);
        picture.setRGB(1, 0, 0xFFFF0000);
        picture.setRGB(2, 0, 0xFF00FF00);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(picture, "png", out);
        LogoImages.Image image = LogoImages.read("bar", out.toByteArray());
        JsonArray elements = modelOf(image, 2).getAsJsonArray("elements");
        // Front/back, the bar's top, its bottom, its left end and its right end.
        assertEquals(5, elements.size(), elements.toString());
        // One picture pixel is 4 model units (4 pixels fill 16); 2 deep is 8 units, in the middle.
        double[] front = box(elements.get(0).getAsJsonObject());
        assertEquals(0, front[0], 1e-6);
        assertEquals(16, front[3], 1e-6);
        assertEquals(4, front[1], 1e-6, "half as tall as wide, in the middle");
        assertEquals(12, front[4], 1e-6);
        assertEquals(4, front[2], 1e-6);
        assertEquals(12, front[5], 1e-6);
        JsonObject faces = elements.get(0).getAsJsonObject().getAsJsonObject("faces");
        assertTrue(faces.has("north") && faces.has("south") && faces.size() == 2);
        JsonArray southUv = faces.getAsJsonObject("south").getAsJsonArray("uv"), northUv = faces.getAsJsonObject("north").getAsJsonArray("uv");
        assertEquals(0, southUv.get(0).getAsDouble(), 1e-6, "the front reads left to right");
        assertEquals(4, southUv.get(2).getAsDouble(), 1e-6);
        assertEquals(4, northUv.get(0).getAsDouble(), 1e-6, "the back is the same picture seen from behind, lined up with the sides");
        assertEquals(0, northUv.get(2).getAsDouble(), 1e-6);
        assertEquals(false, elements.get(0).getAsJsonObject().get("shade").getAsBoolean(), "the picture keeps its colours");
        JsonObject top = elements.get(1).getAsJsonObject();
        double[] tb = box(top);
        assertEquals(4, tb[0], 1e-6);
        assertEquals(12, tb[3], 1e-6, "the two pixels share one top face");
        assertEquals(12, tb[1], 1e-6);
        assertEquals(12, tb[4], 1e-6);
        JsonArray uv = top.getAsJsonObject("faces").getAsJsonObject("up").getAsJsonArray("uv");
        assertEquals(1, uv.get(0).getAsDouble(), 1e-6, "its colours come from pixels 1 and 2 (texture is 16 wide)");
        assertEquals(3, uv.get(2).getAsDouble(), 1e-6);
        assertTrue(uv.get(1).getAsDouble() > 0 && uv.get(3).getAsDouble() < 1, "inside row 0");
        assertTrue(top.get("shade").getAsBoolean(), "the sides are shaded darker by the game");
        assertTrue(elements.get(2).getAsJsonObject().getAsJsonObject("faces").has("down"));
        assertTrue(elements.get(3).getAsJsonObject().getAsJsonObject("faces").has("west"));
        assertEquals(4, box(elements.get(3).getAsJsonObject())[0], 1e-6);
        assertTrue(elements.get(4).getAsJsonObject().getAsJsonObject("faces").has("east"));
        assertEquals(12, box(elements.get(4).getAsJsonObject())[0], 1e-6);
        // Thickness is clamped to 1..16 pixels.
        assertEquals(24, 8 - box(modelOf(image, 99).getAsJsonArray("elements").get(0).getAsJsonObject())[2], 1e-6,
                "16 pixels of 4 units would be 32 each way; models stop at -16..32");
        LogoImages.Image wide = LogoImages.read("wide", png(128, 64));
        assertEquals(LogoImages.MAX_THICKNESS * 0.125 / 2, 8 - box(modelOf(wide, 99).getAsJsonArray("elements").get(0).getAsJsonObject())[2], 1e-6);
        assertEquals(2, 8 - box(modelOf(image, 0).getAsJsonArray("elements").get(0).getAsJsonObject())[2], 1e-6);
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
