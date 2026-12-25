import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from "react";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { Switch } from "@/components/ui/switch";
import { api, ago, ApiError, type DiscordConfig, type DiscordState, type GameMode } from "./api";
import green from "./cube-green.png";
import grey from "./cube-grey.png";
import red from "./cube-red.png";
import { Button, Empty, Field, Notice, Panel, Status } from "./ui";

const say = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong.");
const SELECT = "h-9 min-w-0 rounded-md border border-input bg-background px-2 text-foreground";
const DAYS = ["Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"];
const PARTS: Record<string, string> = { chat: "Server chat", top: "Most wins", staff: "Staff log", weekly: "Weekly summary", roles: "Rank roles", commands: "Commands", tickets: "Tickets", nights: "Game nights", week: "Game of the week", about: "Game modes", boosts: "Boosters", welcome: "Role for new people" };
const colour = (n: number) => (n ? "#" + n.toString(16).padStart(6, "0") : "#99a1af");

function Pick({ id, label, value, change, options, empty }: { id: string; label: string; value: string; change: (v: string) => void; options: [string, string, boolean?][]; empty?: string }) {
  return (
    <div className="flex min-w-0 flex-col gap-1.5"><label htmlFor={id} className="text-muted-foreground">{label}</label>
      <select id={id} value={value} onChange={(e) => change(e.target.value)} className={SELECT}>{empty !== undefined && <option value="">{empty}</option>}{options.map(([v, l, off]) => <option key={v} value={v} disabled={off}>{l}</option>)}</select></div>
  );
}

/** One line as it looks in the Discord channel. */
function Said({ cube, children }: { cube: string; children: ReactNode }) {
  return <div className="flex gap-3 py-1.5"><img src={cube} alt="" className="size-9 shrink-0" /><div className="min-w-0"><div className="font-medium text-white">Nano Games <span className="rounded bg-[#5865f2] px-1 text-[10px] font-medium text-white">APP</span></div><div className="break-words text-[#dbdee1]">{children}</div></div></div>;
}

function Part({ title, on, toggle, off, children, action }: { title: string; on: boolean; toggle: (v: boolean) => void; off?: string; children: ReactNode; action?: ReactNode }) {
  return <Panel title={title} action={<>{action}<Switch aria-label={`${title} on or off`} checked={on} disabled={!!off} onCheckedChange={toggle} /></>}><div className="flex flex-col gap-4 p-4">{off && <p className="m-0 text-muted-foreground">{off}</p>}{children}</div></Panel>;
}

