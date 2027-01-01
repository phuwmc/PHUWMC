// A close drawing of MiniMessage text (the plugin's text format) for previews. Tags it does not know are shown as
// typed, as the game does with a misspelt tag.
import { useBrand, type Brand } from "./brand";
import { useMinecraft } from "./minecraft";
import { PICTURES } from "./pictures";
import { has, pieces, split, tagOn, type Piece, type Pieces, type Tag, type Wraps } from "./pieces";
import { type CSSProperties, type ReactNode } from "react";

const COLOURS: Record<string, string> = {
  black: "#000000", dark_blue: "#0000AA", dark_green: "#00AA00", dark_aqua: "#00AAAA", dark_red: "#AA0000", dark_purple: "#AA00AA", gold: "#FFAA00",
  gray: "#AAAAAA", grey: "#AAAAAA", dark_gray: "#555555", dark_grey: "#555555", blue: "#5555FF", green: "#55FF55", aqua: "#55FFFF", red: "#FF5555",
  light_purple: "#FF55FF", yellow: "#FFFF55", white: "#FFFFFF",
};
const STYLES: Record<string, CSSProperties> = {
  bold: { fontWeight: 700 }, b: { fontWeight: 700 }, italic: { fontStyle: "italic" }, i: { fontStyle: "italic" }, em: { fontStyle: "italic" },
  underlined: { textDecoration: "underline" }, u: { textDecoration: "underline" }, strikethrough: { textDecoration: "line-through" }, st: { textDecoration: "line-through" },
};
// Teams and roles, with the colour of their word for a player without the resource pack (Pictures.java).
const ROLES: Record<string, string> = Object.fromEntries([["#FF6B6B", "red hunter murderer seeker saboteur"], ["#6BA8FF", "blue detective"], ["#5BE37D", "runner hider innocent personnel"]].flatMap(([c, names]) => names.split(" ").map((n) => [n, c])));
const OTHER = new Set(["click", "hover", "insert", "insertion", "font", "shadow", "!shadow"]);
const RAINBOW = ["#FF5555", "#FFFF55", "#55FF55", "#55FFFF", "#5555FF", "#FF55FF", "#FF5555"];

export function colour(name: string, brand: Brand): string | undefined {
  const n = name.toLowerCase();
  return /^#[0-9a-f]{6}$/.test(n) ? n : COLOURS[n] ?? brand.colours[n.replace(/_/g, "-")];
}

/** What a tag of the plugin's format does, with this network's own colours. */
export const wrapsOf = (brand: Brand): Wraps => (name) =>
  name in brand.gradients || name === "gradient" || name === "rainbow" || name === "transition" ? "fade" : name === "c" || name === "color" || name === "colour" || colour(name, brand) ? "colour"
    : name.replace(/^!/, "") in STYLES || /^!?obf(uscated)?$/.test(name) ? "look" : OTHER.has(name) ? "other" : null;

/** The colours of a colour tag: one, or several for a fade. */
export function coloursOf(t: Tag | undefined, brand: Brand): string[] {
  if (!t) return [];
  if (t.kind === "colour") return [colour(/^c(olou?r)?$/.test(t.name) ? t.args[0] ?? "" : t.name, brand) ?? "#ffffff"];
  const stops = t.name === "rainbow" ? RAINBOW : brand.gradients[t.name] ?? t.args.map((a) => colour(a, brand)).filter((c): c is string => !!c);
  return stops.length > 1 ? stops : ["#ffffff", "#000000"];
}

export function mix(stops: string[], at: number): string {
  const x = at * (stops.length - 1), i = Math.min(stops.length - 2, Math.floor(x)), f = x - i;
  const part = (c: string, k: number) => parseInt(c.slice(1 + 2 * k, 3 + 2 * k), 16);
  return "rgb(" + [0, 1, 2].map((k) => Math.round(part(stops[i], k) * (1 - f) + part(stops[i + 1], k) * f)).join(",") + ")";
}

