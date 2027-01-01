import { useEffect, useMemo, useState, type ReactNode } from "react";
import { parseDocument } from "yaml";
import { api } from "./api";
import { Holograms } from "./holograms";
import { BrandProvider, readBrand } from "./lib/brand";
import { Colours } from "./colours";
import { Menus } from "./menus";
import { Moments } from "./moments";
import { Screen } from "./screen";
import { Themes } from "./themes";
import { Switch } from "@/components/ui/switch";
import { MiniMessage } from "./lib/minimessage";
import { fill, RichText, type RichProps } from "./richtext";
import { nameOf, putValue, setValue, type Path } from "./lib/settings";
import { useSharedFile, type SharedFile } from "./lib/shared-file";
import { PublishButtons, PublishStatus } from "./publishing";
import { Button, Empty, inView, Notice, Panel } from "./ui";

const TABS = [["screen", "Whole screen", ""], ["", "Tab list", "tab.yml"], ["sidebar", "Sidebar and bars", "hud.yml"], ["motd", "Server list", "motd.yml"], ["colours", "Colours", "branding.yml"], ["moments", "Moments", ""], ["menus", "Menus", "menus.yml"], ["holograms", "Holograms", ""], ["themes", "Themes", ""]] as const;

const Line = ({ t }: { t: string }) => <div className="min-h-5 whitespace-pre-wrap">{t ? <MiniMessage text={fill(t)} /> : " "}</div>;
const strings = (v: unknown): string[] => (Array.isArray(v) ? v.map((x) => String(x ?? "")) : v === undefined || v === null ? [] : [String(v)]);

function Lines({ id, label, value, change, rows = 6, show }: { id: string; label: string; value: string[]; change: (v: string[]) => void; rows?: number; show?: RichProps["show"] }) {
  return <RichText id={id} label={label} rows={rows} value={value.join("\n")} change={(v) => change(v === "" ? [] : v.split("\n"))} preview={false} show={show} />;
}

/** tab: "sidebar", or "@theme-3/sidebar" for the same page of a theme that is kept aside. */
export function AppearancePage({ tab = "" }: { tab?: string }) {
  const theme = /^@(theme-\d+)\/?/.exec(tab)?.[1] ?? "", own = theme ? `@${theme}/` : "";
  const tabs = TABS.filter(([, , file]) => !theme || (file && file !== "menus.yml"));
  const [id, , file] = tabs.find(([t]) => t === tab.replace(/^@theme-\d+\/?/, "").split("/")[0]) ?? tabs.find(([t]) => t === "")!;
  const [name, setName] = useState("");
  useEffect(() => { if (theme) api.themes().then((r) => setName(r.themes.find((t) => "theme-" + t.id === theme)?.name ?? "")).catch(() => {}); }, [theme]);
  return (
    <>
      <h1 className="m-0 text-xl font-semibold">{theme ? name || "Theme" : "Appearance"}</h1>
      {theme && <Notice tone="warn">You are changing the theme {name}, and not what players see now. <a href="#/appearance/themes" className="underline">Back to the themes</a></Notice>}
      <nav aria-label="Appearance" className="flex gap-1 overflow-x-auto border-b border-border">
        {tabs.map(([t, label]) => <a key={t} href={`#/appearance${own || t ? "/" : ""}${own}${t}`} ref={t === id ? inView : undefined} aria-current={t === id ? "page" : undefined} className={`-mb-px border-b-2 px-3 py-2 whitespace-nowrap no-underline ${t === id ? "border-ring font-medium text-foreground" : "border-transparent text-muted-foreground hover:text-foreground"}`}>{label}</a>)}
      </nav>
      {id === "screen" ? <Screen /> : id === "themes" ? <Themes /> : id === "moments" ? <Moments picked={tab.slice("moments/".length)} /> : id === "holograms" ? <Holograms /> : theme ? <OfTheme owner={own}><Editor key={own + file} file={own + file} id={id} /></OfTheme> : <Editor key={file} file={file} id={id} />}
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
      {bad ? <Notice>{file} has a mistake in it. <a href={`#/configuration/${file}?text`} className="underline">Open it as text</a> to put it right.</Notice> : id === "colours" ? <BrandProvider brand={readBrand(f.text)}>{page}</BrandProvider> : page}
      {!theme && (f.dirty || f.result) && <PublishStatus dirty={f.dirty} result={f.result} />}
    </>
  );
}

export type PageProps = { y: any; set: (path: Path, v: unknown) => void; f: SharedFile };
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

const BARS: Record<string, string> = { pink: "#ec00b8", blue: "#00b7ec", red: "#ec3500", green: "#1dec00", yellow: "#e9ec00", purple: "#7b00ec", white: "#ececec" };
const PARTS: [string, string][] = [["progress", "In one piece"], ["notched_6", "6 parts"], ["notched_10", "10 parts"], ["notched_12", "12 parts"], ["notched_20", "20 parts"]];

