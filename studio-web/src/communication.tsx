import { useCallback, useEffect, useMemo, useState, type FormEvent } from "react";
import { parseDocument } from "yaml";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { Switch } from "@/components/ui/switch";
import { api, ago, ApiError, type Broadcast, type ServerRow } from "./api";
import { LiveChat } from "./chat";
import { ChatPreview, MiniMessage } from "./lib/minimessage";
import { setValue } from "./lib/settings";
import { useSharedFile } from "./lib/shared-file";
import { PublishButtons, PublishStatus } from "./publishing";
import { Button, Empty, Field, Notice, Panel, Status } from "./ui";

const say = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong.");
const SELECT = "h-9 rounded-md border border-input bg-background px-2 text-foreground";
const AREA = "w-full rounded-md border border-input bg-background px-3 py-2 text-foreground transition-colors hover:border-ring/50";
const when = (t: number) => new Date(t).toLocaleString("en-AU", { weekday: "short", day: "numeric", month: "short", hour: "numeric", minute: "2-digit" });
const REPEATS: [string, number][] = [["Once", 0], ["Every 30 minutes", 30], ["Every hour", 60], ["Every day", 1440], ["Every week", 10080]];
const repeatName = (m: number) => REPEATS.find(([, n]) => n === m)?.[0].toLowerCase() ?? `every ${m} minutes`;

export function CommunicationPage({ tab, servers }: { tab?: string; servers: ServerRow[] | null }) {
  const at = tab === "automatic" || tab === "chat" ? tab : "";
  return (
    <>
      <h1 className="m-0 text-xl font-semibold">Communication</h1>
      <nav aria-label="Communication" className="flex gap-1 border-b border-border">
        {([["", "Announcements"], ["chat", "Live chat"], ["automatic", "Automatic messages"]] as const).map(([id, label]) => (
          <a key={id} href={`#/communication${id && "/" + id}`} aria-current={id === at ? "page" : undefined}
            className={`-mb-px border-b-2 px-3 py-2 no-underline ${id === at ? "border-ring font-medium text-foreground" : "border-transparent text-muted-foreground hover:text-foreground"}`}>{label}</a>
        ))}
      </nav>
      {at === "automatic" ? <Automatic /> : at === "chat" ? <LiveChat /> : <Announcements servers={servers} />}
    </>
  );
}

// ---- Announcements ----------------------------------------------------------------------------

/** The value a date and time box wants, in this computer's time. */
const local = (t: number) => new Date(t - new Date(t).getTimezoneOffset() * 60000).toISOString().slice(0, 16);

