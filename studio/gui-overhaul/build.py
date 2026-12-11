#!/usr/bin/env python3
"""PHUWMC Creator Studio - builds the interface overhaul: Minecraft's own windows, buttons,
tooltips and HUD in the slate style of PHUWMC's menu window.

    python3 studio/gui-overhaul/build.py <minecraft assets>/assets/minecraft/textures/gui

Needs Minecraft's own interface textures as the layout reference (every window, slot and arrow
stays exactly where the game expects it) and Pillow. Run by hand when the style or the
Minecraft version changes; the results are kept in the repository:

    src/main/resources/pack-extras/gui/**      the pack files (under assets/minecraft/textures/gui/)
    src/main/resources/pack-extras/gui/index.json   their list, read by the plugin

Two kinds of output:
  * windows and their pieces (inventory, chests, furnaces, the creative tabs, the recipe book,
    advancements...): Minecraft's greys are replaced colour for colour by the slate palette;
    anything coloured (flames, arrows, bubbles) is left as it is;
  * controls and HUD (buttons, sliders, text boxes, tabs, tooltips, the hotbar, the XP bar):
    drawn new, as flat plates and bays.
Left as Minecraft has them, on purpose: the boss bars (their colour is their meaning), the
recipe and tutorial pop-ups and the book (dark text that needs a light page), icons.
"""
import json
import os
import sys
from PIL import Image

OUT, PANEL, HI, SH = (0x25, 0x27, 0x2f), (0x5c, 0x5e, 0x69), (0x74, 0x76, 0x7f), (0x4a, 0x4c, 0x55)
BAY, BAYEDGE, LIP = (0x2e, 0x33, 0x42), (0x1a, 0x1c, 0x24), (0x6d, 0x6f, 0x79)
BRIGHT, HOVER, HOVER_HI, OFF = (0xe9, 0xea, 0xee), (0x6b, 0x6e, 0x7b), (0x8a, 0x8d, 0x98), (0x3c, 0x3e, 0x47)
GREEN, GREEN_HI, GREEN_SH = (0x7d, 0xea, 0x8a), (0xb4, 0xf5, 0xbb), (0x4f, 0xb8, 0x5c)
CYAN, CYAN_HI, CYAN_SH = (0x5c, 0xc8, 0xff), (0xb0, 0xe4, 0xff), (0x2f, 0x8f, 0xc8)

# Minecraft's window greys -> the slate palette.
EXACT = {
    (0xc6, 0xc6, 0xc6): PANEL,     # the window
    (0xff, 0xff, 0xff): HI,        # lit edges
    (0x8b, 0x8b, 0x8b): BAY,       # slots
    (0x37, 0x37, 0x37): BAYEDGE,   # a slot's dark edge
    (0x55, 0x55, 0x55): SH,        # shaded edges
    (0x00, 0x00, 0x00): OUT,       # outlines
    (0x21, 0x21, 0x21): (0x1e, 0x20, 0x28),
}
DARK, LIGHT = BAYEDGE, HOVER_HI


def grey(c):
    return max(c[:3]) - min(c[:3]) <= 6


def ramp(c):
    t = sum(c[:3]) / 3 / 255
    return tuple(round(DARK[i] + (LIGHT[i] - DARK[i]) * t) for i in range(3))


def remap(im, whites):
    """Opaque greys to slate. whites=False keeps pure white (a sprite's own detail)."""
    im = im.convert("RGBA")
    px = im.load()
    for y in range(im.height):
        for x in range(im.width):
            r, g, b, a = px[x, y]
            if a != 255 or not grey((r, g, b)):
                continue
            if (r, g, b) == (255, 255, 255) and not whites:
                continue
            px[x, y] = EXACT.get((r, g, b), ramp((r, g, b))) + (255,)
    return im


def has_panel(im):
    colours = {c[:3] for _, c in (im.convert("RGBA").getcolors(1 << 22) or []) if c[3] == 255}
    return (0xc6, 0xc6, 0xc6) in colours or (0x8b, 0x8b, 0x8b) in colours


def canvas(w, h):
    return Image.new("RGBA", (w, h), (0, 0, 0, 0))


def rect(im, x, y, w, h, c):
    if w > 0 and h > 0:
        im.paste(c + (255,) if len(c) == 3 else c, (x, y, x + w, y + h))


def plate(w, h, fill=PANEL, edge=OUT, hi=HI, sh=SH, bottom=True):
    """A raised plate: 1 px outline, lit top and left, shaded bottom and right."""
    im = canvas(w, h)
    rect(im, 0, 0, w, h, edge)
    rect(im, 1, 1, w - 2, h - (2 if bottom else 1), fill)
    rect(im, 1, 1, w - 2, 1, hi)
    rect(im, 1, 1, 1, h - (2 if bottom else 1), hi)
    if bottom:
        rect(im, 1, h - 2, w - 2, 1, sh)
    rect(im, w - 2, 1, 1, h - (2 if bottom else 1), sh)
    return im


