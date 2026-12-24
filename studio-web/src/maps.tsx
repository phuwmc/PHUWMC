import { ImagePlus } from "lucide-react";
import { useCallback, useEffect, useMemo, useState } from "react";
import { parseDocument } from "yaml";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { Switch } from "@/components/ui/switch";
import { api, ago, ApiError, type GameMap, type MapsState } from "./api";
import { MiniMessage } from "./lib/minimessage";
import { Button, Empty, Notice, Panel, Status } from "./ui";

const say = (e: unknown) => (e instanceof ApiError || e instanceof Error ? e.message : "Something went wrong.");
const STATE: Record<GameMap["state"], ["good" | "warn" | "idle", string]> = { ready: ["good", "Ready"], playing: ["good", "Being played"], off: ["idle", "Off"], unfinished: ["warn", "Not finished"], unsaved: ["warn", "Not saved"] };

/** Photos from a phone are many megabytes: it is made at most 1600 pixels wide before it is sent. */
async function smaller(file: File): Promise<Blob> {
  const picture = await createImageBitmap(file).catch(() => { throw new Error("That file is not a picture this browser can read."); });
  const by = Math.min(1, 1600 / Math.max(picture.width, picture.height)), canvas = document.createElement("canvas");
  canvas.width = Math.round(picture.width * by);
  canvas.height = Math.round(picture.height * by);
  canvas.getContext("2d")!.drawImage(picture, 0, 0, canvas.width, canvas.height);
  picture.close();
  return new Promise((done, fail) => canvas.toBlob((b) => (b ? done(b) : fail(new Error("The picture could not be made smaller."))), "image/jpeg", 0.85));
}

export function MapsPage() {
  const [state, setState] = useState<MapsState | null>(null);
  const [names, setNames] = useState<Record<string, string>>({});
  const [game, setGame] = useState("");
  const [error, setError] = useState("");
  const load = useCallback(() => api.maps().then((r) => { setState(r); setError(""); }).catch((e) => setError(say(e))), []);
  useEffect(() => {
    load();
    const t = window.setInterval(load, 10000);
    api.file("minigames.yml").then((f) => { const all = parseDocument(f.content).toJS()?.games ?? {}; setNames(Object.fromEntries(Object.entries<any>(all).map(([id, g]) => [id, String(g?.name ?? id)]))); }).catch(() => {});
    return () => window.clearInterval(t);
  }, [load]);
  const games = useMemo(() => [...new Set(state?.maps.map((m) => m.game) ?? [])].sort(), [state]);
  const maps = (state?.maps ?? []).filter((m) => !game || m.game === game).sort((a, b) => a.game.localeCompare(b.game) || a.arena.localeCompare(b.arena));
  const most = Math.max(1, ...(state?.played.map((p) => p.month) ?? []));
  const plain = (id: string) => (names[id] ?? id).replace(/<[^<>]*>/g, "");
  return (
    <>
      <div className="flex flex-wrap items-end gap-3">
        <div className="min-w-56 flex-1"><h1 className="m-0 text-xl font-semibold">Maps</h1><p className="m-0 mt-0.5 text-muted-foreground">Every map on the game server, how often it is played, and your picture of it.</p></div>
        {games.length > 1 && <div className="flex flex-col gap-1.5"><label htmlFor="m-game" className="text-muted-foreground">Game</label><select id="m-game" value={game} onChange={(e) => setGame(e.target.value)} className="h-9 rounded-md border border-input bg-background px-2 text-foreground"><option value="">All games</option>{games.map((g) => <option key={g} value={g}>{plain(g)}</option>)}</select></div>}
      </div>
      {error && <Notice>{error}</Notice>}
      {!state ? <Panel><Empty>Loading…</Empty></Panel>
        : !state.server ? <Panel><Empty>The game server is not online. Its maps show when it is.</Empty></Panel>
        : !state.known ? <Panel><Empty>{state.server} needs plugin 3.83.0 to show its maps.</Empty></Panel>
        : maps.length === 0 ? <Panel><Empty>There are no maps yet. Make one in the game with /minigames setup.</Empty></Panel>
        : <div className="grid items-start gap-5 md:grid-cols-2 2xl:grid-cols-3">{maps.map((m) => <Card key={m.game + m.arena} m={m} name={names[m.game] ?? m.game} played={state.played.find((p) => p.arena === m.arena && p.game === m.game)} most={most} server={state.server} reload={load} />)}</div>}
    </>
  );
}

