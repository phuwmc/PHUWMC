#!/usr/bin/env node
/* PHUWMC Creator Studio - builds the PHUWMC Icons glyph set from its source art.

   node studio/glyph-art/build.js          writes every output
   node studio/glyph-art/build.js --check  exits 1 if an output is out of date (CI)

   Source art:   studio/glyph-art/icons.src.js    flat colour regions on a 14x14 grid (see README.md)
   Outputs:      studio/shared/glyph-icons.js     the icons as Glyph Library presets (16x16 rows + palette)
                 studio/assets/glyphs/icons/*.png Minecraft-ready textures, one per icon
                 studio/glyph-art/sheet.png       contact sheet of the whole set
                 studio/spec/glyph-registry.json  every library glyph: id, name, category, size
                 src/main/resources/pack-extras/icons/  the same PNGs + index.json, bundled in the plugin

   The shading and outline are computed here, so every icon gets the same treatment:
   light from the top left, a one-pixel bevel inside each colour group and a dark outline
   in the colour of the shape it surrounds. */
"use strict";
const fs = require("fs"), path = require("path"), zlib = require("zlib");
const ROOT = path.resolve(__dirname, "..", ".."), STUDIO = path.join(ROOT, "studio");
const CHECK = process.argv.includes("--check");

/* ---- The Studio's own ramps (shared/glyph-presets.js), so icons use the library's colours ---- */
global.window = {};
eval(fs.readFileSync(path.join(STUDIO, "shared", "pixel.js"), "utf8"));
eval(fs.readFileSync(path.join(STUDIO, "shared", "glyph-presets.js"), "utf8"));
const LIB = window.GLYPH_PRESETS, RAMPS = LIB.ramps;
const SRC = require("./icons.src.js");

const INK = [0x17, 0x18, 0x1f];
const FIXED = { w: "#ffffff", k: "#17181f", x: "#3a3f4b" };
const rgb = (hex) => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));
const hex = (c) => "#" + c.map((v) => Math.max(0, Math.min(255, Math.round(v))).toString(16).padStart(2, "0")).join("");
const mix = (a, b, t) => a.map((v, i) => v + (b[i] - v) * t);

/**
 * A region's colour: "<ramp>[-|+][@group]".
 *   gold    the ramp as it is      gold-   one tone darker      gold+   one tone lighter
 *   @b      shade it as part of region b (no bevel between the two: flat details, stripes)
 * Without @group every letter is its own group, so it gets its own bevel (a separate "plate").
 */
function rampOf(letter, spec) {
  const m = /^([a-z]+)([-+]?)(?:@([a-z]))?$/.exec(spec);
  if (!m || !RAMPS[m[1]]) throw new Error("unknown colour " + spec);
  const r = RAMPS[m[1]].map(rgb), deep = mix(r[3], INK, 0.45), bright = mix(r[0], [255, 255, 255], 0.6);
  const tones = m[2] === "-" ? [r[1], r[2], r[3], deep] : m[2] === "+" ? [bright, r[0], r[1], r[2]] : r;
  return { group: m[3] || letter, tones, outline: mix(r[3], INK, 0.62) };
}

