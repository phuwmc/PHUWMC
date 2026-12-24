import { useCallback, useEffect, useMemo, useState, type FormEvent } from "react";
import { parseDocument } from "yaml";
import { toast } from "sonner";
import { api, ApiError, type MadeCosmetic, type Profile, type Timeline, type TimelineEntry } from "./api";
import { MiniMessage } from "./lib/minimessage";
import { RestorePlayer } from "./outside";
import { Button, Empty, Field, Notice, Panel } from "./ui";

const say = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong.");
const n = (x: unknown) => Number(x ?? 0).toLocaleString("en-AU");
const clock = (t: number) => new Date(t).toLocaleTimeString("en-AU", { hour: "numeric", minute: "2-digit" });
const date = (t: number) => new Date(t).toLocaleDateString("en-AU", { weekday: "short", day: "numeric", month: "short", year: "numeric" });
const title = (s = "") => s.replace(/[-_]/g, " ").replace(/^./, (c) => c.toUpperCase());
const SHOW: [string, string][] = [["all", "Everything"], ["visit", "Visits"], ["game", "Games"], ["coins", "Coins"], ["punishment", "Punishments"], ["report", "Reports"]];

function line(e: TimelineEntry): [string, string] {
  switch (e.kind) {
    case "visit": return ["Online", e.until && e.until - e.time > 60000 ? `until ${clock(e.until)}, ${Math.round((e.until - e.time) / 60000)} min` : "for a moment"];
    case "punishment": return [title(e.what), (e.detail ?? "") + (e.until ? `, ended ${date(e.until)}` : "")];
    case "coins": return [`${Number(e.amount) < 0 ? "−" : "+"}${n(Math.abs(Number(e.amount)))} coins`, title(e.what) + (e.detail ? `, ${e.detail}` : "")];
    case "game": return [`Played ${title(e.what)}`, `on ${e.detail}${Number(e.amount) ? `, earned ${n(e.amount)} coins` : ""}`];
    case "reported": return ["Was reported", `${e.detail} (by ${e.what}${e.until ? ", handled" : ""})`];
    case "reports": return [`Reported ${e.what}`, e.detail ?? ""];
    default: return ["First time on the network", ""];
  }
}

export function TimelineTab({ uuid, name }: { uuid: string; name: string }) {
  const [t, setT] = useState<Timeline | null>(null);
  const [show, setShow] = useState("all");
  const [note, setNote] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const load = useCallback(() => api.timeline(uuid).then(setT).catch((e) => setError(say(e))), [uuid]);
  useEffect(() => { load(); }, [load]);
  const act = async (work: () => Promise<{ what: string }>) => {
    setBusy(true);
    setError("");
    try { await work(); setNote(""); await load(); } catch (e) { setError(say(e)); } finally { setBusy(false); }
  };
  const entries = (t?.entries ?? []).filter((e) => show === "all" || (show === "report" ? e.kind.startsWith("report") : e.kind === show));
  return (
    <div className="grid items-start gap-5 lg:grid-cols-[minmax(0,1fr)_340px]">
      <Panel title="Timeline" action={<select aria-label="Show" value={show} onChange={(e) => setShow(e.target.value)} className="h-8 rounded-md border border-input bg-background px-2 text-foreground">{SHOW.map(([k, l]) => <option key={k} value={k}>{l}</option>)}</select>}>
        {!t ? <Empty>{error || "Loading…"}</Empty> : entries.length === 0 ? <Empty>Nothing to show.</Empty> : entries.map((e, i) => {
          const [what, detail] = line(e);
          return (
            <div key={i}>
              {(i === 0 || date(entries[i - 1].time) !== date(e.time)) && <p className={`m-0 bg-secondary/40 px-4 py-1.5 text-muted-foreground ${i ? "border-t border-border" : ""}`}>{date(e.time)}</p>}
              <div className="flex gap-3 border-t border-border px-4 py-2"><span className="w-20 shrink-0 text-faint tabular-nums">{clock(e.time)}</span><span className="min-w-0 flex-1 break-words"><span className="font-medium">{what}</span> <span className="text-muted-foreground">{detail}</span></span></div>
            </div>
          );
        })}
        <p className="m-0 border-t border-border px-4 py-3 text-faint">Visits are kept from the day the Studio went online, for four months.</p>
      </Panel>
      <Panel title="Notes">
        <form className="flex flex-col gap-2 p-4" onSubmit={(e: FormEvent) => { e.preventDefault(); act(() => api.noteAdd(uuid, note)); }}>
          <label htmlFor="n-note" className="text-muted-foreground">Only you see these. {name} never does.</label>
          <textarea id="n-note" rows={3} maxLength={1000} value={note} onChange={(e) => setNote(e.target.value)} className="rounded-md border border-input bg-background px-3 py-2 text-foreground" />
          <div><Button type="submit" disabled={busy || !note.trim()}>Add note</Button></div>
          {error && t && <Notice>{error}</Notice>}
        </form>
        {t?.notes.map((x) => <div key={x.id} className="flex items-start gap-3 border-t border-border px-4 py-3"><span className="min-w-0 flex-1 break-words whitespace-pre-wrap">{x.note}<span className="mt-1 block text-faint">{date(x.time)}</span></span><Button variant="ghost" disabled={busy} onClick={() => act(() => api.noteDelete(x.id))}>Delete</Button></div>)}
      </Panel>
    </div>
  );
}

