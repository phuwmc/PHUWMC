// messages.yml: every sentence players see, by what it belongs to, with how it looks.
import { useEffect, useMemo, useState } from "react";
import { parse, parseDocument } from "yaml";
import { api } from "./api";
import { shipped, wordsIn } from "./configuration";
import { MiniMessage } from "./lib/minimessage";
import { addEntry, nameOf, setValue, valueAt, type Path } from "./lib/settings";
import { useSharedFile } from "./lib/shared-file";
import { PublishButtons, PublishStatus } from "./publishing";
import { fill, RichText } from "./richtext";
import { ShowButton } from "./show";
import { SoundPicker } from "./sounds";
import { Empty, Notice, Panel } from "./ui";

type Message = { path: string[]; group: string; text: string; list: boolean; section: boolean; style: string; channel: string; sound: string; usual: string };
const GROUPS: Record<string, string> = {
  "": "In general", "afk-pool": "AFK Pool", tpa: "Teleport requests", blockcmd: "Blocked commands", messaging: "Private messages", teams: "Parties", coinparty: "Coin parties", phuwmc: "Plugin commands", hud: "Sidebar", motd: "Server list", tab: "Tab list",
  weathertime: "Weather and time", verify: "Verification", back: "Way back (/back)", claw: "Claw machine", prefixes: "Prefixes", styles: "Styles", boosts: "Double coins events",
};
const NOT_SENT = ["prefix", "prefixes", "styles"];
const isMap = (v: unknown): v is Record<string, any> => !!v && typeof v === "object" && !Array.isArray(v);
const joined = (v: unknown) => (Array.isArray(v) ? v.map((x) => String(x ?? "")).join("\n") : String(v ?? ""));

function read(own: any, usual: any): Message[] {
  const out: Message[] = [];
  const walk = (a: any, b: any, path: string[]) => {
    for (const k of [...new Set([...Object.keys(isMap(b) ? b : {}), ...Object.keys(isMap(a) ? a : {})])]) {
      const mine = isMap(a) ? a[k] : undefined, ship = isMap(b) ? b[k] : undefined, v = mine ?? ship, p = [...path, k];
      if (isMap(v) && !("text" in v)) { walk(mine, ship, p); continue; }
      const s = isMap(v) ? v : null, sound = s?.sound;
      out.push({ path: p, group: p.length > 1 ? p[0] : "", text: joined(s ? s.text : v), list: Array.isArray(s ? s.text : v), section: !!s, style: String(s?.style ?? "default"), channel: String(s?.channel ?? "chat"),
        sound: Array.isArray(sound) ? String(sound[0]?.sound ?? sound[0] ?? "") : String(sound ?? ""), usual: joined(isMap(ship) ? ship.text : ship) });
    }
  };
  walk(own, usual, []);
  return out;
}

/** calm.yml moves some lines out of chat: a key there may have * for any one part. */
const inList = (list: unknown, key: string) => Array.isArray(list) && list.some((p) => new RegExp("^" + String(p).split("*").map((x) => x.replace(/[.\\+?^$()[\]{}|]/g, "\\$&")).join("[^.]*") + "$").test(key));

