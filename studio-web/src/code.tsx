// A settings file as text, in the one editor every .yml file of the Studio has: line numbers, colours, guides for the
// spacing, search and replace, and the keys people know from Notepad++.
import { ArrowDownToLine, ChevronDown, ChevronUp, IndentDecrease, IndentIncrease, MessageSquareOff, Pilcrow, Search, WandSparkles, X } from "lucide-react";
import { memo, useDeferredValue, useMemo, useRef, useState, type ClipboardEvent, type KeyboardEvent } from "react";
import { toast } from "sonner";
import { comment, found, indent, lineOf, moveLines, outdent, partsOf, tidy, type Edit } from "./lib/yaml-look";
import { Button } from "./ui";

const LOOK = { "": "text-foreground", key: "text-[#8ab4ff]", text: "text-[#9bd68a]", value: "text-[#ffc46b]", comment: "text-faint", mark: "text-muted-foreground" } as const;
const SIZE = "studio-code-size", SPACES = "studio-code-spaces";
const kept = (k: string) => { try { return localStorage.getItem(k); } catch { return null; } };
const keep = (k: string, v: string) => { try { localStorage.setItem(k, v); } catch { /* only until the page is closed */ } };
/** Spaces at the start and the end of a line as dots, and a tab (which these files can't have) as an arrow. */
const dots = (s: string) => s.replace(/^ +| +$/g, (m) => "·".repeat(m.length)).replace(/\t/g, "→");

const Line = memo(({ line, high, show }: { line: string; high: number; show: boolean }) => {
  const deep = /^ */.exec(line)![0].length, parts = partsOf(line);
  return <div style={{ height: high, ...(deep > 1 ? { backgroundImage: "repeating-linear-gradient(90deg, transparent 0 calc(2ch - 1px), rgb(255 255 255 / 0.09) calc(2ch - 1px) 2ch)", backgroundSize: `${deep - (deep % 2)}ch 100%`, backgroundRepeat: "no-repeat" } : {}) }}>
    {line ? parts.map(([k, t], i) => <span key={i} className={show && /^\s+$/.test(t) ? "text-faint" : LOOK[k]}>{show && (i === 0 || i === parts.length - 1) ? dots(t) : t}</span>) : " "}</div>;
});

