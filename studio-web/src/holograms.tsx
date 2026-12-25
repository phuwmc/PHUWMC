// holograms.yml and boards.yml of each server. Both stay different on every server: a change here goes to that one only.
import { useEffect, useMemo, useState } from "react";
import { parseDocument } from "yaml";
import { Confirm } from "@/components/ui/alert-dialog";
import { api, type OwnFile } from "./api";
import { EACH_ITS_OWN, Row, shipped } from "./configuration";
import { MiniMessage } from "./lib/minimessage";
import { flatten, readSettings, removeEntry, setValue, type Path } from "./lib/settings";
import { useSharedFile } from "./lib/shared-file";
import { PublishButtons, PublishStatus } from "./publishing";
import { fill, RichText } from "./richtext";
import { Button, Empty, Notice, Panel } from "./ui";

export function Holograms() {
  const [own, setOwn] = useState<OwnFile[] | null>(null);
  const [at, setAt] = useState("");
  const [what, setWhat] = useState<"holograms.yml" | "boards.yml">("holograms.yml");
  useEffect(() => { api.files().then((r) => setOwn(r.own.filter((o) => EACH_ITS_OWN.includes(o.path)))).catch(() => setOwn([])); }, []);
  const servers = [...new Set(own?.map((o) => o.server))];
  const server = servers.includes(at) ? at : servers[0];
  if (!own) return <p className="text-muted-foreground">Loading…</p>;
  if (!server) return <Notice tone="warn">No server has sent its holograms yet. That needs PHUWMC 3.90.0 on the servers, with shared settings on (Configuration centre).</Notice>;
  const tab = (on: boolean) => `h-8 cursor-pointer rounded px-3 ${on ? "bg-accent text-white" : "text-muted-foreground hover:text-foreground"}`;
  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        <div role="group" aria-label="Server" className="flex rounded-md border border-input p-0.5">{servers.map((s) => <button key={s} type="button" aria-pressed={s === server} onClick={() => setAt(s)} className={tab(s === server)}>{s}</button>)}</div>
        <div role="group" aria-label="What" className="flex rounded-md border border-input p-0.5">{([["holograms.yml", "Holograms"], ["boards.yml", "Leaderboards"]] as const).map(([f, n]) => <button key={f} type="button" aria-pressed={f === what} onClick={() => setWhat(f)} className={tab(f === what)}>{n}</button>)}</div>
      </div>
      {!own.some((o) => o.server === server && o.path === what) ? <Notice tone="warn">{server} has not sent this file. That part may be switched off there.</Notice>
        : what === "holograms.yml" ? <List key={server} path={`@${server}/${what}`} server={server} /> : <Boards key={server} path={`@${server}/${what}`} server={server} />}
    </>
  );
}

const strings = (v: unknown): string[] => (Array.isArray(v) ? v.map((x) => String(x ?? "")) : v === undefined || v === null ? [] : [String(v)]);

