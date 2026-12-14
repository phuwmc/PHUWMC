package com.phuwmc.core.core.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.phuwmc.core.core.Glyphs;
import net.kyori.adventure.key.Key;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * PHUWMC's own interface art, bundled in the jar under {@code pack-extras/} (made by
 * {@code studio/glyph-art/build.js}): the PHUWMC Icons, the menu backgrounds and the HUD
 * pieces. This class turns them into resource pack files: one font for menus, one per
 * HUD row and an item model per icon. They are whole files in PHUWMC's own names, so
 * they never touch the owner's fonts and can travel in the main pack or the second pack.
 */
public final class UiAssets {

    private final List<String> icons;
    private final Map<String, Integer> fontWidths;
    private final int spaceWidth;
    private final Map<String, byte[]> files;
    private final Map<String, Glyphs.Glyph> glyphs;

    private UiAssets(List<String> icons, Map<String, Integer> fontWidths, int spaceWidth, Map<String, byte[]> files) {
        this.icons = List.copyOf(icons);
        this.fontWidths = Map.copyOf(fontWidths);
        this.spaceWidth = spaceWidth;
        this.files = java.util.Collections.unmodifiableMap(files);
        Map<String, Glyphs.Glyph> g = new LinkedHashMap<>();
        for (int i = 0; i < icons.size(); i++) {
            g.put(icons.get(i), new Glyphs.Glyph(Character.toString(Ui.ICON_FIRST + i), Ui.FONT));
        }
        this.glyphs = java.util.Collections.unmodifiableMap(g);
    }

