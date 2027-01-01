import { useEffect, useMemo, useState } from "react";
import { ArrowDown, ArrowUp } from "lucide-react";
import { parseDocument } from "yaml";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { Switch } from "@/components/ui/switch";
import { api, ago, ApiError, type Games, type ServerRow, type SessionAction } from "./api";
import { MiniMessage } from "./lib/minimessage";
import { setValue } from "./lib/settings";
import { GamePage } from "./game-settings";
import { useSharedFile } from "./lib/shared-file";
import { PublishButtons, PublishStatus } from "./publishing";
import { Button, Empty, Notice, Panel, Status } from "./ui";

const say = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong.");
const ASK: Partial<Record<SessionAction, [string, string, string]>> = {
  skip: ["Skip this game?", "Skip game", "The game ends now and nobody gets coins for it. The session goes on with the next one."],
  "restart-game": ["Start this game again?", "Restart game", "The game being played starts again. Nobody gets coins for the first try."],
  restart: ["Restart the whole session?", "Restart session", "The scores are wiped and the same players start again from the first game."],
  stop: ["Stop the session?", "Stop session", "Everyone goes back to the hub, with no results and no rewards."],
};
const READY: Record<string, ["good" | "warn" | "idle", string]> = { ready: ["good", "Ready"], "left-out": ["idle", "Left out"], off: ["idle", "Off in minigames.yml"], "no-arena": ["warn", "No arena ready"] };

export function MinigamesPage({ servers, game }: { servers: ServerRow[] | null; game?: string }) {
  return game && /^[a-z]+$/.test(game) ? <GamePage key={game} id={game} /> : <Overview servers={servers} />;
}

function Overview({ servers }: { servers: ServerRow[] | null }) {
  const [games, setGames] = useState<Games | null>(null);
  const [names, setNames] = useState<Record<string, string>>({});
  const [paths, setPaths] = useState<string[]>([]);
  const [error, setError] = useState("");
  useEffect(() => {
    const load = () => api.games().then(setGames).catch((e) => setError(say(e)));
    load();
    const t = window.setInterval(load, 15000);
    api.files().then((r) => setPaths(r.files.map((f) => f.path))).catch(() => {});
    api.file("minigames.yml").then((f) => {
      const all = parseDocument(f.content).toJS()?.games ?? {};
      setNames(Object.fromEntries(Object.entries<any>(all).map(([id, g]) => [id, String(g?.name ?? id)])));
    }).catch(() => {});
    return () => window.clearInterval(t);
  }, []);
  const Name = ({ id }: { id: string }) => <MiniMessage text={names[id] ?? id} />;
  return (
    <>
      <h1 className="m-0 text-xl font-semibold">Minigames</h1>
      {error && <Notice>{error}</Notice>}
      <Live servers={servers} />
      <Order servers={servers} games={games} paths={paths} Name={Name} />
      <Panel title="Latest matches">
        {!games ? <Empty>Loading…</Empty> : games.matches.length === 0 ? <Empty>No matches have been played yet.</Empty> : games.matches.map((m, i) => (
          <div key={m.id} className={`flex flex-wrap gap-x-4 gap-y-0.5 px-4 py-2.5 ${i ? "border-t border-border" : ""}`}>
            <span className="w-24 shrink-0 text-faint">{ago(Date.now() - m.started)}</span>
            <span className="min-w-44 flex-1"><Name id={m.game} /> <span className="text-muted-foreground">on {m.arena}</span></span>
            <span className="text-muted-foreground">{m.players} {m.players === 1 ? "player" : "players"}{m.ended ? `, ${Math.max(1, Math.round((m.ended - m.started) / 60000))} min` : ""}</span>
            <span className="w-40 text-right">{m.winner ? <a href={`#/players/${m.winner}`} className="text-foreground hover:underline">{m.winnerName ?? "Unknown"} won</a> : <span className="text-faint">No single winner</span>}</span>
          </div>
        ))}
      </Panel>
    </>
  );
}

