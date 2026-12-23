import { useEffect, useMemo, useRef, useState } from "react";
import { parseDocument } from "yaml";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { api, ago, ApiError, type AuditRow, type FileRow, type PublishState, type ServerRow } from "./api";
import { Button, Empty, Field, Notice, Panel, Status } from "./ui";

const ACTIONS: Record<string, string> = {
  "published": "Settings published",
  "signed-in": "Signed in",
  "sign-in-refused": "Sign-in refused",
  "account-created": "Owner account created",
  "code-refused": "Sign-in code refused",
  "recovery-code-used": "Recovery code used",
  "two-step-on": "Two-step login turned on",
  "two-step-off": "Two-step login turned off",
};

function useAudit() {
  const [entries, setEntries] = useState<AuditRow[] | null>(null);
  const [error, setError] = useState("");
  useEffect(() => {
    api.audit().then((r) => setEntries(r.entries)).catch((e) => setError(e instanceof ApiError ? e.message : "Could not load."));
  }, []);
  return { entries, error };
}

function AuditRows({ entries }: { entries: AuditRow[] }) {
  const now = Date.now();
  return (
    <>
      {entries.map((e, i) => (
        <div key={i} className={`flex gap-3 px-4 py-2.5 ${i > 0 ? "border-t border-border" : ""}`}>
          <span className="w-20 shrink-0 text-faint">{ago(now - e.time)}</span>
          <span className="min-w-0 flex-1 break-words">{ACTIONS[e.action] ?? e.action}{e.detail && <span className="text-muted-foreground"> · {e.detail}</span>}</span>
          <span className="text-muted-foreground">{e.username}</span>
        </div>
      ))}
    </>
  );
}

// ---- Dashboard ------------------------------------------------------------------------------

