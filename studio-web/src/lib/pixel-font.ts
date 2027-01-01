// Makes a font the browser can use out of Minecraft's letters, which are pictures: eight of its pixels are one em, so
// at 16px a letter's pixel is exactly two on the screen. Bold is every letter twice, a pixel apart, as in the game.

/** rows: what is filled, from the top; size: how many font pixels one of its cells is; top: cells' top over the baseline; wide: how far the next letter is. */
export type Glyph = { code: number; rows: boolean[][]; size: number; top: number; wide: number };
const UNIT = 128, EM = 8 * UNIT, UP = 8, DOWN = 2;

/** The outlines round the filled cells, each with the filled side on its right. */
export function outlines(rows: boolean[][]): [number, number][][] {
  const on = (x: number, y: number) => !!rows[y]?.[x], next = new Map<string, [number, number][]>();
  const edge = (x: number, y: number, a: number, b: number) => { const k = x + "," + y, l = next.get(k); if (l) l.push([a, b]); else next.set(k, [[a, b]]); };
  rows.forEach((row, y) => row.forEach((_, x) => {
    if (!on(x, y)) return;
    if (!on(x, y - 1)) edge(x, y, x + 1, y);
    if (!on(x + 1, y)) edge(x + 1, y, x + 1, y + 1);
    if (!on(x, y + 1)) edge(x + 1, y + 1, x, y + 1);
    if (!on(x - 1, y)) edge(x, y + 1, x, y);
  }));
  const out: [number, number][][] = [];
  for (const [k, list] of next) while (list.length) {
    const from = k.split(",").map(Number) as [number, number], path = [from];
    let at = list.pop()!;
    while (at[0] !== from[0] || at[1] !== from[1]) { path.push(at); at = next.get(at.join())!.pop()!; }
    // Only the corners.
    out.push(path.filter((p, i) => { const a = path.at(i - 1)!, b = path[(i + 1) % path.length]; return (a[0] !== p[0] || p[0] !== b[0]) && (a[1] !== p[1] || p[1] !== b[1]); }));
  }
  return out;
}

const doubled = (g: Glyph): Glyph => { const by = Math.round(1 / g.size); return { ...g, wide: g.wide + 1, rows: g.rows.map((r) => Array.from({ length: r.length + by }, (_, x) => !!r[x] || !!r[x - by])) }; };

class Bytes {
  private data = new Uint8Array(1 << 16);
  length = 0;
  u8(v: number) { if (this.length === this.data.length) { const d = new Uint8Array(this.data.length * 2); d.set(this.data); this.data = d; } this.data[this.length++] = v; return this; }
  u16(...v: number[]) { for (const x of v) this.u8((x >> 8) & 255).u8(x & 255); return this; }
  u32(...v: number[]) { for (const x of v) this.u16((x >>> 16) & 65535, x & 65535); return this; }
  add(b: Uint8Array) { b.forEach((x) => this.u8(x)); return this; }
  pad() { while (this.length % 4) this.u8(0); return this; }
  done() { return this.data.slice(0, this.length); }
}
const sum = (b: Uint8Array) => { let s = 0; for (let i = 0; i < b.length; i += 4) s = (s + ((b[i] << 24) | ((b[i + 1] ?? 0) << 16) | ((b[i + 2] ?? 0) << 8) | (b[i + 3] ?? 0))) >>> 0; return s; };

