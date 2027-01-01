// What a made cosmetic looks like, drawn on a canvas. Where the particles start is worked out with the same sums as the
// plugin (Trails.java, MadeCosmetics.java, Shapes.java). How each one looks and moves after that is a close drawing of
// Minecraft's own. Their pictures are the game's, once the Studio has them (lib/minecraft.ts), and drawn by hand until then.

import { minecraft, texture } from "./minecraft";

export type Kind = "trail" | "arrow" | "win" | "kill" | "tag";
export type Layer = { particle: string; motion: string; colours: string[]; amount: number; size: number };

type Look = {
  label: string; art: string[]; colours: string[]; size: number; life: [number, number];
  // rise: blocks a second upwards at first; fall: how much of that is lost each second; spread: a push to any side.
  rise?: number; fall?: number; spread?: number; shrink?: boolean; fade?: boolean; ground?: boolean; hang?: number;
};

const BLOB = [".###.", "#####", "#####", "#####", ".###."];
const FLAME = ["..#..", "..##.", ".###.", ".#o#.", ".###."];
const DOT = ["##", "##"];
const STAR = ["..#..", ".###.", "##o##", ".###.", "..#.."];
const PUFF = [".####.", "######", "######", "######", "######", ".####."];
const DROP = [".#.", "###", "###"];
const CROSS = ["#...#", ".#.#.", "..#..", ".#.#.", "#...#"];