function List({ path, server }: { path: string; server: string }) {
  const f = useSharedFile(path);
  const [open, setOpen] = useState("");
  const [removing, setRemoving] = useState("");
  const doc = useMemo(() => parseDocument(f.text), [f.text]);
  const all = doc.errors.length ? {} : doc.toJS()?.holograms ?? {};
  const list = Object.entries<any>(all).filter(([, h]) => h && typeof h === "object");
  if (!f.file) return f.error ? <Notice>{f.error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  const set = (p: Path, v: unknown) => f.setText(setValue(f.text, ["holograms", ...p], v));
  return (
    <>
      <div className="flex flex-wrap items-center gap-3"><p className="m-0 min-w-56 flex-1 text-muted-foreground">Make and move holograms in the game: /hologram create, /hologram edit. Their words are easier to change here.</p><PublishButtons f={f} /></div>
      {f.error && <Notice>{f.error}</Notice>}
      {doc.errors.length > 0 && <Notice>holograms.yml on {server} has a mistake in it. <a href={`#/configuration/${path}`} className="underline">Open it as text</a> to put it right.</Notice>}
      {list.length === 0 && <Panel><Empty>There are no holograms on {server}.</Empty></Panel>}
      {list.map(([name, h]) => {
        const lines = strings(h.lines), scale = Number(h.scale ?? all.scale ?? 1);
        return (
          <section key={name} data-hologram={name} className="overflow-hidden rounded-lg border border-border bg-card">
            <button type="button" aria-expanded={open === name} onClick={() => setOpen(open === name ? "" : name)} className="flex w-full cursor-pointer flex-wrap items-center gap-x-4 px-4 py-3 text-left hover:bg-accent/40"><span className="font-medium">{name}</span><span className="flex-1 text-muted-foreground">{h.world}, {[h.x, h.y, h.z].map((n) => Math.round(Number(n))).join(" ")}</span><span className="text-sidebar-primary">{open === name ? "Close" : "Change"}</span></button>
            <div aria-label={`${name} in the game`} className="overflow-x-auto bg-gradient-to-b from-[#7fa8d6] to-[#a9c7e6] px-4 py-5 text-center text-[15px] leading-snug text-white">
              <div className={`inline-block px-2 py-1 whitespace-pre ${h.background === "none" ? "" : "bg-black/40"} ${h.shadow ? "[text-shadow:1px_1px_0_#0008]" : ""}`}>{lines.map((l, i) => <div key={i} className="min-h-[1.3em]">{l ? <MiniMessage text={fill(l)} /> : " "}</div>)}</div>
            </div>
            {open === name && <div className="flex flex-col gap-4 border-t border-border p-4">
              <RichText id={`h-${name}`} label="One line per line" rows={4} preview={false} value={lines.join("\n")} change={(v) => set([name, "lines"], v.split("\n"))} hint="Everyone sees the same hologram, so a player's own name or coins can't be on it." />
              <div className="flex flex-wrap items-end gap-4">
                <label className="flex flex-col gap-1.5 text-muted-foreground">Size<select value={String(scale)} onChange={(e) => set([name, "scale"], Number(e.target.value))} className="h-9 rounded-md border border-input bg-background px-2 text-foreground">{[...new Set([0.5, 0.75, 1, 1.25, 1.5, 2, 3, 4, scale])].sort((a, b) => a - b).map((n) => <option key={n} value={String(n)}>{n === 1 ? "Normal" : `${n} times`}</option>)}</select></label>
                <label className="flex flex-col gap-1.5 text-muted-foreground">Dark box<select value={String(h.background ?? "default")} onChange={(e) => set([name, "background"], e.target.value)} className="h-9 rounded-md border border-input bg-background px-2 text-foreground">{[["default", "As usual"], ["none", "None"], ...(h.background && !["default", "none"].includes(h.background) ? [[String(h.background), String(h.background)]] : [])].map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select></label>
                <Button variant="destructive" className="ml-auto h-9" onClick={() => setRemoving(name)}>Delete</Button>
              </div>
            </div>}
          </section>
        );
      })}
      {(f.dirty || f.result) && <PublishStatus dirty={f.dirty} result={f.result} />}
      <Confirm open={!!removing} onOpenChange={(o) => !o && setRemoving("")} title={`Delete the hologram ${removing}?`} action="Delete" destructive onConfirm={() => f.setText(removeEntry(f.text, ["holograms", removing]))}>It disappears from {server} once you publish.</Confirm>
    </>
  );
}

const PEOPLE: [string, string, boolean][] = [["1.", "Alex", false], ["2.", "Bo", false], ["3.", "You", true]];
function Boards({ path, server }: { path: string; server: string }) {
  const f = useSharedFile(path);
  const [ship, setShip] = useState("");
  useEffect(() => { shipped("boards.yml").then(setShip); }, []);
  const doc = useMemo(() => parseDocument(f.text), [f.text]);
  const y: any = useMemo(() => ({ ...parseDocument(ship).toJS(), ...(doc.errors.length ? {} : doc.toJS()) }), [doc, ship]);
  const settings = useMemo(() => (doc.errors.length ? [] : readSettings(f.text, ship)), [f.text, ship, doc]);
  const defaults = useMemo(() => new Map(flatten(ship ? readSettings(ship) : []).map((s) => [JSON.stringify(s.path), s.value])), [ship]);
  if (!f.file) return f.error ? <Notice>{f.error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  const row = (t: string, place: string, name: string) => t.replace("<place>", place).replace("<name>", name).replace("<head>", "■").replace("<dots>", "<dark_gray> · · · · · · </dark_gray>");
  return (
    <>
      <div className="flex flex-wrap items-center gap-3"><p className="m-0 min-w-56 flex-1 text-muted-foreground">Place a leaderboard in the game with /board create. How they all read on {server} is set here.</p><PublishButtons f={f} /></div>
      {f.error && <Notice>{f.error}</Notice>}
      {doc.errors.length > 0 && <Notice>boards.yml has a mistake in it. <a href={`#/configuration/${path}`} className="underline">Open it as text</a> to put it right.</Notice>}
      <Panel title="Preview"><div aria-label="Leaderboard preview" className="overflow-x-auto rounded-b-lg bg-gradient-to-b from-[#7fa8d6] to-[#a9c7e6] p-5 text-center text-[15px] text-white"><div className="inline-block bg-black/40 px-3 py-2 whitespace-pre">
        <div><MiniMessage text={String(y.titles?.wins ?? "").replace("<scope>", "Global")} /></div>
        {PEOPLE.map(([p, n, me], i) => <div key={p}><MiniMessage text={row(String((me ? y["row-you"] : y.row) ?? ""), p, n) + "<reset>" + String(y.value ?? "").replace("<value>", String(42 - i * 9))} /></div>)}
        <div><MiniMessage text={String(y["footer-place"] ?? "").replace("<place>", "3")} /></div><div><MiniMessage text={String(y.footer ?? "").replace("<time>", "18m")} /></div>
      </div></div></Panel>
      <Panel>{settings.map((s, i) => <Row key={s.key} s={s} first={i === 0} f={f} defaults={defaults} matches={() => true} filtering={false} depth={0} openRaw={() => { window.location.hash = "/configuration/" + path; }} />)}</Panel>
      {(f.dirty || f.result) && <PublishStatus dirty={f.dirty} result={f.result} />}
    </>
  );
}
