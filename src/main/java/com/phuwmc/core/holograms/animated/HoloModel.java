package com.phuwmc.core.holograms.animated;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * The phuwmc-hologram v1 file format (studio/spec/hologram-format.md), parsed into
 * plain Java objects. No Minecraft classes here, so it can be unit-tested.
 * Missing or invalid values fall back to defaults and produce a warning.
 */
public final class HoloModel {

    private HoloModel() {
    }

    public record Location(String world, double x, double y, double z) {
    }

    public record Action(String type, String value) {
    }

    public record Click(List<Action> actions, String button, int cooldown, double hitboxWidth, double hitboxHeight) {
        public boolean enabled() {
            return !actions.isEmpty();
        }
    }

    public record Key(double t, double[] position, double[] rotation, double[] scale, Double opacity) {
    }

    public record Clip(String type, int start, int duration, double speed, String loop, int gap, String easing,
                       String trigger, double radius, boolean enabled, String axis, Double amplitude, Double degrees,
                       Double height, Double from, Double to, List<double[]> points, List<Key> keys, List<String> colors) {
    }

    public record Element(String id, String type, double[] position, double[] rotation, double[] scale, String billboard,
                          String text, int lineWidth, String background, boolean shadow, boolean seeThrough,
                          String alignment, int opacity, boolean perPlayer, String itemId, String itemDisplay,
                          String blockId, String glow, int brightness, double proximityWithin, double proximityBeyond,
                          List<Clip> animations, Click click) {
    }

    /**
     * @param orientation "elements" (each element's own facing), "static" (everything fixed, turned by yaw/pitch)
     *                    or "player" (everything faces players)
     * @param yaw         compass direction the hologram faces (Minecraft yaw: 0 = south, 90 = west, 180 = north, -90 = east)
     * @param pitch       tilt in degrees (positive leans the top towards whoever reads it)
     */
    public record Hologram(String name, boolean enabled, Location location, int updateTicks, double viewRange,
                           double showWithin, String permission, List<String> players, List<Element> elements,
                           String orientation, double yaw, double pitch) {

        /** The facing an element really uses, after the hologram's orientation mode. */
        public String billboardOf(Element e) {
            return switch (orientation) {
                case "static" -> "fixed";
                case "player" -> "center";
                default -> e.billboard();
            };
        }

        public boolean hasVisibilityRules() {
            return showWithin > 0 || !permission.isBlank() || !players.isEmpty()
                    || elements.stream().anyMatch(e -> e.proximityWithin() > 0 || e.proximityBeyond() > 0);
        }
    }

    // ---- Parsing -------------------------------------------------------------------

    public static Hologram parse(JsonObject root, String fileName, Consumer<String> warn) {
        String format = str(root, "format", "");
        if (!format.equals("phuwmc-hologram")) {
            throw new IllegalArgumentException("not a PHUWMC hologram file (format must be \"phuwmc-hologram\")");
        }
        int version = integer(root, "version", 1);
        if (version > 1) {
            warn.accept("made by a newer Hologram Animator (version " + version + "); some features may be ignored.");
        }
        Location location = null;
        if (root.has("location") && root.get("location").isJsonObject()) {
            JsonObject l = root.getAsJsonObject("location");
            location = new Location(str(l, "world", "world"), num(l, "x", 0), num(l, "y", 0), num(l, "z", 0));
        }
        JsonObject settings = obj(root, "settings");
        JsonObject orient = obj(root, "orientation");
        String mode = str(orient, "mode", "elements").toLowerCase(Locale.ROOT);
        if (!mode.equals("elements") && !mode.equals("static") && !mode.equals("player")) {
            warn.accept("orientation.mode '" + mode + "' is not elements, static or player. Using elements.");
            mode = "elements";
        }
        JsonObject vis = obj(root, "visibility");
        List<Element> elements = new ArrayList<>();
        JsonArray list = root.has("elements") && root.get("elements").isJsonArray() ? root.getAsJsonArray("elements") : new JsonArray();
        int index = 0;
        for (JsonElement e : list) {
            index++;
            if (!e.isJsonObject()) {
                warn.accept("element " + index + " is not an object; skipped.");
                continue;
            }
            try {
                elements.add(parseElement(e.getAsJsonObject(), warn));
            } catch (RuntimeException ex) {
                warn.accept("element " + index + " skipped: " + ex.getMessage());
            }
        }
        List<String> players = new ArrayList<>();
        if (vis.has("players") && vis.get("players").isJsonArray()) {
            vis.getAsJsonArray("players").forEach(p -> players.add(p.getAsString()));
        }
        return new Hologram(
                fileName,
                bool(root, "enabled", true),
                location,
                clampInt(integer(settings, "updateTicks", 2), 1, 20),
                clamp(num(settings, "viewRange", 1.0), 0.1, 10),
                Math.max(0, num(vis, "showWithin", 0)),
                str(vis, "permission", ""),
                List.copyOf(players),
                List.copyOf(elements),
                mode,
                num(orient, "yaw", 0),
                clamp(num(orient, "pitch", 0), -90, 90));
    }