/** The list of game modes for the #about channel. Which there are and whether a map is ready comes from the game server; only the words are typed here. */
function Modes({ d, about, change, channels }: { d: DiscordState; about: DiscordConfig["about"]; change: (v: Partial<DiscordConfig["about"]>) => void; channels: [string, string][] }) {
  const own = (g: GameMode) => about.games[g.id] ?? {};
  // Only what differs from the usual words is kept, so a better text in a later version still arrives.
  const set = (g: GameMode, v: { text?: string; kind?: string; hidden?: boolean }) => {
    const next = { ...own(g), ...v }, { [g.id]: _, ...rest } = about.games;
    if (next.text === g.usualText) delete next.text;
    if (next.kind === g.usualKind) delete next.kind;
    if (!next.hidden) delete next.hidden;
    change({ games: Object.keys(next).length ? { ...rest, [g.id]: next } : rest });
  };
  return (
    <>
      <Pick id="d-about" label="Channel" value={about.channel} empty="Choose a channel" change={(v) => change({ channel: v })} options={channels} />
      <p className="m-0 text-faint">One message with every game that is switched on, how it is played, and whether a map is ready for it. New games and maps show up by themselves within half a minute. Your own list in that channel stays: delete it on Discord when you like this one.</p>
      <div className="grid gap-3 sm:grid-cols-2">
        <Field id="d-ip" label="Server address" placeholder="play.example.com" maxLength={100} value={about.ip} onChange={(e) => change({ ip: e.target.value.trim() })} />
        <Field id="d-note" label="Last line" maxLength={300} value={about.note} onChange={(e) => change({ note: e.target.value })} />
      </div>
      {d.games.length === 0 ? <p className="m-0 text-muted-foreground">The game server has not said yet which games it has.</p> : (
        <details><summary className="cursor-pointer text-sidebar-primary">{d.games.length} games, and what is said about them</summary>
          <div className="mt-3 flex flex-col">
            {d.games.map((g) => (
              <fieldset key={g.id} className="m-0 flex min-w-0 flex-col gap-2 border-0 border-t border-border px-0 py-3">
                <legend className="sr-only">{g.name}</legend>
                <div className="flex flex-wrap items-center gap-x-3 gap-y-1"><span className="min-w-0 flex-1 font-medium">{g.name}</span><Status tone={g.online ? "good" : "idle"}>{g.online ? "Online" + (g.maps > 0 ? `, ${g.maps} ${g.maps === 1 ? "map" : "maps"}` : "") : "Offline, no map ready"}</Status><Switch aria-label={`Show ${g.name} in the list`} checked={!own(g).hidden} onCheckedChange={(v) => set(g, { hidden: !v })} /></div>
                {!own(g).hidden && <>
                  <label htmlFor={"d-text-" + g.id} className="sr-only">How {g.name} is played</label>
                  <textarea id={"d-text-" + g.id} rows={2} maxLength={200} placeholder={g.usualText || "How it is played"} value={own(g).text ?? g.usualText} onChange={(e) => set(g, { text: e.target.value })} className="w-full rounded-md border border-input bg-background px-3 py-2 text-foreground" />
                  <select aria-label={`What kind of game ${g.name} is`} value={own(g).kind ?? g.usualKind} onChange={(e) => set(g, { kind: e.target.value })} className={`${SELECT} self-start`}>{Object.entries(d.kinds).map(([k, l]) => <option key={k} value={k}>{l}</option>)}</select>
                </>}
              </fieldset>
            ))}
          </div>
        </details>
      )}
    </>
  );
}

