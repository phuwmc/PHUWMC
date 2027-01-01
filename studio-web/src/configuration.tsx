import { useCallback, useDeferredValue, useEffect, useMemo, useState } from "react";
import { ChevronDown, ChevronRight, RotateCcw } from "lucide-react";
import { parseDocument } from "yaml";
import { Switch } from "@/components/ui/switch";
import { api, ago, ApiError, type FileInfo, type OwnFile, type ServerRow, type SharingState, type Version } from "./api";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { differences, flatten, nameOf, readComment, readSettings, removeEntry, setValue, type Path, type Setting } from "./lib/settings";
import { ChangeRow, Differences, useChanges } from "./changes";
import { CodeEditor } from "./code";
import { RichText } from "./richtext";
import { isSound, notesOf, SoundPicker, SoundsEditor, written } from "./sounds";
import { useDrafts, useSharedFile, type SharedFile } from "./lib/shared-file";
import { PublishButtons, PublishStatus } from "./publishing";
import { Button, Empty, Notice, Panel, Status } from "./ui";

// The files as PHUWMC ships them, for descriptions and default values. Each is only loaded when it is needed.
const SHIPPED = import.meta.glob<string>(["../../src/main/resources/*.yml", "../../src/main/resources/games/*.yml", "!**/plugin.yml", "!**/config.yml"], { query: "?raw", import: "default" });
/** The text of every settings file PHUWMC ships, for the search. */
export const everyFile = () => Promise.all(EXPECTED.map(async (path) => ({ path, text: await shipped(path), name: fileName(path) })));
// The files that describe one server's own worlds and places (config.yml, network: shared-settings: per-server).
const PER_SERVER = ["spawn", "worlds", "weather-time", "inventories", "portals", "holograms", "boards", "particle-areas"];
const EXPECTED = Object.keys(SHIPPED).map((p) => p.replace("../../src/main/resources/", "")).filter((p) => !PER_SERVER.includes(p.replace(/\.yml$/, "")));
export const shipped = async (path: string) => (await SHIPPED["../../src/main/resources/" + path]?.()) ?? "";

