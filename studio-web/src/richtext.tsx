// A text box for anything players read: buttons for colours, gradients, styles, symbols and values, and a preview.
import { Code, Redo2, Undo2 } from "lucide-react";
import { useEffect, useRef, useState, useSyncExternalStore, type ReactNode } from "react";
import { useBrand } from "./lib/brand";
import { MiniMessage } from "./lib/minimessage";
import { PICTURES } from "./lib/pictures";
import type { Shown } from "./api";
import { ShowButton } from "./show";
import { Button } from "./ui";
import { Visual } from "./visual";

export const PLAIN: [string, string][] = [["white", "#FFFFFF"], ["gray", "#AAAAAA"], ["dark_gray", "#555555"], ["red", "#FF5555"], ["gold", "#FFAA00"], ["yellow", "#FFFF55"], ["green", "#55FF55"], ["dark_green", "#00AA00"], ["aqua", "#55FFFF"], ["dark_aqua", "#00AAAA"], ["blue", "#5555FF"], ["light_purple", "#FF55FF"], ["dark_purple", "#AA00AA"], ["black", "#000000"]];
export const SYMBOLS = "✦ ★ ☆ ✔ ✘ ● • » « ➤ → ← ▶ ❤ ⚔ ☠ ⛏ ⚡ ☀ ❄ ♪ ⭐ ⌛ ✉ ☻ ♦ █ ▌ ─".split(" ");
const LOOKS: [string, ReactNode, string][] = [["bold", <b key="b">B</b>, "Bold"], ["italic", <i key="i">I</i>, "Italic"], ["underlined", <u key="u">U</u>, "Underlined"], ["strikethrough", <s key="s">S</s>, "Struck through"]];
// Made-up values, so a preview reads like the real thing. A placeholder that is not listed stays as it is written.
export const SAMPLE: Record<string, string> = {
  player_name: "Alex", player_name_colored: "<gold>Alex</gold>", player_ping: "24", player_world: "lobby", rank: "<gold>Patron</gold>", rank_name: "Patron", rank_prefix: "<gold><bold>PATRON</bold></gold> ",
  level: "23", level_tag: "<#8A93A3>[23]</#8A93A3>", level_gap: "", level_small: "<#8A93A3>[23]</#8A93A3>", rank_icon: "<lang_or:nano.rank_icon_patron:'PATRON'> ", rank_tag_only: "<lang_or:nano.rank_patron:'PATRON'>", level_bar: "<green>|||||||<gray>|||", coins: "1,250", coins_name: "Coins", playtime: "14h 20m", online_players: "12", max_players: "100", server_name: "Nano Games", server_address: "play.yourserver.com",
  tps: "20.0", mc_version: "26.3", team: "The Cubes", homes: "2", homes_limit: "3", minigame_party_stars: "7", mg_now_game: "SABOTAGE", mg_now_time: "<white>4:12", challenge: "Maths", challenge_time: "12s",
  xp: "750", xp_next: "250", xp_progress: "75", streak: "3", friends_online: "2", friends: "5",
  event: "Double coins", verified: "<green>✔ </green>", mg_bet: "0",
};
export const fill = (t: string) => t.replace(/%animation:[\w-]+%/g, "<brand><bold>Nano Games</bold></brand>").replace(/%(minigame_\w+_players|network_\w+)%/g, "3").replace(/%(\w+)%/g, (all, k) => SAMPLE[k] ?? all);
export const VALUES: [string, string][] = [["player_name", "Player's name"], ["player_name_colored", "Name in rank colour"], ["rank", "Rank"], ["level", "Level"], ["coins", "Coins"], ["playtime", "Playtime"], ["online_players", "Players online"], ["team", "Party"], ["player_ping", "Ping"], ["server_name", "Server's name"], ["animation:title", "Moving title"]];

// Whether texts are changed by clicking on them or as they are written in the file: one choice for the whole Studio.
const MODE = "studio-text-code", watching = new Set<() => void>();
let asCode = (() => { try { return localStorage.getItem(MODE) === "1"; } catch { return false; } })();
const setCode = (on: boolean) => { asCode = on; try { localStorage.setItem(MODE, on ? "1" : ""); } catch { /* only until the page is closed */ } watching.forEach((l) => l()); };
const useCode = () => useSyncExternalStore((l) => { watching.add(l); return () => watching.delete(l); }, () => asCode);

export type RichProps = {
  id: string; label?: string; value: string; change: (v: string) => void; hint?: string;
  /** More than one line. */ rows?: number;
  /** Words the plugin fills in itself, such as "player" for <player>. */ words?: string[];
  /** Placeholders such as %coins% work here. */ values?: boolean;
  /** How it is shown in the game; null: no button for that. */ show?: ((text: string) => Shown) | null;
  preview?: boolean; max?: number;
  /** What the game puts round it, such as the prefix. */ around?: [string, string];
  /** Where players see it. */ place?: "chat" | "title" | "actionbar";
};

