// moments.yml: one page per moment of the game, with its title and how long it stays, its sounds and its particles.
import { ArrowLeft, Play } from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";
import { parse, parseDocument, stringify } from "yaml";
import { Switch } from "@/components/ui/switch";
import { api } from "./api";
import { everyFile, shipped, wordsIn } from "./configuration";
import { MiniMessage } from "./lib/minimessage";
import { changedFrom, now, otherSounds, put, putBack, putSounds, readMoments, type Heard, type Moment } from "./lib/moments";
import PARTICLES from "./lib/moment-particles.json";
import { nameOf } from "./lib/settings";
import { useSharedFile } from "./lib/shared-file";
import { PublishButtons, PublishStatus } from "./publishing";
import { fill, RichText } from "./richtext";
import { ShowButton } from "./show";
import { notesOf, SoundsEditor } from "./sounds";
import { example } from "./visual";
import { Button, Empty, Notice, Panel } from "./ui";

const SELECT = "h-9 rounded-md border border-input bg-background px-2 text-foreground";
const FADE_IN = 0.15, STAY = 2, FADE_OUT = 0.3;
const SECONDS = [60, 50, 40, 30, 20, 15, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1];
const inList = (list: unknown, key: string) => Array.isArray(list) && list.some((p) => new RegExp("^" + String(p).split("*").map((x) => x.replace(/[.\\+?^$()[\]{}|]/g, "\\$&")).join("[^.]*") + "$").test(key));
const shortName = (s: string) => s.replace(/ \(.*\)$/, "");
const plain = (s: string) => s.replace(/<[^>]*>/g, "");

/** picked: "sumo.win", or "other" for the sounds that are in other files. */
export function Moments({ picked = "" }: { picked?: string }) {
  const f = useSharedFile("moments.yml");
  const [ship, setShip] = useState("");
  const [calm, setCalm] = useState<any>({});
  const [area, setArea] = useState(picked.includes(".") ? picked.split(".")[0] : "round");
  const [query, setQuery] = useState("");
  useEffect(() => { shipped("moments.yml").then(setShip); api.file("calm.yml").then((c) => setCalm(parse(c.content) ?? {})).catch(() => shipped("calm.yml").then((t) => setCalm(parse(t) ?? {}))); }, []);
  useEffect(() => { if (picked.includes(".")) setArea(picked.split(".")[0]); }, [picked]);
  const bad = useMemo(() => parseDocument(f.text).errors.length > 0, [f.text]);
  const all = useMemo(() => (ship && !bad ? readMoments(f.text, ship) : []), [f.text, ship, bad]);
  const open = (key: string) => { window.location.hash = "/appearance/moments" + (key && "/" + key); };
  if (!f.file) return f.error ? <Notice tone="warn">The servers have not sent moments.yml yet. It comes with PHUWMC 3.106.0: put that version on them, start them, and it is here.</Notice> : <p className="text-muted-foreground">Loading…</p>;
  const areas = [...new Map(all.map((m) => [m.area, m.areaName])).entries()];
  const words = query.toLowerCase().split(/\s+/).filter(Boolean);
  const shown = words.length ? all.filter((m) => { const t = `${m.areaName} ${m.label} ${m.key} ${plain(String(now(m).title ?? ""))} ${notesOf(now(m).sound).map((n) => n.sound).join(" ")}`.toLowerCase(); return words.every((w) => t.includes(w)); }) : all.filter((m) => m.area === area);
  const other = picked === "other", m = other ? undefined : all.find((x) => x.key === picked);
  return (
    <>
      <div className="flex flex-wrap items-center gap-3"><p className="m-0 min-w-56 flex-1 text-muted-foreground">What players see and hear at each moment: the words in the middle of the screen, how long they stay, the sounds and the particles.</p><PublishButtons f={f} /></div>
      {f.error && <Notice>{f.error}</Notice>}
      {bad && <Notice>moments.yml has a mistake in it. <a href="#/configuration/moments.yml?text" className="underline">Open it as text</a> to put it right.</Notice>}
      <div className="flex flex-wrap gap-3">
        <select aria-label="Which part" id="mo-area" value={query ? "" : other ? "other" : area} onChange={(e) => { setQuery(""); if (e.target.value === "other") open("other"); else { setArea(e.target.value); open(""); } }} className={`${SELECT} min-w-48 flex-1 sm:flex-none`}>{query && <option value="">Everything</option>}{areas.map(([id, name]) => <option key={id} value={id}>{shortName(name)}</option>)}<option value="other">Sounds in other settings</option></select>
        <input aria-label="Search the moments" id="mo-search" value={query} onChange={(e) => { setQuery(e.target.value); if (other) open(""); }} placeholder="win, countdown, levelup…" className="h-9 min-w-48 flex-1 rounded-md border border-input bg-card px-3 text-foreground placeholder:text-faint" />
      </div>
      {other ? <Others /> : (
        <div className="grid items-start gap-3 lg:grid-cols-[minmax(0,5fr)_minmax(0,6fr)]">
          <div className={`lg:max-h-[calc(100dvh-13rem)] lg:overflow-y-auto ${m ? "max-lg:hidden" : ""}`}>
            <Panel>
              {shown.length === 0 && <Empty>Nothing is called that.</Empty>}
              {shown.slice(0, 120).map((x, i) => {
                const v = now(x), notes = notesOf(v.sound);
                return (
                  <button key={x.key} type="button" data-moment={x.key} aria-pressed={x.key === m?.key} onClick={() => open(x.key)} className={`block w-full cursor-pointer px-4 py-2.5 text-left hover:bg-accent/40 aria-pressed:bg-accent ${i ? "border-t border-border" : ""}`}>
                    <span>{query && <span className="text-muted-foreground">{shortName(x.areaName)} / </span>}{x.label}{changedFrom(x) && <span className="text-warn"> · changed</span>}</span>
                    {v.title && <span className="mt-1 block overflow-hidden rounded bg-[#0b0d12] px-2.5 py-1 text-[14px] text-white"><MiniMessage text={fill(String(v.title))} word={example} /></span>}
                    <span className="mt-0.5 block truncate text-faint">{notes.length ? "♪ " + notes.map((n) => n.sound.replace(/^minecraft:/, "")).join(", ") : x.area === "titles" ? `stays ${v.stay ?? STAY} seconds` : "no sound"}{v.particle ? ` · ${String(v.particle).replace(/_/g, " ")}` : ""}</span>
                  </button>
                );
              })}
              {shown.length > 120 && <Empty>The first 120 are shown. Type another word to narrow it down.</Empty>}
            </Panel>
          </div>
          {m ? <One key={m.key} m={m} text={f.text} setText={f.setText} calm={calm} back={() => open("")} /> : <p className="m-0 rounded-lg border border-dashed border-border p-6 text-muted-foreground max-lg:hidden">Choose a moment to change it.</p>}
        </div>
      )}
      {(f.dirty || f.result) && <PublishStatus dirty={f.dirty} result={f.result} />}
    </>
  );
}