function Announcements({ servers }: { servers: ServerRow[] | null }) {
  const [items, setItems] = useState<Broadcast[] | null>(null);
  const [body, setBody] = useState("");
  const [target, setTarget] = useState("*");
  const [timing, setTiming] = useState<"now" | "later">("now");
  const [at, setAt] = useState(() => local(Date.now() + 3600_000));
  const [every, setEvery] = useState(0);
  const [inGames, setInGames] = useState(true);
  const [asking, setAsking] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const load = useCallback(() => api.broadcasts().then((r) => setItems(r.broadcasts)).catch((e) => setError(say(e))), []);
  useEffect(() => { load(); const t = window.setInterval(load, 4000); return () => window.clearInterval(t); }, [load]);

  const time = new Date(at).getTime();
  const online = (servers ?? []).filter((s) => s.online && (target === "*" || s.server === target));
  const players = online.reduce((n, s) => n + (s.status?.players?.length ?? 0), 0);
  const act = async (work: () => Promise<unknown>, done: string) => {
    setBusy(true);
    setError("");
    try { await work(); toast.success(done); await load(); return true; } catch (e) { setError(say(e)); return false; } finally { setBusy(false); }
  };
  const send = async () => {
    const ok = await act(() => api.broadcastAdd({ body, target, inGames: String(inGames), at: timing === "later" ? time : undefined, everyMinutes: every || undefined }), timing === "now" ? "Announcement sent to the servers" : "Announcement scheduled");
    if (ok) { setBody(""); setEvery(0); setTiming("now"); }
  };
  const waiting = items?.filter((i) => i.nextAt) ?? [];
  const past = items?.filter((i) => !i.nextAt) ?? [];
  const where = target === "*" ? "every server" : target;

  return (
    <>
      <Panel title="New announcement">
        <form className="flex flex-col gap-4 p-4" onSubmit={(e: FormEvent) => { e.preventDefault(); setAsking(true); }}>
          <div className="grid gap-4 lg:grid-cols-2">
            <div className="flex flex-col gap-1.5"><label htmlFor="b-body" className="text-muted-foreground">Message</label>
              <textarea id="b-body" rows={4} maxLength={2000} value={body} onChange={(e) => setBody(e.target.value)} placeholder="<gold>Tournament</gold> <white>starts at 7 pm tonight!" className={AREA + " placeholder:text-faint"} required />
              <p className="m-0 text-faint">Colours and styles: &lt;gold&gt;, &lt;#FFAA00&gt;, &lt;bold&gt;, &lt;gradient:red:gold&gt;. A new line is a new line in chat.</p></div>
            <div className="flex flex-col gap-1.5"><span className="text-muted-foreground">Preview</span>
              <ChatPreview text={body} empty="Your message appears here as players see it." />
              <p className="m-0 text-faint">The server adds the header, footer and sound from your automatic messages, and fills in placeholders such as %player_name%.</p></div>
          </div>
          <div className="flex flex-wrap items-end gap-3">
            <div className="flex flex-col gap-1.5"><label htmlFor="b-target" className="text-muted-foreground">Where</label>
              <select id="b-target" value={target} onChange={(e) => setTarget(e.target.value)} className={SELECT}><option value="*">Every server</option>{servers?.map((s) => <option key={s.server} value={s.server}>{s.server}</option>)}</select></div>
            <div className="flex flex-col gap-1.5"><label htmlFor="b-timing" className="text-muted-foreground">When</label>
              <select id="b-timing" value={timing} onChange={(e) => setTiming(e.target.value as "now")} className={SELECT}><option value="now">Now</option><option value="later">At a set time</option></select></div>
            {timing === "later" && <Field id="b-at" label="Your local time" type="datetime-local" value={at} onChange={(e) => setAt(e.target.value)} required />}
            <div className="flex flex-col gap-1.5"><label htmlFor="b-every" className="text-muted-foreground">Repeat</label>
              <select id="b-every" value={every} onChange={(e) => setEvery(Number(e.target.value))} className={SELECT}>{REPEATS.map(([l, m]) => <option key={m} value={m}>{l}</option>)}</select></div>
            <label htmlFor="b-games" className="flex h-9 items-center gap-2 text-muted-foreground"><Switch id="b-games" checked={inGames} onCheckedChange={setInGames} />Also to players in the middle of a game</label>
            <Button type="submit" className="ml-auto h-9" disabled={busy || !body.trim() || (timing === "later" && !Number.isFinite(time))}>{timing === "now" ? "Send" : "Schedule"}</Button>
          </div>
          {error && <Notice>{error}</Notice>}
        </form>
      </Panel>
      <Confirm open={asking} onOpenChange={setAsking} title={timing === "now" ? `Send this to ${where} now?` : `Schedule this for ${Number.isFinite(time) ? when(time) : ""}?`} action={timing === "now" ? "Send" : "Schedule"} onConfirm={send}>
        <ChatPreview text={body} empty="" />
        <p className="mt-3 mb-0">{timing === "now" ? `${players} ${players === 1 ? "player is" : "players are"} online there right now.` : `It goes to ${where}.`}{every > 0 && ` It repeats ${repeatName(every)} until you cancel it.`}</p>
      </Confirm>
      <Panel title="Waiting">
        {!items ? <Empty>Loading…</Empty> : waiting.length === 0 ? <Empty>Nothing is scheduled.</Empty> : waiting.map((i, n) => (
          <div key={i.id} className={`flex flex-wrap items-start gap-x-4 gap-y-2 px-4 py-3 ${n ? "border-t border-border" : ""}`}>
            <span className="w-44 shrink-0">{when(i.nextAt!)}<span className="block text-faint">{i.everyMinutes ? repeatName(i.everyMinutes) : "once"}, {i.target === "*" ? "every server" : i.target}</span></span>
            <span className="min-w-48 flex-1 break-words whitespace-pre-wrap"><MiniMessage text={i.body} /></span>
            <Button variant="outline" disabled={busy} onClick={() => act(() => api.broadcastCancel(i.id), "Cancelled")}>Cancel</Button>
          </div>
        ))}
      </Panel>
      <Panel title="Sent">
        {!items ? <Empty>Loading…</Empty> : past.length === 0 ? <Empty>Announcements you have sent appear here.</Empty> : past.map((i, n) => (
          <div key={i.id} className={`flex flex-wrap items-start gap-x-4 gap-y-2 px-4 py-3 ${n ? "border-t border-border" : ""}`}>
            <span className="min-w-48 flex-1 break-words whitespace-pre-wrap"><MiniMessage text={i.body} /></span>
            <span className="w-56 text-muted-foreground"><Seen i={i} /></span>
            <Button variant="ghost" onClick={() => { setBody(i.body); setTarget(i.target); window.scrollTo({ top: 0 }); }}>Use again</Button>
          </div>
        ))}
      </Panel>
    </>
  );
}

