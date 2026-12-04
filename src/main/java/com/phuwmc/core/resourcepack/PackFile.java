package com.phuwmc.core.resourcepack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * A resource pack ZIP made by the PHUWMC generator: its bytes, SHA-1 checksum
 * and the glyph names from phuwmc-glyphs.json inside it.
 *
 * @param glyphs glyph name -> the character(s) it is drawn with
 * @param font   the font those characters belong to, e.g. "phuwmc:ranks"
 */
public record PackFile(byte[] bytes, String sha1, Map<String, String> glyphs, String font, List<String> warnings) {

    public static final String MANIFEST = "phuwmc-glyphs.json";
    private static final Pattern NAME = Pattern.compile("[a-z0-9_\\-]{1,32}");
    private static final Pattern FONT = Pattern.compile("[a-z0-9_.\\-]+:[a-z0-9_./\\-]+");

    public static PackFile read(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        String sha1 = sha1(bytes);
        List<String> warnings = new java.util.ArrayList<>();
        boolean hasMeta = false;
        String manifest = null;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.getName().equals("pack.mcmeta")) {
                    hasMeta = true;
                } else if (entry.getName().equals(MANIFEST)) {
                    manifest = new String(readLimited(zip, 1_000_000), StandardCharsets.UTF_8);
                }
            }
        }
        if (!hasMeta) {
            throw new IOException("This is not a resource pack: pack.mcmeta is missing from the ZIP's top level."
                    + " (If you re-zipped it, zip the files inside the folder, not the folder itself.)");
        }
        Map<String, String> glyphs = new LinkedHashMap<>();
        String font = "phuwmc:ranks";
        if (manifest == null) {
            warnings.add(MANIFEST + " is missing, so no glyph names are available."
                    + " Make the pack with the PHUWMC generator to use <glyph:name>.");
        } else {
            JsonObject root = JsonParser.parseString(manifest).getAsJsonObject();
            if (root.has("font")) {
                String f = root.get("font").getAsString().toLowerCase(Locale.ROOT);
                if (FONT.matcher(f).matches()) {
                    font = f;
                } else {
                    warnings.add("Invalid font id '" + f + "' in " + MANIFEST + ". Using phuwmc:ranks.");
                }
            }
            JsonArray list = root.has("glyphs") ? root.getAsJsonArray("glyphs") : new JsonArray();
            for (JsonElement element : list) {
                JsonObject glyph = element.getAsJsonObject();
                String name = glyph.get("name").getAsString().toLowerCase(Locale.ROOT);
                String chars = glyph.get("char").getAsString();
                if (!NAME.matcher(name).matches() || chars.isEmpty()) {
                    warnings.add("Skipping glyph '" + name + "': names use letters, numbers, - and _.");
                    continue;
                }
                if (glyphs.put(name, chars) != null) {
                    warnings.add("Glyph name '" + name + "' is used twice; the last one wins.");
                }
            }
        }
        return new PackFile(bytes, sha1, Map.copyOf(glyphs), font, List.copyOf(warnings));
    }

    private static byte[] readLimited(InputStream in, int limit) throws IOException {
        byte[] data = in.readNBytes(limit + 1);
        if (data.length > limit) {
            throw new IOException(MANIFEST + " is too large.");
        }
        return data;
    }

    public static String sha1(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