export const LOOKS: Record<string, Look> = {
  DUST: { label: "Coloured dust", art: BLOB, colours: ["#FFFFFF"], size: 0.14, life: [0.5, 1.6], rise: 0.05, spread: 0.12, shrink: true },
  FLAME: { label: "Flame", art: FLAME, colours: ["#FF9A1F", "#FFC24D"], size: 0.2, life: [0.7, 1.3], rise: 0.12, shrink: true },
  SOUL_FIRE_FLAME: { label: "Soul flame", art: FLAME, colours: ["#37D6E0", "#7DF3F5"], size: 0.2, life: [0.7, 1.3], rise: 0.12, shrink: true },
  END_ROD: { label: "White stars", art: STAR, colours: ["#FFFFFF", "#F6E9FF"], size: 0.17, life: [2, 3.4], fall: 0.05, spread: 0.1, fade: true },
  FIREWORK: { label: "Firework sparks", art: STAR, colours: ["#FFFFFF", "#FFE9B0"], size: 0.14, life: [1.6, 2.4], fall: 0.9, spread: 0.5, fade: true },
  ELECTRIC_SPARK: { label: "Electric sparks", art: [".#.", "##.", ".##", ".#."], colours: ["#FFF6B0", "#D9F6FF"], size: 0.13, life: [0.15, 0.5], spread: 1 },
  HEART: { label: "Hearts", art: [".#.#.", "#####", "#####", ".###.", "..#.."], colours: ["#FF3B4E"], size: 0.3, life: [0.6, 0.9], rise: 0.6 },
  NOTE: { label: "Music notes", art: ["..##.", "..#.#", "..#..", "###..", "###.."], colours: ["#5BE35B", "#F2D13B", "#F2703B", "#D63BF2", "#3B7DF2", "#3BE3D6"], size: 0.28, life: [0.3, 0.5], rise: 1 },
  HAPPY_VILLAGER: { label: "Green sparkles", art: STAR, colours: ["#4BE36B", "#8CF59C"], size: 0.16, life: [0.5, 1.4], rise: 0.05, spread: 0.1 },
  TOTEM_OF_UNDYING: { label: "Totem sparks", art: STAR, colours: ["#F5E663", "#7BE04B", "#C9F07A"], size: 0.16, life: [1.6, 2.8], fall: 1, spread: 0.8, fade: true, ground: true },
  GLOW: { label: "Glow", art: STAR, colours: ["#6FF5D2", "#B8FFE9"], size: 0.15, life: [0.6, 1.8], rise: 0.1, spread: 0.1, fade: true },
  SNOWFLAKE: { label: "Snowflakes", art: ["#.#.#", ".###.", "##.##", ".###.", "#.#.#"], colours: ["#FFFFFF", "#DDF1FF"], size: 0.15, life: [0.8, 1.6], fall: 1, shrink: true },
  CHERRY_LEAVES: { label: "Cherry petals", art: [".##", "###", "##."], colours: ["#F7B9D4", "#EFA0C2", "#FBD3E4"], size: 0.13, life: [2.5, 5], fall: 0.25, spread: 0.35, ground: true },
  SPORE_BLOSSOM_AIR: { label: "Green spores", art: DOT, colours: ["#7FB24A", "#A0CC63"], size: 0.06, life: [3, 6], fall: 0.25, spread: 0.06, ground: true },
  CRIT: { label: "Critical hits", art: CROSS, colours: ["#F5D9A0", "#C98F4B"], size: 0.15, life: [0.3, 0.6], fall: 3, spread: 1.4 },
  ENCHANTED_HIT: { label: "Magic hits", art: CROSS, colours: ["#4FE0E6", "#2C7FBF"], size: 0.15, life: [0.3, 0.6], fall: 3, spread: 1.4 },
  ENCHANT: { label: "Enchanting runes", art: ["###..", "..#..", ".####", ".#..#", "...##"], colours: ["#E7E2F7", "#B9A8E8"], size: 0.14, life: [1, 1.8], fall: 0.6, rise: 0.5, spread: 0.5 },
  WITCH: { label: "Witch magic", art: [".##..", "#..#.", "..##.", ".#...", ".##.."], colours: ["#A24BE0", "#6E2BA8"], size: 0.16, life: [0.5, 1.4], rise: 0.4 },
  PORTAL: { label: "Portal", art: BLOB, colours: ["#8A3BE0", "#5B1FA6", "#B268F2"], size: 0.12, life: [1.6, 2.2], rise: 0.2, spread: 0.3, shrink: true },
  DRAGON_BREATH: { label: "Dragon breath", art: PUFF, colours: ["#D94BE0", "#A62BC4", "#E57BEA"], size: 0.2, life: [0.8, 2], rise: 0.05, spread: 0.1, fade: true },
  SCULK_SOUL: { label: "Souls", art: [".###.", "#####", "#o#o#", "#####", ".#.#."], colours: ["#2FC7C9", "#7CF0E6"], size: 0.28, life: [1, 1.8], rise: 0.7, fade: true },
  CLOUD: { label: "Little clouds", art: PUFF, colours: ["#FFFFFF", "#E3E8EE"], size: 0.26, life: [0.5, 1.2], spread: 0.1, fade: true },
  CAMPFIRE_COSY_SMOKE: { label: "Smoke", art: PUFF, colours: ["#A9A9A9", "#8D8D8D"], size: 0.55, life: [3, 4.5], rise: 0.9, spread: 0.05, fade: true },
  BUBBLE_POP: { label: "Popping bubbles", art: [".###.", "#...#", "#...#", "#...#", ".###."], colours: ["#9FD8FF", "#6FB6F2"], size: 0.24, life: [0.15, 0.25] },
  DRIPPING_WATER: { label: "Water drops", art: DROP, colours: ["#3B7DF2", "#69A0FF"], size: 0.1, life: [2.4, 3.2], hang: 2, fall: 14, ground: true },
  DRIPPING_LAVA: { label: "Lava drops", art: DROP, colours: ["#FF7A1F", "#FFB24D"], size: 0.1, life: [2.4, 3.2], hang: 2, fall: 14, ground: true },
  LAVA: { label: "Lava embers", art: BLOB, colours: ["#FF8A1F", "#FFC24D"], size: 0.16, life: [0.8, 1.6], rise: 3.2, fall: 10, spread: 1, shrink: true, ground: true },
};