const KINDS: [string, string, string][] = [["win", "win-effects", "Win effects"], ["kill", "kill-effects", "Kill effects"], ["cage", "cages", "Cages"], ["trail", "trails", "Trails"], ["arrow", "arrow-trails", "Arrow trails"], ["chat", "chat-colors", "Chat colours"], ["hat", "hats", "Hats"], ["pet", "pets", "Pets"]];

export function GiftsTab({ p, done }: { p: Profile; done: () => Promise<void> }) {
  const [xp, setXp] = useState("");
  const [text, setText] = useState("");
  const [pick, setPick] = useState("");
  const [busy, setBusy] = useState(false);
  const [answer, setAnswer] = useState<{ tone: "good" | "bad" | "warn"; text: string } | null>(null);
  const [made, setMade] = useState<MadeCosmetic[]>([]);
  useEffect(() => { api.cosmetics().then((r) => setMade(r.list.filter((m) => m.live))).catch(() => {}); }, []);
  useEffect(() => { api.file("cosmetics.yml").then((f) => setText(f.content)).catch(() => {}); }, []);
  const all = useMemo(() => {
    const y = text ? parseDocument(text).toJS() : {};
    const own = made.length ? [{ label: "Made in the Studio", items: made.map((m) => ({ value: `${m.data.kind}:made-${m.id}`, name: m.data.name })) }] : [];
    return own.concat(KINDS.map(([id, section, label]) => ({ label, items: Object.entries<any>(y?.[section] ?? {}).filter(([, c]) => c && typeof c === "object").map(([key, c]) => ({ value: `${id}:${key}`, name: String(c.name ?? key) })) })).filter((k) => k.items.length));
  }, [text, made]);
  const chosen = all.flatMap((k) => k.items).find((i) => i.value === pick);
  const give = async (what: "xp" | "cosmetic", value: string) => {
    setBusy(true);
    setAnswer(null);
    const ask = Date.now();
    try {
      await api.gift(p.uuid, what, value, ask);
      for (let i = 0; i < 12; i++) {
        await new Promise((r) => window.setTimeout(r, 700));
        const a = await api.answer(ask);
        if (a.answered) {
          setAnswer({ tone: a.done ? "good" : "bad", text: a.text ?? "" });
          if (a.done) { toast.success(a.text); setXp(""); await done(); }
          return;
        }
      }
      setAnswer({ tone: "warn", text: "The server has not answered. Look at the player again before you repeat it." });
    } catch (e) { setAnswer({ tone: "bad", text: say(e) }); } finally { setBusy(false); }
  };
  const amount = /^[+-]?\d{1,9}$/.test(xp.trim()) ? Number(xp) : 0;
  return (
    <>
      {answer && <Notice tone={answer.tone}>{answer.text}</Notice>}
      <div className="grid items-start gap-5 lg:grid-cols-2">
        <Panel title={`Level ${p.levels.level ?? 1}, ${n(p.levels.xp)} XP`}>
          <form className="flex flex-wrap items-end gap-3 p-4" onSubmit={(e) => { e.preventDefault(); give("xp", String(amount)); }}>
            <Field id="x-amount" label="XP to add" value={xp} onChange={(e) => setXp(e.target.value)} placeholder="500 or -500" required />
            <Button type="submit" className="h-9" disabled={busy || !amount}>{amount < 0 ? "Take XP" : "Add XP"}</Button>
            <p className="m-0 w-full text-faint">The level follows from the XP. Rewards of levels reached this way are paid as usual, once each.</p>
          </form>
        </Panel>
        <Panel title="Give a cosmetic">
          <form className="flex flex-wrap items-end gap-3 p-4" onSubmit={(e) => { e.preventDefault(); give("cosmetic", pick); }}>
            <div className="flex min-w-48 flex-1 flex-col gap-1.5"><label htmlFor="x-cosmetic" className="text-muted-foreground">Theirs for good, also while they are offline</label>
              <select id="x-cosmetic" value={pick} onChange={(e) => setPick(e.target.value)} className="h-9 rounded-md border border-input bg-background px-2 text-foreground"><option value="">{all.length ? "Choose one" : "Cosmetics need shared settings"}</option>
                {all.map((k) => <optgroup key={k.label} label={k.label}>{k.items.map((i) => <option key={i.value} value={i.value}>{i.name.replace(/<[^<>]*>/g, "")}</option>)}</optgroup>)}</select></div>
            <Button type="submit" className="h-9" disabled={busy || !pick}>Give</Button>
            {chosen && <p className="m-0 w-full"><MiniMessage text={chosen.name} /></p>}
          </form>
        </Panel>
      </div>
      <RestorePlayer uuid={p.uuid} name={p.name} online={!!p.server} done={done} />
      <p className="m-0 text-faint">To give coins, use the Coins tab. That also works while they are offline.</p>
    </>
  );
}
