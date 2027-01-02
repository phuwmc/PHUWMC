"""The hats of /cosmetics. All of them are drawn here, for Nano Games."""
import math
from kit import Design, hue, mix, only, plain, rgb, tones

ALL = []


def hat(name, **k):
    d = Design(name, **k)
    ALL.append(d)
    return d


def band(c, trim=None):
    return lambda face, x, y, w, h, f: trim if trim and (x + y) % 4 == 0 else c


def pattern(rows, key, otherwise=None):
    """A little picture on a face, written as rows of letters."""
    def paint(face, x, y, w, h, f):
        r = rows[y] if y < len(rows) else ""
        return key.get(r[x]) if x < len(r) and r[x] in key else otherwise
    return paint


# ---- Propeller: six colours, and blades that really turn. In each frame of the texture one of eight positions is drawn. ----
d = hat("propeller", frames=8, frametime=1)
six = ["#ff4d5e", "#ffc933", "#3a9bff", "#3fd07a"]
def quarter(face, x, y, w, h, f):
    left = {"north": x >= w / 2, "south": x < w / 2, "west": None, "east": None}.get(face)
    if face == "up":
        i = (x >= w / 2) + 2 * (y >= h / 2)
    elif face in ("north", "south"):
        i = (0 if left else 1) + (0 if face == "north" else 2)
    elif face in ("west", "east"):
        front = x < w / 2 if face == "west" else x >= w / 2
        i = (0 if face == "west" else 1) + (0 if front else 2)
    else:
        return "#5c1a1b"
    c = rgb(six[i])
    high, c, low = tones(c)
    return low if y == h - 1 and face != "up" else high if y == 0 and face != "up" else c
d.box((3.4, 10.5, 3.4), (12.6, 13, 12.6), quarter).box((4.4, 13, 4.4), (11.6, 14.4, 11.6), quarter)
d.box((4, 10.4, 0.2), (12, 11, 3.6), plain("#3fd07a"))
d.box((7.2, 14.4, 7.2), (8.8, 16.4, 8.8), plain("#adb5bd"), noise=2).box((6.9, 17.1, 6.9), (9.1, 18, 9.1), plain("#e5383b"))
def blade(n):
    def paint(face, x, y, w, h, f):
        if f != n:
            return None
        k = x if w > h else y
        far = min(k, max(w, h) - 1 - k)
        return "#e5383b" if far < 2 else "#f8f9fa" if far < 4 else "#ffb703"
    return paint
for n, (along, angle) in enumerate((("x", 0), ("x", 22.5), ("x", 45), ("z", -22.5), ("z", 0), ("z", 22.5), ("x", -45), ("x", -22.5))):
    a, b = ((1.5, 16.4, 7), (14.5, 16.9, 9)) if along == "x" else ((7, 16.4, 1.5), (9, 16.9, 14.5))
    d.box(a, b, blade(n), rot=("y", angle, (8, 16.6, 8)) if angle else None, noise=2)

# ---- Top hat ----
d = hat("top_hat", frames=40, frametime=2)
silk = plain("#34344a")
d.box((1.5, 11.6, 1.5), (14.5, 12.5, 14.5), plain("#34344a")).box((1, 12.1, 1.5), (1.6, 13.1, 14.5), "#2c2c38").box((14.4, 12.1, 1.5), (15, 13.1, 14.5), "#2c2c38")
d.box((3.5, 12.5, 3.5), (12.5, 15, 12.5), lambda face, x, y, w, h, f: "#ffb703" if y in (0, h - 1) else "#c77f00")
d.box((3.7, 15, 3.7), (12.3, 21, 12.3), silk)
for a, b in (((3.3, 21, 3.3), (12.7, 22, 4.3)), ((3.3, 21, 11.7), (12.7, 22, 12.7)), ((3.3, 21, 4.3), (4.3, 22, 11.7)), ((11.7, 21, 4.3), (12.7, 22, 11.7))):
    d.box(a, b, plain("#3d3d56"))
# Now and then a rabbit looks out of it.
RISE = {**{n: 0 for n in (20, 35)}, **{n: 1 for n in (21, 34)}, **{n: 2 for n in range(22, 34)}}
def peeps(step, paint):
    return lambda face, x, y, w, h, f: paint(face, x, y, w, h, f) if RISE.get(f) == step else None
