package com.phuwmc.core.resourcepack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.phuwmc.core.core.Glyphs;
import net.kyori.adventure.key.Key;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

/**
 * Checks a resource pack ZIP the way Minecraft will read it, and builds the glyph registry from it.
 *
 * <p>Everything here works on the bytes alone (no server), so it is unit-tested with broken packs.
 * Problems are ERRORs when Minecraft would refuse or skip something (players would see missing
 * glyphs, boxes or a failed pack) and WARNINGs when the pack still works but something is likely
 * a mistake.
 */
public final class PackCheck {

    public enum Level { ERROR, WARNING }

    public record Problem(Level level, String message) {
        @Override
        public String toString() {
            return (level == Level.ERROR ? "ERROR: " : "Warning: ") + message;
        }
    }

    /** A pack format like 97 or 97.1 (Minecraft 1.21.9+ added the minor number). */
    public record Format(int major, int minor) implements Comparable<Format> {
        @Override
        public int compareTo(Format o) {
            return major != o.major ? Integer.compare(major, o.major) : Integer.compare(minor, o.minor);
        }

        @Override
        public String toString() {
            return minor == 0 ? String.valueOf(major) : major + "." + minor;
        }
    }

    /**
     * @param glyphs      name -> glyph, the registry the plugin uses
     * @param glyphSource where the names came from, for the console
     * @param font        the manifest's font (PHUWMC's own images go there), e.g. phuwmc:ranks
     * @param formats     the formats pack.mcmeta declares, e.g. "97" or "88 to 97", or null
     * @param fatal       true if the file can't be used at all (not a ZIP, no pack.mcmeta)
     */
    public record Result(Map<String, Glyphs.Glyph> glyphs, String glyphSource, String font, String formats,
                         List<Problem> problems, boolean fatal, int files) {
        public long errors() {
            return problems.stream().filter(p -> p.level() == Level.ERROR).count();
        }

        public long warnings() {
            return problems.size() - errors();
        }
    }

    public static final String MANIFEST = "phuwmc-glyphs.json";
    /** Minecraft refuses server packs bigger than this. */
    static final long MAX_BYTES = 250L * 1024 * 1024;
    private static final Pattern NAME = Pattern.compile("[a-z0-9_\\-]{1,32}");
    private static final Pattern FONT_ID = Pattern.compile("[a-z0-9_.\\-]+:[a-z0-9_./\\-]+");
    private static final Pattern RESOURCE_PATH = Pattern.compile("[a-z0-9_.\\-/]+");
    private static final Key DEFAULT_FONT = Key.key("phuwmc", "ranks");

    private final Map<String, byte[]> entries = new LinkedHashMap<>();
    private final List<Problem> problems = new ArrayList<>();
    private final Format server;

    private PackCheck(Format server) {
        this.server = server;
    }

    /** Checks a pack. {@code server} is this server's resource pack format, or null if unknown. */
    public static Result check(byte[] zip, Format server) {
        return new PackCheck(server).run(zip);
    }

    private void error(String message) {
        problems.add(new Problem(Level.ERROR, message));
    }

    private void warn(String message) {
        problems.add(new Problem(Level.WARNING, message));
    }

    private Result fatal(String message) {
        error(message);
        return new Result(Map.of(), "none", DEFAULT_FONT.asString(), null, List.copyOf(problems), true, entries.size());
    }

    private Result run(byte[] zip) {
        if (zip.length == 0) {
            return fatal("The file is empty.");
        }
        if (zip[0] == '{') {
            return fatal("This is not a ZIP but a JSON file. If it came from Rank Studio, it is a project file"
                    + " (.phuwmcpack): open Rank Studio and use Export pack instead.");
        }
        if (zip.length > MAX_BYTES) {
            error("The pack is " + (zip.length / 1024 / 1024) + " MB. Minecraft refuses server packs over 250 MB.");
        }
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            long total = 0;
            while ((e = in.getNextEntry()) != null) {
                if (e.isDirectory()) {
                    continue;
                }
                byte[] data = in.readAllBytes();
                total += data.length;
                if (total > 1024L * 1024 * 1024) {
                    return fatal("The pack unpacks to more than 1 GB, which no Minecraft client will load.");
                }
                if (entries.put(e.getName(), data) != null) {
                    warn("The ZIP holds '" + e.getName() + "' twice. Minecraft may read either copy; re-export the pack.");
                }
            }
        } catch (ZipException e) {
            return fatal("This is not a valid ZIP file (" + e.getMessage() + "). Re-export or re-zip the pack.");
        } catch (IOException e) {
            return fatal("The ZIP could not be read: " + e.getMessage());
        }
        if (entries.isEmpty()) {
            return fatal("The ZIP is empty.");
        }
        for (String name : entries.keySet()) {
            if (name.contains("\\")) {
                error("'" + name + "' uses backslashes in its path; Minecraft can't find files zipped like that."
                        + " Zip the pack with another tool (or export it from Rank Studio).");
                break;
            }
        }

