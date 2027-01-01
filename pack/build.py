#!/usr/bin/env python3
"""Makes nano-games-pack.zip, the resource pack with the rank, tag, mastery, level and scoreboard pictures and the coin.
usage: python3 pack/build.py            writes pack/nano-games-pack.zip, and the same file as nano-games-pack-rounded.zip (the same bytes every time)

How a picture gets into the game: the plugin sends a "translation" called nano.<picture> with the plain words as its
fallback. This pack translates it into one character, and draws that character with the picture. A player without the
pack has no such translation and reads the words. The names here and in Pictures.java must be the same (PicturesTest)."""
import json, os, struct, zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
# Each picture's character is its place in this list, so new ones go at the end.
# The characters are at the far end of the private ones (U+10E100 on). The usual ones, U+E000 to U+F8FF, are full of other
# packs: Nexo has spaces that go backwards at U+E101 to U+E108, which pulled the text after a Build Team tag off the screen.
FIRST = 0x10E100
ORDER = open(os.path.join(HERE, "pictures.txt"), encoding="utf-8").read().split()

providers, lang = [], {}
for i, name in enumerate(ORDER):
    char = chr(FIRST + i)
    w, h = struct.unpack(">II", open(f"{HERE}/pictures/{name}.png", "rb").read()[16:24])
    # The fade is one black picture, far bigger than the screen when it is shown as a title.
    # Titles are 17 pixels high and hang over the line below them; labels, teams and roles are 7, the height of a letter.
    height, ascent = (8, 7) if name == "coin" else (17, 7) if name.startswith("title_") else (35, 2) if name == "tab_logo" else (1024, 512) if name == "fade" else (7, 7) if name.startswith(("label_", "role_", "tab_")) else (9, 8)
    assert h == height or name in ("coin", "fade"), f"{name} is {h} pixels high, not {height}"
    assert w <= 256 and h <= 256, name
    providers.append({"type": "bitmap", "file": f"nano:font/{name}.png", "height": height, "ascent": ascent, "chars": [char]})
    # White, so that the colour of the words does not tint the picture. ".s": with a space after it.
    lang[f"nano.{name}"] = "§f" + char
    lang[f"nano.{name}.s"] = "§f" + char + " "
# The cube over the tab list is four lines high. The lines are in here, so a player without the pack has no hole there.
lang["nano.tab_logo"] += "\n" * 4

# Between a level and the tag after it: nothing with the pack, as between all tags, and a space between the words without it.
lang["nano.gap"] = ""

# The 500 level tags are one picture of 25 across and 20 down: level_15 in chat, the tab list and over heads, and
# level_small_15 on the scoreboard. They have places of their own, so a new picture in the list moves nothing.
assert len(ORDER) <= 0x300
for name, sheet, first, height, ascent in (("level", "levels_9", FIRST + 0x300, 9, 8), ("level_small", "levels_7", FIRST + 0x500, 7, 7)):
    w, h = struct.unpack(">II", open(f"{HERE}/{sheet}.png", "rb").read()[16:24])
    assert (w, h) == (25 * 22, 20 * height), sheet
    rows = ["".join(chr(first + row * 25 + i) for i in range(25)) for row in range(20)]
    providers.append({"type": "bitmap", "file": f"nano:font/{sheet}.png", "height": height, "ascent": ascent, "chars": rows})
    for n in range(500):
        lang[f"nano.{name}_{n + 1}"] = "§f" + chr(first + n)
        lang[f"nano.{name}_{n + 1}.s"] = "§f" + chr(first + n) + " "

files = {
    # The range is wide on purpose: fonts and translations have not changed for years.
    "pack.mcmeta": json.dumps({"pack": {"description": "Nano Games", "pack_format": 15, "supported_formats": [15, 999], "min_format": 15, "max_format": 999}}, indent=1).encode(),
    "assets/minecraft/font/default.json": json.dumps({"providers": providers}, indent=1).encode(),
    "assets/nano/lang/en_us.json": json.dumps(lang, indent=1).encode(),
    "pack.png": open(HERE + "/pack.png", "rb").read(),
}
for name in ORDER:
    files[f"assets/nano/textures/font/{name}.png"] = open(f"{HERE}/pictures/{name}.png", "rb").read()
for sheet in ("levels_9", "levels_7"):
    files[f"assets/nano/textures/font/{sheet}.png"] = open(f"{HERE}/{sheet}.png", "rb").read()

# Minecraft's own signal bars in the tab list, in blue (26.3: ten by eight pixels, here).
for bar in sorted(os.listdir(HERE + "/signal_bars")):
    files[f"assets/minecraft/textures/gui/sprites/icon/{bar}"] = open(f"{HERE}/signal_bars/{bar}", "rb").read()

def write(name, files):
    with zipfile.ZipFile(f"{HERE}/{name}", "w", zipfile.ZIP_DEFLATED) as z:
        for path in sorted(files):
            info = zipfile.ZipInfo(path, (2026, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            z.writestr(info, files[path])
    print(name + ":", len(ORDER), "pictures,", os.path.getsize(f"{HERE}/{name}"), "bytes")


# Round corners on the scoreboard and the tab list. They replace two of Minecraft's own shaders, made for 26.3 (pack format
# 97) and only used there: any other version has the square boxes. Test them with pack/rounded/try.py.
meta = json.loads(files["pack.mcmeta"])
meta["overlays"] = {"entries": [{"directory": "rounded", "min_format": 97, "max_format": 97}]}
files["pack.mcmeta"] = json.dumps(meta, indent=1).encode()
for shader in ("gui.vsh", "gui.fsh"):
    files[f"rounded/assets/minecraft/shaders/core/{shader}"] = open(f"{HERE}/rounded/{shader}", "rb").read()
write("nano-games-pack.zip", files)
# There is one pack. The second name is the same file, for as long as its link may still be in use.
write("nano-games-pack-rounded.zip", files)
