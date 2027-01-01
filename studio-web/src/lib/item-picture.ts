// Draws an item as it lies in a menu: from the game's own models, flat for a sword and as a block for a block.
import { texture, type Box, type Files, type Model } from "./minecraft";

type M3 = number[];
type Part = { model: string; tints: number[] };
const bare = (s: string) => s.replace(/^minecraft:/, "");
const DYES: Record<string, string> = { white: "#F9FFFE", orange: "#F9801D", magenta: "#C74EBD", light_blue: "#3AB3DA", yellow: "#FED83D", lime: "#80C71F", pink: "#F38BAA", gray: "#474F52", light_gray: "#9D9D97", cyan: "#169C9C", purple: "#8932B8", blue: "#3C44AA", brown: "#835432", green: "#5E7C16", red: "#B02E26", black: "#1D1D21" };

/** Which models an item has when nothing special is going on. special: one the game draws with code of its own. */
function parts(m: any): { parts: Part[]; special?: { base: string; of: any } } {
  if (!m) return { parts: [] };
  switch (bare(m.type)) {
    case "model": return { parts: [{ model: bare(m.model), tints: (m.tints ?? []).map((t: any) => (bare(t.type) === "grass" ? 0x7cbd6b : Number(t.default ?? t.value ?? 0xffffff) & 0xffffff)) }] };
    case "condition": return parts(m.on_false);
    case "range_dispatch": return parts(m.fallback ?? m.entries?.[0]?.model);
    case "select": return parts(m.fallback ?? m.cases?.[0]?.model);
    case "composite": { const all = m.models.map(parts); return { parts: all.flatMap((a: any) => a.parts), special: all.find((a: any) => a.special)?.special }; }
    case "special": return { parts: [], special: { base: bare(m.base), of: m.model } };
    default: return { parts: [] };
  }
}

/** A model with what it has from its parents. */
function whole(f: Files, name: string): Model & { flat: boolean } {
  const out: Model & { flat: boolean } = { flat: false, textures: {} };
  for (let at: string | undefined = name, i = 0; at && i < 12; i++) {
    if (bare(at) === "builtin/generated") out.flat = true;
    const m: Model | undefined = f.models[bare(at)];
    if (!m) break;
    out.textures = { ...m.textures, ...out.textures };
    out.elements ??= m.elements; out.gui_light ??= m.gui_light;
    if (m.display?.gui) out.display ??= { gui: m.display.gui };
    at = m.parent;
  }
  return out;
}
function named(m: Model, name: string): string {
  let t: string | { sprite: string } | undefined = name;
  for (let i = 0; i < 10 && typeof t === "string" && t.startsWith("#"); i++) t = m.textures?.[t.slice(1)];
  return bare(typeof t === "object" ? t.sprite : t ?? "");
}

const mul = (a: M3, b: M3): M3 => [0, 1, 2].flatMap((r) => [0, 1, 2].map((c) => a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c]));
const turn = (axis: string, deg: number): M3 => { const a = (deg * Math.PI) / 180, c = Math.cos(a), s = Math.sin(a); return axis === "x" ? [1, 0, 0, 0, c, -s, 0, s, c] : axis === "y" ? [c, 0, s, 0, 1, 0, -s, 0, c] : [c, -s, 0, s, c, 0, 0, 0, 1]; };
const by = (m: M3, v: number[]) => [0, 1, 2].map((r) => m[r * 3] * v[0] + m[r * 3 + 1] * v[1] + m[r * 3 + 2] * v[2]);

// A side's corners: top left, top right, bottom right, bottom left, seen from outside. [x, y, z]: 0 = from, 1 = to.
const SIDES: Record<string, { at: number[][]; out: number[]; uv: (a: number[], b: number[]) => number[] }> = {
  north: { at: [[1, 1, 0], [0, 1, 0], [0, 0, 0], [1, 0, 0]], out: [0, 0, -1], uv: (a, b) => [16 - b[0], 16 - b[1], 16 - a[0], 16 - a[1]] },
  south: { at: [[0, 1, 1], [1, 1, 1], [1, 0, 1], [0, 0, 1]], out: [0, 0, 1], uv: (a, b) => [a[0], 16 - b[1], b[0], 16 - a[1]] },
  west: { at: [[0, 1, 0], [0, 1, 1], [0, 0, 1], [0, 0, 0]], out: [-1, 0, 0], uv: (a, b) => [a[2], 16 - b[1], b[2], 16 - a[1]] },
  east: { at: [[1, 1, 1], [1, 1, 0], [1, 0, 0], [1, 0, 1]], out: [1, 0, 0], uv: (a, b) => [16 - b[2], 16 - b[1], 16 - a[2], 16 - a[1]] },
  up: { at: [[0, 1, 0], [1, 1, 0], [1, 1, 1], [0, 1, 1]], out: [0, 1, 0], uv: (a, b) => [a[0], a[2], b[0], b[2]] },
  down: { at: [[0, 0, 1], [1, 0, 1], [1, 0, 0], [0, 0, 0]], out: [0, -1, 0], uv: (a, b) => [a[0], 16 - b[2], b[0], 16 - a[2]] },
};

