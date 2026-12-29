import { useCallback, useEffect, useState, type FormEvent } from "react";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { Switch } from "@/components/ui/switch";
import { api, ago, ApiError, type BoardState, type PackState, type ServerRow } from "./api";
import { ChatPreview } from "./lib/minimessage";
import { Button, Empty, Field, Notice, Panel, Status } from "./ui";

const say = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong.");
const mb = (b: number) => (b < 1e6 ? Math.max(1, Math.round(b / 1000)) + " KB" : (b / 1e6).toFixed(1) + " MB");
const when = (t: number) => new Date(t).toLocaleString("en-AU", { weekday: "short", day: "numeric", month: "short", hour: "numeric", minute: "2-digit" });

// ---- Backups ------------------------------------------------------------------------------------

type Backup = { file: string; size: number; time: number };
const backupsOf = (servers: ServerRow[] | null): Backup[] =>
  (servers?.find((s) => s.online && "backup.list" in (s.status?.data ?? {}))?.status?.data?.["backup.list"] ?? "").split(";").filter(Boolean).map((x) => x.split("|")).map(([file, size, time]) => ({ file, size: Number(size), time: Number(time) }));

export function BackupsPage({ servers }: { servers: ServerRow[] | null }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const keeper = servers?.find((s) => s.online && "backup.list" in (s.status?.data ?? {}));
  const list = backupsOf(servers), state = keeper?.status?.data?.["backup.state"];
  const make = async () => { setBusy(true); setError(""); try { await api.backup(); toast.success("Backup asked for"); } catch (e) { setError(say(e)); } finally { setBusy(false); } };
  return (
    <>
      <div className="flex flex-wrap items-center gap-3"><h1 className="m-0 min-w-40 flex-1 text-xl font-semibold">Backups</h1>
        <Button disabled={busy || !keeper || state === "running"} onClick={make}>{state === "running" ? "Copying…" : "Back up now"}</Button></div>
      {error && <Notice>{error}</Notice>}
      {state === "failed" && <Notice>{keeper?.status?.data?.["backup.detail"]}</Notice>}
      <Panel title="Copies of the network's database" action={keeper && <span className="text-muted-foreground">kept on {keeper.server}</span>}>
        {!servers ? <Empty>Loading…</Empty> : !keeper ? <Empty>The lobby makes and keeps the backups. It is not online, or its PHUWMC is older than 3.78.0.</Empty> : list.length === 0 ? <Empty>The first one is made within five minutes of the lobby starting.</Empty>
          : list.map((b, i) => <div key={b.file} className={`flex flex-wrap gap-x-4 px-4 py-2.5 ${i ? "border-t border-border" : ""}`}><span className="min-w-48 flex-1">{when(b.time)}</span><span className="text-faint">{ago(Date.now() - b.time)}</span><span className="w-20 text-right text-muted-foreground tabular-nums">{mb(b.size)}</span></div>)}
      </Panel>
      <p className="m-0 max-w-prose text-muted-foreground">One is made every day by itself and the newest seven are kept (backups in the lobby's config.yml). They hold players, coins, levels, ranks, punishments, statistics and shared settings, not the worlds. To put one player back to how they were, open them under <a href="#/players" className="text-sidebar-primary hover:underline">Players</a>, then XP and gifts. To download a copy, take it from plugins/PHUWMC/data/backups on {keeper?.server ?? "the lobby"}.</p>
    </>
  );
}

/** One player back to how they were in a backup. */
export function RestorePlayer({ uuid, name, online, done }: { uuid: string; name: string; online: boolean; done: () => Promise<void> }) {
  const [list, setList] = useState<Backup[]>([]);
  const [file, setFile] = useState("");
  const [code, setCode] = useState("");
  const [busy, setBusy] = useState(false);
  const [answer, setAnswer] = useState<{ tone: "good" | "bad" | "warn"; text: string } | null>(null);
  useEffect(() => { api.servers().then((r) => setList(backupsOf(r.servers))).catch(() => {}); }, []);
  if (!list.length) return null;
  const go = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setAnswer(null);
    const ask = Date.now();
    try {
      await api.restore(uuid, file, code.trim(), ask);
      for (let i = 0; i < 40; i++) {
        await new Promise((r) => window.setTimeout(r, 1000));
        const a = await api.answer(ask);
        if (a.answered) { setAnswer({ tone: a.done ? "good" : "bad", text: a.text ?? "" }); await done(); return; }
      }
      setAnswer({ tone: "warn", text: "The lobby has not answered yet. Look at the player again in a minute." });
    } catch (x) { setAnswer({ tone: "bad", text: say(x) }); } finally { setBusy(false); setCode(""); }
  };
  return (
    <Panel title="Put back from a backup">
      <form className="flex flex-wrap items-end gap-3 p-4" onSubmit={go}>
        <div className="flex flex-col gap-1.5"><label htmlFor="b-file" className="text-muted-foreground">How {name} was on</label>
          <select id="b-file" value={file} onChange={(e) => setFile(e.target.value)} className="h-9 rounded-md border border-input bg-background px-2 text-foreground"><option value="">Choose a backup</option>{list.map((b) => <option key={b.file} value={b.file}>{when(b.time)}</option>)}</select></div>
        <Field id="b-code" label="Code from your authenticator app" inputMode="numeric" autoComplete="one-time-code" value={code} onChange={(e) => setCode(e.target.value)} required />
        <Button type="submit" variant="destructive" className="h-9" disabled={busy || online || !file || !code.trim()}>{busy ? "Working…" : "Put back"}</Button>
        <p className="m-0 w-full text-faint">{online ? "They are online. This works once they have left." : "Replaces their coins, level, rank, cosmetics, playtime and game statistics. Punishments and logs stay. A backup of now is made first, so it can be undone."}</p>
        {answer && <div className="w-full"><Notice tone={answer.tone}>{answer.text}</Notice></div>}
      </form>
    </Panel>
  );
}

