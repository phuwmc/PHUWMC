// Text in the plugin's format (MiniMessage) as pieces a person can click: words, values, pictures. A change is made in
// the text itself, only where it has to be, so everything else in it stays exactly as it was written.

/** What a tag with text inside it does, or null for a word the plugin fills in, such as <player>. */
export type Wraps = (name: string) => "colour" | "fade" | "look" | "other" | null;
export type Kind = "text" | "word" | "value" | "picture" | "break";
export type Tag = { name: string; args: string[]; kind: NonNullable<ReturnType<Wraps>>; start: number; openEnd: number; closeStart: number; end: number; closed: boolean; parent: number };
/** on: the tags it is inside, outermost first. alone: those with nothing else in them, innermost first. */
export type Piece = { kind: Kind; start: number; end: number; src: string; text: string; on: number[]; alone: number[] };
export type Pieces = { text: string; tags: Tag[]; pieces: Piece[] };
/** A changed text, and where the piece that was changed now starts. */
export type Changed = { text: string; at: number };

const PICTURE = /^(pic|role|coin|lang_or)$/;
const VALUE = /%[a-z][\w:.-]*%/gi;
const TOKEN = /\\[<\\]|<(\/?)((?:'(?:\\.|[^'])*'|"(?:\\.|[^"])*"|[^<>'"])+)>|\n|[^<\\\n]+|[<\\]/g;
export const LOOK: Record<string, string> = { b: "bold", i: "italic", em: "italic", u: "underlined", st: "strikethrough", obf: "obfuscated" };
const look = (name: string) => LOOK[name] ?? name;