export const MOTIONS: Record<Kind, [string, string][]> = {
  trail: [["BEHIND", "Left behind at the feet"], ["RISE", "Rises from the feet"], ["FALL", "Falls from above"], ["BURST", "Bursts at the feet"], ["DRIFT", "Drifts around the legs"], ["SWIRL", "Swirls around the body"], ["ORBIT", "Two spirals around the body"], ["HALO", "A ring above the head"], ["STEPS", "Footprints"]],
  arrow: [["LINE", "A thin line"], ["CLOUD", "A wide cloud"], ["SPIRAL", "A spiral around the arrow"]],
  win: [["BURST", "A growing ball"], ["RING", "A ring over the ground"], ["FOUNTAIN", "A fountain"], ["SPIRAL", "Rising spirals"], ["RAIN", "Falls all around"]],
  kill: [["BURST", "A growing ball"], ["RING", "A ring over the ground"], ["FOUNTAIN", "A fountain"], ["SPIRAL", "Rising spirals"], ["RAIN", "Falls all around"]],
  tag: [],
};

type P = { x: number; y: number; z: number; vx: number; vy: number; vz: number; age: number; life: number; look: Look; colour: string; size: number; name: string; pick: number };
type V = [number, number, number];
const TAU = Math.PI * 2;
const rnd = (a: number, b: number) => a + Math.random() * (b - a);
const gauss = () => Math.sqrt(-2 * Math.log(1 - Math.random())) * Math.cos(TAU * Math.random());

/** Shapes.java, tick by tick. */
export function shape(motion: string, t: number, amount: number): V[] {
  const out: V[] = [], step = t % 20;
  if (motion === "BURST" && step < 12 && step % 2 === 0) {
    const n = amount * 6, r = 0.3 + step * 0.17;
    for (let i = 0; i < n; i++) { const y = 1 - (2 * (i + 0.5)) / n, a = i * 2.399963, f = Math.sqrt(1 - y * y); out.push([Math.cos(a) * f * r, 1 + y * r, Math.sin(a) * f * r]); }
  } else if (motion === "RING" && step % 2 === 0) {
    const n = amount * 8, r = 0.4 + step * 0.13;
    for (let i = 0; i < n; i++) out.push([Math.cos((i * TAU) / n) * r, 0.2, Math.sin((i * TAU) / n) * r]);
  } else if (motion === "FOUNTAIN") {
    for (let i = 0; i < amount * 2; i++) { const a = Math.random() * TAU, p = Math.random(); out.push([Math.cos(a) * p * 1.4, 0.3 + 9 * p * (1 - p), Math.sin(a) * p * 1.4]); }
  } else if (motion === "SPIRAL") {
    const arms = Math.min(4, amount);
    for (let k = 0; k < arms; k++) for (let s = 0; s < 2; s++) { const a = (t + s / 2) * 0.45 + (k * TAU) / arms; out.push([Math.cos(a) * 0.9, (step + s / 2) * 0.14, Math.sin(a) * 0.9]); }
  } else if (motion === "RAIN") {
    for (let i = 0; i < amount * 2; i++) { const a = Math.random() * TAU, r = Math.sqrt(Math.random()) * 1.5; out.push([Math.cos(a) * r, 0.2 + 2.8 * Math.random(), Math.sin(a) * r]); }
  }
  return out;
}