/** wrong: the line (from 0) with a mistake, and what it is. */
export function CodeEditor({ label, value: stored, change: store, wrong }: { label: string; value: string; change: (v: string) => void; wrong?: { line: number; what: string } | null }) {
  // A file made on Windows keeps its line endings; the editor itself only knows the one kind.
  const windows = stored.includes("\r\n"), value = useMemo(() => (windows ? stored.replace(/\r\n/g, "\n") : stored), [stored, windows]);
  const change = (v: string) => store(windows ? v.replace(/\n/g, "\r\n") : v);
  const box = useRef<HTMLTextAreaElement>(null), frame = useRef<HTMLDivElement>(null), search = useRef<HTMLInputElement>(null);
  const [finding, setFinding] = useState(false);
  const [what, setWhat] = useState("");
  const [by, setBy] = useState("");
  const [at, setAt] = useState(-1);
  const [here, setHere] = useState({ line: 0, col: 0, marked: 0 });
  // Under 16 an iPhone zooms in on the box as soon as it is touched.
  const [size, setSize_] = useState(() => Number(kept(SIZE)) || (window.matchMedia?.("(pointer: coarse)").matches ? 16 : 13));
  const [show, setShow_] = useState(() => kept(SPACES) === "1");
  const setSize = (n: number) => { const s = Math.max(10, Math.min(22, n)); setSize_(s); keep(SIZE, String(s)); }, setShow = (v: boolean) => { setShow_(v); keep(SPACES, v ? "1" : ""); };
  const high = Math.round(size * 1.6);
  const late = useDeferredValue(value), lines = useMemo(() => late.split("\n"), [late]), hits = useMemo(() => (finding ? found(value, what) : []), [finding, value, what]);
  const see = (line: number) => frame.current?.scrollTo({ top: Math.max(0, line * high - frame.current.clientHeight / 2) });
  const mark = (from: number, to: number) => { const b = box.current; if (b) { b.focus({ preventScroll: true }); b.setSelectionRange(from, to); } };
  const moved = () => { const b = box.current; if (!b) return; const s = b.selectionStart, line = lineOf(b.value, s); setHere({ line, col: s - (b.value.lastIndexOf("\n", s - 1) + 1), marked: b.selectionEnd - s }); };
  const go = (step: number) => { if (!hits.length) return; const n = at < 0 && step < 0 ? hits.length - 1 : (at + step + hits.length) % hits.length; setAt(n); box.current?.setSelectionRange(hits[n], hits[n] + what.length); see(lineOf(value, hits[n])); moved(); };
  const open = () => { const b = box.current, marked = b ? value.slice(b.selectionStart, b.selectionEnd) : ""; if (marked && !marked.includes("\n")) setWhat(marked); setAt(-1); setFinding(true); window.setTimeout(() => search.current?.select(), 0); };
  // Typed through the browser, so its own undo (Ctrl Z) knows about it.
  const type = (t: string) => { const b = box.current!; if (t === "" ? !document.execCommand("delete") : !document.execCommand("insertText", false, t)) change(value.slice(0, b.selectionStart) + t + value.slice(b.selectionEnd)); };
  /** Whole lines are changed: those that are marked, or the one with the cursor. */
  const edit = (how: (text: string, from: number, to: number) => Edit | null) => {
    const b = box.current;
    if (!b) return;
    const e = how(b.value, b.selectionStart, b.selectionEnd);
    if (!e) return b.focus();
    mark(e.from, e.to); type(e.text);
    window.setTimeout(() => { mark(...e.select); moved(); }, 0);
  };
  const [asked, setAsked] = useState(false);
  const jump = (t: string) => { const n = Math.max(1, Math.min(lines.length, Math.round(Number(t)) || 1)) - 1; let p = 0; for (let i = 0; i < n; i++) p = value.indexOf("\n", p) + 1; mark(p, p); see(n); moved(); setAsked(false); };
  const keys = (e: KeyboardEvent<HTMLTextAreaElement>) => {
    const b = e.currentTarget, ctrl = e.ctrlKey || e.metaKey, k = e.key.toLowerCase(), many = value.slice(b.selectionStart, b.selectionEnd).includes("\n");
    const mine = (f: () => void) => { e.preventDefault(); f(); };
    if (ctrl && k === "f") mine(open);
    else if (ctrl && k === "h") mine(open);
    else if (ctrl && k === "g") mine(() => setAsked(true));
    else if (ctrl && (k === "/" || k === "q")) mine(() => edit(comment));
    else if (ctrl && k === "d") mine(() => edit((t, f, to) => moveLines(t, f, to, 0)));
    else if (e.altKey && (k === "arrowup" || k === "arrowdown")) mine(() => edit((t, f, to) => moveLines(t, f, to, k === "arrowup" ? -1 : 1)));
    // Escape first lets Tab leave the box, for who uses the keyboard alone.
    else if (k === "escape") b.dataset.leave = "1";
    else if (k === "tab" && !b.dataset.leave) { if (e.shiftKey) mine(() => edit(outdent)); else if (many) mine(() => edit(indent)); else mine(() => type("  ")); }
    else if (k === "enter" && !ctrl && !e.nativeEvent.isComposing) {
      const line = value.slice(value.lastIndexOf("\n", b.selectionStart - 1) + 1, b.selectionStart), pad = /^\s*/.exec(line)![0] + (/^[^#]*:\s*$/.test(line) ? "  " : "");
      if (pad) mine(() => type("\n" + pad));
    } else if (k === "backspace" && b.selectionStart === b.selectionEnd) {
      // In the spaces before a line, a step back is a whole step.
      const col = b.selectionStart - (value.lastIndexOf("\n", b.selectionStart - 1) + 1), before = value.slice(b.selectionStart - col, b.selectionStart);
      if (col >= 2 && col % 2 === 0 && /^ +$/.test(before)) mine(() => { b.setSelectionRange(b.selectionStart - 2, b.selectionStart); type(""); });
    } else delete b.dataset.leave;
  };
  const paste = (e: ClipboardEvent) => { const t = e.clipboardData.getData("text/plain"); if (/[\t\r\u00a0]/.test(t)) { e.preventDefault(); type(t.replace(/\r\n?/g, "\n").replace(/\t/g, "  ").replace(/\u00a0/g, " ")); } };
  const replaceOne = () => { const h = hits[Math.max(0, at)]; if (h === undefined) return; mark(h, h + what.length); type(by); window.setTimeout(() => search.current?.focus(), 0); };
  const replaceAll = () => { let out = "", from = 0; for (const h of hits) { out += value.slice(from, h) + by; from = h + what.length; } const n = hits.length; mark(0, value.length); type(out + value.slice(from)); setAt(-1); toast.success(`${n} replaced`); };
  const clean = () => { const t = tidy(value); if (t === value) return void toast.success("The spacing is tidy already"); mark(0, value.length); type(t); window.setTimeout(() => mark(0, 0), 0); toast.success("Spacing tidied"); };
  const input = "h-8 w-40 min-w-0 flex-1 rounded border border-input bg-background px-2 text-foreground placeholder:text-faint sm:flex-none";
  const tool = (name: string, icon: React.ReactNode, press: () => void, on?: boolean) => <Button type="button" variant="ghost" size="icon" aria-label={name} title={name} aria-pressed={on} onMouseDown={(e) => e.preventDefault()} onClick={press} className={on ? "bg-accent text-foreground" : ""}>{icon}</Button>;
  return (
    <div className="overflow-hidden rounded-lg border border-input bg-card focus-within:border-ring/60">
      <div role="toolbar" aria-label="The editor" className="flex flex-wrap items-center gap-0.5 border-b border-border px-1.5 py-1">
        {tool("Search and replace (Ctrl F)", <Search size={15} />, () => (finding ? setFinding(false) : open()), finding)}
        {tool("Go to a line (Ctrl G)", <ArrowDownToLine size={15} />, () => setAsked(!asked), asked)}
        <span className="mx-1 h-5 w-px bg-border" />
        {tool("Further in (Tab)", <IndentIncrease size={15} />, () => edit(indent))}{tool("Less far in (Shift Tab)", <IndentDecrease size={15} />, () => edit(outdent))}
        {tool("Comment on or off (Ctrl /)", <MessageSquareOff size={15} />, () => edit(comment))}
        <span className="mx-1 h-5 w-px bg-border" />
        {tool("Show the spaces", <Pilcrow size={15} />, () => setShow(!show), show)}{tool("Tidy the spacing", <WandSparkles size={15} />, clean)}
        <span className="mx-1 h-5 w-px bg-border" />
        {tool("Smaller letters", <span className="text-xs">A</span>, () => setSize(size - 1))}{tool("Larger letters", <span className="text-base">A</span>, () => setSize(size + 1))}
        {wrong && <button type="button" onClick={() => see(wrong.line)} title={wrong.what} className="ml-auto cursor-pointer px-2 text-destructive underline">Line {wrong.line + 1}</button>}
      </div>
      {asked && <form onSubmit={(e) => { e.preventDefault(); jump(String(new FormData(e.currentTarget).get("line"))); }} className="flex items-center gap-2 border-b border-border px-2 py-1.5"><label htmlFor="code-line" className="text-muted-foreground">Line</label><input id="code-line" name="line" autoFocus inputMode="numeric" defaultValue={here.line + 1} onFocus={(e) => e.target.select()} onKeyDown={(e) => { if (e.key === "Escape") { setAsked(false); box.current?.focus(); } }} className="h-8 w-24 rounded border border-input bg-background px-2 text-foreground" /><Button type="submit" variant="outline" className="h-8">Go</Button></form>}
      {finding && <div className="flex flex-wrap items-center gap-2 border-b border-border px-2 py-1.5">
        <input ref={search} id="code-find" aria-label="Search in the file" value={what} onChange={(e) => { setWhat(e.target.value); setAt(-1); }} onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); go(e.shiftKey ? -1 : 1); } if (e.key === "Escape") { setFinding(false); box.current?.focus(); } }} placeholder="Search" className={input} />
        <span aria-live="polite" className="min-w-14 text-muted-foreground">{what ? (hits.length ? `${at >= 0 ? at + 1 + " of " : ""}${hits.length}` : "None") : ""}</span>
        <Button type="button" variant="ghost" size="icon" aria-label="The one before" disabled={!hits.length} onClick={() => go(-1)}><ChevronUp size={15} /></Button><Button type="button" variant="ghost" size="icon" aria-label="The next one" disabled={!hits.length} onClick={() => go(1)}><ChevronDown size={15} /></Button>
        <input id="code-replace" aria-label="Replace by" value={by} onChange={(e) => setBy(e.target.value)} placeholder="Replace by" className={input} />
        <Button type="button" variant="outline" className="h-8" disabled={!hits.length} onClick={replaceOne}>Replace</Button><Button type="button" variant="outline" className="h-8" disabled={!hits.length} onClick={replaceAll}>All {hits.length || ""}</Button>
        <Button type="button" variant="ghost" size="icon" aria-label="Close the search" className="ml-auto" onClick={() => { setFinding(false); box.current?.focus(); }}><X size={15} /></Button></div>}
      <div ref={frame} className="flex h-[65vh] overflow-auto font-mono" style={{ lineHeight: high + "px", fontSize: size, tabSize: 2 }}>
        <div aria-hidden="true" className="sticky left-0 z-10 h-max shrink-0 border-r border-border bg-card px-2 py-3 text-right text-faint select-none">{lines.map((_, i) => <div key={i} style={{ height: high }} className={wrong?.line === i ? "font-bold text-destructive" : here.line === i ? "text-foreground" : ""}>{i + 1}</div>)}</div>
        <div className="relative h-max min-w-0 flex-1"><div className="relative w-max min-w-full">
          <pre aria-hidden="true" className="m-0 px-3 py-3 font-mono whitespace-pre" style={{ fontSize: size }}><span className="absolute right-0 left-0 bg-white/[0.04]" style={{ top: 12 + here.line * high, height: high }} />{wrong && <span className="absolute right-0 left-0 bg-destructive/15" style={{ top: 12 + wrong.line * high, height: high }} />}<span className="relative block">{lines.map((l, i) => <Line key={i} line={l} high={high} show={show} />)}</span></pre>
          <textarea ref={box} aria-label={label} spellCheck={false} autoCapitalize="off" autoCorrect="off" wrap="off" value={value} onChange={(e) => change(e.target.value)} onKeyDown={keys} onPaste={paste} onSelect={moved} className="absolute inset-0 block size-full resize-none overflow-hidden border-0 bg-transparent px-3 py-3 font-mono whitespace-pre text-transparent caret-foreground outline-none selection:bg-[#5261e6]/50" style={{ lineHeight: high + "px", fontSize: size }} />
        </div></div>
      </div>
      <div className="flex flex-wrap gap-x-4 border-t border-border px-3 py-1.5 text-faint"><span>Line {here.line + 1}, column {here.col + 1}</span>{here.marked > 0 && <span>{here.marked} marked</span>}<span>{lines.length} lines</span><span>2 spaces a step</span>{windows && <span>Windows line endings</span>}<span className={wrong ? "text-destructive" : "text-good"}>{wrong ? "There is a mistake" : "No mistakes"}</span></div>
    </div>
  );
}
