import { useEffect, useState } from "react";
import { api, ago, ApiError, type Economy } from "./api";
import { Empty, Notice, Panel } from "./ui";

const n = (x: number) => Number(x).toLocaleString("en-AU");
// What the servers call each movement of coins, in plain words. One that is not listed is shown as the server wrote it.
const KIND: Record<string, string> = {
  start: "Starting balance", pay: "Paid by a player", give: "Given by staff", take: "Taken by staff", set: "Balance set by staff", refund: "Refund",
  minigame: "Minigames", "party-bet": "Nano Games bets", nightcore: "Other plugins",
  casino: "Casino", "level-reward": "Level rewards", reward: "Rewards",
};
const kind = (k: string) => KIND[k] ?? k.replace(/[-_]/g, " ").replace(/^./, (c) => c.toUpperCase());
const SETTINGS: [string, string][] = [
  ["economy.yml", "Currency, starting balance and limits"], ["party.yml", "What a Nano Games session pays"], ["minigames.yml", "What each game pays"],
  ["level-rewards.yml", "Level rewards"], ["community-rewards.yml", "Community rewards"], ["casino.yml", "Casino and claw"],
];

export function EconomyPage() {
  const [e, setE] = useState<Economy | null>(null);
  const [files, setFiles] = useState<string[]>([]);
  const [error, setError] = useState("");
  useEffect(() => {
    const load = () => api.economy().then((x) => { setE(x); setError(""); }).catch((x) => setError(x instanceof ApiError ? x.message : "Something went wrong."));
    load();
    api.files().then((r) => setFiles(r.files.map((f) => f.path))).catch(() => {});
    const t = window.setInterval(load, 15000);
    return () => window.clearInterval(t);
  }, []);
  if (!e) return error ? <Notice>{error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  const made = e.week.reduce((s, w) => s + Number(w.made), 0), gone = e.week.reduce((s, w) => s + Number(w.gone), 0);
  const settings = SETTINGS.filter(([p]) => files.includes(p));
  const who = (id?: string, name?: string) => (id ? <a href={`#/players/${id}`} className="font-medium text-foreground hover:underline">{name ?? "Unknown"}</a> : null);
  return (
    <>
      <div className="flex flex-wrap items-center gap-3"><h1 className="m-0 min-w-40 flex-1 text-xl font-semibold">Economy</h1>
        <p className="m-0 text-muted-foreground">To give or take coins, open a profile under <a href="#/players" className="text-sidebar-primary hover:underline">Players</a>.</p></div>
      {error && <Notice>{error}</Notice>}
      <dl className="m-0 grid grid-cols-2 gap-px overflow-hidden rounded-lg border border-border bg-border lg:grid-cols-4">
        {[["Coins in circulation", n(e.totals.coins)], ["Players with coins", n(e.totals.players)], ["Made in 7 days", "+" + n(made)], ["Spent or taken in 7 days", "−" + n(gone)]].map(([l, v]) => (
          <div key={l} className="bg-card px-4 py-3"><dt className="text-muted-foreground">{l}</dt><dd className="m-0 mt-1 text-xl font-semibold tabular-nums">{v}</dd></div>
        ))}
      </dl>
      {e.weekCut && <Notice tone="warn">The coin log is very long, so the 7-day figures cover only its newest 100,000 lines.</Notice>}
      <div className="grid items-start gap-5 lg:grid-cols-2">
        <Panel title="Where coins came from and went, 7 days">
          {e.week.length === 0 ? <Empty>No coins moved this week.</Empty> : (
            <div className="overflow-x-auto"><table className="w-full"><thead><tr className="text-left text-muted-foreground"><th className="px-4 py-2 font-normal">Reason</th><th className="px-3 py-2 text-right font-normal">Made</th><th className="px-3 py-2 text-right font-normal">Gone</th><th className="px-4 py-2 text-right font-normal">Between players</th></tr></thead>
              <tbody>{e.week.map((w) => <tr key={w.kind} className="border-t border-border tabular-nums"><td className="px-4 py-2">{kind(w.kind)}</td>{[w.made, w.gone, w.moved].map((x, i) => <td key={i} className={`px-3 py-2 text-right last:pr-4 ${Number(x) ? "" : "text-faint"}`}>{Number(x) ? n(x) : "–"}</td>)}</tr>)}</tbody></table></div>
          )}
        </Panel>
        <div className="flex min-w-0 flex-col gap-5">
          <Panel title="Most coins">
            {e.richest.length === 0 ? <Empty>Nobody has coins yet.</Empty> : e.richest.map((p, i) => (
              <div key={p.uuid} className={`flex gap-3 px-4 py-2 ${i ? "border-t border-border" : ""}`}><span className="w-5 text-faint tabular-nums">{i + 1}</span><span className="flex-1">{who(p.uuid, p.name)}</span><span className="tabular-nums">{n(p.coins)}</span></div>
            ))}
          </Panel>
          {settings.length > 0 && <Panel title="Settings">{settings.map(([p, l], i) => <a key={p} href={`#/configuration/${p}`} className={`block px-4 py-2.5 text-foreground no-underline hover:bg-accent ${i ? "border-t border-border" : ""}`}>{l}</a>)}</Panel>}
        </div>
      </div>
      <Panel title="Latest coin movements">
        {e.latest.length === 0 ? <Empty>Nothing yet.</Empty> : e.latest.map((x, i) => (
          <div key={x.id} className={`flex flex-wrap gap-x-3 gap-y-0.5 px-4 py-2.5 ${i ? "border-t border-border" : ""}`}>
            <span className="w-24 shrink-0 text-faint">{ago(Date.now() - x.time)}</span>
            <span className="min-w-40 flex-1 break-words">{who(x.fromId, x.fromName)}{x.fromId && x.toId ? " paid " : ""}{who(x.toId, x.toName)}<span className="text-muted-foreground"> · {kind(x.kind)}{x.note ? `, ${x.note}` : ""}</span></span>
            <span className={`tabular-nums ${x.kind === "set" ? "" : !x.fromId ? "text-good" : !x.toId ? "text-destructive" : ""}`}>{x.kind === "set" ? "= " : !x.fromId ? "+" : !x.toId ? "−" : ""}{n(x.amount)}</span>
          </div>
        ))}
      </Panel>
    </>
  );
}