// Which pictures the game gives the colour itself; the others are drawn as they are. Those in AGING change as they get older.
const TINTED = new Set("DUST NOTE WITCH PORTAL DRAGON_BREATH CLOUD DRIPPING_WATER DRIPPING_LAVA ENCHANTED_HIT CRIT TOTEM_OF_UNDYING GLOW ELECTRIC_SPARK SPORE_BLOSSOM_AIR SNOWFLAKE END_ROD FIREWORK ENCHANT".split(" "));
const AGING = new Set("DUST FIREWORK END_ROD WITCH CLOUD TOTEM_OF_UNDYING GLOW SNOWFLAKE DRAGON_BREATH BUBBLE_POP SCULK_SOUL".split(" "));
const real = new Map<string, (HTMLCanvasElement | null)[]>();
/** Minecraft's own pictures of a particle; none until they are there. */
function pictures(name: string): (HTMLCanvasElement | null)[] {
  let l = real.get(name);
  const f = minecraft();
  if (!l && f) {
    const mine = l = (f.particles[name.toLowerCase()]?.textures ?? []).map(() => null as HTMLCanvasElement | null);
    real.set(name, l);
    f.particles[name.toLowerCase()]?.textures?.forEach((t, i) => texture("particle/" + t.replace(/^minecraft:/, "")).then((c) => { mine[i] = c; }));
  }
  return l ?? [];
}
const painted = new Map<string, HTMLCanvasElement>();
function paint(key: string, c: HTMLCanvasElement, colour: string): HTMLCanvasElement {
  let out = painted.get(key);
  if (!out) {
    out = document.createElement("canvas");
    out.width = c.width; out.height = c.width;
    const g = out.getContext("2d")!;
    g.drawImage(c, 0, 0); g.globalCompositeOperation = "multiply"; g.fillStyle = colour; g.fillRect(0, 0, c.width, c.width);
    g.globalCompositeOperation = "destination-in"; g.drawImage(c, 0, 0);
    if (painted.size > 600) painted.clear();
    painted.set(key, out);
  }
  return out;
}

const sprites = new Map<string, HTMLCanvasElement>();
function sprite(look: Look, colour: string): HTMLCanvasElement {
  const key = look.label + colour;
  let c = sprites.get(key);
  if (!c) {
    c = document.createElement("canvas");
    c.width = Math.max(...look.art.map((r) => r.length));
    c.height = look.art.length;
    const g = c.getContext("2d")!;
    look.art.forEach((row, y) => [...row].forEach((ch, x) => {
      if (ch === ".") return;
      g.fillStyle = colour;
      g.fillRect(x, y, 1, 1);
      // Lit from above, and the "o" pixels bright.
      g.fillStyle = ch === "o" ? "rgba(255,255,255,.75)" : `rgba(0,0,0,${((y / look.art.length) * 0.28).toFixed(2)})`;
      g.fillRect(x, y, 1, 1);
    }));
    sprites.set(key, c);
  }
  return c;
}

/** A blocky player: boxes in sixteenths of a block, as [name, centre, half size, colour, swings]. */
const BODY: { at: V; half: V; colour: string; swing: number; pivot: number }[] = [
  { at: [-2, 6, 0], half: [2, 6, 2], colour: "#3A4256", swing: 1, pivot: 12 }, { at: [2, 6, 0], half: [2, 6, 2], colour: "#3A4256", swing: -1, pivot: 12 },
  { at: [0, 18, 0], half: [4, 6, 2], colour: "#FFAA00", swing: 0, pivot: 0 },
  { at: [-6, 18, 0], half: [2, 6, 2], colour: "#E59A00", swing: -1, pivot: 24 }, { at: [6, 18, 0], half: [2, 6, 2], colour: "#E59A00", swing: 1, pivot: 24 },
  { at: [0, 28, 0], half: [4, 4, 4], colour: "#D8A47F", swing: 0, pivot: 0 }, { at: [0, 31.2, -0.1], half: [4.3, 1.2, 4.3], colour: "#4A3222", swing: 0, pivot: 0 },
  { at: [-2, 28, 4.1], half: [0.9, 0.6, 0.1], colour: "#2B3550", swing: 0, pivot: 0 }, { at: [2, 28, 4.1], half: [0.9, 0.6, 0.1], colour: "#2B3550", swing: 0, pivot: 0 },
];
const FACES: [number[], V, number][] = [
  [[0, 1, 3, 2], [-1, 0, 0], 0.72], [[4, 6, 7, 5], [1, 0, 0], 0.86], [[0, 4, 5, 1], [0, -1, 0], 0.5], [[2, 3, 7, 6], [0, 1, 0], 1.12], [[0, 2, 6, 4], [0, 0, -1], 0.8], [[1, 5, 7, 3], [0, 0, 1], 1],
];
const shade = (hex: string, f: number) => "rgb(" + [1, 3, 5].map((i) => Math.min(255, Math.round(parseInt(hex.slice(i, i + 2), 16) * f))).join(",") + ")";

