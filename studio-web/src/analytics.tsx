import { useEffect, useState } from "react";
import { api, ApiError, type Analytics } from "./api";
import { Empty, Notice, Panel } from "./ui";

const n = (x: unknown, digits = 0) => Number(x ?? 0).toLocaleString("en-AU", { maximumFractionDigits: digits });
const dayName = (day: number) => new Date(day * 86400000).toLocaleDateString("en-AU", { day: "numeric", month: "short", timeZone: "UTC" });
const hourName = (h: number) => (h % 12 || 12) + (h < 12 ? " am" : " pm");

/** One series of bars. Every bar can be read by hovering, by keyboard and from the hidden table. */
function Bars({ label, items, every, digits }: { label: string; items: { name: string; value: number; note?: string }[]; every: number; digits?: number }) {
  const [at, setAt] = useState<number | null>(null);
  const top = Math.max(1, ...items.map((i) => i.value));
  const shown = at === null ? null : items[at];
  return (
    <div className="p-4">
      <p aria-live="polite" className="m-0 mb-3 h-5 text-muted-foreground">{shown ? <><span className="text-foreground">{shown.name}</span>: {shown.note ?? n(shown.value, digits)}</> : `Most: ${n(Math.max(0, ...items.map((i) => i.value)), digits)}`}</p>
      <div className="flex h-36 items-end gap-0.5 border-b border-border" onMouseLeave={() => setAt(null)}>
        {items.map((i, k) => (
          <button key={k} type="button" aria-label={`${i.name}: ${i.note ?? n(i.value, digits)}`} onMouseEnter={() => setAt(k)} onFocus={() => setAt(k)} onBlur={() => setAt(null)} className="flex h-full min-w-0 flex-1 cursor-default items-end focus-visible:outline-1 focus-visible:outline-ring">
            <span className={`block w-full rounded-t-sm ${at === k ? "bg-foreground" : "bg-ring"}`} style={{ height: i.value ? `max(2px, ${(i.value / top) * 100}%)` : 0 }} />
          </button>
        ))}
      </div>
      <div aria-hidden="true" className="mt-1.5 flex gap-0.5 text-faint">{items.map((i, k) => <span key={k} className="min-w-0 flex-1 overflow-visible text-xs whitespace-nowrap">{k % every === 0 ? i.name : ""}</span>)}</div>
      <span className="sr-only">{label}</span>
    </div>
  );
}

export function AnalyticsPage() {
  const [a, setA] = useState<Analytics | null>(null);
  const [error, setError] = useState("");
  useEffect(() => { api.analytics().then(setA).catch((e) => setError(e instanceof ApiError ? e.message : "Something went wrong.")); }, []);
  if (!a) return error ? <Notice>{error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  const days = Array.from({ length: 30 }, (_, i) => a.today - 29 + i);
  const of = (list: { day: number; players: number }[], d: number) => Number(list.find((x) => Number(x.day) === d)?.players ?? 0);
  const busiest = [...a.hours].sort((x, y) => Number(y.players) - Number(x.players))[0];
  const fresh = Number(a.back.fresh), came = Number(a.back.came);
  const newWeek = days.slice(-7).reduce((s, d) => s + of(a.newPlayers, d), 0);
  const matches = a.games.reduce((s, g) => s + Number(g.matches), 0);
  const facts: [string, string, string][] = [
    ["Busiest hour", busiest && Number(busiest.players) > 0 ? hourName(Number(busiest.hour)) : "–", busiest && Number(busiest.players) > 0 ? `${n(busiest.players, 1)} players on average` : "Not enough data yet"],
    ["New players, 7 days", n(newWeek), "First time on the network"],
    ["New players who came back", fresh ? Math.round((came / fresh) * 100) + "%" : "–", fresh ? `${came} of ${fresh}, on a later day` : "Nobody was new 7 to 30 days ago"],
    ["Matches, 30 days", n(matches), a.games[0] ? `Most played: ${a.games[0].game}` : "None yet"],
  ];
  return (
    <>
      <h1 className="m-0 text-xl font-semibold">Analytics</h1>
      {a.since && Date.now() - a.since < 14 * 86400000 && <Notice tone="warn">Players per day and busiest hours are counted since {new Date(a.since).toLocaleDateString("en-AU", { day: "numeric", month: "long" })}, when the Studio started keeping them.</Notice>}
      <dl className="m-0 grid grid-cols-2 gap-px overflow-hidden rounded-lg border border-border bg-border lg:grid-cols-4">
        {facts.map(([l, v, note]) => <div key={l} className="bg-card px-4 py-3"><dt className="text-muted-foreground">{l}</dt><dd className="m-0 mt-1 text-xl font-semibold tabular-nums">{v}</dd><dd className="m-0 mt-1 text-faint">{note}</dd></div>)}
      </dl>
      <div className="grid items-start gap-5 lg:grid-cols-2">
        <Panel title="Players per day"><Bars label="Different players on each of the last 30 days" every={7} items={days.map((d) => ({ name: dayName(d), value: of(a.days, d) }))} /></Panel>
        <Panel title="New players per day"><Bars label="Players who joined for the first time on each of the last 30 days" every={7} items={days.map((d) => ({ name: dayName(d), value: of(a.newPlayers, d) }))} /></Panel>
        <Panel title="Players by hour of the day, last 14 days"><Bars label="Average players online by hour, your time" every={6} digits={1} items={Array.from({ length: 24 }, (_, h) => { const x = a.hours.find((y) => Number(y.hour) === h); return { name: hourName(h), value: Number(x?.players ?? 0), note: x ? `${n(x.players, 1)} on average, ${n(x.most)} at most` : "none" }; })} /></Panel>
        <Panel title="Games played, 30 days">
          {a.games.length === 0 ? <Empty>No matches yet.</Empty> : <div className="flex flex-col gap-2.5 p-4">{a.games.map((g) => (
            <div key={g.game} className="flex items-center gap-3"><span className="w-28 shrink-0 truncate capitalize">{g.game}</span><span className="h-3 flex-1"><span className="block h-full rounded-sm bg-ring" style={{ width: `max(3px, ${(Number(g.matches) / Number(a.games[0].matches)) * 100}%)` }} /></span><span className="w-32 text-right text-muted-foreground tabular-nums">{n(g.matches)}, {n(g.players, 1)} players</span></div>
          ))}</div>}
        </Panel>
      </div>
    </>
  );
}
