import { useEffect, useState, type FormEvent } from "react";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { api, ApiError, type Release, type ServerRow } from "./api";
import { Button, Empty, Field, Notice, Panel, Status } from "./ui";

const say = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong.");
const data = (s: ServerRow, key: string) => s.status?.data?.[key] ?? "";
const newer = (a: string, b: string) => {
  const [x, y] = [a, b].map((v) => v.split(/[.-]/).map((n) => parseInt(n, 10) || 0));
  for (let i = 0; i < 3; i++) if ((x[i] ?? 0) !== (y[i] ?? 0)) return (x[i] ?? 0) > (y[i] ?? 0);
  return false;
};

/** A code from the authenticator app, asked for right before something that changes what a server runs. */
function CodeForm({ id, action, busy, onCode, onCancel }: { id: string; action: string; busy: boolean; onCode: (code: string) => void; onCancel: () => void }) {
  const [code, setCode] = useState("");
  return (
    <form className="flex flex-wrap items-end gap-2" onSubmit={(e: FormEvent) => { e.preventDefault(); onCode(code.trim()); setCode(""); }}>
      <Field id={id} label="Code from your authenticator app" inputMode="numeric" autoComplete="one-time-code" value={code} onChange={(e) => setCode(e.target.value)} required autoFocus />
      <Button type="submit" className="h-9" disabled={busy || !code.trim()}>{action}</Button>
      <Button type="button" variant="ghost" className="h-9" onClick={onCancel}>Cancel</Button>
    </form>
  );
}

// ---- Updates ------------------------------------------------------------------------------------

/** What one server says about its version. "Ready" only when it has the checked file waiting. */
function ServerVersion({ s, newest }: { s: ServerRow; newest?: string }) {
  const runs = data(s, "server.version"), state = data(s, "update.state"), detail = data(s, "update.detail");
  if (!s.online) return <Status tone="idle">Offline{runs && `, was on ${runs}`}</Status>;
  if (state === "downloading") return <Status tone="warn" busy>Downloading {detail}</Status>;
  if (state === "ready") return <Status tone="good">{detail} is ready, restart to install</Status>;
  if (state === "failed") return <Status tone="bad">Update failed: {detail}</Status>;
  if (!("update.state" in (s.status?.data ?? {}))) return <Status tone="warn">{runs || "An older version"}: put 3.76.0 or newer in by hand first</Status>;
  return newest && newer(newest, runs) ? <Status tone="warn">Runs {runs}</Status> : <Status tone="good">Up to date, {runs}</Status>;
}

