// The tags of one player (a tab of their page), and the players of one tag (on the page with the ranks and tags).
import { useCallback, useEffect, useMemo, useState, type ReactNode } from "react";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { api, ApiError, type MadeCosmetic, type PlayerRow, type PlayerTags } from "./api";
import { Look, masteryWords, readMastery, readTags, tagFiles, type Files, type Tag } from "./tags";
import { Button, Empty, Notice, Panel, Status } from "./ui";

const say = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong.");
type Shown = Pick<Tag, "key" | "name" | "group" | "picture" | "words" | "about">;

export function TagsTab({ uuid, name, online }: { uuid: string; name: string; online: boolean }) {
  const [t, setT] = useState<PlayerTags | null>(null);
  const [files, setFiles] = useState<Files | null>(null);
  const [made, setMade] = useState<MadeCosmetic[]>([]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [taking, setTaking] = useState<Shown | null>(null);
  const load = useCallback(() => api.playerTags(uuid).then(setT).catch((e) => setError(say(e))), [uuid]);
  useEffect(() => { load(); tagFiles().then(setFiles).catch((e) => setError(say(e))); api.cosmetics().then((c) => setMade(c.list)).catch(() => {}); }, [load]);
  const all = useMemo(() => (files ? readTags(files, made, null) : []), [files, made]);
  const act = async (work: () => Promise<{ what: string }>) => { setBusy(true); setError(""); try { toast.success((await work()).what); await load(); } catch (e) { setError(say(e)); } finally { setBusy(false); } };
  if (!t || !files) return error ? <Notice>{error}</Notice> : <p className="text-muted-foreground">Loading…</p>;

  const free = new Set(made.filter((m) => m.live && m.data.kind === "tag" && m.data.get === "free").map((m) => "made-" + m.id));
  const has = (key: string) => (key.startsWith("special-") ? t.special.includes(key.slice(8)) : t.have.includes(key) || free.has(key));
  const m = readMastery(files);
  // The colour is the player's level in that game; here the first one stands for all.
  const mastery: Shown[] = m.rows.filter((g) => t.have.includes("mastery-" + g.id)).map((g) => ({ key: "mastery-" + g.id, name: `${g.name} mastery`, group: "Mastery", picture: `mastery_${g.id}_${m.colours[0]?.tier}`, words: m.colours[0] ? masteryWords(m, g.short, m.colours[0].tier) : g.name, about: "From playing. In the game it has the colour of their level." }));
  const mine: Shown[] = [...all.filter((x) => has(x.key)), ...mastery], others = all.filter((x) => !has(x.key));
  const full = t.shown.length >= t.most;
  const show = (key: string) => act(() => api.playerTagsShow(uuid, t.shown.includes(key) ? t.shown.filter((k) => k !== key) : [...t.shown, key]));
  const row = (x: Shown, first: boolean, buttons: ReactNode, more?: string) => (
    <div key={x.key} data-player-tag={x.key} className={`flex flex-wrap items-center gap-x-4 gap-y-2 px-4 py-3 ${first ? "" : "border-t border-border"}`}>
      <span className="min-w-10 sm:min-w-28"><Look picture={x.picture} words={x.words} name={x.name} pack size={22} /></span>
      <span className="min-w-32 flex-1"><span className="font-medium">{x.name}</span><span className="block text-muted-foreground">{x.about}{more && <span className="text-faint">{x.about ? " " : ""}{more}</span>}</span></span>
      <span className="flex items-center gap-2">{buttons}</span>
    </div>
  );
  return (
    <>
      {error && <Notice>{error}</Notice>}
      <Panel title={`${name} has ${mine.length} ${mine.length === 1 ? "tag" : "tags"}, and shows ${t.shown.length} of at most ${t.most}`}>
        {mine.length === 0 ? <Empty>No tags yet. Give one below.</Empty> : mine.map((x, i) => {
          const on = t.shown.includes(x.key);
          return row(x, i === 0, <>
            {on && <Status tone="good">Shown</Status>}
            <Button variant="outline" disabled={busy || (!on && full)} title={!on && full ? "Hide another one first" : undefined} onClick={() => show(x.key)}>{on ? "Hide" : "Show"}</Button>
            {!x.key.startsWith("mastery-") && !free.has(x.key) && <Button variant="ghost" disabled={busy} onClick={() => setTaking(x)}>Take away</Button>}</>, t.given.includes(x.key) ? "Given by you." : free.has(x.key) ? "Everyone has it." : undefined);
        })}
      </Panel>
      <Panel title="Give a tag">
        {others.length === 0 ? <Empty>They have every tag there is.</Empty> : others.map((x, i) => row(x, i === 0, <Button disabled={busy} onClick={() => act(() => api.playerTag(uuid, x.key, true))}>Give</Button>, t.taken.includes(x.key) ? "You took it away." : undefined))}
      </Panel>
      <p className="m-0 text-faint">{online ? "Applies at once, and they get a message." : "They have it when they next join."} A tag you give shows by itself while there is room for it, and stays theirs even if they have not earned it. {name} can still change which ones show with /tags. Mastery tags only come from playing.</p>
      <Confirm open={!!taking} onOpenChange={(o) => !o && setTaking(null)} title={`Take ${taking?.name} from ${name}?`} action="Take it away" destructive onConfirm={() => taking && act(() => api.playerTag(uuid, taking.key, false))}>
        {taking?.key.startsWith("special-") ? "They also lose what this tag allows." : "They won't get it back by earning it. You can give it back here."}
      </Confirm>
    </>
  );
}

/** Who has a tag, with a box to give it to someone else. */
export function Holders({ tag, name, changed }: { tag: string; name: string; changed: () => void }) {
  const [list, setList] = useState<{ uuid: string; name: string }[] | null>(null);
  const [query, setQuery] = useState("");
  const [found, setFound] = useState<PlayerRow[]>([]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [taking, setTaking] = useState<{ uuid: string; name: string } | null>(null);
  const [all, setAll] = useState(false);
  const load = useCallback(() => api.tagHolders(tag).then((r) => setList(r.players)).catch((e) => setError(say(e))), [tag]);
  useEffect(() => { load(); }, [load]);
  useEffect(() => {
    if (!query.trim()) { setFound([]); return; }
    let live = true;
    const timer = window.setTimeout(() => api.players(query.trim()).then((r) => { if (live) setFound(r.players); }).catch((e) => live && setError(say(e))), 250);
    return () => { live = false; window.clearTimeout(timer); };
  }, [query]);
  const set = async (uuid: string, have: boolean) => { setBusy(true); setError(""); try { toast.success((await api.playerTag(uuid, tag, have)).what); setQuery(""); await load(); changed(); } catch (e) { setError(say(e)); } finally { setBusy(false); } };
  const free = found.filter((p) => !list?.some((h) => h.uuid === p.uuid)).slice(0, 6);
  return (
    <Panel title={`Who has ${name}${list ? ` (${list.length})` : ""}`}>
      <div className="flex flex-col gap-3 p-4">
        {error && <Notice>{error}</Notice>}
        <label className="flex flex-col gap-1.5 text-muted-foreground" htmlFor="tag-give">Give it to
          <input id="tag-give" autoComplete="off" value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Type a player's name" className="h-9 w-full rounded-md border border-input bg-background px-3 text-foreground placeholder:text-faint sm:w-72" /></label>
        {query.trim() && <div className="flex flex-wrap gap-2">{free.map((p) => <Button key={p.uuid} variant="outline" disabled={busy} onClick={() => set(p.uuid, true)}>Give to {p.name}</Button>)}{free.length === 0 && <span className="text-faint">{found.length ? "They have it already." : "No player matches."}</span>}</div>}
        {list && list.length > 0 && <div className="flex flex-wrap gap-x-5 gap-y-1.5 border-t border-border pt-3">{(all ? list : list.slice(0, 40)).map((h) => <span key={h.uuid} className="inline-flex items-center gap-1.5"><a href={"#/players/" + h.uuid} className="text-foreground hover:underline">{h.name}</a><button type="button" disabled={busy} aria-label={`Take it from ${h.name}`} title="Take it away" onClick={() => setTaking(h)} className="size-6 cursor-pointer rounded text-faint hover:bg-accent hover:text-foreground">×</button></span>)}
          {!all && list.length > 40 && <button type="button" onClick={() => setAll(true)} className="cursor-pointer text-sidebar-primary hover:underline">Show all</button>}</div>}
        {list?.length === 0 && <span className="text-faint">Nobody yet.</span>}
      </div>
      <Confirm open={!!taking} onOpenChange={(o) => !o && setTaking(null)} title={`Take ${name} from ${taking?.name}?`} action="Take it away" destructive onConfirm={() => taking && set(taking.uuid, false)}>
        {tag.startsWith("special-") ? "They also lose what this tag allows." : "They won't get it back by earning it. You can give it back here."}
      </Confirm>
    </Panel>
  );
}