const GROUPS: [string, string[]][] = [
  ["Players and ranks", ["ranks", "levels", "level-rewards", "playtime", "first-join", "rules", "verification", "teams", "cosmetics", "nametags"]],
  ["Chat and messages", ["chat", "messages", "announcements", "antispam", "death-messages", "moderation", "moderation-gui", "motd"]],
  ["Economy and rewards", ["economy", "casino", "coinparty", "community-rewards", "challenges"]],
  ["Lobby and travel", ["hub-items", "parkour", "homes", "tpa", "back", "launchpads", "teleport-fade", "afk", "graves", "sleep"]],
  ["Look and sound", ["moments", "branding", "hud", "tab", "menus", "music", "ambient-sounds", "arrows"]],
  ["Nano Games", ["minigames", "party"]],
];
const NAMES: Record<string, string> = {
  moments: "Moments (titles and sounds)", calm: "Where messages show",
  afk: "AFK", hud: "HUD", motd: "Server list message", tpa: "Teleport requests", ctw: "Capture the Wool", tab: "Tab list", antispam: "Anti-spam",
  "hub-items": "Hotbar items", parkour: "Lobby parkour", coinparty: "Coin parties", teams: "Parties", party: "Nano Games session", minigames: "Minigames, all games",
  "moderation-gui": "Moderation menu", trytodeath: "Try to Death", slimewalls: "Slime Walls", snowdown: "Snowdown", buildbattle: "Build Battle",
  blockparty: "Block Party", colourrun: "Colour Run", turfwars: "Turf Wars", hunters: "Hunters vs Runners", hide: "Hide and Seek", murder: "Murder Mystery",
};
/** "@games/afk.yml" is the games server's own version of afk.yml. */
export const ownerOf = (path: string) => /^@([^/]+)\//.exec(path)?.[1] ?? "";
export const plain = (path: string) => path.replace(/^@[^/]+\//, "");
/** Every server has its own of these, and the Studio changes them for each. */
export const EACH_ITS_OWN = ["holograms.yml", "boards.yml"];
const base = (path: string) => plain(path).replace(/^games\//, "").replace(/\.yml$/, "");
export const fileName = (path: string) => NAMES[base(path)] ?? nameOf(base(path));
const groupOf = (path: string) => (path.startsWith("games/") ? "Each game" : GROUPS.find(([, l]) => l.includes(base(path)))?.[0] ?? "Everything else");
const ORDER = [...GROUPS.map(([g]) => g), "Each game", "Everything else"];

export function ConfigurationPage({ path }: { path: string }) {
  return path ? <FilePage key={path} path={path} /> : <FileList />;
}

const SHARE: Record<string, ["good" | "warn" | "idle", string]> = { on: ["good", "Shares its settings"], restart: ["warn", "Switched on. Restart it in your host's panel"], off: ["idle", "Uses its own files"] };

/** Switching shared settings on, the lobby first. Gone once every server shares. */
function Sharing({ done }: { done: () => void }) {
  const [s, setS] = useState<SharingState | null>(null);
  const [asking, setAsking] = useState("");
  const [error, setError] = useState("");
  useEffect(() => {
    let was = "";
    const load = () => api.sharing().then((r) => { const now = r.servers.map((x) => x.state).join(); if (was && was !== now) done(); was = now; setS(r); }).catch(() => {});
    load();
    const t = window.setInterval(load, 5000);
    return () => window.clearInterval(t);
  }, [done]);
  if (!s || s.servers.length === 0 || s.servers.every((x) => x.state === "on")) return null;
  const lobbyOn = s.servers.some((x) => x.lobby && x.state === "on");
  const nobody = s.servers.every((x) => x.state !== "on");
  const target = s.servers.find((x) => x.server === asking);
  const go = async () => { setError(""); try { toast.success((await api.sharingStart(asking)).what); setS(await api.sharing()); done(); } catch (e) { setError(e instanceof ApiError ? e.message : "Something went wrong."); } };
  return (
    <Panel title="Shared settings are not on everywhere">
      <div className="flex flex-col gap-3 border-b border-border p-4">
        <p className="m-0 max-w-prose text-muted-foreground">{nobody && s.files.count > 0 ? `The ${s.files.count} files below are copies from ${new Date(s.files.newest).toLocaleDateString("en-AU", { day: "numeric", month: "long", year: "numeric" })} that no server uses now, so changes here do nothing yet. ` : "Changes here only reach servers that share their settings. "}Switch it on for the lobby first and restart it. Its files become the starting point. Then do the same for the other server.</p>
        {error && <Notice>{error}</Notice>}
      </div>
      {s.servers.map((x, i) => (
        <div key={x.server} className={`flex flex-wrap items-center gap-x-4 gap-y-2 px-4 py-3 ${i ? "border-t border-border" : ""}`}>
          <span className="w-32 font-medium">{x.server}</span>
          <span className="flex-1"><Status tone={!x.online ? "idle" : SHARE[x.state]?.[0] ?? "warn"} busy={x.online && x.state === "restart"}>{!x.online ? "Offline" : SHARE[x.state]?.[1] ?? "Needs PHUWMC 3.79.0"}</Status></span>
          {x.online && x.state === "off" && <Button disabled={!x.lobby && !lobbyOn} onClick={() => setAsking(x.server)}>{x.lobby ? "Start with this server" : lobbyOn ? "Switch on" : "After the lobby"}</Button>}
        </div>
      ))}
      <Confirm open={!!asking} onOpenChange={(o) => !o && setAsking("")} title={`Switch on shared settings for ${asking}?`} action="Switch on" onConfirm={go}>
        {target?.lobby ? "The files it runs right now become the shared ones. Older copies move to earlier versions." : `At its next restart it takes the shared files in place of its own. A copy of each is kept on ${asking} in backups/settings.`} Spawns, worlds, holograms, boards and config.yml stay its own.
      </Confirm>
    </Panel>
  );
}

type Hit = { path: string; setting: Setting };

function FileList() {
  const [files, setFiles] = useState<FileInfo[] | null>(null);
  const [error, setError] = useState("");
  const [query, setQuery] = useState("");
  const [index, setIndex] = useState<Hit[] | null>(null);
  const drafts = useDrafts();
  const load = useCallback(() => { api.files().then((r) => setFiles(r.files)).catch((e) => setError(e instanceof ApiError ? e.message : "Could not load.")); }, []);
  useEffect(load, [load]);
  const searching = query.trim().length > 1;
  // The settings themselves are only read once someone searches.
  useEffect(() => {
    if (!searching || index || !files) return;
    let live = true;
    Promise.all(files.map(async (f) => flatten(readSettings(await shipped(f.path))).filter((s) => s.kind !== "group").map((setting) => ({ path: f.path, setting }))))
      .then((all) => { if (live) setIndex(all.flat()); });
    return () => { live = false; };
  }, [searching, index, files]);

  const missing = EXPECTED.filter((p) => files && !files.some((f) => f.path === p));
  const words = query.toLowerCase().split(/\s+/).filter(Boolean);
  const has = (text: string) => words.every((w) => text.toLowerCase().includes(w));
  const shown = files?.filter((f) => !searching || has(fileName(f.path) + " " + f.path)) ?? [];
  const hits = searching && index ? index.filter((h) => has(`${fileName(h.path)} ${h.setting.path.join(" ")} ${nameOf(h.setting.key)} ${h.setting.help}`)) : [];
  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="m-0 min-w-48 flex-1 text-xl font-semibold">Configuration centre</h1>
        <input aria-label="Search the settings" id="search-settings" value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Search every setting"
          className="h-9 w-full rounded-md border border-input bg-card px-3 text-foreground placeholder:text-faint sm:w-72" />
      </div>
      {error && <Notice>{error}</Notice>}
      <Sharing done={load} />
      {!files ? !error && <p className="text-muted-foreground">Loading…</p> : files.length === 0 ? (
        <Panel><Empty>No server shares its settings yet.</Empty></Panel>
      ) : (
        <>
          {ORDER.map((g) => {
            const list = shown.filter((f) => groupOf(f.path) === g).sort((a, b) => fileName(a.path).localeCompare(fileName(b.path)));
            return list.length > 0 && (
              <Panel key={g} title={g}>
                <div className="grid gap-px p-1.5 sm:grid-cols-2 lg:grid-cols-3">
                  {list.map((f) => (
                    <a key={f.path} href={`#/configuration/${f.path}`} className="flex items-center gap-2 rounded-md px-2.5 py-2 text-foreground no-underline hover:bg-accent/60">
                      <span className="min-w-0 flex-1 truncate">{fileName(f.path)}</span>
                      {drafts.includes(f.path) ? <span className="text-[11px] text-warn">Unpublished</span> : <span className="text-[11px] text-faint">{f.path}</span>}
                    </a>
                  ))}
                </div>
              </Panel>
            );
          })}
          {searching && (
            <Panel title={index ? `Settings (${hits.length})` : "Settings"}>
              {!index ? <Empty>Searching…</Empty> : hits.length === 0 ? <Empty>No setting matches.</Empty> : hits.slice(0, 60).map((h, i) => (
                <a key={i} href={`#/configuration/${h.path}?${encodeURIComponent(h.setting.path.join("."))}`} className={`block px-4 py-2.5 text-foreground no-underline hover:bg-accent/40 ${i ? "border-t border-border" : ""}`}>
                  {nameOf(h.setting.key)} <span className="text-faint">{fileName(h.path)}{h.setting.path.length > 1 && " / " + h.setting.path.slice(0, -1).join(" / ")}</span>
                  {h.setting.help && <span className="mt-0.5 line-clamp-1 block text-muted-foreground">{h.setting.help}</span>}
                </a>
              ))}
              {hits.length > 60 && <Empty>The first 60 are shown. Type another word to narrow it down.</Empty>}
            </Panel>
          )}
          {!searching && missing.length > 0 && <Notice tone="warn">Not here yet: {missing.join(", ")}. Every other settings file is shared. {missing.length > 1 ? "These come" : "This one comes"} from your servers by {missing.length > 1 ? "themselves" : "itself"} once the plugin there is up to date and that part is switched on (modules in config.yml).</Notice>}
          <p className="m-0 text-faint">These settings are the same on every server. Spawns, worlds, holograms, boards and config.yml belong to each server and are not changed from here.</p>
        </>
      )}
    </>
  );
}

function FilePage({ path: address }: { path: string }) {
  const [path, wanted] = address.split("?");
  const f = useSharedFile(path);
  // What takes long to work out follows a moment after what is typed.
  const text = useDeferredValue(f.text);
  const [ship, setShip] = useState("");
  const [filter, setFilter] = useState(wanted && wanted !== "text" ? decodeURIComponent(wanted) : "");
  const [raw, setRaw] = useState(wanted === "text");
  useEffect(() => { shipped(plain(path)).then(setShip); }, [path]);
  const mistake = useMemo(() => parseDocument(text).errors[0], [text]), problem = mistake?.message.split("\n")[0];
  const settings = useMemo(() => (problem ? [] : readSettings(text, ship)), [text, ship, problem]);
  const defaults = useMemo(() => new Map(flatten(ship ? readSettings(ship) : []).map((s) => [JSON.stringify(s.path), s.value])), [ship]);
  const pending = useMemo(() => (f.file && f.dirty && !problem ? differences(f.file.content, text) : []), [f.file, f.dirty, text, problem]);
  const words = filter.toLowerCase().split(/\s+/).filter(Boolean);
  const matches = (s: Setting): boolean => {
    const own = `${s.path.join(".")} ${nameOf(s.key)} ${s.help}`.toLowerCase();
    return words.every((w) => own.includes(w)) || (s.children?.some(matches) ?? false);
  };
  const intro = useMemo(() => {
    const top = /^((?:[ \t]*#.*\n|\s*\n)+)/.exec(ship || f.text)?.[1] ?? "";
    const paragraphs = top.replace(/^[ \t]*#/gm, "").split(/\n[ \t]*\n/).slice(0, -1);
    const plain = paragraphs.map((p) => readComment(p.split("\n").filter((l) => !/^\s*((PHUWMC Core|Nano Games) - |Apply changes? )/i.test(l)).join("\n")).help).filter(Boolean);
    return plain[0] ?? "";
  }, [ship, f.text]);

  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        <div className="min-w-48 flex-1"><a href="#/configuration" className="text-muted-foreground hover:text-foreground">Configuration centre</a>
          <h1 className="m-0 mt-0.5 text-xl font-semibold">{fileName(path)}{ownerOf(path) && <span className="text-muted-foreground"> on {ownerOf(path)} only</span>}</h1></div>
        <PublishButtons f={f} blocked={!!problem} />
      </div>
      <Versions path={path} dirty={f.dirty} />
      {f.file && <p className="m-0 text-faint">Saved {ago(Date.now() - f.file.updated)} from {f.file.origin === "studio" ? "the Studio" : f.file.origin}, {new Date(f.file.updated).toLocaleString("en-AU", { day: "numeric", month: "short", year: "numeric", hour: "numeric", minute: "2-digit" })}.</p>}
      {f.error && <Notice>{f.error}</Notice>}
      {!f.file ? !f.error && <p className="text-muted-foreground">Loading…</p> : (
        <div className="grid items-start gap-5 lg:grid-cols-[minmax(0,1fr)_300px]">
          <div className="flex min-w-0 flex-col gap-4">
            <div className="flex flex-wrap items-center gap-2">
              <input aria-label="Filter this file" id="filter-settings" value={filter} onChange={(e) => setFilter(e.target.value)} placeholder="Filter these settings" disabled={raw}
                className="h-9 min-w-48 flex-1 rounded-md border border-input bg-card px-3 text-foreground placeholder:text-faint" />
              <Button variant="outline" className="h-9" disabled={raw && !!problem} onClick={() => setRaw(!raw)}>{raw ? "Back to the form" : "Edit as text"}</Button>
            </div>
            {intro && !raw && !filter && <p className="m-0 whitespace-pre-line text-muted-foreground">{intro}</p>}
            {problem && <Notice>This file has a mistake and cannot be published yet: {problem}</Notice>}
            {raw || problem ? (
              <CodeEditor label={path} value={f.text} change={f.setText} wrong={mistake && problem ? { line: (mistake.linePos?.[0].line ?? 1) - 1, what: problem } : null} />
            ) : (
              <Panel>
                {settings.filter(matches).length === 0 ? <Empty>No setting here matches.</Empty>
                  : settings.filter(matches).map((s, i) => <Row key={s.key} s={s} first={i === 0} f={f} defaults={defaults} matches={matches} filtering={words.length > 0} depth={0} openRaw={() => setRaw(true)} />)}
              </Panel>
            )}
          </div>
          <div className="flex min-w-0 flex-col gap-5">
            {f.dirty && !problem && <Panel title="Your changes"><div className="p-4"><Differences list={pending} undo={(d) => f.setText(d.from === undefined ? removeEntry(f.text, d.path) : setValue(f.text, d.path, d.from))} /></div></Panel>}
            <PublishStatus dirty={f.dirty} result={f.result} />
            <History f={f} path={path} />
          </div>
        </div>
      )}
    </>
  );
}

/** Which servers this version of the file is for, and giving one server its own. */
function Versions({ path, dirty }: { path: string; dirty: boolean }) {
  const file = plain(path), owner = ownerOf(path);
  const [own, setOwn] = useState<OwnFile[]>([]);
  const [servers, setServers] = useState<ServerRow[]>([]);
  const [asking, setAsking] = useState<{ server: string; action: "make" | "drop" } | null>(null);
  const [error, setError] = useState("");
  const load = () => { api.files().then((r) => setOwn(r.own.filter((o) => o.path === file))).catch(() => {}); api.servers().then((r) => setServers(r.servers)).catch(() => {}); };
  useEffect(load, [file]);
  const has = (s: string) => own.some((o) => o.server === s);
  const go = async () => {
    if (!asking) return;
    try {
      toast.success((await api.own(asking.server, file, asking.action)).what);
      window.location.hash = asking.action === "make" ? `#/configuration/@${asking.server}/${file}` : `#/configuration/${file}`;
      load();
    } catch (e) { setError(e instanceof ApiError ? e.message : "Something went wrong."); }
  };
  if (servers.length < 2 || EACH_ITS_OWN.includes(file)) return null;
  const tab = (on: boolean) => `rounded-md px-3 py-1.5 no-underline ${on ? "bg-accent font-medium text-foreground" : "text-muted-foreground hover:text-foreground"}`;
  return (
    <div className="flex flex-wrap items-center gap-1.5">
      <a href={`#/configuration/${file}`} aria-current={!owner ? "page" : undefined} className={tab(!owner)}>{own.length ? "Every other server" : "Every server"}</a>
      {servers.map((s) => (has(s.server) || owner === s.server ? <a key={s.server} href={`#/configuration/@${s.server}/${file}`} aria-current={owner === s.server ? "page" : undefined} className={tab(owner === s.server)}>{s.server} only</a>
        : <Button key={s.server} variant="ghost" disabled={dirty} onClick={() => setAsking({ server: s.server, action: "make" })}>Different on {s.server}…</Button>))}
      {owner && <Button variant="outline" className="ml-auto" disabled={dirty} onClick={() => setAsking({ server: owner, action: "drop" })}>Use the shared version again</Button>}
      {error && <Notice>{error}</Notice>}
      <Confirm open={!!asking} onOpenChange={(o) => !o && setAsking(null)} title={asking?.action === "make" ? `Give ${asking.server} its own ${fileName(file)}?` : `Use the shared version on ${asking?.server}?`} action={asking?.action === "make" ? "Give it its own" : "Use the shared version"} onConfirm={go}>
        {asking?.action === "make" ? `It starts as a copy. From then on, changes for every server no longer reach ${asking.server} in this file; you change it there separately.` : `${asking?.server}'s own version is dropped, and it takes the one the other servers use.`}
      </Confirm>
    </div>
  );
}

export type RowProps = { name?: string; s: Setting; first: boolean; f: SharedFile; defaults: Map<string, unknown>; matches: (s: Setting) => boolean; filtering: boolean; depth: number; openRaw: () => void };

export function Row({ name, s, first, f, defaults, matches, filtering, depth, openRaw }: RowProps) {
  const [open, setOpen] = useState(false);
  const id = "s-" + s.path.join(".");
  const key = JSON.stringify(s.path);
  const change = (value: unknown) => f.setText(setValue(f.text, s.path as Path, value));
  const rule = first ? "" : "border-t border-border";
  if (s.kind === "group") {
    const showing = open || filtering;
    const inside = s.children!.filter((c) => !filtering || matches(c));
    // A group whose own name matched shows everything in it.
    const list = inside.length ? inside : s.children!;
    return (
      <div className={rule}>
        <button onClick={() => setOpen(!open)} aria-expanded={showing} className="flex w-full items-start gap-2 px-4 py-3 text-left hover:bg-accent/40">
          <span className="mt-0.5 text-faint">{showing ? <ChevronDown size={14} /> : <ChevronRight size={14} />}</span>
          <span className="min-w-0 flex-1"><span className="font-medium">{s.section || nameOf(s.key)}</span> <span className="text-faint">{s.children!.length} settings</span>
            {s.help && <span className={`mt-0.5 block whitespace-pre-line text-muted-foreground ${showing ? "" : "line-clamp-2"}`}>{s.help}</span>}</span>
        </button>
        {showing && <div className="ml-4 border-l border-border">{list.map((c, i) => <Row key={c.key} s={c} first={i === 0} f={f} defaults={defaults} matches={matches} filtering={filtering} depth={depth + 1} openRaw={openRaw} />)}</div>}
      </div>
    );
  }
  const known = defaults.has(key);
  const differs = known && JSON.stringify(defaults.get(key)) !== JSON.stringify(s.value);
  const wide = s.kind === "list" || soundsIn(s.value) || isSoundList(s.key) || (s.kind === "text" && (String(s.value).length > 34 || isText(s.value) || isSound(s.key, s.value)));
  return (
    <div className={`flex gap-x-6 gap-y-2.5 px-4 py-3 ${rule} ${wide ? "flex-col" : "flex-wrap items-start"}`}>
      <div className="min-w-52 flex-1">
        <label htmlFor={id} className="font-medium">{name ?? nameOf(s.key)}</label>
        {s.help && <p className="m-0 mt-0.5 max-w-prose whitespace-pre-line text-muted-foreground">{s.help}</p>}
        {differs && (
          <p className="m-0 mt-1 flex flex-wrap items-center gap-2 text-faint">
            <span className="min-w-0 break-words">Default: {show(defaults.get(key))}</span>
            <button onClick={() => change(defaults.get(key))} aria-label={`Set ${nameOf(s.key)} back to its default`} className="inline-flex cursor-pointer items-center gap-1 text-sidebar-primary hover:underline"><RotateCcw size={12} />Use default</button>
          </p>
        )}
      </div>
      <Control id={id} s={s} change={change} openRaw={openRaw} />
    </div>
  );
}

/** Text players read, and not the name of a thing. */
const isText = (v: unknown) => typeof v === "string" && /<[a-z#/!][^>]*>|%\w+%|[&§][0-9a-f]/i.test(v);
type SoundEntry = { sound: string; volume?: number; pitch?: number };
const soundsIn = (v: unknown): v is SoundEntry[] => Array.isArray(v) && v.length > 0 && v.every((x) => x && typeof x === "object" && typeof (x as SoundEntry).sound === "string");

/** "open-sound: []": a list of sounds with none in it yet. */
const isSoundList = (key: string) => /(^|-)sound$/.test(key);
const show = (v: unknown) => (soundsIn(v) ? v.map((x) => x.sound.replace(/^minecraft:/, "")).join(", ") : typeof v === "boolean" ? (v ? "on" : "off") : Array.isArray(v) ? v.join(", ") || "empty" : String(v) === "" ? "empty" : String(v));
const BOX = "h-9 min-w-0 rounded-md border border-input bg-background px-3 text-foreground transition-colors hover:border-ring/50";

function Control({ id, s, change, openRaw }: { id: string; s: Setting; change: (v: unknown) => void; openRaw: () => void }) {
  if (s.kind === "toggle") return <Switch id={id} checked={s.value as boolean} onCheckedChange={change} />;
  if (s.kind === "number") return <NumberBox id={id} value={s.value as number} change={change} />;
  if (s.kind === "colour") {
    return (
      <div className="flex gap-2">
        <input type="color" aria-label={`${nameOf(s.key)} picker`} value={s.value as string} onChange={(e) => change(e.target.value.toUpperCase())} className="h-9 w-11 shrink-0 cursor-pointer rounded-md border border-input bg-background p-1" />
        <Typed id={id} value={s.value as string} change={change} className={BOX + " w-28"} />
      </div>
    );
  }
  if (soundsIn(s.value) || (Array.isArray(s.value) && s.value.length === 0 && isSoundList(s.key))) return <SoundsEditor id={id} value={notesOf(s.value)} change={(v) => change(written(v))} />;
  if (s.kind === "text" && isSound(s.key, s.value)) return <SoundPicker id={id} value={s.value as string} change={change} />;
  if (s.kind === "text" && isText(s.value)) return <RichText id={id} value={s.value as string} change={change} words={wordsIn(s.value as string)} />;
  if (s.kind === "text") return <Typed id={id} value={s.value as string} change={change} className={`${BOX} ${String(s.value).length > 34 ? "w-full" : "w-64 max-w-full"}`} />;
  if (s.kind === "list") return <ListBox id={id} value={s.value as unknown[]} change={change} />;
  return <Button variant="outline" onClick={openRaw}>Edit as text</Button>;
}

/** Keeps what is being typed on screen, and stores it when the box is left or Enter is pressed. */
function Typed({ id, value, change, className }: { id: string; value: string; change: (v: string) => void; className: string }) {
  const [typed, setTyped] = useState(value);
  useEffect(() => setTyped(value), [value]);
  const done = () => { if (typed !== value) change(typed); };
  return <input id={id} value={typed} onChange={(e) => setTyped(e.target.value)} onBlur={done} onKeyDown={(e) => { if (e.key === "Enter") done(); }} className={className} />;
}

function NumberBox({ id, value, change }: { id: string; value: number; change: (v: number) => void }) {
  const [typed, setTyped] = useState(String(value));
  useEffect(() => setTyped(String(value)), [value]);
  const n = typed.trim() === "" ? NaN : Number(typed);
  const done = () => { if (Number.isFinite(n) && n !== value) change(n); else setTyped(String(value)); };
  return <input id={id} inputMode="decimal" value={typed} aria-invalid={!Number.isFinite(n)} onChange={(e) => setTyped(e.target.value)} onBlur={done}
    onKeyDown={(e) => { if (e.key === "Enter") done(); }} className={`${BOX} w-28 ${Number.isFinite(n) ? "" : "border-destructive"}`} />;
}

/** <player>, <amount>...: the words in a text that are no colour or style, so the plugin fills them in. */
export const wordsIn = (t: string) => [...new Set([...t.matchAll(/<([a-z][a-z0-9_-]*)>/g)].map((m) => m[1]))].filter((w) => !KNOWN.has(w));
const KNOWN = new Set("black dark_blue dark_green dark_aqua dark_red dark_purple gold gray grey dark_gray dark_grey blue green aqua red light_purple yellow white primary primary-dark primary_dark primary-light primary_light brand prestige highlight background surface accent success info error muted text bold b italic i em underlined u strikethrough st obfuscated obf reset newline br coin prefix rainbow".split(" "));

function ListBox({ id, value, change }: { id: string; value: unknown[]; change: (v: unknown[]) => void }) {
  const text = value.map(String).join("\n");
  const [typed, setTyped] = useState(text);
  useEffect(() => setTyped(text), [text]);
  const numbers = value.length > 0 && value.every((v) => typeof v === "number");
  const done = () => {
    if (typed === text) return;
    // Blank lines count in a list of texts (an empty line on a hologram), but not one left at the end.
    const lines = typed.replace(/\n$/, "").split("\n");
    const next = typed.trim() === "" ? [] : numbers ? lines.map((l) => l.trim()).filter((l) => l !== "" && Number.isFinite(Number(l))).map(Number) : lines;
    if (JSON.stringify(next.map(String)) === JSON.stringify(value.map(String))) setTyped(text);
    else change(next);
  };
  if (!numbers && value.some(isText)) return <RichText id={id} rows={2} value={text} change={(v) => change(v === "" ? [] : v.split("\n"))} hint="One per line." words={wordsIn(text)} />;
  return (
    <div className="w-full">
      <textarea id={id} rows={Math.min(8, Math.max(2, typed.split("\n").length))} value={typed} onChange={(e) => setTyped(e.target.value)} onBlur={done}
        className="w-full rounded-md border border-input bg-background px-3 py-2 text-foreground transition-colors hover:border-ring/50" />
      <p className="m-0 mt-1 text-faint">One per line.</p>
    </div>
  );
}

function History({ f, path }: { f: SharedFile; path: string }) {
  const [versions, setVersions] = useState<Version[] | null>(null);
  const [error, setError] = useState("");
  useEffect(() => { api.history(path).then((r) => setVersions(r.versions)).catch(() => setError("Could not load the earlier versions.")); }, [path, f.file?.hash]);
  const changes = useChanges();
  const restore = (v: Version) => api.version(path, v.id).then((r) => { setError(""); f.setText(r.content); }).catch((e) => setError(e instanceof ApiError ? e.message : "Could not load that version."));
  const now = Date.now();
  const mine = changes.list?.filter((c) => c.path === path) ?? [];
  return (
    <>
    {mine.length > 0 && <Panel title="Changes">{mine.map((c, i) => <ChangeRow key={c.id} c={c} first={i === 0} name={false} done={() => { changes.load(); f.reload(); }} />)}</Panel>}
    <Panel title="Earlier versions">
      {error && <div className="p-3"><Notice>{error}</Notice></div>}
      {!versions ? !error && <Empty>Loading…</Empty> : versions.length === 0 ? <Empty>This file has not been changed yet.</Empty> : versions.map((v, i) => (
        <div key={v.id} className={`flex items-center gap-3 px-4 py-2.5 ${i ? "border-t border-border" : ""}`}>
          <span className="min-w-0 flex-1">{ago(now - v.updated)}<span className="block text-faint">from {v.origin === "studio" ? "the Studio" : v.origin}</span></span>
          <Button variant="outline" onClick={() => restore(v)}>Bring back</Button>
        </div>
      ))}
      {versions && versions.length > 0 && <p className="m-0 border-t border-border px-4 py-3 text-faint">Bringing one back puts it in the editor. Nothing reaches a server until you publish.</p>}
    </Panel>
    </>
  );
}
