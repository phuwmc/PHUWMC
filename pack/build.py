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
    assert h == height or name in ("coin", "fade", "tab_logo"), f"{name} is {h} pixels high, not {height}"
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

# The teleport screen (pack/loading/README.md): black, with the logo, TELEPORTING and three dots, in place of "Reconfiguring..."
# and "Loading terrain...". The game writes one line of text on each, at other heights, so there are two sets of characters.
# Spaces that go backwards put the three pictures under each other.
LOADING = FIRST + 0x700
OTHER = "cbk_zam go_fr hal_ua jv_id uz_uz vro af_za ar_sa ast_es az_az ba_ru bar be_by be_latn bg_bg br_fr brb bs_ba ca_es cs_cz cv_cu cy_gb da_dk de_at de_ch de_de el_gr en_au en_ca en_gb en_nz en_pt en_ud enp enws eo_uy es_ar es_cl es_ec es_es es_mx es_uy es_ve esan et_ee eu_es fa_ir fi_fi fil_ph fo_fo fr_ca fr_ch fr_fr fra_de fur_it fy_nl ga_ie gd_gb gl_es got_de haw_us he_il hi_in hn_no hr_hr hu_hu hy_am id_id ig_ng io_en is_is isv it_it ja_jp jbo_en ka_ge kk_kz kn_in ko_kr ksh kw_gb ky_kg la_la lb_lu li_li lmo lo_la lol_us lt_lt lv_lv lzh mk_mk mn_mn ms_my mt_mt nah nds_de nl_be nl_nl nn_no no_no oc_fr ovd pl_pl pls pt_br pt_pt qcb_es qid qya_aa ro_ro rpr ru_ru ry_ua sah_sah se_no sk_sk sl_si so_so sq_al sr_cs sr_sp sv_se sxu szl ta_in th_th tl_ph tlh_aa tok tr_tr tt_ru tzo_mx uk_ua val_es vec_it vi_vn vp_vl yi_de yo_ng zh_cn zh_hk zh_tw zlm_arab".split()
words = {}
# For each of the two: how high the pictures are over its line of text.
for n, (key, over) in enumerate((("multiplayer.downloadingTerrain", 0), ("connect.reconfiguring", 26))):
    logo, word, dots = (chr(LOADING + 4 * n + i) for i in range(3))
    for char, name, height, ascent in ((logo, "logo", 71, 45 + over), (word, "word", 5, -27 + over), (dots, "dots", 6, -35 + over)):
        providers.append({"type": "bitmap", "file": f"nano:font/loading/{name}.png", "height": height, "ascent": ascent, "chars": [char]})
    # 65 wide, 56 wide and 25 wide (each with the gap after a letter).
    words[key] = "\u00a7f" + logo + chr(LOADING + 16) + word + chr(LOADING + 17) + dots + chr(LOADING + 18)
providers.append({"type": "space", "advances": {chr(LOADING + 16): -60, chr(LOADING + 17): -41, chr(LOADING + 18): 20}})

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

for name in ("logo", "word", "dots"):
    files[f"assets/nano/textures/font/loading/{name}.png"] = open(f"{HERE}/loading/{name}.png", "rb").read()
for code in ["en_us"] + OTHER:
    files[f"assets/minecraft/lang/{code}.json"] = json.dumps(words, indent=1).encode()
# What the game draws behind its loading screens (and nothing else, while a player is on a server).
for side in range(6):
    files[f"assets/minecraft/textures/gui/title/background/panorama_{side}.png"] = open(f"{HERE}/loading/black.png", "rb").read()

# The Stalker of Hunters vs Runners, for the BetterModel plugin (pack/hunter/README.md). Which of its folders a part is in depends on
# BetterModel's version, so each name is in the first few.
files["assets/nano/textures/item/hunter.png"] = open(HERE + "/hunter/hunter.png", "rb").read()
for name, part in json.load(open(HERE + "/hunter/parts.json")).items():
    files[f"assets/nano/models/hunter/{part}.json"] = open(f"{HERE}/hunter/parts/{part}.json", "rb").read()
    for folder in "abcd":
        files[f"assets/bettermodel/items/{folder}/{name}.json"] = json.dumps({"model": {"type": "model", "model": f"nano:hunter/{part}",
                "tints": [{"type": "custom_model_data", "default": 16777215}]}}).encode()

# The Stalker's sounds (pack/sounds/README.md).
files["assets/nanogames/sounds.json"] = open(HERE + "/sounds/sounds.json", "rb").read()
for sound in sorted(os.listdir(HERE + "/sounds/stalker")):
    files[f"assets/nanogames/sounds/stalker/{sound}"] = open(f"{HERE}/sounds/stalker/{sound}", "rb").read()

# Minecraft's own signal bars in the tab list, in blue (26.3: ten by eight pixels, here).
for bar in sorted(os.listdir(HERE + "/signal_bars")):
    files[f"assets/minecraft/textures/gui/sprites/icon/{bar}"] = open(f"{HERE}/signal_bars/{bar}", "rb").read()

# The hats and pets (pack/cosmetics).
import sys
sys.path.insert(0, HERE + "/cosmetics")
import make
files.update(make.make()[0])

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
# The same for the text shader: it moves the logo and the dots, and draws the big logos smoothly at every size.
for shader in ("text.vsh", "text.fsh"):
    files[f"rounded/assets/minecraft/shaders/core/{shader}"] = open(f"{HERE}/loading/{shader}", "rb").read()
for name in ("logo", "dots"):
    files[f"rounded/assets/nano/textures/font/loading/{name}.png"] = open(f"{HERE}/loading/{name}_moving.png", "rb").read()
write("nano-games-pack.zip", files)
# There is one pack. The second name is the same file, for as long as its link may still be in use.
write("nano-games-pack-rounded.zip", files)
