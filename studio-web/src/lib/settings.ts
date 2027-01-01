// Reads a settings file into something a form can show, and changes one value in it without touching the rest.
import { isMap, isScalar, isSeq, parseDocument, stringify, type Pair, type Scalar, type YAMLMap } from "yaml";

export type Path = (string | number)[];
export type Kind = "toggle" | "number" | "colour" | "text" | "list" | "group" | "raw";
export type Setting = { path: Path; key: string; kind: Kind; value: unknown; help: string; section: string; children?: Setting[] };

const HEX = /^#[0-9a-fA-F]{6}$/;
const RULE = /^\s*[-=]{4,}\s*(.*?)\s*[-=]{4,}\s*$/;
const LINE = /^\s*[-=]{4,}\s*$/;

/** The comment above a setting: its last paragraph is about the setting, a "---- Title ----" line starts a section. */
export function readComment(comment: string | null | undefined): { section: string; help: string } {
  if (!comment) return { section: "", help: "" };
  const paragraphs = comment.split(/\n[ \t]*\n/);
  let section = "";
  for (const line of comment.split("\n")) {
    const m = RULE.exec(line);
    if (m?.[1]) section = m[1];
  }
  const help = unwrap(paragraphs[paragraphs.length - 1].split("\n").filter((l) => !RULE.test(l) && !LINE.test(l)));
  return { section, help };
}

/** Comments are wrapped for a text editor; a full line runs on into the next, a list or an indented line does not. */
function unwrap(lines: string[]): string {
  let out = "";
  let full = false;
  for (const raw of lines) {
    const line = raw.replace(/^ /, "");
    const own = !line.trim() || /^(\s{2,}|[-*/•]|true\b|false\b)/.test(line);
    out += !out ? line.trim() : (full && !own ? " " : "\n") + line.trim();
    full = line.length > 60;
  }
  return out.trim();
}

function kindOf(node: unknown): Kind {
  if (isMap(node)) return node.items.length ? "group" : "raw";
  if (isSeq(node)) return node.items.every((i) => isScalar(i)) ? "list" : "raw";
  const v = (node as Scalar | null)?.value;
  if (typeof v === "boolean") return "toggle";
  if (typeof v === "number") return "number";
  if (typeof v === "string") return HEX.test(v) ? "colour" : "text";
  return "raw";
}

function walk(map: YAMLMap, base: Path, firstOwn: string | null | undefined, helpFrom: Map<string, string>): Setting[] {
  return (map.items as Pair<Scalar, any>[]).map((pair, i) => {
    const key = String(pair.key?.value ?? pair.key);
    const path = [...base, isScalar(pair.key) ? (pair.key.value as string | number) : key];
    const { section, help } = readComment(pair.key?.commentBefore ?? (i === 0 ? firstOwn : null));
    const beside = isScalar(pair.value) ? (pair.value.comment ?? "").trim() : "";
    const kind = kindOf(pair.value);
    return {
      path, key, kind, section,
      help: help || beside || helpFrom.get(JSON.stringify(path)) || "",
      value: kind === "group" ? undefined : pair.value?.toJSON ? pair.value.toJSON() : null,
      children: kind === "group" ? walk(pair.value, path, pair.value.commentBefore, helpFrom) : undefined,
    };
  });
}

/** Every setting of a file. `shipped` is the file as PHUWMC ships it: it fills in descriptions a server's copy lost. */
export function readSettings(text: string, shipped?: string): Setting[] {
  const helpFrom = new Map<string, string>();
  if (shipped) {
    const collect = (list: Setting[]) => list.forEach((s) => { if (s.help) helpFrom.set(JSON.stringify(s.path), s.help); if (s.children) collect(s.children); });
    collect(readSettings(shipped));
  }
  const doc = parseDocument(text);
  return isMap(doc.contents) ? walk(doc.contents as YAMLMap, [], doc.contents.commentBefore ?? doc.commentBefore, helpFrom) : [];
}

