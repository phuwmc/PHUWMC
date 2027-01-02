"""The tools the hats and pets are drawn with: boxes, each face painted pixel by pixel, packed into one texture per design.

One unit is one pixel of a player's skin. A hat is drawn around the head, which is the box from 4 to 12 each way; north (low z) is
the face. A pet stands on y = 0 with its nose to the north."""
import colorsys, json, math, random
import numpy as np
from PIL import Image

FACES = ("north", "south", "west", "east", "up", "down")


def rgb(c):
    if isinstance(c, str):
        c = c.lstrip("#")
        return tuple(int(c[i:i + 2], 16) for i in range(0, len(c), 2))
    return tuple(c)


def mix(a, b, t):
    a, b = rgb(a), rgb(b)
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))


def hue(h, s=0.7, v=1.0):
    return tuple(round(x * 255) for x in colorsys.hsv_to_rgb(h % 1, s, v))


def _toward(h, target, degrees):
    return (h + max(-degrees, min(degrees, (target - h + 540) % 360 - 180))) % 360


def tones(c):
    """Three tones of one material, as in a cartoon: light, itself, and a shadow that is another colour and not just darker."""
    c = rgb(c)[:3]
    h, s, v = colorsys.rgb_to_hsv(*(x / 255 for x in c))
    h *= 360
    if s < 0.12:
        low, high = (222, min(1, s + 0.15), v * 0.86), (h, s * 0.5, min(1, v + 0.10))
    else:
        low, high = (_toward(h, 265, 14), min(1, s * 1.1 + 0.05), v * 0.78), (_toward(h, 50, 10), s * 0.78, min(1, v * 1.1 + 0.10))
    return tuple(tuple(round(x * 255) for x in colorsys.hsv_to_rgb(a / 360, b, d)) for a, b, d in (high, (h, s, v), low))