/** The session as the game server last reported it (every few seconds), and what can be asked of it. */
function Live({ servers }: { servers: ServerRow[] | null }) {
  const [asking, setAsking] = useState<SessionAction | null>(null);
  const [busy, setBusy] = useState(false);
  const [answer, setAnswer] = useState<{ tone: "good" | "bad" | "warn"; text: string } | null>(null);
  const server = servers?.find((s) => s.online && s.status?.data?.["party.runs"] === "true");
  if (!servers) return <Panel title="Nano Games session"><Empty>Loading…</Empty></Panel>;
  if (!server) return <Panel title="Nano Games session"><Empty>The game server is not online, or its PHUWMC is older than 3.75.0.</Empty></Panel>;
  const d = (k: string) => server.status?.data?.["party." + k] ?? "";
  const playing = d("status") === "Playing";
  const ask = async (action: SessionAction) => {
    setBusy(true);
    setAnswer(null);
    const id = Date.now();
    try {
      await api.session(action, id);
      for (let i = 0; i < 12; i++) {
        await new Promise((r) => window.setTimeout(r, 700));
        const a = await api.sessionAnswer(id);
        if (a.answered) {
          setAnswer({ tone: a.done ? "good" : "bad", text: a.text ?? "" });
          if (a.done) toast.success(a.text);
          return;
        }
      }
      setAnswer({ tone: "warn", text: `${server.server} has not answered. Look at the session below before you try again.` });
    } catch (e) { setAnswer({ tone: "bad", text: say(e) }); } finally { setBusy(false); }
  };
  const say2 = asking ? ASK[asking] : undefined;
  return (
    <Panel title="Nano Games session" action={<span className="text-muted-foreground">{server.server}</span>}>
      <div className="flex flex-col gap-4 p-4">
        <div className="flex flex-wrap items-start gap-x-8 gap-y-3">
          <div><p className="m-0 text-muted-foreground">Status</p><p className="m-0 mt-1 text-base font-medium"><Status tone={playing ? "good" : d("status") === "No arena" || d("status") === "Closed" ? "warn" : "idle"}>{({ Playing: "Playing", Starting: `Starting in ${d("starts-in")}s`, Open: "Waiting for players", Closed: "Closed", "No arena": "No arena ready" } as Record<string, string>)[d("status")] ?? d("status")}</Status></p></div>
          {playing && <><div><p className="m-0 text-muted-foreground">Now, game {d("round")} of {d("rounds")}</p><p className="m-0 mt-1 text-base"><MiniMessage text={d("game") || "–"} /></p></div>
            <div><p className="m-0 text-muted-foreground">Next</p><p className="m-0 mt-1 text-base"><MiniMessage text={d("next") || "–"} /></p></div></>}
          <div><p className="m-0 text-muted-foreground">Playing</p><p className="m-0 mt-1 text-base tabular-nums">{d("players") || 0}</p></div>
          <div><p className="m-0 text-muted-foreground">Waiting</p><p className="m-0 mt-1 text-base tabular-nums">{d("waiting") || 0}</p></div>
        </div>
        <div className="flex flex-wrap gap-2">
          <Button disabled={busy || playing || !Number(d("waiting"))} onClick={() => ask("start")}>Start now</Button>
          <Button variant="outline" disabled={busy || !playing} onClick={() => setAsking("skip")}>Skip game</Button>
          <Button variant="outline" disabled={busy || !playing} onClick={() => setAsking("restart-game")}>Restart game</Button>
          <Button variant="outline" disabled={busy || !playing} onClick={() => setAsking("restart")}>Restart session</Button>
          <Button variant="destructive" disabled={busy || !playing} onClick={() => setAsking("stop")}>Stop session</Button>
          {busy && <span className="self-center"><Status tone="warn" busy>Waiting for {server.server}</Status></span>}
        </div>
        {answer && <Notice tone={answer.tone}>{answer.text}</Notice>}
      </div>
      <Confirm open={!!asking} onOpenChange={(o) => !o && setAsking(null)} title={say2?.[0] ?? ""} action={say2?.[1] ?? ""} destructive={asking === "stop"} onConfirm={() => { if (asking) ask(asking); }}>{say2?.[2]}</Confirm>
    </Panel>
  );
}

