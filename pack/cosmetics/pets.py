"""The pets of /cosmetics: those drawn here, and the ones a friend of the owner made in Blockbench (friends/).

A pet is a few parts, each turning about its own point. What a part does when the pet walks comes from its name: leg..., arm...,
head, tail..., wing... (Pets.java)."""
import base64, io, json, os
from PIL import Image
from kit import Design, mix, only, plain
from hats import pattern

HERE = os.path.dirname(os.path.abspath(__file__))
OWN = []


def pet(name, size, **k):
    d = Design(name, **k)
    d.scale = size
    OWN.append(d)
    return d


# ---- Duckling ----
d = pet("duckling", 0.55)
d.bone("body", (8, 3, 8)).bone("head", (8, 8.4, 6), "body").bone("leg_a", (6.6, 3, 8.5)).bone("leg_b", (9.4, 3, 8.5)).bone("flap_a", (5, 7.4, 8), "body").bone("flap_b", (11, 7.4, 8), "body")
down = plain("#ffd94a", "#e5b31f")
d.box((5, 3, 4.6), (11, 8, 12), down, bone="body").box((6.4, 6, 12), (9.6, 8.6, 13.6), down, bone="body")
d.box((5.4, 8, 2.6), (10.6, 13, 7.6), only(("north",), pattern([".....", ".....", "K...K", "P...P", "....."], {"K": "#3a2450", "P": "#ffb37a"}, "#ffd94a"), down), bone="head")
d.box((6.4, 9, 0.6), (9.6, 10.4, 2.7), plain("#ff8a1f", "#d96a00"), bone="head").box((7.5, 13, 4.6), (8.5, 14.2, 5.4), "#fff0a8", bone="head")
d.box((4.3, 4.4, 6), (5, 7.4, 10.6), "#f2c632", bone="flap_a").box((11, 4.4, 6), (11.7, 7.4, 10.6), "#f2c632", bone="flap_b")
for n, x in (("leg_a", 6), ("leg_b", 8.8)):
    d.box((x + 0.3, 0.4, 8.2), (x + 0.9, 3, 8.8), "#ff8a1f", bone=n).box((x - 0.4, 0, 6.4), (x + 1.6, 0.5, 9), "#ff8a1f", bone=n)

# ---- Capybara, with a mandarin on its head ----
d = pet("capybara", 0.62)
d.bone("body", (8, 5, 8)).bone("head", (8, 10, 3), "body")
fur = plain("#c08552")
d.box((3.6, 4, 2), (12.4, 12, 16), fur, bone="body").box((7, 8.6, 16), (9, 10.4, 16.8), "#a0683f", bone="body")
d.box((4.6, 8.4, -4), (11.4, 14.6, 3), only(("west", "east"), lambda face, x, y, w, h, f: "#3a2450" if y in (2, 3) and x == (3 if face == "west" else w - 4) else fur(face, x, y, w, h, f), fur), bone="head")
d.box((4.9, 8, -5.6), (11.1, 12.4, -4), only(("north",), pattern([".......", ".K...K.", ".......", "..KKK.."], {"K": "#4a2740"}, "#8f5a3c"), plain("#8f5a3c")), bone="head")
d.box((4.4, 14.4, 1), (6, 16, 2.4), "#8f5a3c", bone="head").box((10, 14.4, 1), (11.6, 16, 2.4), "#8f5a3c", bone="head")
d.box((6.4, 14.6, -2.6), (9.6, 17.4, 0.6), plain("#ff8a1f", "#e06c00"), bone="head").box((7.6, 17.4, -1.6), (8.4, 18, -0.6), "#38761d", bone="head").box((8.4, 17.5, -1.4), (10, 17.8, -0.4), "#4fa33a", bone="head")
for n, x, z in (("leg_a", 4, 2.6), ("leg_b", 9.4, 2.6), ("leg_b2", 4, 12.4), ("leg_a2", 9.4, 12.4)):
    d.bone(n, (x + 1.3, 4.6, z + 1.3)).box((x, 0, z), (x + 2.6, 4.6, z + 2.6), plain("#a0683f"), bone=n)

