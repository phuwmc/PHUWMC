import { useEffect, useMemo, useState, type ReactNode } from "react";
import { parseDocument, stringify } from "yaml";
import { api } from "./api";
import { Holograms } from "./holograms";
import { BrandProvider, readBrand, USUAL } from "./lib/brand";
import { ShowButton } from "./show";
import { Moments } from "./moments";
import { Themes } from "./themes";
import { Switch } from "@/components/ui/switch";
import { Item } from "./item";
import { MiniMessage } from "./lib/minimessage";
import { fill, RichText, type RichProps } from "./richtext";
import { nameOf, setValue, type Path } from "./lib/settings";
import { useSharedFile, type SharedFile } from "./lib/shared-file";
import { PublishButtons, PublishStatus } from "./publishing";
import { Button, Empty, Field, inView, Notice, Panel } from "./ui";

const TABS = [["", "Tab list", "tab.yml"], ["sidebar", "Sidebar", "hud.yml"], ["motd", "Server list", "motd.yml"], ["colours", "Colours", "branding.yml"], ["moments", "Moments", ""], ["menus", "Menus", "menus.yml"], ["holograms", "Holograms", ""], ["themes", "Themes", ""]] as const;

const Line = ({ t }: { t: string }) => <div className="min-h-5 whitespace-pre-wrap">{t ? <MiniMessage text={fill(t)} /> : " "}</div>;
const strings = (v: unknown): string[] => (Array.isArray(v) ? v.map((x) => String(x ?? "")) : v === undefined || v === null ? [] : [String(v)]);

function Lines({ id, label, value, change, rows = 6, show }: { id: string; label: string; value: string[]; change: (v: string[]) => void; rows?: number; show?: RichProps["show"] }) {
  return <RichText id={id} label={label} rows={rows} value={value.join("\n")} change={(v) => change(v === "" ? [] : v.split("\n"))} preview={false} show={show} />;
}

/** tab: "sidebar", or "@theme-3/sidebar" for the same page of a theme that is kept aside. */
export function AppearancePage({ tab = "" }: { tab?: string }) {
  const theme = /^@(theme-\d+)\/?/.exec(tab)?.[1] ?? "", own = theme ? `@${theme}/` : "";
  const tabs = TABS.filter(([, , file]) => !theme || (file && file !== "menus.yml"));
  const [id, , file] = tabs.find(([t]) => t === tab.replace(/^@theme-\d+\/?/, "").split("/")[0]) ?? tabs[0];
  const [name, setName] = useState("");
  useEffect(() => { if (theme) api.themes().then((r) => setName(r.themes.find((t) => "theme-" + t.id === theme)?.name ?? "")).catch(() => {}); }, [theme]);
  return (
    <>
      <h1 className="m-0 text-xl font-semibold">{theme ? name || "Theme" : "Appearance"}</h1>
      {theme && <Notice tone="warn">You are changing the theme {name}, and not what players see now. <a href="#/appearance/themes" className="underline">Back to the themes</a></Notice>}
      <nav aria-label="Appearance" className="flex gap-1 overflow-x-auto border-b border-border">
        {tabs.map(([t, label]) => <a key={t} href={`#/appearance${own || t ? "/" : ""}${own}${t}`} ref={t === id ? inView : undefined} aria-current={t === id ? "page" : undefined} className={`-mb-px border-b-2 px-3 py-2 whitespace-nowrap no-underline ${t === id ? "border-ring font-medium text-foreground" : "border-transparent text-muted-foreground hover:text-foreground"}`}>{label}</a>)}
      </nav>
      {id === "themes" ? <Themes /> : id === "moments" ? <Moments picked={tab.slice("moments/".length)} /> : id === "holograms" ? <Holograms /> : theme ? <OfTheme owner={own}><Editor key={own + file} file={own + file} id={id} /></OfTheme> : <Editor key={file} file={file} id={id} />}
    </>
  );
}

