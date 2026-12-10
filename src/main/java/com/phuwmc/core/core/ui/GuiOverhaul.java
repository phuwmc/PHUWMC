package com.phuwmc.core.core.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Minecraft's own interface (windows, buttons, tooltips, the hotbar) in the slate style of
 * PHUWMC's menu window: textures bundled in the jar under {@code pack-extras/gui/}, made by
 * {@code studio/gui-overhaul/build.py}. Unlike the rest of PHUWMC's art these replace
 * Minecraft's files (assets/minecraft/textures/gui/...), so they change every screen of the
 * game for players who load the pack; resourcepack.yml's gui-overhaul switches them off.
 */
public final class GuiOverhaul {

    private GuiOverhaul() {
    }

    /** Every pack file, by its path inside the pack. {@code resource} opens a file of the jar, or returns null. */
    public static Map<String, byte[]> load(Function<String, InputStream> resource) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        byte[] index = read(resource, "pack-extras/gui/index.json");
        for (JsonElement e : JsonParser.parseString(new String(index, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("files")) {
            String path = e.getAsString();
            if (!path.startsWith("assets/minecraft/textures/gui/") || path.contains("..")) {
                throw new IOException("pack-extras/gui/index.json names " + path + ", which is not an interface texture");
            }
            files.put(path, read(resource, "pack-extras/gui/" + path));
        }
        return java.util.Collections.unmodifiableMap(files);
    }

    private static byte[] read(Function<String, InputStream> resource, String path) throws IOException {
        try (InputStream in = resource.apply(path)) {
            if (in == null) {
                throw new IOException(path + " is missing from the plugin jar");
            }
            return in.readAllBytes();
        }
    }
}
