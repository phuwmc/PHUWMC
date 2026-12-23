import { useCallback, useEffect, useState, type FormEvent } from "react";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { api, ApiError, type PlannedEvent } from "./api";
import { ChatPreview, MiniMessage } from "./lib/minimessage";
import { Button, Empty, Field, Notice, Panel, Status } from "./ui";

const say = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong.");
const local = (t: number) => new Date(t - new Date(t).getTimezoneOffset() * 60000).toISOString().slice(0, 16);
const when = (t: number) => new Date(t).toLocaleString("en-AU", { weekday: "short", day: "numeric", month: "short", hour: "numeric", minute: "2-digit" });
const DAY = 86400000;
const TIMES = [10, 15, 20, 30, 40, 50];
const REPEAT: Record<number, string> = { 0: "Once", 1: "Every day", 7: "Every week" };

/** When the one that is on now, or else the next one, begins: the same rule as on the servers. */
const start = (e: PlannedEvent, now: number) => (e.repeatDays === 0 || now < e.to ? e.from : e.from + (Math.floor((now - e.to) / (e.repeatDays * DAY)) + 1) * e.repeatDays * DAY);
const gives = (e: { coins: number; xp: number }) => [e.coins > 1 && `${e.coins}× coins`, e.xp > 1 && `${e.xp}× XP`].filter(Boolean).join(", ");

/** The next Saturday, 6 to 9 in the evening: what most events want. */
function saturday(): [string, string] {
  const d = new Date();
  d.setDate(d.getDate() + ((6 - d.getDay() + 7) % 7));
  d.setHours(18, 0, 0, 0);
  if (d.getTime() < Date.now()) d.setDate(d.getDate() + 7);
  return [local(d.getTime()), local(d.getTime() + 3 * 3600000)];
}

export function EventsPage() {
  const [events, setEvents] = useState<PlannedEvent[] | null>(null);
  const [name, setName] = useState("<gold>Double coins</gold>");
  const [coins, setCoins] = useState(20);
  const [xp, setXp] = useState(10);
  const [[from, to], setTimes] = useState(saturday);
  const [repeat, setRepeat] = useState(0);
  const [removing, setRemoving] = useState<PlannedEvent | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const load = useCallback(() => api.events().then((r) => setEvents(r.events)).catch((e) => setError(say(e))), []);
  useEffect(() => { load(); const t = window.setInterval(load, 15000); return () => window.clearInterval(t); }, [load]);
  const act = async (work: () => Promise<unknown>, done: string) => {
    setBusy(true);
    setError("");
    try { await work(); toast.success(done); await load(); } catch (e) { setError(say(e)); } finally { setBusy(false); }
  };
  const now = Date.now();
  const sorted = [...(events ?? [])].sort((a, b) => start(a, now) - start(b, now));
  const select = "h-9 rounded-md border border-input bg-background px-2 text-foreground";
  const f = new Date(from).getTime(), t = new Date(to).getTime();
  return (
    <>
      <h1 className="m-0 text-xl font-semibold">Events</h1>
      <Panel title="Plan an event">
        <form className="flex flex-col gap-4 p-4" onSubmit={(e: FormEvent) => { e.preventDefault(); act(() => api.eventAdd({ name, coins, xp, from: f, to: t, repeatDays: repeat }), "Event planned"); }}>
          <div className="grid gap-4 lg:grid-cols-2">
            <Field id="e-name" label="Name, as players see it" value={name} maxLength={100} onChange={(e) => setName(e.target.value)} required />
            <div className="flex flex-col gap-1.5"><span className="text-muted-foreground">Players are told</span><ChatPreview text={`<gold><bold>EVENT</bold></gold> ${name}<reset> <gray>has started! It lasts <white>${Number.isFinite(t - f) && t > f ? Math.round((t - f) / 60000) + " minutes" : "…"}</white>.`} empty="" /></div>
          </div>
          <div className="flex flex-wrap items-end gap-3">
            {([["e-coins", "Coins", coins, setCoins], ["e-xp", "XP", xp, setXp]] as const).map(([id, label, v, set]) => (
              <div key={id} className="flex flex-col gap-1.5"><label htmlFor={id} className="text-muted-foreground">{label}</label>
                <select id={id} value={v} onChange={(e) => set(Number(e.target.value))} className={select}>{TIMES.map((x) => <option key={x} value={x}>{x === 10 ? "As usual" : `${x / 10}×`}</option>)}</select></div>
            ))}
            <Field id="e-from" label="Starts, your time" type="datetime-local" value={from} onChange={(e) => setTimes([e.target.value, to])} required />
            <Field id="e-to" label="Ends" type="datetime-local" value={to} onChange={(e) => setTimes([from, e.target.value])} required />
            <div className="flex flex-col gap-1.5"><label htmlFor="e-repeat" className="text-muted-foreground">Repeat</label>
              <select id="e-repeat" value={repeat} onChange={(e) => setRepeat(Number(e.target.value))} className={select}>{Object.entries(REPEAT).map(([k, l]) => <option key={k} value={k}>{l}</option>)}</select></div>
            <Button type="submit" className="ml-auto h-9" disabled={busy || !name.trim() || !(t > f) || (coins === 10 && xp === 10)}>Plan event</Button>
          </div>
          {error && <Notice>{error}</Notice>}
          <p className="m-0 text-faint">Players are told an hour, ten minutes and a minute before, when it starts and when it ends. It counts for what they earn in games, chat challenges and playtime rewards, on top of their rank's own bonus. The servers keep to the plan by themselves, also when the Studio is off.</p>
        </form>
      </Panel>
      <Panel title="Planned">
        {!events ? <Empty>Loading…</Empty> : sorted.length === 0 ? <Empty>Nothing is planned.</Empty> : sorted.map((e, i) => {
          const s = start(e, now), end = s + (e.to - e.from), on = now >= s && now < end, over = now >= end;
          return (
            <div key={e.id} className={`flex flex-wrap items-center gap-x-4 gap-y-2 px-4 py-3 ${i ? "border-t border-border" : ""}`}>
              <span className="min-w-48 flex-1"><MiniMessage text={e.name} /><span className="block text-faint">{gives(e)}</span></span>
              <span className="min-w-56">{when(s)} to {when(end)}<span className="block text-faint">{REPEAT[e.repeatDays]}</span></span>
              <span className="w-24"><Status tone={on ? "good" : "idle"}>{on ? "On now" : over ? "Over" : "Planned"}</Status></span>
              <Button variant="outline" disabled={busy} onClick={() => setRemoving(e)}>{on ? "End now" : "Remove"}</Button>
            </div>
          );
        })}
      </Panel>
      <Confirm open={!!removing} onOpenChange={(o) => !o && setRemoving(null)} title="Remove this event?" action="Remove" destructive onConfirm={() => { const e = removing; if (e) act(() => api.eventCancel(e.id), "Event removed"); }}>
        {removing && <><MiniMessage text={removing.name} />: {gives(removing)}. {removing.repeatDays ? "It does not come back either." : ""}</>}
      </Confirm>
    </>
  );
}