/** Previews inside a theme have that theme's colours. */
function OfTheme({ owner, children }: { owner: string; children: ReactNode }) {
  const f = useSharedFile(owner + "branding.yml");
  const brand = useMemo(() => readBrand(f.text), [f.text]);
  return <BrandProvider brand={brand}>{children}</BrandProvider>;
}

function Editor({ file, id }: { file: string; id: string }) {
  const f = useSharedFile(file);
  const theme = file.startsWith("@theme-");
  const doc = useMemo(() => parseDocument(f.text), [f.text]);
  const bad = doc.errors.length > 0;
  const y = useMemo(() => (bad ? {} : doc.toJS() ?? {}), [doc, bad]);
  if (!f.file) return f.error ? <Notice>{f.error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  const set = (path: Path, v: unknown) => f.setText(setValue(f.text, path, v));
  const Page = { "": TabList, sidebar: Sidebar, motd: Motd, menus: Menus, colours: Colours }[id] ?? TabList;
  const page = <Page y={y} set={set} f={f} />;
  return (
    <>
      <div className="flex flex-wrap items-center gap-3"><p className="m-0 min-w-56 flex-1 text-muted-foreground">Previews use made-up player details. {!theme && <a href={`#/configuration/${file}`} className="text-sidebar-primary hover:underline">All settings of {file}</a>}</p><PublishButtons f={f} /></div>
      {f.error && <Notice>{f.error}</Notice>}
      {bad ? <Notice>{file} has a mistake in it. <a href={`#/configuration/${file}`} className="underline">Open it as text</a> to put it right.</Notice> : id === "colours" ? <BrandProvider brand={readBrand(f.text)}>{page}</BrandProvider> : page}
      {!theme && (f.dirty || f.result) && <PublishStatus dirty={f.dirty} result={f.result} />}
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
  const address = String(y["server-address"] ?? "");
  const show = (key: "header" | "footer") => (y[key]?.enabled === false ? [] : [...strings(y[key]?.frames?.[0] ?? y[key]?.lines), ...(key === "header" ? strings(y.header?.["extra-lines"]) : [])])
    .filter((l) => address || !l.includes("%server_address%")).map((l) => l.replaceAll("%server_address%", address.toUpperCase()));
  return <Two left={<><Panel title="Server address"><div className="flex flex-col gap-1.5 p-4"><label htmlFor="t-address" className="text-muted-foreground">What players type to join. It stands under the tab list; empty leaves it out.</label>
    <input id="t-address" value={address} placeholder="play.yourserver.com" onChange={(e) => set(["server-address"], e.target.value.trim())} className="h-9 rounded-md border border-input bg-background px-2.5 text-foreground" /></div></Panel>{part("header", "Header")}{part("footer", "Footer")}</>} right={(
    <Panel title="Preview"><div className="p-4"><div aria-label="Tab list preview" className="overflow-x-auto rounded-md bg-[#12151c] px-3 py-3 text-center text-[13px] text-white">
      {show("header").map((l, i) => <Line key={i} t={l} />)}
      <div className="mx-auto my-1 w-56 text-left">{["<#8A93A3>[23]</#8A93A3> <pic:rank_icon_patron:'PATRON'> <gold>Alex", "<#8A93A3>[9]</#8A93A3> <pic:rank_icon_guest:''> <gray>Bo", "<#8A93A3>[2]</#8A93A3> <pic:rank_icon_guest:''> <gray>Cara"].map((n) => <div key={n} className="mb-px bg-white/10 px-1.5"><MiniMessage text={n} /></div>)}</div>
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
        {title.length > 1 ? <Lines id="s-title" label="Title, one after another" rows={2} value={title} change={(v) => set(["sidebars", at, "title"], v)} /> : <RichText id="s-title" label="Title" preview={false} value={title[0] ?? ""} change={(v) => set(["sidebars", at, "title"], v)} />}
        <Lines id="s-lines" label="Lines, 15 at most" value={lines} change={(v) => set(["sidebars", at, "lines"], v)} />
        {lines.length > 15 && <Notice tone="warn">Only the first 15 lines are shown in the game.</Notice>}
        <p className="m-0 text-faint">A game being played shows its own sidebar, set in that game's settings.</p>
      </div>
    </Panel>)} right={(
    <Panel title="Preview"><div className="flex justify-end p-4"><div aria-label="Sidebar preview" className="mc-flat min-w-52 bg-black/50 text-[13px] text-white"><div className="bg-black/30 px-2 text-center"><Line t={title[0] ?? ""} /></div><div className="px-1 pb-0.5">{lines.slice(0, 15).map((l, i) => { const [left, ...right] = l.split("<right>"); return right.length ? <div key={i} className="flex justify-between gap-3"><Line t={left} /><Line t={right.join("")} /></div> : <Line key={i} t={l} />; })}</div></div></div></Panel>)} />;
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
              <div className="flex flex-col gap-3">{(["line1", "line2"] as const).map((l, k) => <RichText key={l} id={`m-${key}-${i}-${l}`} label={`Line ${k + 1}`} preview={false} value={String(m?.[l] ?? "")} change={(v) => set(["motds", key, i, l], v)} />)}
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
  return <Two left={(
    <Panel title="Menu" action={<select aria-label="Which menu" value={at} onChange={(e) => { setAt(e.target.value); setItem(""); }} className="h-8 max-w-44 rounded-md border border-input bg-background px-2 text-foreground">{menus.map(([k]) => <option key={k}>{k}</option>)}</select>}>
      <div className="flex flex-col gap-4 p-4">
        <RichText id="u-title" label="Title" preview={false} show={null} value={String(m.title ?? "")} change={(v) => set(["menus", at, "title"], v)} />
        <div><ShowButton label="Open this menu in game" what={() => ({ kind: "menu", menu: at, yaml: stringify(m) })} /></div>
        <div aria-label="Menu preview" className="mc-flat overflow-x-auto rounded-md bg-[#c6c6c6] p-2 text-[#404040]"><div className="mb-1 text-[13px]"><MiniMessage text={fill(String(m.title ?? ""))} /></div>
          <div className="grid w-max grid-cols-9 gap-px">{Array.from({ length: rows * 9 }, (_, s) => {
            const b = bySlot.get(s);
            return b ? <button key={s} aria-label={`${b[0]}, ${b[1].material ?? "item"}`} aria-pressed={item === b[0]} title={b[0]} onClick={() => setItem(b[0])} className={`grid size-8 cursor-pointer place-items-center bg-[#8b8b8b] text-[10px] font-bold text-white outline-offset-[-2px] sm:size-9 ${item === b[0] ? "outline-3 outline-[#5261e6]" : "hover:bg-[#a8a8a8]"}`}><Item id={String(b[1].material ?? "?")} /></button> : <span key={s} className="size-8 bg-[#8b8b8b]/45 sm:size-9" />;
          })}</div></div>
        <p className="m-0 text-faint">Click a button to change it. Rows may be centred in the game.</p>
        {items.some(([, i]) => slotsOf(i).length === 0) && <p className="m-0 text-muted-foreground">Without a fixed place: {items.filter(([, i]) => slotsOf(i).length === 0).map(([k]) => <button key={k} onClick={() => setItem(k)} className="mr-2 cursor-pointer underline">{k}</button>)}</p>}
      </div>
    </Panel>)} right={!chosen ? <Panel><Empty>Choose a button in the menu.</Empty></Panel> : (
    <Panel title={item}>
      <div className="flex flex-col gap-4 p-4">
        <RichText id="u-name" label="Name" preview={false} show={null} value={String(chosen.name ?? "")} change={(v) => set([...p, "name"], v)} />
        <Lines id="u-lore" label="Description" rows={3} show={null} value={strings(chosen.lore)} change={(v) => set([...p, "lore"], v)} />
        <div className="flex flex-wrap gap-3"><span className="grid size-9 place-items-center self-end rounded-md bg-[#8b8b8b] text-white"><Item id={String(chosen.material ?? "")} /></span><Field id="u-material" label="Item" value={String(chosen.material ?? "")} onChange={(e) => set([...p, "material"], e.target.value.toUpperCase().replace(/\s/g, "_"))} />
          {chosen.slots === undefined && chosen.slot !== undefined && <div className="flex flex-col gap-1.5"><label htmlFor="u-slot" className="text-muted-foreground">Place</label><select id="u-slot" value={Number(chosen.slot)} onChange={(e) => set([...p, "slot"], Number(e.target.value))} className="h-9 rounded-md border border-input bg-background px-2 text-foreground">{Array.from({ length: rows * 9 }, (_, s) => <option key={s} value={s} disabled={bySlot.has(s) && s !== Number(chosen.slot)}>Row {Math.floor(s / 9) + 1}, {(s % 9) + 1}</option>)}</select></div>}</div>
        <div className="rounded border-2 border-[#2d0a63] bg-[#100010]/95 px-2.5 py-1.5 text-[13px] text-white"><Line t={String(chosen.name ?? "")} />{strings(chosen.lore).map((l, i) => <Line key={i} t={l} />)}</div>
      </div>
    </Panel>)} />;
}

const WHERE: Record<string, string> = {
  primary: "Headings, names and the server's name in front of messages", "primary-dark": "Borders and lines", "primary-light": "The end of fades", highlight: "Commands to type", text: "Ordinary text", muted: "Hints", accent: "Coins, rewards and levels",
  success: "It worked", info: "Tips", error: "Something is wrong", background: "Dark background", surface: "Panels",
};

/** branding.yml: every message, menu and board that says <primary> or <accent> follows. */
function Colours({ y, set }: PageProps) {
  const colours = Object.entries<any>(y.colors ?? {}), hex = /^#[0-9a-f]{6}$/i;
  return <Two left={(
    <Panel title="Colours">{colours.map(([k, v], i) => (
      <div key={k} className={`flex items-center gap-3 px-4 py-2.5 ${i ? "border-t border-border" : ""}`}>
        <input type="color" id={"c-" + k} value={hex.test(String(v)) ? String(v) : "#ffffff"} onChange={(e) => set(["colors", k], e.target.value.toUpperCase())} className="h-9 w-11 shrink-0 cursor-pointer rounded-md border border-input bg-background p-1" />
        <label htmlFor={"c-" + k} className="min-w-0 flex-1"><span className="font-medium">{nameOf(k)}</span><span className="block text-muted-foreground">{WHERE[k] ?? ""}</span></label><span className="text-faint">{String(v)}</span>
        {USUAL.colours[k] && USUAL.colours[k].toLowerCase() !== String(v).toLowerCase() && <button type="button" onClick={() => set(["colors", k], USUAL.colours[k])} className="cursor-pointer text-sidebar-primary hover:underline">Usual</button>}
      </div>))}</Panel>)} right={(
    <Panel title="Preview"><div className="flex flex-col gap-1 rounded-b-lg bg-[#0b0d12] p-4 text-[15px]">
      {["<dark_gray>[<brand>Nano Games</brand>]</dark_gray> <text>Welcome back, <primary>Alex</primary>!", "<dark_gray>[<brand>Nano Games</brand>]</dark_gray> <text>You won <accent>25 coins</accent>.", "<muted>Type <highlight>/games</highlight> to play.", "<success>✔ Saved.", "<info>Tip: hold shift.", "<error>You can't do that here."].map((t) => <Line key={t} t={t} />)}
      <p className="m-0 mt-2 text-faint">Rank colours are set with the ranks.</p></div></Panel>)} />;
}
