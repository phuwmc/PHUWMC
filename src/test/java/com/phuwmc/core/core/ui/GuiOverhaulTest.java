package com.phuwmc.core.core.ui;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuiOverhaulTest {

    private static InputStream resource(String path) {
        return GuiOverhaulTest.class.getClassLoader().getResourceAsStream(path);
    }

    @Test
    void everyListedFileIsInTheJarAndIsWhatItsNameSays() throws Exception {
        Map<String, byte[]> files = GuiOverhaul.load(GuiOverhaulTest::resource);
        assertTrue(files.size() > 300, "the overhaul is there: " + files.size());
        for (var e : files.entrySet()) {
            byte[] b = e.getValue();
            if (e.getKey().endsWith(".png")) {
                assertArrayEquals(new byte[]{(byte) 0x89, 'P', 'N', 'G'}, java.util.Arrays.copyOf(b, 4), e.getKey());
            } else {
                assertTrue(e.getKey().endsWith(".png.mcmeta"), e.getKey());
                com.google.gson.JsonParser.parseString(new String(b, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            }
        }
        for (String must : new String[]{"container/inventory.png", "container/generic_54.png", "sprites/widget/button.png",
                "sprites/widget/button_highlighted.png", "sprites/hud/hotbar.png", "sprites/tooltip/background.png"}) {
            assertTrue(files.containsKey("assets/minecraft/textures/gui/" + must), must);
        }
    }
}
