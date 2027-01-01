// moments.yml: what is in it, moment by moment, and how each one is written back.
import { parseDocument } from "yaml";
import { addEntry, flatten, readSettings, removeEntry, setValue, valueAt, type Path } from "./settings.ts";

export type Moment = { area: string; id: string; key: string; label: string; areaName: string; timer: boolean; mine: Record<string, any>; usual: Record<string, any> };

/** Every moment the plugin ships, with the words of its file for what it is, and what the owner has made of it. */
export function readMoments(own: string, shipped: string): Moment[] {
  const usual = parseDocument(shipped).toJS() ?? {}, doc = parseDocument(own), mine = doc.errors.length ? {} : doc.toJS() ?? {};
  const out: Moment[] = [];
  for (const area of readSettings(shipped)) {
    const about = new Map((area.children ?? []).map((c) => [c.key, c.help.split("\n")[0]]));
    for (const id of Object.keys(usual[area.key] ?? {})) {
      const u = usual[area.key][id];
      if (!u || typeof u !== "object") continue;
      const m = mine?.[area.key]?.[id];
      out.push({ area: area.key, id, key: `${area.key}.${id}`, areaName: area.section, label: about.get(id) || id, timer: "at-seconds" in u, usual: u, mine: m && typeof m === "object" ? m : {} });
    }
  }
  return out;
}

/** What counts now: the owner's, and where that says nothing the shipped one. An own sound does not take the shipped loudness and pitch. */
export function now(m: Moment): Record<string, any> {
  const all = { ...m.usual, ...m.mine };
  if (m.mine.sound !== undefined) for (const k of ["volume", "pitch"]) { if (m.mine[k] === undefined) delete all[k]; }
  return all;
}

/** One value of a moment, written where it is, or as a new line of it. undefined takes it out. */
export function put(text: string, m: Moment, key: string, value: unknown): string {
  const at: Path = [m.area, m.id], path: Path = [...at, key];
  const there = valueAt(text, path) !== undefined;
  if (value === undefined) return there ? removeEntry(text, path) : text;
  if (there) return setValue(text, path, value);
  if (valueAt(text, at) !== undefined) return addEntry(text, at, key, value);
  return valueAt(text, [m.area]) !== undefined ? addEntry(text, [m.area], m.id, { [key]: value }) : setValue(text, path, value);
}

export type Sounding = { sound: string; volume: number; pitch: number; delay: number };
/** One sound is a name with its loudness and pitch beside it; several are a list. */
export function putSounds(text: string, m: Moment, notes: Sounding[]): string {
  if (notes.length > 1 || (notes.length === 1 && notes[0].delay > 0)) {
    let t = put(text, m, "sound", notes.map((n) => ({ sound: n.sound, volume: n.volume, pitch: n.pitch, "delay-ticks": n.delay })));
    for (const k of ["volume", "pitch"]) t = put(t, m, k, undefined);
    return t;
  }
  let t = put(text, m, "sound", notes[0]?.sound ?? "");
  if (notes.length) { t = put(t, m, "volume", notes[0].volume); t = put(t, m, "pitch", notes[0].pitch); }
  return t;
}

export const changedFrom = (m: Moment) => Object.keys(m.mine).some((k) => JSON.stringify(m.mine[k]) !== JSON.stringify(m.usual[k]));

/** As shipped again: what the shipped one has is written, what it does not have goes. */
export function putBack(text: string, m: Moment): string {
  let t = text;
  for (const k of Object.keys(m.mine)) if (!(k in m.usual)) t = put(t, m, k, undefined);
  for (const [k, v] of Object.entries(m.usual)) if (JSON.stringify(m.mine[k]) !== JSON.stringify(v) && k in m.mine) t = put(t, m, k, v);
  if (m.mine.sound !== undefined || "volume" in m.mine || "pitch" in m.mine) for (const k of ["sound", "volume", "pitch"]) if (k in m.usual) t = put(t, m, k, m.usual[k]);
  return t;
}

export type Heard = { file: string; path: string; label: string; help: string; value: string };
const SOUND = /^(minecraft:|[a-z0-9_]+:)?[a-z0-9_]+(\.[a-z0-9_]+)+$/;
/** Every other setting that is a sound, in all files. */
export function otherSounds(files: { path: string; text: string; name: string }[], nameOf: (k: string) => string): Heard[] {
  return files.filter((f) => f.path !== "moments.yml" && f.path !== "messages.yml").flatMap((f) => flatten(readSettings(f.text)).flatMap((s) => {
    if (s.kind === "group" || !s.path.some((p) => /sound/i.test(String(p)))) return [];
    const list = Array.isArray(s.value) ? s.value : [s.value];
    const names = list.map((x) => (x && typeof x === "object" ? String((x as any).sound ?? "") : typeof x === "string" ? x : "")).filter((x) => SOUND.test(x));
    if (!names.length && !(Array.isArray(s.value) && s.value.length === 0) && s.value !== "") return [];
    return [{ file: f.path, path: s.path.join("."), label: `${f.name}: ${s.path.map((p) => nameOf(String(p))).join(", ")}`, help: s.help.split("\n")[0], value: names.join(", ") }];
  }));
}