export function DiscordPage() {
  const [d, setD] = useState<DiscordState | null>(null);
  const [cfg, setCfg] = useState<DiscordConfig | null>(null);
  const [saved, setSaved] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const load = useCallback(async (fill = false) => {
    try {
      const r = await api.discord();
      setD(r);
      if (fill) { setCfg(r.config); setSaved(JSON.stringify(r.config)); }
      return r;
    } catch (e) { setError(say(e)); return null; }
  }, []);
  useEffect(() => { load(true); }, [load]);
  const dirty = !!cfg && JSON.stringify(cfg) !== saved;
  // While nothing is being changed the page follows Discord; the first time the bot connects, its server fills itself in.
  useEffect(() => { const t = window.setInterval(() => load(!dirty), 6000); return () => window.clearInterval(t); }, [load, dirty]);
  const act = async (work: () => Promise<{ what: string }>, fill = true) => {
    setBusy(true);
    setError("");
    try { toast.success((await work()).what); await load(fill); } catch (e) { setError(say(e)); } finally { setBusy(false); }
  };
  if (!d || !cfg) return error ? <Notice>{error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  const part = <K extends "chat" | "top" | "staff" | "weekly" | "roles" | "welcome" | "tickets" | "nights" | "about">(k: K, v: Partial<DiscordConfig[K]>) => setCfg({ ...cfg, [k]: { ...cfg[k], ...v } });
  const channels: [string, string][] = d.channels.map((c) => [c.id, "#" + c.name]);
  const ready = d.connected && d.channels.length > 0;
  // The role of the rank everyone starts with, or one that is there under a name like it.
  const firstRole = () => cfg.roles.map[d.usualRank] || d.roles.find((r) => !r.why && /^(guest|visitor|member|player)s?$/i.test(r.name))?.id || "";
  const problems = Object.entries(d.problems);
  const test = (what: "test-chat" | "test-staff" | "weekly", label: string) => <div><Button variant="outline" disabled={busy || dirty} onClick={() => act(() => api.discordDo(what))}>{label}</Button>{dirty && <span className="ml-3 text-faint">Save first</span>}</div>;
  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        <h1 className="m-0 min-w-40 flex-1 text-xl font-semibold">Discord</h1>
        <Status tone={d.connected ? "good" : d.token ? "warn" : "idle"} busy={d.token && !d.connected}>{d.connected ? `${d.bot} is connected` : d.token ? "Connecting" : "Not set up"}</Status>
        {ready && <><Button variant="outline" disabled={!dirty || busy} onClick={() => { setCfg(JSON.parse(saved)); setError(""); }}>Discard</Button><Button disabled={!dirty || busy} onClick={() => act(() => api.discordSave(cfg))}>Save</Button></>}
      </div>
      {error && <Notice>{error}</Notice>}
      {d.token && !d.connected && d.problem && <Notice>{d.problem}</Notice>}
      {d.connected && d.said && <Notice>{d.said}</Notice>}
      {problems.map(([k, v]) => <Notice key={k} tone="warn">{PARTS[k] ?? k}: {v}</Notice>)}

      {!ready && <SetUp d={d} busy={busy} again={() => act(() => api.discordDo("reconnect"))} />}
      {d.connected && d.guilds.length > 1 && <Panel title="Discord server"><div className="p-4"><Pick id="d-guild" label="Which one is yours" value={cfg.guild} empty="Choose" change={(v) => setCfg({ ...cfg, guild: v })} options={d.guilds.map((g) => [g.id, g.name])} /></div></Panel>}
      {ready && d.lacks.length > 0 && <Notice tone="warn">The bot can't do everything yet. It still needs to: {d.lacks.join(", ")}. <a href={d.invite} target="_blank" rel="noreferrer" className="underline">Add it once more</a> to give it that; nothing is lost.</Notice>}
      {ready && !d.reads && <Notice tone="warn">The bot can't read messages yet, so Discord to game chat does not work. On discord.com/developers open your bot, turn on Message Content Intent under Bot, then <button className="cursor-pointer underline" onClick={() => act(() => api.discordDo("reconnect"))}>connect again</button>.</Notice>}

      {ready && <div className="grid items-start gap-5 xl:grid-cols-2">
        <Part title="Server chat" on={cfg.chat.on} toggle={(v) => part("chat", { on: v })}>
          <Pick id="d-chat" label="Channel" value={cfg.chat.channel} empty="Choose a channel" change={(v) => part("chat", { channel: v })} options={channels} />
          <label htmlFor="d-togame" className="flex items-start gap-3"><Switch id="d-togame" checked={cfg.chat.toGame} onCheckedChange={(v) => part("chat", { toGame: v })} /><span>Messages from this channel show up in the game<span className="block text-faint">Anyone who can write in the channel can talk to players. Someone muted in the game stays quiet here once their account is linked.</span></span></label>
          <label htmlFor="d-servers" className="flex items-start gap-3"><Switch id="d-servers" checked={cfg.chat.servers} onCheckedChange={(v) => part("chat", { servers: v })} /><span>Starting, stopping, restarts and maintenance</span></label>
          <div aria-label="How it looks" className="rounded-md bg-[#313338] px-3 py-2 text-[13px]">
            {cfg.chat.servers && <><Said cube={green}><b>Lobby</b> ✅ is up (PHUWMC Core 3.79.0).</Said><Said cube={red}><b>Games</b> 🛑 is stopping.</Said></>}
            <Said cube={grey}><b>Alex</b>: anyone for Sumo?</Said>
          </div>
          {test("test-chat", "Send a test")}
        </Part>

        <Part title="Staff log" on={cfg.staff.on} toggle={(v) => part("staff", { on: v })}>
          <div className="grid gap-3 sm:grid-cols-2">
            <Pick id="d-staff" label="Channel, private to staff" value={cfg.staff.channel} empty="Choose a channel" change={(v) => part("staff", { channel: v })} options={channels} />
            <Pick id="d-ping" label="Role to ping" value={cfg.staff.role} empty="Nobody" change={(v) => part("staff", { role: v })} options={d.roles.map((r) => [r.id, "@" + r.name])} />
          </div>
          {([["reports", "A player is reported"], ["punishments", "Kicks, warnings, mutes, freezes and bans, and when they are lifted"], ["servers", "A server crashes or stays off"], ["fresh", "Someone joins for the first time"]] as const).map(([k, label]) => (
            <div key={k} className="flex items-center gap-3"><label htmlFor={"d-" + k} className="min-w-0 flex-1">{label}</label>
              <select id={"d-" + k} value={cfg.staff[k]} onChange={(e) => part("staff", { [k]: e.target.value })} className={SELECT}><option value="off">Off</option><option value="post">Post</option><option value="ping">Post and ping</option></select></div>
          ))}
          {test("test-staff", "Send a test ping")}
        </Part>

        <Part title="Roles that match ranks" on={cfg.roles.on} toggle={(v) => part("roles", { on: v })} off={d.ranks.length === 0 ? "No server has told the Studio its ranks yet. They need PHUWMC 3.79.0 or newer." : undefined}>
          {d.ranks.length > 0 && <>
            {d.ranks.map((r) => (
              <div key={r.id} className="flex items-center gap-3"><span className="flex min-w-0 flex-1 items-center gap-2"><span aria-hidden="true" className="size-2.5 shrink-0 rounded-full" style={{ background: colour(r.color) }} /><label htmlFor={"d-role-" + r.id}>{r.name}</label></span>
                <select id={"d-role-" + r.id} value={cfg.roles.map[r.id] ?? ""} onChange={(e) => part("roles", { map: { ...cfg.roles.map, [r.id]: e.target.value } })} className={`${SELECT} max-w-56`}><option value="">No role</option>{d.roles.map((x) => <option key={x.id} value={x.id} disabled={!!x.why}>{x.name}{x.why && ` (${x.why})`}</option>)}</select></div>
            ))}
            <div><Button variant="outline" disabled={busy || dirty} onClick={() => act(() => api.discordDo("make-roles"))}>Make the missing roles</Button>{dirty && <span className="ml-3 text-faint">Save first</span>}</div>
            <label htmlFor="d-both" className="flex items-start gap-3"><Switch id="d-both" checked={cfg.roles.both} onCheckedChange={(v) => part("roles", { both: v })} /><span>A role changed on Discord changes the rank in the game too<span className="block text-faint">Anyone who can give these roles on Discord can then give the ranks. The highest rank{d.ranks[0] ? `, ${d.ranks[0].name},` : ""} is only given and taken in the game or here in the Studio. Every change is in the audit log.</span></span></label>
            {cfg.roles.on && cfg.roles.both && !d.joins && <Notice tone="warn">Discord does not tell the bot about changed roles yet, so this can take six hours. On discord.com/developers open your bot, turn on Server Members Intent under Bot, then <button className="cursor-pointer underline" onClick={() => act(() => api.discordDo("reconnect"), !dirty)}>connect again</button>.</Notice>}
            <p className="m-0 text-faint">Players type /discord link in the game, then /link with their code in Discord. New roles have no powers. A role with staff powers can't be chosen, so a rank in the game never gives power over your Discord.</p>
          </>}
        </Part>

        <Part title="Most wins" on={cfg.top.on} toggle={(v) => part("top", { on: v })}>
          <Pick id="d-top" label="Channel" value={cfg.top.channel} empty="Choose a channel" change={(v) => part("top", { channel: v })} options={channels} />
          <p className="m-0 text-faint">One message with the ten players who have won the most games. It changes by itself within a minute. Banned players are left out.</p>
        </Part>

        <Part title="Game modes" on={cfg.about.on} toggle={(v) => part("about", { on: v })}>
          <Modes d={d} about={cfg.about} change={(v) => part("about", v)} channels={channels} />
        </Part>

        <Part title="Support tickets" on={cfg.tickets.on} toggle={(v) => part("tickets", { on: v })} off={!cfg.staff.on || !cfg.staff.role ? "Tickets go to the staff channel. Switch the staff log on and choose the staff role first." : undefined}>
          <Pick id="d-tickets" label="Channel with the button" value={cfg.tickets.channel} empty="Choose a channel" change={(v) => part("tickets", { channel: v })} options={channels} />
          <p className="m-0 text-faint">Players press Open a ticket and say what is wrong. They get a private chat with staff, who claim or close it from the staff channel.</p>
        </Part>

        <Panel title="Game nights"><div className="flex flex-col gap-4 p-4">
          <Pick id="d-nights" label="Channel" value={cfg.nights.channel} empty="No post, only the Discord event" change={(v) => part("nights", { channel: v })} options={channels} />
          <p className="m-0 text-faint">Where a new game night is posted, with a reminder half an hour before. Plan one under <a href="#/events" className="text-sidebar-primary hover:underline">Events</a>. The game of the week has its own channel there.</p>
        </div></Panel>

        <Part title="Weekly summary" on={cfg.weekly.on} toggle={(v) => part("weekly", { on: v })}>
          <div className="grid gap-3 sm:grid-cols-3">
            <Pick id="d-weekly" label="Channel" value={cfg.weekly.channel} empty="Choose a channel" change={(v) => part("weekly", { channel: v })} options={channels} />
            <Pick id="d-day" label="Day" value={String(cfg.weekly.day)} change={(v) => part("weekly", { day: Number(v) })} options={DAYS.map((n, i) => [String(i + 1), n])} />
            <Pick id="d-hour" label={`Time (${cfg.weekly.zone.split("/").pop()?.replace("_", " ")})`} value={String(cfg.weekly.hour)} change={(v) => part("weekly", { hour: Number(v) })} options={Array.from({ length: 24 }, (_, h) => [String(h), `${h % 12 || 12} ${h < 12 ? "am" : "pm"}`])} />
          </div>
          {test("weekly", "Send one now")}
        </Part>

        {(cfg.tickets.on || d.tickets.length > 0) && <Tickets d={d} busy={busy} act={(w) => act(w, !dirty)} />}
        <Part title="Role for new people" on={cfg.welcome.on} toggle={(v) => part("welcome", { on: v, role: cfg.welcome.role || (v ? firstRole() : "") })}>
          <Pick id="d-welcome" label="Role" value={cfg.welcome.role} empty="Choose a role" change={(v) => part("welcome", { role: v })} options={d.roles.map((r) => [r.id, r.name + (r.why && ` (${r.why})`), !!r.why])} />
          {cfg.welcome.on && !d.joins && <Notice tone="warn">Discord does not tell the bot who joins yet, so nobody gets the role. On discord.com/developers open your bot, turn on Server Members Intent under Bot, then <button className="cursor-pointer underline" onClick={() => act(() => api.discordDo("reconnect"), !dirty)}>connect again</button>.</Notice>}
          <p className="m-0 text-faint">Everyone who joins your Discord gets it by themselves, and so does everyone who is there already without a rank's role. Bots and staff are left out. Once someone links their account, the role of their rank takes its place.</p>
        </Part>
        <Links d={d} busy={busy} act={(w) => act(w, !dirty)} />
      </div>}
    </>
  );
}

function SetUp({ d, busy, again }: { d: DiscordState; busy: boolean; again: () => void }) {
  const steps: [string, ReactNode, boolean][] = [
    ["Make the bot", <>On <a href="https://discord.com/developers/applications" target="_blank" rel="noreferrer" className="text-sidebar-primary hover:underline">discord.com/developers</a> choose New Application and name it Nano Games. Under Bot, turn on Server Members Intent and Message Content Intent, and turn off Public Bot.</>, d.token],
    ["Give the Studio its token", <>Still under Bot, choose Reset Token and copy it. On your host, open network-studio, then Environment, and add DISCORD_BOT_TOKEN with the token as its value. The token is a password: never send it to anyone.</>, d.token],
    ["Let it into your Discord server", d.invite ? <><a href={d.invite} target="_blank" rel="noreferrer" className="text-sidebar-primary hover:underline">Add {d.bot} to your server</a>. Then, in Discord under Server Settings, Roles, drag its role above the rank roles.</> : <>A link for this shows up here once the bot is connected.</>, d.guilds.length > 0],
  ];
  return (
    <Panel title="Set up the bot">
      <ol className="m-0 list-none p-0">{steps.map(([t, text, done], i) => (
        <li key={t} className={`flex gap-3 px-4 py-3 ${i ? "border-t border-border" : ""}`}><span aria-hidden="true" className={`grid size-6 shrink-0 place-items-center rounded-full border text-xs ${done ? "border-good/50 text-good" : "border-border text-muted-foreground"}`}>{done ? "✓" : i + 1}</span><div className="min-w-0"><div className="font-medium">{t}{done && <span className="sr-only">, done</span>}</div><p className="m-0 max-w-prose text-muted-foreground">{text}</p></div></li>
      ))}</ol>
      {d.token && <div className="border-t border-border p-4"><Button variant="outline" disabled={busy} onClick={again}>Connect again</Button></div>}
    </Panel>
  );
}

function Tickets({ d, busy, act }: { d: DiscordState; busy: boolean; act: (work: () => Promise<{ what: string }>) => void }) {
  const open = d.tickets.filter((t) => !t.closed);
  return (
    <Panel title={`Tickets (${open.length} open)`}>
      {d.tickets.length === 0 ? <Empty>No tickets yet.</Empty> : <div className="max-h-96 overflow-y-auto">{d.tickets.map((t, i) => (
        <div key={t.id} className={`flex flex-wrap items-start gap-x-4 gap-y-1 px-4 py-3 ${i ? "border-t border-border" : ""}`}>
          <div className="min-w-48 flex-1"><span className="font-medium">#{t.id} {t.name}</span><p className="m-0 line-clamp-3 break-words text-muted-foreground">{t.about}</p></div>
          <div className="text-right"><Status tone={t.closed ? "idle" : t.claimedBy ? "good" : "warn"}>{t.closed ? `Closed by ${t.closedBy}` : t.claimedBy ? `With ${t.claimedBy}` : "Waiting"}</Status><span className="block text-faint">{ago(Date.now() - t.opened)}</span></div>
          {!t.closed && <Button variant="outline" disabled={busy} onClick={() => act(() => api.ticketClose(t.id))}>Close</Button>}
        </div>
      ))}</div>}
    </Panel>
  );
}

function Links({ d, busy, act }: { d: DiscordState; busy: boolean; act: (work: () => Promise<{ what: string }>) => void }) {
  const [player, setPlayer] = useState("");
  const [discord, setDiscord] = useState("");
  const [removing, setRemoving] = useState<DiscordState["links"][number] | null>(null);
  return (
    <Panel title={`Linked accounts (${d.links.length})`}>
      {d.links.length === 0 ? <Empty>Nobody has linked their account yet.</Empty> : <div className="max-h-72 overflow-y-auto">{d.links.map((l, i) => (
        <div key={l.uuid} className={`flex flex-wrap items-center gap-x-4 gap-y-1 px-4 py-2 ${i ? "border-t border-border" : ""}`}><a href={`#/players/${l.uuid}`} className="min-w-32 flex-1 font-medium text-foreground hover:underline">{l.player}</a><span className="min-w-32 flex-1 text-muted-foreground">{l.name}{!!l.boosts && <span className="ml-2 text-good">boosting</span>}{!l.here && <span className="block text-warn">not in your Discord server</span>}</span><span className="text-faint">{ago(Date.now() - l.time)}</span><Button variant="ghost" disabled={busy} onClick={() => setRemoving(l)}>Unlink</Button></div>
      ))}</div>}
      <p className="m-0 border-t border-border px-4 py-3 text-muted-foreground">Who boosts your Discord server and is linked gets the Booster tag by itself, for as long as they boost. It can take ten minutes.</p>
      <form className="flex flex-wrap items-end gap-3 border-t border-border p-4" onSubmit={(e: FormEvent) => { e.preventDefault(); act(() => api.discordLink(player, discord)); }}>
        <Field id="d-player" label="Link by hand: Minecraft name" value={player} onChange={(e) => setPlayer(e.target.value)} required />
        <Field id="d-discord" label="Discord user ID" inputMode="numeric" value={discord} onChange={(e) => setDiscord(e.target.value.trim())} required />
        <Button type="submit" variant="outline" className="h-9" disabled={busy || !player || !discord}>Link</Button>
        <p className="m-0 w-full text-faint">For the ID: in Discord turn on Developer Mode under Advanced, then hold or right-click someone and choose Copy User ID.</p>
      </form>
      <Confirm open={!!removing} onOpenChange={(o) => !o && setRemoving(null)} title={`Unlink ${removing?.player}?`} action="Unlink" destructive onConfirm={() => { const l = removing; if (l) act(() => api.discordUnlink(l.uuid)); }}>Their rank's role is taken back. They can link again at any time.</Confirm>
    </Panel>
  );
}