/** A TrueType font of these letters. */
export function makeFont(name: string, letters: Glyph[], bold = false): ArrayBuffer {
  const box: Glyph = { code: -1, rows: Array.from({ length: 8 }, (_, y) => Array.from({ length: 5 }, (_, x) => !(x > 0 && x < 4 && y > 0 && y < 7))), size: 1, top: 7, wide: 6 };
  const all = [box, ...letters.toSorted((a, b) => a.code - b.code)].map((g) => (bold && g.rows.length ? doubled(g) : bold ? { ...g, wide: g.wide + (g.code === 32 ? 1 : 0) } : g));
  const glyf = new Bytes(), loca = new Bytes(), hmtx = new Bytes();
  let most = [0, 0], x0 = 0, y0 = 0, x1 = 0, y1 = 0, widest = 0;
  for (const g of all) {
    loca.u32(glyf.length);
    const lines = outlines(g.rows).map((l) => l.map(([x, y]) => [Math.round(x * g.size * UNIT), Math.round((g.top - y * g.size) * UNIT)]));
    const points = lines.flat(), xs = points.map((p) => p[0]), ys = points.map((p) => p[1]), left = points.length ? Math.min(...xs) : 0;
    hmtx.u16(Math.round(g.wide * UNIT), left);
    widest = Math.max(widest, Math.round(g.wide * UNIT));
    if (!points.length) continue;
    const b = [left, Math.min(...ys), Math.max(...xs), Math.max(...ys)];
    [x0, y0, x1, y1] = [Math.min(x0, b[0]), Math.min(y0, b[1]), Math.max(x1, b[2]), Math.max(y1, b[3])];
    most = [Math.max(most[0], points.length), Math.max(most[1], lines.length)];
    glyf.u16(lines.length, ...b);
    let n = -1;
    for (const l of lines) glyf.u16((n += l.length));
    glyf.u16(0);
    points.forEach(() => glyf.u8(1));
    for (const k of [0, 1]) { let last = 0; for (const p of points) { glyf.u16(p[k] - last); last = p[k]; } }
    glyf.pad();
  }
  loca.u32(glyf.length);
  const runs: [number, number, number][] = [];
  all.forEach((g, i) => { if (i === 0) return; const r = runs.at(-1); if (r && r[1] + 1 === g.code) r[1]++; else runs.push([g.code, g.code, i]); });
  const cmap = new Bytes().u16(0, 1, 3, 10).u32(12).u16(12, 0).u32(16 + 12 * runs.length, 0, runs.length);
  runs.forEach((r) => cmap.u32(...r));
  const family = bold ? "Bold" : "Regular", names = ([[1, name], [2, family], [3, name + " " + family], [4, name + " " + family], [6, name + "-" + family]] as const).map(([id, s]) => [id, [...s].flatMap((c) => [0, c.charCodeAt(0)])] as const);
  const table = new Bytes().u16(0, names.length, 6 + 12 * names.length);
  let at = 0;
  for (const [id, s] of names) { table.u16(3, 1, 0x409, id, s.length, at); at += s.length; }
  names.forEach(([, s]) => table.add(Uint8Array.from(s)));
  const os2 = new Bytes().u16(4, Math.round(5.5 * UNIT), bold ? 700 : 400, 5, 0, 512, 512, 0, 128, 512, 512, 0, 384, 64, 256, 0);
  for (let i = 0; i < 10; i++) os2.u8(0);
  os2.u32(0, 0, 0, 0).u32(0x4e4f4e45).u16(bold ? 0x20 : 0x40, Math.min(65535, runs[0]?.[0] ?? 32), Math.min(65535, runs.at(-1)?.[1] ?? 32), UP * UNIT, -DOWN * UNIT, 0, UP * UNIT + 256, DOWN * UNIT + 256).u32(0, 0).u16(5 * UNIT, 7 * UNIT, 0, 32, 1);
  const head = new Bytes().u16(1, 0, 1, 0).u32(0, 0x5f0f3cf5).u16(3, EM).u32(0, 0, 0, 0).u16(x0, y0, x1, y1, bold ? 1 : 0, 8, 2, 1, 0);
  const tables: [string, Uint8Array][] = [["OS/2", os2.done()], ["cmap", cmap.done()], ["glyf", glyf.done()], ["head", head.done()],
    ["hhea", new Bytes().u16(1, 0, UP * UNIT, -DOWN * UNIT, 0, widest, 0, 0, x1, 1, 0, 0, 0, 0, 0, 0, 0, all.length).done()], ["hmtx", hmtx.done()], ["loca", loca.done()],
    ["maxp", new Bytes().u16(1, 0, all.length, most[0], most[1], 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0).done()], ["name", table.done()], ["post", new Bytes().u32(0x30000, 0).u16(-UNIT, UNIT).u32(0, 0, 0, 0, 0).done()]];
  const power = Math.floor(Math.log2(tables.length)), out = new Bytes().u32(0x10000).u16(tables.length, 16 << power, power, 16 * tables.length - (16 << power));
  let offset = 12 + 16 * tables.length, headAt = 0;
  for (const [tag, data] of tables) { if (tag === "head") headAt = offset; for (const c of tag) out.u8(c.charCodeAt(0)); out.u32(sum(data), offset, data.length); offset += (data.length + 3) & ~3; }
  for (const [, data] of tables) out.add(data).pad();
  const font = out.done();
  new DataView(font.buffer).setUint32(headAt + 8, (0xb1b0afba - sum(font)) >>> 0);
  return font.buffer as ArrayBuffer;
}

/** One letter of a picture with letters, as the game measures it. */
export function fromPicture(code: number, filled: (x: number, y: number) => boolean, w: number, h: number, height: number, ascent: number): Glyph {
  const rows = Array.from({ length: h }, (_, y) => Array.from({ length: w }, (_, x) => filled(x, y))), size = height / h;
  const last = Math.max(-1, ...rows.map((r) => r.lastIndexOf(true)));
  return { code, rows: last < 0 ? [] : rows.map((r) => r.slice(0, last + 1)), size, top: ascent, wide: Math.floor(0.5 + (last + 1) * size) + 1 };
}

/** A line of unifont: "2605:0000..." (16 rows of 8 or 16 cells, half as large as the game's own letters). */
export function fromHex(line: string): Glyph | null {
  const [code, hex = ""] = line.trim().split(":");
  if (!/^[0-9A-F]+$/i.test(hex) || hex.length % 16) return null;
  const n = hex.length / 16, rows = Array.from({ length: 16 }, (_, y) => [...hex.slice(y * n, (y + 1) * n)].flatMap((c) => [8, 4, 2, 1].map((b) => (parseInt(c, 16) & b) > 0)));
  const first = Math.min(...rows.map((r) => (r.includes(true) ? r.indexOf(true) : 99))), last = Math.max(-1, ...rows.map((r) => r.lastIndexOf(true)));
  return { code: parseInt(code, 16), rows: last < 0 ? [] : rows.map((r) => r.slice(first, last + 1)), size: 0.5, top: 7, wide: last < 0 ? 4 : Math.floor((last - first + 1) / 2) + 1 };
}