export function DashboardPage({ servers, lost }: { servers: ServerRow[] | null; lost: boolean }) {
  const { entries } = useAudit();
  const online = servers?.filter((s) => s.online) ?? [];
  const players = online.reduce((n, s) => n + (s.status?.players?.length ?? 0), 0);
  const offline = servers?.filter((s) => !s.online) ?? [];
  const versions = [...new Set(online.map((s) => s.status?.data?.["server.version"]).filter(Boolean))];
  return (
    <>
      <h1 className="m-0 text-xl font-semibold">Dashboard</h1>
      {lost && <Notice>The Studio lost its connection to the backend. The figures below may be out of date.</Notice>}
      <div className="grid grid-cols-2 rounded-lg border border-border bg-card lg:grid-cols-4">
        <Figure label="Players online" value={servers ? String(players) : "–"} note="Across every server" />
        <Figure label="Servers online" value={servers ? String(online.length) : "–"} of={servers ? String(servers.length) : undefined}
          note={!servers ? "Waiting for the first report" : offline.length ? `${offline.length} not reporting` : "All reporting"} />
        <Figure label="PHUWMC Core" value={versions.length === 1 ? String(versions[0]) : versions.length ? "Mixed" : "–"}
          note={versions.length > 1 ? "Servers run different versions" : "Version the servers report"} />
        <Figure label="Needs attention" value={servers ? String(offline.length) : "–"} note={offline.length ? "See below" : "Nothing right now"} last />
      </div>
      <div className="grid items-start gap-5 lg:grid-cols-3">
        <div className="flex min-w-0 flex-col gap-5 lg:col-span-2">
          <Panel title="Servers">
            {!servers ? <Empty>Loading…</Empty> : servers.length === 0 ? <Empty>No server has reported to the network yet.</Empty> : (
              <div className="overflow-x-auto">
                <table className="w-full min-w-[560px] border-collapse text-left">
                  <thead><tr className="text-faint">{["Server", "Status", "Players", "Activity", "Last report", "Core"].map((h) => <th key={h} className="px-4 py-2 font-medium">{h}</th>)}</tr></thead>
                  <tbody>
                    {servers.map((s) => {
                      const d = s.status?.data ?? {};
                      return (
                        <tr key={s.server} className="border-t border-border">
                          <td className="px-4 py-3 font-medium">{s.server}</td>
                          <td className="px-4 py-3"><Status tone={s.online ? "good" : "bad"}>{s.online ? "Online" : "Offline"}</Status></td>
                          <td className="px-4 py-3">{s.online ? (s.status?.players?.length ?? 0) : "–"}{s.online && d["server.max"] && <span className="text-faint"> / {d["server.max"]}</span>}</td>
                          <td className="px-4 py-3 text-muted-foreground">{s.online ? d["party.status"] ?? "–" : "–"}</td>
                          <td className="px-4 py-3 text-muted-foreground">{ago(s.lastSeenAgoMs)}</td>
                          <td className="px-4 py-3 text-muted-foreground">{d["server.version"] ?? "–"}</td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </Panel>
          <Panel title="Recent activity" action={<a href="#/audit" className="text-muted-foreground hover:text-foreground">Audit log</a>}>
            {!entries ? <Empty>Loading…</Empty> : entries.length === 0 ? <Empty>Changes made in the Studio will appear here.</Empty> : <AuditRows entries={entries.slice(0, 8)} />}
          </Panel>
        </div>
        <Panel title="Needs attention">
          {offline.length === 0 ? <Empty>{servers ? "No servers offline." : "Loading…"}</Empty> : offline.map((s, i) => (
            <div key={s.server} className={`flex gap-2.5 px-4 py-3 ${i > 0 ? "border-t border-border" : ""}`}>
              <span aria-hidden="true" className="mt-1.5 size-2 shrink-0 rounded-full bg-destructive" />
              <div><div>{s.server} is not reporting</div><div className="text-muted-foreground">Last report {ago(s.lastSeenAgoMs)}. Published changes wait for it.</div></div>
            </div>
          ))}
        </Panel>
      </div>
    </>
  );
}

function Figure({ label, value, of, note, last }: { label: string; value: string; of?: string; note: string; last?: boolean }) {
  return (
    <div className={`px-5 py-4 ${last ? "" : "border-border lg:border-r"}`}>
      <div className="text-muted-foreground">{label}</div>
      <div className="mt-1.5 text-[28px] font-semibold leading-none">{value}{of && <span className="text-base font-medium text-faint"> of {of}</span>}</div>
      <div className="mt-1.5 text-faint">{note}</div>
    </div>
  );
}

// ---- Ranks ----------------------------------------------------------------------------------

const HEX = /^#[0-9a-fA-F]{6}$/;

export function RanksPage({ picked }: { picked?: string }) {
  const [discarding, setDiscarding] = useState(false);
  const told = useRef(0);
  const [file, setFile] = useState<FileRow | null>(null);
  const [text, setText] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<PublishState | null>(null);
  const poll = useRef<number | undefined>(undefined);

  const load = () => api.file("ranks.yml").then((f) => { setFile(f); setText(f.content); setError(""); })
    .catch((e) => setError(e instanceof ApiError ? e.message : "Could not load the ranks."));
  useEffect(() => { load(); return () => window.clearInterval(poll.current); }, []);

  const doc = useMemo(() => parseDocument(text), [text]);
  const ranks = useMemo(() => {
    const map = doc.toJS()?.ranks;
    return map && typeof map === "object" ? Object.keys(map).map((id) => ({ id, ...(map[id] ?? {}) })) : [];
  }, [doc]);
  const rank = ranks.find((r) => r.id === picked) ?? ranks[0];
  const original = useMemo(() => (file ? parseDocument(file.content).toJS()?.ranks ?? {} : {}), [file]);
  const dirty = file !== null && text !== file.content;

  // The file is edited in place, so every comment and every setting this page does not show stays as it was.
  const set = (key: string, value: unknown) => {
    const next = parseDocument(text);
    next.setIn(["ranks", rank.id, key], value);
    setText(next.toString({ lineWidth: 0 }));
    setResult(null);
  };

  const publish = async () => {
    if (!file) return;
    setBusy(true);
    setError("");
    try {
      const sent = await api.publish("ranks.yml", text, file.hash);
      window.clearInterval(poll.current);
      const check = () => api.published(sent.id).then((s) => { setResult(s); if (s.appliedEverywhere || s.replaced) window.clearInterval(poll.current);
        if (s.appliedEverywhere && told.current !== s.id) { told.current = s.id; toast.success("Applied on every server"); } }).catch(() => {});
      await check();
      poll.current = window.setInterval(check, 1500);
      await load();
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "The change was not published.");
    } finally {
      setBusy(false);
    }
  };

  if (!file) return <><h1 className="m-0 text-xl font-semibold">Ranks</h1>{error ? <Notice>{error}</Notice> : <p className="text-muted-foreground">Loading…</p>}</>;
  const changed = (key: string) => JSON.stringify(original[rank?.id]?.[key]) !== JSON.stringify((rank as any)?.[key]);

  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="m-0 min-w-40 flex-1 text-xl font-semibold">Ranks</h1>
        {dirty && <span className="rounded-full border border-warn/40 px-3 py-1 text-warn">Unpublished changes</span>}
        <Button variant="outline" disabled={!dirty || busy} onClick={() => setDiscarding(true)}>Discard</Button>
        <Button disabled={!dirty || busy} onClick={publish}>{busy ? "Publishing…" : "Publish to network"}</Button>
      </div>
      <Confirm open={discarding} onOpenChange={setDiscarding} title="Discard your changes?" action="Discard changes" destructive
        onConfirm={() => { setText(file.content); setResult(null); }}>The ranks go back to what the servers run now. This cannot be undone.</Confirm>
      {error && <Notice>{error}</Notice>}
      <div className="grid items-start gap-5 lg:grid-cols-[220px_1fr_300px]">
        <Panel>
          <div className="flex flex-col p-1.5">
            {ranks.map((r) => (
              <button key={r.id} onClick={() => { window.location.hash = "/ranks/" + r.id; }} aria-pressed={r.id === rank?.id}
                className={`flex items-center gap-2.5 rounded-md px-2.5 py-2 text-left ${r.id === rank?.id ? "bg-accent text-white" : "text-muted-foreground hover:bg-accent/60"}`}>
                <span aria-hidden="true" className="size-3 shrink-0 rounded-sm border border-input" style={{ background: HEX.test(r["prefix-color"] ?? "") ? r["prefix-color"] : "transparent" }} />
                <span className="flex-1">{r["display-name"] ?? r.id}</span>
                {JSON.stringify(original[r.id]) !== JSON.stringify({ ...r, id: undefined }) && <span className="text-[11px] text-warn">Edited</span>}
              </button>
            ))}
          </div>
        </Panel>
        {rank && (
          <Panel title={rank["display-name"] ?? rank.id}>
            <div className="flex flex-col gap-5 p-4">
              <Field id="display" label="Name" value={rank["display-name"] ?? ""} onChange={(e) => set("display-name", e.target.value)} />
              <Field id="prefix" label="Prefix shown before the player's name" value={rank.prefix ?? ""} onChange={(e) => set("prefix", e.target.value)} />
              <Colour id="prefix-color" label="Prefix colour" value={rank["prefix-color"] ?? ""} was={changed("prefix-color") ? original[rank.id]?.["prefix-color"] : undefined} onChange={(v) => set("prefix-color", v)} />
              <Colour id="name-color" label="Name colour" value={rank["name-color"] ?? ""} was={changed("name-color") ? original[rank.id]?.["name-color"] : undefined} onChange={(v) => set("name-color", v)} />
              <div className="flex flex-col gap-1.5">
                <span className="text-muted-foreground">Preview</span>
                <div className="rounded-md border border-input bg-background px-3 py-3 text-[15px]">
                  {rank["show-prefix"] !== false && rank.prefix && <span style={{ color: HEX.test(rank["prefix-color"] ?? "") ? rank["prefix-color"] : undefined, fontWeight: rank["prefix-bold"] ? 700 : 400 }}>{rank.prefix} </span>}
                  <span style={{ color: HEX.test(rank["name-color"] ?? "") ? rank["name-color"] : undefined }}>PlayerName</span>
                  <span className="text-muted-foreground">: hello everyone</span>
                </div>
                <p className="m-0 text-faint">An approximation: gradients and texture prefixes are not drawn here.</p>
              </div>
              <p className="m-0 text-faint">Network setting, used by every server. It applies without a restart.</p>
            </div>
          </Panel>
        )}
        <Panel title="Publish status">
          {!result ? <Empty>{dirty ? "Publish to send this change to every server." : "Nothing waiting. The servers run this version."}</Empty> : (
            <>
              {result.servers.map((s, i) => (
                <div key={s.server} className={`flex items-center gap-3 px-4 py-3 ${i > 0 ? "border-t border-border" : ""}`}>
                  <span className="flex-1">{s.server}</span>
                  {s.state === "applied" ? <Status tone="good">Applied</Status> : s.state === "waiting" ? <Status tone="warn" busy>Waiting for the server</Status> : s.state === "replaced" ? <Status tone="idle">Replaced by a newer version</Status> : <Status tone="idle">Offline, applies on start</Status>}
                </div>
              ))}
              <p className="m-0 border-t border-border px-4 py-3 text-faint">A server shows Applied only after it has reported this exact version.</p>
            </>
          )}
        </Panel>
      </div>
    </>
  );
}

function Colour({ id, label, value, was, onChange }: { id: string; label: string; value: string; was?: string; onChange: (v: string) => void }) {
  const hex = HEX.test(value);
  return (
    <div className="flex flex-col gap-1.5">
      <label htmlFor={id} className="text-muted-foreground">{label}</label>
      <div className="flex gap-2">
        <input type="color" aria-label={`${label} picker`} value={hex ? value : "#ffffff"} onChange={(e) => onChange(e.target.value.toUpperCase())}
          className="h-9 w-11 shrink-0 cursor-pointer rounded-md border border-input bg-background p-1" />
        <input id={id} value={value} onChange={(e) => onChange(e.target.value)} className="h-9 min-w-0 flex-1 rounded-md border border-input bg-background px-3 text-foreground" />
      </div>
      <p className="m-0 text-faint">{was !== undefined ? `Was ${was || "empty"}. ` : ""}{hex || !value ? "" : "Not a plain colour (a name or a gradient), so the picker does not show it."}</p>
    </div>
  );
}

// ---- Audit log and planned sections ---------------------------------------------------------

export function AuditPage() {
  const { entries, error } = useAudit();
  return (
    <>
      <h1 className="m-0 text-xl font-semibold">Audit log</h1>
      {error && <Notice>{error}</Notice>}
      <Panel>{!entries ? <Empty>Loading…</Empty> : entries.length === 0 ? <Empty>Nothing has been recorded yet.</Empty> : <AuditRows entries={entries} />}</Panel>
      <p className="m-0 text-faint">The newest 200 entries. Entries cannot be edited or removed from the Studio.</p>
    </>
  );
}

export function PlannedPage({ label }: { label: string }) {
  return (
    <>
      <h1 className="m-0 text-xl font-semibold">{label}</h1>
      <Panel><Empty>This section is planned and not built yet. Nothing here can be changed from the Studio for now.</Empty></Panel>
    </>
  );
}
