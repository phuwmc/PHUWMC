import { useMemo, useState, type ReactNode } from "react";
import { parseDocument } from "yaml";
import { Switch } from "@/components/ui/switch";
import { MiniMessage } from "./lib/minimessage";
import { setValue, type Path } from "./lib/settings";
import { useSharedFile, type SharedFile } from "./lib/shared-file";
import { PublishButtons, PublishStatus } from "./publishing";
import { Button, Empty, Field, Notice, Panel } from "./ui";

const TABS = [["", "Tab list", "tab.yml"], ["sidebar", "Sidebar", "hud.yml"], ["motd", "Server list", "motd.yml"], ["menus", "Menus", "menus.yml"]] as const;

// Made-up values, so a preview reads like the real thing. A placeholder that is not listed stays as it is written.
const SAMPLE: Record<string, string> = {
  player_name: "Alex", player_name_colored: "<gold>Alex</gold>", player_ping: "24", player_world: "lobby", rank: "<gold>Patron</gold>", rank_name: "Patron", rank_prefix: "<gold><bold>PATRON</bold></gold> ",
  level: "23", level_tag: "<aqua>[23]</aqua>", level_bar: "<green>|||||||<gray>|||", coins: "1,250", coins_name: "Coins", playtime: "14h 20m", online_players: "12", max_players: "100", server_name: "Nano Games",
  tps: "20.0", mc_version: "26.3", team: "The Cubes", homes: "2", homes_limit: "3", minigame_party_stars: "7", mg_now_game: "SABOTAGE", mg_now_time: "<white>4:12", challenge: "Maths", challenge_time: "12s",
  event: "Double coins", verified: "<green>✔ </green>",
};
const fill = (t: string) => t.replace(/%animation:[\w-]+%/g, "<gold><bold>Nano Games</bold></gold>").replace(/%(minigame_\w+_players|network_\w+)%/g, "3").replace(/%(\w+)%/g, (all, k) => SAMPLE[k] ?? all);
const Line = ({ t }: { t: string }) => <div className="min-h-[1.45em] whitespace-pre-wrap">{t ? <MiniMessage text={fill(t)} /> : " "}</div>;
const AREA = "w-full rounded-md border border-input bg-background px-3 py-2 font-mono text-xs leading-relaxed text-foreground hover:border-ring/50";
const strings = (v: unknown): string[] => (Array.isArray(v) ? v.map((x) => String(x ?? "")) : v === undefined || v === null ? [] : [String(v)]);

function Lines({ id, label, value, change, rows = 6 }: { id: string; label: string; value: string[]; change: (v: string[]) => void; rows?: number }) {
  return <div className="flex flex-col gap-1.5"><label htmlFor={id} className="text-muted-foreground">{label}</label>
    <textarea id={id} rows={Math.max(rows, value.length)} spellCheck={false} value={value.join("\n")} onChange={(e) => change(e.target.value === "" ? [] : e.target.value.split("\n"))} className={AREA} /></div>;
}

export function AppearancePage({ tab = "" }: { tab?: string }) {
  const [id, , file] = TABS.find(([t]) => t === tab) ?? TABS[0];
  return (
    <>
      <h1 className="m-0 text-xl font-semibold">Appearance</h1>
      <nav aria-label="Appearance" className="flex gap-1 overflow-x-auto border-b border-border">
        {TABS.map(([t, label]) => <a key={t} href={`#/appearance${t && "/" + t}`} aria-current={t === id ? "page" : undefined} className={`-mb-px border-b-2 px-3 py-2 whitespace-nowrap no-underline ${t === id ? "border-ring font-medium text-foreground" : "border-transparent text-muted-foreground hover:text-foreground"}`}>{label}</a>)}
      </nav>
      <Editor key={file} file={file} id={id} />
    </>
  );
}

