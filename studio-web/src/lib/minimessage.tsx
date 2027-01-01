// A close drawing of MiniMessage text (the plugin's text format) for previews. Tags it does not know are shown as
// typed, as the game does with a misspelt tag.
import { useBrand, type Brand } from "./brand";
import { PICTURES } from "./pictures";
import { Fragment, type CSSProperties, type ReactNode } from "react";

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
const SILENT = new Set(["click", "hover", "insert", "insertion", "font", "key", "obfuscated", "obf", "rainbow", "transition", "shadow", "!shadow", "!italic", "!bold"]);

type Open = { name: string; style?: CSSProperties; gradient?: string[] };

function colour(name: string, brand: Brand): string | undefined {
  const n = name.toLowerCase();
  return /^#[0-9a-f]{6}$/.test(n) ? n : COLOURS[n] ?? brand.colours[n.replace(/_/g, "-")];
}

/** Splits "a:'b:c':d" at the colons that are not inside quotes. */
function args(tag: string): string[] {
  return (tag.match(/(?:'(?:\\.|[^'])*'|"(?:\\.|[^"])*"|[^:])+/g) ?? []).map((a) => a.replace(/^(['"])(.*)\1$/s, "$2"));
}

function mix(stops: string[], at: number): string {
  const x = at * (stops.length - 1), i = Math.min(stops.length - 2, Math.floor(x)), f = x - i;
  const part = (c: string, k: number) => parseInt(c.slice(1 + 2 * k, 3 + 2 * k), 16);
  return "rgb(" + [0, 1, 2].map((k) => Math.round(part(stops[i], k) * (1 - f) + part(stops[i + 1], k) * f)).join(",") + ")";
}

export function MiniMessage({ text }: { text: string }) {
  const brand = useBrand();
  const out: ReactNode[] = [];
  const open: Open[] = [];
  // Characters under a gradient are coloured once it is known how many there are.
  let gradient: { stops: string[]; depth: number; pieces: { text: string; style: CSSProperties }[] } | null = null;
  const style = () => open.reduce<CSSProperties>((s, o) => ({ ...s, ...o.style, ...(s.textDecoration && o.style?.textDecoration ? { textDecoration: `${s.textDecoration} ${o.style.textDecoration}` } : {}) }), {});
  const flush = () => {
    if (!gradient) return;
    const total = gradient.pieces.reduce((n, p) => n + [...p.text].length, 0);
    let i = 0;
    for (const p of gradient.pieces) out.push(...[...p.text].map((ch) => <span key={out.length + "-" + i} style={{ ...p.style, color: mix(gradient!.stops, total > 1 ? i++ / (total - 1) : 0) }}>{ch}</span>));
    gradient = null;
  };
  const say = (t: string) => {
    if (!t) return;
    if (gradient) gradient.pieces.push({ text: t, style: style() });
    else out.push(<span key={out.length} style={style()}>{t}</span>);
  };
  const close = (to: number) => { open.length = to; if (gradient && gradient.depth > to) flush(); };

  for (const m of text.matchAll(/<(\/?)((?:'(?:\\.|[^'])*'|"(?:\\.|[^"])*"|[^<>'"])+)>|[^<]+|</g)) {
    if (m[2] === undefined) { say(m[0]); continue; }
    const [first = "", ...rest] = args(m[2].trim());
    const name = first.toLowerCase();
    const isColour = name === "color" || name === "colour" || name === "c" ? colour(rest[0] ?? "", brand) : colour(name, brand);
    const own = brand.gradients[name];
    const known = !!isColour || !!own || name === "lang_or" || name === "pic" || name === "role" || name === "coin" || name in STYLES || SILENT.has(name) || name === "gradient" || name === "color" || name === "colour" || name === "c";
    if (name === "newline" || name === "br") say("\n");
    else if (name === "reset") close(0);
    else if (!known) say(m[0]);
    else if (m[1]) {
      for (let i = open.length - 1; i >= 0; i--) if (open[i].name === name) { close(i); break; }
    } else if (name === "lang_or" || name === "coin" || name === "pic" || name === "role") {
      // A picture of the resource pack, or the words when there is no such picture.
      const picture = name === "coin" ? "coin" : name === "role" ? "role_" + (rest[0] ?? "").toLowerCase() : name === "pic" ? (rest[0] ?? "").toLowerCase().replace(/[ -]/g, "_") : (rest[0] ?? "").replace(/^nano\./, "").replace(/\.s$/, "");
      if (PICTURES[picture]) { if (gradient) flush(); out.push(<img key={out.length} src={PICTURES[picture]} alt={(name === "role" ? rest[0] : rest[1]) ?? picture} style={{ height: picture === "coin" ? "1em" : picture === "tab_logo" ? "4.4em" : /^(label|role|tab)_/.test(picture) ? "0.9em" : picture.startsWith("title_") ? "2.15em" : "1.15em", imageRendering: "pixelated" }} className="inline-block w-auto max-w-none align-[-0.2em]" />); }
      else if (name === "role") out.push(<span key={out.length} style={{ ...style(), color: ROLES[(rest[0] ?? "").toLowerCase()] }}>{rest[0] || "-"}</span>);
      else say(rest[1] ?? "");
    } else if (name === "gradient" || own) {
      const stops = own ?? rest.map((r) => colour(r, brand)).filter((c): c is string => !!c);
      if (gradient) flush();
      open.push({ name });
      gradient = { stops: stops.length > 1 ? stops : ["#ffffff", "#000000"], depth: open.length, pieces: [] };
    } else {
      if (isColour && gradient) flush();
      open.push({ name, style: isColour ? { color: isColour } : STYLES[name] });
    }
  }
  flush();
  return <Fragment>{out}</Fragment>;
}

/** The message as a line of chat. */
export function ChatPreview({ text, empty }: { text: string; empty: string }) {
  return (
    <div aria-label="Preview" className="min-h-12 rounded-md border border-input bg-[#0b0d12] px-3 py-2.5 text-[15px] leading-relaxed break-words whitespace-pre-wrap text-white">
      {text.trim() ? <MiniMessage text={text.trim()} /> : <span className="text-faint">{empty}</span>}
    </div>
  );
}