function One({ m, text, setText, calm, back }: { m: Moment; text: string; setText: (t: string) => void; calm: any; back: () => void }) {
  const v = now(m), notes = notesOf(v.sound, v.volume ?? 1, v.pitch ?? 1), only = m.area === "titles";
  const set = (key: string, value: unknown) => setText(put(text, m, key, value));
  const message = String(m.usual.message ?? ""), asTitle = !!message && calm.enabled !== false && inList(calm.title, message);
  const covered = asTitle && v["message-is-title"] === true;
  const words = [...new Set([...wordsIn(String(m.usual.title ?? "")), ...wordsIn(String(m.usual.small ?? "")), ...(m.timer ? ["seconds"] : [])])];
  const at: number[] = Array.isArray(v["at-seconds"]) ? v["at-seconds"] : [], last = Number(v["last-pitch"] ?? 0);
  const own: Record<string, unknown> = v["by-second"] && typeof v["by-second"] === "object" ? v["by-second"] : {};
  const [second, setSecond] = useState(Object.keys(own)[0] ?? "");
  // What is asked to be shown is the moment as it stands here, not as it was published.
  const yaml = () => stringify(Object.fromEntries(Object.entries(v).filter(([k]) => !/^message/.test(k))));
  const putOwn = (s: string, list: ReturnType<typeof notesOf> | null) => { const next = { ...own }; if (list === null) delete next[s]; else next[s] = list.map((n) => ({ sound: n.sound, volume: n.volume, pitch: n.pitch, "delay-ticks": n.delay })); set("by-second", Object.keys(next).length ? next : m.usual["by-second"] === undefined ? undefined : {}); };
  return (
    <section aria-label="The moment" className="flex min-w-0 flex-col gap-5 rounded-lg border border-border bg-card p-4">
      <div className="flex items-center gap-2"><Button type="button" variant="ghost" size="icon" className="lg:hidden" aria-label="Back to the moments" onClick={back}><ArrowLeft size={16} /></Button>
        <div className="min-w-0 flex-1"><h2 className="m-0 text-base font-semibold">{m.label}</h2><p className="m-0 text-faint">{shortName(m.areaName)}</p></div>
        {changedFrom(m) && <button type="button" onClick={() => setText(putBack(text, m))} className="cursor-pointer text-sidebar-primary hover:underline">Back to usual</button>}</div>
      {!only && <div className="flex flex-wrap gap-2"><ShowButton label="Show me in game" what={() => ({ kind: "moment", yaml: yaml() })} />{m.timer && <ShowButton label="The whole countdown" what={() => ({ kind: "moment", yaml: yaml(), seconds: String(Math.min(10, Math.max(5, ...at.filter((s) => s <= 10)))) })} />}</div>}
      {!only && <div className="flex flex-col gap-3">
        <RichText key={m.key + "t"} id="mo-title" label="In the middle of the screen" value={String(v.title ?? "")} change={(x) => set("title", x)} show={null} preview={false} place="title" words={words} />
        <RichText key={m.key + "s"} id="mo-small" label="The line under it" value={String(v.small ?? "")} change={(x) => set("small", x)} show={null} preview={false} place="actionbar" words={words} />
        {message && <p className="m-0 text-muted-foreground">In chat: <a href={`#/communication/messages/${message}`} className="text-sidebar-primary hover:underline">the message that goes with it</a>.</p>}
        {asTitle && m.usual["message-is-title"] && <div className="flex items-start gap-3 rounded-md border border-border p-3"><Switch aria-label="Use the message as the title" checked={covered} onCheckedChange={(x) => set("message-is-title", x)} /><p className="m-0 text-muted-foreground">{covered ? "Players see the words of the message in the middle of the screen, in gold, and the game's rule only the first time. Switch this off to show the title above." : "Players see the title above."}</p></div>}
      </div>}
      {(only || v.title || v.small) && <Timing v={v} set={set} title={only ? "" : String(v.title ?? "")} small={only ? "" : String(v.small ?? "")} />}
      {!only && <div className="flex flex-col gap-2"><h3 className="m-0 font-medium">Sounds</h3><SoundsEditor id="mo-sound" value={notes} change={(n) => setText(putSounds(text, m, n))} empty="Nothing is heard." /></div>}
      {m.timer && <div className="flex flex-col gap-3"><h3 className="m-0 font-medium">The countdown</h3>
        <div><p className="m-0 mb-1.5 text-muted-foreground">{at.length ? "Seen and heard with this many seconds left:" : "Seen and heard every second. Choose seconds to have it only then:"}</p>
          <div className="flex flex-wrap gap-1.5">{[...new Set([...SECONDS, ...at])].sort((a, b) => b - a).map((s) => <button key={s} type="button" aria-pressed={at.includes(s)} onClick={() => set("at-seconds", at.includes(s) ? at.filter((x) => x !== s) : [...at, s].sort((a, b) => b - a))} className="h-8 min-w-9 cursor-pointer rounded border border-input px-2 text-muted-foreground hover:text-foreground aria-pressed:border-ring aria-pressed:bg-accent aria-pressed:text-foreground">{s}</button>)}
            {at.length > 0 && <button type="button" onClick={() => set("at-seconds", [])} className="h-8 cursor-pointer px-2 text-sidebar-primary hover:underline">Every second</button>}</div></div>
        <div className="flex items-center gap-3"><Switch aria-label="The pitch goes up" checked={last > 0} onCheckedChange={(x) => set("last-pitch", x ? 2 : 0)} /><span className="flex-1 text-muted-foreground">The pitch goes up towards the end</span></div>
        {last > 0 && <label className="flex flex-col gap-1 text-muted-foreground"><span className="flex justify-between"><span>Pitch of the last second</span><span className="text-foreground">{last}</span></span><input type="range" id="mo-last" min={0.5} max={2} step={0.05} value={last} onChange={(e) => set("last-pitch", Number(e.target.value))} className="h-6 w-full cursor-pointer accent-[#ffaa00]" /></label>}
        <div className="flex flex-wrap items-center gap-2"><label htmlFor="mo-second" className="text-muted-foreground">A sound of its own for</label><select id="mo-second" value={second} onChange={(e) => { const s = e.target.value; setSecond(s); if (s && !(s in own)) putOwn(s, notes.length ? notes : notesOf("block.note_block.bell")); }} className={SELECT}><option value="">no second</option>{SECONDS.map((s) => <option key={s} value={s}>second {s}{String(s) in own ? " ♪" : ""}</option>)}</select>
          {second in own && <button type="button" onClick={() => { putOwn(second, null); setSecond(""); }} className="cursor-pointer text-sidebar-primary hover:underline">Take it away</button>}</div>
        {second in own && <SoundsEditor id="mo-own" value={notesOf(own[second])} change={(n) => putOwn(second, n)} empty={`Silent at ${second}.`} />}
      </div>}
      {!only && <div className="flex flex-wrap items-end gap-3"><label className="flex flex-col gap-1.5 text-muted-foreground">Particles round the player<select id="mo-particle" value={String(v.particle ?? "")} onChange={(e) => set("particle", e.target.value || undefined)} className={`${SELECT} min-w-48`}><option value="">None</option>{[...new Set([...(v.particle ? [String(v.particle)] : []), ...PARTICLES])].map((p) => <option key={p} value={p}>{nameOf(p)}</option>)}</select></label>
        {v.particle && <label className="flex flex-col gap-1.5 text-muted-foreground">How many<input id="mo-many" type="number" min={1} max={500} value={Number(v.particles ?? 20)} onChange={(e) => set("particles", Math.max(1, Math.min(500, Math.round(Number(e.target.value) || 1))))} className="h-9 w-24 rounded-md border border-input bg-background px-3 text-foreground" /></label>}</div>}
    </section>
  );
}

