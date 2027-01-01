// menus.yml: a menu as it looks in the game. Buttons are dragged to their place, with a finger, a mouse or the keyboard.
import { Copy, Plus, Redo2, Trash2, Undo2 } from "lucide-react";
import { useEffect, useRef, useState, type KeyboardEvent, type PointerEvent } from "react";
import { stringify } from "yaml";
import { Switch } from "@/components/ui/switch";
import type { PageProps } from "./appearance";
import { Item } from "./item";
import { allAt, ACTIONS, freePlace, itemsOf, moveItem, newName, places, readAction, slotsOf, writeAction } from "./lib/menus";
import { MiniMessage } from "./lib/minimessage";
import { nameOf, putValue, type Path } from "./lib/settings";
import { fill, RichText } from "./richtext";
import { ShowButton } from "./show";
import { Button, Empty, Field, Notice, Panel } from "./ui";

const SELECT = "h-9 rounded-md border border-input bg-background px-2 text-foreground";
const strings = (v: unknown): string[] => (Array.isArray(v) ? v.map((x) => String(x ?? "")) : v === undefined || v === null ? [] : [String(v)]);
type Drag = { item: string; from: number | null; x: number; y: number; on: boolean; over: number | null };

export function Menus({ y, f }: PageProps) {
  const menus = Object.entries<any>(y.menus ?? {}).filter(([, m]) => m && typeof m === "object");
  const [at, setAt] = useState(menus[0]?.[0] ?? "");
  const [item, setItem] = useState("");
  const [drag, setDrag] = useState<Drag | null>(null);
  const [said, setSaid] = useState("");
  const past = useRef<string[]>([]), future = useRef<string[]>([]), wrote = useRef(f.text), focus = useRef<number | null>(null), grid = useRef<HTMLDivElement>(null);
  // A new version from somewhere else (published, discarded): the steps before it are about another text.
  if (wrote.current !== f.text) { past.current = []; future.current = []; wrote.current = f.text; }
  const write = (t: string) => { if (t === f.text) return; past.current.push(f.text); future.current = []; wrote.current = t; f.setText(t); };
  const step = (from: string[], to: string[]) => { const t = from.pop(); if (t === undefined) return; to.push(f.text); wrote.current = t; f.setText(t); };
  useEffect(() => { if (focus.current !== null) { grid.current?.querySelector<HTMLElement>(`[data-slot="${focus.current}"]`)?.focus(); focus.current = null; } });
  const m = y.menus?.[at];
  if (!m) return <Panel><Empty>Your menus.yml has no menus of its own, so the built-in ones are used.</Empty></Panel>;
  const rows = Math.min(6, Math.max(1, Number(m.rows ?? 6))), here = places(m), items = itemsOf(m), loose = items.filter(([, i]) => slotsOf(i).length === 0);
  const beyond = items.filter(([, i]) => slotsOf(i).some((s) => s >= rows * 9));
  const chosen = m.items?.[item], p: Path = ["menus", at, "items", item];
  const twins = chosen && chosen.slots === undefined && slotsOf(chosen).length ? allAt(m, slotsOf(chosen)[0]).filter((k) => m.items[k].slots === undefined) : [];
  const set = (path: Path, v: unknown) => write(putValue(f.text, path, v));
  const label = (k: string) => String(m.items[k]?.name ?? "").replace(/<[^>]*>|%[^%]*%/g, "").trim() || nameOf(k);
  const where = (s: number) => `row ${Math.floor(s / 9) + 1}, place ${(s % 9) + 1}`;
  const move = (k: string, from: number | null, to: number) => { const other = here.get(to); write(moveItem(f.text, at, m, k, from, to)); setItem(k); setSaid(`${label(k)} is in ${where(to)}${other && other !== k && from !== null ? `, and ${label(other)} in ${where(from)}` : ""}.`); };

  const down = (e: PointerEvent, k: string, from: number | null) => { if (e.button !== 0) return; e.currentTarget.setPointerCapture(e.pointerId); setDrag({ item: k, from, x: e.clientX, y: e.clientY, on: false, over: null }); };
  const moving = (e: PointerEvent) => {
    if (!drag) return;
    if (!drag.on && Math.hypot(e.clientX - drag.x, e.clientY - drag.y) < 6) return;
    const s = document.elementFromPoint(e.clientX, e.clientY)?.closest<HTMLElement>("[data-slot]")?.dataset.slot;
    setDrag({ ...drag, x: e.clientX, y: e.clientY, on: true, over: s === undefined ? null : Number(s) });
  };
  const up = () => { if (!drag) return; if (drag.on && drag.over !== null) move(drag.item, drag.from, drag.over); else if (!drag.on) setItem(drag.item); setDrag(null); };
  const hands = (k: string, from: number | null) => ({ onPointerDown: (e: PointerEvent) => down(e, k, from), onPointerMove: moving, onPointerUp: up, onPointerCancel: () => setDrag(null) });
  const keys = (e: KeyboardEvent, k: string, s: number) => {
    const by = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -9, ArrowDown: 9 }[e.key];
    if (e.key === "Enter" || e.key === " ") { e.preventDefault(); setItem(k); return; }
    if (!by) return;
    e.preventDefault();
    const to = s + by;
    if (to < 0 || to >= rows * 9 || (Math.abs(by) === 1 && Math.floor(to / 9) !== Math.floor(s / 9))) return;
    move(k, s, to); focus.current = to;
  };
  const add = (copy?: string) => {
    const k = newName(m, copy ?? "button"), slot = freePlace(m, rows), from = copy ? { ...m.items[copy] } : { material: "PAPER", name: "<primary><bold>New button", lore: ["<gray>What it is for."], click: ["close"] };
    delete from.slots;
    write(putValue(f.text, ["menus", at, "items", k], { ...from, slot })); setItem(k);
  };
  return (
    <div className="grid items-start gap-5 lg:grid-cols-2">
      <div className="flex min-w-0 flex-col gap-5">
        <Panel title="Menu" action={<select aria-label="Which menu" value={at} onChange={(e) => { setAt(e.target.value); setItem(""); }} className="h-8 max-w-44 rounded-md border border-input bg-background px-2 text-foreground">{menus.map(([k]) => <option key={k} value={k}>{nameOf(k)}</option>)}</select>}>
          <div className="flex flex-col gap-4 p-4">
            <RichText key={at} id="u-title" label="Title" preview={false} show={null} value={String(m.title ?? "")} change={(v) => set(["menus", at, "title"], v)} />
            <div className="flex flex-wrap items-center gap-2"><Button type="button" variant="outline" disabled={freePlace(m, rows) < 0} onClick={() => add()}><Plus size={15} />New button</Button><ShowButton label="Open this menu in game" what={() => ({ kind: "menu", menu: at, yaml: stringify(m) })} />
              <Button type="button" variant="ghost" size="icon" aria-label="Undo" title="Undo" disabled={!past.current.length} onClick={() => step(past.current, future.current)}><Undo2 size={15} /></Button><Button type="button" variant="ghost" size="icon" aria-label="Redo" title="Redo" disabled={!future.current.length} onClick={() => step(future.current, past.current)}><Redo2 size={15} /></Button></div>
            <div aria-label="Menu preview" className="mc-flat overflow-x-auto rounded-md bg-[#c6c6c6] p-2 text-[#404040]"><div className="mb-1 text-[13px]"><MiniMessage text={fill(String(m.title ?? ""))} /></div>
              <div ref={grid} className="grid w-max grid-cols-9 gap-px select-none">{Array.from({ length: rows * 9 }, (_, s) => {
                const k = here.get(s), over = drag?.on && drag.over === s, from = drag?.on && drag.from === s;
                const look = over ? "outline-3 outline-[#ffaa00]" : k && item === k ? "outline-3 outline-[#5261e6]" : "";
                return k ? <button key={s} type="button" data-slot={s} aria-label={`${label(k)}, ${where(s)}`} aria-pressed={item === k} title={label(k)} {...hands(k, s)} onKeyDown={(e) => keys(e, k, s)} className={`grid size-8 cursor-grab touch-none place-items-center bg-[#8b8b8b] text-[10px] font-bold text-white outline-offset-[-2px] hover:bg-[#a8a8a8] sm:size-9 ${look} ${from ? "opacity-35" : ""}`}><span className="pointer-events-none relative"><Item id={String(m.items[k].material ?? "?")} />{allAt(m, s).length > 1 && <span className="absolute -right-1.5 -bottom-1.5 rounded-sm bg-[#5261e6] px-0.5 text-[10px] leading-3">{allAt(m, s).length}</span>}</span></button>
                  : <span key={s} data-slot={s} className={`size-8 bg-[#8b8b8b]/45 outline-offset-[-2px] sm:size-9 ${look}`} />;
              })}</div></div>
            <p className="m-0 text-faint">Drag a button to its place; two buttons change places. With the keyboard: the arrow keys.{y.theme?.["center-icons"] !== false && m.center !== false && " In the game, a row without a button at its edge is centred."}</p>
            {[...here.keys()].some((s) => allAt(m, s).length > 1) && <p className="m-0 text-faint">A small number on a button: several buttons share that place, and the game shows the right one (such as ON and OFF). They move together.</p>}
            <p aria-live="polite" className="sr-only">{said}</p>
            {loose.length > 0 && <div className="flex flex-wrap items-center gap-2 text-muted-foreground">Without a place:{loose.map(([k, i]) => <button key={k} type="button" {...hands(k, null)} onKeyDown={(e) => { if (e.key === "Enter") setItem(k); }} className="flex cursor-grab touch-none items-center gap-1.5 rounded border border-input bg-background px-2 py-1 text-foreground"><span className="pointer-events-none"><Item id={String(i.material ?? "?")} size={18} /></span>{label(k)}</button>)}</div>}
            {beyond.length > 0 && <Notice tone="warn">{beyond.map(([k]) => label(k)).join(", ")}: outside the menu. Give it more rows, or move {beyond.length > 1 ? "them" : "it"}. {beyond.map(([k]) => <button key={k} type="button" onClick={() => setItem(k)} className="mr-2 cursor-pointer underline">{label(k)}</button>)}</Notice>}
            <div className="flex flex-wrap items-center gap-4"><label className="flex items-center gap-2 text-muted-foreground">Rows<select id="u-rows" value={rows} onChange={(e) => set(["menus", at, "rows"], Number(e.target.value))} className={SELECT}>{[1, 2, 3, 4, 5, 6].map((n) => <option key={n}>{n}</option>)}</select></label>
              <span className="flex items-center gap-2 text-muted-foreground"><Switch aria-label="Centre each row" checked={m.center !== false} onCheckedChange={(v) => set(["menus", at, "center"], v)} />Centre each row</span></div>
          </div>
        </Panel>
      </div>
      <div className="flex min-w-0 flex-col gap-5 lg:sticky lg:top-4">
        {!chosen ? <Panel><Empty>Choose a button in the menu, or make a new one.</Empty></Panel> : (
          <Panel title={label(item)} action={<span className="flex gap-1"><Button type="button" variant="ghost" size="icon" aria-label="Copy this button" title="Copy" disabled={freePlace(m, rows) < 0} onClick={() => add(item)}><Copy size={15} /></Button><Button type="button" variant="ghost" size="icon" aria-label="Delete this button" title="Delete (Undo brings it back)" onClick={() => { write(putValue(f.text, p, undefined)); setItem(""); }}><Trash2 size={15} /></Button></span>}>
            <div key={at + item} className="flex flex-col gap-4 p-4">
              {twins.length > 1 && <div role="group" aria-label="Buttons on this place" className="flex flex-wrap items-center gap-2 rounded-md border border-border p-2.5 text-muted-foreground"><span className="w-full">These share one place on purpose, and the game shows one of them at a time. Deleting one leaves that place empty at times.</span>{twins.map((k) => <Button key={k} type="button" variant={k === item ? "default" : "outline"} className="h-8" aria-pressed={k === item} onClick={() => setItem(k)}><Item id={String(m.items[k].material ?? "?")} size={18} />{label(k)}</Button>)}</div>}
              <RichText id="u-name" label="Name" preview={false} show={null} value={String(chosen.name ?? "")} change={(v) => set([...p, "name"], v)} />
              <RichText id="u-lore" label="Description" rows={3} preview={false} show={null} value={strings(chosen.lore).join("\n")} change={(v) => set([...p, "lore"], v === "" ? [] : v.split("\n"))} />
              <div className="flex flex-wrap items-end gap-3"><span className="grid size-9 place-items-center rounded-md bg-[#8b8b8b] text-white"><Item id={String(chosen.material ?? "")} /></span><Field id="u-material" label="Item" value={String(chosen.material ?? "")} onChange={(e) => set([...p, "material"], e.target.value.toUpperCase().replace(/\s/g, "_"))} />
                {chosen.slots === undefined && <label className="flex flex-col gap-1.5 text-muted-foreground">Place<select id="u-slot" value={slotsOf(chosen)[0] ?? ""} onChange={(e) => move(item, slotsOf(chosen)[0] ?? null, Number(e.target.value))} className={SELECT}>{slotsOf(chosen).length === 0 && <option value="">None yet</option>}{Array.from({ length: Math.max(rows * 9, (slotsOf(chosen)[0] ?? 0) + 1) }, (_, s) => <option key={s} value={s}>Row {Math.floor(s / 9) + 1}, {(s % 9) + 1}{here.has(s) && here.get(s) !== item ? " (swap)" : ""}</option>)}</select></label>}
                <span className="flex h-9 items-center gap-2 text-muted-foreground"><Switch aria-label="It shines" checked={chosen.glow === true} onCheckedChange={(v) => set([...p, "glow"], v ? true : undefined)} />Shines</span></div>
              <Clicks id="u-click" label="What a click does" value={strings(chosen.click)} change={(v) => set([...p, "click"], v)} menus={menus.map(([k]) => k)} />
              {(chosen.permission || chosen.module || chosen["show-if"] || chosen["hide-if"] || chosen.who) && <p className="m-0 text-faint">Not everyone sees it: {[chosen.permission && `permission ${chosen.permission}`, chosen.module && `${nameOf(String(chosen.module))} is on`, chosen["show-if"] && `${chosen["show-if"]} is not empty`, chosen["hide-if"] && `${chosen["hide-if"]} is empty`, chosen.who && (chosen.who === "self" ? "on your own profile" : "on someone else's profile")].filter(Boolean).join(", ")}.</p>}
              <div className="rounded border-2 border-[#2d0a63] bg-[#100010]/95 px-2.5 py-1.5 text-[13px] text-white">{[String(chosen.name ?? ""), ...strings(chosen.lore)].map((l, i) => <div key={i} className="min-h-5 whitespace-pre-wrap">{l ? <MiniMessage text={fill(l)} /> : " "}</div>)}</div>
            </div>
          </Panel>)}
      </div>
      {drag?.on && <span aria-hidden="true" className="pointer-events-none fixed z-50 -translate-x-1/2 -translate-y-1/2 drop-shadow-lg" style={{ left: drag.x, top: drag.y }}><Item id={String(m.items[drag.item]?.material ?? "?")} size={40} /></span>}
    </div>
  );
}