    /** Reads the bundled art. {@code resource} opens a file of the jar by path, or returns null. */
    public static UiAssets load(Function<String, InputStream> resource) throws IOException {
        JsonObject iconIndex = json(read(resource, "pack-extras/icons/index.json"));
        JsonObject uiIndex = json(read(resource, "pack-extras/ui/index.json"));
        List<String> icons = new ArrayList<>();
        for (JsonElement e : iconIndex.getAsJsonArray("icons")) {
            icons.add(e.getAsString());
        }
        int height = iconIndex.get("height").getAsInt(), ascent = iconIndex.get("ascent").getAsInt();
        Map<String, Integer> widths = new HashMap<>();
        for (var e : uiIndex.getAsJsonObject("fontWidths").entrySet()) {
            widths.put(e.getKey(), e.getValue().getAsInt());
        }
        int space = uiIndex.get("space").getAsInt();

        Map<String, byte[]> files = new LinkedHashMap<>();
        JsonArray ui = new JsonArray();
        ui.add(spaces());
        for (int i = 0; i < icons.size(); i++) {
            String id = icons.get(i);
            byte[] png = read(resource, "pack-extras/icons/" + id + ".png");
            files.put("assets/phuwmc/textures/font/ui/" + id + ".png", png);
            ui.add(bitmap("phuwmc:font/ui/" + id + ".png", height, ascent, Ui.ICON_FIRST + i));
            // The same picture as an item, so a menu button can be the icon itself.
            files.put("assets/phuwmc/textures/item/ui/" + id + ".png", png);
            files.put("assets/phuwmc/models/item/ui/" + id + ".json", utf8("{\"parent\":\"minecraft:item/generated\",\"textures\":{\"layer0\":\"phuwmc:item/ui/" + id + "\"}}"));
            files.put("assets/phuwmc/items/ui/" + id + ".json", utf8("{\"model\":{\"type\":\"minecraft:model\",\"model\":\"phuwmc:item/ui/" + id + "\"}}"));
        }
        for (int rows = 1; rows <= 6; rows++) {
            files.put("assets/phuwmc/textures/font/ui/menu_" + rows + ".png", read(resource, "pack-extras/ui/menu_" + rows + ".png"));
            int h = 114 + rows * 18 + Ui.MENU_TAB;
            // Ascent 13 would put the image's top on the window's top edge (the title is drawn 6 px down, 7 px above
            // its baseline); the title tab is the part of the picture above that.
            ui.add(bitmap("phuwmc:font/ui/menu_" + rows + ".png", h, 13 + Ui.MENU_TAB, Ui.MENU_BG + rows));
        }
        // The teleport fade: a black picture stretched far past the edges of the screen (a title is drawn 4x).
        files.put("assets/phuwmc/textures/font/ui/fade.png", read(resource, "pack-extras/ui/fade.png"));
        ui.add(bitmap("phuwmc:font/ui/fade.png", Ui.FADE_HEIGHT, Ui.FADE_ASCENT, Ui.FADE));
        files.put(Ui.FONT_FILE, font(ui));

        List<String> pieces = new ArrayList<>(List.of("hud_font", "title_font", "hud_bg_l", "hud_bg_r", "hud_bar_frame"));
        for (int w : Ui.BG_WIDTHS) {
            pieces.add("hud_bg_" + w);
        }
        for (int w : Ui.BAR_WIDTHS) {
            pieces.add("hud_bar_" + w);
        }
        for (String piece : pieces) {
            files.put("assets/phuwmc/textures/font/ui/" + piece + ".png", read(resource, "pack-extras/ui/" + piece + ".png"));
        }
        {
            // The title font: the HUD's letters, drawn on the tab.
            JsonArray title = new JsonArray();
            JsonObject sp = spaces();
            sp.getAsJsonObject("advances").addProperty(" ", space);
            title.add(sp);
            title.add(asciiSheet(widths, "title_font", 8 + Ui.TITLE_RAISE, 7 + Ui.TITLE_RAISE));
            files.put(Ui.TITLE_FONT_FILE, font(title));
        }
        for (int row = 0; row < Ui.HUD_ROWS; row++) {
            int top = 7 - Ui.ROW_SHIFT[row]; // the ascent that puts a glyph's top where this row's text starts
            JsonArray hud = new JsonArray();
            JsonObject space1 = spaces();
            space1.getAsJsonObject("advances").addProperty(" ", space);
            hud.add(space1);
            hud.add(asciiSheet(widths, "hud_font", 8, top));
            for (int i = 0; i < icons.size(); i++) {
                hud.add(bitmap("phuwmc:font/ui/" + icons.get(i) + ".png", height, top, Ui.ICON_FIRST + i));
            }
            hud.add(bitmap("phuwmc:font/ui/hud_bg_l.png", 13, top + 3, Ui.BG_LEFT));
            hud.add(bitmap("phuwmc:font/ui/hud_bg_r.png", 13, top + 3, Ui.BG_RIGHT));
            for (int i = 0; i < Ui.BG_WIDTHS.length; i++) {
                hud.add(bitmap("phuwmc:font/ui/hud_bg_" + Ui.BG_WIDTHS[i] + ".png", 13, top + 3, Ui.BG_MID + i));
            }
            hud.add(bitmap("phuwmc:font/ui/hud_bar_frame.png", 5, top - 1, Ui.BAR_FRAME));
            for (int i = 0; i < Ui.BAR_WIDTHS.length; i++) {
                hud.add(bitmap("phuwmc:font/ui/hud_bar_" + Ui.BAR_WIDTHS[i] + ".png", 3, top - 2, Ui.BAR_FILL + i));
            }
            files.put("assets/phuwmc/font/hud" + row + ".json", font(hud));
        }
        return new UiAssets(icons, widths, space, files);
    }

    private static JsonObject spaces() {
        JsonObject advances = new JsonObject();
        for (int bit = 0; bit <= 12; bit++) {
            advances.addProperty(Character.toString(Ui.SPACE_PLUS + bit), 1 << bit);
            advances.addProperty(Character.toString(Ui.SPACE_MINUS + bit), -(1 << bit));
        }
        JsonObject p = new JsonObject();
        p.addProperty("type", "space");
        p.add("advances", advances);
        return p;
    }

    private static JsonObject bitmap(String file, int height, int ascent, int codePoint) {
        JsonObject p = new JsonObject();
        p.addProperty("type", "bitmap");
        p.addProperty("file", file);
        p.addProperty("height", height);
        p.addProperty("ascent", ascent);
        JsonArray chars = new JsonArray();
        chars.add(Character.toString(codePoint));
        p.add("chars", chars);
        return p;
    }