export function flatten(list: Setting[]): Setting[] {
  return list.flatMap((s) => (s.children ? [s, ...flatten(s.children)] : [s]));
}

export function valueAt(text: string, path: Path): unknown {
  const node = parseDocument(text).getIn(path);
  return (node as any)?.toJSON ? (node as any).toJSON() : node;
}

const written = (value: unknown) => (typeof value === "string" ? JSON.stringify(value) : String(value));
const same = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b);

/**
 * The file with one value changed. Only that value's own characters are replaced, so comments, quotes and spacing
 * everywhere else stay exactly as they were. Anything that would not read back as meant falls back to the YAML writer.
 */
export function setValue(text: string, path: Path, value: unknown): string {
  const doc = parseDocument(text);
  const node: any = doc.getIn(path, true);
  const wanted = parseDocument(text);
  wanted.setIn(path, value);
  const goal = wanted.toJS();
  const range = node?.range as [number, number, number] | undefined;
  if (range && isScalar(node) && !Array.isArray(value)) {
    const next = text.slice(0, range[0]) + written(value) + text.slice(range[1]);
    const check = parseDocument(next);
    if (!check.errors.length && same(check.toJS(), goal)) return next;
  }
  if (range && isSeq(node) && Array.isArray(value)) {
    let next = "";
    if (node.flow || value.length === 0) {
      const tail = node.flow ? range[1] : range[1] - (/\s*$/.exec(text.slice(range[0], range[1]))?.[0].length ?? 0);
      next = text.slice(0, range[0]) + "[" + value.map(written).join(", ") + "]" + text.slice(tail);
    } else {
      const body = text.slice(range[0], range[1]);
      if (!/^\s*#/m.test(body)) {
        const indent = " ".repeat(range[0] - (text.lastIndexOf("\n", range[0] - 1) + 1));
        next = text.slice(0, range[0]) + value.map((v) => "- " + written(v)).join("\n" + indent) + text.slice(range[1] - (/\s*$/.exec(body)?.[0].length ?? 0));
      }
    }
    if (next) {
      const check = parseDocument(next);
      if (!check.errors.length && same(check.toJS(), goal)) return next;
    }
  }
  return wanted.toString({ lineWidth: 0 });
}

/** The file with one more entry at the end of a section. Everything else stays as it was. */
export function addEntry(text: string, parent: Path, key: string, value: unknown): string {
  const wanted = parseDocument(text);
  wanted.setIn([...parent, key], value);
  const goal = wanted.toJS();
  const map: any = parseDocument(text).getIn(parent, true);
  const last = isMap(map) && !(map as YAMLMap).flow ? (map.items as Pair<any, any>[]).at(-1) : undefined;
  if (last && !map.has(key)) {
    const from: number = last.key.range[0], indent = " ".repeat(from - (text.lastIndexOf("\n", from - 1) + 1));
    const to = Math.max(last.key.range[1] + 1, last.value?.range?.[1] ?? 0);
    // The end of the last line that belongs to the entry before.
    const body = text.slice(0, to).replace(/\s+$/, ""), eol = text.indexOf("\n", body.length), at = eol < 0 ? text.length : eol;
    const own = stringify({ [key]: value }, { lineWidth: 0, defaultStringType: "QUOTE_DOUBLE", defaultKeyType: "PLAIN" }).trimEnd().split("\n").map((l) => indent + l).join("\n");
    const next = text.slice(0, at) + "\n" + own + text.slice(at);
    const check = parseDocument(next);
    if (!check.errors.length && same(check.toJS(), goal)) return next;
  }
  return wanted.toString({ lineWidth: 0 });
}

/** A value written wherever it belongs: changed where it is, or as a new entry of a section. undefined takes it out. */
export function putValue(text: string, path: Path, value: unknown): string {
  const there = valueAt(text, path) !== undefined;
  if (value === undefined) return there ? removeEntry(text, path) : text;
  if (there) return setValue(text, path, value);
  const parent = path.slice(0, -1);
  return parent.length === 0 || (valueAt(text, parent) ?? undefined) !== undefined ? addEntry(text, parent, String(path.at(-1)), value) : setValue(text, path, value);
}

