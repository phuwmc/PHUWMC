// A text as players see it. Click a piece of it to change its words, its colour and how it looks.
import { ArrowLeft, ArrowRight, Plus, Trash2 } from "lucide-react";
import { useLayoutEffect, useMemo, useRef, useState, type KeyboardEvent, type ReactNode } from "react";
import { useBrand } from "./lib/brand";
import { coloursOf, drawn, wrapsOf } from "./lib/minimessage";
import { isSmall, normal, small, useMinecraft } from "./lib/minecraft";
import { PICTURES } from "./lib/pictures";
import { dress, has, insert, move, pieces, plain, quote, remove, setLook, setWords, tagOn, type Changed, type Piece } from "./lib/pieces";
import { fill, PLAIN, SYMBOLS, VALUES } from "./richtext";
import { Button } from "./ui";

const LOOKS: [string, ReactNode, string][] = [["bold", <b key="b">B</b>, "Bold"], ["italic", <i key="i">I</i>, "Italic"], ["underlined", <u key="u">U</u>, "Underlined"], ["strikethrough", <s key="s">S</s>, "Struck through"], ["obfuscated", <span key="o">#?</span>, "Scrambled letters"]];
const BRAND = ["primary", "accent", "highlight", "success", "error", "info", "muted"];
// Made-up words for the ones the plugin fills in. One that is not listed is shown by its own name.
const WORDS: Record<string, string> = { player: "Alex", name: "Alex", actor: "Alex", killer: "Sam", target: "Sam", other: "Sam", leader: "Alex", seconds: "10", amount: "100", coins_amount: "100", xp: "50", count: "3", left: "2", max: "16", players: "8", balance: "1,250", cost: "500", price: "500", level: "23", needed: "5", score: "7", reward: "100", bonus: "25", round: "2", rounds: "5", place: "1st", position: "1", time: "1:30", duration: "1h", game: "Turf Wars", arena: "Turf Wars", team: "The Cubes", party: "The Cubes", rank: "Patron", world: "lobby", server: "lobby", reason: "Spamming", input: "Alex", winner: "Alex", winners: "The Runners win", loser: "Sam", hours: "5", minutes: "10", days: "3", theme: "Castle", code: "4 7 1 2", block: "Red Wool", others: "Sam", every: "5", lines: "2 lines", lives: "2 lives left", hearts: "❤❤", gold: "3", question: "How many legs has a spider?", event: "Snowballs", wall: "4", side: "north", challenge: "STAND STILL", explanation: "Do not move", rule: "Push everyone else off", body: "Sam", do: "Reset the Electrical panel", saboteurs: "2 Saboteurs are" };
export const example = (p: Piece) => WORDS[p.text] ?? p.text.replace(/_/g, " ");
const CLICKS: [string, string][] = [["", "Nothing"], ["run_command", "Runs a command"], ["suggest_command", "Types a command for them"], ["open_url", "Opens a link"], ["copy_to_clipboard", "Copies some text"]];
const RECENT = "studio-colours";
const recent = (): string[] => { try { return (JSON.parse(localStorage.getItem(RECENT) ?? "[]") as string[]).filter((c) => /^#[0-9A-F]{6}$/.test(c)); } catch { return []; } };
const PLACES = { chat: "items-end justify-start p-2 min-h-28", title: "items-center justify-center p-4 min-h-40 text-center text-3xl [--mc:40px]", actionbar: "items-end justify-center px-4 pt-12 pb-4 min-h-28 text-center" };

type Props = { id: string; value: string; change: (v: string, key?: string) => void; undo: () => void; redo: () => void; lines: boolean; words: string[]; values: boolean; around?: [string, string]; place?: keyof typeof PLACES };

export function Visual({ id, value, change, undo, redo, lines, words, values, around = ["", ""], place }: Props) {
  const brand = useBrand(), wraps = useMemo(() => wrapsOf(brand), [brand]);
  const [at, setAt] = useState<number | null>(null);
  // What is being typed, and the part of the text it stands for.
  const [typed, setTyped] = useState<{ at: number; size: number; text: string } | null>(null);
  const [tray, setTray] = useState<"" | "fade" | "click" | "value" | "picture">("");
  const [used, setUsed] = useState(recent);
  const box = useRef<HTMLInputElement>(null);
  // New words are marked at once, so what is typed next takes their place.
  const fresh = useRef(false);
  useLayoutEffect(() => { if (fresh.current && box.current) { fresh.current = false; box.current.focus(); box.current.select(); } });
  const rewrite = () => { fresh.current = true; };
  const d = useMemo(() => pieces(value, wraps), [value, wraps]);
  useMinecraft();
  const from = around[0].length, full = around[0] + value + around[1];
  const all = useMemo(() => pieces(full, wraps, false, [from, from + value.length]), [full, wraps, from, value.length]);
  const said = (p: Piece) => (p.kind === "value" ? (values ? fill(p.src) : p.src) : example(p));
  const shown = drawn(all, brand, said);
  const p = at === null ? undefined : d.pieces.find((x) => x.start <= at && x.end > at);
  const editing = typed && typed.at === p?.start ? typed : null;
  const pick = (to: number | null) => { setTyped(null); setAt(to); };
  const apply = (c: Changed | null) => { if (c) { setTyped(null); change(c.text); setAt(c.at); } };
  const part = (): [number, number] | undefined => { const b = box.current; return b && p?.kind === "text" && !editing?.text.includes("%") && b.selectionStart !== null && b.selectionEnd! > b.selectionStart ? [b.selectionStart, b.selectionEnd!] : undefined; };
  const type = (text: string) => {
    if (!p) return;
    const was = editing ?? { at: p.start, size: p.end - p.start, text: p.text };
    // With nothing typed the piece stays until it is left, so its colour is still there for the next words.
    if (!text) return setTyped({ ...was, text });
    const src = plain(text);
    setTyped({ at: was.at, size: src.length, text });
    change(value.slice(0, was.at) + src + value.slice(was.at + was.size), "typing-" + was.at);
  };
  const leave = () => { if (editing?.text === "" && p) { const c = remove(d, p); setTyped(null); change(c.text); setAt(null); } };
  const newLine = () => {
    if (!p || !lines) return;
    const c = box.current?.selectionStart ?? p.text.length, rest = p.text.slice(c) || "New line";
    const start = plain(p.text.slice(0, c)) + "\n";
    setTyped(null); change(value.slice(0, p.start) + start + plain(rest) + value.slice(p.end)); setAt(p.start + start.length);
  };
  const add = (src: string) => apply(insert(d, p, src));
  const paint = (tag: string) => { if (p) apply(dress(d, p, "colour", tag, part())); };
  const own = (hex: string) => { const c = hex.toUpperCase(); paint(c); const list = [c, ...used.filter((x) => x !== c)].slice(0, 8); setUsed(list); try { localStorage.setItem(RECENT, JSON.stringify(list)); } catch { /* not remembered */ } };
  const keys = (e: KeyboardEvent) => {
    if (!(e.ctrlKey || e.metaKey) || !/^[zy]$/i.test(e.key)) return;
    e.preventDefault(); setTyped(null); if (e.key.toLowerCase() === "y" || e.shiftKey) redo(); else undo();
  };
  const near = (i: number, by: number) => { const n = d.pieces[i + by]; if (n) { pick(n.start); window.setTimeout(() => document.getElementById(`${id}-piece-${i + by}`)?.focus()); } };
  const click = p && tagOn(d, p, "click"), hover = p && tagOn(d, p, "hover"), colours = p ? coloursOf(tagOn(d, p, "colour"), brand) : [];
  const now = colours.length === 1 ? colours[0].toUpperCase() : "", fade = colours.length > 1 ? [colours[0], colours.at(-1)!] : [now || "#FFAA00", "#FF5555"];
  const swatch = (tag: string, hex: string, name = tag.replace(/[-_]/g, " ")) => <button key={tag} type="button" title={name} aria-label={`Colour ${name}`} aria-pressed={tagOn(d, p!, "colour")?.name === tag.toLowerCase()} onClick={() => paint(tag)} className="size-8 cursor-pointer rounded-md border border-input hover:border-ring aria-pressed:outline-2 aria-pressed:outline-offset-1 aria-pressed:outline-ring" style={{ background: hex }} />;
  const open = (t: typeof tray, name: string) => <Button type="button" variant={tray === t ? "default" : "outline"} className="h-8 px-2.5" aria-expanded={tray === t} onClick={() => setTray(tray === t ? "" : t)}>{name}</Button>;
  let n = -1;
  return (
    <div onKeyDown={keys} className="overflow-hidden rounded-md border border-input bg-background">
      <div aria-label="Preview" role="group" className={`flex overflow-hidden ${place ? `bg-[linear-gradient(#7d9cbb_0_56%,#5c7850_56%)] text-[15px] ${PLACES[place]}` : "bg-[#0b0d12] px-3 py-2.5 text-[15px]"}`}>
        <div className={`mc min-w-0 max-w-full leading-relaxed break-words whitespace-pre-wrap text-white ${place === "chat" ? "rounded bg-black/65 px-2.5 py-1" : place ? "[text-shadow:0_2px_0_rgb(0_0_0/.55)]" : ""}`}>
          {all.pieces.map((q, k) => {
            if (q.start < from || q.start >= from + value.length) return <span key={k}>{shown[k]}</span>;
            const i = ++n, mine = d.pieces[i], on = mine === p;
            return (
              <span key={k} id={`${id}-piece-${i}`} role="button" tabIndex={0} aria-pressed={on} aria-label={`Change ${q.kind === "break" ? "the new line" : q.kind === "text" ? q.text : q.kind === "picture" ? "the picture" : said(q).replace(/<[^>]*>/g, "")}`}
                onClick={() => { pick(on ? null : mine?.start ?? null); if (!on && q.kind === "text") window.setTimeout(() => box.current?.focus({ preventScroll: true })); }}
                onKeyDown={(e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); pick(on ? null : mine?.start ?? null); } else if (e.key === "ArrowRight") near(i, 1); else if (e.key === "ArrowLeft") near(i, -1); }}
                className={`cursor-pointer rounded-sm hover:bg-white/15 focus-visible:outline-2 focus-visible:outline-ring ${on ? "bg-white/15 outline-2 outline-[#a9b3ff]" : q.kind === "word" || q.kind === "value" ? "underline decoration-white/40 decoration-dotted underline-offset-4" : ""}`}>
                {q.kind === "break" ? <><span className="text-xs text-white/50">↵</span>{"\n"}</> : on && editing?.text === "" ? " " : shown[k]}
              </span>
            );
          })}
          {!value && <span className="text-white/60">Nothing here yet</span>}
        </div>
      </div>
      {p && p.kind !== "break" && (
        <div className="flex flex-col gap-3 border-t border-border p-3">
          {p.kind === "text" ? <label className="flex flex-col gap-1.5 text-muted-foreground">Words<input id={`${id}-words`} ref={box} value={editing?.text ?? p.text} onChange={(e) => type(e.target.value)} onBlur={leave} onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); newLine(); } }} spellCheck className="h-10 w-full rounded-md border border-input bg-card px-3 text-foreground outline-none focus-visible:border-ring" /></label>
            : <p className="m-0 text-muted-foreground">{p.kind === "picture" ? "A picture. Players without the resource pack see a word instead." : <>The game fills this in ({(VALUES.find(([v]) => `%${v}%` === p.src)?.[1] ?? p.text.replace(/%/g, "").replace(/_/g, " ")).toLowerCase()}). "{said(p).replace(/<[^>]*>/g, "")}" is an example.</>}</p>}
          <div className="flex flex-wrap items-center gap-1.5">
            {BRAND.map((c) => swatch(c, brand.colours[c]))}<span className="mx-1 h-6 w-px bg-border" />{PLAIN.map(([c, h]) => swatch(c, h))}
            {used.length > 0 && <><span className="mx-1 h-6 w-px bg-border" />{used.map((c) => swatch(c, c, c))}</>}
          </div>
          <div className="flex flex-wrap items-center gap-1.5">
            <input type="color" aria-label="Any colour" value={now || "#FFFFFF"} onChange={(e) => own(e.target.value)} className="h-8 w-11 cursor-pointer rounded-md border border-input bg-background p-0.5" />
            <input key={p.start + now} aria-label="Colour code" defaultValue={now} placeholder="#FFAA00" onChange={(e) => { const c = e.target.value.trim().replace(/^#?/, "#"); if (/^#[0-9a-f]{6}$/i.test(c) && c.toUpperCase() !== now) own(c); }} className="h-8 w-24 rounded-md border border-input bg-card px-2 text-foreground placeholder:text-faint" />
            {LOOKS.map(([l, face, name]) => <button key={l} type="button" title={name} aria-label={name} aria-pressed={has(d, p, l)} onClick={() => apply(setLook(d, p, l, !has(d, p, l), wraps, false, part()))} className="size-8 cursor-pointer rounded-md border border-input text-foreground hover:bg-accent aria-pressed:border-ring aria-pressed:bg-accent">{face}</button>)}
            {p.kind === "text" && <button type="button" title="Small capitals" aria-label="Small capitals" aria-pressed={isSmall(p.text)} onClick={() => { const on = isSmall(p.text), [a, b] = part() ?? [0, p.text.length]; apply(setWords(d, p, p.text.slice(0, a) + (on ? normal : small)(p.text.slice(a, b)) + p.text.slice(b))); }} className="h-8 cursor-pointer rounded-md border border-input px-2 text-foreground hover:bg-accent aria-pressed:border-ring aria-pressed:bg-accent">ᴀʙᴄ</button>}{open("fade", "Fade")}{open("click", click || hover ? "Click and hover, on" : "Click and hover")}
            <span className="ml-auto flex gap-1">
              <Button type="button" variant="ghost" size="icon" aria-label="Move it left" title="Move it left" disabled={!move(d, p, -1)} onClick={() => apply(move(d, p, -1))}><ArrowLeft size={15} /></Button>
              <Button type="button" variant="ghost" size="icon" aria-label="Move it right" title="Move it right" disabled={!move(d, p, 1)} onClick={() => apply(move(d, p, 1))}><ArrowRight size={15} /></Button>
              <Button type="button" variant="ghost" size="icon" aria-label="Take it out" title="Take it out" onClick={() => { const c = remove(d, p); change(c.text); pick(null); }}><Trash2 size={15} /></Button>
            </span>
          </div>
          {tray === "fade" && <div className="flex flex-wrap items-center gap-2">
            {Object.entries(brand.gradients).map(([g, s]) => <button key={g} type="button" title={g} aria-label={`The ${g} fade`} onClick={() => paint(g)} className="h-8 w-16 cursor-pointer rounded-md border border-input hover:border-ring" style={{ background: `linear-gradient(90deg, ${s.join(", ")})` }} />)}
            {fade.map((c, i) => <input key={i} type="color" aria-label={i ? "Fade to" : "Fade from"} value={c} onChange={(e) => paint("gradient:" + fade.map((x, k) => (k === i ? e.target.value : x).toUpperCase()).join(":"))} className="h-8 w-11 cursor-pointer rounded-md border border-input bg-background p-0.5" />)}
            <span className="text-faint">Pick either colour to make a fade of your own.</span></div>}
          {tray === "click" && <div className="grid gap-2 sm:grid-cols-2">
            <label className="flex flex-col gap-1.5 text-muted-foreground">Clicking it<select value={click?.args[0] ?? ""} onChange={(e) => apply(dress(d, p, "click", e.target.value && `click:${e.target.value}:${quote(click?.args[1] ?? (e.target.value === "open_url" ? "https://" : e.target.value.endsWith("command") ? "/" : ""))}`))} className="h-9 rounded-md border border-input bg-card px-2 text-foreground">{CLICKS.map(([v, name]) => <option key={v} value={v}>{name}</option>)}{click && !CLICKS.some(([v]) => v === click.args[0]) && <option value={click.args[0]}>{click.args[0]}</option>}</select></label>
            {click && <label className="flex flex-col gap-1.5 text-muted-foreground">{click.args[0] === "open_url" ? "Link" : click.args[0]?.endsWith("command") ? "Command" : "Text"}<input value={click.args[1] ?? ""} onChange={(e) => apply(dress(d, p, "click", `click:${click.args[0]}:${quote(e.target.value)}`))} className="h-9 rounded-md border border-input bg-card px-2.5 text-foreground" /></label>}
            <label className="flex flex-col gap-1.5 text-muted-foreground sm:col-span-2">Shown when the mouse is over it<input value={hover?.args[0] === "show_text" ? hover.args[1] ?? "" : ""} disabled={!!hover && hover.args[0] !== "show_text"} onChange={(e) => apply(dress(d, p, "hover", e.target.value && `hover:show_text:${quote(e.target.value)}`))} placeholder="Nothing" className="h-9 rounded-md border border-input bg-card px-2.5 text-foreground placeholder:text-faint" /></label>
          </div>}
          {p.kind === "text" && p.text.trim().length > 1 && <p className="m-0 text-faint">To change only some of the words, mark them in the box first.</p>}
        </div>
      )}
      {p?.kind === "break" && <div className="flex items-center gap-3 border-t border-border p-3 text-muted-foreground">A new line.<Button type="button" variant="outline" className="h-8" onClick={() => { apply(remove(d, p)); pick(null); }}>Put the two lines together</Button></div>}
      <div className="flex flex-wrap items-center gap-1.5 border-t border-border p-2">
        <Plus size={15} aria-hidden="true" className="mx-1 text-faint" />
        <Button type="button" variant="outline" className="h-8 px-2.5" onClick={() => { add(d.pieces.length ? "<primary> new words</primary>" : "New words"); rewrite(); }}>Words</Button>
        {lines && value && <Button type="button" variant="outline" className="h-8 px-2.5" onClick={() => { const i = p ? d.pieces.indexOf(p) : d.pieces.length, next = d.pieces.findIndex((x, k) => k > i && x.kind === "break"), c = insert(d, d.pieces[(next < 0 ? d.pieces.length : next) - 1], "\nNew line"); apply({ text: c.text, at: c.at + 1 }); rewrite(); }}>New line</Button>}
        {(values || words.length > 0) && open("value", "Value")}{open("picture", "Picture or symbol")}
      </div>
      {tray === "value" && <div className="flex flex-wrap gap-1.5 border-t border-border p-2">{words.map((w) => <Button key={w} type="button" variant="outline" className="h-8 px-2.5" onClick={() => add(`<${w}>`)}>{w.replace(/_/g, " ")}</Button>)}{values && VALUES.map(([v, name]) => <Button key={v} type="button" variant="outline" className="h-8 px-2.5" onClick={() => add(`%${v}%`)}>{name}</Button>)}</div>}
      {tray === "picture" && <div className="flex flex-wrap items-center gap-1 border-t border-border p-2">{SYMBOLS.map((s) => <button key={s} type="button" aria-label={`Symbol ${s}`} onClick={() => add(s)} className="size-8 cursor-pointer rounded text-base hover:bg-accent">{s}</button>)}
        {Object.keys(PICTURES).filter((x) => /^(tag|rank)_/.test(x) || x === "coin").map((t) => <button key={t} type="button" title={t.replace(/_/g, " ")} aria-label={`Picture ${t.replace(/_/g, " ")}`} onClick={() => add(t === "coin" ? "<coin>" : `<lang_or:nano.${t}:'${t.replace(/^(tag|rank|rank_icon)_/, "").replace(/_/g, " ")}'>`)} className="cursor-pointer rounded p-1.5 hover:bg-accent"><img src={PICTURES[t]} alt="" style={{ height: 18, imageRendering: "pixelated" }} className="block w-auto max-w-none" /></button>)}</div>}
    </div>
  );
}