/** The bars at the top of the screen and the line over the hotbar (hud.yml). */
function Overlays({ y, put }: { y: any; put: (path: Path, v: unknown) => void }) {
  const select = "h-9 rounded-md border border-input bg-background px-2 text-foreground", action = y["action-bar"] ?? {};
  return (
    <>
      {Object.entries<any>(y["boss-bars"] ?? {}).filter(([, b]) => b && typeof b === "object").map(([k, b]) => { const full = Number(b.progress), part = Number.isFinite(full) ? Math.max(0, Math.min(1, full)) : 0.4, cuts = Number(/\d+/.exec(String(b.style))?.[0] ?? 0); return (
        <Panel key={k} title={`Boss bar: ${nameOf(k)}`} action={<Switch aria-label={`Boss bar ${nameOf(k)} on or off`} checked={b.enabled !== false} onCheckedChange={(v) => put(["boss-bars", k, "enabled"], v)} />}>
          <div className="flex flex-col gap-4 p-4"><RichText id={`s-bar-${k}`} label="Text" preview={false} show={null} value={String(b.text ?? "")} change={(v) => put(["boss-bars", k, "text"], v)} />
            <div className="rounded bg-[#7b9cbd] px-4 py-2 text-center text-[14px] text-white"><Line t={String(b.text ?? "")} /><span className="relative mx-auto mt-1 block h-2 max-w-72 bg-black/50"><span className="block h-full" style={{ width: part * 100 + "%", background: BARS[b.color] ?? BARS.white }} />{cuts > 0 && Array.from({ length: cuts - 1 }, (_, i) => <span key={i} className="absolute top-0 h-full w-px bg-black/70" style={{ left: ((i + 1) / cuts) * 100 + "%" }} />)}</span></div>
            <div className="flex flex-wrap gap-3"><label className="flex flex-col gap-1.5 text-muted-foreground">Colour<select id={`s-bar-${k}-color`} value={String(b.color ?? "white")} onChange={(e) => put(["boss-bars", k, "color"], e.target.value)} className={select}>{Object.keys(BARS).map((c) => <option key={c} value={c}>{nameOf(c)}</option>)}</select></label>
              <label className="flex flex-col gap-1.5 text-muted-foreground">Look<select value={String(b.style ?? "progress")} onChange={(e) => put(["boss-bars", k, "style"], e.target.value)} className={select}>{PARTS.map(([v, n]) => <option key={v} value={v}>{n}</option>)}</select></label>
              <label className="flex flex-col gap-1.5 text-muted-foreground">How full<select value={Number.isFinite(full) ? "fixed" : String(b.progress)} onChange={(e) => put(["boss-bars", k, "progress"], e.target.value === "fixed" ? 1 : e.target.value)} className={select}><option value="fixed">Always the same</option><option value="%xp_progress%">As far as their level is</option>{!Number.isFinite(full) && b.progress !== "%xp_progress%" && <option value={String(b.progress)}>{String(b.progress)}</option>}</select></label>
              {Number.isFinite(full) && <label className="flex min-w-32 flex-1 flex-col gap-1.5 text-muted-foreground">{Math.round(part * 100)}%<input type="range" min={0} max={1} step={0.05} value={part} onChange={(e) => put(["boss-bars", k, "progress"], Number(e.target.value))} className="h-9 w-full cursor-pointer accent-[#ffaa00]" /></label>}</div></div>
        </Panel>); })}
      <Panel title="Line over the hotbar" action={<Switch aria-label="Line over the hotbar on or off" checked={action.enabled === true} onCheckedChange={(v) => put(["action-bar", "enabled"], v)} />}>
        <div className="p-4"><RichText id="s-action" label="Text" place="actionbar" preview={false} show={(text) => ({ kind: "actionbar", text, style: "plain" })} value={String(action.text ?? "")} change={(v) => put(["action-bar", "text"], v)} /></div>
      </Panel>
    </>
  );
}

function Sidebar({ y, set, f }: PageProps) {
  const ids = Object.keys(y.sidebars ?? {});
  const [at, setAt] = useState(ids[0] ?? "");
  const s = y.sidebars?.[at];
  if (!s) return <Panel><Empty>There are no sidebars in hud.yml.</Empty></Panel>;
  const title = strings(s.title), lines = strings(s.lines);
  return <Two left={(
    <><Panel title="Sidebar" action={<Switch aria-label="Sidebar on or off" checked={s.enabled !== false} onCheckedChange={(v) => set(["sidebars", at, "enabled"], v)} />}>
      <div className="flex flex-col gap-4 p-4">
        {ids.length > 1 && <div className="flex flex-col gap-1.5"><label htmlFor="s-which" className="text-muted-foreground">Which one</label><select id="s-which" value={at} onChange={(e) => setAt(e.target.value)} className="h-9 rounded-md border border-input bg-background px-2 text-foreground">{ids.map((i) => <option key={i}>{i}</option>)}</select></div>}
        {title.length > 1 ? <Lines id="s-title" label="Title, one after another" rows={2} value={title} change={(v) => set(["sidebars", at, "title"], v)} /> : <RichText id="s-title" label="Title" preview={false} value={title[0] ?? ""} change={(v) => set(["sidebars", at, "title"], v)} />}
        <Lines id="s-lines" label="Lines, 15 at most" value={lines} change={(v) => set(["sidebars", at, "lines"], v)} />
        {lines.length > 15 && <Notice tone="warn">Only the first 15 lines are shown in the game.</Notice>}
        <p className="m-0 text-faint">A game being played shows its own sidebar, set in that game's settings.</p>
      </div>
    </Panel><Overlays y={y} put={(path, v) => f.setText(putValue(f.text, path, v))} /></>)} right={(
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