def bunny(face, x, y, w, h, f):
    if face != "north":
        return plain("#ffffff")(face, x, y, w, h, f)
    return pattern(["......", "K....K" if f not in (27, 28) else "......", "..PP..", "......"], {"K": "#3a2450", "P": "#ff8fb8"}, "#ffffff")(face, x, y, w, h, f)
for step, up in enumerate((-3, 0, 2.4)):
    d.box((5, 19 + up, 5.4), (11, 23 + up, 10.6), peeps(step, bunny))
    for x in (5.6, 8.9):
        d.box((x, 23 + up, 7.4), (x + 1.5, 27 + up, 8.4), peeps(step, only(("north",), lambda face, px, y, w, h, f: "#ffb3cf" if 0 < y else "#ffffff", plain("#ffffff"))))
d.box((10.2, 13, 2.9), (11.8, 17.5, 3.6), pattern(["..", "RR", "RR", "WR", "RW"], {"R": "#e5383b", "W": "#ffffff"}, None), noise=2)

# ---- Nano cap: the server's own colours, with the cube on it ----
d = hat("nano_cap")
gold = plain("#ffaa00", "#c77f00")
d.box((3.4, 9.8, 3.4), (12.6, 13.4, 12.6), lambda face, x, y, w, h, f: "#e09400" if face != "up" and x == w // 2 and face == "south" else gold(face, x, y, w, h, f))
d.box((4.4, 13.4, 4.4), (11.6, 14, 11.6), gold).box((7.3, 14, 7.3), (8.7, 14.5, 8.7), "#ffffff")
d.box((3.8, 9.8, -0.6), (12.2, 10.6, 3.6), plain("#3b2a12", "#2a1d0b"))
cube = ["..WWWW..", ".WWWWWW.", "GWWWWWWO", "GGWWWWOO", "GGGWWOOO", "GGGGOOOO", ".GGGOOO.", "...GO..."]
d.box((5.2, 9.9, 2.95), (10.8, 14.1, 3.6), plain("#fff6e0")).box((6.2, 10.2, 2.8), (9.8, 13.8, 3.5), only(("north",), pattern(cube, {"W": "#ffd23a", "G": "#ff9d1f", "O": "#d9661a"}), lambda *a: None), noise=2, detail=2)

# ---- Sunnies ----
def lens(top, low):
    """Two flat bands, and a glint that runs across now and then."""
    return lambda face, x, y, w, h, f: "#ffffff" if face == "north" and 0 <= x - y - f + 4 < 2 else top if y < h / 2 else low
def shades(name, frame, top, low):
    d = hat(name, detail=2, frames=30, frametime=2)
    for x in (4.3, 8.5):
        d.box((x, 6.3, 3.05), (x + 3.2, 8.3, 3.45), lens(top, low), noise=2)
        d.box((x - 0.4, 8.2, 2.9), (x + 3.6, 8.9, 3.6), frame, noise=2).box((x - 0.2, 5.9, 2.95), (x + 3.4, 6.35, 3.55), frame, noise=2)
        d.box((x - 0.4, 6.3, 2.95), (x, 8.3, 3.55), frame, noise=2).box((x + 3.2, 6.3, 2.95), (x + 3.6, 8.3, 3.55), frame, noise=2)
    d.box((7.9, 7.6, 2.95), (8.1, 8.4, 3.5), frame, noise=2)
    for x in (3.3, 12.2):
        d.box((x, 8, 3.2), (x + 0.5, 8.7, 10), frame, noise=2).box((x, 6.9, 9.4), (x + 0.5, 8.1, 10.1), frame, noise=2)
    return d
shades("sunnies", plain("#2b2b44"), "#7a3fd1", "#ff7a4d")
shades("golden_sunnies", plain("#ffc933"), "#1784c7", "#37e0d0")

# ---- Heart glasses ----
d = hat("heart_glasses", detail=2)
heart = [".RR..RR.", "RPPRRRRR", "RPRRRRRR", "RRRRRRRR", ".RRRRRR.", "..RRRR..", "...RR..."]
for x in (3.75, 8.25):
    d.box((x, 5.6, 2.9), (x + 4, 9.1, 3.5), only(("north", "south"), pattern(heart, {"R": "#ff4d8d", "P": "#ffd6e6"}), lambda *a: None), noise=3)
    d.box((x + 0.5, 6.6, 3.0), (x + 3.5, 8.6, 3.4), "#d6266b", noise=3)
d.box((7.5, 7.7, 3.0), (8.5, 8.2, 3.4), "#ffd6e6")
for x in (3.3, 12.2):
    d.box((x, 7.8, 3.1), (x + 0.5, 8.4, 10), "#ffd6e6", noise=3)

# ---- Rainbow sheep: lies on your head; its wool goes through every colour ----
d = hat("rainbow_sheep", frames=24, frametime=3, smooth=True)
def wool(face, x, y, w, h, f):
    # Broad bands of colour that move over the wool, each in three flat tones.
    high, c, low = tones(hue(f / 24 + (x if face in ("west", "east", "up") else 0) // 3 * 0.09, 0.5, 1))
    return low if face == "down" or face != "up" and y == h - 1 else high if 1 <= x <= w // 3 and y in (1, 2) else c
skin = "#f2d8c0"
d.box((4.2, 12.6, 5), (11.8, 18.4, 14), wool).box((4.8, 18.4, 5.8), (11.2, 19, 13.2), wool).box((3.7, 13.4, 6), (4.2, 17.6, 13), wool).box((11.8, 13.4, 6), (12.3, 17.6, 13), wool)
d.box((5.2, 14.4, 1.4), (10.8, 19, 5.6), only(("north",), pattern(["......", "......", "KW..WK", "......", "..PP.."], {"K": "#2b2118", "W": "#ffffff", "P": "#f4a6a0"}, skin), plain(skin)), noise=3)
d.box((4.9, 17.4, 1.9), (11.1, 20, 6), wool).box((3.4, 16.4, 3.4), (5.2, 17.6, 4.8), skin).box((10.8, 16.4, 3.4), (12.6, 17.6, 4.8), skin)
for x, z in ((4.6, 3.2), (9.6, 3.2), (4, 11.6), (10.2, 11.6)):
    d.box((x, 12, z), (x + 1.8, 13.2, z + 3), only(("north",), plain("#4a3a2c"), plain(skin)))
d.box((7, 15.6, 14), (9, 17.6, 15.2), wool)

# ---- Crown ----
d = hat("crown", frames=16, frametime=2)
au = plain("#ffc21a")
def jewels(face, x, y, w, h, f):
    i = {"north": 0, "east": 1, "south": 2, "west": 3}.get(face)
    if i is not None and y == 1 and x % 4 == 2:
        k = (x // 4 + i) % 4
        return "#ffffff" if f == k * 4 else ("#ff4d5e", "#3a9bff", "#3fd07a", "#b86bff")[k]
    return au(face, x, y, w, h, f)
for a, b in (((3.2, 11, 3.2), (12.8, 14, 4)), ((3.2, 11, 12), (12.8, 14, 12.8)), ((3.2, 11, 4), (4, 14, 12)), ((12, 11, 4), (12.8, 14, 12))):
    d.box(a, b, jewels, noise=4)
for x in (3.2, 7.3, 11.4):
    for z in (3.2, 7.3, 11.4):
        if (x, z) != (7.3, 7.3):
            corner = x != 7.3 and z != 7.3
            d.box((x, 14, z), (x + 1.4, 15.6 if corner else 17, z + 1.4), au, noise=4)
            d.box((x + 0.2, 15.6 if corner else 17, z + 0.2), (x + 1.2, 16.6 if corner else 18, z + 1.2), "#ffffff" if corner else "#e5383b", noise=2)
d.box((4.2, 12, 4.2), (11.8, 13.4, 11.8), plain("#8b1e3f"))

# ---- Wizard: stars that twinkle ----
d = hat("wizard", frames=4, frametime=8)
WIZ = plain("#6a3fd6")
def night(seed):
    def paint(face, x, y, w, h, f):
        k = (x * 7 + y * 13 + seed * 5 + len(face) * 3) % 29
        if k == 0:
            return ("#fff3b0", "#ffd60a", "#c9a400", "#ffd60a")[(f + x + y) % 4]
        return WIZ(face, x, y, w, h, f)
    return paint
d.box((0.5, 11.6, 0.5), (15.5, 12.4, 15.5), night(1)).box((3.3, 12.4, 3.3), (12.7, 14, 12.7), lambda face, x, y, w, h, f: "#ffd60a" if face == "north" and w // 2 - 1 <= x <= w // 2 else "#8f5bff")
d.box((4, 14, 4), (12, 17, 12), night(2)).box((5, 17, 5), (11, 20, 11.2), night(3)).box((6, 20, 6.4), (10, 22.6, 10.8), night(4)).box((7, 22, 8), (9.2, 24, 12), night(5)).box((7.4, 21.4, 11.4), (8.8, 23, 13.8), night(6))
d.box((7.3, 19.6, 12.4), (8.9, 21.4, 14), "#ffd60a", glow=12, noise=2)

# ---- Chef ----
d = hat("chef")
white = lambda face, x, y, w, h, f: "#d9dee4" if face not in ("up", "down") and x % 3 == 2 else "#ffffff"
d.box((3.5, 11, 3.5), (12.5, 15, 12.5), white, noise=2).box((2.4, 15, 2.4), (13.6, 19, 13.6), plain("#ffffff", "#dfe4ea"), noise=3).box((3.6, 19, 3.6), (12.4, 20.4, 12.4), plain("#ffffff", "#dfe4ea"), noise=3)
d.box((1.8, 16, 4), (2.4, 18.4, 9), "#f4f6f8").box((13.6, 15.8, 6), (14.2, 18, 12), "#f4f6f8").box((5, 16, 1.8), (11, 18.2, 2.4), "#f4f6f8")

# ---- Pirate ----
d = hat("pirate")
felt = plain("#3b3350")
def edge(face, x, y, w, h, f):
    return "#ffc933" if y == 0 and face not in ("up", "down") else felt(face, x, y, w, h, f)
d.box((3.4, 11.4, 3.4), (12.6, 15.4, 12.6), felt).box((2, 11.2, 2), (14, 12, 14), felt)
d.box((1, 11.6, 1.4), (15, 16.6, 2.4), edge).box((3.6, 16.6, 1.4), (12.4, 18, 2.4), edge)
d.box((1.2, 11.6, 2.4), (2.2, 15.6, 13), edge).box((13.8, 11.6, 2.4), (14.8, 15.6, 13), edge).box((2.2, 11.6, 13), (13.8, 15.6, 14), edge)
skull = [".WWWWW.", "WWWWWWW", "WKKWKKW", "WWWKWWW", ".WKWKW."]
d.box((4.5, 12.4, 1.1), (11.5, 17.4, 1.5), only(("north",), pattern(skull, {"W": "#f1ede4", "K": "#1b171f"}), lambda *a: None), noise=3)
d.box((11.8, 16, 2.6), (12.4, 20.5, 5.6), pattern(["..R", ".RR", "RRR", "RRD", "RD."], {"R": "#e5383b", "D": "#9d1b1e"}), noise=6)

# ---- Headphones: the lights go round ----
d = hat("headphones", frames=12, frametime=2)
dark = plain("#3a3f5e")
d.box((3, 12.6, 7), (13, 13.6, 9), dark).box((2.4, 10.4, 7.1), (3.4, 13, 8.9), dark).box((12.6, 10.4, 7.1), (13.6, 13, 8.9), dark)
d.box((4.5, 12.2, 7.2), (11.5, 12.6, 8.8), "#ff6ad5")
ring = lambda face, x, y, w, h, f: hue(f / 12 + (x + y) / 12, 0.75, 1)
for side in (0, 1):
    X = lambda a, b: (a, b) if not side else (16 - b, 16 - a)
    for lo, hi, y1, y2, z1, z2, p, g in ((2.6, 3.9, 5.6, 10.4, 5.6, 10.4, dark, 0), (1.9, 2.6, 6, 10, 6, 10, ring, 15), (1.5, 1.9, 6.8, 9.2, 6.8, 9.2, dark, 0)):
        a, b = X(lo, hi)
        d.box((a, y1, z1), (b, y2, z2), p, glow=g, noise=2)
d.box((2.7, 5.8, 3), (3.3, 6.4, 6), dark).box((2.7, 5.4, 1.8), (4.6, 6.4, 3), "#ff6ad5")

# ---- Cat ears ----
d = hat("cat_ears")
fur = plain("#4a4466")
d.box((3.5, 12, 7.2), (12.5, 12.7, 8.4), "#ff8fc7")
for x in (3.2, 9.4):
    d.box((x, 12.2, 7), (x + 3.4, 14, 8.6), fur).box((x + 0.5, 14, 7.1), (x + 2.9, 15.4, 8.5), fur).box((x + 1.1, 15.4, 7.2), (x + 2.3, 16.5, 8.4), fur)
    d.box((x + 0.9, 12.7, 6.8), (x + 2.5, 14.6, 7.05), "#ff8fc7")

# ---- Rubber duck in its ring ----
d = hat("rubber_duck", frames=6, frametime=5)
yellow = plain("#ffd60a", "#e0a800")
stripe = lambda face, x, y, w, h, f: "#ffffff" if (x // 2) % 2 else "#ff5d73"
for a, b in (((3, 12, 3), (13, 14, 5)), ((3, 12, 11), (13, 14, 13)), ((3, 12, 5), (5, 14, 11)), ((11, 12, 5), (13, 14, 11))):
    d.box(a, b, stripe, noise=3)
d.box((5, 12.2, 5), (11, 13, 11), lambda face, x, y, w, h, f: "#8cecff" if (x + y * 2 + f) % 6 < 2 else "#3cc4f5", noise=3)
d.box((5.4, 12.8, 5.2), (10.6, 16, 11.4), yellow).box((6.6, 15, 11), (9.4, 17, 12.6), yellow)
d.box((5.8, 15.6, 4.2), (10.2, 19.6, 8.4), only(("north",), pattern(["....", "K..K", "....", "...."], {"K": "#3a2450"}, "#ffd60a"), yellow), noise=3)
d.box((6.6, 16.2, 2.6), (9.4, 17.3, 4.3), plain("#ff8a1f", "#d96a00")).box((4.8, 13.4, 6.6), (5.4, 15.4, 10.4), "#f2c200").box((10.6, 13.4, 6.6), (11.2, 15.4, 10.4), "#f2c200")

# ---- Pancakes with syrup ----
d = hat("pancakes")
for i, (x, z) in enumerate(((3, 3), (3.5, 2.7), (2.8, 3.3), (3.3, 3))):
    y = 12 + i * 1.5
    d.box((x, y, z), (x + 10, y + 1.3, z + 10), lambda face, px, py, w, h, f: "#f2a94e" if face in ("up", "down") and 0 < px < w - 1 and 0 < py < h - 1 else "#ffe0a0" if face not in ("up", "down") else "#d67f3a", noise=5)
syrup = plain("#a04a1e")
d.box((4.6, 17.8, 4.2), (11.8, 18.2, 11.4), syrup, noise=3)
for a, b in (((5, 15, 2.5), (6.4, 18, 3.1)), ((8.4, 13.6, 2.4), (10, 18, 3.1)), ((12.9, 14.4, 6), (13.5, 18, 7.6)), ((2.5, 15.6, 8), (3.3, 18, 9.4)), ((7, 14.8, 12.9), (8.6, 18, 13.6))):
    d.box(a, b, syrup, noise=3)
d.box((6.4, 18.2, 6.2), (9.6, 19.8, 9.4), plain("#ffe97a", "#f2cf3c"), rot=("y", 22.5, (8, 19, 8)))
d.box((10, 18.2, 5), (11.4, 19.4, 6.4), "#e5383b").box((4.9, 18.2, 9.4), (6.2, 19.2, 10.7), "#4361ee")

# ---- UFO: the lights run round, over a beam ----
d = hat("ufo", frames=8, frametime=3)
metal = plain("#b8c4e0")
d.box((1, 17, 3), (15, 18.6, 13), metal).box((3, 17, 1), (13, 18.6, 3), metal).box((3, 17, 13), (13, 18.6, 15), metal).box((4, 18.6, 4), (12, 19.6, 12), metal).box((5, 16.2, 5), (11, 17, 11), "#6d788a")
def lamp(i):
    return lambda face, x, y, w, h, f: hue(((f - i) % 8) / 8, 0.8, 1) if (f - i) % 4 == 0 else "#2c3340"
for i, (x, z) in enumerate(((7.2, 0.6), (13, 2.6), (14.6, 7.2), (13, 11.8), (7.2, 13.8), (1.4, 11.8), (-0.2, 7.2), (1.4, 2.6))):
    d.box((x, 17.3, z), (x + 1.6, 18.3, z + 1.6), lamp(i), glow=15, noise=0)
d.box((5.4, 19.6, 5.4), (10.6, 23, 10.6), lambda face, x, y, w, h, f: (200, 255, 255, 150) if (x - y) % 5 == 1 else (120, 230, 255, 95), noise=0)
d.box((6.9, 19.6, 6.9), (9.1, 21.8, 9.1), only(("north",), pattern(["...", "K.K", "..."], {"K": "#111111"}, "#6ee75a"), plain("#6ee75a")), noise=3)
d.box((5, 12.1, 5), (11, 16.2, 11), lambda face, x, y, w, h, f: None if face in ("up", "down") else (150, 255, 170, 40 + 12 * ((y + f) % 4)), glow=15, noise=0)

# ---- Traffic cone ----
d = hat("traffic_cone")
orange, stripe2 = plain("#ff6a13", "#d14e00"), plain("#f5f5f5", "#d5d5d5")
d.box((2.4, 12, 2.4), (13.6, 13.2, 13.6), orange)
for i, (y, r, p) in enumerate(((13.2, 4, orange), (15.2, 3.4, stripe2), (17.2, 2.8, orange), (19.2, 2.2, stripe2), (21.2, 1.5, orange))):
    d.box((8 - r, y, 8 - r), (8 + r, y + 2, 8 + r), p)

# ---- Cactus in a pot ----
d = hat("cactus")
leaf = plain("#3cb85c")
green = lambda face, x, y, w, h, f: "#fff6c9" if face != "down" and x == w // 2 and y % 3 == 1 else leaf(face, x, y, w, h, f)
d.box((5, 12, 5), (11, 15, 11), plain("#c8643c", "#96452a")).box((4.5, 15, 4.5), (11.5, 16.4, 11.5), plain("#d9774b", "#b35a35")).box((5.2, 16.2, 5.2), (10.8, 16.5, 10.8), "#5b3a1e")
d.box((6.2, 16.4, 6.2), (9.8, 23, 9.8), green).box((3.4, 19, 7), (6.2, 20.8, 9), green).box((3.4, 20.8, 7), (5.2, 23, 9), green).box((9.8, 18, 7), (12.4, 19.8, 9), green).box((10.6, 19.8, 7), (12.4, 21.6, 9), green)
d.box((7, 23, 7), (9, 24, 9), "#ff4d8d").box((6.4, 23, 7.4), (9.6, 23.5, 8.6), "#ff8fb8").box((7.4, 23, 6.4), (8.6, 23.5, 9.6), "#ff8fb8")
d.box((6.9, 18.6, 6), (7.5, 19.4, 6.25), "#111111", noise=0).box((8.5, 18.6, 6), (9.1, 19.4, 6.25), "#111111", noise=0).box((7.5, 17.9, 6), (8.5, 18.3, 6.25), "#111111", noise=0)

# ---- Storm cloud: rain, and lightning now and then ----
d = hat("storm_cloud", frames=16, frametime=2)
puff, lit = plain("#7c8bb5"), plain("#dfe6ff")
grey = lambda face, x, y, w, h, f: (lit if f in (10, 12) else puff)(face, x, y, w, h, f)
d.box((2, 18, 3.4), (14, 21, 12.6), grey).box((4, 21, 4.4), (10, 23, 11), grey).box((9, 21, 5.6), (12.8, 22.2, 11.6), grey).box((0.8, 18.6, 5), (2, 20.4, 11), grey).box((14, 18.6, 5.4), (15.2, 20.2, 10.6), grey)
def rain(s):
    return lambda face, x, y, w, h, f: (110, 190, 255, 210) if face not in ("up", "down") and (y - f // 2 + s) % 5 < 2 else None
for i, (x, z) in enumerate(((3.4, 5), (6, 9.6), (9.4, 4.6), (12, 8), (4.6, 11), (10.6, 11), (7.6, 6.6))):
    d.box((x, 12.6, z), (x + 0.5, 18, z + 0.5), rain(i * 2), noise=0)
bolt = ["..YY", ".YY.", "YYYY", "..YY", ".YY.", ".Y.."]
d.box((9.6, 12.4, 3.6), (13, 18, 3.7), lambda face, x, y, w, h, f: pattern(bolt, {"Y": "#fff27a"})(face, x, y, w, h, f) if f in (10, 11, 12) and face in ("north", "south") else None, glow=15, noise=0)

# ---- Birthday cake: the candles flicker ----
d = hat("birthday_cake", frames=4, frametime=3)
def cream(face, x, y, w, h, f):
    if face in ("up", "down"):
        return ("#ff5d73", "#3a9bff", "#ffd23a", "#3fd07a")[(x + y) % 4] if x % 4 == 1 and y % 4 == 1 else "#fff6f9"
    return "#fff6f9" if y == 0 or y == 1 and x % 3 else "#ff9ac1"
d.box((3, 12, 3), (13, 15.6, 13), cream, noise=3).box((4.8, 15.6, 4.8), (11.2, 18.4, 11.2), cream, noise=3)
for i, (x, z) in enumerate(((5.6, 5.6), (9.6, 5.6), (7.6, 7.6), (5.6, 9.6), (9.6, 9.6))):
    d.box((x, 18.4, z), (x + 0.8, 21, z + 0.8), lambda face, px, y, w, h, f: "#ffffff" if y % 2 else ("#3a86ff"), noise=0)
    d.box((x - 0.1, 21.1, z - 0.1), (x + 0.9, 22.8, z + 0.9), (lambda i: lambda face, px, y, w, h, f: None if y == 0 and (f + i) % 3 == 0 else "#fff3b0" if y == 1 else "#ff9f1c")(i), glow=15, noise=0)

# ---- Halo ----
d = hat("halo", frames=4, frametime=6, smooth=True)
shine = lambda face, x, y, w, h, f: mix("#ffc81f", "#fff6c9", 0.12 + 0.2 * ((x + y + f) % 4))
for a, b in (((4.5, 16, 3), (11.5, 17, 4.5)), ((4.5, 16, 11.5), (11.5, 17, 13)), ((3, 16, 4.5), (4.5, 17, 11.5)), ((11.5, 16, 4.5), (13, 17, 11.5))):
    d.box(a, b, shine, glow=15, noise=0)

# ---- Devil horns ----
d = hat("devil_horns", frames=4, frametime=3)
horn = plain("#f0374f")
for side in (0, 1):
    m = lambda a, b: ((a[0], a[1], a[2]), (b[0], b[1], b[2])) if not side else ((16 - b[0], a[1], a[2]), (16 - a[0], b[1], b[2]))
    for a, b, p in (((3, 11, 5), (5.6, 13.4, 7.6), horn), ((1.8, 12.6, 5.2), (4.2, 15, 7.4), horn), ((1.2, 15, 5.5), (3, 17, 7.1), horn), ((1.7, 17, 5.8), (2.9, 18.6, 6.8), plain("#5a2048"))):
        d.box(*m(a, b), p)
    d.box(*m((1.5, 18.6, 5.5), (3.1, 21, 7.1)), lambda face, x, y, w, h, f: None if face in ("up", "down") or y == 0 and (x + f) % 2 else ("#ffe45c", "#ff9d2e", "#ff5a3c")[min(2, (y + (f + x) % 2))], glow=15)

# ---- Viking ----
d = hat("viking")
iron = plain("#b4bfd6")
d.box((3.3, 10.4, 3.3), (12.7, 13.4, 12.7), iron).box((4.3, 13.4, 4.3), (11.7, 15, 11.7), iron)
d.box((3, 9.6, 3), (13, 11, 13), lambda face, x, y, w, h, f: "#ffe28a" if x % 3 == 1 and y == 0 and face not in ("up", "down") else "#c98a3c")
d.box((7.2, 10.8, 2.8), (8.8, 15.4, 13.2), "#b87a2a").box((7.3, 6.6, 2.8), (8.7, 9.8, 3.5), "#b87a2a")
bone = plain("#fff0cf")
for side in (0, 1):
    m = lambda a, b: (a, b) if not side else ((16 - b[0], a[1], a[2]), (16 - a[0], b[1], b[2]))
    d.box(*m((1, 11, 6.6), (3.4, 13.6, 9.4)), bone).box(*m((-0.8, 11.6, 6.9), (1, 14.6, 9.1)), bone).box(*m((-1.6, 14.2, 7.2), (0.2, 17, 8.8)), bone).box(*m((-1.3, 17, 7.5), (-0.1, 18.8, 8.5)), "#8a7a58")

# ---- Toadstool ----
d = hat("toadstool")
red = plain("#f0414a")
cap = lambda face, x, y, w, h, f: "#fff6ea" if (x // 2 * 3 + y // 2 * 5) % 11 == 3 else red(face, x, y, w, h, f)
d.box((1.4, 12, 1.4), (14.6, 15.6, 14.6), only(("down",), plain("#f2dfc4", "#f2dfc4"), cap)).box((2.6, 15.6, 2.6), (13.4, 17.6, 13.4), cap).box((4.4, 17.6, 4.4), (11.6, 18.8, 11.6), cap)
d.box((3.5, 11, 3.5), (12.5, 12, 12.5), "#f2dfc4")

# ---- Frog ----
d = hat("frog", frames=40, frametime=2)
fg = plain("#6fd14b")
mouth = ["..........", "..........", "K........K", ".KKKKKKKK.", ".........."]
d.box((3, 12, 3.4), (13, 16.4, 12.6), only(("north",), pattern(mouth, {"K": "#2c5e1f"}, "#7bd058"), fg), noise=4).box((3.2, 11.6, 3.6), (12.8, 12, 12.4), "#e9f5c9")
for x in (3.2, 9.6):
    d.box((x, 16.4, 4), (x + 3.2, 19, 7.2), only(("north",), lambda face, x, y, w, h, f: pattern(["...", "WKW", "WKW"] if f not in (20, 21, 26, 27) else ["...", "...", "DDD"], {"W": "#ffffff", "K": "#2b2b44", "D": "#3f9a4a"}, "#6fd14b")(face, x, y, w, h, f), fg), noise=3)
d.box((1.6, 12, 4.6), (3.4, 13.4, 7), fg).box((12.6, 12, 4.6), (14.4, 13.4, 7), fg).box((1.4, 12, 9), (3, 14.6, 13), fg).box((13, 12, 9), (14.6, 14.6, 13), fg)
d.box((6.6, 16.4, 8.4), (9.4, 17, 11.2), plain("#ffd60a")).box((7.2, 17, 9), (8.8, 17.8, 10.6), "#ffef9f")

# ---- Goldfish bowl: round your whole head, with a fish that swims ----
d = hat("fish_bowl", frames=16, frametime=3)
def glass(face, x, y, w, h, f):
    if face not in ("up", "down") and y < 2:
        return (225, 245, 255, 120) if x in (1, 2) else None
    if x in (1, 2) and y < h - 2 and face not in ("up", "down"):
        return (240, 250, 255, 130)
    return (90, 190, 255, 70) if (y + (x + f // 2) % 6 // 3) > 2 or face in ("up", "down") else (235, 250, 255, 110)
d.box((1.6, 2.4, 1.6), (14.4, 14.4, 14.4), glass, noise=0).box((3, 14.4, 3), (13, 15.2, 13), lambda face, x, y, w, h, f: None if face in ("up", "down") else (235, 248, 255, 170), noise=0)
d.box((2, 2.4, 2), (14, 3.4, 14), lambda face, x, y, w, h, f: "#ffe0a0" if face == "up" else "#e8b870")
fish = ["T..OO.", "TTOOKO", "T..OO."]
for n in range(8):
    x = 2.4 + n * 0.75
    d.box((x, 11 + 0.4 * math.sin(n), 2.4), (x + 5, 13.4 + 0.4 * math.sin(n), 2.6), (lambda n: lambda face, px, y, w, h, f: None if face not in ("north", "south") or (f if f < 8 else 15 - f) != n else pattern(fish, {"O": "#ff7a1a", "T": "#ffb35c", "K": "#111111"})("north", px if (f >= 8) == (face == "north") else w - 1 - px, y, w, h, f))(n), noise=0, detail=1.2)
d.box((11.4, 3.4, 10.6), (12, 9, 11.2), "#38b000").box((12.2, 3.4, 9.6), (12.8, 7, 10.2), "#2f9e44").box((3, 3.4, 12), (3.6, 8, 12.6), "#38b000")

# ---- Cowboy ----
d = hat("cowboy")
hide = plain("#b8763c")
d.box((-0.6, 11.8, 2), (16.6, 12.6, 14), hide).box((-1.4, 12.4, 2.6), (-0.4, 14.4, 13.4), hide).box((16.4, 12.4, 2.6), (17.4, 14.4, 13.4), hide)
d.box((3.5, 12.6, 3.3), (12.5, 14, 12.7), lambda face, x, y, w, h, f: "#ffd60a" if face == "north" and abs(x - w / 2 + 0.5) < 1 else "#3b2412")
d.box((3.8, 14, 3.6), (7.2, 17.6, 12.4), hide).box((8.8, 14, 3.6), (12.2, 17.6, 12.4), hide).box((7.2, 14, 4), (8.8, 16.4, 12), hide)
