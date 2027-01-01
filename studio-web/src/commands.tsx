// Commands: which there are, which are switched off, more names for them, and commands of one's own (commands.yml, manage).
import { Plus, Trash2, X } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import { parse, parseDocument } from "yaml";
import { Confirm } from "@/components/ui/alert-dialog";
import { Switch } from "@/components/ui/switch";
import { api, type ServerRow } from "./api";
import { shipped } from "./configuration";
import { alike, bare, ranksWith, readList, readManage, writeOwn, wrongName, type Cmd, type Manage, type Own } from "./lib/commands";
import { addEntry, nameOf, removeEntry, setValue, valueAt, type Path } from "./lib/settings";
import { useSharedFile } from "./lib/shared-file";
import { PublishButtons, PublishStatus } from "./publishing";
import { RichText } from "./richtext";
import { Button, Empty, Field, Notice, Panel } from "./ui";

const SELECT = "h-9 rounded-md border border-input bg-background px-2 text-foreground";
const ALWAYS = ["phuwmc", "leave"];

function useParsed(path: string): any {
  const [y, setY] = useState<any>({});
  useEffect(() => { api.file(path).then((f) => setY(parse(f.content) ?? {})).catch(() => shipped(path).then((t) => setY(parse(t) ?? {}))); }, [path]);
  return y;
}

