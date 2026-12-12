"""Builds assets/fonts/PHUWMC-Minecraft-Extras(-Bold).ttf from shared/mc-extra-glyphs.js.

The Minecraft font recreation (assets/fonts/Minecraft.otf, SIL OFL) has no small capitals or most
superscript digits. This small font carries just those, with the same metrics (18 units per em,
one pixel = 2 units), and pages list it right after "Minecraft" so the browser takes the missing
characters from it. Bold works like Minecraft's: the glyph drawn again one pixel to the right.

Run from the studio folder:  python3 fonts/build-extras.py   (needs fontTools and node)
"""
import json, subprocess, pathlib
from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen

ROOT = pathlib.Path(__file__).resolve().parent.parent
glyphs = json.loads(subprocess.check_output(["node", "-e", "process.stdout.write(JSON.stringify(require('./shared/mc-extra-glyphs.js')))"], cwd=ROOT))
PX, LSB = 2, 1  # units per pixel, left bearing (as in Minecraft.otf)


def build(bold):
    names, cmap, outlines, metrics = [".notdef", "space"], {32: "space"}, {}, {}
    pen = TTGlyphPen(None); outlines[".notdef"] = pen.glyph(); metrics[".notdef"] = (10, 0)
    pen = TTGlyphPen(None); outlines["space"] = pen.glyph(); metrics["space"] = (8, 0)
    for ch, g in glyphs.items():
        rows, w = g["rows"], len(g["rows"][0])
        n = "uni%04X" % ord(ch)
        pen = TTGlyphPen(None)
        for i, row in enumerate(rows):
            y = (g["y"] + len(rows) - 1 - i) * PX
            cells = [c == "#" for c in row]
            if bold:  # Minecraft's bold: the same pixels again, one to the right
                cells = [a or b for a, b in zip(cells + [False], [False] + cells)]
            x = 0
            while x < len(cells):
                if not cells[x]:
                    x += 1; continue
                s = x
                while x < len(cells) and cells[x]: x += 1
                x0, x1 = LSB + s * PX, LSB + x * PX
                pen.moveTo((x0, y)); pen.lineTo((x0, y + PX)); pen.lineTo((x1, y + PX)); pen.lineTo((x1, y)); pen.closePath()
        names.append(n); cmap[ord(ch)] = n; outlines[n] = pen.glyph()
        metrics[n] = (LSB + (w + (1 if bold else 0)) * PX + PX + 1, LSB)
    fb = FontBuilder(18, isTTF=True)
    fb.setupGlyphOrder(names); fb.setupCharacterMap(cmap); fb.setupGlyf(outlines)
    fb.setupHorizontalMetrics(metrics); fb.setupHorizontalHeader(ascent=16, descent=-2)
    family = "PHUWMC Minecraft Extras"
    style = "Bold" if bold else "Regular"
    fb.setupNameTable({"familyName": family, "styleName": style,
                       "copyright": "Original pixel glyphs for PHUWMC Creator Studio. Not affiliated with Mojang."})
    fb.setupOS2(sTypoAscender=16, sTypoDescender=-2, usWinAscent=16, usWinDescent=2, usWeightClass=700 if bold else 400,
                fsSelection=0x20 if bold else 0x40)
    fb.setupPost()
    fb.font["head"].macStyle = 1 if bold else 0
    out = ROOT / "assets" / "fonts" / ("PHUWMC-Minecraft-Extras%s.ttf" % ("-Bold" if bold else ""))
    fb.save(str(out))
    print("wrote", out.relative_to(ROOT), len(glyphs), "glyphs")


build(False)
build(True)