/** party.yml: which games a session plays and in what order. */
function Order({ servers, games, paths, Name }: { servers: ServerRow[] | null; games: Games | null; paths: string[]; Name: (p: { id: string }) => React.ReactNode }) {
  const f = useSharedFile("party.yml");
  const doc = useMemo(() => parseDocument(f.text), [f.text]);
  const all = doc.errors.length ? null : doc.toJS()?.games;
  const order: string[] = Array.isArray(all?.order) ? all.order.map(String) : [];
  const out: string[] = Array.isArray(all?.disabled) ? all.disabled.map(String) : [];
  const set = (key: string, v: unknown) => f.setText(setValue(f.text, ["games", key], v));
  const reported = servers?.find((s) => s.online && s.status?.data?.["party.runs"] === "true")?.status?.data?.["party.list"] ?? "";
  const ready = Object.fromEntries(reported.split(",").filter(Boolean).map((x) => x.split(":")));
  const move = (i: number, by: number) => { const next = [...order]; [next[i], next[i + by]] = [next[i + by], next[i]]; set("order", next); };
  if (!f.file) return f.error ? <Notice>{f.error}</Notice> : <Panel title="Games of a session"><Empty>Loading…</Empty></Panel>;
  const playing = order.filter((id) => !out.includes(id)).length;
  const each = Number(all?.["per-session"] ?? 0);
  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        <div className="min-w-56 flex-1"><h2 className="m-0 text-base font-semibold">Games of a session</h2><p className="m-0 mt-0.5 text-muted-foreground">A change counts from the next session.</p></div>
        <PublishButtons f={f} />
      </div>
      {f.error && <Notice>{f.error}</Notice>}
      {doc.errors.length > 0 && <Notice>party.yml has a mistake in it. <a href="#/configuration/party.yml?text" className="underline">Open it as text</a> to put it right.</Notice>}
      <div className="grid items-start gap-5 lg:grid-cols-[minmax(0,1fr)_300px]">
        <Panel>
          {order.map((id, i) => {
            const stats = games?.played.find((p) => p.game === id);
            const r = READY[out.includes(id) ? "left-out" : ready[id] === "left-out" ? "" : ready[id]];
            const file = `games/${id}.yml`;
            return (
              <div key={id} className={`flex items-center gap-3 px-4 py-2 ${i ? "border-t border-border" : ""}`}>
                <Switch aria-label={`Play ${id}`} checked={!out.includes(id)} onCheckedChange={(on) => set("disabled", on ? out.filter((x) => x !== id) : [...out, id])} />
                <span className="w-5 text-right text-faint tabular-nums">{i + 1}</span>
                <span className="flex min-w-0 flex-1 flex-wrap items-center gap-x-4"><span className="min-w-36"><Name id={id} /></span>{r && <span className="text-muted-foreground"><Status tone={r[0]}>{r[1]}</Status></span>}
                  <span className="text-faint">{stats ? `${stats.matches} played, ${stats.week} this week` : games ? "never played" : ""}</span></span>
                {paths.includes(file) && <a href={`#/minigames/${id}`} className="text-muted-foreground hover:text-foreground hover:underline">Settings</a>}
                <span className="flex"><Button variant="ghost" size="icon" aria-label={`Move ${id} up`} disabled={i === 0 || all?.randomise} onClick={() => move(i, -1)}><ArrowUp size={15} /></Button>
                  <Button variant="ghost" size="icon" aria-label={`Move ${id} down`} disabled={i === order.length - 1 || all?.randomise} onClick={() => move(i, 1)}><ArrowDown size={15} /></Button></span>
              </div>
            );
          })}
        </Panel>
        <div className="flex min-w-0 flex-col gap-5">
          <Panel title="Session">
            <div className="flex flex-col gap-4 p-4">
              <label htmlFor="g-random" className="flex items-center gap-3"><Switch id="g-random" checked={!!all?.randomise} onCheckedChange={(v) => set("randomise", v)} />A new order every session</label>
              <label htmlFor="g-fresh" className="flex items-center gap-3"><Switch id="g-fresh" disabled={!all?.randomise} checked={!!all?.randomise && all?.["avoid-repeats"] !== false} onCheckedChange={(v) => set("avoid-repeats", v)} />Games just played come up less</label>
              <label htmlFor="g-arenas" className="flex items-center gap-3"><Switch id="g-arenas" checked={!!all?.["every-arena"]} onCheckedChange={(v) => set("every-arena", v)} />Play every arena of a game</label>
              <div className="flex flex-col gap-1.5"><label htmlFor="g-each" className="text-muted-foreground">Games in one session</label>
                <select id="g-each" value={each} onChange={(e) => set("per-session", Number(e.target.value))} className="h-9 rounded-md border border-input bg-background px-2 text-foreground"><option value={0}>All of them ({playing})</option>{Array.from({ length: Math.max(order.length, each) }, (_, i) => <option key={i + 1} value={i + 1}>{i + 1}</option>)}</select></div>
              <a href="#/configuration/party.yml" className="text-sidebar-primary hover:underline">All session settings</a>
            </div>
          </Panel>
          <PublishStatus dirty={f.dirty} result={f.result} />
        </div>
      </div>
    </>
  );
}
