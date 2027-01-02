"""The files of the hats and pets for the resource pack (build.py asks for them), and pets.json for the plugin.
usage: python3 pack/cosmetics/make.py     writes src/main/resources/models/pets.json"""
import io, json, os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import hats, pets
from kit import in_menu


def png(image):
    to = io.BytesIO()
    image.save(to, "PNG", optimize=True)
    return to.getvalue()


def js(o):
    return json.dumps(o, separators=(",", ":"), sort_keys=True).encode()


def item(name):
    return js({"model": {"type": "minecraft:model", "model": f"nano:{name}"}})


def doll():
    """The skin of the wardrobe's wooden doll: bare wood, darker where a part ends."""
    from PIL import Image
    from kit import tones
    high, wood, low = tones("#e0ab6b")
    skin = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    for u, v, w, h, d in ((0, 0, 8, 8, 8), (16, 16, 8, 12, 4), (40, 16, 4, 12, 4), (32, 48, 4, 12, 4), (0, 16, 4, 12, 4), (16, 48, 4, 12, 4)):
        for x0, y0, fw, fh, side in ((u + d, v, w, d, 0), (u + d + w, v, w, d, 0), (u, v + d, d, h, 1), (u + d, v + d, w, h, 1), (u + d + w, v + d, d, h, 1), (u + 2 * d + w, v + d, w, h, 1)):
            for y in range(fh):
                for x in range(fw):
                    joint = side and h == 12 and w == 4 and y == 5
                    c = low if side and y == fh - 1 or joint else high if side and y in (1, 2) and 1 <= x <= fw // 3 else wood
                    skin.putpixel((x0 + x, y0 + y), c + (255,))
    for x in range(2, 6):
        skin.putpixel((8 + x, 12), low + (255,))  # a hint of a face
    return skin


def make():
    """path in the pack -> bytes, and what the plugin has to know of the pets."""
    files, rigs = {"assets/nano/textures/entity/doll.png": png(doll())}, {}
    for d in hats.ALL:
        d.bake()
        elements = d.elements(d.boxes)
        files[f"assets/nano/items/hat/{d.name}.json"] = item(f"hat/{d.name}")
        files[f"assets/nano/models/hat/{d.name}.json"] = js({"textures": {"0": f"nano:item/hat/{d.name}", "particle": f"nano:item/hat/{d.name}"}, "gui_light": "side",
                # On a head the game draws an item at 0.625: this makes one unit one pixel of the skin again.
                "display": {"head": {"scale": [1.6, 1.6, 1.6]}, "gui": in_menu(elements)}, "elements": elements})
        files[f"assets/nano/textures/item/hat/{d.name}.png"] = png(d.sheet)
        if d.meta():
            files[f"assets/nano/textures/item/hat/{d.name}.png.mcmeta"] = js(d.meta())
    for p in pets.all_pets():
        n = p["name"]
        texture = {"0": f"nano:item/pet/{n}", "particle": f"nano:item/pet/{n}"}
        files[f"assets/nano/textures/item/pet/{n}.png"] = png(p["art"])
        if p["meta"]:
            files[f"assets/nano/textures/item/pet/{n}.png.mcmeta"] = js(p["meta"])
        rig, whole = [], []
        for bone, b in p["bones"].items():
            elements = p["parts"][bone]
            whole += elements
            if elements:
                # Each part is its own item, with the point it turns about in the middle.
                files[f"assets/nano/items/pet/{n}/{bone}.json"] = item(f"pet/{n}/{bone}")
                files[f"assets/nano/models/pet/{n}/{bone}.json"] = js({"textures": texture, "elements": pets.moved(elements, [8 - v for v in b["pivot"]])})
            rig.append({"name": bone, "parent": b["parent"], "pivot": [round(b["pivot"][0] - 8, 3), b["pivot"][1], round(b["pivot"][2] - 8, 3)], "rotation": b["rot"], "drawn": bool(elements)})
        whole = pets.moved(whole, [0, 0, 0])
        files[f"assets/nano/items/pet/{n}.json"] = item(f"pet/{n}")
        files[f"assets/nano/models/pet/{n}.json"] = js({"textures": texture, "gui_light": "side", "display": {"gui": in_menu(whole)}, "elements": whole})
        rigs[n] = {"scale": p["scale"], "parts": rig}
    return files, rigs


if __name__ == "__main__":
    files, rigs = make()
    to = os.path.join(HERE, "../../src/main/resources/models/pets.json")
    open(to, "w").write(json.dumps(rigs, indent=1) + "\n")
    print(len(files), "files,", sum(map(len, files.values())), "bytes;", len(rigs), "pets in pets.json")