const SPEED = 4.3 / 20, SCALE = 1.8 / 32;

/** One preview. step() is one game tick, draw() one picture; turn is where it is looked at from. */
export class Scene {
  turn = 0.75;
  private parts: P[] = [];
  private tick = 0;
  private z = 0;
  private walked = 0;

  constructor(private kind: Kind, private layers: Layer[]) {}

  set(kind: Kind, layers: Layer[]) {
    if (kind !== this.kind) { this.parts = []; this.tick = 0; }
    this.kind = kind;
    this.layers = layers;
  }

  private add(l: Layer, x: number, y: number, z: number, colour: number, push = 0) {
    const look = LOOKS[l.particle];
    if (!look || this.parts.length > 1600) return;
    const own = l.particle === "DUST" ? l.colours : look.colours, s = (look.spread ?? 0) + push;
    this.parts.push({
      x, y, z, vx: gauss() * s * 0.5, vy: (look.rise ?? 0) * rnd(0.7, 1.3) + gauss() * push * 0.5, vz: gauss() * s * 0.5, age: 0, name: l.particle, pick: Math.random(), life: rnd(...look.life) * (l.particle === "DUST" ? Math.max(0.6, l.size) : 1), look,
      colour: (l.particle === "DUST" ? own[colour % Math.max(1, own.length)] : own[Math.floor(Math.random() * own.length)]) ?? "#FFFFFF",
      size: look.size * (l.particle === "DUST" ? l.size : 1) * rnd(0.85, 1.15),
    });
  }

  private cloud(l: Layer, x: number, y: number, z: number, n: number, dx: number, dy: number, colour: number, push = 0) {
    for (let i = 0; i < n; i++) this.add(l, x + gauss() * dx, y + gauss() * dy, z + gauss() * dx, colour, push);
  }

  step() {
    const t = this.tick++, dt = 1 / 20;
    if (this.kind === "trail") {
      this.z += SPEED;
      // The plugin draws every second tick.
      if (t % 2 === 0) this.trail(t / 2);
    } else if (this.kind === "arrow") this.arrow(t);
    else if (this.kind !== "tag") {
      const length = this.kind === "win" ? 60 : 20, at = t % (length + 24);
      if (at < length) for (const l of this.layers) shape(l.motion, at, l.amount).forEach((o, i) => this.add(l, o[0], o[1], o[2], at + i));
    }
    for (const p of this.parts) {
      p.age += dt;
      if (p.look.hang && p.age < p.look.hang) continue;
      p.vy -= (p.look.fall ?? 0) * dt;
      p.x += p.vx * dt; p.y += p.vy * dt; p.z += p.vz * dt;
      p.vx *= 0.96; p.vz *= 0.96;
      if (p.look.ground && p.y < 0.03) { p.y = 0.03; p.vx = p.vy = p.vz = 0; }
    }
    this.parts = this.parts.filter((p) => p.age < p.life);
  }