/** How long a title takes to come, stays and goes, and what that looks like. */
function Timing({ v, set, title, small }: { v: Record<string, any>; set: (k: string, v: unknown) => void; title: string; small: string }) {
  const times = [Number(v["fade-in"] ?? FADE_IN), Number(v.stay ?? STAY), Number(v["fade-out"] ?? FADE_OUT)], all = times[0] + times[1] + times[2];
  const box = useRef<HTMLDivElement>(null);
  const play = () => box.current?.animate([{ opacity: 0, offset: 0 }, { opacity: 1, offset: all ? times[0] / all : 0 }, { opacity: 1, offset: all ? (times[0] + times[1]) / all : 1 }, { opacity: 0, offset: 1 }], { duration: Math.max(50, all * 1000) });
  return (
    <div className="flex flex-col gap-3">
      <h3 className="m-0 font-medium">How long it stays</h3>
      <div className="flex flex-wrap gap-4">{([["fade-in", "Fades in", 3], ["stay", "Stays", 10], ["fade-out", "Fades out", 3]] as const).map(([k, label, max], i) => (
        <label key={k} htmlFor={"mo-" + k} className="flex min-w-32 flex-1 flex-col gap-1 text-muted-foreground"><span className="flex justify-between"><span>{label}</span><span className="text-foreground">{times[i]} s</span></span>
          <input id={"mo-" + k} type="range" min={0} max={Math.max(max, times[i])} step={0.05} value={times[i]} onChange={(e) => set(k, Number(e.target.value))} className="h-6 w-full cursor-pointer accent-[#ffaa00]" /></label>))}</div>
      <div className="relative min-h-24 overflow-hidden rounded-md bg-[#0b0d12] p-4"><div ref={box} className="flex flex-col items-center gap-1 text-center text-white"><span className="text-2xl">{title ? <MiniMessage text={fill(title)} word={example} /> : <span className="text-faint">{small ? "" : "The title"}</span>}</span>{small && <span className="text-[15px]"><MiniMessage text={fill(small)} word={example} /></span>}</div>
        <Button type="button" variant="outline" size="icon" aria-label="Play how long it stays" title="Play it here" onClick={play} className="absolute right-2 bottom-2"><Play size={14} /></Button></div>
    </div>
  );
}

/** Sounds that belong to a setting of another file: where each one is changed. */
function Others() {
  const [list, setList] = useState<Heard[] | null>(null);
  useEffect(() => { everyFile().then((all) => setList(otherSounds(all, nameOf))); }, []);
  return (
    <Panel title="Sounds in other settings">
      {!list ? <Empty>Loading…</Empty> : <>
        <p className="m-0 border-b border-border px-4 py-3 text-muted-foreground">These belong to a setting of their own. A message's sound is with the message, under <a href="#/communication/messages" className="underline">All messages</a>.</p>
        {list.map((h, i) => <a key={h.file + h.path} href={`#/configuration/${h.file}?${encodeURIComponent(h.path)}`} className={`block px-4 py-2.5 text-foreground no-underline hover:bg-accent/40 ${i ? "border-t border-border" : ""}`}>{h.label}<span className="block truncate text-faint">{h.value || "no sound"}{h.help && ` · ${h.help}`}</span></a>)}</>}
    </Panel>
  );
}
