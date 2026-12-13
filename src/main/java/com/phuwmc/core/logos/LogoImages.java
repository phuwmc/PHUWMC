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
 * The model is the picture pushed out into 3D ("thickness" pixels deep): solid pixels become a
 * block with sides in their own colours, see-through pixels stay holes.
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

    /** Alpha above which a pixel counts as solid (Minecraft drops pixels below about 10%). */
    static final int SOLID_ALPHA = 26;

    /**
     * The model: the picture on a front and a back face, with sides built round every solid pixel
     * that borders a see-through one (or the edge of the picture), so the logo is a real block of
     * letters "thickness" pixels deep. Each side face takes its colour from the pixel it belongs to,
     * and neighbouring edges are merged into one long face, so even big logos stay a few thousand faces.
     * The sides are shaded by Minecraft (darker underneath and on the sides), the picture is not.
     */
    static String model(Image image, int thickness) {
        int depth = Math.max(1, Math.min(MAX_THICKNESS, thickness));
        int w = image.width(), h = image.height();
        boolean[][] solid = solid(image);
        double longest = Math.max(w, h);
        double step = 16.0 / longest; // one image pixel, in model units
        // The longest side fills the model's 16 units; the picture sits in the middle.
        double x0 = 8 - w * step / 2, yTop = 8 + h * step / 2;
        // Models must stay within -16..32: a tiny picture can't be pushed out further than that.
        double half = Math.min(24, depth * step / 2);
        double z0 = 8 - half, z1 = 8 + half;
        double t = 16.0 / image.side(); // one image pixel, in texture units
        String tex = ",\"texture\":\"#0\"}";
        StringBuilder sb = new StringBuilder("{\"textures\":{\"0\":\"phuwmc:item/logo/").append(image.name())
                .append("\",\"particle\":\"phuwmc:item/logo/").append(image.name()).append("\"},\"elements\":[");
        // Front (south) and back (north): the whole picture; see-through pixels show nothing. The back
        // is the front seen from behind, so it reads mirrored, like any real sign: anything else would
        // put the picture out of line with its own sides.
        String front = "{\"uv\":[0,0," + num(w * t) + "," + num(h * t) + "]" + tex;
        String back = "{\"uv\":[" + num(w * t) + ",0,0," + num(h * t) + "]" + tex;
        element(sb, x0, yTop - h * step, z0, x0 + w * step, yTop, z1, false, "\"north\":" + back + ",\"south\":" + front);
        // Tops and bottoms of solid runs along each row.
        for (int y = 0; y < h; y++) {
            for (int dir = -1; dir <= 1; dir += 2) {
                int x = 0;
                while (x < w) {
                    if (!edge(solid, x, y, 0, dir)) {
                        x++;
                        continue;
                    }
                    int start = x;
                    while (x < w && edge(solid, x, y, 0, dir)) {
                        x++;
                    }
                    double fy = dir < 0 ? yTop - y * step : yTop - (y + 1) * step;
                    String face = "{\"uv\":[" + num(start * t) + "," + num((y + 0.25) * t) + "," + num(x * t) + "," + num((y + 0.75) * t) + "]" + tex;
                    element(sb, x0 + start * step, fy, z0, x0 + x * step, fy, z1, true, (dir < 0 ? "\"up\":" : "\"down\":") + face);
                }
            }
        }
        // Left and right sides of solid runs down each column.
        for (int x = 0; x < w; x++) {
            for (int dir = -1; dir <= 1; dir += 2) {
                int y = 0;
                while (y < h) {
                    if (!edge(solid, x, y, dir, 0)) {
                        y++;
                        continue;
                    }
                    int start = y;
                    while (y < h && edge(solid, x, y, dir, 0)) {
                        y++;
                    }
                    double fx = dir < 0 ? x0 + x * step : x0 + (x + 1) * step;
                    String face = "{\"uv\":[" + num((x + 0.25) * t) + "," + num(start * t) + "," + num((x + 0.75) * t) + "," + num(y * t) + "]" + tex;
                    element(sb, fx, yTop - y * step, z0, fx, yTop - start * step, z1, true, (dir < 0 ? "\"west\":" : "\"east\":") + face);
                }
            }
        }
        return sb.append("]}").toString();
    }

    /** Whether the solid pixel (x, y) has a see-through neighbour (or the picture's edge) at (x + dx, y + dy). */
    private static boolean edge(boolean[][] solid, int x, int y, int dx, int dy) {
        if (!solid[y][x]) {
            return false;
        }
        int nx = x + dx, ny = y + dy;
        return ny < 0 || ny >= solid.length || nx < 0 || nx >= solid[0].length || !solid[ny][nx];
    }

    private static boolean[][] solid(Image image) {
        boolean[][] solid = new boolean[image.height()][image.width()];
        try {
            BufferedImage texture = ImageIO.read(new ByteArrayInputStream(image.texture()));
            for (int y = 0; y < image.height(); y++) {
                for (int x = 0; x < image.width(); x++) {
                    solid[y][x] = (texture.getRGB(x, y) >>> 24) >= SOLID_ALPHA;
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("the logo texture could not be read back", e);
        }
        return solid;
    }

    private static void element(StringBuilder sb, double fx, double fy, double fz, double tx, double ty, double tz, boolean shade, String faces) {
        if (sb.charAt(sb.length() - 1) != '[') {
            sb.append(',');
        }
        sb.append("{\"from\":[").append(num(fx)).append(',').append(num(fy)).append(',').append(num(fz))
                .append("],\"to\":[").append(num(tx)).append(',').append(num(ty)).append(',').append(num(tz))
                .append("],\"shade\":").append(shade).append(",\"faces\":{").append(faces).append("}}");
    }

    private static String num(double v) {
        String s = String.format(Locale.ROOT, "%.4f", v);
        s = s.contains(".") ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
        return s;
    }
}
