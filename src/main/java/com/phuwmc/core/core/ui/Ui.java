package com.phuwmc.core.core.ui;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;

/**
 * The layout rules of PHUWMC's own interface font ({@code phuwmc:ui}) and HUD fonts
 * ({@code phuwmc:hud0..3}): which characters are what, how wide they are, and how to move
 * the text cursor left and right. {@link UiAssets} writes the fonts from the same numbers,
 * so the plugin and the pack can't disagree.
 */
public final class Ui {

    /** Menu icons as text, menu backgrounds and the spacing characters. */
    public static final Key FONT = Key.key("phuwmc", "ui");
    public static final String FONT_FILE = "assets/phuwmc/font/ui.json";
    /**
     * HUD rows: 0 is level with the hotbar, 1 and 2 are one and two lines above it (beside the
     * hearts and armour, so for panels left and right of the hotbar), 3 is above everything
     * Minecraft draws there, where a centred panel is clear of the hearts, armour and XP bar.
     */
    public static final int HUD_ROWS = 4;

    /** Menu titles: the HUD's letters, raised onto the title tab above the window. */
    public static final Key TITLE_FONT = Key.key("phuwmc", "title");
    public static final String TITLE_FONT_FILE = "assets/phuwmc/font/title.json";
    /** How far the menu picture reaches above the chest window (the title tab), and the tab's width. As in studio/glyph-art/build.js. */
    public static final int MENU_TAB = 10, MENU_TAB_WIDTH = 132;
    /** How far above Minecraft's own title line the tab's text is drawn. */
    static final int TITLE_RAISE = 12;

    static final int ICON_FIRST = 0xE000;
    static final int MENU_BG = 0xE700;
    static final int BG_LEFT = 0xE800, BG_RIGHT = 0xE801, BG_MID = 0xE810, BAR_FRAME = 0xE820, BAR_FILL = 0xE830;
    static final int SPACE_PLUS = 0xF000, SPACE_MINUS = 0xF010;
    /** One black character far bigger than the screen when shown as a title (the teleport fade). */
    static final int FADE = 0xE900;
    static final int FADE_HEIGHT = 1024, FADE_ASCENT = 512;

    /** The fade's character, for text in {@link #FONT}. */
    public static String fade() {
        return Character.toString(FADE);
    }
    static final int[] BG_WIDTHS = {1, 2, 4, 8, 16, 32, 64};
    static final int[] BAR_WIDTHS = {1, 2, 4, 8, 16, 32};
    /** The progress bar's inside, in pixels. */
    public static final int BAR_INNER = 48;
    /** How far below the action bar line each HUD row is drawn, in GUI pixels. */
    static final int[] ROW_SHIFT = {56, 42, 28, 8};

    private static final TextColor WHITE = TextColor.color(0xFFFFFF);

    private Ui() {
    }

    public static Key hudFont(int row) {
        return Key.key("phuwmc", "hud" + Math.max(0, Math.min(HUD_ROWS - 1, row)));
    }

    /** Characters that move the cursor by exactly {@code px} pixels (negative = left). Works in every PHUWMC font. */
    public static String space(int px) {
        if (px == 0) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        int base = px > 0 ? SPACE_PLUS : SPACE_MINUS;
        int left = Math.min(Math.abs(px), 8191);
        for (int bit = 12; bit >= 0; bit--) {
            if ((left & (1 << bit)) != 0) {
                out.appendCodePoint(base + bit);
            }
        }
        return out.toString();
    }

    /** An image of the interface font, drawn in its own colours (white tint, no shadow). */
    public static Component image(String chars, Key font) {
        return Component.text().content(chars).font(font).color(WHITE).shadowColor(ShadowColor.none()).build();
    }

    /** The backdrop pieces that cover exactly {@code width} pixels (at least 6), cursor left at its right edge. */
    public static String backdrop(int width) {
        StringBuilder out = new StringBuilder();
        out.appendCodePoint(BG_LEFT).append(space(-1));
        int mid = Math.max(0, width - 6);
        for (int i = BG_WIDTHS.length - 1; i >= 0; i--) {
            while (mid >= BG_WIDTHS[i]) {
                out.appendCodePoint(BG_MID + i).append(space(-1));
                mid -= BG_WIDTHS[i];
            }
        }
        out.appendCodePoint(BG_RIGHT).append(space(-1));
        return out.toString();
    }

    /** The progress bar's empty frame (50 pixels wide; the cursor ends 51 to the right). */
    public static String barFrame() {
        return Character.toString(BAR_FRAME);
    }

    /** The bar's fill for {@code pixels} of {@link #BAR_INNER}, cursor left at the fill's right edge. */
    public static String barFill(int pixels) {
        StringBuilder out = new StringBuilder();
        int left = Math.max(0, Math.min(BAR_INNER, pixels));
        for (int i = BAR_WIDTHS.length - 1; i >= 0; i--) {
            while (left >= BAR_WIDTHS[i]) {
                out.appendCodePoint(BAR_FILL + i).append(space(-1));
                left -= BAR_WIDTHS[i];
            }
        }
        return out.toString();
    }
}