function Editor({ file, id }: { file: string; id: string }) {
  const f = useSharedFile(file);
  const doc = useMemo(() => parseDocument(f.text), [f.text]);
  const bad = doc.errors.length > 0;
  const y = useMemo(() => (bad ? {} : doc.toJS() ?? {}), [doc, bad]);
  if (!f.file) return f.error ? <Notice>{f.error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  const set = (path: Path, v: unknown) => f.setText(setValue(f.text, path, v));
  const Page = { "": TabList, sidebar: Sidebar, motd: Motd, menus: Menus }[id] ?? TabList;
  return (
    <>
      <div className="flex flex-wrap items-center gap-3"><p className="m-0 min-w-56 flex-1 text-muted-foreground">Previews use made-up player details. <a href={`#/configuration/${file}`} className="text-sidebar-primary hover:underline">All settings of {file}</a></p><PublishButtons f={f} /></div>
      {f.error && <Notice>{f.error}</Notice>}
      {bad ? <Notice>{file} has a mistake in it. <a href={`#/configuration/${file}`} className="underline">Open it as text</a> to put it right.</Notice> : <Page y={y} set={set} f={f} />}
      {(f.dirty || f.result) && <PublishStatus dirty={f.dirty} result={f.result} />}
    </>
  );
}

type PageProps = { y: any; set: (path: Path, v: unknown) => void; f: SharedFile };
const Two = ({ left, right }: { left: ReactNode; right: ReactNode }) => <div className="grid items-start gap-5 lg:grid-cols-2"><div className="flex min-w-0 flex-col gap-5">{left}</div><div className="flex min-w-0 flex-col gap-5 lg:sticky lg:top-4">{right}</div></div>;

function TabList({ y, set }: PageProps) {
  const part = (key: "header" | "footer", label: string) => {
    const frames = Array.isArray(y[key]?.frames) && y[key].frames.length > 0;
    return (
      <Panel title={label} action={<Switch aria-label={`${label} on or off`} checked={y[key]?.enabled !== false} onCheckedChange={(v) => set([key, "enabled"], v)} />}>
        <div className="flex flex-col gap-3 p-4">{frames ? <p className="m-0 text-muted-foreground">It changes between several versions (frames). Edit those under all settings.</p> : <Lines id={`t-${key}`} label="One line per line" value={strings(y[key]?.lines)} change={(v) => set([key, "lines"], v)} />}
          {key === "header" && <Lines id="t-extra" label="Always under the header" rows={2} value={strings(y.header?.["extra-lines"])} change={(v) => set(["header", "extra-lines"], v)} />}</div>
      </Panel>
    );
  };
  const show = (key: "header" | "footer") => (y[key]?.enabled === false ? [] : [...strings(y[key]?.frames?.[0] ?? y[key]?.lines), ...(key === "header" ? strings(y.header?.["extra-lines"]) : [])]);
  return <Two left={<>{part("header", "Header")}{part("footer", "Footer")}</>} right={(
    <Panel title="Preview"><div className="p-4"><div aria-label="Tab list preview" className="overflow-x-auto rounded-md bg-[#12151c] px-3 py-3 text-center text-[13px] text-white">
      {show("header").map((l, i) => <Line key={i} t={l} />)}
      <div className="mx-auto my-1 w-56 text-left">{["<gold><bold>PATRON</bold></gold> <gold>Alex", "<gray>Bo", "<gray>Cara"].map((n) => <div key={n} className="mb-px bg-white/10 px-1.5"><MiniMessage text={n} /></div>)}</div>
      {show("footer").map((l, i) => <Line key={i} t={l} />)}
    </div></div></Panel>)} />;
}

function Sidebar({ y, set }: PageProps) {
  const ids = Object.keys(y.sidebars ?? {});
  const [at, setAt] = useState(ids[0] ?? "");
  const s = y.sidebars?.[at];
  if (!s) return <Panel><Empty>There are no sidebars in hud.yml.</Empty></Panel>;
  const title = strings(s.title), lines = strings(s.lines);
  return <Two left={(
    <Panel title="Sidebar" action={<Switch aria-label="Sidebar on or off" checked={s.enabled !== false} onCheckedChange={(v) => set(["sidebars", at, "enabled"], v)} />}>
      <div className="flex flex-col gap-4 p-4">
        {ids.length > 1 && <div className="flex flex-col gap-1.5"><label htmlFor="s-which" className="text-muted-foreground">Which one</label><select id="s-which" value={at} onChange={(e) => setAt(e.target.value)} className="h-9 rounded-md border border-input bg-background px-2 text-foreground">{ids.map((i) => <option key={i}>{i}</option>)}</select></div>}
        {title.length > 1 ? <Lines id="s-title" label="Title, one after another" rows={2} value={title} change={(v) => set(["sidebars", at, "title"], v)} /> : <Field id="s-title" label="Title" value={title[0] ?? ""} onChange={(e) => set(["sidebars", at, "title"], e.target.value)} />}
        <Lines id="s-lines" label="Lines, 15 at most" value={lines} change={(v) => set(["sidebars", at, "lines"], v)} />
        {lines.length > 15 && <Notice tone="warn">Only the first 15 lines are shown in the game.</Notice>}
        <p className="m-0 text-faint">A game being played shows its own sidebar, set in that game's settings.</p>
      </div>
    </Panel>)} right={(
    <Panel title="Preview"><div className="flex justify-end p-4"><div aria-label="Sidebar preview" className="min-w-52 bg-black/50 text-[13px] text-white"><div className="bg-black/30 px-2 text-center"><Line t={title[0] ?? ""} /></div><div className="px-1 pb-0.5">{lines.slice(0, 15).map((l, i) => <Line key={i} t={l} />)}</div></div></div></Panel>)} />;
}

function Motd({ y, set }: PageProps) {
  const sets = Object.entries<any>(y.motds ?? {}).filter(([, v]) => Array.isArray(v));
  const NAME: Record<string, string> = { default: "Normally", maintenance: "During maintenance", full: "While the server is full" };
  return (
    <>
      {sets.map(([key, list]) => (
        <Panel key={key} title={NAME[key] ?? key} action={<Button variant="outline" onClick={() => set(["motds", key], [...list, { line1: "<gold><bold>Nano Games", line2: "<gray>Come and play!" }])}>Add one</Button>}>
          {list.map((m: any, i: number) => (
            <div key={i} className={`grid gap-4 p-4 lg:grid-cols-2 ${i ? "border-t border-border" : ""}`}>
              <div className="flex flex-col gap-3">{(["line1", "line2"] as const).map((l, k) => <Field key={l} id={`m-${key}-${i}-${l}`} label={`Line ${k + 1}`} value={String(m?.[l] ?? "")} onChange={(e) => set(["motds", key, i, l], e.target.value)} />)}
                {list.length > 1 && <div><Button variant="ghost" onClick={() => set(["motds", key], list.filter((_: unknown, k: number) => k !== i))}>Remove</Button></div>}</div>
              <div className="flex items-start gap-3 self-start bg-black/60 p-2 text-[13px] text-[#aaa]"><span className="grid size-14 shrink-0 place-items-center bg-[#ffaa00] text-lg font-bold text-black">NG</span><div className="min-w-0 flex-1"><div className="flex text-white"><span className="flex-1">Nano Games</span><span className="text-[#aaa]">12/100</span></div><Line t={String(m?.line1 ?? "")} /><Line t={String(m?.line2 ?? "")} /></div></div>
            </div>
          ))}
        </Panel>
      ))}
    </>
  );
}

const slotsOf = (item: any): number[] => (item?.slots !== undefined ? strings(item.slots) : strings(item?.slot)).flatMap((s) => { const m = /^(\d+)-(\d+)$/.exec(s.trim()); return m ? Array.from({ length: Math.min(54, Number(m[2]) - Number(m[1]) + 1) }, (_, i) => Number(m[1]) + i) : [Number(s)]; }).filter((n) => Number.isInteger(n) && n >= 0 && n < 54);

function Menus({ y, set }: PageProps) {
  const menus = Object.entries<any>(y.menus ?? {}).filter(([, m]) => m && typeof m === "object");
  const [at, setAt] = useState(menus[0]?.[0] ?? "");
  const [item, setItem] = useState("");
  const m = y.menus?.[at];
  if (!m) return <Panel><Empty>Your menus.yml has no menus of its own, so the built-in ones are used.</Empty></Panel>;
  const rows = Math.min(6, Math.max(1, Number(m.rows ?? 6)));
  const items = Object.entries<any>(m.items ?? {}).filter(([, i]) => i && typeof i === "object");
  const bySlot = new Map<number, [string, any]>();
  items.forEach(([k, i]) => slotsOf(i).forEach((s) => { if (!bySlot.has(s)) bySlot.set(s, [k, i]); }));
  const chosen = m.items?.[item];
  const p = ["menus", at, "items", item];
  const short = (mat: string) => mat.replace(/^minecraft:/i, "").split(/[_ ]/).map((w) => w[0] ?? "").join("").slice(0, 3).toUpperCase();
  return <Two left={(
    <Panel title="Menu" action={<select aria-label="Which menu" value={at} onChange={(e) => { setAt(e.target.value); setItem(""); }} className="h-8 max-w-44 rounded-md border border-input bg-background px-2 text-foreground">{menus.map(([k]) => <option key={k}>{k}</option>)}</select>}>
      <div className="flex flex-col gap-4 p-4">
        <Field id="u-title" label="Title" value={String(m.title ?? "")} onChange={(e) => set(["menus", at, "title"], e.target.value)} />
        <div aria-label="Menu preview" className="overflow-x-auto rounded-md bg-[#c6c6c6] p-2 text-[#404040]"><div className="mb-1 text-[13px]"><MiniMessage text={fill(String(m.title ?? ""))} /></div>
          <div className="grid w-max grid-cols-9 gap-px">{Array.from({ length: rows * 9 }, (_, s) => {
            const b = bySlot.get(s);
            return b ? <button key={s} aria-label={`${b[0]}, ${b[1].material ?? "item"}`} aria-pressed={item === b[0]} title={b[0]} onClick={() => setItem(b[0])} className={`grid size-8 cursor-pointer place-items-center bg-[#8b8b8b] text-[10px] font-bold text-white outline-offset-[-2px] sm:size-9 ${item === b[0] ? "outline-3 outline-[#5261e6]" : "hover:bg-[#a8a8a8]"}`}>{short(String(b[1].material ?? "?"))}</button> : <span key={s} className="size-8 bg-[#8b8b8b]/45 sm:size-9" />;
          })}</div></div>
        <p className="m-0 text-faint">Click a button to change it. Buttons show the first letters of their item; players see the real one. Rows may be centred in the game.</p>
        {items.some(([, i]) => slotsOf(i).length === 0) && <p className="m-0 text-muted-foreground">Without a fixed place: {items.filter(([, i]) => slotsOf(i).length === 0).map(([k]) => <button key={k} onClick={() => setItem(k)} className="mr-2 cursor-pointer underline">{k}</button>)}</p>}
      </div>
    </Panel>)} right={!chosen ? <Panel><Empty>Choose a button in the menu.</Empty></Panel> : (
    <Panel title={item}>
      <div className="flex flex-col gap-4 p-4">
        <Field id="u-name" label="Name" value={String(chosen.name ?? "")} onChange={(e) => set([...p, "name"], e.target.value)} />
        <Lines id="u-lore" label="Description" rows={3} value={strings(chosen.lore)} change={(v) => set([...p, "lore"], v)} />
        <div className="flex flex-wrap gap-3"><Field id="u-material" label="Item" value={String(chosen.material ?? "")} onChange={(e) => set([...p, "material"], e.target.value.toUpperCase().replace(/\s/g, "_"))} />
          {chosen.slots === undefined && chosen.slot !== undefined && <div className="flex flex-col gap-1.5"><label htmlFor="u-slot" className="text-muted-foreground">Place</label><select id="u-slot" value={Number(chosen.slot)} onChange={(e) => set([...p, "slot"], Number(e.target.value))} className="h-9 rounded-md border border-input bg-background px-2 text-foreground">{Array.from({ length: rows * 9 }, (_, s) => <option key={s} value={s} disabled={bySlot.has(s) && s !== Number(chosen.slot)}>Row {Math.floor(s / 9) + 1}, {(s % 9) + 1}</option>)}</select></div>}</div>
        <div className="rounded border-2 border-[#2d0a63] bg-[#100010]/95 px-2.5 py-1.5 text-[13px] text-white"><Line t={String(chosen.name ?? "")} />{strings(chosen.lore).map((l, i) => <Line key={i} t={l} />)}</div>
      </div>
    </Panel>)} />;
}
