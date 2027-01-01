// Colours for a settings file as text: what each part of a line is. It only colours; the yaml package decides what is right.
import { parseDocument } from "yaml";
export type Part = [kind: "" | "key" | "text" | "value" | "comment" | "mark", text: string];

export function partsOf(line: string): Part[] {
  const out: Part[] = [], head = /^(\s*(?:- )*)([^\s#"'{[\-][^:#"]*|"[^"]*"|'[^']*')(:)(?=\s|$)/.exec(line);
  let i = 0;
  if (head) { if (head[1]) out.push(["mark", head[1]]); out.push(["key", head[2]], ["mark", ":"]); i = head[0].length; }
  const rest = line.slice(i), word = /(\s+#.*$|^\s*#.*$)|("(?:\\.|[^"\\])*"?|'(?:''|[^'])*'?)|(\b(?:true|false|null)\b|(?<![\w.#-])-?\d+(?:\.\d+)?(?![\w.]))|([[\]{},]|^\s*-\s)/g;
  let at = 0;
  for (const m of rest.matchAll(word)) {
    if (m.index > at) out.push(["", rest.slice(at, m.index)]);
    out.push([m[1] ? "comment" : m[2] ? "text" : m[3] ? "value" : "mark", m[0]]);
    at = m.index + m[0].length;
  }
  if (at < rest.length) out.push(["", rest.slice(at)]);
  return out;
}

/** Where words are in a text, without minding capitals. */
export function found(text: string, what: string): number[] {
  const out: number[] = [], t = text.toLowerCase(), w = what.toLowerCase();
  for (let i = w ? t.indexOf(w) : -1; i >= 0 && out.length < 5000; i = t.indexOf(w, i + w.length)) out.push(i);
  return out;
}
export const lineOf = (text: string, at: number) => { let n = 0; for (let i = text.indexOf("\n"); i >= 0 && i < at; i = text.indexOf("\n", i + 1)) n++; return n; };

// ---- Changing whole lines ----
/** What stands from `from` to `to` becomes `text`, and then `select` is marked. */
export type Edit = { from: number; to: number; text: string; select: [number, number] };
/** The whole lines that hold what is marked. One whose very start is the end of the mark is not meant. */
function block(t: string, a: number, b: number): [number, number] {
  const from = t.lastIndexOf("\n", a - 1) + 1, last = b > a && t[b - 1] === "\n" ? b - 1 : b, end = t.indexOf("\n", last);
  return [from, end < 0 ? t.length : end];
}
const each = (how: (lines: string[]) => string[]) => (t: string, a: number, b: number): Edit | null => {
  const [from, to] = block(t, a, b), was = t.slice(from, to), lines = was.split("\n"), next = how(lines), text = next.join("\n");
  if (text === was) return null;
  // One line keeps the cursor where it was in its words; several stay marked.
  const by = next[0].length - lines[0].length;
  return { from, to, text, select: a === b ? [Math.max(from, a + by), Math.max(from, a + by)] : [lines.length > 1 ? from : Math.max(from, a + by), lines.length > 1 ? from + text.length : Math.max(from, b + by)] };
};
export const indent = each((l) => l.map((x) => (x.trim() || l.length === 1 ? "  " + x : x)));
export const outdent = each((l) => l.map((x) => x.replace(/^( {1,2}|\t)/, "")));
/** # before every line, as far in as the line that is the least far in; or away, when all have it. */
export const comment = each((l) => {
  const full = l.filter((x) => x.trim());
  if (full.length && full.every((x) => /^\s*#/.test(x))) return l.map((x) => x.replace(/^(\s*)# ?/, "$1"));
  const deep = Math.min(...(full.length ? full : [""]).map((x) => /^\s*/.exec(x)![0].length));
  return l.map((x) => (x.trim() || !full.length ? x.slice(0, deep) + "# " + x.slice(deep) : x));
});
/** The lines go up (-1) or down (1) past the next one, or are written once more under themselves (0). */
export function moveLines(t: string, a: number, b: number, way: -1 | 0 | 1): Edit | null {
  const [from, to] = block(t, a, b), mine = t.slice(from, to);
  if (way === 0) return { from: to, to, text: "\n" + mine, select: [a + mine.length + 1, b + mine.length + 1] };
  if (way < 0) { if (from === 0) return null; const up = t.lastIndexOf("\n", from - 2) + 1, other = t.slice(up, from - 1); return { from: up, to, text: mine + "\n" + other, select: [a - other.length - 1, b - other.length - 1] }; }
  if (to >= t.length) return null;
  const end = t.indexOf("\n", to + 1), down = end < 0 ? t.length : end, other = t.slice(to + 1, down);
  return { from, to: down, text: other + "\n" + mine, select: [a + other.length + 1, b + other.length + 1] };
}
/** Tabs become spaces, and spaces nobody sees at the end of a line go; only when the file still says the same. */
export function tidy(text: string): string {
  const next = text.split("\n").map((l) => l.replace(/^[ \t\u00a0]+/, (m) => m.replace(/\t/g, "  ").replace(/\u00a0/g, " ")).replace(/[ \t]+$/, "")).join("\n").replace(/\n+$/, "\n");
  const was = parseDocument(text), is = parseDocument(next);
  return is.errors.length > was.errors.length || (!was.errors.length && JSON.stringify(was.toJS()) !== JSON.stringify(is.toJS())) ? text : next;
}
