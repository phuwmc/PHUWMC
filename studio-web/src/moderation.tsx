import { useCallback, useEffect, useState } from "react";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { api, ago, ApiError, type ModerationState, type Named } from "./api";
import { Button, Empty, Notice, Panel } from "./ui";

const say = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong.");
const VERB: Record<string, string> = { ban: "Ban", mute: "Mute", freeze: "Freeze", warn: "Warning", kick: "Kick", banish: "Banish" };
const until = (t: number) => new Date(t).toLocaleString("en-AU", { day: "numeric", month: "short", hour: "numeric", minute: "2-digit" });
const Player = ({ uuid, name }: { uuid: string; name: string }) => <a href={`#/players/${uuid}`} className="font-medium text-foreground hover:underline">{name}</a>;

export function ModerationPage() {
  const [m, setM] = useState<ModerationState | null>(null);
  const [kind, setKind] = useState("all");
  const [lifting, setLifting] = useState<Named | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const load = useCallback(() => api.moderation().then(setM).catch((e) => setError(say(e))), []);
  useEffect(() => { load(); const t = window.setInterval(load, 10000); return () => window.clearInterval(t); }, [load]);
  const act = async (work: () => Promise<{ what: string }>) => {
    setBusy(true);
    setError("");
    try { toast.success((await work()).what); await load(); } catch (e) { setError(say(e)); } finally { setBusy(false); }
  };
  if (!m) return error ? <Notice>{error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  const shown = m.active.filter((a) => kind === "all" || a.type === kind);
  const now = Date.now();
  return (
    <>
      <div className="flex flex-wrap items-center gap-3"><h1 className="m-0 min-w-40 flex-1 text-xl font-semibold">Moderation</h1>
        <p className="m-0 text-muted-foreground">To punish someone, open their profile under <a href="#/players" className="text-sidebar-primary hover:underline">Players</a>.</p></div>
      {error && <Notice>{error}</Notice>}
      <Panel title={`Open reports (${m.reports.length})`}>
        {m.reports.length === 0 ? <Empty>No reports are waiting.</Empty> : m.reports.map((r, i) => (
          <div key={r.id} className={`flex flex-wrap items-start gap-x-4 gap-y-2 px-4 py-3 ${i ? "border-t border-border" : ""}`}>
            <span className="min-w-56 flex-1"><Player uuid={r.target} name={r.targetName} />: {r.reason}<span className="mt-0.5 block text-faint">reported by <a href={`#/players/${r.reporter}`} className="text-muted-foreground hover:underline">{r.reporterName}</a>, {ago(now - r.created)}</span></span>
            <Button variant="outline" disabled={busy} onClick={() => act(() => api.reportHandle(r.id))}>Mark as handled</Button>
          </div>
        ))}
      </Panel>
      <Panel title={`Active now (${m.active.length})`} action={(
        <select aria-label="Show" value={kind} onChange={(e) => setKind(e.target.value)} className="h-8 rounded-md border border-input bg-background px-2 text-foreground"><option value="all">Everything</option><option value="ban">Bans</option><option value="mute">Mutes</option><option value="freeze">Freezes</option></select>
      )}>
        {shown.length === 0 ? <Empty>{kind === "all" ? "Nobody is banned, muted or frozen." : "None."}</Empty> : shown.map((a, i) => (
          <div key={a.id} className={`flex flex-wrap items-start gap-x-4 gap-y-2 px-4 py-3 ${i ? "border-t border-border" : ""}`}>
            <span className="w-16">{VERB[a.type]}</span>
            <span className="min-w-56 flex-1"><Player uuid={a.uuid} name={a.name} />: {a.reason}<span className="mt-0.5 block text-faint">by {a.actor}, {ago(now - a.created)}, {a.expires ? `until ${until(a.expires)}` : "permanent"}</span></span>
            <Button variant="outline" disabled={busy} onClick={() => setLifting(a)}>Lift {a.type}</Button>
          </div>
        ))}
      </Panel>
      <div className="grid items-start gap-5 lg:grid-cols-2">
        <Panel title="Latest punishments">
          {m.recent.length === 0 ? <Empty>None yet.</Empty> : m.recent.slice(0, 25).map((a, i) => (
            <div key={a.id} className={`flex gap-3 px-4 py-2.5 ${i ? "border-t border-border" : ""}`}><span className="w-20 shrink-0 text-faint">{ago(now - a.created)}</span><span className="min-w-0 flex-1 break-words">{VERB[a.type] ?? a.type} · <Player uuid={a.uuid} name={a.name} /> · {a.reason}</span><span className="text-muted-foreground">{a.actor}</span></div>
          ))}
        </Panel>
        <Panel title="Handled reports">
          {m.handled.length === 0 ? <Empty>None yet.</Empty> : m.handled.map((r, i) => (
            <div key={r.id} className={`flex gap-3 px-4 py-2.5 ${i ? "border-t border-border" : ""}`}><span className="w-20 shrink-0 text-faint">{ago(now - (r.handledAt ?? r.created))}</span><span className="min-w-0 flex-1 break-words"><Player uuid={r.target} name={r.targetName} /> · {r.reason}</span><span className="text-muted-foreground">{r.handledBy}</span></div>
          ))}
        </Panel>
      </div>
      <Confirm open={!!lifting} onOpenChange={(o) => !o && setLifting(null)} title={`Lift ${lifting?.name}'s ${lifting?.type}?`} action={`Lift ${lifting?.type}`} onConfirm={() => { const a = lifting; if (a) act(() => api.playerLift(a.uuid, a.type)); }}>
        It ends on every server. Reason it was given: {lifting?.reason}
      </Confirm>
    </>
  );
}