/** Turns 14x14 flat art into a shaded, outlined 16x16 image: [[r,g,b,a]...] rows. */
function shade(icon) {
  const N = 14, art = icon.rows;
  if (art.length !== N) throw new Error(`${icon.id}: ${art.length} rows, expected ${N}`);
  art.forEach((r, i) => { if (r.length !== N) throw new Error(`${icon.id}: row ${i} is ${r.length} wide, expected ${N}`); });
  const regions = {};
  for (const [letter, spec] of Object.entries(icon.colors)) regions[letter] = rampOf(letter, spec);
  const at = (x, y) => (x < 0 || y < 0 || x >= N || y >= N ? "." : art[y][x]);
  const cell = (x, y) => {
    const ch = at(x, y);
    if (ch === ".") return null;
    if (FIXED[ch]) return { fixed: rgb(FIXED[ch]) };
    const lower = ch.toLowerCase(), r = regions[lower];
    if (!r) throw new Error(`${icon.id}: letter "${ch}" at ${x},${y} has no colour`);
    return { region: r, group: r.group, force: ch !== lower ? 0 : -1 };
  };
  const out = [];
  for (let y = 0; y < 16; y++) { out.push([]); for (let x = 0; x < 16; x++) out[y].push(null); }
  for (let y = 0; y < N; y++) for (let x = 0; x < N; x++) {
    const c = cell(x, y);
    if (!c) continue;
    if (c.fixed) { out[y + 1][x + 1] = c.fixed; continue; }
    let tone = 1;
    if (c.force >= 0) tone = c.force;
    else {
      // A fixed-colour detail (w, k, x) is drawn on top of a shape, so it never makes an edge.
      const diff = (dx, dy) => { const o = cell(x + dx, y + dy); return !o || (!o.fixed && o.group !== c.group); };
      const open = (dx, dy) => !cell(x + dx, y + dy);
      const lit = diff(0, -1) || diff(-1, 0), dark = diff(0, 1) || diff(1, 0);
      if (lit && !dark) tone = 0;
      else if (dark && !lit) tone = open(0, 1) && open(1, 0) ? 3 : 2;
      else if (lit && dark) tone = open(0, 1) && open(1, 0) ? 2 : 1;
    }
    out[y + 1][x + 1] = c.region.tones[tone];
  }
  // Outline: every empty pixel that touches the shape (4 directions), in the darkened colour of what it touches.
  const filled = out.map((r) => r.map((p) => !!p));
  const src = (x, y) => { const c = cell(x - 1, y - 1); return c ? (c.fixed ? INK : c.region.outline) : null; };
  for (let y = 0; y < 16; y++) for (let x = 0; x < 16; x++) {
    if (filled[y][x]) continue;
    const near = [[0, -1], [-1, 0], [1, 0], [0, 1]].map(([dx, dy]) => (x + dx >= 0 && y + dy >= 0 && x + dx < 16 && y + dy < 16 && filled[y + dy][x + dx] ? src(x + dx, y + dy) : null)).filter(Boolean);
    if (!near.length) continue;
    out[y][x] = near.reduce((a, b) => (a[0] + a[1] + a[2] <= b[0] + b[1] + b[2] ? a : b));
  }
  return out;
}

/** Finished 14x14 pixel art (P in icons.src.js): the colours as drawn, plus a one-colour outline -> 16x16. */
function plain(icon) {
  const N = 14, art = icon.rows;
  if (art.length !== N) throw new Error(`${icon.id}: ${art.length} rows, expected ${N}`);
  art.forEach((r, i) => { if (r.length !== N) throw new Error(`${icon.id}: row ${i} is ${r.length} wide, expected ${N}`); });
  const out = [];
  for (let y = 0; y < 16; y++) { out.push([]); for (let x = 0; x < 16; x++) out[y].push(null); }
  for (let y = 0; y < N; y++) for (let x = 0; x < N; x++) {
    const ch = art[y][x];
    if (ch === ".") continue;
    if (!/^#[0-9a-f]{6}$/.test(icon.palette[ch] || "")) throw new Error(`${icon.id}: letter "${ch}" at ${x},${y} has no colour`);
    out[y + 1][x + 1] = rgb(icon.palette[ch]);
  }
  const filled = out.map((r) => r.map((p) => !!p)), line = rgb(icon.outline);
  for (let y = 0; y < 16; y++) for (let x = 0; x < 16; x++) {
    if (filled[y][x]) continue;
    if ([[0, -1], [-1, 0], [1, 0], [0, 1]].some(([dx, dy]) => x + dx >= 0 && y + dy >= 0 && x + dx < 16 && y + dy < 16 && filled[y + dy][x + dx])) out[y][x] = line;
  }
  return out;
}

/** Image -> library preset rows + palette (one letter per colour). */
const LETTERS = "0123456789abcdefghijlmnopqrstuvyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
function toPreset(icon, img) {
  const pal = {}, byHex = new Map(), rows = [];
  for (const r of img) {
    let s = "";
    for (const p of r) {
      if (!p) { s += "."; continue; }
      const h = hex(p);
      if (!byHex.has(h)) { const l = LETTERS[byHex.size]; if (!l) throw new Error(icon.id + ": too many colours"); byHex.set(h, l); pal[l] = h; }
      s += byHex.get(h);
    }
    rows.push(s);
  }
  return { id: icon.id, name: icon.name, category: icon.category, sub: icon.sub, design: icon.id, tags: icon.tags, kind: "pixel", set: "icons", w: 16, h: 16, rows, palette: pal, height: 8, ascent: 7 };
}

/* ---- PNG (no dependencies) ---- */
const CRC = (() => { const t = new Uint32Array(256); for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; t[n] = c >>> 0; } return t; })();
const crc = (buf) => { let c = 0xffffffff; for (const b of buf) c = CRC[(c ^ b) & 255] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0; };
function png(w, h, pixel, level) {
  const raw = Buffer.alloc((w * 4 + 1) * h);
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
    const p = pixel(x, y), o = y * (w * 4 + 1) + 1 + x * 4;
    if (p) { raw[o] = Math.round(p[0]); raw[o + 1] = Math.round(p[1]); raw[o + 2] = Math.round(p[2]); raw[o + 3] = p[3] == null ? 255 : p[3]; }
  }
  const chunk = (type, data) => { const len = Buffer.alloc(4); len.writeUInt32BE(data.length); const body = Buffer.concat([Buffer.from(type), data]); const c = Buffer.alloc(4); c.writeUInt32BE(crc(body)); return Buffer.concat([len, body, c]); };
  const head = Buffer.alloc(13); head.writeUInt32BE(w, 0); head.writeUInt32BE(h, 4); head[8] = 8; head[9] = 6;
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk("IHDR", head), chunk("IDAT", zlib.deflateSync(raw, { level: level == null ? 0 : level })), chunk("IEND", Buffer.alloc(0))]);
}

