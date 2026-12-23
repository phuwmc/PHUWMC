import { useEffect, useState } from "react";
import { api, ago, ApiError, type ServerFile, type ServerRow } from "./api";
import { fileName } from "./configuration";
import { Plugins, RestartPanel, UpdatePanel } from "./upkeep";
import { Empty, Notice, Panel, Status } from "./ui";

export function ServersPage({ servers, name }: { servers: ServerRow[] | null; name?: string }) {
  if (!servers) return <p className="text-muted-foreground">Loading…</p>;
  const one = name ? servers.find((s) => s.server === name) : undefined;
  if (name && !one) return <Panel><Empty>There is no server called {name} on the network.</Empty></Panel>;
  if (one) return <ServerPage key={one.server} s={one} />;
  return (
    <>
      <h1 className="m-0 text-xl font-semibold">Servers</h1>
      <Panel>
        {servers.length === 0 ? <Empty>No server has reported to the network yet.</Empty> : servers.map((s, i) => (
          <a key={s.server} href={`#/servers/${s.server}`} className={`flex flex-wrap items-center gap-x-6 gap-y-1 px-4 py-3.5 text-foreground no-underline hover:bg-accent/40 ${i ? "border-t border-border" : ""}`}>
            <span className="min-w-32 flex-1 font-medium">{s.server}</span>
            <span className="text-muted-foreground">{s.online ? `${s.status?.players?.length ?? 0} players` : `Last on ${ago(s.lastSeenAgoMs)}`}</span>
            <span className="w-20"><Status tone={s.online ? "good" : "bad"}>{s.online ? "Online" : "Offline"}</Status></span>
          </a>
        ))}
      </Panel>
      <UpdatePanel servers={servers} />
      <RestartPanel servers={servers} />
      <p className="m-0 text-faint">A new server appears here by itself once PHUWMC Core on it uses the same database.</p>
    </>
  );
}

function ServerPage({ s }: { s: ServerRow }) {
  const [files, setFiles] = useState<ServerFile[] | null>(null);
  const [error, setError] = useState("");
  useEffect(() => {
    let live = true;
    const load = () => api.server(s.server).then((r) => { if (live) { setFiles(r.files); setError(""); } }).catch((e) => live && setError(e instanceof ApiError ? e.message : "Could not load."));
    load();
    const timer = window.setInterval(load, 10000);
    return () => { live = false; window.clearInterval(timer); };
  }, [s.server]);
  const d = s.status?.data ?? {};
  const players = s.online ? s.status?.players ?? [] : [];
  const behind = files?.filter((f) => !f.inStep) ?? [];
  const tps = Number(d["server.tps"]);
  const facts: [string, string, string?][] = [
    ["Players", s.online ? `${players.length}${d["server.max"] ? " of " + d["server.max"] : ""}` : "–"],
    ["Ticks per second", s.online && d["server.tps"] ? d["server.tps"] : "–", s.online && tps < 18 ? "Running slow. 20 is normal" : "20 is normal"],
    ["Time per tick", s.online && d["server.mspt"] ? d["server.mspt"] + " ms" : "–", "Under 50 ms keeps up"],
    ["PHUWMC Core", d["server.version"] ?? "–"],
  ];
  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        <div className="min-w-40 flex-1"><a href="#/servers" className="text-muted-foreground hover:text-foreground">Servers</a><h1 className="m-0 mt-0.5 text-xl font-semibold">{s.server}</h1></div>
        <Status tone={s.online ? "good" : "bad"}>{s.online ? `Online, reported ${ago(s.lastSeenAgoMs)}` : `Offline, last on ${ago(s.lastSeenAgoMs)}`}</Status>
      </div>
      {error && <Notice>{error}</Notice>}
      <div className="grid grid-cols-2 rounded-lg border border-border bg-card lg:grid-cols-4">
        {facts.map(([label, value, note], i) => (
          <div key={label} className={`px-5 py-4 ${i < 3 ? "border-border lg:border-r" : ""}`}>
            <div className="text-muted-foreground">{label}</div><div className="mt-1.5 text-2xl leading-none font-semibold">{value}</div>{note && <div className="mt-1.5 text-faint">{note}</div>}
          </div>
        ))}
      </div>
      <div className="grid items-start gap-5 lg:grid-cols-2">
        <Panel title="Settings">
          {!files ? !error && <Empty>Loading…</Empty> : files.length === 0 ? <Empty>No settings are shared on this network yet.</Empty> : behind.length === 0 ? (
            <div className="px-4 py-3"><Status tone="good">All {files.length} settings files are the network's version</Status></div>
          ) : (
            <>
              <div className="px-4 py-3"><Status tone="warn">{behind.length} of {files.length} files {s.online ? "not taken yet" : "wait for this server to start"}</Status></div>
              {behind.map((f) => <a key={f.path} href={`#/configuration/${f.path}`} className="flex gap-3 border-t border-border px-4 py-2.5 text-foreground no-underline hover:bg-accent/40"><span className="flex-1">{fileName(f.path)}</span><span className="text-faint">{f.path}</span></a>)}
            </>
          )}
        </Panel>
        <Panel title="Players here">
          {players.length === 0 ? <Empty>{s.online ? "Nobody is on this server." : "The server is offline."}</Empty>
            : <ul className="m-0 flex list-none flex-wrap gap-2 p-4">{[...players].sort((a, b) => a.localeCompare(b)).map((p) => <li key={p} className="rounded-md bg-secondary px-2.5 py-1">{p}</li>)}</ul>}
        </Panel>
      </div>
      <Plugins s={s} />
    </>
  );
}
