package com.phuwmc.core.locator;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/** Cuts a player's face out of their skin: the 8x8 face with the hat layer on top. */
public final class Faces {

    private Faces() {
    }

    /** @param skinPng a Minecraft skin (64x64 or the old 64x32) @return an 8x8 PNG */
    public static byte[] face(byte[] skinPng) throws IOException {
        BufferedImage skin = ImageIO.read(new ByteArrayInputStream(skinPng));
        if (skin == null || skin.getWidth() < 64 || skin.getHeight() < 32) {
            throw new IOException("not a skin image");
        }
        int scale = skin.getWidth() / 64; // HD skins
        BufferedImage face = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++) {
                int base = skin.getRGB((8 + x) * scale, (8 + y) * scale) | 0xFF000000;
                int hat = skin.getRGB((40 + x) * scale, (8 + y) * scale);
                face.setRGB(x, y, (hat >>> 24) > 0x80 ? hat | 0xFF000000 : base);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(face, "png", out);
        return out.toByteArray();
    }
}