/** Draws each piece. said: what stands in for a value or a word the plugin fills in. */
export function drawn(d: Pieces, brand: Brand, said: (p: Piece) => string = (p) => p.src): ReactNode[] {
  const letters = (p: Piece) => (p.kind === "text" ? [...p.text] : p.kind === "word" || p.kind === "value" ? [...said(p).replace(/<[^>]*>/g, "")] : []);
  return d.pieces.map((p, i) => {
    const style: CSSProperties = {}, by = tagOn(d, p, "colour"), stops = coloursOf(by, brand);
    if (has(d, p, "bold")) style.fontWeight = 700;
    if (has(d, p, "italic")) style.fontStyle = "italic";
    const lines = [has(d, p, "underlined") && "underline", has(d, p, "strikethrough") && "line-through"].filter(Boolean);
    if (lines.length) style.textDecoration = lines.join(" ");
    if (stops.length === 1) style.color = stops[0];
    if (p.kind === "break") return <span key={i}>{"\n"}</span>;
    if (p.kind === "picture") return <span key={i} style={style}>{picture(p.src)}</span>;
    const text = p.kind === "text" ? p.text : said(p);
    if (stops.length < 2 || /<[^>]+>/.test(text) && p.kind !== "text") return <span key={i} style={style}>{p.kind === "value" && /<[^>]+>/.test(text) ? <MiniMessage text={text} /> : text}</span>;
    // A fade runs over all the letters in its tag.
    const t = d.tags.indexOf(by!), inside = d.pieces.filter((q) => q.on.includes(t)), total = inside.reduce((n, q) => n + letters(q).length, 0);
    const before = inside.slice(0, inside.indexOf(p)).reduce((n, q) => n + letters(q).length, 0);
    return <span key={i} style={style}>{[...text].map((ch, k) => <span key={k} style={{ color: mix(stops, total > 1 ? (before + k) / (total - 1) : 0) }}>{ch}</span>)}</span>;
  });
}

/** A picture of the resource pack, or the words when there is no such picture. */
function picture(src: string): ReactNode {
  const [name, ...rest] = split(src.slice(1, -1)).map((x, i) => (i ? x : x.toLowerCase())), what = rest[0] ?? "";
  const id = name === "coin" ? "coin" : name === "role" ? "role_" + what.toLowerCase() : name === "pic" ? what.toLowerCase().replace(/[ -]/g, "_") : what.replace(/^nano\./, "").replace(/\.s$/, "");
  // As high, and as far over the line, as pack/build.py has them.
  const [high, up] = id === "coin" ? [8, 7] : id.startsWith("title_") ? [17, 7] : id === "tab_logo" ? [35, 2] : /^(label|role|tab)_/.test(id) ? [7, 7] : [9, 8];
  if (PICTURES[id]) return <img src={PICTURES[id]} alt={(name === "role" ? what : rest[1]) ?? id} style={{ height: high / 8 + "em", verticalAlign: (up - high) / 8 + "em", imageRendering: id === "tab_logo" ? "auto" : "pixelated" }} className="inline-block w-auto max-w-none" />;
  return name === "role" ? <span style={{ color: ROLES[what.toLowerCase()] }}>{what || "-"}</span> : rest[1] ?? "";
}

/** word: what stands in for a word the plugin fills in; without it <player> is shown as it is written. */
export function MiniMessage({ text, word }: { text: string; word?: (p: Piece) => string }) {
  const brand = useBrand();
  useMinecraft();
  return <span className="mc">{drawn(pieces(text, wrapsOf(brand)), brand, word && ((p) => (p.kind === "word" ? word(p) : p.src)))}</span>;
}

/** The message as a line of chat. */
export function ChatPreview({ text, empty }: { text: string; empty: string }) {
  return (
    <div aria-label="Preview" className="min-h-12 rounded-md border border-input bg-[#0b0d12] px-3 py-2.5 text-[15px] leading-relaxed break-words whitespace-pre-wrap text-white">
      {text.trim() ? <MiniMessage text={text.trim()} /> : <span className="text-faint">{empty}</span>}
    </div>
  );
}
