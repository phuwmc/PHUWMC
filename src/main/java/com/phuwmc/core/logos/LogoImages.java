package com.phuwmc.core.logos;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Turns a logo picture (a PNG from plugins/PHUWMC/logos/) into resource pack files: a texture,
 * a model and an item definition, so an item display can show it in the world.
 *
 * The model is a stack of flat sheets, one image pixel apart, each drawn on both sides. From the
 * front and the back the picture reads the right way round; from the side the sheets look like
 * one solid slab as thick as the "thickness" setting.
 */
public final class LogoImages {

    /** File names (without .png) that can be used: they become part of a resource pack path. */
    public static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");
    /** The longest side a logo may have, in pixels. */
    public static final int MAX_SIDE = 512;
    public static final int MAX_THICKNESS = 16;

    /** @param texture the picture in the top left corner of a square whose side is a power of two */
    public record Image(String name, int width, int height, int side, byte[] texture) {

        /** Height of the picture in blocks when it is shown this many blocks wide. */
        public double heightFor(double widthBlocks) {
            return widthBlocks * height / width;
        }

        /** The item display scale that makes the picture this many blocks wide. */
        public float scaleFor(double widthBlocks) {
            return (float) (widthBlocks * Math.max(width, height) / width);
        }
    }

    private LogoImages() {
    }

    /** The name a file gets, or null if the file name can't be used. */
    public static String nameOf(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".png")) {
            return null;
        }
        String name = lower.substring(0, lower.length() - 4);
        return NAME.matcher(name).matches() ? name : null;
    }

    /** Reads a PNG. Throws with a message for the owner if it can't be used. */
    public static Image read(String name, byte[] png) throws IOException {
        BufferedImage source = ImageIO.read(new ByteArrayInputStream(png));
        if (source == null) {
            throw new IOException("it is not a PNG picture");
        }
        int w = source.getWidth(), h = source.getHeight();
        if (w > MAX_SIDE || h > MAX_SIDE) {
            throw new IOException("it is " + w + " x " + h + " pixels; the most is " + MAX_SIDE + " x " + MAX_SIDE);
        }
        // Minecraft keeps blocks sharp at a distance only while every texture's sides are powers of two.
        int side = 16;
        while (side < Math.max(w, h)) {
            side *= 2;
        }
        BufferedImage square = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = square.createGraphics();
        g.drawImage(source, 0, 0, null);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(square, "png", out);
        return new Image(name, w, h, side, out.toByteArray());
    }

    /** The item model key an item display uses for this logo: phuwmc:logo/&lt;name&gt;. */
    public static String itemModel(String name) {
        return "logo/" + name;
    }

    /** The pack files for one logo (path inside the pack -> bytes). */
    public static Map<String, byte[]> files(Image image, int thickness) {
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("assets/phuwmc/textures/item/logo/" + image.name() + ".png", image.texture());
        files.put("assets/phuwmc/models/item/logo/" + image.name() + ".json", model(image, thickness).getBytes(StandardCharsets.UTF_8));
        files.put("assets/phuwmc/items/logo/" + image.name() + ".json",
                ("{\"model\":{\"type\":\"minecraft:model\",\"model\":\"phuwmc:item/logo/" + image.name() + "\"}}").getBytes(StandardCharsets.UTF_8));
        return files;
    }

    static String model(Image image, int thickness) {
        int sheets = Math.max(1, Math.min(MAX_THICKNESS, thickness));
        double longest = Math.max(image.width(), image.height());
        // The longest side fills the model's 16 units; the picture sits in the middle.
        double mw = 16.0 * image.width() / longest, mh = 16.0 * image.height() / longest;
        double x0 = 8 - mw / 2, x1 = 8 + mw / 2, y0 = 8 - mh / 2, y1 = 8 + mh / 2;
        double u1 = 16.0 * image.width() / image.side(), v1 = 16.0 * image.height() / image.side();
        double step = 16.0 / longest; // one image pixel
        String uv = "\"uv\":[0,0," + num(u1) + "," + num(v1) + "],\"texture\":\"#0\"";
        StringBuilder sb = new StringBuilder("{\"textures\":{\"0\":\"phuwmc:item/logo/").append(image.name())
                .append("\",\"particle\":\"phuwmc:item/logo/").append(image.name()).append("\"},\"elements\":[");
        for (int i = 0; i < sheets; i++) {
            double z = 8 + (i - (sheets - 1) / 2.0) * step;
            if (i > 0) {
                sb.append(',');
            }
            sb.append("{\"from\":[").append(num(x0)).append(',').append(num(y0)).append(',').append(num(z))
                    .append("],\"to\":[").append(num(x1)).append(',').append(num(y1)).append(',').append(num(z))
                    .append("],\"shade\":false,\"faces\":{\"north\":{").append(uv).append("},\"south\":{").append(uv).append("}}}");
        }
        return sb.append("]}").toString();
    }

    private static String num(double v) {
        String s = String.format(Locale.ROOT, "%.4f", v);
        s = s.contains(".") ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
        return s;
    }
}
