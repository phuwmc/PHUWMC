#!/usr/bin/env python3
"""Makes nano-games-pack.zip, the resource pack with the rank, tag and mastery pictures and the coin.
usage: python3 pack/build.py            writes pack/nano-games-pack.zip (the same bytes every time)

How a picture gets into the game: the plugin sends a "translation" called nano.<picture> with the plain words as its
fallback. This pack translates it into one character, and draws that character with the picture. A player without the
pack has no such translation and reads the words. The names here and in Pictures.java must be the same (PicturesTest)."""
import json, os, struct, zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
# Each picture's character is its place in this list, so new ones go at the end.
ORDER = open(os.path.join(HERE, "pictures.txt"), encoding="utf-8").read().split()

providers, lang = [], {}
for i, name in enumerate(ORDER):
    char = chr(0xE100 + i)
    w, h = struct.unpack(">II", open(f"{HERE}/pictures/{name}.png", "rb").read()[16:24])
    height, ascent = (8, 7) if name == "coin" else (9, 8)
    assert w <= 256 and h <= 256, name
    providers.append({"type": "bitmap", "file": f"nano:font/{name}.png", "height": height, "ascent": ascent, "chars": [char]})
    # White, so that the colour of the words does not tint the picture. ".s": with a space after it.
    lang[f"nano.{name}"] = "§f" + char
    lang[f"nano.{name}.s"] = "§f" + char + " "

files = {
    # The range is wide on purpose: fonts and translations have not changed for years.
    "pack.mcmeta": json.dumps({"pack": {"description": "Nano Games", "pack_format": 15, "supported_formats": [15, 999], "min_format": 15, "max_format": 999}}, indent=1).encode(),
    "assets/minecraft/font/default.json": json.dumps({"providers": providers}, indent=1).encode(),
    "assets/nano/lang/en_us.json": json.dumps(lang, indent=1).encode(),
    "pack.png": open(HERE + "/pack.png", "rb").read(),
}
for name in ORDER:
    files[f"assets/nano/textures/font/{name}.png"] = open(f"{HERE}/pictures/{name}.png", "rb").read()

with zipfile.ZipFile(HERE + "/nano-games-pack.zip", "w", zipfile.ZIP_DEFLATED) as z:
    for path in sorted(files):
        info = zipfile.ZipInfo(path, (2026, 1, 1, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        info.external_attr = 0o644 << 16
        z.writestr(info, files[path])
print(len(ORDER), "pictures,", os.path.getsize(HERE + "/nano-games-pack.zip"), "bytes")