/** The file without one entry, its own comment included. */
export function removeEntry(text: string, path: Path): string {
  const wanted = parseDocument(text);
  wanted.deleteIn(path);
  const goal = wanted.toJS();
  const parent: any = path.length > 1 ? parseDocument(text).getIn(path.slice(0, -1), true) : parseDocument(text).contents;
  const pair = isMap(parent) && !(parent as YAMLMap).flow ? (parent.items as Pair<any, any>[]).find((p) => String(p.key?.value ?? p.key) === String(path.at(-1))) : undefined;
  if (pair && parent.items.length > 1) {
    const start = text.lastIndexOf("\n", (pair.key as any).range[0] - 1) + 1;
    const body = text.slice(0, Math.max((pair.key as any).range[1] + 1, (pair.value as any)?.range?.[1] ?? 0)).replace(/\s+$/, ""), eol = text.indexOf("\n", body.length);
    const next = text.slice(0, start) + (eol < 0 ? "" : text.slice(eol + 1));
    const check = parseDocument(next);
    if (!check.errors.length && same(check.toJS(), goal)) return next;
  }
  return wanted.toString({ lineWidth: 0 });
}

export type Difference = { path: Path; name: string; from: unknown; to: unknown };

/** What differs between two versions of a file, setting by setting. undefined: it was not there. */
export function differences(before: string, after: string): Difference[] {
  const read = (t: string) => new Map(flatten(readSettings(t)).filter((s) => s.kind !== "group").map((s) => [JSON.stringify(s.path), s]));
  const a = read(before), b = read(after), out: Difference[] = [];
  for (const [k, s] of a) if (!same(s.value, b.get(k)?.value)) out.push({ path: s.path, name: placeOf(s.path), from: s.value, to: b.get(k)?.value });
  for (const [k, s] of b) if (!a.has(k)) out.push({ path: s.path, name: placeOf(s.path), from: undefined, to: s.value });
  return out;
}

/** "rewards > win > coins" as a person would say it. */
export const placeOf = (path: Path) => path.map((p) => (typeof p === "number" ? String(p + 1) : nameOf(p))).join(" / ");

/**
 * The file as it is now with one earlier change taken back, and nothing else: what was changed since then stays.
 * Null when that can't be told apart: something in it was changed again later.
 */
export function takeBack(now: string, before: string, after: string): string | null {
  if (now === after) return before;
  let out = now;
  // A whole entry that came or went counts as one: its highest part that is on one side only.
  const root = (path: Path, without: string) => { for (let i = 1; i < path.length; i++) if (valueAt(without, path.slice(0, i)) === undefined) return path.slice(0, i); return path; };
  const done = new Set<string>();
  for (const d of differences(before, after)) {
    if (d.from !== undefined && d.to !== undefined) {
      if (!same(valueAt(now, d.path), d.to)) return null;
      out = setValue(out, d.path, d.from);
      continue;
    }
    const added = d.from === undefined, path = root(d.path, added ? before : after), key = JSON.stringify(path);
    if (done.has(key)) continue;
    done.add(key);
    if (added ? !same(valueAt(now, path), valueAt(after, path)) : valueAt(now, path) !== undefined || (path.length > 1 && valueAt(now, path.slice(0, -1)) === undefined)) return null;
    out = added ? removeEntry(out, path) : addEntry(out, path.slice(0, -1), String(path.at(-1)), valueAt(before, path));
  }
  return out === now ? null : out;
}

/** "auto-afk-minutes" as a person would say it. */
export function nameOf(key: string): string {
  const s = key.replace(/[-_]+/g, " ").trim();
  return s ? (s[0].toUpperCase() + s.slice(1)).replace(/\b(afk|xp|hud|npc|gui|motd|pvp|tps|id|url)\b/gi, (w) => w.toUpperCase()) : key;
}