def bay(w, h, edge=BAYEDGE, fill=BAY):
    im = canvas(w, h)
    rect(im, 0, 0, w, h, edge)
    rect(im, 1, 1, w - 2, h - 2, fill)
    return im


def nine(w, h, border):
    return {"gui": {"scaling": {"type": "nine_slice", "width": w, "height": h, "border": border}}}


def main():
    src = sys.argv[1].rstrip("/")
    root = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "src", "main", "resources", "pack-extras", "gui"))
    base = "assets/minecraft/textures/gui/"
    out = {}

    def put(rel, im, meta=None):
        out[base + rel] = im
        if meta is not None:
            out[base + rel + ".mcmeta"] = meta

    def copy_meta(rel):
        path = os.path.join(src, rel + ".mcmeta")
        return json.load(open(path)) if os.path.exists(path) else None

    def mapped(rel, whites=None):
        im = Image.open(os.path.join(src, rel))
        put(rel, remap(im, has_panel(im) if whites is None else whites), copy_meta(rel))

    def walk(folder):
        for dirpath, _, names in os.walk(os.path.join(src, folder)):
            for n in sorted(names):
                if n.endswith(".png"):
                    yield os.path.relpath(os.path.join(dirpath, n), src).replace(os.sep, "/")

    # ---- Windows: colour for colour -------------------------------------------------------
    for rel in walk("container"):
        mapped(rel, True)
    for rel in ["recipe_book.png", "advancements/window.png"]:
        mapped(rel, True)
    for folder in ["sprites/container", "sprites/recipe_book", "sprites/advancements", "sprites/gamemode_switcher",
                   "sprites/popup", "sprites/dialog", "sprites/statistics", "sprites/spectator"]:
        for rel in walk(folder):
            mapped(rel)
    for rel in ["sprites/toast/advancement.png", "sprites/toast/system.png", "sprites/toast/now_playing.png",
                "sprites/hud/effect_background.png", "sprites/hud/effect_background_ambient.png",
                "sprites/hud/hotbar_offhand_left.png", "sprites/hud/hotbar_offhand_right.png",
                "sprites/widget/cross_button.png", "sprites/widget/cross_button_highlighted.png",
                "sprites/widget/locked_button.png", "sprites/widget/locked_button_disabled.png", "sprites/widget/locked_button_highlighted.png",
                "sprites/widget/unlocked_button.png", "sprites/widget/unlocked_button_disabled.png", "sprites/widget/unlocked_button_highlighted.png",
                "sprites/widget/page_backward.png", "sprites/widget/page_backward_highlighted.png",
                "sprites/widget/page_forward.png", "sprites/widget/page_forward_highlighted.png",
                "sprites/widget/slot_frame.png", "sprites/widget/preedit.png"]:
        if os.path.exists(os.path.join(src, rel)):
            mapped(rel)

    # ---- Controls: drawn new --------------------------------------------------------------
    W = "sprites/widget/"
    for name in ["button", "realms_button"]:
        put(W + name + ".png", plate(200, 20), nine(200, 20, 3))
        put(W + name + "_highlighted.png", plate(200, 20, HOVER, BRIGHT, HOVER_HI, SH), nine(200, 20, 3))
        put(W + name + "_disabled.png", plate(200, 20, OFF, OUT, OFF, OFF), nine(200, 20, 3))
    put(W + "slider.png", bay(200, 20), nine(200, 20, 3))
    put(W + "slider_highlighted.png", bay(200, 20, BRIGHT), nine(200, 20, 3))
    handle = {"left": 3, "top": 3, "right": 3, "bottom": 3}
    put(W + "slider_handle.png", plate(8, 20), nine(8, 20, handle))
    put(W + "slider_handle_highlighted.png", plate(8, 20, HOVER, BRIGHT, HOVER_HI, SH), nine(8, 20, handle))
    put(W + "text_field.png", bay(200, 20), nine(200, 20, 3))
    put(W + "text_field_highlighted.png", bay(200, 20, BRIGHT), nine(200, 20, 3))
    for selected in (False, True):
        for hover in (False, True):
            im = bay(20, 20, BRIGHT if hover else BAYEDGE)
            rect(im, 1, 1, 18, 1, OUT)
            rect(im, 1, 1, 1, 18, OUT)
            if selected:  # a green tick, two pixels thick
                for i, (x, y) in enumerate([(4, 10), (5, 11), (6, 12), (7, 13), (8, 12), (9, 11), (10, 10), (11, 9), (12, 8), (13, 7), (14, 6)]):
                    rect(im, x, y, 2, 2, GREEN)
                    rect(im, x, y + 2, 2, 1, GREEN_SH)
            put(W + "checkbox" + ("_selected" if selected else "") + ("_highlighted" if hover else "") + ".png", im)
    tab = {"left": 3, "top": 3, "right": 3, "bottom": 0}
    for selected in (False, True):
        for hover in (False, True):
            im = plate(130, 24, PANEL if selected else SH, BRIGHT if hover else OUT, HI if selected else PANEL, SH if selected else OFF, bottom=False)
            put(W + "tab" + ("_selected" if selected else "") + ("_highlighted" if hover else "") + ".png", im, nine(130, 24, tab))
    put(W + "scroller.png", plate(6, 32), nine(6, 32, 2))
    put(W + "scroller_background.png", bay(6, 32), nine(6, 32, 1))

    # ---- Tooltips: Minecraft's shapes, in slate ---------------------------------------------
    for name, colour in (("background", BAY), ("frame", HI)):
        rel = "sprites/tooltip/" + name + ".png"
        im = Image.open(os.path.join(src, rel)).convert("RGBA")
        px = im.load()
        for y in range(im.height):
            for x in range(im.width):
                if px[x, y][3]:
                    px[x, y] = colour + (px[x, y][3],)
        put(rel, im, copy_meta(rel))

    # ---- HUD --------------------------------------------------------------------------------
    H = "sprites/hud/"
    bar = plate(182, 22)
    for i in range(9):
        bar.paste(bay(18, 18), (2 + i * 20, 2))
    put(H + "hotbar.png", bar)
    sel = canvas(24, 23)
    rect(sel, 0, 0, 24, 23, OUT)
    rect(sel, 1, 1, 22, 22, BRIGHT)
    rect(sel, 3, 3, 18, 20, OUT)
    rect(sel, 4, 4, 16, 19, (0, 0, 0, 0))
    put(H + "hotbar_selection.png", sel)

    def track():
        im = canvas(182, 5)
        rect(im, 0, 0, 182, 5, OUT)
        rect(im, 1, 1, 180, 3, BAY)
        return im

    def fill(hi, mid, sh):
        im = canvas(182, 5)
        rect(im, 0, 0, 182, 5, OUT)
        rect(im, 1, 1, 180, 1, hi)
        rect(im, 1, 2, 180, 1, mid)
        rect(im, 1, 3, 180, 1, sh)
        return im

    put(H + "experience_bar_background.png", track())
    put(H + "experience_bar_progress.png", fill(GREEN_HI, GREEN, GREEN_SH))
    put(H + "jump_bar_background.png", track())
    put(H + "jump_bar_progress.png", fill(CYAN_HI, CYAN, CYAN_SH))
    put(H + "jump_bar_cooldown.png", fill(HI, PANEL, SH))
    # Hearts, armour, food and air keep their shapes and colours; only the black outline becomes the slate ink.
    for rel in list(walk("sprites/hud/heart")) + [H + n + ".png" for n in
            ["armor_empty", "armor_full", "armor_half", "food_empty", "food_empty_hunger", "food_full", "food_full_hunger",
             "food_half", "food_half_hunger", "air", "air_bursting", "air_empty"]]:
        im = Image.open(os.path.join(src, rel)).convert("RGBA")
        px = im.load()
        for y in range(im.height):
            for x in range(im.width):
                if px[x, y] == (0, 0, 0, 255):
                    px[x, y] = OUT + (255,)
        put(rel, im, copy_meta(rel))

    # Ping bars (the tab list): five slate steps, green as many as the connection is good.
    for n in range(1, 6):
        im = canvas(10, 8)
        for i in range(5):
            h = 2 + i * 1 + (1 if i >= 3 else 0)
            x = i * 2
            lit = i < n
            colour = (GREEN if n >= 4 else (0xff, 0xd3, 0x5c) if n >= 2 else (0xff, 0x7a, 0x7a)) if lit else SH
            rect(im, x, 8 - h, 2, h, OUT)
            rect(im, x, 8 - h, 1, h - 1, colour)
        put("sprites/icon/ping_%d.png" % n, im)
    unknown = canvas(10, 8)
    for i in range(5):
        h = 2 + i + (1 if i >= 3 else 0)
        rect(unknown, i * 2, 8 - h, 2, h, OUT)
        rect(unknown, i * 2, 8 - h, 1, h - 1, SH)
    put("sprites/icon/ping_unknown.png", unknown)

    # ---- Write ------------------------------------------------------------------------------
    for dirpath, _, names in os.walk(root):
        for n in names:
            os.remove(os.path.join(dirpath, n))
    for rel, data in sorted(out.items()):
        path = os.path.join(root, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        if isinstance(data, dict):
            with open(path, "w") as f:
                json.dump(data, f, separators=(",", ":"))
                f.write("\n")
        else:
            data.save(path, optimize=True)
    with open(os.path.join(root, "index.json"), "w") as f:
        json.dump({"comment": "Generated by studio/gui-overhaul/build.py. Minecraft's interface in PHUWMC's slate style.",
                   "files": sorted(out)}, f, indent=1)
        f.write("\n")
    print(len(out), "files written to", root)


if __name__ == "__main__":
    main()