  /** Trails.java's draw. */
  private trail(t: number) {
    const z = this.z, back = z - 0.35;
    this.walked += SPEED * 2;
    const foot = this.walked >= 0.45;
    if (foot) this.walked = 0;
    for (const l of this.layers) {
      const n = l.amount;
      if (l.motion === "BEHIND") this.cloud(l, 0, 0.25, back, n, 0.15, 0.1, t);
      else if (l.motion === "RISE") this.cloud(l, 0, 0.4, back, n, 0.2, 0.25, t);
      else if (l.motion === "FALL") this.cloud(l, 0, 2.3, z, n, 0.45, 0.1, t);
      else if (l.motion === "BURST") this.cloud(l, 0, 0.4, back, n, 0.2, 0.2, t, 1.6);
      else if (l.motion === "DRIFT") this.cloud(l, 0, 0.7, back, n, 0.3, 0.4, t);
      else if (l.motion === "SWIRL") this.cloud(l, 0, 0.9, z, n, 0.3, 0.5, t, 1.2);
      else if (l.motion === "ORBIT") {
        const h = 0.1 + 1.8 * (0.5 + 0.5 * Math.sin(t * 0.18));
        for (let i = 0; i < 2; i++) this.add(l, Math.cos(t * 0.55 + i * Math.PI) * 0.6, h, z + Math.sin(t * 0.55 + i * Math.PI) * 0.6, t);
      } else if (l.motion === "HALO") for (let i = 0; i < 3; i++) this.add(l, Math.cos(t * 0.4 + (i * TAU) / 3) * 0.35, 2.25, z + Math.sin(t * 0.4 + (i * TAU) / 3) * 0.35, t);
      else if (l.motion === "STEPS" && foot) (l.particle === "DUST" ? l.colours : [""]).forEach((_, k) => this.cloud(l, t % 4 < 2 ? 0.15 : -0.15, 0.05, z, Math.max(1, Math.floor(n / 2)), 0.06, 0, k));
    }
  }

  /** Where the arrow is, in a slower flight than in the game, so that there is something to see. */
  private flight(t: number): V {
    const at = (t % 50) / 50;
    return [0, 0.9 + 3.2 * at * (1 - at), -3.4 + at * 7.4];
  }

  private arrow(t: number) {
    const [x, y, z] = this.flight(t);
    if (t % 50 > 42) return;
    for (const l of this.layers) {
      if (l.motion !== "SPIRAL") { const s = l.motion === "CLOUD" ? 0.18 : 0.03; this.cloud(l, x, y, z, l.amount, s, s, t); continue; }
      for (let k = 0; k < l.amount; k++) { const a = t * 0.9 + (k * TAU) / l.amount; this.add(l, x + Math.cos(a) * 0.35, y + Math.sin(a) * 0.35, z, t); }
    }
  }