def plain(c, dark=None):
    """A flat colour with a shadow line where the shape ends, and one solid block of light near the top. No grain anywhere."""
    high, c, low = tones(c)
    low = rgb(dark) if dark else low

    def paint(face, x, y, w, h, f):
        if face == "down":
            return low
        if face == "up":
            return high if w > 3 and h > 3 and 1 <= x <= max(1, w // 3) and 1 <= y <= max(1, h // 4) else c
        if h > 2 and y == h - 1:
            return low
        if h > 4 and w > 3 and 1 <= x <= max(1, w // 3) and 1 <= y <= (2 if h > 7 else 1):
            return high
        return high if h in (3, 4) and y == 0 else c
    return paint


def only(faces, a, b):
    return lambda face, x, y, w, h, f: (a if face in faces else b)(face, x, y, w, h, f)


class Design:
    def __init__(self, name, frames=1, frametime=2, smooth=False, detail=1):
        self.name, self.frames, self.frametime, self.smooth, self.detail = name, frames, frametime, smooth, detail
        self.boxes, self.bones = [], {}

    def box(self, a, b, paint, rot=None, glow=0, noise=0, faces=FACES, bone=None, detail=None):
        """rot: (axis, angle, origin), the angle one of 22.5 or 45 either way, as the game wants it."""
        if isinstance(paint, (str, tuple)):
            paint = plain(paint)
        self.boxes.append(dict(a=a, b=b, paint=paint, rot=rot, glow=glow, noise=0, faces=faces, bone=bone, detail=detail or self.detail))
        return self

    def bone(self, name, pivot, parent=None, rot=(0, 0, 0)):
        self.bones[name] = dict(pivot=list(pivot), parent=parent, rot=list(rot))
        return self

    def bake(self):
        """Paints every face and gives each its place in the texture."""
        rnd = random.Random(self.name)
        cells = []
        for i, b in enumerate(self.boxes):
            dx, dy, dz = (b["b"][k] - b["a"][k] for k in range(3))
            b["uv"] = {}
            for face in b["faces"]:
                fw, fh = {"north": (dx, dy), "south": (dx, dy), "west": (dz, dy), "east": (dz, dy), "up": (dx, dz), "down": (dx, dz)}[face]
                w, h = max(1, math.ceil(fw * b["detail"] - 0.01)), max(1, math.ceil(fh * b["detail"] - 0.01))
                grain = [[0 for _ in range(w)] for _ in range(h)]
                art = np.zeros((self.frames, h, w, 4), np.uint8)
                for f in range(self.frames):
                    for y in range(h):
                        for x in range(w):
                            c = b["paint"](face, x, y, w, h, f)
                            if c is None:
                                continue
                            c = rgb(c)
                            art[f, y, x] = [max(0, min(255, v + grain[y][x])) for v in c[:3]] + [c[3] if len(c) > 3 else 255]
                if art[..., 3].any():
                    cells.append((h, w, i, face, art))
        cells.sort(key=lambda c: (-c[0], -c[1]))
        size = 16
        while True:
            at, x, y, row, fits = {}, 0, 0, 0, True
            for h, w, i, face, art in cells:
                if x + w > size:
                    x, y, row = 0, y + row, 0
                if y + h > size or w > size:
                    fits = False
                    break
                at[i, face] = (x, y)
                x, row = x + w, max(row, h)
            if fits:
                break
            size *= 2
        sheet = np.zeros((self.frames, size, size, 4), np.uint8)
        for h, w, i, face, art in cells:
            x, y = at[i, face]
            sheet[:, y:y + h, x:x + w] = art
            k = 16 / size
            self.boxes[i]["uv"][face] = [round(v * k, 4) for v in (x + 0.02, y + 0.02, x + w - 0.02, y + h - 0.02)]  # a hair inside, so nothing of the next one shows
        self.size = size
        self.sheet = Image.fromarray(sheet.reshape(self.frames * size, size, 4), "RGBA")

    def meta(self):
        if self.frames == 1:
            return None
        return {"animation": {"frametime": self.frametime, "interpolate": self.smooth, "width": self.size, "height": self.size}}

    def elements(self, boxes, shift=(0, 0, 0)):
        out = []
        for b in boxes:
            if not b["uv"]:
                continue
            e = {"from": [round(b["a"][k] + shift[k], 4) for k in range(3)], "to": [round(b["b"][k] + shift[k], 4) for k in range(3)]}
            assert all(-16 <= v <= 32 for v in e["from"] + e["to"]), (self.name, e)
            if b["rot"]:
                axis, angle, origin = b["rot"]
                assert angle in (-45, -22.5, 22.5, 45), (self.name, angle)
                e["rotation"] = {"origin": [round(origin[k] + shift[k], 4) for k in range(3)], "axis": axis, "angle": angle}
            if b["glow"]:
                e["light_emission"], e["shade"] = b["glow"], False
            e["faces"] = {f: {"uv": uv, "texture": "#0"} for f, uv in b["uv"].items()}
            out.append(e)
        return out


def turn(v, rx, ry):
    """As the game turns an item in a menu: first about y, then about x."""
    x, y, z = v
    a, b = math.radians(ry), math.radians(rx)
    x, z = x * math.cos(a) + z * math.sin(a), -x * math.sin(a) + z * math.cos(a)
    y, z = y * math.cos(b) - z * math.sin(b), y * math.sin(b) + z * math.cos(b)
    return x, y, z


def in_menu(elements, rx=24, ry=215):
    """How it is shown as an item in a menu: seen from the front and a little above, as big as fits."""
    low, high = ([f(f(e["from"][k], e["to"][k]) for e in elements) for k in range(3)] for f in (min, max))
    corners = [turn([(low, high)[i >> k & 1][k] - 8 for k in range(3)], rx, ry) for i in range(8)]
    spans = [(min(c[k] for c in corners), max(c[k] for c in corners)) for k in (0, 1)]
    scale = min(4, 15.5 / max(s[1] - s[0] for s in spans))
    return {"rotation": [rx, ry, 0], "translation": [round(-(s[0] + s[1]) / 2 * scale, 3) for s in spans] + [0], "scale": [round(scale, 4)] * 3}