type Face = { depth: number; draw: () => void };
/** A picture in one colour and darker, as a side of a block is. */
function dyed(t: HTMLCanvasElement, tint: number, light: number): HTMLCanvasElement {
  if (tint < 0 && light === 1) return t;
  const c = document.createElement("canvas"), g = c.getContext("2d")!, part = (n: number) => Math.round((tint < 0 ? 255 : (tint >> n) & 255) * light);
  c.width = t.width; c.height = t.height;
  g.drawImage(t, 0, 0); g.globalCompositeOperation = "multiply"; g.fillStyle = `rgb(${part(16)},${part(8)},${part(0)})`; g.fillRect(0, 0, c.width, c.height);
  g.globalCompositeOperation = "destination-in"; g.drawImage(t, 0, 0);
  return c;
}

/** The sides of a model that can be seen. size: the size of the picture; sheet: how large a picture `uv` is measured in. */
async function faces(f: Files, g: CanvasRenderingContext2D, size: number, m: Model, tints: number[], sheet?: [number, number]): Promise<Face[]> {
  const gui = m.display?.gui ?? {}, [rx, ry, rz] = gui.rotation ?? [0, 0, 0], scale = gui.scale ?? [1, 1, 1], move = gui.translation ?? [0, 0, 0], unit = size / 16;
  const view = mul(mul(turn("x", rx), turn("y", ry)), turn("z", rz)), out: Face[] = [];
  for (const e of m.elements ?? []) {
    const r = e.rotation, local = !r ? null : r.axis ? turn(r.axis, r.angle ?? 0) : mul(mul(turn("z", r.z ?? 0), turn("y", r.y ?? 0)), turn("x", r.x ?? 0));
    const place = (v: number[]) => { const o = r?.origin ?? [8, 8, 8], w = local ? by(local, v.map((x, i) => x - o[i])).map((x, i) => x + o[i]) : v; return by(view, w.map((x, i) => (x - 8) * scale[i])).map((x, i) => x + move[i]); };
    for (const [side, face] of Object.entries(e.faces)) {
      const s = SIDES[side], t = s && await texture(named(m, face.texture), f.at);
      if (!t) continue;
      const normal = by(view, local ? by(local, s.out) : s.out);
      if (normal[2] <= 0.001) continue;
      let c = s.at.map((v) => place(v.map((k, i) => (k ? e.to[i] : e.from[i]))));
      for (let i = 0; i < (face.rotation ?? 0) / 90; i++) c = [c[1], c[2], c[3], c[0]];
      const [u0, v0, u1, v1] = face.uv ?? s.uv(e.from, e.to), [sw, sh] = sheet ?? [16, 16], w = t.width, h = sheet ? t.height : Math.min(t.height, t.width);
      const light = m.gui_light === "front" ? 1 : side === "up" ? 1 : side === "down" ? 0.5 : side === "north" || side === "south" ? 0.8 : 0.6;
      const pic = dyed(t, face.tintindex === undefined ? -1 : tints[face.tintindex] ?? -1, light);
      const p = c.map(([x, y]) => [size / 2 + x * unit, size / 2 - y * unit]);
      out.push({ depth: c.reduce((a, v) => a + v[2], 0) / 4, draw: () => {
        const [a, b, , d] = p, sx = Math.min(u0, u1) * w / sw, sy = Math.min(v0, v1) * h / sh, sl = Math.abs(u1 - u0) * w / sw, st = Math.abs(v1 - v0) * h / sh;
        if (!sl || !st) return;
        g.save();
        // From the picture's square to the side's corners; turned round where the model turns it round.
        g.setTransform(b[0] - a[0], b[1] - a[1], d[0] - a[0], d[1] - a[1], a[0], a[1]);
        g.translate(u1 < u0 ? 1 : 0, v1 < v0 ? 1 : 0); g.scale(u1 < u0 ? -1 : 1, v1 < v0 ? -1 : 1);
        g.drawImage(pic, sx, sy, sl, st, 0, 0, 1, 1);
        g.restore();
      } });
    }
  }
  return out;
}

