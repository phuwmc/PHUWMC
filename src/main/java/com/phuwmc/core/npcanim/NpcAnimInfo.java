package com.phuwmc.core.npcanim;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What PHUWMC knows about the animations in the NPC model (npcanimations/phuwmc_npc.json, made with
 * the model by tools/npc-animations/make-model.js): their names, lengths, and when the particles
 * that only the looking player sees go off.
 */
public final class NpcAnimInfo {

    /** Where a body part hits the ground: blocks to the NPC's right, up, and in front of it. */
    public record Hit(double time, double power, List<double[]> points) {
    }

    public record Anim(String name, String label, boolean idle, double length, boolean loop, List<Hit> hits,
                       double[] slash, double[] aura, double[] leaves, double rebuildGone, double[] rebuildBack, boolean sword) {
    }

    public static final String RESOURCE = "npcanimations/phuwmc_npc.json";
    public static final String MODEL_RESOURCE = "npcanimations/phuwmc_npc.bbmodel";

    private final String model;
    private final Map<String, Anim> anims;

    private NpcAnimInfo(String model, Map<String, Anim> anims) {
        this.model = model;
        this.anims = Collections.unmodifiableMap(anims);
    }

    /** The BetterModel model name (the file in plugins/BetterModel/players without .bbmodel). */
    public String model() {
        return model;
    }

    public Map<String, Anim> all() {
        return anims;
    }

    public Anim get(String name) {
        return name == null ? null : anims.get(name.toLowerCase(java.util.Locale.ROOT));
    }

    public List<String> names(boolean idle) {
        List<String> out = new ArrayList<>();
        anims.values().forEach(a -> {
            if (a.idle() == idle) {
                out.add(a.name());
            }
        });
        return out;
    }

    public static NpcAnimInfo load(InputStream in) throws IOException {
        if (in == null) {
            throw new IOException(RESOURCE + " is missing from the plugin jar");
        }
        try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            Map<String, Anim> anims = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("animations").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                List<Hit> hits = new ArrayList<>();
                if (o.has("hits")) {
                    for (JsonElement h : o.getAsJsonArray("hits")) {
                        JsonObject ho = h.getAsJsonObject();
                        List<double[]> points = new ArrayList<>();
                        for (JsonElement p : ho.getAsJsonArray("points")) {
                            points.add(numbers(p.getAsJsonArray()));
                        }
                        hits.add(new Hit(ho.get("time").getAsDouble(), ho.get("power").getAsDouble(), List.copyOf(points)));
                    }
                }
                double gone = -1;
                double[] back = new double[0];
                if (o.has("rebuild")) {
                    JsonObject r = o.getAsJsonObject("rebuild");
                    gone = r.get("gone").getAsDouble();
                    back = numbers(r.getAsJsonArray("back"));
                }
                anims.put(e.getKey(), new Anim(e.getKey(), o.get("label").getAsString(), "idle".equals(o.get("kind").getAsString()),
                        o.get("length").getAsDouble(), o.has("loop") && o.get("loop").getAsBoolean(), List.copyOf(hits),
                        o.has("slash") ? numbers(o.getAsJsonArray("slash")) : null,
                        o.has("aura") ? numbers(o.getAsJsonArray("aura")) : null,
                        o.has("leaves") ? numbers(o.getAsJsonArray("leaves")) : null,
                        gone, back, o.has("prop") && "sword".equals(o.get("prop").getAsString())));
            }
            return new NpcAnimInfo(root.get("model").getAsString(), anims);
        } catch (RuntimeException e) {
            throw new IOException(RESOURCE + " could not be read: " + e.getMessage(), e);
        }
    }

    private static double[] numbers(JsonArray a) {
        double[] out = new double[a.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = a.get(i).getAsDouble();
        }
        return out;
    }
}
