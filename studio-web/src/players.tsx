import { GiftsTab, TimelineTab } from "./player-extras";
import { TagsTab } from "./player-tags";
import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from "react";
import { parse } from "yaml";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { api, ago, ApiError, type PlayerRow, type Profile, type Punishment } from "./api";
import { fileName } from "./configuration";
import { Button, Empty, Field, Notice, Panel, Status } from "./ui";

const say = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong.");
type RankName = { id: string; name: string; colour?: string };

function useRanks() {
  const [ranks, setRanks] = useState<{ list: RankName[]; fallback: string }>({ list: [], fallback: "" });
  useEffect(() => {
    api.file("ranks.yml").then((f) => {
      const y = parse(f.content) ?? {};
      setRanks({ fallback: String(y["default-rank"] ?? ""), list: Object.entries<any>(y.ranks ?? {}).map(([id, r]) => ({ id, name: String(r?.["display-name"] ?? id), colour: /^#[0-9a-f]{6}$/i.test(r?.["prefix-color"] ?? "") ? r["prefix-color"] : undefined })) });
    }).catch(() => {});
  }, []);
  return ranks;
}

function RankTag({ id, ranks }: { id?: string | null; ranks: ReturnType<typeof useRanks> }) {
  const r = ranks.list.find((x) => x.id === (id || ranks.fallback));
  return <span className="inline-flex items-center gap-1.5 text-muted-foreground"><span aria-hidden="true" className="size-2.5 rounded-sm border border-input" style={{ background: r?.colour }} />{r?.name ?? id ?? "Default"}</span>;
}

export function PlayersPage({ uuid }: { uuid?: string }) {
  const ranks = useRanks();
  return uuid ? <ProfilePage key={uuid} uuid={uuid} ranks={ranks} /> : <Search ranks={ranks} />;
}

function Search({ ranks }: { ranks: ReturnType<typeof useRanks> }) {
  const [query, setQuery] = useState("");
  const [players, setPlayers] = useState<PlayerRow[] | null>(null);
  const [error, setError] = useState("");
  useEffect(() => {
    let live = true;
    const timer = window.setTimeout(() => api.players(query).then((r) => { if (live) { setPlayers(r.players); setError(""); } }).catch((e) => live && setError(say(e))), query ? 250 : 0);
    return () => { live = false; window.clearTimeout(timer); };
  }, [query]);
  const now = Date.now();
  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="m-0 min-w-40 flex-1 text-xl font-semibold">Players</h1>
        <input id="player-search" aria-label="Search players" autoComplete="off" value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Name or UUID" className="h-9 w-full rounded-md border border-input bg-card px-3 text-foreground placeholder:text-faint sm:w-72" />
      </div>
      {error && <Notice>{error}</Notice>}
      <Panel title={query ? "Results" : "Most recently on"}>
        {!players ? !error && <Empty>Loading…</Empty> : players.length === 0 ? <Empty>{query ? "No player matches." : "Nobody has joined yet."}</Empty> : players.map((p, i) => (
          <a key={p.uuid} href={`#/players/${p.uuid}`} className={`flex flex-wrap items-center gap-x-6 gap-y-1 px-4 py-2.5 text-foreground no-underline hover:bg-accent/40 ${i ? "border-t border-border" : ""}`}>
            <span className="min-w-32 flex-1 font-medium">{p.name}</span>
            <span className="w-28"><RankTag id={p.rank} ranks={ranks} /></span>
            <span className="w-32">{p.server ? <Status tone="good">On {p.server}</Status> : <span className="text-faint">{p.lastSeen ? ago(now - p.lastSeen) : "–"}</span>}</span>
          </a>
        ))}
      </Panel>
    </>
  );
}

const TABS = ["Overview", "Tags", "Timeline and notes", "Punishments", "Coins", "XP and gifts", "Games"] as const;
const number = (n: unknown) => Number(n ?? 0).toLocaleString("en-AU");
const hours = (ms?: number) => { const m = Math.floor((ms ?? 0) / 60000); return m < 60 ? `${m} min` : `${Math.floor(m / 60).toLocaleString("en-AU")} h ${m % 60} min`; };
const day = (t: number) => new Date(t).toLocaleString("en-AU", { day: "numeric", month: "short", year: "numeric", hour: "numeric", minute: "2-digit" });
const activeNow = (p: Punishment) => ["ban", "mute", "freeze"].includes(p.type) && !p.ended && (!p.expires || p.expires > Date.now());
const VERB: Record<string, string> = { ban: "Ban", mute: "Mute", freeze: "Freeze", warn: "Warning", kick: "Kick", banish: "Banish" };

function ProfilePage({ uuid, ranks }: { uuid: string; ranks: ReturnType<typeof useRanks> }) {
  const [p, setP] = useState<Profile | null>(null);
  const [tab, setTab] = useState<(typeof TABS)[number]>("Overview");
  const [error, setError] = useState("");
  const load = useCallback(() => api.player(uuid).then((r) => { setP(r); setError(""); }).catch((e) => setError(say(e))), [uuid]);
  useEffect(() => { load(); const t = window.setInterval(load, 10000); return () => window.clearInterval(t); }, [load]);
  if (!p) return error ? <Notice>{error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  const active = p.punishments.filter(activeNow);
  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        <div className="min-w-48 flex-1"><a href="#/players" className="text-muted-foreground hover:text-foreground">Players</a>
          <h1 className="m-0 mt-0.5 text-xl font-semibold">{p.name}</h1><p className="m-0 mt-0.5 break-all text-faint">{p.uuid}</p></div>
        {p.server ? <Status tone="good">On {p.server}</Status> : <Status tone="idle">{p.lastSeen ? `Last on ${ago(Date.now() - p.lastSeen)}` : "Offline"}</Status>}
      </div>
      {error && <Notice>{error}</Notice>}
      {active.map((a) => <Notice key={a.id} tone="warn">{VERB[a.type]} active{a.expires ? ` until ${day(a.expires)}` : ", permanent"}: {a.reason}</Notice>)}
      <div role="tablist" aria-label="Player" className="flex flex-wrap gap-1 border-b border-border">
        {TABS.map((t) => <button key={t} role="tab" aria-selected={t === tab} onClick={() => setTab(t)} className={`-mb-px cursor-pointer border-b-2 px-3 py-2 ${t === tab ? "border-ring font-medium text-foreground" : "border-transparent text-muted-foreground hover:text-foreground"}`}>{t}</button>)}
      </div>
      {tab === "Overview" && <Overview p={p} ranks={ranks} done={load} />}
      {tab === "Tags" && <TagsTab uuid={p.uuid} name={p.name} online={!!p.server} />}
      {tab === "Punishments" && <Punishments p={p} active={active} done={load} />}
      {tab === "Timeline and notes" && <TimelineTab uuid={p.uuid} name={p.name} />}
      {tab === "XP and gifts" && <GiftsTab p={p} done={load} />}
      {tab === "Coins" && <Coins p={p} done={load} />}
      {tab === "Games" && (
        <Panel>
          {p.games.length === 0 ? <Empty>No games played yet.</Empty> : (
            <div className="overflow-x-auto"><table className="w-full min-w-[520px] border-collapse text-left">
              <thead><tr className="text-faint">{["Game", "Played", "Won", "Kills", "Deaths", "Time"].map((h) => <th key={h} className="px-4 py-2 font-medium">{h}</th>)}</tr></thead>
              <tbody>{p.games.map((g) => <tr key={g.game} className="border-t border-border"><td className="px-4 py-2.5 font-medium">{fileName(`games/${g.game}.yml`)}</td>{[g.played, g.wins, g.kills, g.deaths].map((v, i) => <td key={i} className="px-4 py-2.5">{number(v)}</td>)}<td className="px-4 py-2.5 text-muted-foreground">{hours(g.playMs)}</td></tr>)}</tbody>
            </table></div>
          )}
        </Panel>
      )}
    </>
  );
}

/** Runs a change, says what happened, and reads the player again. */
function useChange(done: () => Promise<void>) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const run = async (work: () => Promise<{ what: string }>) => {
    setBusy(true);
    setError("");
    try { const r = await work(); toast.success(r.what); await done(); return true; } catch (e) { setError(say(e)); return false; } finally { setBusy(false); }
  };
  return { busy, error, run };
}

function Line({ label, children }: { label: string; children: ReactNode }) {
  return <div className="flex flex-wrap items-center gap-3 border-t border-border px-4 py-3 first:border-t-0"><span className="min-w-32 flex-1 text-muted-foreground">{label}</span><span>{children}</span></div>;
}

function Overview({ p, ranks, done }: { p: Profile; ranks: ReturnType<typeof useRanks>; done: () => Promise<void> }) {
  const now = p.rank ?? "";
  const [rank, setRank] = useState(now);
  const [asking, setAsking] = useState(false);
  const c = useChange(done);
  useEffect(() => setRank(now), [now]);
  const nameOf = (id: string) => ranks.list.find((r) => r.id === (id || ranks.fallback))?.name ?? id;
  return (
    <div className="grid items-start gap-5 lg:grid-cols-2">
      <Panel title="About">
        <Line label="Coins">{number(p.coins)}</Line>
        <Line label="Level">{p.levels.level ?? 1} <span className="text-faint">({number(p.levels.xp)} XP)</span></Line>
        <Line label="Time played">{hours(p.playtime.total)} <span className="text-faint">({hours(p.playtime.afk)} AFK)</span></Line>
        <Line label="Verified">{p.verifiedAt ? day(p.verifiedAt) : "No"}</Line>
        <Line label="Punishments">{p.punishments.length}</Line>
      </Panel>
      <Panel title="Rank">
        <form className="flex flex-col gap-3 p-4" onSubmit={(e) => { e.preventDefault(); setAsking(true); }}>
          <label htmlFor="player-rank" className="text-muted-foreground">{p.name}'s rank on every server</label>
          <div className="flex gap-2">
            <select id="player-rank" value={rank} onChange={(e) => setRank(e.target.value)} className="h-9 min-w-0 flex-1 rounded-md border border-input bg-background px-2 text-foreground">
              <option value="">{nameOf("") || "Default"} (default)</option>
              {ranks.list.filter((r) => r.id !== ranks.fallback || r.id === now).map((r) => <option key={r.id} value={r.id}>{r.name}</option>)}
            </select>
            <Button type="submit" className="h-9" disabled={rank === now || c.busy}>Change rank</Button>
          </div>
          {c.error && <Notice>{c.error}</Notice>}
          <p className="m-0 text-faint">Applies within a second, also while they are playing.</p>
        </form>
      </Panel>
      <Confirm open={asking} onOpenChange={setAsking} title={`Make ${p.name} ${nameOf(rank)}?`} action="Change rank" onConfirm={() => c.run(() => api.playerRank(p.uuid, rank))}>
        They get everything that rank may do, on every server. Now: {nameOf(now)}.
      </Confirm>
    </div>
  );
}

const LENGTHS: [string, number | null][] = [["30 minutes", 30], ["1 hour", 60], ["1 day", 1440], ["7 days", 10080], ["30 days", 43200], ["Permanent", null]];

function Punishments({ p, active, done }: { p: Profile; active: Punishment[]; done: () => Promise<void> }) {
  const [type, setType] = useState("mute");
  const [length, setLength] = useState("1440");
  const [reason, setReason] = useState("");
  const [asking, setAsking] = useState(false);
  const c = useChange(done);
  const lasting = ["ban", "mute", "freeze"].includes(type);
  const label = LENGTHS.find(([, m]) => String(m) === length)?.[0].toLowerCase();
  const give = async () => { if (await c.run(() => api.playerPunish(p.uuid, type, reason, lasting && length !== "null" ? Number(length) : undefined))) setReason(""); };
  const select = "h-9 rounded-md border border-input bg-background px-2 text-foreground";
  return (
    <>
      <Panel title="Give a punishment">
        <form className="flex flex-wrap items-end gap-3 p-4" onSubmit={(e: FormEvent) => { e.preventDefault(); setAsking(true); }}>
          <div className="flex flex-col gap-1.5"><label htmlFor="p-type" className="text-muted-foreground">Kind</label>
            <select id="p-type" value={type} onChange={(e) => setType(e.target.value)} className={select}>{["warn", "mute", "kick", "freeze", "ban"].map((t) => <option key={t} value={t} disabled={t === "kick" && !p.server}>{VERB[t]}</option>)}</select></div>
          {lasting && <div className="flex flex-col gap-1.5"><label htmlFor="p-length" className="text-muted-foreground">Length</label>
            <select id="p-length" value={length} onChange={(e) => setLength(e.target.value)} className={select}>{LENGTHS.map(([l, m]) => <option key={l} value={String(m)}>{l}</option>)}</select></div>}
          <div className="min-w-56 flex-1"><Field id="p-reason" label="Reason, shown to the player" value={reason} onChange={(e) => setReason(e.target.value)} maxLength={200} required /></div>
          <Button type="submit" variant="destructive" className="h-9" disabled={c.busy}>{VERB[type]}</Button>
          {c.error && <div className="w-full"><Notice>{c.error}</Notice></div>}
        </form>
      </Panel>
      <Confirm open={asking} onOpenChange={setAsking} title={`${VERB[type]}: ${p.name}?`} action={VERB[type]} destructive onConfirm={give}>
        {lasting ? (length === "null" ? "Permanent, on every server." : `For ${label}, on every server.`) : "Takes effect now."} Reason: {reason}
        {active.some((a) => a.type === type) && <><br />It replaces the {type} they have now.</>}
      </Confirm>
      <Panel title="History">
        {p.punishments.length === 0 ? <Empty>No punishments.</Empty> : p.punishments.map((x, i) => (
          <div key={x.id} className={`flex flex-wrap items-start gap-x-4 gap-y-2 px-4 py-3 ${i ? "border-t border-border" : ""}`}>
            <span className="w-16 font-medium">{VERB[x.type] ?? x.type}</span>
            <span className="min-w-48 flex-1">{x.reason}<span className="mt-0.5 block text-faint">{day(x.created)} by {x.actor}{x.expires ? `, until ${day(x.expires)}` : ["ban", "mute", "freeze"].includes(x.type) ? ", permanent" : ""}{x.ended ? `, ended ${day(x.ended)}${x.endNote ? ` (${x.endNote})` : ""}` : ""}</span></span>
            {activeNow(x) && <Button variant="outline" disabled={c.busy} onClick={() => c.run(() => api.playerLift(p.uuid, x.type))}>Lift {x.type}</Button>}
          </div>
        ))}
      </Panel>
    </>
  );
}

function Coins({ p, done }: { p: Profile; done: () => Promise<void> }) {
  const [amount, setAmount] = useState("");
  const [note, setNote] = useState("");
  const [asking, setAsking] = useState(false);
  const c = useChange(done);
  const n = /^[+-]?\d{1,13}$/.test(amount.trim()) ? Number(amount) : 0;
  const give = async () => { if (await c.run(() => api.playerCoins(p.uuid, n, note))) { setAmount(""); setNote(""); } };
  return (
    <>
      <Panel title={`Balance: ${number(p.coins)}`}>
        <form className="flex flex-wrap items-end gap-3 p-4" onSubmit={(e) => { e.preventDefault(); setAsking(true); }}>
          <div className="w-40"><Field id="c-amount" label="Coins to add" inputMode="text" value={amount} onChange={(e) => setAmount(e.target.value)} placeholder="500 or -500" required /></div>
          <div className="min-w-56 flex-1"><Field id="c-note" label="Note, for the log" value={note} onChange={(e) => setNote(e.target.value)} maxLength={200} /></div>
          <Button type="submit" className="h-9" disabled={!n || c.busy}>{n < 0 ? "Take coins" : "Add coins"}</Button>
          {c.error && <div className="w-full"><Notice>{c.error}</Notice></div>}
        </form>
      </Panel>
      <Confirm open={asking} onOpenChange={setAsking} title={n < 0 ? `Take ${number(-n)} coins from ${p.name}?` : `Give ${p.name} ${number(n)} coins?`} action={n < 0 ? "Take coins" : "Give coins"} destructive={n < 0} onConfirm={give}>
        Their balance goes from {number(p.coins)} to about {number(Number(p.coins ?? 0) + n)}.
      </Confirm>
      <Panel title="Latest coin changes">
        {p.coinLog.length === 0 ? <Empty>Nothing yet.</Empty> : p.coinLog.map((x, i) => (
          <div key={i} className={`flex gap-3 px-4 py-2.5 ${i ? "border-t border-border" : ""}`}>
            <span className="w-20 shrink-0 text-faint">{ago(Date.now() - x.time)}</span>
            <span className="min-w-0 flex-1 break-words">{x.kind}{x.note && <span className="text-muted-foreground"> · {x.note}</span>}</span>
            <span className={x.kind === "set" ? "" : Number(x.spent) ? "text-destructive" : "text-good"}>{x.kind === "set" ? "= " : Number(x.spent) ? "−" : "+"}{number(x.amount)}</span>
          </div>
        ))}
      </Panel>
    </>
  );
}