    /** The HUD's letters and digits: 6 rows of 16 cells from U+0020; cells the font doesn't draw are U+0000. */
    private static JsonObject asciiSheet(Map<String, Integer> widths, String sheet, int height, int ascent) {
        JsonObject p = new JsonObject();
        p.addProperty("type", "bitmap");
        p.addProperty("file", "phuwmc:font/ui/" + sheet + ".png");
        p.addProperty("height", height);
        p.addProperty("ascent", ascent);
        JsonArray chars = new JsonArray();
        for (int row = 0; row < 6; row++) {
            StringBuilder line = new StringBuilder();
            for (int col = 0; col < 16; col++) {
                int code = 32 + row * 16 + col;
                line.append(widths.containsKey(Character.toString(code)) ? (char) code : '\u0000');
            }
            chars.add(line.toString());
        }
        p.add("chars", chars);
        return p;
    }

    private static byte[] font(JsonArray providers) {
        JsonObject root = new JsonObject();
        root.add("providers", providers);
        return utf8(root.toString());
    }

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    private static JsonObject json(byte[] bytes) {
        return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static byte[] read(Function<String, InputStream> resource, String path) throws IOException {
        try (InputStream in = resource.apply(path)) {
            if (in == null) {
                throw new IOException(path + " is missing from the plugin jar");
            }
            return in.readAllBytes();
        }
    }

    /** Every pack file, by its path inside the pack. */
    public Map<String, byte[]> files() {
        return files;
    }

    /** The icons as glyphs: name -> character in {@link Ui#FONT}. */
    public Map<String, Glyphs.Glyph> glyphs() {
        return glyphs;
    }

    public boolean hasIcon(String id) {
        return id != null && glyphs.containsKey(id);
    }

    public List<String> icons() {
        return icons;
    }

    /** The item model of an icon, for a menu button. */
    public static Key itemModel(String icon) {
        return Key.key("phuwmc", "ui/" + icon);
    }

    /** The menu background for a chest of this many rows, with the cursor moves that put it over the window. */
    public static String menuBackground(int rows) {
        int r = Math.max(1, Math.min(6, rows));
        // The title starts 8 px in; the image is 176 wide and advances 177.
        return Ui.space(-8) + Character.toString(Ui.MENU_BG + r) + Ui.space(-169);
    }

    /**
     * A menu title for the tab: capitals, only what the font can draw, cut to fit, with the cursor
     * move that centres it. Expects the cursor where Minecraft starts a container title (8 px in).
     */
    public String tabTitle(String text) {
        StringBuilder clean = new StringBuilder();
        for (char c : text.toUpperCase(java.util.Locale.ROOT).toCharArray()) {
            if (c == ' ' ? clean.length() > 0 && clean.charAt(clean.length() - 1) != ' ' : fontWidths.containsKey(String.valueOf(c))) {
                clean.append(c);
            }
        }
        String t = clean.toString().trim();
        int max = Ui.MENU_TAB_WIDTH - 10;
        if (hudWidth(t) - 1 > max) {
            while (!t.isEmpty() && hudWidth(t + "..") - 1 > max) {
                t = t.substring(0, t.length() - 1).trim();
            }
            t = t + "..";
        }
        int w = Math.max(0, hudWidth(t) - 1);
        return Ui.space(80 - w / 2) + t;
    }

    /** What the HUD font can draw of this text (other characters become '?'; none are added). */
    public String hudText(String text) {
        StringBuilder out = new StringBuilder(text.length());
        text.codePoints().forEach(c -> {
            String ch = Character.toString(c);
            if (c == ' ' || fontWidths.containsKey(ch)) {
                out.append(ch);
            } else if (!Character.isISOControl(c) && !Glyphs.isPrivateUse(c)) {
                out.append('?');
            }
        });
        return out.toString();
    }

    /** The exact width of HUD text in pixels (every character's advance). */
    public int hudWidth(String text) {
        int w = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            w += c == ' ' ? spaceWidth : fontWidths.getOrDefault(String.valueOf(c), 0);
        }
        return w;
    }

    /** One HUD icon: its character, or null when there is no such icon. */
    public String iconChar(String icon) {
        Glyphs.Glyph g = icon == null ? null : glyphs.get(icon);
        return g == null ? null : g.chars();
    }
}