    public static Element parseElement(JsonObject o, Consumer<String> warn) {
        String type = str(o, "type", "text").toLowerCase(Locale.ROOT);
        if (!type.equals("text") && !type.equals("item") && !type.equals("block")) {
            throw new IllegalArgumentException("unknown type '" + type + "'");
        }
        JsonObject text = obj(o, "text"), item = obj(o, "item"), block = obj(o, "block"), prox = obj(o, "proximity");
        List<Clip> clips = new ArrayList<>();
        if (o.has("animations") && o.get("animations").isJsonArray()) {
            for (JsonElement c : o.getAsJsonArray("animations")) {
                if (c.isJsonObject()) {
                    clips.add(parseClip(c.getAsJsonObject()));
                }
            }
        }
        JsonObject click = obj(o, "click");
        List<Action> actions = new ArrayList<>();
        if (click.has("actions") && click.get("actions").isJsonArray()) {
            for (JsonElement a : click.getAsJsonArray("actions")) {
                if (a.isJsonObject()) {
                    actions.add(new Action(str(a.getAsJsonObject(), "type", "message").toLowerCase(Locale.ROOT), str(a.getAsJsonObject(), "value", "")));
                }
            }
        }
        double[] hitbox = vec(click, "hitbox", new double[]{0, 0}, 2);
        return new Element(
                str(o, "id", "element"),
                type,
                vec(o, "position", new double[]{0, 0, 0}, 3),
                vec(o, "rotation", new double[]{0, 0, 0}, 3),
                vec(o, "scale", new double[]{1, 1, 1}, 3),
                str(o, "billboard", type.equals("text") ? "center" : "fixed").toLowerCase(Locale.ROOT),
                str(text, "text", ""),
                clampInt(integer(text, "lineWidth", 200), 1, 10000),
                str(text, "background", "default"),
                bool(text, "shadow", false),
                bool(text, "seeThrough", false),
                str(text, "alignment", "center").toLowerCase(Locale.ROOT),
                clampInt(integer(text, "opacity", 255), 0, 255),
                bool(text, "perPlayer", false),
                str(item, "id", "minecraft:diamond"),
                str(item, "display", "fixed").toLowerCase(Locale.ROOT),
                str(block, "id", "minecraft:stone"),
                str(o, "glow", ""),
                clampInt(integer(o, "brightness", -1), -1, 15),
                Math.max(0, num(prox, "within", 0)),
                Math.max(0, num(prox, "beyond", 0)),
                List.copyOf(clips),
                new Click(List.copyOf(actions), str(click, "button", "any").toLowerCase(Locale.ROOT),
                        clampInt(integer(click, "cooldown", 10), 0, 72000), Math.max(0, hitbox[0]), Math.max(0, hitbox[1])));
    }

    public static Clip parseClip(JsonObject c) {
        List<double[]> points = new ArrayList<>();
        if (c.has("points") && c.get("points").isJsonArray()) {
            for (JsonElement p : c.getAsJsonArray("points")) {
                points.add(vecOf(p, new double[]{0, 0, 0}, 3));
            }
        }
        List<Key> keys = new ArrayList<>();
        if (c.has("keys") && c.get("keys").isJsonArray()) {
            for (JsonElement k : c.getAsJsonArray("keys")) {
                if (!k.isJsonObject()) {
                    continue;
                }
                JsonObject ko = k.getAsJsonObject();
                keys.add(new Key(num(ko, "t", 0),
                        ko.has("position") ? vec(ko, "position", null, 3) : null,
                        ko.has("rotation") ? vec(ko, "rotation", null, 3) : null,
                        ko.has("scale") ? vec(ko, "scale", null, 3) : null,
                        ko.has("opacity") && ko.get("opacity").isJsonPrimitive() ? ko.get("opacity").getAsDouble() : null));
            }
        }
        List<String> colors = new ArrayList<>();
        if (c.has("colors") && c.get("colors").isJsonArray()) {
            c.getAsJsonArray("colors").forEach(x -> colors.add(x.getAsString()));
        }
        return new Clip(
                str(c, "type", "float").toLowerCase(Locale.ROOT),
                integer(c, "start", 0),
                Math.max(1, integer(c, "duration", 20)),
                num(c, "speed", 1),
                str(c, "loop", "loop").toLowerCase(Locale.ROOT),
                Math.max(0, integer(c, "gap", 0)),
                str(c, "easing", "linear").toLowerCase(Locale.ROOT),
                str(c, "trigger", "always").toLowerCase(Locale.ROOT),
                num(c, "radius", 6),
                bool(c, "enabled", true),
                str(c, "axis", "y").toLowerCase(Locale.ROOT),
                optNum(c, "amplitude"), optNum(c, "degrees"), optNum(c, "height"), optNum(c, "from"), optNum(c, "to"),
                List.copyOf(points), List.copyOf(keys), List.copyOf(colors));
    }

    // ---- JSON helpers --------------------------------------------------------------

    static JsonObject obj(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonObject() ? o.getAsJsonObject(k) : new JsonObject();
    }

    static String str(JsonObject o, String k, String def) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : def;
    }

    static double num(JsonObject o, String k, double def) {
        try {
            return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsDouble() : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    static Double optNum(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isNumber() ? o.get(k).getAsDouble() : null;
    }

    static int integer(JsonObject o, String k, int def) {
        return (int) Math.round(num(o, k, def));
    }

    static boolean bool(JsonObject o, String k, boolean def) {
        return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsJsonPrimitive().isBoolean() ? o.get(k).getAsBoolean() : def;
    }

    static double[] vec(JsonObject o, String k, double[] def, int n) {
        return o.has(k) ? vecOf(o.get(k), def, n) : def;
    }

    static double[] vecOf(JsonElement e, double[] def, int n) {
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() < n) {
            return def == null ? new double[n] : def.clone();
        }
        double[] out = new double[n];
        for (int i = 0; i < n; i++) {
            out[i] = e.getAsJsonArray().get(i).getAsDouble();
        }
        return out;
    }

    static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    static int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
