package com.phuwmc.core.resourcepack;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * The resource pack format of the Minecraft version this server runs, read from the
 * version.json that ships inside the server jar (so it is always right, never a guess).
 */
final class ServerPackFormat {

    private ServerPackFormat() {
    }

    /** The format, or null if version.json can't be found or read. */
    static PackCheck.Format detect() {
        for (ClassLoader loader : new ClassLoader[]{org.bukkit.Bukkit.class.getClassLoader(),
                Thread.currentThread().getContextClassLoader(), ClassLoader.getSystemClassLoader()}) {
            if (loader == null) {
                continue;
            }
            try (InputStream in = loader.getResourceAsStream("version.json")) {
                if (in != null) {
                    PackCheck.Format f = parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                    if (f != null) {
                        return f;
                    }
                }
            } catch (Exception ignored) {
                // try the next class loader
            }
        }
        return null;
    }

    /**
     * version.json's "pack_version": {"resource_major": 97, "resource_minor": 1, ...} (1.21.9+),
     * {"resource": 46, "data": 48} (1.20.x/1.21.x) or a plain number (older).
     */
    static PackCheck.Format parse(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        JsonElement pv = root.get("pack_version");
        if (pv == null) {
            return null;
        }
        if (pv.isJsonPrimitive()) {
            return new PackCheck.Format(pv.getAsInt(), 0);
        }
        JsonObject o = pv.getAsJsonObject();
        if (o.has("resource_major")) {
            return new PackCheck.Format(o.get("resource_major").getAsInt(), o.has("resource_minor") ? o.get("resource_minor").getAsInt() : 0);
        }
        if (o.has("resource")) {
            return new PackCheck.Format(o.get("resource").getAsInt(), 0);
        }
        return null;
    }
}