export function Commands({ servers }: { servers: ServerRow[] | null }) {
  const f = useSharedFile("commands.yml"), ranks = useParsed("ranks.yml"), menus = useParsed("menus.yml");
  const [query, setQuery] = useState("");
  const [open, setOpen] = useState("");
  const [making, setMaking] = useState(false);
  const all = useMemo(() => { const m = new Map<string, Cmd>(); for (const s of servers ?? []) for (const c of readList(s.status?.data?.["commands.list"])) if (!m.has(c.name)) m.set(c.name, c); return [...m.values()].sort((a, b) => a.name.localeCompare(b.name)); }, [servers]);
  const doc = useMemo(() => parseDocument(f.text), [f.text]), bad = doc.errors.length > 0;
  const m = useMemo(() => readManage(bad ? {} : doc.toJS()), [doc, bad]);
  if (!f.file) return f.error ? <Notice>{f.error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  // An older file has no "manage" yet: what is missing is made, and the rest of the file stays as it is.
  const put = (path: string[], value: unknown) => {
    let t = f.text;
    const full: Path = ["manage", ...path];
    for (let i = 1; i < full.length; i++) if (!valueAt(t, full.slice(0, i))) t = valueAt(t, full.slice(0, i)) === undefined ? addEntry(t, full.slice(0, i - 1), String(full[i - 1]), {}) : t;
    f.setText(value === undefined ? removeEntry(t, full) : valueAt(t, full) !== undefined ? setValue(t, full, value) : addEntry(t, full.slice(0, -1), String(full.at(-1)), value));
  };
  const words = query.toLowerCase().replace(/^\//, "").split(/\s+/).filter(Boolean);
  const shown = all.filter((c) => { const t = `${c.name} ${c.aliases.join(" ")} ${(m.names[c.name] ?? []).join(" ")} ${c.about}`.toLowerCase(); return words.every((w) => t.includes(w)); });
  const menuIds = Object.keys(menus?.menus ?? {});
  return (
    <>
      <div className="flex flex-wrap items-center gap-3"><p className="m-0 min-w-56 flex-1 text-muted-foreground">Everything players and staff can type. Changes work as soon as they are published, without a restart.</p><PublishButtons f={f} /></div>
      {f.error && <Notice>{f.error}</Notice>}
      {bad && <Notice>commands.yml has a mistake in it. <a href="#/configuration/commands.yml?text" className="underline">Open it as text</a> to put it right.</Notice>}
      <Panel title="Your own commands" action={<Button variant="outline" disabled={bad} onClick={() => setMaking(true)}><Plus size={15} />New command</Button>}>
        {making && <Make all={all} m={m} menus={menuIds} cancel={() => setMaking(false)} done={(o) => { put(["own", o.name], writeOwn(o)); setMaking(false); setOpen("own:" + o.name); }} />}
        {m.own.length === 0 && !making && <Empty>None yet. One can show a message, open a menu, or run another command.</Empty>}
        {m.own.map((o) => <OwnRow key={o.name} o={o} all={all} menus={menuIds} open={open === "own:" + o.name} toggle={() => setOpen(open === "own:" + o.name ? "" : "own:" + o.name)} change={(n) => put(["own", o.name], writeOwn(n))} remove={() => put(["own", o.name], undefined)} />)}
      </Panel>
      <input aria-label="Search the commands" id="c-search" value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Search for a command or what it does" className="h-9 rounded-md border border-input bg-card px-3 text-foreground placeholder:text-faint" />
      {all.length === 0 ? <Notice tone="warn">No server has sent its commands yet. They do from PHUWMC 3.106.0 on, while they are online.</Notice> : (
        <Panel title={words.length ? `${shown.length} of ${all.length} commands` : `${all.length} commands`}>
          {shown.length === 0 && <Empty>No command is like that.</Empty>}
          {shown.map((c, i) => <Row key={c.name} c={c} first={i === 0} m={m} all={all} who={ranksWith(ranks, c.permission, c.open)} open={open === c.name} toggle={() => setOpen(open === c.name ? "" : c.name)}
            onOff={(on) => put(["turned-off"], on ? m.off.filter((x) => x !== c.name) : [...m.off, c.name])} names={(l) => put(["other-names", c.name], l.length ? l : undefined)} />)}
        </Panel>)}
      {(f.dirty || f.result) && <PublishStatus dirty={f.dirty} result={f.result} />}
    </>
  );
}

function Row({ c, first, m, all, who, open, toggle, onOff, names }: { c: Cmd; first: boolean; m: Manage; all: Cmd[]; who: string[] | null; open: boolean; toggle: () => void; onOff: (on: boolean) => void; names: (l: string[]) => void }) {
  const on = !m.off.includes(c.name), more = m.names[c.name] ?? [], [name, setName] = useState(""), wrong = name ? wrongName(name, all, m) : "", same = alike(c.name, all), fixed = ALWAYS.includes(c.name);
  const add = () => { if (name && !wrong) { names([...more, bare(name)]); setName(""); } };
  return (
    <div data-command={c.name} className={first ? "" : "border-t border-border"}>
      <div className="flex items-start gap-3 px-4 py-2.5">
        <button type="button" aria-expanded={open} onClick={toggle} className="min-w-0 flex-1 cursor-pointer text-left"><span className={`font-medium ${on ? "" : "text-faint line-through"}`}>/{c.name}</span>{[...c.aliases, ...more].map((a) => <span key={a} className="ml-2 text-muted-foreground">/{a}</span>)}
          <span className="block text-muted-foreground">{c.about}</span><span className="block text-faint">{who === null ? "Everyone" : who.length ? who.join(", ") : "Only operators"}</span></button>
        <Switch aria-label={`/${c.name} on or off`} checked={on} disabled={fixed} title={fixed ? "This one always stays on" : undefined} onCheckedChange={onOff} />
      </div>
      {open && <div className="flex flex-col gap-3 px-4 pb-4">
        {fixed && <p className="m-0 text-muted-foreground">{c.name === "leave" ? "This one always stays on, so nobody is stuck in a game." : "This one always stays on: it is the way to put everything right from the game."}</p>}
        {same.length > 0 && <p className="m-0 text-muted-foreground">Does nearly the same: {same.map((s) => <b key={s} className="mr-2 font-medium text-foreground">/{s}</b>)}</p>}
        <div className="flex flex-col gap-1.5"><label htmlFor={"c-name-" + c.name} className="text-muted-foreground">More names for it</label>
          {more.length > 0 && <div className="flex flex-wrap gap-1.5">{more.map((a) => <span key={a} className="inline-flex items-center gap-1 rounded border border-input bg-background py-0.5 pr-0.5 pl-2">/{a}<button type="button" aria-label={`Take away /${a}`} onClick={() => names(more.filter((x) => x !== a))} className="grid size-6 cursor-pointer place-items-center rounded text-muted-foreground hover:bg-accent hover:text-foreground"><X size={13} /></button></span>)}</div>}
          <div className="flex gap-2"><input id={"c-name-" + c.name} value={name} onChange={(e) => setName(e.target.value)} onKeyDown={(e) => { if (e.key === "Enter") add(); }} placeholder="/another" aria-invalid={!!wrong} className="h-9 w-48 max-w-full min-w-0 rounded-md border border-input bg-background px-3 text-foreground placeholder:text-faint" /><Button type="button" variant="outline" className="h-9" disabled={!name || !!wrong} onClick={add}>Add</Button></div>
          {wrong && <p role="alert" className="m-0 text-destructive">{wrong}</p>}</div>
        {!on && <p className="m-0 text-muted-foreground">Nobody can type it. Buttons in menus that use it still work; buttons in chat do not.</p>}
        {c.module && <p className="m-0 text-faint">Part of {nameOf(c.module)}.{c.permission && ` Permission ${c.permission}: who has it is set with `}{c.permission && <a href="#/ranks" className="underline">the ranks</a>}</p>}
      </div>}
    </div>
  );
}

const DOES: [Own["does"], string][] = [["message", "Shows a message"], ["menu", "Opens a menu"], ["command", "Runs another command"]];

function Fields({ o, change, all, menus }: { o: Own; change: (o: Own) => void; all: Cmd[]; menus: string[] }) {
  const [first, ...rest] = o.command.split(" "), known = all.some((c) => c.name === first || c.aliases.includes(first));
  return (
    <>
      <div className="flex flex-wrap gap-3">
        <label className="flex flex-col gap-1.5 text-muted-foreground">What it does<select id="o-does" value={o.does} onChange={(e) => change({ ...o, does: e.target.value as Own["does"] })} className={SELECT}>{DOES.map(([v, t]) => <option key={v} value={v}>{t}</option>)}</select></label>
        <label className="flex flex-col gap-1.5 text-muted-foreground">Who can use it<select id="o-for" value={o.for} onChange={(e) => change({ ...o, for: e.target.value as Own["for"] })} className={SELECT}><option value="everyone">Everyone</option><option value="staff">Staff</option></select></label>
        <div className="min-w-48 flex-1"><Field id="o-about" label="What it is for, shown while typing" value={o.about} onChange={(e) => change({ ...o, about: e.target.value })} /></div>
      </div>
      {o.does === "message" && <RichText id="o-message" label="The message" rows={2} value={o.message.join("\n")} change={(v) => change({ ...o, message: v.split("\n") })} preview={false} place="chat" />}
      {o.does === "menu" && <label className="flex flex-col gap-1.5 text-muted-foreground">Which menu<select id="o-menu" value={o.menu} onChange={(e) => change({ ...o, menu: e.target.value })} className={SELECT}><option value="">Choose one</option>{[...new Set([...(o.menu ? [o.menu] : []), ...menus])].map((i) => <option key={i} value={i}>{nameOf(i)}</option>)}</select></label>}
      {o.does === "command" && <div className="flex flex-wrap gap-3"><label className="flex flex-col gap-1.5 text-muted-foreground">Which command<select id="o-command" value={first} onChange={(e) => change({ ...o, command: [e.target.value, ...rest].join(" ").trim() })} className={SELECT}><option value="">Choose one</option>{first && !known && <option value={first}>/{first}</option>}{all.map((c) => <option key={c.name} value={c.name}>/{c.name}</option>)}</select></label>
        <div className="min-w-40 flex-1"><Field id="o-rest" label="What comes after it" placeholder="sumo" value={rest.join(" ")} onChange={(e) => change({ ...o, command: `${first} ${e.target.value}`.trimStart() })} /></div>
        <p className="m-0 w-full text-faint">It runs as the player who types it, so it can only do what that player may do.</p></div>}
    </>
  );
}

const ready = (o: Own) => (o.does === "message" ? o.message.some((l) => l.trim()) : o.does === "menu" ? !!o.menu : !!o.command.trim());

function Make({ all, m, menus, cancel, done }: { all: Cmd[]; m: Manage; menus: string[]; cancel: () => void; done: (o: Own) => void }) {
  const [o, setO] = useState<Own>({ name: "", about: "", does: "message", message: [], menu: "", command: "", for: "everyone", enabled: true });
  const wrong = o.name ? wrongName(o.name, all, m) : "";
  return (
    <form onSubmit={(e) => { e.preventDefault(); if (o.name && !wrong && ready(o)) done({ ...o, name: bare(o.name) }); }} className="flex flex-col gap-4 border-b border-border p-4">
      <div className="flex flex-col gap-1.5"><label htmlFor="o-name" className="text-muted-foreground">What players type</label><input id="o-name" autoFocus value={o.name} onChange={(e) => setO({ ...o, name: e.target.value })} placeholder="/store" aria-invalid={!!wrong} className="h-9 w-60 max-w-full rounded-md border border-input bg-background px-3 text-foreground placeholder:text-faint" />{wrong && <p role="alert" className="m-0 text-destructive">{wrong}</p>}</div>
      <Fields o={o} change={setO} all={all} menus={menus} />
      <div className="flex gap-2"><Button type="submit" disabled={!o.name || !!wrong || !ready(o)}>Add it</Button><Button type="button" variant="outline" onClick={cancel}>Cancel</Button></div>
    </form>
  );
}

function OwnRow({ o, all, menus, open, toggle, change, remove }: { o: Own; all: Cmd[]; menus: string[]; open: boolean; toggle: () => void; change: (o: Own) => void; remove: () => void }) {
  const [asking, setAsking] = useState(false);
  const says = o.does === "message" ? "Shows a message" : o.does === "menu" ? `Opens the menu ${nameOf(o.menu)}` : `Runs /${o.command}`;
  return (
    <div data-own={o.name} className="border-t border-border first-of-type:border-t-0">
      <div className="flex items-start gap-3 px-4 py-2.5">
        <button type="button" aria-expanded={open} onClick={toggle} className="min-w-0 flex-1 cursor-pointer text-left"><span className={`font-medium ${o.enabled ? "" : "text-faint line-through"}`}>/{o.name}</span><span className="block text-muted-foreground">{says}</span><span className="block text-faint">{o.for === "staff" ? "Staff" : "Everyone"}</span></button>
        <Switch aria-label={`/${o.name} on or off`} checked={o.enabled} onCheckedChange={(v) => change({ ...o, enabled: v })} />
      </div>
      {open && <div className="flex flex-col gap-4 px-4 pb-4"><Fields o={o} change={change} all={all} menus={menus} />{!ready(o) && <Notice tone="warn">It does nothing yet, so the servers leave it out.</Notice>}<div><Button type="button" variant="ghost" onClick={() => setAsking(true)}><Trash2 size={15} />Delete this command</Button></div></div>}
      <Confirm open={asking} onOpenChange={setAsking} title={`Delete /${o.name}?`} action="Delete" destructive onConfirm={remove}>It is gone once you publish. Until then, Discard brings it back.</Confirm>
    </div>
  );
}
