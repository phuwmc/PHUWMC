// Where each colour is used: the network's own by name (<primary>), and every other by its number (#AB12CD).
import { flatten, nameOf, readSettings } from "./settings.ts";

export type Use = { file: string; path: string; label: string; text: string; to: string };
const HEX = /#[0-9a-f]{6}(?![0-9a-f])/gi;
const texts = (v: unknown): string[] => (typeof v === "string" ? [v] : Array.isArray(v) ? v.flatMap(texts) : v && typeof v === "object" ? Object.values(v).flatMap(texts) : []);

/** The page on which a setting is changed most easily. */
export function pageFor(file: string, dots: string): string {
  const parts = dots.split(".");
  if (file === "messages.yml") return "communication/messages/" + dots.replace(/\.text$/, "");
  if (file === "moments.yml" && parts.length > 2) return "appearance/moments/" + parts.slice(0, 2).join(".");
  if (file === "ranks.yml" && parts[0] === "ranks") return "ranks/" + parts[1];
  return `configuration/${file}?${encodeURIComponent(dots)}`;
}

/** names: the colours and fades of branding.yml. A fade made of a named colour uses it too, and that is in branding.yml itself. */
export function uses(files: { path: string; text: string; name: string }[], names: string[]): Map<string, Use[]> {
  const out = new Map<string, Use[]>(), own = new Set(names);
  const add = (k: string, u: Use) => { const l = out.get(k); if (!l) out.set(k, [u]); else if (l.at(-1)!.path !== u.path || l.at(-1)!.file !== u.file) l.push(u); };
  for (const f of files) for (const s of flatten(readSettings(f.text))) {
    if (s.kind === "group" || (f.path === "branding.yml" && s.path[0] === "colors")) continue;
    for (const text of texts(s.value)) {
      const dots = s.path.join("."), use: Use = { file: f.path, path: dots, label: `${f.name}: ${s.path.map((p) => nameOf(String(p))).join(", ")}`, text, to: pageFor(f.path, dots) };
      for (const hex of new Set([...text.matchAll(HEX)].map((m) => m[0].toUpperCase()))) add(hex, use);
      const said = new Set<string>();
      for (const [, tag] of text.matchAll(/<([^<>/]+)>/g)) for (const word of tag.split(":")) { const n = word.toLowerCase().replace(/_/g, "-"); if (own.has(n)) said.add(n); }
      if (f.path === "branding.yml" && own.has(text.toLowerCase())) said.add(text.toLowerCase());
      said.forEach((n) => add(n, use));
    }
  }
  return out;
}