function Card({ m, name, played, most, server, reload }: { m: GameMap; name: string; played?: MapsState["played"][number]; most: number; server: string; reload: () => Promise<void> }) {
  const [busy, setBusy] = useState("");
  const [error, setError] = useState("");
  const [note, setNote] = useState<string | null>(null);
  const [removing, setRemoving] = useState(false);
  const work = async (what: string, run: () => Promise<unknown>) => { setBusy(what); setError(""); try { await run(); await reload(); } catch (e) { setError(say(e)); } finally { setBusy(""); } };
  const turn = (on: boolean) => work("switch", async () => {
    const ask = Date.now();
    await api.mapSwitch(m.arena, on, ask);
    for (let i = 0; i < 12; i++) {
      await new Promise((r) => window.setTimeout(r, 700));
      const a = await api.answer(ask);
      if (a.answered) { if (!a.done) throw new Error(a.text); toast.success(a.text); await new Promise((r) => window.setTimeout(r, 5500)); return; }
    }
    throw new Error(`${server} has not answered. Look again in a moment before you repeat it.`);
  });
  const photo = (file?: File) => { if (file) work("photo", async () => { await api.mapPhoto(m.arena, await smaller(file)); toast.success("New picture"); }); };
  const id = `m-${m.arena}`;
  return (
    <section className="min-w-0 overflow-hidden rounded-lg border border-border bg-card" aria-label={m.arena}>
      <label htmlFor={id + "-photo"} className={`group relative block cursor-pointer bg-background ${m.photo ? "aspect-video" : "h-28"} focus-within:outline-2 focus-within:-outline-offset-2 focus-within:outline-ring`}>
        {m.photo ? <img src={`/map/${m.arena}?v=${m.photo}`} alt={`${m.arena}`} loading="lazy" className="size-full object-cover" /> : null}
        <span className={`absolute inset-0 grid place-content-center justify-items-center gap-2 text-muted-foreground ${m.photo ? "bg-black/55 opacity-0 transition-opacity group-focus-within:opacity-100 group-hover:opacity-100" : ""}`}><ImagePlus size={22} />{busy === "photo" ? "Uploading" : m.photo ? "Change the picture" : "Add a picture"}</span>
        <input id={id + "-photo"} type="file" accept="image/*" disabled={!!busy} className="sr-only" onChange={(e) => { photo(e.target.files?.[0]); e.target.value = ""; }} />
      </label>
      <div className="flex flex-col gap-3 p-4">
        <div className="flex items-start gap-3">
          <div className="min-w-0 flex-1"><h2 className="m-0 text-base font-semibold break-words">{m.arena}</h2><p className="m-0 text-muted-foreground"><MiniMessage text={name} /></p></div>
          <Switch aria-label={`${m.arena} on or off`} checked={m.on} disabled={!!busy || m.state === "playing"} onCheckedChange={turn} />
        </div>
        <Status tone={STATE[m.state][0]} busy={busy === "switch"}>{busy === "switch" ? `Waiting for ${server}` : STATE[m.state][1]}</Status>
        {m.state === "unfinished" && <p className="m-0 text-muted-foreground">{m.problem}</p>}
        {m.state === "unsaved" && <p className="m-0 text-muted-foreground">Its blocks were changed and not saved. In the game: /minigames save {m.arena}</p>}
        <div>
          <div className="h-1.5 overflow-hidden rounded-full bg-background" aria-hidden="true"><div className="h-full rounded-full bg-primary" style={{ width: `${((played?.month ?? 0) / most) * 100}%` }} /></div>
          <p className="m-0 mt-1.5 text-muted-foreground">{!played ? "Never played" : <>{played.month} {played.month === 1 ? "game" : "games"} in 30 days, {played.matches} in all<span className="block text-faint">{Number(played.players).toFixed(1).replace(/\.0$/, "")} players on average{played.ms ? `, ${Math.max(1, Math.round(played.ms / 60000))} min each` : ""}, last {ago(Date.now() - played.last)}</span></>}</p>
        </div>
        {note === null ? <button type="button" onClick={() => setNote(m.note)} className="cursor-pointer text-left break-words whitespace-pre-wrap text-muted-foreground hover:text-foreground">{m.note || "Add a note for yourself"}</button> : (
          <div className="flex flex-col gap-2"><label htmlFor={id + "-note"} className="sr-only">Note about {m.arena}</label><textarea id={id + "-note"} rows={2} maxLength={500} autoFocus value={note} onChange={(e) => setNote(e.target.value)} className="w-full rounded-md border border-input bg-background px-3 py-2 text-foreground" />
            <div className="flex gap-2"><Button disabled={!!busy} onClick={() => work("note", async () => { await api.mapNote(m.arena, note); setNote(null); })}>Save note</Button><Button variant="ghost" onClick={() => setNote(null)}>Cancel</Button></div></div>
        )}
        {m.photo > 0 && <button type="button" onClick={() => setRemoving(true)} className="cursor-pointer self-start text-faint hover:text-foreground hover:underline">Remove the picture</button>}
        {error && <Notice>{error}</Notice>}
      </div>
      <Confirm open={removing} onOpenChange={setRemoving} title={`Remove the picture of ${m.arena}?`} action="Remove" destructive onConfirm={() => work("photo", () => api.mapPhotoDelete(m.arena))}>Only the picture goes. The map itself is not touched.</Confirm>
    </section>
  );
}
