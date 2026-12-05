package com.phuwmc.core.locator;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FacesTest {

    @Test
    void faceWithTheHatOnTop() throws Exception {
        BufferedImage skin = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
        for (int y = 8; y < 16; y++) {
            for (int x = 8; x < 16; x++) {
                skin.setRGB(x, y, 0xFF0000FF); // face: blue
            }
        }
        skin.setRGB(40, 8, 0xFFFF0000); // one hat pixel: red, top-left
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(skin, "png", out);
        BufferedImage face = ImageIO.read(new ByteArrayInputStream(Faces.face(out.toByteArray())));
        assertEquals(8, face.getWidth());
        assertEquals(0xFFFF0000, face.getRGB(0, 0), "the hat layer covers the face");
        assertEquals(0xFF0000FF, face.getRGB(3, 3));
    }

    @Test
    void stylePaths() {
        UUID id = UUID.fromString("a56bac70-848b-34e1-927b-97b79d0bfffe");
        assertEquals("assets/phuwmc/waypoint_style/face_a56bac70848b34e1927b97b79d0bfffe.json", LocatorModule.stylePath(id));
    }
}