/** Splits "a:'b:c':d" at the colons that are not inside quotes. */
export const split = (tag: string) => (tag.match(/(?:'(?:\\.|[^'])*'|"(?:\\.|[^"])*"|[^:])+/g) ?? []).map((a) => (/^(['"]).*\1$/s.test(a) ? a.slice(1, -1).replace(/\\(['"\\])/g, "$1") : a));
export const quote = (s: string) => "'" + s.replace(/[\\']/g, "\\$&") + "'";
/** Typed words, so that a < in them is a < and not a tag. */
export const plain = (s: string) => s.replace(/\\(?=[\\<]|$)|</g, "\\$&");

/** cuts: places a piece may not run across. */
export function pieces(text: string, wraps: Wraps, lines = false, cuts: number[] = []): Pieces {
  const tags: Tag[] = [], out: Piece[] = [];
  let open: number[] = [];
  const close = (to: number, at: number) => { for (const t of open.slice(to)) Object.assign(tags[t], { closeStart: at, end: at }); open = open.slice(0, to); };
  const add = (kind: Kind, start: number, end: number, said: string) => {
    const last = out.at(-1);
    if (kind === "text" && last?.kind === "text" && last.end === start && !cuts.includes(start) && last.on.join() === open.join()) { last.end = end; last.src = text.slice(last.start, end); last.text += said; }
    else out.push({ kind, start, end, src: text.slice(start, end), text: said, on: [...open], alone: [] });
  };
  const words = (start: number, end: number) => {
    let at = start;
    const run = (to: number) => { for (const c of [...cuts.filter((c) => c > at && c < to).sort((a, b) => a - b), to]) { if (c > at) add("text", at, c, text.slice(at, c)); at = c; } };
    for (const v of text.slice(start, end).matchAll(VALUE)) { run(start + v.index); add("value", at, at + v[0].length, v[0]); at += v[0].length; }
    run(end);
  };
  for (const m of text.matchAll(TOKEN)) {
    const s = m.index, e = s + m[0].length;
    if (m[0] === "\n") { if (lines) close(0, s); add("break", s, e, "\n"); continue; }
    if (m[2] === undefined) { if (m[0].length === 2 && m[0][0] === "\\") add("text", s, e, m[0][1]); else words(s, e); continue; }
    const [first = "", ...args] = split(m[2].trim()), name = first.toLowerCase();
    if (!/^[!?#]?[a-z0-9_-]+$/.test(name)) { words(s, e); continue; }
    const kind = wraps(name);
    if (m[1]) {
      const i = open.findLastIndex((t) => tags[t].name === name);
      if (i >= 0) { const t = tags[open[i]]; close(i, s); t.end = e; t.closed = true; } else if (!kind) add("text", s, e, m[0]);
    } else if (name === "reset") close(0, s);
    else if (name === "newline" || name === "br") add("break", s, e, "\n");
    else if (PICTURE.test(name)) add("picture", s, e, m[0]);
    else if (!kind) add("word", s, e, first);
    else { tags.push({ name, args, kind, start: s, openEnd: e, closeStart: text.length, end: text.length, closed: false, parent: open.at(-1) ?? -1 }); open = [...open, tags.length - 1]; }
  }
  close(0, text.length);
  const count = tags.map((_, t) => out.filter((p) => p.on.includes(t)).length);
  for (const p of out) p.alone = p.on.filter((t) => count[t] === 1).reverse();
  return { text, tags, pieces: out };
}

const put = (text: string, start: number, end: number, by: string) => text.slice(0, start) + by + text.slice(end);
/** A tag and all in it. Left open, it is closed: once for each tag of the same name that is still open there. */
const whole = (d: Pieces, t: Tag) => d.text.slice(t.start, t.end) + (t.closed ? "" : `</${t.name}>`.repeat(d.tags.filter((o) => !o.closed && o.name === t.name && o.start >= t.start && o.end === t.end).length));
/** The piece with the tags only it is in. */
function block(d: Pieces, p: Piece) {
  const t = d.tags[p.alone.at(-1) ?? -1];
  return t ? { start: t.start, end: t.end, src: whole(d, t), lead: p.start - t.start, parent: t.parent } : { start: p.start, end: p.end, src: p.src, lead: 0, parent: p.on.at(-1) ?? -1 };
}

export const setWords = (d: Pieces, p: Piece, words: string): Changed => ({ text: put(d.text, p.start, p.end, p.kind === "text" ? plain(words) : words), at: p.start });

/** Takes the piece out, with the tags that were only for it. */
export const remove = (d: Pieces, p: Piece): Changed => { const b = block(d, p); return { text: put(d.text, b.start, b.end, ""), at: b.start }; };

/** Puts new text after a piece (at the end for none). */
export function insert(d: Pieces, p: Piece | undefined, src: string): Changed {
  if (!p) return { text: d.text + src, at: d.text.length };
  const b = block(d, p);
  return { text: put(d.text, b.start, b.end, b.src + src), at: b.start + b.src.length };
}

/** Changes a piece's place with the one before (-1) or after (1) it; null where there is none in the same tags. */
export function move(d: Pieces, p: Piece, by: -1 | 1): Changed | null {
  const b = block(d, p), q = d.pieces[d.pieces.indexOf(p) + by];
  if (!q || (b.parent >= 0 && !q.on.includes(b.parent))) return null;
  const t = d.tags[q.on[b.parent < 0 ? 0 : q.on.indexOf(b.parent) + 1] ?? -1];
  const o = t ? { start: t.start, end: t.end, src: whole(d, t) } : { start: q.start, end: q.end, src: q.src };
  const [x, y] = by < 0 ? [o, b] : [b, o], between = d.text.slice(x.end, y.start);
  return { text: put(d.text, x.start, y.end, y.src + between + x.src), at: x.start + (by < 0 ? 0 : y.src.length + between.length) + b.lead };
}

const isSort = (sort: string) => (t: Tag) => (sort === "colour" ? t.kind === "colour" || t.kind === "fade" : look(t.name.replace(/^!/, "")) === sort);
/** The tag that decides a piece's colour, or its "click", "hover"... */
export const tagOn = (d: Pieces, p: Piece, sort: string): Tag | undefined => d.tags[p.on.findLast((t) => isSort(sort)(d.tags[t])) ?? -1];
const aloneIn = (d: Pieces, p: Piece, sort: string) => d.tags[p.alone.find((t) => isSort(sort)(d.tags[t])) ?? -1];

/** Gives a piece, or some of its letters, a colour or another tag: `tag` is what goes between < and >, "" takes it off. */
export function dress(d: Pieces, p: Piece, sort: string, tag: string, part?: [number, number]): Changed {
  const name = split(tag)[0];
  if (part && p.kind === "text" && (part[0] > 0 || part[1] < p.text.length) && part[1] > part[0]) {
    if (!tag) return { text: d.text, at: p.start };
    const before = plain(p.text.slice(0, part[0]));
    const src = before + `<${tag}>` + plain(p.text.slice(...part)) + `</${name}>` + plain(p.text.slice(part[1]));
    return { text: put(d.text, p.start, p.end, src), at: p.start + before.length + tag.length + 2 };
  }
  const t = aloneIn(d, p, sort);
  if (!t) return tag ? { text: put(d.text, p.start, p.end, `<${tag}>${p.src}</${name}>`), at: p.start + tag.length + 2 } : { text: d.text, at: p.start };
  const open = tag && `<${tag}>`, shut = t.closed ? tag && `</${name}>` : d.text.slice(t.closeStart, t.end);
  return { text: put(put(d.text, t.closeStart, t.end, shut), t.start, t.openEnd, open), at: p.start + open.length - (t.openEnd - t.start) };
}

/** Whether a piece is bold, italic... */
export const has = (d: Pieces, p: Piece, style: string) => { const t = tagOn(d, p, style); return !!t && !t.name.startsWith("!"); };

export function setLook(d: Pieces, p: Piece, style: string, on: boolean, wraps: Wraps, lines = false, part?: [number, number]): Changed {
  const some = part && p.kind === "text" && part[1] > part[0] && (part[0] > 0 || part[1] < p.text.length);
  if (some) return dress(d, p, style, on ? style : "!" + style, part);
  let now: Changed = { text: d.text, at: p.start }, e = d, q = p;
  while (has(e, q, style) !== on && aloneIn(e, q, style)) {
    now = dress(e, q, style, "");
    e = pieces(now.text, wraps, lines);
    q = e.pieces.find((x) => x.start === now.at) ?? e.pieces[0];
  }
  return has(e, q, style) === on ? now : dress(e, q, "-", on ? style : "!" + style);
}