// ---- Resource pack --------------------------------------------------------------------------------

export function PackPage({ servers }: { servers: ServerRow[] | null }) {
  const [p, setP] = useState<PackState | null>(null);
  const [sha1, setSha1] = useState("");
  const [link, setLink] = useState("");
  const [required, setRequired] = useState(false);
  const [prompt, setPrompt] = useState("");
  const [busy, setBusy] = useState("");
  const [error, setError] = useState("");
  const load = useCallback(async (fill: boolean) => {
    try {
      const got = await api.pack();
      setP(got);
      if (!fill) return;
      const mine = got.packs.some((x) => x.sha1 === got.sha1);
      setSha1(mine ? got.sha1 : got.packs[0]?.sha1 ?? "");
      setLink(got.url && !mine ? got.url : "");
      setRequired(got.required);
      setPrompt(got.prompt || "<gold>Nano Games</gold> <white>has its own sounds and models. Load them?");
    } catch (e) { setError(say(e)); }
  }, []);
  useEffect(() => { load(true); }, [load]);
  const upload = async (file?: File) => {
    if (!file) return;
    setBusy("upload");
    setError("");
    try { const r = await api.packUpload(file); toast.success("Uploaded. Players get it once you switch it on."); await load(false); setSha1(r.sha1); setLink(""); } catch (e) { setError(say(e)); } finally { setBusy(""); }
  };
  const use = async (on: boolean) => {
    setBusy("use");
    setError("");
    try { await api.packUse({ on: String(on), required: String(required), sha1: link ? "" : sha1, url: link, prompt, site: window.location.origin }); toast.success(on ? "Players are asked to load it now" : "Switched off"); await load(false); } catch (e) { setError(say(e)); } finally { setBusy(""); }
  };
  if (!p) return error ? <Notice>{error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  const tell = servers?.filter((s) => s.online && "pack.sha1" in (s.status?.data ?? {})) ?? [];
  return (
    <>
      <div className="flex flex-wrap items-center gap-3"><h1 className="m-0 min-w-40 flex-1 text-xl font-semibold">Resource pack</h1><Status tone={p.on ? "good" : "idle"}>{p.on ? `On${p.required ? ", required" : ""}` : "Off"}</Status></div>
      {error && <Notice>{error}</Notice>}
      <div className="grid items-start gap-5 lg:grid-cols-2">
        <Panel title="The pack">
          {p.packs.map((x) => (
            <label key={x.sha1} htmlFor={"k-" + x.sha1} className="flex cursor-pointer items-center gap-3 border-b border-border px-4 py-3">
              <input type="radio" name="pack" id={"k-" + x.sha1} checked={!link && sha1 === x.sha1} onChange={() => { setSha1(x.sha1); setLink(""); }} className="accent-ring" />
              <span className="min-w-0 flex-1 break-words">{x.name}<span className="block text-faint">{mb(x.size)}, {ago(Date.now() - x.time)}</span></span>
              {p.on && p.sha1 === x.sha1 && <Status tone="good">In use</Status>}
            </label>
          ))}
          <div className="flex flex-col gap-4 p-4">
            <div className="flex flex-col gap-1.5"><label htmlFor="k-file" className="text-muted-foreground">{p.packs.length ? "Upload a new version" : "Upload your pack"}, a .zip of up to 50 MB</label>
              <input id="k-file" type="file" accept=".zip,application/zip" disabled={!!busy} onChange={(e) => { upload(e.target.files?.[0]); e.target.value = ""; }} className="text-muted-foreground file:mr-3 file:h-9 file:cursor-pointer file:rounded-md file:border file:border-input file:bg-secondary file:px-3 file:text-foreground" />
              {busy === "upload" && <Status tone="warn" busy>Uploading</Status>}</div>
            <Field id="k-link" label="Or a link to a pack hosted somewhere else" placeholder="https://" value={link} onChange={(e) => setLink(e.target.value.trim())} />
          </div>
        </Panel>
        <Panel title="For players">
          <div className="flex flex-col gap-4 p-4">
            <label htmlFor="k-required" className="flex items-start gap-3"><Switch id="k-required" checked={required} onCheckedChange={setRequired} /><span>Required<span className="block text-faint">{required ? "Someone who says no can't stay on the server." : "Someone who says no plays without it."}</span></span></label>
            <Field id="k-prompt" label="What players are asked" value={prompt} maxLength={300} onChange={(e) => setPrompt(e.target.value)} />
            <ChatPreview text={prompt} empty="Minecraft's own question is shown." />
            <div className="flex flex-wrap gap-2"><Button disabled={!!busy || (!link && !sha1)} onClick={() => use(true)}>{p.on ? "Save and send to players" : "Switch on"}</Button>{p.on && <Button variant="outline" disabled={!!busy} onClick={() => use(false)}>Switch off</Button>}</div>
          </div>
          {p.on && tell.map((s) => <div key={s.server} className="flex flex-wrap gap-x-4 border-t border-border px-4 py-2.5"><span className="flex-1">{s.server}</span><span className="text-muted-foreground">{s.status?.data?.["pack.loaded"]} loaded, {s.status?.data?.["pack.declined"]} said no, {s.status?.data?.["pack.failed"]} failed</span></div>)}
        </Panel>
      </div>
      <p className="m-0 max-w-prose text-faint">An uploaded pack is downloaded by each player from your Studio's host, once per version. A big pack and many players use up the host's monthly traffic, which can cost extra; then a link to a file host is the better choice. Anyone who has the pack's address can download it.</p>
    </>
  );
}

// ---- Public leaderboard -----------------------------------------------------------------------------

export function LeaderboardPage() {
  const [b, setB] = useState<BoardState | null>(null);
  const [url, setUrl] = useState("");
  const [key, setKey] = useState("");
  const [asking, setAsking] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const load = useCallback((fill = false) => api.board().then((r) => { setB(r); if (fill) setUrl(r.url); }).catch((e) => setError(say(e))), []);
  useEffect(() => { load(true); const t = window.setInterval(() => load(), 10000); return () => window.clearInterval(t); }, [load]);
  const act = async (work: () => Promise<unknown>) => { setBusy(true); setError(""); try { await work(); await load(); } catch (e) { setError(say(e)); } finally { setBusy(false); } };
  if (!b) return error ? <Notice>{error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  const parts = new Map<string, [string, string][]>();
  for (const l of b.figures.split("\n")) { const [part, name, value] = l.split("\t"); if (name && part !== "title") parts.set(part, [...(parts.get(part) ?? []), [name, value]]); }
  return (
    <>
      <div className="flex flex-wrap items-center gap-3"><h1 className="m-0 min-w-40 flex-1 text-xl font-semibold">Public leaderboard</h1>
        {b.on && b.url && <a href={b.url} target="_blank" rel="noreferrer" className="text-sidebar-primary hover:underline">Open the site</a>}
        <Status tone={!b.on ? "idle" : b.result === "ok" ? "good" : b.result ? "bad" : "warn"} busy={b.on && !b.result}>{!b.on ? "Off" : b.result === "ok" ? "On, up to date" : b.result || "Waiting for the site"}</Status></div>
      {error && <Notice>{error}</Notice>}
      <div className="grid items-start gap-5 lg:grid-cols-2">
        <Panel title="The site">
          <div className="flex flex-col gap-4 p-4">
            <p className="m-0 text-muted-foreground">The leaderboard is a separate site at its own address. It has no login and no way into the Studio or the database. The Studio only sends it the figures shown here, once a minute. The forms for staff and Build Team applications are on the same site, and stay there when the leaderboard is off.</p>
            <div className="flex flex-col gap-2"><span className="font-medium">1. Key</span>
              {key ? <><code className="rounded-md border border-input bg-background px-3 py-2 break-all">{key}</code><p className="m-0 text-faint">Shown only this once. Paste it into the site's BOARD_KEY on your host.</p><div><Button variant="outline" onClick={() => navigator.clipboard.writeText(key).then(() => toast.success("Copied")).catch(() => {})}>Copy</Button></div></>
                : <div><Button variant="outline" disabled={busy} onClick={() => (b.hasKey ? setAsking(true) : act(async () => setKey((await api.boardKey()).key)))}>{b.hasKey ? "Make a new key" : "Make a key"}</Button></div>}</div>
            <form className="flex flex-col gap-3" onSubmit={(e) => { e.preventDefault(); act(() => api.boardSave(url, true)); }}>
              <Field id="l-url" label="2. The site's address" placeholder="https://nano-games-site.onrender.com" value={url} onChange={(e) => setUrl(e.target.value.trim())} required />
              <div className="flex gap-2"><Button type="submit" disabled={busy || !url || !b.hasKey}>{b.on ? "Save" : "Switch on"}</Button>{b.on && <Button type="button" variant="outline" disabled={busy} onClick={() => act(() => api.boardSave(url, false))}>Switch off</Button>}</div>
            </form>
          </div>
        </Panel>
        <Panel title="What everyone can see">
          {parts.size === 0 ? <Empty>Nobody has won a game yet.</Empty> : [...parts].map(([part, rows]) => (
            <div key={part} className="border-t border-border px-4 py-3 first:border-t-0"><h3 className="m-0 mb-1 font-medium">{part.slice(part.indexOf(":") + 1)}</h3>
              <ol className="m-0 list-none p-0">{rows.map(([n, v], i) => <li key={i} className="flex gap-3 py-0.5"><span className="flex-1 break-words">{n}</span><span className="text-muted-foreground tabular-nums">{v}</span></li>)}</ol></div>
          ))}
          <p className="m-0 border-t border-border px-4 py-3 text-faint">Players who are banned are left out.</p>
        </Panel>
      </div>
      <Confirm open={asking} onOpenChange={setAsking} title="Make a new key?" action="Make a new key" onConfirm={() => act(async () => setKey((await api.boardKey()).key))}>The site stops updating until you paste the new key into its BOARD_KEY.</Confirm>
    </>
  );
}
