// Minecraft's own letters, items and particles, which the Studio's server fetched from Mojang. Until they are here (or
// when they can't be had) previews use ordinary letters, as before.
import { useEffect, useState, useSyncExternalStore } from "react";
import { fromHex, fromPicture, makeFont, type Glyph } from "./pixel-font";

export type Model = { parent?: string; textures?: Record<string, string | { sprite: string }>; elements?: Box[]; display?: { gui?: { rotation?: number[]; translation?: number[]; scale?: number[] } }; gui_light?: string };
export type Box = { from: number[]; to: number[]; faces: Record<string, { texture: string; uv?: number[]; rotation?: number; tintindex?: number }>; rotation?: { origin: number[]; axis?: string; angle?: number; x?: number; y?: number; z?: number } };
export type Files = { at: string; items: Record<string, { model: any }>; models: Record<string, Model>; particles: Record<string, { textures?: string[] }> };

let files: Files | null = null, started = false;
const listeners = new Set<() => void>();
export const minecraft = () => files;
/** The game's pictures, once they are there. */
export function useMinecraft(): Files | null {
  useEffect(() => { start(); }, []);
  return useSyncExternalStore((l) => { listeners.add(l); return () => listeners.delete(l); }, () => files);
}

async function start() {
  if (started) return;
  started = true;
  try {
    for (let i = 0; i < 60; i++) {
      const r = await fetch("/api/minecraft", { headers: { "X-Studio": "1" } });
      if (!r.ok) break;
      const s = await r.json() as { ready: boolean; at: string; problem: string };
      if (s.ready) { await load(s.at); return; }
      if (s.problem) return;
      await new Promise((done) => setTimeout(done, 2000));
    }
  } catch { /* ordinary letters, as before */ }
  started = false;
}

async function load(at: string) {
  const [own, all] = await Promise.all([letters(at), fetch(at + "models.json").then((r) => r.json())]);
  for (const bold of [false, true]) document.fonts.add(await new FontFace("Minecraft", makeFont("Minecraft", own, bold), { weight: bold ? "700" : "400" }).load());
  files = { at, ...all };
  document.documentElement.dataset.minecraft = "";
  listeners.forEach((l) => l());
}

const pictures = new Map<string, Promise<HTMLCanvasElement | null>>();
/** One of the game's pictures, such as "item/compass"; null when there is none of that name. */
export function texture(name: string, at = files?.at ?? ""): Promise<HTMLCanvasElement | null> {
  const key = at + name;
  let p = pictures.get(key);
  if (!p) pictures.set(key, p = new Promise((done) => {
    const i = new Image();
    i.onload = () => { const c = document.createElement("canvas"); c.width = i.naturalWidth; c.height = i.naturalHeight; c.getContext("2d", { willReadFrequently: true })!.drawImage(i, 0, 0); done(c); };
    i.onerror = () => done(null);
    i.src = `${at}textures/${name}.png`;
  }));
  return p;
}

async function letters(at: string): Promise<Glyph[]> {
  const out = new Map<number, Glyph>([[32, { code: 32, rows: [], size: 1, top: 0, wide: 4 }], [0x200c, { code: 0x200c, rows: [], size: 1, top: 0, wide: 0 }], [0xa0, { code: 0xa0, rows: [], size: 1, top: 0, wide: 4 }]]);
  const own = await fetch(at + "font/include/default.json").then((r) => r.json()) as { providers: { type: string; file: string; height?: number; ascent: number; chars: string[] }[] };
  for (const p of own.providers) {
    if (p.type !== "bitmap") continue;
    const c = await texture(p.file.replace(/^minecraft:|\.png$/g, ""), at);
    if (!c) continue;
    const pixels = c.getContext("2d")!.getImageData(0, 0, c.width, c.height).data, rows = p.chars.map((r) => [...r]), w = c.width / rows[0].length, h = c.height / rows.length;
    rows.forEach((row, y) => row.forEach((ch, x) => {
      const code = ch.codePointAt(0)!;
      if (code && !out.has(code)) out.set(code, fromPicture(code, (a, b) => pixels[((y * h + b) * c.width + x * w + a) * 4 + 3] > 0, w, h, p.height ?? 8, p.ascent));
    }));
  }
  for (const l of (await fetch(at + "symbols.txt").then((r) => r.text())).split("\n")) { const g = l ? fromHex(l) : null; if (g && !out.has(g.code)) out.set(g.code, g); }
  return [...out.values()];
}

const SMALL = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ";
/** The small capitals the plugin itself uses (SmallCaps.java). */
export const small = (s: string) => s.replace(/[a-z]/gi, (c) => SMALL[c.toLowerCase().charCodeAt(0) - 97]);
export const normal = (s: string) => s.replace(new RegExp(`[${SMALL.replace("x", "")}]`, "g"), (c) => String.fromCharCode(97 + SMALL.indexOf(c)));
export const isSmall = (s: string) => normal(s) !== s && !/[a-wyz]/i.test(s);

/** What `draw` makes, as an address for a picture; "" while it is made or when it can't be. */
export function useDrawn(key: string, draw: (f: Files) => Promise<string>): string {
  const f = useMinecraft(), [made, setMade] = useState({ key: "", url: "" });
  useEffect(() => { let gone = false; if (f && key) draw(f).catch(() => "").then((url) => { if (!gone) setMade({ key, url }); }); return () => { gone = true; }; }, [f, key]);
  return made.key === key ? made.url : "";
}