/* ---- Build ---- */
const ids = new Set(LIB.pixel.filter((p) => p.set !== "icons").map((p) => p.id));
const presets = [], images = [];
for (const icon of SRC.icons) {
  if (!/^icon_[a-z0-9_]{1,27}$/.test(icon.id)) throw new Error("bad icon id " + icon.id);
  if (ids.has(icon.id)) throw new Error("duplicate glyph id " + icon.id);
  ids.add(icon.id);
  if (!SRC.categories.some((c) => c.id === icon.category && c.subs.includes(icon.sub))) throw new Error(`${icon.id}: unknown category ${icon.category} / ${icon.sub}`);
  const img = icon.pixels ? plain(icon) : shade(icon);
  images.push(img);
  presets.push(toPreset(icon, img));
}

const outputs = new Map();
const put = (rel, data) => outputs.set(rel, Buffer.isBuffer(data) ? data : Buffer.from(data, "utf8"));

put("studio/shared/glyph-icons.js", `/* PHUWMC Creator Studio - the PHUWMC Icons glyph set (generated: do not edit).
   Source art: studio/glyph-art/icons.src.js. Rebuild with: node studio/glyph-art/build.js
   Adds ${presets.length} detailed 16x16 icons to window.GLYPH_PRESETS (load after glyph-presets.js).
   They show 8 px tall in game, so one line of text holds them like the 8x8 glyphs, with twice the detail. */
(function () {
  "use strict";
  const G = window.GLYPH_PRESETS;
  if (!G || G.icons) return;
  const CATEGORIES = ${JSON.stringify(SRC.categories)};
  const ICONS = [
${presets.map((p) => "    " + JSON.stringify(p)).join(",\n")},
  ];
  const have = new Set(G.pixel.map((p) => p.id));
  for (const p of ICONS) { if (have.has(p.id)) throw new Error("Duplicate glyph id " + p.id); G.pixel.push(p); }
  // The icon categories come first: they are the set made for PHUWMC's menus and HUD.
  G.categories.unshift(...CATEGORIES);
  G.icons = ICONS.length;
})();
`);
presets.forEach((p, i) => put(`studio/assets/glyphs/icons/${p.id}.png`, png(16, 16, (x, y) => images[i][y][x])));
presets.forEach((p, i) => put(`src/main/resources/pack-extras/icons/${p.id}.png`, png(16, 16, (x, y) => images[i][y][x])));
put("src/main/resources/pack-extras/icons/index.json", JSON.stringify({ comment: "Generated by studio/glyph-art/build.js. The PHUWMC Icons the plugin adds to the pack when the pack has no glyph of that name.", height: 8, ascent: 7, icons: presets.map((p) => p.id) }, null, 1) + "\n");