/** A box of an entity: its sides lie on the picture as Minecraft unfolds a box at (u, v). */
function unfolded(from: number[], [w, h, d]: number[], u: number, v: number, texture = "#all", tintindex?: number, grow = 0): Box {
  const q = (x: number, y: number, a: number, b: number) => ({ texture, tintindex, uv: [x, y, x + a, y + b] });
  return { from: from.map((x) => x - grow), to: [from[0] + w, from[1] + h, from[2] + d].map((x) => x + grow), faces: { up: q(u + d, v, w, d), down: q(u + d + w, v, w, d), east: q(u, v + d, d, h), north: q(u + d, v + d, w, h), west: q(u + d + w, v + d, d, h), south: q(u + d + w + d, v + d, w, h) } };
}
/** The other way round: what was in front is behind. */
const turned = (b: Box): Box => ({ ...b, faces: { ...b.faces, north: b.faces.south, south: b.faces.north, east: b.faces.west, west: b.faces.east } });
const twoThirds = (b: Box): Box => ({ ...b, from: b.from.map((x, i) => (x * 2) / 3 + (i === 1 ? 0 : 8)), to: b.to.map((x, i) => (x * 2) / 3 + (i === 1 ? 0 : 8)) });
const HEADS: Record<string, string> = { player: "entity/player/wide/steve", skeleton: "entity/skeleton/skeleton", wither_skeleton: "entity/skeleton/wither_skeleton", zombie: "entity/zombie/zombie", creeper: "entity/creeper/creeper", piglin: "entity/piglin/piglin" };

function special(f: Files, id: string, s: { base: string; of: any }): { model: Model; sheet: [number, number]; tints: number[] } | null {
  const kind = bare(s.of.type), base = whole(f, s.base), make = (all: string, elements: Box[], sheet: [number, number], tints: number[] = []) => ({ model: { ...base, gui_light: "side", textures: { all }, elements }, sheet, tints });
  // The pictures of chests are upside down: the top of the picture is the bottom of each side.
  const upright = (b: Box): Box => turned({ ...b, faces: Object.fromEntries(Object.entries({ ...b.faces, up: b.faces.down, down: b.faces.up }).map(([k, v]) => [k, k === "up" || k === "down" ? v : { ...v, uv: [v.uv![0], v.uv![3], v.uv![2], v.uv![1]] }])) });
  if (kind === "player_head" || kind === "head") {
    const who = kind === "player_head" ? "player" : s.of.kind ?? "player";
    if (HEADS[who]) return make(HEADS[who], [turned(unfolded([4, 0, 4], [8, 8, 8], 0, 0))], [64, who === "skeleton" || who === "wither_skeleton" || who === "creeper" ? 32 : 64]);
  }
  if (kind === "chest") return make("entity/chest/" + bare(s.of.texture), [upright(unfolded([1, 0, 1], [14, 10, 14], 0, 19)), upright(unfolded([1, 9, 1], [14, 5, 14], 0, 0)), upright(unfolded([7, 7, 15], [2, 4, 1], 0, 0))], [64, 64]);
  if (kind === "shulker_box") return make("entity/shulker/" + bare(s.of.texture), [unfolded([0, 4, 0], [16, 12, 16], 0, 0), unfolded([0, 0, 0], [16, 8, 16], 0, 28)], [64, 64]);
  if (kind === "banner") return make("entity/banner/banner_base", [[unfolded([-10, 4, 1], [20, 40, 1], 0, 0, "#all", 0)], [unfolded([-1, 0, -1], [2, 42, 2], 44, 0), unfolded([-10, 42, -1], [20, 2, 2], 0, 42)]].flat().map(twoThirds), [64, 64], [parseInt((DYES[s.of.color] ?? DYES[id.replace(/_banner$/, "")] ?? "#FFFFFF").slice(1), 16)]);
  return null;
}

const made = new Map<string, Promise<string>>();
/** The picture of an item ("COMPASS", "minecraft:compass"), or "" for one the game does not have. */
export function itemPicture(f: Files, name: string, size = 64): Promise<string> {
  const typed = bare(name.trim().toLowerCase()).replace(/ /g, "_"), id = typed === "head" ? "player_head" : typed, key = f.at + id + size;
  let p = made.get(key);
  if (!p) made.set(key, p = draw(f, id, size));
  return p;
}

async function draw(f: Files, id: string, size: number): Promise<string> {
  const item = f.items[id];
  if (!item) return "";
  const c = document.createElement("canvas"), g = c.getContext("2d")!, found = parts(item.model), all: Face[] = [];
  c.width = c.height = size;
  g.imageSmoothingEnabled = false;
  let drew = false;
  for (const p of found.parts) {
    const m = whole(f, p.model);
    if (m.elements) { all.push(...await faces(f, g, size, m, p.tints)); continue; }
    for (let i = 0; m.textures?.["layer" + i]; i++) {
      const t = await texture(named(m, "#layer" + i), f.at);
      if (t) { g.drawImage(dyed(t, p.tints[i] ?? -1, 1), 0, 0, t.width, Math.min(t.height, t.width), 0, 0, size, size); drew = true; }
    }
  }
  if (found.special) { const s = special(f, id, found.special); if (s) all.push(...await faces(f, g, size, s.model, s.tints, s.sheet)); }
  all.sort((a, b) => a.depth - b.depth).forEach((x) => x.draw());
  return drew || all.length ? c.toDataURL() : "";
}