function Clicks({ id, label, value, change, menus }: { id: string; label: string; value: string[]; change: (v: string[]) => void; menus: string[] }) {
  const put = (i: number, a: [string, string]) => change(value.map((x, k) => (k === i ? writeAction(a) : x)));
  return (
    <div className="flex flex-col gap-2"><span className="text-muted-foreground">{label}</span>
      {value.length === 0 && <p className="m-0 text-faint">Nothing.</p>}
      {value.map((x, i) => { const [a, b] = readAction(x), known = ACTIONS.find((k) => k[0] === a); return (
        <div key={i} className="flex flex-wrap items-center gap-2"><select aria-label={`Click ${i + 1}`} id={`${id}-${i}`} value={a} onChange={(e) => put(i, [e.target.value, e.target.value === "menu" ? menus[0] ?? "main" : known?.[2] === ACTIONS.find((k) => k[0] === e.target.value)?.[2] ? b : ""])} className={`${SELECT} max-w-full`}>{!known && <option value={a}>{a}</option>}{ACTIONS.map(([k, t]) => <option key={k} value={k}>{t}</option>)}</select>
          {a === "menu" ? <select aria-label="Which menu" value={b} onChange={(e) => put(i, [a, e.target.value])} className={`${SELECT} min-w-32 flex-1`}>{!menus.includes(b) && <option value={b}>{b || "Choose one"}</option>}{menus.map((k) => <option key={k} value={k}>{nameOf(k)}</option>)}</select>
            : known?.[2] !== "" && <input aria-label="What comes after it" value={b} placeholder={known?.[2]} onChange={(e) => change(value.map((v, k) => (k === i ? `${a} ${e.target.value}` : v)))} className="h-9 min-w-52 flex-1 rounded-md border border-input bg-background px-3 text-foreground placeholder:text-faint" />}
          <Button type="button" variant="ghost" size="icon" aria-label={`Take away click ${i + 1}`} onClick={() => change(value.filter((_, k) => k !== i))}><Trash2 size={15} /></Button></div>); })}
      <div><Button type="button" variant="outline" onClick={() => change([...value, value.length ? "message <green>Done!" : "close"])}><Plus size={15} />{value.length ? "And then" : "Add"}</Button></div>
    </div>
  );
}