/** What the servers said. An announcement counts as shown only on a server that answered. */
function Seen({ i }: { i: Broadcast }) {
  if (i.state === "missed") return <Status tone="bad">Not sent, the Studio was off at that time</Status>;
  if (i.state === "cancelled") return <Status tone="idle">Cancelled{i.lastSent ? `, last sent ${ago(Date.now() - i.lastSent)}` : ""}</Status>;
  if (i.seen.length === 0) return Date.now() - (i.lastSent ?? 0) < 15000 ? <Status tone="warn" busy>Waiting for the servers</Status> : <Status tone="warn">No server answered</Status>;
  return <>{i.seen.map((s) => <span key={s.server} className="block"><Status tone="good">{s.server}: {s.players} {s.players === 1 ? "player" : "players"}</Status></span>)}<span className="text-faint">{ago(Date.now() - (i.lastSent ?? 0))}</span></>;
}

// ---- Automatic messages (announcements.yml) -----------------------------------------------------

type Auto = { id: string; enabled: boolean; interval: string; mode: string; messages: string[] };

function Automatic() {
  const f = useSharedFile("announcements.yml");
  const [open, setOpen] = useState("");
  const [name, setName] = useState("");
  const [removing, setRemoving] = useState("");
  const doc = useMemo(() => parseDocument(f.text), [f.text]);
  const list = useMemo<Auto[]>(() => {
    const all = doc.errors.length ? null : doc.toJS()?.announcements;
    return all && typeof all === "object" ? Object.entries<any>(all).map(([id, a]) => ({ id, enabled: a?.enabled !== false, interval: String(a?.interval ?? ""), mode: String(a?.mode ?? "rotate"), messages: (Array.isArray(a?.messages) ? a.messages : [a?.messages ?? ""]).map(String) })) : [];
  }, [doc]);
  const set = (id: string, key: string, value: unknown) => f.setText(setValue(f.text, ["announcements", id, key], value));
  const id = name.trim().toLowerCase().replace(/\s+/g, "-");
  const nameProblem = id && !/^[a-z0-9_-]{1,32}$/.test(id) ? "Use letters, numbers, dashes and underscores." : list.some((a) => a.id.toLowerCase() === id) ? "There is already one with that name." : "";
  const add = (e: FormEvent) => {
    e.preventDefault();
    if (!id || nameProblem) return;
    f.setText(setValue(f.text, ["announcements", id], { enabled: false, interval: "15m", mode: "rotate", messages: ["<yellow>✦</yellow> <gray>Your message"] }));
    setOpen(id);
    setName("");
  };
  const remove = () => { const d = parseDocument(f.text); d.deleteIn(["announcements", removing]); f.setText(d.toString({ lineWidth: 0 })); };
  if (!f.file) return f.error ? <Notice>{f.error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        <p className="m-0 min-w-56 flex-1 text-muted-foreground">Messages every server sends by itself. The time between them is counted on each server.</p>
        <PublishButtons f={f} />
      </div>
      {f.error && <Notice>{f.error}</Notice>}
      {doc.errors.length > 0 && <Notice>announcements.yml has a mistake in it. <a href="#/configuration/announcements.yml" className="underline">Open it as text</a> to put it right.</Notice>}
      <div className="grid items-start gap-5 lg:grid-cols-[minmax(0,1fr)_300px]">
        <Panel>
          {list.length === 0 ? <Empty>There are no automatic messages.</Empty> : list.map((a, i) => (
            <div key={a.id} className={i ? "border-t border-border" : ""}>
              <div className="flex items-center gap-3 px-4 py-3">
                <Switch aria-label={`${a.id} on or off`} checked={a.enabled} onCheckedChange={(v) => set(a.id, "enabled", v)} />
                <button aria-expanded={open === a.id} onClick={() => setOpen(open === a.id ? "" : a.id)} className="flex min-w-0 flex-1 cursor-pointer flex-wrap items-center gap-x-3 text-left hover:underline">
                  <span className="font-medium">{a.id}</span><span className="text-faint">every {a.interval}, {a.messages.length} {a.messages.length === 1 ? "message" : "messages"}</span>
                </button>
              </div>
              {open === a.id && (
                <div className="flex flex-col gap-4 border-t border-border px-4 py-4">
                  <div className="flex flex-wrap gap-3">
                    <Typed id="a-interval" label="Time between" value={a.interval} ok={(v) => /^(\d+(s|m|min|h|d))+$/i.test(v.replace(/\s/g, ""))} change={(v) => set(a.id, "interval", v)} hint="Such as 90s, 10m or 1h30m" />
                    <div className="flex flex-col gap-1.5"><label htmlFor="a-mode" className="text-muted-foreground">Which message</label>
                      <select id="a-mode" value={a.mode} onChange={(e) => set(a.id, "mode", e.target.value)} className={SELECT}><option value="rotate">In order</option><option value="random">A random one</option><option value="fixed">Always the first</option></select></div>
                  </div>
                  {a.messages.map((m, n) => (
                    <div key={n} className="grid gap-3 lg:grid-cols-2">
                      <div><label htmlFor={`a-m${n}`} className="sr-only">Message {n + 1}</label><textarea id={`a-m${n}`} rows={3} value={m} onChange={(e) => set(a.id, "messages", a.messages.map((x, k) => (k === n ? e.target.value : x)))} className={AREA} />
                        {a.messages.length > 1 && <button onClick={() => set(a.id, "messages", a.messages.filter((_, k) => k !== n))} className="cursor-pointer text-destructive hover:underline">Remove this message</button>}</div>
                      <ChatPreview text={m} empty="An empty message is not sent." />
                    </div>
                  ))}
                  <div className="flex gap-2"><Button variant="outline" onClick={() => set(a.id, "messages", [...a.messages, "<gray>Your message"])}>Add a message</Button>
                    <Button variant="destructive" className="ml-auto" onClick={() => setRemoving(a.id)}>Delete {a.id}</Button></div>
                </div>
              )}
            </div>
          ))}
          <form onSubmit={add} className="flex flex-wrap items-end gap-2 border-t border-border p-4">
            <div className="min-w-48 flex-1"><Field id="a-new" label="New automatic message" placeholder="Its name, such as vote" value={name} onChange={(e) => setName(e.target.value)} hint={nameProblem || undefined} /></div>
            <Button type="submit" variant="outline" className="h-9 self-start mt-[22px]" disabled={!id || !!nameProblem}>Add</Button>
          </form>
        </Panel>
        <PublishStatus dirty={f.dirty} result={f.result} />
      </div>
      <Confirm open={!!removing} onOpenChange={(o) => !o && setRemoving("")} title={`Delete ${removing}?`} action="Delete" destructive onConfirm={remove}>The servers stop sending it once you publish.</Confirm>
    </>
  );
}

/** A text box that only stores what makes sense, when it is left. */
function Typed({ id, label, value, ok, change, hint }: { id: string; label: string; value: string; ok: (v: string) => boolean; change: (v: string) => void; hint: string }) {
  const [typed, setTyped] = useState(value);
  useEffect(() => setTyped(value), [value]);
  const done = () => { if (typed !== value && ok(typed)) change(typed.trim()); };
  return <Field id={id} label={label} value={typed} aria-invalid={!ok(typed)} onChange={(e) => setTyped(e.target.value)} onBlur={done} onKeyDown={(e) => e.key === "Enter" && done()} hint={ok(typed) ? hint : "That is not a time. " + hint} />;
}