export function UpdatePanel({ servers }: { servers: ServerRow[] }) {
  const [releases, setReleases] = useState<Release[] | null>(null);
  const [error, setError] = useState("");
  const [asking, setAsking] = useState(false);
  const [notes, setNotes] = useState(false);
  const [busy, setBusy] = useState(false);
  useEffect(() => { api.releases().then((r) => setReleases(r.releases)).catch((e) => setError(say(e))); }, []);
  const newest = releases?.[0];
  const able = servers.filter((s) => s.online && "update.state" in (s.status?.data ?? {}));
  const behind = newest ? able.filter((s) => newer(newest.version, data(s, "server.version")) && data(s, "update.detail") !== newest.version) : [];
  const ready = servers.filter((s) => s.online && data(s, "update.state") === "ready");
  const update = async (code: string) => {
    setBusy(true);
    setError("");
    try { toast.success((await api.update(newest!.version, code)).what); setAsking(false); } catch (e) { setError(say(e)); } finally { setBusy(false); }
  };
  return (
    <Panel title="PHUWMC updates" action={newest && <span className="text-muted-foreground">Newest: {newest.version}</span>}>
      {servers.map((s, i) => <div key={s.server} className={`flex flex-wrap gap-x-4 gap-y-1 px-4 py-3 ${i ? "border-t border-border" : ""}`}><span className="w-32 font-medium">{s.server}</span><span className="flex-1"><ServerVersion s={s} newest={newest?.version} /></span></div>)}
      <div className="flex flex-col gap-3 border-t border-border p-4">
        {error && <Notice>{error}</Notice>}
        {ready.length > 0 && <Notice tone="good">Press Restart in your host's panel for {ready.map((s) => s.server).join(" and ")}{ready.length > 1 ? ", one straight after the other, so no server is left on the old version" : ""}.</Notice>}
        {asking && newest ? <CodeForm id="u-code" action={`Update to ${newest.version}`} busy={busy} onCode={update} onCancel={() => setAsking(false)} /> : (
          <div className="flex flex-wrap items-center gap-2">
            <Button disabled={!behind.length || busy} onClick={() => setAsking(true)}>{newest && behind.length ? `Update to ${newest.version}` : "Nothing to update"}</Button>
            {newest && <Button variant="ghost" onClick={() => setNotes(!notes)}>{notes ? "Hide what's new" : "What's new"}</Button>}
          </div>
        )}
        {notes && newest && <pre className="m-0 max-h-80 overflow-auto rounded-md border border-border bg-background p-3 font-sans whitespace-pre-wrap">{newest.notes.replace(/^#+ /gm, "").replace(/\*\*/g, "")}</pre>}
        <p className="m-0 text-faint">Every server downloads and checks the file by itself. Nothing changes for players until you restart. The proxy's jar is still replaced by hand.</p>
      </div>
    </Panel>
  );
}

// ---- Getting ready for a restart ------------------------------------------------------------------

const RESTART: Record<string, ["good" | "warn", string]> = { waiting: ["warn", "Waiting for the game to end"], ready: ["good", "Ready: press Restart in your host's panel now"] };

export function RestartPanel({ servers }: { servers: ServerRow[] }) {
  const [minutes, setMinutes] = useState(5);
  const [target, setTarget] = useState("*");
  const [asking, setAsking] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const act = async (work: () => Promise<{ what: string }>) => {
    setBusy(true);
    setError("");
    try { toast.success((await work()).what); } catch (e) { setError(say(e)); } finally { setBusy(false); }
  };
  const going = servers.filter((s) => s.online && data(s, "restart.state"));
  return (
    <Panel title="Get ready for a restart">
      {going.map((s) => {
        const state = data(s, "restart.state"), left = Number(data(s, "restart.in"));
        const [tone, text] = RESTART[state] ?? ["warn", `Players are told, ${left > 90 ? Math.round(left / 60) + " min" : left + " s"} to go`];
        return <div key={s.server} className="flex flex-wrap items-center gap-x-4 gap-y-1 border-b border-border px-4 py-3"><span className="w-32 font-medium">{s.server}</span><span className="flex-1"><Status tone={tone} busy={state !== "ready"}>{text}</Status></span><Button variant="outline" disabled={busy} onClick={() => act(() => api.restartCancel(s.server))}>Cancel</Button></div>;
      })}
      <div className="flex flex-col gap-3 p-4">
        {error && <Notice>{error}</Notice>}
        <div className="flex flex-wrap items-end gap-3">
          <div className="flex flex-col gap-1.5"><label htmlFor="r-server" className="text-muted-foreground">Server</label>
            <select id="r-server" value={target} onChange={(e) => setTarget(e.target.value)} className="h-9 rounded-md border border-input bg-background px-2 text-foreground"><option value="*">Every server</option>{servers.map((s) => <option key={s.server}>{s.server}</option>)}</select></div>
          <div className="flex flex-col gap-1.5"><label htmlFor="r-minutes" className="text-muted-foreground">Warning time</label>
            <select id="r-minutes" value={minutes} onChange={(e) => setMinutes(Number(e.target.value))} className="h-9 rounded-md border border-input bg-background px-2 text-foreground">{[0, 1, 5, 15, 30, 60].map((m) => <option key={m} value={m}>{m ? `${m} min` : "None"}</option>)}</select></div>
          <Button variant="outline" className="h-9" disabled={busy} onClick={() => setAsking(true)}>Get ready</Button>
        </div>
        <p className="m-0 text-faint">Players are warned, a game being played is finished first, and the worlds are saved. The restart itself is the button in your host's panel.</p>
      </div>
      <Confirm open={asking} onOpenChange={setAsking} title={`Get ${target === "*" ? "every server" : target} ready for a restart?`} action="Get ready" onConfirm={() => act(() => api.restart(target, minutes))}>
        {minutes ? `Players are told the server restarts in ${minutes} ${minutes === 1 ? "minute" : "minutes"}.` : "No warning is given."} No new Nano Games session starts once it is close. You can cancel at any time.
      </Confirm>
    </Panel>
  );
}

// ---- Plugins ------------------------------------------------------------------------------------

export function Plugins({ s }: { s: ServerRow }) {
  const [asking, setAsking] = useState<{ name: string; action: "remove" | "back" } | null>(null);
  const [busy, setBusy] = useState(false);
  const [answer, setAnswer] = useState<{ tone: "good" | "bad" | "warn"; text: string } | null>(null);
  if (!s.online || !("plugins.list" in (s.status?.data ?? {}))) return null;
  const list = data(s, "plugins.list").split(";").filter(Boolean).map((x) => x.split("|"));
  const off = data(s, "plugins.off").split(";").filter(Boolean);
  const run = async (code: string) => {
    if (!asking) return;
    setBusy(true);
    setAnswer(null);
    const ask = Date.now();
    try {
      await api.plugin(s.server, asking.action, asking.name, code, ask);
      setAsking(null);
      for (let i = 0; i < 12; i++) {
        await new Promise((r) => window.setTimeout(r, 700));
        const a = await api.answer(ask);
        if (a.answered) { setAnswer({ tone: a.done ? "good" : "bad", text: a.text ?? "" }); return; }
      }
      setAnswer({ tone: "warn", text: `${s.server} has not answered.` });
    } catch (e) { setAnswer({ tone: "bad", text: say(e) }); } finally { setBusy(false); }
  };
  return (
    <Panel title={`Plugins (${list.length})`}>
      {answer && <div className="p-4 pb-0"><Notice tone={answer.tone}>{answer.text}</Notice></div>}
      {asking && <div className="flex flex-col gap-3 p-4"><p className="m-0">{asking.action === "remove" ? <>Remove <b>{asking.name}</b> from {s.server}? Its jar moves to plugins/removed and it stops at the next restart. Its settings folder stays.</> : <>Put <b>{asking.name}</b> back on {s.server}? It starts at the next restart.</>}</p>
        <CodeForm id="p-code" action={asking.action === "remove" ? "Remove" : "Put back"} busy={busy} onCode={run} onCancel={() => setAsking(null)} /></div>}
      {list.length === 0 ? <Empty>No plugins.</Empty> : list.map(([name, version, state, needed]) => (
        <div key={name} className="flex flex-wrap items-center gap-x-4 gap-y-1 border-t border-border px-4 py-2 first:border-t-0">
          <span className="min-w-40 flex-1"><span className="font-medium">{name}</span> <span className="text-faint">{version}</span>{needed && <span className="block text-faint">needed by {needed.split(",").join(", ")}</span>}</span>
          {state === "off" ? <Status tone="warn">Off from the next restart</Status> : name !== "PHUWMC" && !needed && <Button variant="outline" disabled={busy} aria-label={`Remove ${name}`} onClick={() => { setAnswer(null); setAsking({ name, action: "remove" }); }}>Remove</Button>}
        </div>
      ))}
      {off.map((name) => <div key={"off-" + name} className="flex items-center gap-4 border-t border-border px-4 py-2"><span className="flex-1 text-muted-foreground">{name}, removed</span><Button variant="ghost" disabled={busy} onClick={() => { setAnswer(null); setAsking({ name, action: "back" }); }}>Put back</Button></div>)}
    </Panel>
  );
}