export function RichText({ id, label, value: stored, change: store, hint, rows, words = [], values = true, show = (text) => ({ kind: "chat", text }), preview = true, max, around, place }: RichProps) {
  const code = useCode();
  // What is typed shows at once; the file it belongs to follows a moment later, because some files are long.
  const [value, setValue] = useState(stored);
  const waiting = useRef<{ v: string; timer: number } | null>(null);
  const write = useRef(store);
  write.current = store;
  const flush = () => { if (waiting.current) { window.clearTimeout(waiting.current.timer); const { v } = waiting.current; waiting.current = null; write.current(v); } };
  useEffect(() => { if (!waiting.current) setValue(stored); }, [stored]);
  useEffect(() => () => flush(), []);
  const past = useRef<string[]>([]), future = useRef<string[]>([]), last = useRef({ key: "", at: 0 });
  /** key: changes with the same one, close together, are undone together. */
  const change = (v: string, key = "") => {
    if (v === value || (max && v.length > max)) return;
    if (!key || key !== last.current.key || Date.now() - last.current.at > 1200) past.current.push(value);
    last.current = { key, at: Date.now() }; future.current = [];
    write_(v);
  };
  const step = (from: string[], to: string[]) => { const v = from.pop(); if (v === undefined) return; to.push(value); last.current = { key: "", at: 0 }; write_(v); };
  const undo = () => step(past.current, future.current), redo = () => step(future.current, past.current);
  const write_ = (v: string) => { setValue(v); if (waiting.current) window.clearTimeout(waiting.current.timer); waiting.current = { v, timer: window.setTimeout(flush, 350) }; };
  const box = useRef<HTMLTextAreaElement & HTMLInputElement>(null);
  const [tray, setTray] = useState<"" | "colour" | "fade" | "symbol" | "value">("");
  const [own, setOwn] = useState("#FFAA00");
  const [fade, setFade] = useState(["#FFAA00", "#FF5555"]);
  // A picture or a colour goes where the cursor was, or around what is marked.
  const at = useRef<[number, number] | null>(null);
  const next = useRef<[number, number] | null>(null);
  const keep = () => { const b = box.current; if (b) at.current = [b.selectionStart ?? 0, b.selectionEnd ?? 0]; };
  const put = (before: string, after = "") => {
    const [a, b] = at.current ?? [value.length, value.length];
    const inner = value.slice(a, b);
    next.current = [a + before.length, a + before.length + inner.length];
    change(value.slice(0, a) + before + inner + after + value.slice(b));
  };
  useEffect(() => { if (next.current && box.current) { box.current.focus(); box.current.setSelectionRange(...next.current); at.current = next.current; next.current = null; } }, [value]);
  const brand = useBrand();
  const tags = Object.keys(PICTURES).filter((p) => /^(tag|rank)_/.test(p) || p === "coin");
  const toggle = (t: typeof tray) => setTray(tray === t ? "" : t);
  const tab = (t: typeof tray, name: string) => <button type="button" aria-expanded={tray === t} onClick={() => toggle(t)} className={`h-7 cursor-pointer rounded px-2 ${tray === t ? "bg-accent text-foreground" : "text-muted-foreground hover:text-foreground"}`}>{name}</button>;
  const shared = { id, ref: box, value, maxLength: max, onSelect: keep, onBlur: () => { keep(); flush(); }, spellCheck: false, onChange: (e: { target: { value: string } }) => change(e.target.value, "typing") };
  const swatch = (name: string, hex: string) => <button key={name} type="button" title={name} aria-label={name.replace(/[-_]/g, " ")} onClick={() => put(`<${name}>`, `</${name}>`)} className="size-7 cursor-pointer rounded border border-input hover:border-ring" style={{ background: hex }} />;
  return (
    <div className="flex w-full min-w-0 flex-col gap-1.5">
      <div className="flex min-h-8 items-center gap-1">
        {label && <label htmlFor={id} className="mr-auto text-muted-foreground">{label}</label>}
        {!label && <span className="mr-auto" />}
        {past.current.length + future.current.length > 0 && <><Button type="button" variant="ghost" size="icon" aria-label="Undo" title="Undo" disabled={!past.current.length} onClick={undo}><Undo2 size={15} /></Button><Button type="button" variant="ghost" size="icon" aria-label="Redo" title="Redo" disabled={!future.current.length} onClick={redo}><Redo2 size={15} /></Button></>}
        {!code && show && <ShowButton small what={() => show(value)} />}
        <Button type="button" variant="ghost" size="icon" aria-pressed={code} aria-label="Show the code" title={code ? "Change it by clicking" : "Show the code"} onClick={() => { flush(); setCode(!code); }}><Code size={15} /></Button>
      </div>
      {!code && <Visual id={id} value={value} change={change} undo={undo} redo={redo} lines={!!rows} words={words} values={values} around={around} place={place} />}
      {code && <div className="rounded-md border border-input bg-background focus-within:border-ring/60">
        <div className="flex flex-wrap items-center gap-0.5 border-b border-border px-1 py-0.5 text-[13px]">
          {tab("colour", "Colour")}{tab("fade", "Fade")}{tab("symbol", "Symbol")}{values && tab("value", "Value")}
          {LOOKS.map(([t, face, name]) => <button key={t} type="button" aria-label={name} title={name} onClick={() => put(`<${t}>`, `</${t}>`)} className="size-7 cursor-pointer rounded text-muted-foreground hover:text-foreground">{face}</button>)}
          {show && <span className="ml-auto"><ShowButton small what={() => show(value)} /></span>}
        </div>
        {tray === "colour" && <div className="flex flex-wrap items-center gap-1.5 border-b border-border p-2">{["primary", "accent", "highlight", "success", "error", "info", "muted"].map((n) => swatch(n, brand.colours[n]))}<span className="mx-1 h-5 w-px bg-border" />{PLAIN.map(([n, h]) => swatch(n, h))}
          <span className="mx-1 h-5 w-px bg-border" /><input type="color" aria-label="A colour of your own" value={own} onChange={(e) => setOwn(e.target.value.toUpperCase())} className="h-7 w-9 cursor-pointer rounded border border-input bg-background p-0.5" /><Button type="button" variant="outline" className="h-7 px-2" onClick={() => put(`<${own}>`, `</${own}>`)}>Use {own}</Button></div>}
        {tray === "fade" && <div className="flex flex-wrap items-center gap-2 border-b border-border p-2">{fade.map((c, i) => <input key={i} type="color" aria-label={i ? "To" : "From"} value={c} onChange={(e) => setFade(fade.map((x, k) => (k === i ? e.target.value.toUpperCase() : x)))} className="h-7 w-9 cursor-pointer rounded border border-input bg-background p-0.5" />)}
          <span className="h-5 w-24 rounded" style={{ background: `linear-gradient(90deg, ${fade.join(", ")})` }} /><Button type="button" variant="outline" className="h-7 px-2" onClick={() => put(`<gradient:${fade.join(":")}>`, "</gradient>")}>Use this fade</Button>
          {Object.entries(brand.gradients).map(([n, s]) => <button key={n} type="button" title={n} aria-label={`The ${n} fade`} onClick={() => put(`<${n}>`, `</${n}>`)} className="h-7 w-14 cursor-pointer rounded border border-input" style={{ background: `linear-gradient(90deg, ${s.join(", ")})` }} />)}</div>}
        {tray === "symbol" && <div className="flex flex-col gap-2 border-b border-border p-2"><div className="flex flex-wrap gap-0.5">{SYMBOLS.map((s) => <button key={s} type="button" aria-label={`Symbol ${s}`} onClick={() => put(s)} className="size-8 cursor-pointer rounded text-base hover:bg-accent">{s}</button>)}</div>
          <div className="flex flex-wrap items-center gap-1.5">{tags.map((t) => <button key={t} type="button" title={t.replace(/_/g, " ")} aria-label={`Picture ${t.replace(/_/g, " ")}`} onClick={() => put(t === "coin" ? "<coin>" : `<lang_or:nano.${t}:'${t.replace(/^(tag|rank|rank_icon)_/, "").replace(/_/g, " ")}'>`)} className="cursor-pointer rounded p-1 hover:bg-accent"><img src={PICTURES[t]} alt="" style={{ height: 18, imageRendering: "pixelated" }} className="block w-auto max-w-none" /></button>)}</div>
          <p className="m-0 text-faint">Players without the resource pack see the word instead of a picture.</p></div>}
        {tray === "value" && <div className="flex flex-wrap gap-1.5 border-b border-border p-2">{VALUES.map(([v, n]) => <Button key={v} type="button" variant="outline" className="h-7 px-2" onClick={() => put(`%${v}%`)}>{n}</Button>)}</div>}
        {words.length > 0 && <div className="flex flex-wrap items-center gap-1.5 border-b border-border px-2 py-1.5"><span className="text-faint">Filled in:</span>{words.map((w) => <button key={w} type="button" onClick={() => put(`<${w}>`)} className="cursor-pointer rounded bg-secondary px-1.5 py-0.5 font-mono text-xs hover:bg-accent">&lt;{w}&gt;</button>)}</div>}
        {rows ? <textarea {...shared} rows={Math.max(rows, value.split("\n").length)} className="block w-full resize-y border-0 bg-transparent px-3 py-2 font-mono text-xs leading-relaxed text-foreground outline-none" />
          : <input {...shared} className="h-9 w-full border-0 bg-transparent px-3 text-foreground outline-none" />}
      </div>}
      {code && preview && value.trim() && <div aria-label="Preview" className="overflow-x-auto rounded-md bg-[#0b0d12] px-3 py-2 text-[15px] leading-relaxed whitespace-pre-wrap text-white"><MiniMessage text={values ? fill(value) : value} /></div>}
      {hint && <p className="m-0 text-faint">{hint}</p>}
    </div>
  );
}
