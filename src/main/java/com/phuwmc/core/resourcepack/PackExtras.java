package com.phuwmc.core.resourcepack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Images PHUWMC adds to the owner's resource pack before serving it: the server logo for
 * the tab list, and (later) other generated textures. The owner's pack file is never
 * changed; the merged copy is what players download.
 *
 * <p>Each extra becomes a bitmap glyph in the pack's own font (the one the glyph names use),
 * on a private-use character the pack doesn't use yet, so it works as {@code <glyph:name>}.
 */
public final class PackExtras {

    /** One image to add as a glyph. */
    public record Glyph(String name, byte[] png, int height, int ascent) {
    }

    /** The merged pack and the characters the new glyphs were given. */
    public record Result(byte[] bytes, Map<String, String> chars) {
    }

    private PackExtras() {
    }

    /**
     * Adds the glyphs to a pack. Names the pack already has are left alone (the owner's wins).
     *
     * @param font the pack's font, e.g. "phuwmc:ranks"
     */
    public static Result merge(byte[] pack, String font, java.util.Set<String> existingGlyphs, List<Glyph> glyphs) throws IOException {
        return merge(pack, font, existingGlyphs, glyphs, Map.of());
    }

    /** Also adds whole files (path inside the pack -> bytes); the owner's files with the same path win. */
    public static Result merge(byte[] pack, String font, java.util.Set<String> existingGlyphs, List<Glyph> glyphs,
                               Map<String, byte[]> files) throws IOException {
        List<Glyph> todo = new ArrayList<>();
        for (Glyph g : glyphs) {
            if (!existingGlyphs.contains(g.name())) {
                todo.add(g);
            }
        }
        if (todo.isEmpty() && files.isEmpty()) {
            return new Result(pack, Map.of());
        }
        String ns = font.substring(0, font.indexOf(':'));
        String fontPath = "assets/" + ns + "/font/" + font.substring(font.indexOf(':') + 1) + ".json";

        // Read every entry (packs are small: a few MB at most).
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(pack))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                if (!e.isDirectory()) {
                    entries.put(e.getName(), zip.readAllBytes());
                }
            }
        }
        for (var f : files.entrySet()) {
            entries.putIfAbsent(f.getKey(), f.getValue());
        }
        JsonObject fontJson;
        if (entries.containsKey(fontPath)) {
            fontJson = JsonParser.parseString(new String(entries.get(fontPath), StandardCharsets.UTF_8)).getAsJsonObject();
        } else {
            fontJson = new JsonObject();
        }
        JsonArray providers = fontJson.has("providers") ? fontJson.getAsJsonArray("providers") : new JsonArray();
        Set<Integer> used = new HashSet<>();
        for (JsonElement p : providers) {
            JsonObject o = p.getAsJsonObject();
            if (o.has("chars")) {
                for (JsonElement row : o.getAsJsonArray("chars")) {
                    row.getAsString().codePoints().forEach(used::add);
                }
            }
        }
        Map<String, String> chars = new LinkedHashMap<>();
        int next = 0xE8FF; // high in the private-use area, away from the Studio's U+E000 upwards
        for (Glyph g : todo) {
            while (used.contains(next)) {
                next--;
            }
            String ch = new String(Character.toChars(next));
            used.add(next);
            String texture = "phuwmc_extra_" + g.name() + ".png";
            entries.put("assets/" + ns + "/textures/font/" + texture, g.png());
            JsonObject provider = new JsonObject();
            provider.addProperty("type", "bitmap");
            provider.addProperty("file", ns + ":font/" + texture);
            provider.addProperty("height", g.height());
            provider.addProperty("ascent", Math.min(g.ascent(), g.height()));
            JsonArray row = new JsonArray();
            row.add(ch);
            provider.add("chars", row);
            providers.add(provider);
            chars.put(g.name(), ch);
        }
        if (!todo.isEmpty()) {
            fontJson.add("providers", providers);
            entries.put(fontPath, fontJson.toString().getBytes(StandardCharsets.UTF_8));
            // Name them in phuwmc-glyphs.json too, so the glyph registry read from the served pack has them.
            JsonObject manifest = new JsonObject();
            byte[] old = entries.get(PackCheck.MANIFEST);
            if (old != null) {
                try {
                    manifest = JsonParser.parseString(new String(old, StandardCharsets.UTF_8)).getAsJsonObject();
                } catch (RuntimeException e) {
                    manifest = new JsonObject();
                }
            }
            if (!manifest.has("font")) {
                manifest.addProperty("font", font);
            }
            JsonArray list = manifest.get("glyphs") instanceof JsonArray a ? a : new JsonArray();
            for (var c : chars.entrySet()) {
                JsonObject g = new JsonObject();
                g.addProperty("name", c.getKey());
                g.addProperty("char", c.getValue());
                g.addProperty("font", font);
                g.addProperty("added-by", "PHUWMC");
                list.add(g);
            }
            manifest.add("glyphs", list);
            entries.put(PackCheck.MANIFEST, manifest.toString().getBytes(StandardCharsets.UTF_8));
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream(pack.length + 4096);
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (var e : entries.entrySet()) {
                ZipEntry ze = new ZipEntry(e.getKey());
                ze.setTime(315532800000L); // fixed time, so the same pack always gives the same checksum
                zip.putNextEntry(ze);
                zip.write(e.getValue());
                zip.closeEntry();
            }
        }
        return new Result(out.toByteArray(), Map.copyOf(chars));
    }
}
