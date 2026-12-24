import { useCallback, useEffect, useState, type FormEvent } from "react";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { Switch } from "@/components/ui/switch";
import { api, ApiError, type Night, type PlannedEvent, type WeekState } from "./api";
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
      <div className="grid items-start gap-5 xl:grid-cols-2"><GameWeek /><GameNights /></div>
      <Panel title="Plan extra coins or XP">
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

const SELECT = "h-9 min-w-0 rounded-md border border-input bg-background px-2 text-foreground";

function GameWeek() {
  const [w, setW] = useState<WeekState | null>(null);
  const [form, setForm] = useState({ on: false, hour: 12, times: 20, channel: "" });
  const [pick, setPick] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const load = useCallback((fill = false) => api.week().then((r) => { setW(r); if (fill) setForm({ on: r.on, hour: r.hour, times: r.times, channel: r.channel }); }).catch((e) => setError(say(e))), []);
  useEffect(() => { load(true); const t = window.setInterval(() => load(), 10000); return () => window.clearInterval(t); }, [load]);
  const act = async (work: () => Promise<{ what: string }>, fill = false) => { setBusy(true); setError(""); try { toast.success((await work()).what); await load(fill); } catch (e) { setError(say(e)); } finally { setBusy(false); } };
  if (!w) return <Panel title="Game of the week">{error ? <div className="p-4"><Notice>{error}</Notice></div> : <Empty>Loading…</Empty>}</Panel>;
  const dirty = form.on !== w.on || form.hour !== w.hour || form.times !== w.times || form.channel !== w.channel;
  return (
    <Panel title="Game of the week" action={<Switch aria-label="Game of the week on or off" checked={form.on} onCheckedChange={(v) => setForm({ ...form, on: v })} />}>
      {w.on && <div className="border-b border-border p-4">{w.now ? <><p className="m-0 text-lg font-semibold">{w.now.name}</p><p className="m-0 text-muted-foreground">until {when(w.now.ends)}</p></> : <p className="m-0 text-muted-foreground">Waiting for the game server to say which games can be played.</p>}</div>}
      <div className="flex flex-col gap-4 p-4">
        <div className="grid gap-3 sm:grid-cols-3">
          <div className="flex min-w-0 flex-col gap-1.5"><label htmlFor="w-times" className="text-muted-foreground">It pays</label><select id="w-times" value={form.times} onChange={(e) => setForm({ ...form, times: Number(e.target.value) })} className={SELECT}>{[[15, "1.5× coins"], [20, "2× coins"], [30, "3× coins"]].map(([v, l]) => <option key={v} value={v}>{l}</option>)}</select></div>
          <div className="flex min-w-0 flex-col gap-1.5"><label htmlFor="w-hour" className="text-muted-foreground">Sundays at, AEST</label><select id="w-hour" value={form.hour} onChange={(e) => setForm({ ...form, hour: Number(e.target.value) })} className={SELECT}>{Array.from({ length: 24 }, (_, h) => <option key={h} value={h}>{h % 12 || 12} {h < 12 ? "am" : "pm"}</option>)}</select></div>
          <div className="flex min-w-0 flex-col gap-1.5"><label htmlFor="w-channel" className="text-muted-foreground">Post on Discord</label><select id="w-channel" value={form.channel} onChange={(e) => setForm({ ...form, channel: e.target.value })} className={SELECT}><option value="">Not yet</option>{w.channels.map((c) => <option key={c.id} value={c.id}>#{c.name}</option>)}{form.channel && !w.channels.some((c) => c.id === form.channel) && <option value={form.channel}>The chosen channel</option>}</select></div>
        </div>
        <div className="flex flex-wrap gap-2"><Button disabled={busy || !dirty} onClick={() => act(() => api.weekSave({ ...form, on: String(form.on) }), true)}>Save</Button>{w.now && w.channel && <Button variant="outline" disabled={busy || dirty} onClick={() => act(() => api.weekPost())}>Post it now</Button>}</div>
        {w.on && w.games.length > 0 && <div className="flex flex-wrap items-end gap-2"><div className="flex min-w-0 flex-col gap-1.5"><label htmlFor="w-pick" className="text-muted-foreground">Choose it yourself</label><select id="w-pick" value={pick} onChange={(e) => setPick(e.target.value)} className={SELECT}><option value="">Pick a game</option>{w.games.map((g) => <option key={g.id} value={g.id} disabled={g.id === w.now?.game}>{g.name}</option>)}</select></div><Button variant="outline" className="h-9" disabled={busy || !pick} onClick={() => { act(() => api.weekPick(pick)); setPick(""); }}>Make it this week's</Button></div>}
        {error && <Notice>{error}</Notice>}
        <p className="m-0 text-faint">A different game every week, and it is always in the session. The post on Discord pings nobody.{w.before.length > 0 && ` Before: ${w.before.map((b) => b.name).join(", ")}.`}</p>
      </div>
    </Panel>
  );
}

const NIGHT: Record<Night["state"], ["good" | "idle" | "bad", string]> = { planned: ["idle", "Planned"], on: ["good", "On now"], over: ["idle", "Over"], cancelled: ["bad", "Cancelled"] };

function GameNights() {
  const [r, setR] = useState<{ nights: Night[]; ready: boolean } | null>(null);
  const [title, setTitle] = useState("Nano Games night");
  const [body, setBody] = useState("");
  const [[from, to], setTimes] = useState(saturday);
  const [tell, setTell] = useState(true);
  const [off, setOff] = useState<Night | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const load = useCallback(() => api.nights().then(setR).catch((e) => setError(say(e))), []);
  useEffect(() => { load(); const t = window.setInterval(load, 15000); return () => window.clearInterval(t); }, [load]);
  const act = async (work: () => Promise<{ what: string }>, done: string) => { setBusy(true); setError(""); try { await work(); toast.success(done); await load(); } catch (e) { setError(say(e)); } finally { setBusy(false); } };
  const f = new Date(from).getTime(), t = new Date(to).getTime();
  return (
    <Panel title="Game nights on Discord">
      {r && !r.ready ? <Empty>The Discord bot is not connected yet. Set it up on the <a href="#/discord" className="text-sidebar-primary hover:underline">Discord page</a>.</Empty> : (
        <form className="flex flex-col gap-4 p-4" onSubmit={(e: FormEvent) => { e.preventDefault(); act(() => api.nightAdd({ title, body, starts: f, ends: t, tell: String(tell) }), "Game night planned"); }}>
          <Field id="n-title" label="Name" value={title} maxLength={100} onChange={(e) => setTitle(e.target.value)} required />
          <div className="flex flex-col gap-1.5"><label htmlFor="n-body" className="text-muted-foreground">What happens</label><textarea id="n-body" rows={2} maxLength={1000} value={body} onChange={(e) => setBody(e.target.value)} className="w-full rounded-md border border-input bg-background px-3 py-2 text-foreground" /></div>
          <div className="grid gap-3 sm:grid-cols-2"><Field id="n-from" label="Starts, your time" type="datetime-local" value={from} onChange={(e) => setTimes([e.target.value, to])} required /><Field id="n-to" label="Ends" type="datetime-local" value={to} onChange={(e) => setTimes([from, e.target.value])} required /></div>
          <label htmlFor="n-tell" className="flex items-center gap-3"><Switch id="n-tell" checked={tell} onCheckedChange={setTell} /><span>Also tell players in the game, half an hour before and at the start</span></label>
          <div><Button type="submit" disabled={busy || !title.trim() || !(t > f)}>Plan game night</Button></div>
          {error && <Notice>{error}</Notice>}
          <p className="m-0 text-faint">It becomes an event on Discord. Players press Interested, and Discord tells them when it starts.</p>
        </form>
      )}
      {r?.nights.map((n) => (
        <div key={n.id} className="flex flex-wrap items-center gap-x-4 gap-y-1 border-t border-border px-4 py-3"><span className="min-w-40 flex-1 font-medium break-words">{n.title}<span className="block font-normal text-faint">{when(n.starts)}, {n.people} signed up</span></span><Status tone={NIGHT[n.state][0]}>{NIGHT[n.state][1]}</Status>{(n.state === "planned" || n.state === "on") && <Button variant="outline" disabled={busy} onClick={() => setOff(n)}>{n.state === "on" ? "End now" : "Call off"}</Button>}</div>
      ))}
      <Confirm open={!!off} onOpenChange={(o) => !o && setOff(null)} title={`${off?.state === "on" ? "End" : "Call off"} ${off?.title}?`} action={off?.state === "on" ? "End it" : "Call it off"} destructive onConfirm={() => { const n = off; if (n) act(() => api.nightCancel(n.id), "Done"); }}>{off?.people ?? 0} people signed up. The event on Discord is {off?.state === "on" ? "ended" : "cancelled"}, and players in the game are not told any more.</Confirm>
    </Panel>
  );
}