/* ---- Interface textures for the plugin's menus and HUD (src/main/resources/pack-extras/ui/) ---- */
{
  const UI = "src/main/resources/pack-extras/ui/";
  const C = (h, a) => { const c = rgb(h); c.push(a == null ? 255 : a); return c; };
  const canvas = (w, h) => { const d = []; for (let y = 0; y < h; y++) d.push(new Array(w).fill(null)); return { w, h, d, set(x, y, c) { if (x >= 0 && y >= 0 && x < w && y < h) d[y][x] = c; }, rect(x, y, rw, rh, c) { for (let j = 0; j < rh; j++) for (let i = 0; i < rw; i++) this.set(x + i, y + j, c); } }; };
  const save = (name, cv) => put(UI + name, png(cv.w, cv.h, (x, y) => cv.d[y][x]));

  // Menu backgrounds: drawn over the whole chest screen through the menu's title (see MenuTheme in the plugin).
  // Same geometry as Minecraft's own container (176 wide, 17 px header, 18 px slots, 14 px gap, the player's
  // inventory), plus TAB pixels above the window for the title tab (Ui.MENU_TAB in the plugin: keep them equal).
  // A slate window with a raised title tab, one dark bay for the menu's icons (no slot outlines) and a plain
  // bay over the player's inventory: its colour is the one Minecraft writes "Inventory" in, so the label is not seen.
  const TAB = 10, TAB_W = 132;
  const OUT = C("#25272f"), PANEL = C("#5c5e69"), HI = C("#74767f"), SH = C("#4a4c55"), BAY = C("#2e3342"), BAYEDGE = C("#1a1c24"), LIP = C("#6d6f79"), LOWER = C("#404040"), TICK = C("#44464f");
  for (let rows = 1; rows <= 6; rows++) {
    const W = 176, H = 114 + rows * 18, cv = canvas(W, H + TAB);
    const plate = (x, y, w, h) => {
      cv.rect(x, y, w, h, OUT); cv.rect(x + 2, y + 2, w - 4, h - 4, PANEL);
      cv.rect(x + 2, y + 2, w - 4, 1, HI); cv.rect(x + 2, y + 2, 1, h - 4, HI);
      cv.rect(x + 2, y + h - 3, w - 4, 1, SH); cv.rect(x + w - 3, y + 2, 1, h - 4, SH);
      for (const [cx, cy] of [[x, y], [x + w - 1, y], [x, y + h - 1], [x + w - 1, y + h - 1]]) cv.d[cy][cx] = null;
    };
    plate(0, TAB, W, H);
    // Corner marks.
    for (const left of [true, false]) { const x = left ? 5 : W - 9; cv.rect(x, TAB + 5, 4, 1, TICK); cv.rect(left ? x : x + 3, TAB + 5, 1, 4, TICK); }
    // The icon bay: the menu's rows.
    const top = 17 + rows * 18;
    cv.rect(6, TAB + 16, 164, rows * 18 + 2, BAYEDGE); cv.rect(7, TAB + 17, 162, rows * 18, BAY); cv.rect(6, TAB + top + 1, 164, 1, LIP);
    // The lower bay: over the label, the player's inventory and the hotbar.
    cv.rect(6, TAB + top + 2, 164, H - top - 8, BAYEDGE); cv.rect(7, TAB + top + 3, 162, H - top - 10, LOWER); cv.rect(6, TAB + H - 6, 164, 1, LIP);
    // The title tab, half above the window.
    plate((W - TAB_W) / 2, 0, TAB_W, 16);
    cv.set((W - TAB_W) / 2, 15, OUT); cv.set((W + TAB_W) / 2 - 1, 15, OUT);
    save(`menu_${rows}.png`, cv);
  }

  // HUD text: the Studio's own 5x7 pixel font as a sheet (16 x 6 cells of 8x8, U+0020..U+007F), so the HUD
  // needs none of Minecraft's textures and the plugin knows every character's exact width.
  const widths = {}, sheet = canvas(128, 48), WHITE = C("#ffffff");
  for (let code = 33; code < 127; code++) {
    const ch = String.fromCharCode(code);
    if (!window.PX.hasChar(ch, "standard")) continue;
    const m = window.PX.measureText(ch, { font: "standard" });
    if (m.w > 7) throw new Error("HUD font: " + ch + " is too wide");
    const buf = new window.PX.Buffer(8, 8);
    window.PX.drawText(buf, ch, 0, 0, { font: "standard", fill: { type: "solid", dir: "h", colors: ["#ffffff"] } });
    const ox = ((code - 32) % 16) * 8, oy = Math.floor((code - 32) / 16) * 8;
    let any = false;
    for (let y = 0; y < 8; y++) for (let x = 0; x < 8; x++) if (buf.get(x, y)[3]) { sheet.set(ox + x, oy + y, WHITE); any = true; }
    if (any) widths[ch] = m.w + 1;
  }
  save("hud_font.png", sheet);
  // The same letters for menu titles, RAISE pixels above the text line: Minecraft only lifts a glyph as far as it is
  // tall, so each cell is 8 + RAISE high with the letter at its top (Ui.TITLE_RAISE in the plugin: keep them equal).
  { const RAISE = 12, CH = 8 + RAISE, t = canvas(128, 6 * CH);
    for (let r = 0; r < 6; r++) for (let y = 0; y < 8; y++) for (let x = 0; x < 128; x++) if (sheet.d[r * 8 + y][x]) t.set(x, r * CH + y, WHITE);
    save("title_font.png", t); }

  // HUD backdrop (a dark, see-through pill behind each element): end caps and middles of 1..64 px.
  const BACK = C("#15171d", 176), BACKLINE = C("#0b0c10", 210);
  const cap = (left) => { const cv = canvas(3, 13); for (let y = 0; y < 13; y++) for (let x = 0; x < 3; x++) { const dx = left ? x : 2 - x, corner = (y === 0 || y === 12) && dx < 2 || (y === 1 || y === 11) && dx < 1; if (!corner) cv.set(x, y, dx === 0 || ((y === 0 || y === 12)) || ((y === 1 || y === 11) && dx === 1) ? BACKLINE : BACK); } return cv; };
  save("hud_bg_l.png", cap(true)); save("hud_bg_r.png", cap(false));
  for (const w of [1, 2, 4, 8, 16, 32, 64]) { const cv = canvas(w, 13); cv.rect(0, 0, w, 13, BACK); cv.rect(0, 0, w, 1, BACKLINE); cv.rect(0, 12, w, 1, BACKLINE); save(`hud_bg_${w}.png`, cv); }
  // Progress bar: a 50x5 frame and fills of 1..32 px (the brand red, lit from above).
  { const cv = canvas(50, 5); cv.rect(0, 0, 50, 5, C("#0b0c10", 230)); cv.rect(1, 1, 48, 3, C("#2a2e3a", 230)); save("hud_bar_frame.png", cv); }
  for (const w of [1, 2, 4, 8, 16, 32]) { const cv = canvas(w, 3); cv.rect(0, 0, w, 1, C("#ff5a75")); cv.rect(0, 1, w, 1, C("#ed1c43")); cv.rect(0, 2, w, 1, C("#b61332")); save(`hud_bar_${w}.png`, cv); }
  put(UI + "index.json", JSON.stringify({ comment: "Generated by studio/glyph-art/build.js. Textures for PHUWMC's menus and HUD.", fontWidths: widths, space: 4, menuTab: 10, menuTabWidth: 132 }, null, 1) + "\n");
}

