package com.phuwmc.core.cosmetics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A pet from the resource pack: its parts, what hangs on what, and how each part moves. models/pets.json is made by
 * pack/cosmetics/make.py, together with the parts' pictures. Lengths are in pixels (16 to a block), and a pet looks north.
 * <p>
 * What a part does comes from its name: legs and arms swing as it walks, a head nods, a tail wags, wings beat.
 */
record PetRig(float scale, List<Part> parts) {

    record Part(String name, int parent, float[] pivot, float[] rotation, boolean drawn) {
    }

    /** Where a part is drawn: seen from the pet's feet, already turned the way the pet looks. */
    record Placed(Vector3f at, Quaternionf turned) {
    }

    /**
     * @param yaw    the way it looks, as the game counts it
     * @param stride how far along its step it is, in radians
     * @param walk   0 = stands still, 1 = walks at full swing
     * @param time   seconds, for what moves by itself
     * @param hop    0 to 1: how far it is in a happy jump with a turn in the air; 0 = none
     */
    record Motion(float yaw, double stride, double walk, double time, double hop) {
    }

    private static volatile Map<String, PetRig> all;

    static Map<String, PetRig> all() {
        if (all == null) {
            try (InputStream in = PetRig.class.getResourceAsStream("/models/pets.json")) {
                all = read(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
            } catch (Exception e) {
                throw new IllegalStateException("models/pets.json in the plugin can't be read", e);
            }
        }
        return all;
    }

    private static Map<String, PetRig> read(JsonObject from) {
        Map<String, PetRig> out = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> e : from.entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            List<Part> parts = new ArrayList<>();
            List<String> names = new ArrayList<>();
            for (JsonElement p : o.getAsJsonArray("parts")) {
                JsonObject part = p.getAsJsonObject();
                String parent = part.get("parent").isJsonNull() ? null : part.get("parent").getAsString();
                names.add(part.get("name").getAsString());
                parts.add(new Part(names.getLast(), parent == null ? -1 : names.indexOf(parent), three(part.getAsJsonArray("pivot")), three(part.getAsJsonArray("rotation")),
                        part.get("drawn").getAsBoolean()));
            }
            out.put(e.getKey(), new PetRig(o.get("scale").getAsFloat(), List.copyOf(parts)));
        }
        return out;
    }

    private static float[] three(JsonArray a) {
        return new float[]{a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()};
    }

    /** Degrees about x, y and z that a part is turned by its movement. */
    static float[] moves(String name, Motion m) {
        double swing = Math.sin(m.stride()) * m.walk(), side = name.contains("_b") ? -1 : 1;
        if (name.startsWith("leg")) {
            return new float[]{(float) (38 * swing * side), 0, 0};
        }
        if (name.startsWith("arm")) {
            return new float[]{(float) (-34 * swing * side), 0, (float) (side * -(4 + 3 * Math.sin(m.time() * 2)))};
        }
        if (name.startsWith("head")) {
            return new float[]{(float) (3 * Math.sin(m.time() * 1.3) + 4 * Math.sin(m.stride() * 2) * m.walk()), (float) (6 * Math.sin(m.time() * 0.6)), 0};
        }
        if (name.startsWith("tail")) {
            return new float[]{0, (float) ((10 + 14 * m.walk()) * Math.sin(m.time() * 4)), 0};
        }
        if (name.startsWith("wing")) { // stands up from its point, and beats outwards
            return new float[]{0, 0, (float) (side * (22 + 14 * Math.sin(m.time() * (3 + 9 * m.walk()))))};
        }
        if (name.startsWith("flap")) { // hangs down from its point
            return new float[]{0, 0, (float) (side * -(4 + 26 * m.walk() * Math.abs(Math.sin(m.time() * 9))))};
        }
        if (name.startsWith("wisp") || name.startsWith("ear") || name.startsWith("mushrooms") || name.startsWith("spores")) {
            double s = name.endsWith("_right") ? -1 : 1;
            return new float[]{0, 0, (float) (s * (2 * Math.sin(m.time() * 2) + 5 * Math.sin(m.stride() * 2) * m.walk()))};
        }
        return new float[3];
    }

    /** Where every part is now; a part that isn't drawn has null. */
    List<Placed> pose(Motion m) {
        List<Matrix4f> worlds = new ArrayList<>();
        List<Placed> out = new ArrayList<>();
        float bob = (float) (Math.abs(Math.sin(m.stride())) * m.walk() * 1.2), lift = (float) (Math.sin(Math.PI * m.hop()) * 7);
        double spin = m.hop() * m.hop() * (3 - 2 * m.hop()) * 360;
        Quaternionf facing = new Quaternionf().rotationY((float) Math.toRadians(-m.yaw() - spin));
        for (Part p : parts) {
            float[] r = moves(p.name(), m), s = p.rotation(), v = p.pivot();
            boolean leg = p.name().startsWith("leg");
            Matrix4f world = p.parent() < 0 ? new Matrix4f().translation(0, lift + (leg ? 0 : bob), 0) : new Matrix4f(worlds.get(p.parent()));
            world.translate(v[0], v[1], v[2]).rotateZYX(rad(s[2] + r[2]), rad(s[1] + r[1]), rad(s[0] + r[0]));
            Quaternionf q = world.getNormalizedRotation(new Quaternionf());
            Vector3f at = world.getTranslation(new Vector3f());
            worlds.add(world.translate(-v[0], -v[1], -v[2]));
            if (!p.drawn()) {
                out.add(null);
                continue;
            }
            // The game turns an item in the world half round, so that its north side looks the way the display does.
            Vector3f turned = new Vector3f(-at.x, at.y, -at.z).mul(scale / 16f);
            out.add(new Placed(facing.transform(turned), new Quaternionf(facing).mul(new Quaternionf(-q.x, q.y, -q.z, q.w))));
        }
        return out;
    }

    private static float rad(float degrees) {
        return (float) Math.toRadians(degrees);
    }
}
