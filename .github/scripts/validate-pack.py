#!/usr/bin/env python3
"""Checks a resource pack ZIP the way Minecraft reads it, independently of the plugin's Java checker.

Usage: validate-pack.py <pack.zip> [server_format e.g. 97.1]
Prints one line per problem and a summary; exits 1 if there are errors.
"""
import io
import json
import re
import struct
import sys
import zipfile


def png_size(data):
    if data[:8] != b"\x89PNG\r\n\x1a\n" or data[12:16] != b"IHDR":
        return None
    return struct.unpack(">II", data[16:24])


def main():
    path = sys.argv[1]
    server = None
    if len(sys.argv) > 2 and sys.argv[2]:
        parts = sys.argv[2].split(".")
        server = (int(parts[0]), int(parts[1]) if len(parts) > 1 else 0)
    errors, warnings = [], []
    z = zipfile.ZipFile(path)
    names = [n for n in z.namelist() if not n.endswith("/")]
    files = {n: z.read(n) for n in names}
    if len(set(names)) != len(names):
        warnings.append("duplicate entries in the zip")
    if "pack.mcmeta" not in files:
        errors.append("no pack.mcmeta at the top level")
        report(errors, warnings, {})
        return
    meta = json.loads(files["pack.mcmeta"])["pack"]
    if "description" not in meta:
        errors.append("pack.mcmeta has no description")

    def fmt(v, is_max):
        if isinstance(v, list):
            return (v[0], v[1] if len(v) > 1 else (10**9 if is_max else 0))
        return (v, 10**9 if is_max else 0)

    if "min_format" in meta:
        lo, hi = fmt(meta["min_format"], False), fmt(meta.get("max_format", meta["min_format"]), True)
    elif "pack_format" in meta:
        lo, hi = (meta["pack_format"], 0), (meta["pack_format"], 10**9)
    else:
        errors.append("pack.mcmeta has no format")
        lo = hi = None
    if server and lo and not (lo <= server <= hi):
        errors.append(f"pack formats {lo[0]}..{hi[0]} don't include the server's {server[0]}.{server[1]}")

    for n, data in files.items():
        if n.endswith(".json") or n.endswith(".mcmeta"):
            try:
                json.loads(data)
            except Exception as e:
                errors.append(f"{n}: invalid JSON ({e})")
        if n.startswith("assets/") and not re.fullmatch(r"[a-z0-9_.\-/]+", n[7:]):
            warnings.append(f"{n}: path Minecraft ignores")

    drawn = {}  # font -> {codepoint: file}
    for n, data in sorted(files.items()):
        m = re.fullmatch(r"assets/([^/]+)/font/(.+)\.json", n)
        if not m:
            continue
        font = f"{m.group(1)}:{m.group(2)}"
        cps = drawn.setdefault(font, {})
        for i, p in enumerate(json.loads(data)["providers"], 1):
            where = f"{n} provider {i}"
            if p.get("type") == "space":
                for ch in "".join(p.get("advances", {}).keys()):
                    cps.setdefault(ord(ch), "space")
                continue
            if p.get("type") != "bitmap":
                continue
            fid = p["file"] if ":" in p["file"] else "minecraft:" + p["file"]
            ns, rel = fid.split(":", 1)
            tex = f"assets/{ns}/textures/{rel}"
            h, a = p.get("height", 8), p.get("ascent")
            if a is None:
                errors.append(f"{where}: no ascent")
            elif a > h:
                errors.append(f"{where}: ascent {a} > height {h}")
            rows = p.get("chars") or []
            cols = {len(r) for r in rows}
            if not rows or len(cols) != 1:
                errors.append(f"{where}: bad chars")
                continue
            if tex not in files:
                (warnings if ns == "minecraft" else errors).append(f"{where}: {tex} missing")
            else:
                size = png_size(files[tex])
                if size is None:
                    errors.append(f"{tex}: not a PNG")
                elif size[0] % cols.pop() or size[1] % len(rows):
                    errors.append(f"{tex}: {size[0]}x{size[1]} can't be split into the chars grid")
            for r in rows:
                for ch in r:
                    if ord(ch) in (0, 32):
                        continue
                    if ord(ch) in cps and cps[ord(ch)] != tex:
                        warnings.append(f"U+{ord(ch):04X} drawn twice in {font}")
                    cps.setdefault(ord(ch), tex)

    glyphs = {}
    if "phuwmc-glyphs.json" in files:
        man = json.loads(files["phuwmc-glyphs.json"])
        font = man.get("font", "phuwmc:ranks")
        for g in man.get("glyphs", []):
            f = g.get("font", font)
            for ch in g["char"]:
                if ord(ch) not in drawn.get(f, {}):
                    errors.append(f"glyph {g['name']}: U+{ord(ch):04X} not drawn by {f}")
            glyphs[g["name"]] = g["char"]
    report(errors, warnings, glyphs)


def report(errors, warnings, glyphs):
    for e in errors:
        print("ERROR", e)
    for w in warnings:
        print("WARNING", w)
    print(f"SUMMARY errors={len(errors)} warnings={len(warnings)} glyphs={len(glyphs)} names={','.join(sorted(glyphs))}")
    sys.exit(1 if errors else 0)


if __name__ == "__main__":
    main()