  draw(g: CanvasRenderingContext2D, w: number, h: number, part: number) {
    const middle: V = [0, this.kind === "arrow" ? 1.3 : 1.15, this.kind === "trail" ? this.z + SPEED * part - 0.9 : 0];
    const zoom = Math.min(h / 3.1, w / (this.kind === "trail" || this.kind === "arrow" ? 5.2 : 3.6)), far = 9, pitch = 0.2;
    const [cs, sn, cp, sp] = [Math.cos(this.turn), Math.sin(this.turn), Math.cos(pitch), Math.sin(pitch)];
    // To the screen: x, y, how near, and the size of a block there.
    const see = (x: number, y: number, z: number) => {
      const px = x - middle[0], py = y - middle[1], pz = z - middle[2];
      const rx = px * cs - pz * sn, rz = px * sn + pz * cs, ry = py * cp - rz * sp, depth = rz * cp + py * sp, f = far / (far - depth);
      return [w / 2 + rx * zoom * f, h / 2 - ry * zoom * f, depth, zoom * f] as const;
    };
    g.imageSmoothingEnabled = false;
    g.clearRect(0, 0, w, h);
    const sky = g.createLinearGradient(0, 0, 0, h);
    sky.addColorStop(0, "#12141C"); sky.addColorStop(1, "#232838");
    g.fillStyle = sky;
    g.fillRect(0, 0, w, h);
    const z0 = Math.floor(middle[2]);
    for (let x = -6; x < 6; x++) for (let z = z0 - 7; z < z0 + 7; z++) {
      const c = [[x, z], [x + 1, z], [x + 1, z + 1], [x, z + 1]].map(([a, b]) => see(a!, 0, b!));
      const off = Math.hypot(x + 0.5, z + 0.5 - middle[2]) / 6.5;
      if (off > 1 || c.some((p) => p[2] > far - 1.5)) continue;
      g.globalAlpha = 1 - off;
      g.fillStyle = (x + z) & 1 ? "#2D3447" : "#333B50";
      g.beginPath(); c.forEach((p, i) => (i ? g.lineTo(p[0], p[1]) : g.moveTo(p[0], p[1]))); g.fill();
    }
    g.globalAlpha = 1;
    const things: { depth: number; draw: () => void }[] = [];
    const box = (corners: V[], colour: string) => {
      const c = corners.map((p) => see(...p)), depth = c.reduce((s, p) => s + p[2], 0) / 8;
      things.push({ depth, draw: () => {
        for (const [f, , light] of FACES) {
          const q = f.map((i) => c[i]!);
          if ((q[1]![0] - q[0]![0]) * (q[2]![1] - q[0]![1]) - (q[1]![1] - q[0]![1]) * (q[2]![0] - q[0]![0]) >= 0) continue;
          g.fillStyle = shade(colour, light);
          g.beginPath(); q.forEach((p, i) => (i ? g.lineTo(p[0], p[1]) : g.moveTo(p[0], p[1]))); g.fill();
        }
      } });
    };
    const signs = [-1, 1].flatMap((x) => [-1, 1].flatMap((y) => [-1, 1].map((z) => [x, y, z] as V)));
    if (this.kind === "arrow") {
      const [x, y, z] = this.flight(this.tick + part);
      if (this.tick % 50 <= 42) box(signs.map(([a, b, c]) => [x + a * 0.03, y + b * 0.03, z + c * 0.4]), "#C9B089");
    } else if (this.kind !== "kill") {
      const z = this.kind === "trail" ? this.z + SPEED * part : 0, swing = this.kind === "trail" ? Math.sin((this.tick + part) * 0.55) * 0.6 : 0;
      for (const b of BODY) {
        const a = swing * b.swing;
        box(signs.map(([sx, sy, sz]) => {
          const py = b.at[1] + sy * b.half[1] - b.pivot, pz = b.at[2] + sz * b.half[2];
          return [(b.at[0] + sx * b.half[0]) * SCALE, (b.pivot + (b.swing ? py * Math.cos(a) - pz * Math.sin(a) : py)) * SCALE, z + (b.swing ? py * Math.sin(a) + pz * Math.cos(a) : pz) * SCALE] as V;
        }), b.colour);
      }
    }
    for (const p of this.parts) {
      const move = p.look.hang && p.age < p.look.hang ? 0 : part / 20;
      const [x, y, depth, block] = see(p.x + p.vx * move, p.y + p.vy * move, p.z + p.vz * move);
      if (depth > far - 1) continue;
      const left = 1 - p.age / p.life, size = p.size * 1.5 * block * (p.look.shrink ? 0.35 + 0.65 * left : 1);
      things.push({ depth, draw: () => { g.globalAlpha = p.look.fade ? Math.min(1, left * 1.6) : 1; const all = pictures(p.name), i = Math.min(all.length - 1, Math.floor((AGING.has(p.name) ? p.age / p.life : p.pick) * all.length)), own = all[i], s = own ? size * 1.15 : size;
        const c = !own ? sprite(p.look, p.colour) : TINTED.has(p.name) ? paint(p.name + i + p.colour, own, p.colour) : own;
        g.drawImage(c, 0, 0, c.width, own ? c.width : c.height, x - s / 2, y - s / 2, s, s); g.globalAlpha = 1; } });
    }
    things.sort((a, b) => a.depth - b.depth).forEach((t) => t.draw());
    return see(0, 2.05, 0);
  }
}
