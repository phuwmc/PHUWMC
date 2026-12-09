package com.phuwmc.core.hud;

import com.phuwmc.core.PHUWMCCore;
import com.phuwmc.core.core.Text;
import com.phuwmc.core.core.ui.Ui;
import com.phuwmc.core.core.ui.UiAssets;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Draws the hotbar HUD: one line of action bar text whose pieces are moved sideways with
 * spacing characters and downwards by fonts with a lowered baseline ({@code phuwmc:hud0..3}).
 *
 * <p>The action bar is centred on the screen, so every panel is written as "move to its place,
 * draw, move back": the line's total width stays zero and its start stays the middle of the
 * screen, whatever the panels hold. Distances are therefore measured from the middle; the
 * hotbar is 182 pixels wide, so its edges are 91 pixels out.
 */
final class HotbarHud {

    private static final int HOTBAR_HALF = 91;
    private static final int PAD = 3, ICON = 9, GAP = 2;

    private HotbarHud() {
    }

    /**
     * The whole line for one player, or null when nothing is showing.
     *
     * @param message an action bar message is being shown with the HUD
     */
    static Component render(PHUWMCCore plugin, UiAssets assets, HudSettings.Layout layout, Player p, long tick, boolean message) {
        TextComponent.Builder line = Component.text();
        boolean any = false;
        for (HudSettings.Element e : layout.elements()) {
            if (!e.worlds().isEmpty() && !e.worlds().contains(p.getWorld().getName().toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (!e.permission().isBlank() && !p.hasPermission(e.permission())) {
                continue;
            }
            if (message && e.row() == 3 && e.anchor().equals("center")) {
                continue; // the top row's middle is where an action bar message is written: make room for it
            }
            Component panel = panel(plugin, assets, e, p, tick);
            if (panel != null) {
                line.append(panel);
                any = true;
            }
        }
        return any ? line.build() : null;
    }

    /** A face's text as the HUD font can draw it. */
    private static String textOf(PHUWMCCore plugin, UiAssets assets, String raw, Player p) {
        if (raw.isBlank()) {
            return "";
        }
        // Parsed as for a player without the pack, so glyph shortcodes become plain symbols or nothing.
        return assets.hudText(Text.plain(Text.parse(plugin.placeholders().apply(raw, p), false))).trim();
    }

    private static Component panel(PHUWMCCore plugin, UiAssets assets, HudSettings.Element e, Player p, long tick) {
        // The faces that have something to show now; with several, they take turns.
        List<HudSettings.Face> showing = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        for (HudSettings.Face f : e.faces()) {
            if (!f.showIf().isBlank() && Text.plain(Text.parse(plugin.placeholders().apply(f.showIf(), p), false)).isBlank()) {
                continue;
            }
            String text = textOf(plugin, assets, f.text(), p);
            if (text.isEmpty() && (!f.text().isBlank() || assets.iconChar(f.icon()) == null)) {
                continue; // its value is empty (no team, no challenge), or there is nothing to draw at all
            }
            showing.add(f);
            texts.add(text);
        }
        if (showing.isEmpty()) {
            return null;
        }
        int turn = (int) ((tick / e.cycleTicks()) % showing.size());
        HudSettings.Face f = showing.get(turn);
        String text = texts.get(turn);
        String icon = assets.iconChar(f.icon());
        int textWidth = assets.hudWidth(text);
        boolean bar = !f.bar().isBlank();
        int content = (icon != null ? ICON : 0) + (icon != null && textWidth > 0 ? 1 : 0) + Math.max(0, textWidth - 1)
                + (bar ? ((icon != null || textWidth > 0) ? GAP + 1 : 0) + 50 : 0);
        int width = PAD + content + PAD;
        int x = switch (e.anchor()) {
            case "right" -> HOTBAR_HALF + e.offset();
            case "center" -> e.offset() - width / 2;
            default -> -(HOTBAR_HALF + e.offset() + width);
        };
        Key font = Ui.hudFont(e.row());
        TextComponent.Builder out = Component.text();
        int cursor = 0; // where the text cursor is, measured from the panel's left edge
        out.append(Ui.image(Ui.space(x), font));
        if (e.backdrop()) {
            out.append(Ui.image(backdrop(width) + Ui.space(-width), font));
        }
        out.append(Ui.image(Ui.space(PAD), font));
        cursor += PAD;
        if (icon != null) {
            out.append(Ui.image(icon + (textWidth > 0 ? Ui.space(1) : ""), font));
            cursor += ICON + (textWidth > 0 ? 1 : 0);
        }
        if (textWidth > 0) {
            out.append(Component.text(text).font(font).color(f.color()));
            cursor += textWidth;
        }
        if (bar) {
            float progress = HudSettings.progress(plugin.placeholders().apply(f.bar(), p));
            int filled = Math.round(progress * Ui.BAR_INNER);
            int lead = (icon != null || textWidth > 0) ? GAP : 0;
            // The frame is 50 wide and advances 51; step back into it, draw the fill, then go to its right edge.
            out.append(Ui.image(Ui.space(lead) + frame() + Ui.space(-50) + fill(filled) + Ui.space(Ui.BAR_INNER - filled + 1), font));
            cursor += lead + 51 - 50 + filled + (Ui.BAR_INNER - filled + 1);
        }
        out.append(Ui.image(Ui.space(-(x + cursor)), font));
        return out.build();
    }

    private static String backdrop(int width) {
        return Ui.backdrop(width);
    }

    private static String frame() {
        return Ui.barFrame();
    }

    private static String fill(int pixels) {
        return Ui.barFill(pixels);
    }
}