export function Messages() {
  const f = useSharedFile("messages.yml");
  const [ship, setShip] = useState("");
  const [calm, setCalm] = useState<any>({});
  const [group, setGroup] = useState("minigames");
  const [query, setQuery] = useState("");
  const [open, setOpen] = useState("");
  useEffect(() => { shipped("messages.yml").then(setShip); api.file("calm.yml").then((c) => setCalm(parse(c.content) ?? {})).catch(() => shipped("calm.yml").then((t) => setCalm(parse(t) ?? {}))); }, []);
  const doc = useMemo(() => parseDocument(f.text), [f.text]);
  const bad = doc.errors.length > 0;
  const own = useMemo(() => (bad ? {} : doc.toJS() ?? {}), [doc, bad]), usual = useMemo(() => parse(ship) ?? {}, [ship]);
  const all = useMemo(() => read(own, usual), [own, usual]);
  if (!f.file) return f.error ? <Notice>{f.error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  const styles: Record<string, string> = { ...usual.styles, ...own.styles }, prefixes: Record<string, string> = { ...usual.prefixes, ...own.prefixes }, prefix = String(own.prefix ?? usual.prefix ?? "");
  const dressed = (m: Message, text: string) => ((NOT_SENT.includes(m.path[0]) ? "<message>" : styles[m.style] ?? styles.default) ?? "<message>").replace("<message>", text).replace(/<prefix(?::([\w-]+))?>/g, (_, n) => (n ? prefixes[n] ?? "" : prefix));
  const how = (m: Message) => { const key = m.path.join("."); return calm.enabled === false ? "" : inList(calm.hide, key) ? "hide" : inList(calm.title, key) ? "title" : inList(calm.actionbar, key) || m.channel === "actionbar" ? "actionbar" : ""; };
  const words = query.toLowerCase().split(/\s+/).filter(Boolean);
  const shown = words.length ? all.filter((m) => { const t = `${m.path.join(" ")} ${m.text.replace(/<[^>]*>/g, "")}`.toLowerCase(); return words.every((w) => t.includes(w)); }) : all.filter((m) => m.group === group);
  const groups = [...new Set(all.map((m) => m.group))];
  const put = (path: Path, value: unknown) => {
    if (valueAt(f.text, path) !== undefined) return f.setText(setValue(f.text, path, value));
    // Not in this file yet (a newer version of the plugin added it): only this one is written.
    const parent = path.slice(0, -1);
    f.setText(valueAt(f.text, parent) !== undefined || parent.length === 0 ? addEntry(f.text, parent, String(path.at(-1)), value) : setValue(f.text, path, value));
  };
  const name = (g: string) => GROUPS[g] ?? nameOf(g);
  return (
    <>
      <div className="flex flex-wrap items-center gap-3"><p className="m-0 min-w-56 flex-1 text-muted-foreground">Everything the plugin says to players. Empty a message to stop it being sent.</p><PublishButtons f={f} /></div>
      {f.error && <Notice>{f.error}</Notice>}
      {bad && <Notice>messages.yml has a mistake in it. <a href="#/configuration/messages.yml" className="underline">Open it as text</a> to put it right.</Notice>}
      <div className="flex flex-wrap gap-3">
        <select aria-label="Which messages" id="m-group" value={query ? "" : group} onChange={(e) => { setGroup(e.target.value); setQuery(""); }} className="h-9 min-w-48 flex-1 rounded-md border border-input bg-background px-2 text-foreground sm:flex-none">{query && <option value="">All messages</option>}{groups.map((g) => <option key={g || "-"} value={g}>{name(g)} ({all.filter((m) => m.group === g).length})</option>)}</select>
        <input aria-label="Search the messages" id="m-search" value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Search for words in a message" className="h-9 min-w-48 flex-1 rounded-md border border-input bg-card px-3 text-foreground placeholder:text-faint" />
      </div>
      <Panel>
        {shown.length === 0 && <Empty>No message has those words.</Empty>}
        {shown.slice(0, 120).map((m, i) => {
          const key = m.path.join("."), at: Path = m.section ? [...m.path, "text"] : m.path, where = how(m), text = dressed(m, m.text);
          const change = (v: string) => put(at, m.list ? (v === "" ? [] : v.split("\n")) : v);
          return (
            <div key={key} data-message={key} className={i ? "border-t border-border" : ""}>
              <div className="flex items-start gap-3 px-4 py-2.5">
                <button type="button" aria-expanded={open === key} onClick={() => setOpen(open === key ? "" : key)} className="min-w-0 flex-1 cursor-pointer text-left">
                  <span className="text-muted-foreground">{query && m.group ? name(m.group) + " / " : ""}{m.path.slice(m.group ? 1 : 0).map(nameOf).join(" / ")}{where && <span className="text-faint"> · {where === "hide" ? "not shown (calm.yml)" : where === "title" ? "middle of the screen" : "above the hotbar"}</span>}{m.text !== m.usual && <span className="text-warn"> · changed</span>}</span>
                  <span className="mt-1 block overflow-hidden rounded bg-[#0b0d12] px-2.5 py-1.5 text-[14px] break-words whitespace-pre-wrap text-white">{m.text ? <MiniMessage text={fill(text)} /> : <span className="text-faint">Not sent</span>}</span>
                </button>
                {m.text && !NOT_SENT.includes(m.path[0]) && <ShowButton small what={() => (where === "title" ? { kind: "title", text: m.text } : { kind: where === "actionbar" ? "actionbar" : "chat", text: m.text, style: m.style })} />}
              </div>
              {open === key && <div className="flex flex-col gap-3 px-4 pb-4">
                <RichText id={`m-${key}`} label="Text" rows={m.list || m.text.includes("\n") || m.text.length > 60 ? 2 : undefined} value={m.text} change={change} preview={false} show={null} words={[...new Set([...wordsIn(m.usual), ...wordsIn(m.text)])]} />
                <div className="flex flex-wrap items-end gap-3">
                  {m.section && <label className="flex flex-col gap-1.5 text-muted-foreground">Style<select value={m.style} onChange={(e) => put([...m.path, "style"], e.target.value)} className="h-9 rounded-md border border-input bg-background px-2 text-foreground">{Object.keys(styles).map((s) => <option key={s} value={s}>{nameOf(s)}</option>)}</select></label>}
                  {m.text !== m.usual && m.usual && <button type="button" onClick={() => change(m.usual)} className="h-9 cursor-pointer text-sidebar-primary hover:underline">Back to the usual text</button>}
                </div>
                {m.section && m.sound && <div className="flex flex-col gap-1.5"><span className="text-muted-foreground">Sound</span><SoundPicker id={`m-sound-${key}`} value={m.sound} change={(v) => { const s = valueAt(f.text, [...m.path, "sound"]); put(Array.isArray(s) ? (isMap(s[0]) ? [...m.path, "sound", 0, "sound"] : [...m.path, "sound", 0]) : [...m.path, "sound"], v); }} /></div>}
              </div>}
            </div>
          );
        })}
        {shown.length > 120 && <Empty>The first 120 are shown. Type another word to narrow it down.</Empty>}
      </Panel>
      {(f.dirty || f.result) && <PublishStatus dirty={f.dirty} result={f.result} />}
    </>
  );
}
