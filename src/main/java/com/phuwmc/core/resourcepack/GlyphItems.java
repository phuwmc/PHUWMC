package com.phuwmc.core.resourcepack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.core.core.Glyphs;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Item pictures made from the pack's own glyphs, so a menu button can show {@code :coin_gold:} or
 * {@code :star_gold:} exactly as the pack draws it. For each named glyph the picture is copied out of
 * its font image (one cell of it, when the image holds several) to
 * assets/phuwmc/textures/item/glyph/&lt;name&gt;.png, with an item model phuwmc:glyph/&lt;name&gt;.
 * (Item models can't use the font images where they are: those aren't in the item atlas.)
 */
final class GlyphItems {

    /** Glyph names that are safe as file names. */
    private static final Pattern NAME = Pattern.compile("[a-z0-9_\\-]{1,32}");

    record Result(Map<String, byte[]> files, java.util.Set<String> names) {
    }

    private GlyphItems() {
    }

    static Result of(byte[] pack, Map<String, Glyphs.Glyph> glyphs) {
        Map<String, byte[]> files = new LinkedHashMap<>();
        java.util.Set<String> names = new java.util.TreeSet<>();
        if (pack == null || glyphs == null || glyphs.isEmpty()) {
            return new Result(files, names);
        }
        Map<String, byte[]> entries = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(pack))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                String n = e.getName();
                if (!e.isDirectory() && (n.contains("/font/") && (n.endsWith(".json") || n.endsWith(".png")) || n.contains("/textures/"))) {
                    entries.put(n, zip.readAllBytes());
                }
            }
        } catch (IOException e) {
            return new Result(files, names);
        }
        // Font file -> its providers.
        Map<String, JsonArray> fonts = new HashMap<>();
        for (var g : glyphs.entrySet()) {
            String name = g.getKey();
            Glyphs.Glyph glyph = g.getValue();
            if (!NAME.matcher(name).matches() || glyph.chars() == null || glyph.chars().codePointCount(0, glyph.chars().length()) != 1) {
                continue;
            }
            int cp = glyph.chars().codePointAt(0);
            String fontPath = "assets/" + glyph.font().namespace() + "/font/" + glyph.font().value() + ".json";
            JsonArray providers = fonts.computeIfAbsent(fontPath, path -> {
                byte[] b = entries.get(path);
                if (b == null) {
                    return new JsonArray();
                }
                try {
                    JsonElement root = JsonParser.parseString(new String(b, StandardCharsets.UTF_8));
                    return root.isJsonObject() && root.getAsJsonObject().get("providers") instanceof JsonArray a ? a : new JsonArray();
                } catch (RuntimeException ex) {
                    return new JsonArray();
                }
            });
            byte[] png = picture(providers, cp, entries);
            if (png == null) {
                continue;
            }
            files.put("assets/phuwmc/textures/item/glyph/" + name + ".png", png);
            files.put("assets/phuwmc/models/item/glyph/" + name + ".json",
                    ("{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"phuwmc:item/glyph/" + name + "\"}}").getBytes(StandardCharsets.UTF_8));
            files.put("assets/phuwmc/items/glyph/" + name + ".json",
                    ("{\"model\":{\"type\":\"minecraft:model\",\"model\":\"phuwmc:item/glyph/" + name + "\"}}").getBytes(StandardCharsets.UTF_8));
            names.add(name);
        }
        return new Result(files, names);
    }

    /** The glyph's picture: its bitmap provider's image, or its cell of it. Null when it isn't a bitmap glyph. */
    private static byte[] picture(JsonArray providers, int cp, Map<String, byte[]> entries) {
        for (JsonElement pe : providers) {
            if (!pe.isJsonObject()) {
                continue;
            }
            JsonObject p = pe.getAsJsonObject();
            if (!"bitmap".equals(p.has("type") ? p.get("type").getAsString().replace("minecraft:", "") : "") || !p.has("file") || !p.has("chars")) {
                continue;
            }
            JsonArray rows = p.getAsJsonArray("chars");
            int rowCount = rows.size(), row = -1, col = -1, cols = 0;
            for (int r = 0; r < rowCount && row < 0; r++) {
                int[] cps = rows.get(r).getAsString().codePoints().toArray();
                cols = Math.max(cols, cps.length);
                for (int c = 0; c < cps.length; c++) {
                    if (cps[c] == cp) {
                        row = r;
                        col = c;
                        break;
                    }
                }
            }
            if (row < 0) {
                continue;
            }
            for (int r = 0; r < rowCount; r++) {
                cols = Math.max(cols, rows.get(r).getAsString().codePointCount(0, rows.get(r).getAsString().length()));
            }
            String file = p.get("file").getAsString();
            String ns = file.contains(":") ? file.substring(0, file.indexOf(':')) : "minecraft";
            String path = file.contains(":") ? file.substring(file.indexOf(':') + 1) : file;
            byte[] png = entries.get("assets/" + ns + "/textures/" + path);
            if (png == null) {
                return null;
            }
            if (rowCount == 1 && cols == 1) {
                return png;
            }
            try {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
                if (img == null) {
                    return null;
                }
                int w = img.getWidth() / Math.max(1, cols), h = img.getHeight() / Math.max(1, rowCount);
                if (w <= 0 || h <= 0) {
                    return null;
                }
                BufferedImage cell = img.getSubimage(col * w, row * h, w, h);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                ImageIO.write(cell, "png", out);
                return out.toByteArray();
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }
        return null;
    }
}