// Contact sheet: 12 per row, 4x, on the Studio's surface colour.
{
  const per = 12, S = 4, cell = 16 * S + 12, rows = Math.ceil(presets.length / per), W = per * cell + 12, H = rows * cell + 12;
  put("studio/glyph-art/sheet.png", png(W, H, (x, y) => {
    const cx = Math.floor((x - 12) / cell), cy = Math.floor((y - 12) / cell), i = cy * per + cx;
    const px = Math.floor(((x - 12) % cell) / S), py = Math.floor(((y - 12) % cell) / S);
    if (x >= 12 && y >= 12 && cx < per && i < presets.length && px < 16 && py < 16 && images[i][py][px]) return images[i][py][px];
    return [0x25, 0x29, 0x34];
  }, 9));
}

// The registry: every glyph the Studio offers, in one list.
{
  const all = LIB.pixel.filter((p) => p.set !== "icons").concat(presets).map((p) => ({ id: p.id, name: p.name, category: p.category, sub: p.sub, set: p.set || "classic", w: p.w, h: p.h, height: p.height, ascent: p.ascent }));
  put("studio/spec/glyph-registry.json", JSON.stringify({ comment: "Generated by studio/glyph-art/build.js. Every pixel glyph in the Glyph Library. The id is the name used in the pack (:id:), the Studio and the plugin.", count: all.length, glyphs: all }, null, 1) + "\n");
}

let stale = 0;
const keep = new Set([...outputs.keys()].map((k) => path.join(ROOT, k)));
for (const dir of ["studio/assets/glyphs/icons", "src/main/resources/pack-extras/icons", "src/main/resources/pack-extras/ui"]) {
  const abs = path.join(ROOT, dir);
  if (!fs.existsSync(abs)) continue;
  for (const f of fs.readdirSync(abs)) if (!keep.has(path.join(abs, f))) { if (CHECK) { console.error("stale file " + dir + "/" + f); stale++; } else fs.unlinkSync(path.join(abs, f)); }
}
for (const [rel, data] of outputs) {
  const abs = path.join(ROOT, rel);
  const same = fs.existsSync(abs) && fs.readFileSync(abs).equals(data);
  if (same) continue;
  if (CHECK && rel.endsWith("sheet.png")) continue; // a picture for people; its bytes depend on the zlib version
  if (CHECK) { console.error("out of date: " + rel); stale++; continue; }
  fs.mkdirSync(path.dirname(abs), { recursive: true });
  fs.writeFileSync(abs, data);
}
if (CHECK && stale) { console.error("Run: node studio/glyph-art/build.js"); process.exit(1); }
console.log(`${presets.length} icons${CHECK ? " up to date" : " built"}`);