# ---- Baby dragon ----
d = pet("dragon", 0.6)
d.bone("body", (8, 4, 8)).bone("head", (8, 11, 4), "body").bone("tail", (8, 6, 13), "body").bone("wing_a", (5, 10.6, 8), "body").bone("wing_b", (11, 10.6, 8), "body")
scale = plain("#24c2b0")
belly = "#ffe3a3"
d.box((4.6, 3, 4), (11.4, 11, 13), only(("down",), plain(belly), scale), bone="body").box((5.6, 3.4, 3.5), (10.4, 9.6, 4), lambda face, x, y, w, h, f: "#f0c26b" if y % 2 else belly, bone="body")
for z in (5, 8, 11):
    d.box((7.4, 11, z), (8.6, 12.4, z + 1.4), "#ff8a3d", bone="body")
d.box((4, 9.6, -2.6), (12, 17, 4.6), only(("north",), pattern(["........", "........", ".WK..KW.", ".WK..KW.", "........"], {"W": "#ffffff", "K": "#3a2450"}, "#24c2b0"), scale), bone="head")
d.box((5, 9.8, -5), (11, 13, -2.6), only(("north",), pattern([".K..K.", "......", "WKKKKW"], {"K": "#0b4642", "W": "#ffffff"}, "#4fdcc8"), plain("#4fdcc8")), bone="head")
for x in (4.4, 10):
    d.box((x, 17, 1.6), (x + 1.6, 19.6, 3.2), plain("#ffe3a3", "#d9a441"), bone="head")
d.box((6, 4, 13), (10, 7.4, 17), scale, bone="tail").box((6.8, 4.4, 17), (9.2, 6.6, 21), scale, bone="tail").box((6.4, 4.2, 21), (9.6, 7, 22.4), "#ff8a3d", bone="tail")
web = lambda face, x, y, w, h, f: "#1784a0" if x % 3 == 0 or y == 0 else "#ffa54d"
d.box((4.2, 9, 6.4), (4.7, 16, 14.6), web, bone="wing_a").box((11.3, 9, 6.4), (11.8, 16, 14.6), web, bone="wing_b")
for n, x, z in (("leg_a", 4.4, 4.4), ("leg_b", 9.2, 4.4), ("leg_b2", 4.4, 10), ("leg_a2", 9.2, 10)):
    d.bone(n, (x + 1.2, 4, z + 1.2)).box((x, 0, z), (x + 2.4, 4, z + 2.4), plain("#24c2b0", "#ffe3a3"), bone=n)

# ---- Robot: its face is a little screen, with a blink ----
d = pet("robot", 0.6, frames=24, frametime=3)
d.bone("body", (8, 4, 8)).bone("head", (8, 11, 8), "body").bone("arm_a", (3.6, 10, 8), "body").bone("arm_b", (12.4, 10, 8), "body").bone("leg_a", (6.2, 4, 8)).bone("leg_b", (9.8, 4, 8))
steel = plain("#f1f4fb")
d.box((4.4, 4, 5.4), (11.6, 10.6, 10.6), only(("north",), lambda face, x, y, w, h, f: ("#38b000" if f % 8 < 4 else "#1d5c00") if (x, y) == (1, 2) else "#ffaa00" if (x, y) == (3, 2) else "#e9ecef", steel), bone="body", noise=2)
def screen(face, x, y, w, h, f):
    if x in (0, w - 1) or y in (0, h - 1):
        return "#3a3f5e"
    eyes = ["........", ".CC..CC.", ".CC..CC.", "........", "..C..C..", "...CC..."] if f not in (20, 21) else ["........", "........", ".CC..CC.", "........", "..C..C..", "...CC..."]
    return "#4cf3ff" if y - 1 < len(eyes) and x - 1 < 8 and eyes[y - 1][x - 1] == "C" else "#1c2850"