        String formats = checkMeta();
        if (formats == null && problems.stream().anyMatch(p -> p.message().startsWith("[fatal]"))) {
            List<Problem> clean = problems.stream().map(p -> p.message().startsWith("[fatal]")
                    ? new Problem(p.level(), p.message().substring(7)) : p).toList();
            return new Result(Map.of(), "none", DEFAULT_FONT.asString(), null, clean, true, entries.size());
        }
        checkPaths();
        Map<String, JsonElement> json = parseJson();
        Map<Key, Map<Integer, String>> fonts = checkFonts(json);
        checkSounds(json);
        checkModels(json);
        Map<String, Glyphs.Glyph> glyphs = new LinkedHashMap<>();
        String[] source = new String[1];
        String font = buildRegistry(json, fonts, glyphs, source);
        return new Result(Map.copyOf(glyphs), source[0], font, formats, List.copyOf(problems), false, entries.size());
    }

    // ---- pack.mcmeta --------------------------------------------------------------------

    /** Returns the declared formats as text, or null; a missing/unreadable pack.mcmeta is fatal. */
    private String checkMeta() {
        byte[] meta = entries.get("pack.mcmeta");
        if (meta == null) {
            String nested = entries.keySet().stream().filter(n -> n.endsWith("/pack.mcmeta")).findFirst().orElse(null);
            if (nested != null) {
                error("[fatal]pack.mcmeta is inside the folder '" + nested.substring(0, nested.length() - "pack.mcmeta".length())
                        + "' in the ZIP, so Minecraft doesn't see a pack. Zip the files inside that folder, not the folder itself.");
            } else {
                error("[fatal]There is no pack.mcmeta in the ZIP, so it is not a resource pack.");
            }
            return null;
        }
        JsonObject pack;
        try {
            JsonElement root = JsonParser.parseString(new String(meta, StandardCharsets.UTF_8));
            pack = root.isJsonObject() && root.getAsJsonObject().get("pack") instanceof JsonObject p ? p : null;
        } catch (JsonParseException | IllegalStateException e) {
            error("[fatal]pack.mcmeta is not valid JSON: " + shortMessage(e));
            return null;
        }
        if (pack == null) {
            error("[fatal]pack.mcmeta has no \"pack\": { ... } section.");
            return null;
        }
        if (!pack.has("description")) {
            error("pack.mcmeta has no \"description\". Minecraft won't load a pack without one.");
        }
        Format min = null, max = null;
        Integer packFormat = null;
        try {
            if (pack.has("pack_format")) {
                packFormat = pack.get("pack_format").getAsInt();
            }
            if (pack.has("min_format")) {
                min = format(pack.get("min_format"), false);
            }
            if (pack.has("max_format")) {
                max = format(pack.get("max_format"), true);
            }
        } catch (RuntimeException e) {
            error("pack.mcmeta has a format Minecraft can't read (" + shortMessage(e) + "). Use whole numbers like 97, or [97, 1].");
            return null;
        }
        if (min == null && max == null && packFormat == null) {
            error("pack.mcmeta has no pack format (min_format and max_format, or pack_format).");
            return null;
        }
        if ((min == null) != (max == null)) {
            error("pack.mcmeta needs both min_format and max_format (it has only " + (min == null ? "max_format" : "min_format") + ").");
            return null;
        }
        if (min == null) {
            min = new Format(packFormat, 0);
            max = new Format(packFormat, Integer.MAX_VALUE);
            if (packFormat >= 65) {
                error("pack.mcmeta only has pack_format " + packFormat + ". Since format 65, Minecraft needs min_format and max_format instead.");
            }
        } else if (min.major() < 65 && packFormat == null) {
            error("pack.mcmeta supports formats below 65 (older Minecraft), so it also needs pack_format.");
        }
        if (min.compareTo(max) > 0) {
            error("pack.mcmeta's min_format (" + min + ") is higher than its max_format (" + max + ").");
        }
        String declared = min.major() == max.major() ? String.valueOf(min.major()) : min.major() + " to " + max.major();
        if (server != null && (server.compareTo(min) < 0 || server.compareTo(max) > 0)) {
            warn("pack.mcmeta says the pack is for format " + declared + ", but this server's Minecraft uses format " + server
                    + ". Players are told the pack is for another version (it still loads, but some parts may not)."
                    + " In Rank Studio set the pack format to " + server.major() + " and export again.");
        }
        return declared;
    }

    /** 97, [97], [97, 1]; a bare number as max means "any 97.x". */
    private static Format format(JsonElement e, boolean isMax) {
        if (e.isJsonArray()) {
            JsonArray a = e.getAsJsonArray();
            int major = a.get(0).getAsInt();
            int minor = a.size() > 1 ? a.get(1).getAsInt() : (isMax ? Integer.MAX_VALUE : 0);
            return new Format(major, minor);
        }
        return new Format(e.getAsInt(), isMax ? Integer.MAX_VALUE : 0);
    }

    // ---- Paths and JSON -----------------------------------------------------------------

    private void checkPaths() {
        List<String> bad = new ArrayList<>();
        for (String name : entries.keySet()) {
            if (name.startsWith("assets/") && !RESOURCE_PATH.matcher(name.substring(7)).matches()) {
                bad.add(name);
            }
        }
        if (!bad.isEmpty()) {
            warn("Minecraft ignores " + bad.size() + " file(s) whose path has capital letters, spaces or other characters"
                    + " (only a-z 0-9 _ - . / are allowed), e.g. " + bad.getFirst());
        }
    }

    private Map<String, JsonElement> parseJson() {
        Map<String, JsonElement> json = new HashMap<>();
        for (var e : entries.entrySet()) {
            String name = e.getKey();
            if (!(name.endsWith(".json") || name.endsWith(".mcmeta")) || name.equals("pack.mcmeta")) {
                continue;
            }
            try {
                json.put(name, JsonParser.parseString(new String(e.getValue(), StandardCharsets.UTF_8)));
            } catch (JsonParseException e2) {
                error(name + " is not valid JSON: " + shortMessage(e2));
            }
        }
        return json;
    }

    // ---- Fonts --------------------------------------------------------------------------

    private record Provider(Key font, int index, String file, List<String> rows, int height, int ascent) {
    }

    private final List<Provider> bitmaps = new ArrayList<>();

    /** Checks every font file; returns font -> codepoint -> who draws it (for the registry check). */
    private Map<Key, Map<Integer, String>> checkFonts(Map<String, JsonElement> json) {
        Map<Key, Map<Integer, String>> drawn = new HashMap<>();
        Set<Key> fontIds = new HashSet<>();
        for (String name : json.keySet()) {
            Key id = fontId(name);
            if (id != null) {
                fontIds.add(id);
            }
        }
        for (String name : new TreeMap<>(json).keySet()) {
            Key id = fontId(name);
            if (id == null) {
                continue;
            }
            JsonElement root = json.get(name);
            if (!root.isJsonObject() || !root.getAsJsonObject().has("providers") || !root.getAsJsonObject().get("providers").isJsonArray()) {
                error(name + ": a font needs a \"providers\": [ ... ] list.");
                continue;
            }
            Map<Integer, String> chars = drawn.computeIfAbsent(id, k -> new HashMap<>());
            int i = 0;
            for (JsonElement pe : root.getAsJsonObject().getAsJsonArray("providers")) {
                i++;
                String where = name + " provider " + i;
                if (!pe.isJsonObject() || !pe.getAsJsonObject().has("type")) {
                    error(where + " has no \"type\".");
                    continue;
                }
                JsonObject p = pe.getAsJsonObject();
                String type = p.get("type").getAsString();
                switch (type) {
                    case "bitmap" -> bitmap(id, i, where, p, chars);
                    case "reference" -> {
                        String ref = p.has("id") ? p.get("id").getAsString() : "";
                        Key refKey = key(ref);
                        if (refKey == null) {
                            error(where + ": \"reference\" needs an \"id\" like \"phuwmc:ranks\".");
                        } else if (!fontIds.contains(refKey) && !refKey.namespace().equals("minecraft")) {
                            error(where + " refers to the font " + refKey.asString() + ", which isn't in the pack.");
                        }
                    }
                    case "space" -> {
                        if (p.get("advances") instanceof JsonObject adv) {
                            adv.keySet().forEach(s -> s.codePoints().forEach(c -> chars.putIfAbsent(c, where + " (space)")));
                        } else {
                            error(where + ": \"space\" needs an \"advances\" map.");
                        }
                    }
                    case "ttf", "unihex" -> {
                        String file = p.has("file") ? p.get("file").getAsString() : null;
                        Key k = file == null ? null : key(file);
                        if (k == null) {
                            error(where + ": \"" + type + "\" needs a \"file\".");
                        } else if (!k.namespace().equals("minecraft") && !entries.containsKey("assets/" + k.namespace() + "/" + k.value())) {
                            error(where + " uses " + file + ", which isn't in the pack (assets/" + k.namespace() + "/" + k.value() + ").");
                        }
                    }
                    default -> warn(where + " has the type \"" + type + "\", which Minecraft doesn't know; it is skipped.");
                }
            }
        }
        return drawn;
    }

    private void bitmap(Key font, int index, String where, JsonObject p, Map<Integer, String> drawn) {
        String file = p.has("file") ? p.get("file").getAsString() : null;
        Key tex = file == null ? null : key(file);
        if (tex == null) {
            error(where + ": a bitmap needs a \"file\" like \"phuwmc:font/admin.png\".");
            return;
        }
        if (!p.has("ascent")) {
            error(where + " (" + file + ") has no \"ascent\"; Minecraft skips it.");
            return;
        }
        int height = p.has("height") ? p.get("height").getAsInt() : 8;
        int ascent = p.get("ascent").getAsInt();
        if (ascent > height) {
            error(where + " (" + file + "): ascent " + ascent + " is more than height " + height + "; Minecraft skips this image."
                    + " Make ascent " + height + " or less.");
            return;
        }
        List<String> rows = new ArrayList<>();
        if (p.get("chars") instanceof JsonArray arr && !arr.isEmpty()) {
            arr.forEach(r -> rows.add(r.getAsString()));
        } else {
            error(where + " (" + file + ") has no \"chars\".");
            return;
        }
        int cols = (int) rows.getFirst().codePoints().count();
        if (cols == 0 || rows.stream().anyMatch(r -> r.codePoints().count() != cols)) {
            error(where + " (" + file + "): every row of \"chars\" must have the same number of characters.");
            return;
        }
        String path = "assets/" + tex.namespace() + "/textures/" + tex.value();
        byte[] png = entries.get(path);
        if (png == null) {
            if (tex.namespace().equals("minecraft")) {
                warn(where + " uses " + file + ", which isn't in the pack. That's fine only if it is one of Minecraft's own textures.");
            } else {
                error(where + " uses " + file + ", but " + path + " isn't in the pack: these characters show as boxes.");
            }
        } else {
            BufferedImage img = null;
            try {
                img = ImageIO.read(new ByteArrayInputStream(png));
            } catch (IOException | RuntimeException ignored) {
                // reported below
            }
            if (img == null) {
                error(path + " is not a readable PNG image.");
            } else if (img.getWidth() % cols != 0 || img.getHeight() % rows.size() != 0) {
                error(path + " is " + img.getWidth() + "x" + img.getHeight() + " pixels, which can't be split into "
                        + cols + " x " + rows.size() + " equal characters (" + where + ").");
            }
        }
        for (String row : rows) {
            row.codePoints().forEach(c -> {
                if (c == 0 || c == ' ') {
                    return; // padding
                }
                String before = drawn.putIfAbsent(c, file);
                if (before != null && !before.equals(file)) {
                    warn(String.format("U+%04X is drawn twice in the font %s (by %s and %s); Minecraft uses the first one.",
                            c, font.asString(), before, file));
                }
            });
        }
        bitmaps.add(new Provider(font, index, file, rows, height, ascent));
    }

    /** "assets/phuwmc/font/ranks.json" -> phuwmc:ranks */
    private static Key fontId(String entry) {
        if (!entry.startsWith("assets/") || !entry.endsWith(".json")) {
            return null;
        }
        String rest = entry.substring(7);
        int slash = rest.indexOf('/');
        if (slash < 0 || !rest.startsWith("font/", slash + 1)) {
            return null;
        }
        String ns = rest.substring(0, slash);
        String path = rest.substring(slash + 6, rest.length() - 5);
        return key(ns + ":" + path);
    }

    private static Key key(String id) {
        String s = id.contains(":") ? id : "minecraft:" + id;
        try {
            return Key.key(s.toLowerCase(Locale.ROOT));
        } catch (RuntimeException e) {
            return null;
        }
    }

    // ---- Sounds and models ----------------------------------------------------------------

    private void checkSounds(Map<String, JsonElement> json) {
        for (var e : json.entrySet()) {
            String name = e.getKey();
            if (!name.matches("assets/[^/]+/sounds\\.json") || !e.getValue().isJsonObject()) {
                continue;
            }
            String ns = name.substring(7, name.indexOf('/', 7));
            List<String> missing = new ArrayList<>();
            for (var ev : e.getValue().getAsJsonObject().entrySet()) {
                if (!(ev.getValue() instanceof JsonObject event) || !(event.get("sounds") instanceof JsonArray list)) {
                    continue;
                }
                for (JsonElement s : list) {
                    String sound;
                    if (s.isJsonPrimitive()) {
                        sound = s.getAsString();
                    } else if (s instanceof JsonObject o && o.has("name")) {
                        if (o.has("type") && o.get("type").getAsString().equals("event")) {
                            continue;
                        }
                        sound = o.get("name").getAsString();
                    } else {
                        continue;
                    }
                    Key k = key(sound);
                    if (k == null) {
                        continue;
                    }
                    boolean found = entries.containsKey("assets/" + k.namespace() + "/sounds/" + k.value() + ".ogg")
                            || (!sound.contains(":") && entries.containsKey("assets/" + ns + "/sounds/" + k.value() + ".ogg"));
                    if (!found && !k.namespace().equals("minecraft")) {
                        missing.add(sound);
                    }
                }
            }
            if (!missing.isEmpty()) {
                warn(name + " lists " + missing.size() + " sound(s) whose .ogg file isn't in the pack, e.g. " + missing.getFirst());
            }
        }
    }

    private void checkModels(Map<String, JsonElement> json) {
        List<String> missing = new ArrayList<>();
        for (var e : json.entrySet()) {
            if (!e.getKey().matches("assets/[^/]+/models/.+\\.json") || !(e.getValue() instanceof JsonObject model)
                    || !(model.get("textures") instanceof JsonObject textures)) {
                continue;
            }
            for (var t : textures.entrySet()) {
                if (!t.getValue().isJsonPrimitive()) {
                    continue;
                }
                String ref = t.getValue().getAsString();
                if (ref.startsWith("#")) {
                    continue;
                }
                Key k = key(ref);
                if (k != null && !k.namespace().equals("minecraft")
                        && !entries.containsKey("assets/" + k.namespace() + "/textures/" + k.value() + ".png")) {
                    missing.add(e.getKey() + " -> " + ref);
                }
            }
        }
        if (!missing.isEmpty()) {
            warn(missing.size() + " model texture(s) aren't in the pack (they show purple and black), e.g. " + missing.getFirst());
        }
    }

    // ---- The glyph registry -------------------------------------------------------------

    /**
     * Names from phuwmc-glyphs.json first (Rank Studio writes it), then one name per single-character
     * bitmap in any font (its image's file name), so packs made elsewhere work too.
     * Returns the font PHUWMC adds its own images to.
     */
    private String buildRegistry(Map<String, JsonElement> json, Map<Key, Map<Integer, String>> drawn,
                                 Map<String, Glyphs.Glyph> out, String[] source) {
        Key manifestFont = DEFAULT_FONT;
        int fromManifest = 0;
        Set<String> charsNamed = new HashSet<>();
        JsonElement manifest = json.get(MANIFEST);
        if (entries.containsKey(MANIFEST) && manifest == null) {
            // already reported as invalid JSON
        } else if (manifest != null) {
            JsonObject root = manifest.isJsonObject() ? manifest.getAsJsonObject() : new JsonObject();
            if (root.has("font")) {
                String f = root.get("font").getAsString().toLowerCase(Locale.ROOT);
                if (FONT_ID.matcher(f).matches()) {
                    manifestFont = Key.key(f);
                } else {
                    warn(MANIFEST + ": the font id '" + f + "' isn't valid. Using phuwmc:ranks.");
                }
            }
            JsonArray list = root.get("glyphs") instanceof JsonArray a ? a : new JsonArray();
            for (JsonElement element : list) {
                if (!(element instanceof JsonObject g) || !g.has("name") || !g.has("char")) {
                    warn(MANIFEST + " has an entry without a name and char; skipped.");
                    continue;
                }
                String name = g.get("name").getAsString().toLowerCase(Locale.ROOT);
                String chars = g.get("char").getAsString();
                Key font = manifestFont;
                if (g.has("font") && key(g.get("font").getAsString()) != null) {
                    font = key(g.get("font").getAsString());
                }
                if (!NAME.matcher(name).matches() || chars.isEmpty()) {
                    warn(MANIFEST + ": skipped the glyph '" + name + "' (names use a-z, 0-9, - and _, up to 32).");
                    continue;
                }
                Map<Integer, String> inFont = drawn.getOrDefault(font, Map.of());
                Key f = font;
                if (chars.codePoints().anyMatch(c -> !inFont.containsKey(c))) {
                    error("The glyph '" + name + "' uses " + codepoints(chars) + ", but the pack's font " + f.asString()
                            + " doesn't draw it, so :" + name + ": shows as a box. Re-export the pack from Rank Studio.");
                }
                if (out.put(name, new Glyphs.Glyph(chars, font)) != null) {
                    warn(MANIFEST + " has the name '" + name + "' twice; the last one wins.");
                } else {
                    fromManifest++;
                }
                chars.codePoints().forEach(c -> charsNamed.add(f.asString() + "|" + c));
            }
        }
        int fromFonts = 0;
        for (Provider p : bitmaps) {
            if (p.rows().size() != 1 || p.rows().getFirst().codePointCount(0, p.rows().getFirst().length()) != 1) {
                continue; // a sheet of many characters: no single name to give it
            }
            String chars = p.rows().getFirst();
            if (charsNamed.contains(p.font().asString() + "|" + chars.codePointAt(0))) {
                continue;
            }
            if (p.font().namespace().equals("phuwmc") && (p.font().value().equals("ui") || p.font().value().matches("hud\\d"))) {
                continue; // PHUWMC's own interface fonts: the plugin names those glyphs itself (UiAssets)
            }
            String file = p.file().substring(p.file().lastIndexOf('/') + 1);
            String name = file.toLowerCase(Locale.ROOT).replaceFirst("\\.png$", "").replaceAll("[^a-z0-9_\\-]", "_");
            if (name.length() > 32) {
                name = name.substring(0, 32);
            }
            if (name.isEmpty() || out.containsKey(name)) {
                if (!name.isEmpty()) {
                    warn("Two images are called '" + name + "' (" + p.file() + " in " + p.font().asString()
                            + "); only the first is :" + name + ":. Rename one.");
                }
                continue;
            }
            out.put(name, new Glyphs.Glyph(chars, p.font()));
            fromFonts++;
        }
        source[0] = fromManifest > 0 && fromFonts > 0 ? MANIFEST + " (" + fromManifest + ") and the pack's fonts (" + fromFonts + ")"
                : fromManifest > 0 ? MANIFEST : fromFonts > 0 ? "the pack's fonts (image file names)" : "none";
        if (out.isEmpty()) {
            warn("The pack has no glyphs PHUWMC can name (no " + MANIFEST + " and no single-image bitmap fonts), so :name: shortcodes won't use it.");
        }
        return manifestFont.asString();
    }

    private static String codepoints(String s) {
        StringBuilder b = new StringBuilder();
        s.codePoints().forEach(c -> b.append(b.isEmpty() ? "" : " ").append(String.format("U+%04X", c)));
        return b.toString();
    }

    private static String shortMessage(Exception e) {
        String m = e.getCause() != null && e.getCause().getMessage() != null ? e.getCause().getMessage() : e.getMessage();
        return m == null ? e.getClass().getSimpleName() : m.length() > 160 ? m.substring(0, 160) + "…" : m;
    }
}