d.box((3, 11, 3.6), (13, 19, 12), only(("north",), screen, steel), bone="head", noise=2)
d.box((7.5, 19, 7.4), (8.5, 21.4, 8.4), "#adb5bd", bone="head").box((7, 21.4, 6.9), (9, 23.2, 8.9), lambda face, x, y, w, h, f: "#ff5d73" if f % 12 < 6 else "#8b1e2f", glow=12, bone="head", noise=0)
d.box((2.2, 13.4, 6.4), (3, 16.4, 9.4), "#ffaa00", bone="head").box((13, 13.4, 6.4), (13.8, 16.4, 9.4), "#ffaa00", bone="head")
d.box((2.8, 5, 7), (4.4, 10.4, 9), steel, bone="arm_a", noise=2).box((11.6, 5, 7), (13.2, 10.4, 9), steel, bone="arm_b", noise=2)
d.box((5, 0, 6.4), (7.4, 4, 9.6), plain("#a9b4d0"), bone="leg_a").box((8.6, 0, 6.4), (11, 4, 9.6), plain("#a9b4d0"), bone="leg_b")


def from_blockbench(file, name, scale):
    """A friend's model: its parts as they are, each with its own faces. Blockbench puts the middle of the block at 0."""
    d = json.load(open(f"{HERE}/friends/{file}.bbmodel"))
    size = d["resolution"]["width"]
    art = Image.open(io.BytesIO(base64.b64decode(d["textures"][0]["source"].split(",")[1]))).convert("RGBA")
    by_id = {e["uuid"]: e for e in d["elements"]}
    bones, parts = {}, {}

    def walk(nodes, parent):
        for node in nodes:
            name = node["name"].replace("front_left", "a").replace("back_right", "a2").replace("front_right", "b").replace("back_left", "b2")
            bones[name] = dict(pivot=[node["origin"][0] + 8, node["origin"][1], node["origin"][2] + 8], parent=parent, rot=[v + 0.0 for v in node.get("rotation", [0, 0, 0])])
            parts[name] = []
            for child in node["children"]:
                if isinstance(child, str):
                    e = by_id[child]
                    faces = {f: {"uv": [round(v * 16 / size, 4) for v in face["uv"]], "texture": "#0"} for f, face in e["faces"].items()
                             if face.get("texture") is not None and len(set(face["uv"][::2])) > 1 and len(set(face["uv"][1::2])) > 1}
                    parts[name].append({"from": [e["from"][0] + 8, e["from"][1], e["from"][2] + 8], "to": [e["to"][0] + 8, e["to"][1], e["to"][2] + 8], "faces": faces})
            walk([c for c in node["children"] if not isinstance(c, str)], name)
    walk(d["outliner"], None)
    return dict(name=name, scale=scale, bones=bones, parts=parts, art=art, meta=None)


def moved(elements, by):
    out = []
    for e in elements:
        e = json.loads(json.dumps(e))
        e["from"], e["to"] = ([round(v + b, 4) for v, b in zip(e[k], by)] for k in ("from", "to"))
        if "rotation" in e:
            e["rotation"]["origin"] = [round(v + b, 4) for v, b in zip(e["rotation"]["origin"], by)]
        assert all(-16 <= v <= 32 for v in e["from"] + e["to"]), e
        out.append(e)
    return out


def all_pets():
    out = [from_blockbench("gaspy_pink", "gaspy_pink", 0.6), from_blockbench("gaspy_blue", "gaspy_blue", 0.6),
           from_blockbench("gaspy_white", "gaspy_white", 0.6), from_blockbench("mushroom_calf", "mushroom_calf", 0.5)]
    for d in OWN:
        d.bake()
        out.append(dict(name=d.name, scale=d.scale, bones=d.bones, parts={n: d.elements([b for b in d.boxes if b["bone"] == n]) for n in d.bones}, art=d.sheet, meta=d.meta()))
    return out
