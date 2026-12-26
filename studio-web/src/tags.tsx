// The ranks and tags as players see them: the same pictures as in the resource pack, with the names, colours and days of
// the settings files. Nothing is changed here; the links go to where each thing is set.
import { useEffect, useMemo, useState, type ReactNode } from "react";
import { Plus } from "lucide-react";
import { parse } from "yaml";
import { api, ApiError, type MadeCosmetic, type PackState, type ServerRow, type TagCounts } from "./api";
import { shipped } from "./configuration";
import { MiniMessage } from "./lib/minimessage";
import { PICTURES } from "./lib/pictures";
import { isOn, when, type Earned } from "./lib/tag-days";
import { useSharedFile } from "./lib/shared-file";
import { PublishAll } from "./game-settings";
import { PublishStatus } from "./publishing";
import { Holders } from "./player-tags";
import { draftOf, fresh, TagEditor, type Draft } from "./tag-editor";
import { Button, Empty, Notice, Panel, Status } from "./ui";


// These follow the plugin: Pictures (which rank and tag has which picture) and MasterySettings (the colours of the words).
const RANK_PICTURE: Record<string, string> = { manager: "manager", admin: "manager", staff: "staff", mod: "staff", patron: "patron", guest: "guest" };
const TAG_PICTURE: Record<string, string> = { bt: "tag_bt", "build team": "tag_bt", beta: "tag_beta", "beta tester": "tag_beta", booster: "tag_booster", event: "tag_event", "event winner": "tag_event" };
const TIERS: Record<string, string> = { bronze: "#B37654", silver: "#97A0B2", gold: "#DEAE21", diamond: "#3FC4D0" };

const RANK_ABOUT: Record<string, string> = {
  manager: "Runs the server and has full control.", staff: "Helps run the server and looks after players.",
  patron: "Supports the server with a paid rank.", guest: "Everyone else. The rank all new players start with.",
};
const TAG_ABOUT: Record<string, string> = { tag_bt: "Recognised as one of the server's builders.", tag_event: "Won an event." };
const GROUP_ABOUT: Record<string, string> = {
  Seasonal: "Only available during the season. Players keep them forever.", Rare: "Harder to get than the rest.",
};

type Rank = { id: string; name: string; words: string; icon: string; chat: string; nameColour: string; about: string; order: number; usual: boolean };
export type Tag = { key: string; name: string; group: string; picture: string; words: string; about: string; how: string; have?: number; on?: boolean; href: string; inTab: boolean };
export type Files = Record<"ranks.yml" | "cosmetics.yml" | "mastery.yml" | "minigames.yml", { data: any; shared: boolean }>;

const NAMES = ["ranks.yml", "cosmetics.yml", "mastery.yml", "minigames.yml"] as const;
const isMap = (v: unknown): v is Record<string, any> => !!v && typeof v === "object" && !Array.isArray(v);
const str = (v: unknown, or = "") => (v === undefined || v === null ? or : String(v));
const strip = (s: string) => s.replace(/<[^>]*>/g, "").replace(/[&§]#?[0-9a-fk-or]{1,6}/gi, "").trim();

/** Words in a colour of the settings files: "#RRGGBB", a colour's name or "#A to #B". */
function painted(colour: string, words: string, bold = false) {
  const stops = colour.split(/\s+to\s+/).map((s) => s.trim()).filter(Boolean);
  const inner = bold ? `<bold>${words}</bold>` : words;
  return stops.length > 1 ? `<gradient:${stops.join(":")}>${inner}</gradient>` : stops[0] && stops[0] !== "rainbow" ? `<color:${stops[0]}>${inner}</color>` : inner;
}

/** One picture of the pack, sharp at any size, or its words where there is no picture (or no pack). */
export function Look({ picture, words, name, pack, size = 27 }: { picture: string; words: string; name: string; pack: boolean; size?: number }) {
  const src = pack ? PICTURES[picture] : undefined;
  if (src) return <img src={src} alt={name} title={name} style={{ height: size, imageRendering: "pixelated" }} className="inline-block w-auto max-w-none shrink-0 align-[-4px]" />;
  return words ? <span className="whitespace-nowrap text-[15px]"><MiniMessage text={words} /></span> : <span className="text-faint">Nothing</span>;
}

function readRanks(files: Files, servers: ServerRow[] | null): Rank[] {
  const { data, shared } = files["ranks.yml"];
  const reported = servers?.map((s) => s.status?.data).find((d) => d?.["ranks.list"]);
  const all = isMap(data?.ranks) ? data.ranks : {};
  const usual = str(shared ? data?.["default-rank"] : reported?.["ranks.default"] ?? data?.["default-rank"]);
  // Not shared: the servers still say which ranks there are, with their names and colours.
  const list: [string, Record<string, any>][] = !shared && reported
    ? reported["ranks.list"].split(";").map((row, i) => {
      const [id, name, colour] = row.split("|");
      return [id, { weight: -i, "display-name": name, prefix: name.toUpperCase(), "prefix-bold": true, "prefix-color": colour, "name-color": colour, "show-prefix": id !== usual }];
    })
    : Object.entries(all).map(([id, r]) => [id, isMap(r) ? r : {}]);
  return list.map(([id, r]) => {
    const name = strip(str(r["display-name"], id)), own = str(r.picture).trim().toLowerCase();
    const pic = own === "none" ? "" : own || RANK_PICTURE[name.toLowerCase()] || RANK_PICTURE[id.toLowerCase()] || "";
    const shows = r["show-prefix"] !== false;
    // As in the plugin: a hidden prefix hides the picture too, but Guest always shows its own.
    const seen = shows || pic === "guest" ? pic : "";
    return {
      id, name, usual: id === usual, order: Number(r.weight) || 0, nameColour: str(r["name-color"]),
      words: shows && r.prefix ? painted(str(r["prefix-color"]), str(r.prefix), !!r["prefix-bold"]) : "",
      chat: seen && "rank_" + seen, icon: seen && "rank_icon_" + seen, about: RANK_ABOUT[pic] ?? "",
    };
  }).sort((a, b) => b.order - a.order);
}

export function readTags(files: Files, made: MadeCosmetic[], counts: TagCounts | null): Tag[] {
  const out: Tag[] = [];
  const staff = files["ranks.yml"].data?.tags;
  if (isMap(staff)) for (const [id, t] of Object.entries(staff)) {
    if (!isMap(t)) continue;
    const name = strip(str(t.name, id)), own = str(t.picture).trim().toLowerCase();
    const pic = own === "none" ? "" : own ? "tag_" + own.replace(/^tag_/, "") : TAG_PICTURE[id.toLowerCase()] ?? TAG_PICTURE[name.toLowerCase()] ?? "";
    out.push({ key: "special-" + id, name, group: pic === "tag_event" ? "Rare" : "Special", picture: PICTURES[own] ? own : pic, words: str(t.display, name), inTab: true,
      about: TAG_ABOUT[pic] ?? "", how: "Given by staff: tap it to give it to someone", have: counts ? counts.staff[id] ?? 0 : undefined, href: "#/configuration/ranks.yml" });
  }
  const settings = files["cosmetics.yml"].data?.tags, zone = str(settings?.timezone, "Australia/Brisbane");
  if (isMap(settings?.earned)) for (const [id, t] of Object.entries(settings.earned)) {
    if (!isMap(t)) continue;
    const name = str(t.name, id), e = t as Earned;
    out.push({ key: "event-" + id, name, group: str(t.group) || "Other", picture: "tag_" + id.replace(/-/g, "_"), words: painted(str(t.colour, "#FFFFFF"), str(t.text, name)), inTab: false,
      about: str(t.about), how: when(e), on: isOn(e, zone), have: counts ? counts.earned["event-" + id] ?? 0 : undefined, href: "#/configuration/cosmetics.yml" });
  }
  for (const m of made) if (m.data.kind === "tag" && m.live) {
    const c = m.data.colours ?? [];
    out.push({ key: "made-" + m.id, name: m.data.name, group: "Made in the Studio", picture: "", words: painted(c.join(" to ") || "#FFFFFF", str(m.data.text, m.data.name), m.data.bold), inTab: false,
      about: m.data.about.join(" "), how: m.data.get === "buy" ? `Bought for ${m.data.price} coins` : m.data.get === "free" ? "Free for everyone" : "Given as a gift", have: m.have, href: "#/cosmetics" });
  }
  return out;
}

type Mastery = { rows: { id: string; name: string; short: string }[]; colours: { tier: string; level: number; points: number }[]; text: string; play: number; win: number };
export function readMastery(files: Files): Mastery {
  const m = files["mastery.yml"].data ?? {}, games = files["minigames.yml"].data?.games;
  const levels = [...new Set((Array.isArray(m.levels) ? m.levels : []).map(Number).filter((n: number) => n > 0))].sort((a, b) => (a as number) - (b as number)) as number[];
  const tiers: string[] = (Array.isArray(m.tag?.tiers) ? m.tag.tiers : ["none", ...Object.keys(TIERS)]).map((t: unknown) => String(t).toLowerCase());
  const colours: Mastery["colours"] = [];
  // The last level has the last colour (MasterySettings.tier).
  levels.forEach((points, i) => {
    const tier = tiers[tiers.length - levels.length + i];
    if (tier && TIERS[tier] && !colours.some((c) => c.tier === tier)) colours.push({ tier, level: i + 1, points });
  });
  const rows = isMap(games) ? Object.entries(games).map(([id, g]) => { const name = strip(str(g?.name, id)); return { id, name, short: str(m.tag?.names?.[id], name) }; }) : [];
  return { rows, colours, text: str(m.tag?.text, "<tier> <game>"), play: Number(m.points?.play) || 0, win: Number(m.points?.win) || 0 };
}
const capital = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);
export const masteryWords = (m: Mastery, short: string, tier: string) => painted(TIERS[tier], m.text.replace("<tier>", capital(tier)).replace("<game>", short));

/** The settings the tags come from: what the servers share, or what the plugin comes with. */
export async function tagFiles(): Promise<Files> {
  const all = await Promise.all(NAMES.map(async (path) => {
    try {
      const f = await api.file(path);
      const data = parse(f.content);
      if (isMap(data)) return { data, shared: true };
    } catch (e) {
      // Not shared (404) or a mistake in the file: the settings the plugin comes with.
      if (e instanceof ApiError && e.status !== 404) throw e;
    }
    return { data: parse(await shipped(path)), shared: false };
  }));
  return Object.fromEntries(NAMES.map((n, i) => [n, all[i]])) as Files;
}

export function TagsPage({ servers }: { servers: ServerRow[] | null }) {
  const [loaded, setFiles] = useState<Files | null>(null);
  const [counts, setCounts] = useState<TagCounts | null>(null);
  const [made, setMade] = useState<MadeCosmetic[]>([]);
  const [packs, setPacks] = useState<PackState | null>(null);
  const [error, setError] = useState("");
  const [pack, setPack] = useState(true);
  const cosmetics = useSharedFile("cosmetics.yml"), ranksFile = useSharedFile("ranks.yml");
  const [editing, setEditing] = useState<Draft | null>(null);

  useEffect(() => {
    tagFiles().then(setFiles)
      .catch((e) => setError(e instanceof ApiError ? e.message : "Could not load the settings."));
    api.tags().then(setCounts).catch(() => {});
    api.cosmetics().then((c) => setMade(c.list)).catch(() => {});
    api.pack().then(setPacks).catch(() => {});
  }, []);

  // What is being changed here (or on another page) and not published yet shows already.
  const files = useMemo<Files | null>(() => {
    if (!loaded) return null;
    const mine = (f: typeof cosmetics, name: "cosmetics.yml" | "ranks.yml") => { if (!f.file) return loaded[name]; try { const data = parse(f.text); return isMap(data) ? { data, shared: true } : loaded[name]; } catch { return loaded[name]; } };
    return { ...loaded, "cosmetics.yml": mine(cosmetics, "cosmetics.yml"), "ranks.yml": mine(ranksFile, "ranks.yml") };
  }, [loaded, cosmetics.file, cosmetics.text, ranksFile.file, ranksFile.text]);
  const edit = (d: Draft | null) => { setEditing(d); if (d) window.scrollTo({ top: 0, behavior: "smooth" }); };
  const ranks = useMemo(() => (files ? readRanks(files, servers) : []), [files, servers]);
  const tags = useMemo(() => (files ? readTags(files, made, counts) : []), [files, made, counts]);
  const mastery = useMemo(() => (files ? readMastery(files) : null), [files]);
  const title = <h1 className="m-0 min-w-40 flex-1 text-xl font-semibold">Ranks and tags</h1>;
  if (!files || !mastery) return <>{title}{error ? <Notice>{error}</Notice> : <p className="text-muted-foreground">Loading…</p>}</>;

  const groups = [...new Set(["Special", "Seasonal", "Rare", ...tags.map((t) => t.group)])].filter((g) => tags.some((t) => t.group === g));
  const ranked = counts ? Object.entries(counts.ranks).filter(([id]) => ranks.some((r) => r.id === id && !r.usual)).reduce((n, [, v]) => n + v, 0) : 0;
  const usual = NAMES.filter((n) => !files[n].shared);
  const versions = (servers ?? []).map((s) => [s.server, s.status?.data?.["server.version"]]).filter(([, v]) => v).map(([s, v]) => `${v} (${s})`).join(" and ");

  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        {title}
        <div role="group" aria-label="Show it" className="flex rounded-md border border-input p-0.5">
          {([[true, "With the pack"], [false, "Without it"]] as const).map(([v, label]) => (
            <button key={label} onClick={() => setPack(v)} aria-pressed={pack === v} className={`h-8 rounded px-3 ${pack === v ? "bg-accent text-white" : "text-muted-foreground hover:text-foreground"}`}>{label}</button>
          ))}
        </div>
        <Button variant="outline" className="h-9" onClick={() => edit(fresh())}><Plus size={15} />New tag</Button>
        {(cosmetics.dirty || ranksFile.dirty || cosmetics.busy || ranksFile.busy) && <PublishAll fs={[cosmetics, ranksFile]} />}
      </div>
      {[cosmetics, ranksFile].map((f, i) => f.file && f.error && <Notice key={i}>{f.error}</Notice>)}
      {editing && <TagEditor key={editing.id + editing.isNew} start={editing} cosmetics={cosmetics} ranks={ranksFile} close={() => setEditing(null)} taken={[...Object.keys(files["cosmetics.yml"].data?.tags?.earned ?? {}), ...Object.keys(files["ranks.yml"].data?.tags ?? {})]} />}
      {editing && !editing.isNew && <Holders key={"who-" + editing.id} tag={(editing.how === "staff" ? "special-" : "event-") + editing.id} name={editing.name} changed={() => api.tags().then(setCounts).catch(() => {})} />}
      {[cosmetics, ranksFile].map((f, i) => f.result && !f.dirty && <PublishStatus key={i} dirty={false} result={f.result} />)}
      {packs && !packs.on && <Notice tone="warn">The resource pack is not switched on in the Studio, so players see the words. <a href="#/resource-pack" className="underline">Resource pack</a></Notice>}
      {usual.length > 0 && <Notice tone="warn">{usual.join(", ")} {usual.length > 1 ? "have" : "has"} not come from your servers, so this shows the plugin's usual settings{usual.includes("ranks.yml") ? " (rank names and colours come from your servers when they are on)" : ""}. {
        usual.length === NAMES.length ? <a href="#/configuration" className="underline">Switch on shared settings</a>
          : <>The others are shared, so {usual.length > 1 ? "these are" : "this one is"} most likely missing on your servers: a file only comes with the version that added it{usual.includes("mastery.yml") ? " (mastery.yml with 3.86.0)" : ""}.{versions && ` Your servers run ${versions}.`} Update the plugin and it is shared by itself.</>}</Notice>}

      <Section title="Ranks" about="Every player has exactly one. Chat shows the word, the tab list shows only the icon. The username is always the rank colour.">
        <Panel>
          <div className="hidden gap-4 px-4 pt-3 text-faint md:grid md:grid-cols-[190px_100px_1fr_90px]"><span>In chat</span><span>In tab</span><span>Who it is for</span><span className="text-right">Players</span></div>
          {ranks.map((r, i) => (
            <div key={r.id} data-rank={r.id} className={`grid grid-cols-[1fr_auto] items-center gap-x-4 gap-y-2.5 px-4 py-3.5 md:grid-cols-[190px_100px_1fr_90px] ${i ? "border-t border-border" : ""}`}>
              <div className="flex items-center gap-4 md:contents">
                <div><Look picture={r.chat} words={r.words} name={r.name} pack={pack} /></div>
                <div>{pack ? <Look picture={r.icon} words={r.words} name={r.name + " in the tab list"} pack /> : <Look picture="" words={r.words} name={r.name} pack={false} />}</div>
              </div>
              <div className="col-span-2 row-start-2 min-w-0 md:col-span-1 md:row-start-auto">
                <a href={"#/ranks/" + r.id} className="font-semibold text-foreground hover:underline">{r.name}</a>
                <div className="text-muted-foreground">{r.about}</div>
                {r.nameColour && <div className="text-faint">Name colour <span className="font-medium"><MiniMessage text={painted(r.nameColour, r.nameColour)} /></span></div>}
              </div>
              <div className="col-start-2 row-start-1 text-right text-muted-foreground md:col-start-auto md:row-start-auto">{counts ? <>{(r.usual ? Math.max(0, counts.players - ranked) : counts.ranks[r.id] ?? 0).toLocaleString()}<span className="md:hidden"> with it</span></> : "–"}</div>
            </div>
          ))}
          {ranks.length === 0 && <Empty>No ranks in ranks.yml.</Empty>}
        </Panel>
      </Section>

      {groups.map((g) => (
        <Section key={g} title={/^(Special|Seasonal|Rare)$/.test(g) ? g + " tags" : g} about={GROUP_ABOUT[g]}>
          <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
            {tags.filter((t) => t.group === g).map((t) => (
              <a key={t.key} data-tag={t.key} href={t.href} title="Change it" onClick={(e) => { const d = draftOf(t.key, files["cosmetics.yml"].data, files["ranks.yml"].data); if (d) { e.preventDefault(); edit(d); } }} className="flex min-w-0 flex-col gap-2 rounded-lg border border-border bg-card p-4 text-foreground no-underline transition-colors hover:border-ring/60">
                <div className="flex min-h-[27px] items-center gap-3"><Look picture={t.picture} words={t.words} name={t.name} pack={pack} /><span className="min-w-0 flex-1 font-semibold">{pack && PICTURES[t.picture] ? t.name : ""}</span>
                  {t.have !== undefined && <span className="text-muted-foreground">{t.have.toLocaleString()} {t.have === 1 ? "player" : "players"}</span>}</div>
                {t.about && <div className="text-muted-foreground">{t.about}</div>}
                <div className="mt-auto break-words text-faint">{t.how}</div>
                {t.on && <Status tone="good">Can be earned now</Status>}
              </a>
            ))}
          </div>
        </Section>
      ))}

      <Section title="Mastery tags" about="One for each game. They change as the player levels up in it.">
        <div className="flex flex-wrap gap-x-6 gap-y-1 text-muted-foreground">
          {mastery.colours.map((c) => <span key={c.tier}><span style={{ color: TIERS[c.tier] }} className="font-semibold">{capital(c.tier)}</span> from level {c.level}, {c.points} points</span>)}
          <a href="#/configuration/mastery.yml" className="text-faint underline">{mastery.play} for playing, {mastery.win} more for winning</a>
        </div>
        <div className={`grid gap-3 ${pack ? "sm:grid-cols-2 xl:grid-cols-3" : "lg:grid-cols-2"}`}>
          {mastery.rows.map((g) => (
            <div key={g.id} data-game={g.id} className="flex min-w-0 flex-wrap items-center gap-x-4 gap-y-2 rounded-lg border border-border bg-card px-4 py-3">
              <span className="min-w-0 flex-1 basis-28">{g.name}{!!counts?.earned["mastery-" + g.id] && <span className="block text-faint">{counts.earned["mastery-" + g.id].toLocaleString()} {counts.earned["mastery-" + g.id] === 1 ? "player" : "players"}</span>}</span>
              <span className="flex flex-wrap items-center gap-x-2.5 gap-y-1">{mastery.colours.map((c) => <Look key={c.tier} picture={`mastery_${g.id}_${c.tier}`} words={masteryWords(mastery, g.short, c.tier)} name={`${capital(c.tier)} ${g.short}`} pack={pack} />)}</span>
            </div>
          ))}
        </div>
      </Section>

      <Together ranks={ranks} tags={tags} mastery={mastery} pack={pack} most={Math.min(5, Math.max(1, Number(files["cosmetics.yml"].data?.tags?.["most-at-once"]) || 2))} />
    </>
  );
}

function Section({ title, about, children }: { title: string; about?: string; children: ReactNode }) {
  return (
    <section className="flex min-w-0 flex-col gap-3">
      <div><h2 className="m-0 text-base font-semibold">{title}</h2>{about && <p className="m-0 mt-0.5 text-muted-foreground">{about}</p>}</div>
      {children}
    </section>
  );
}

// ---- How it looks together --------------------------------------------------------------------

type Worn = { key: string; name: string; picture: string; words: string; inTab: boolean; place: number };
type Line = { player: string; rank: Rank; worn: Worn[]; says: string };

function Together({ ranks, tags, mastery, pack, most }: { ranks: Rank[]; tags: Tag[]; mastery: Mastery; pack: boolean; most: number }) {
  // Tags stand in this order in front of the rank (Tags.place in the plugin).
  const all: Worn[] = [
    ...tags.map((t) => ({ ...t, place: t.key.startsWith("event-") ? 1 : t.key.startsWith("made-") ? 2 : 3 })),
    ...mastery.rows.flatMap((g) => mastery.colours.map((c) => ({ key: `mastery-${g.id}-${c.tier}`, name: `${capital(c.tier)} ${g.short}`, picture: `mastery_${g.id}_${c.tier}`, words: masteryWords(mastery, g.short, c.tier), inTab: false, place: 0 }))),
  ];
  const [rankId, setRankId] = useState("");
  const [picks, setPicks] = useState<string[]>(["mastery-sumo-gold", "event-og"]);
  if (ranks.length === 0) return null;
  const rank = ranks.find((r) => r.id === rankId) ?? ranks[Math.min(2, ranks.length - 1)];
  const wear = (...keys: string[]) => keys.map((k) => all.find((t) => t.key === k)).filter((t): t is Worn => !!t).slice(0, most).sort((a, b) => a.place - b.place);
  const at = (i: number) => ranks[Math.min(i, ranks.length - 1)];
  const lines: Line[] = [
    { player: "YourPlayer", rank, worn: wear(...picks.slice(0, most).filter(Boolean)), says: "this is how it looks" },
    { player: "PhuWasHere", rank: at(0), worn: wear("special-bt", "event-champion"), says: "welcome to Nano Games" },
    { player: "BlockyBec", rank: at(1), worn: wear("mastery-hunters-diamond", "event-streak"), says: "who's up for Hunters?" },
    { player: "PixelPete", rank: at(2), worn: wear("event-booster", "event-christmas"), says: "gg everyone" },
    { player: "NewKid27", rank: at(ranks.length - 1), worn: wear("event-beta"), says: "how do I join a party?" },
  ];
  const select = "h-9 w-full min-w-0 rounded-md border border-input bg-background px-2 text-foreground";
  return (
    <Section title="How it looks together" about={`A rank and up to ${most} ${most === 1 ? "tag" : "tags"}. Try some on the first line.`}>
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
        <label className="flex flex-col gap-1.5 text-muted-foreground">Rank
          <select id="try-rank" value={rank.id} onChange={(e) => setRankId(e.target.value)} className={select}>{ranks.map((r) => <option key={r.id} value={r.id}>{r.name}</option>)}</select></label>
        {Array.from({ length: most }, (_, i) => (
          <label key={i} className="flex flex-col gap-1.5 text-muted-foreground">Tag {most > 1 ? i + 1 : ""}
            <select id={"try-tag-" + (i + 1)} value={picks[i] ?? ""} onChange={(e) => setPicks((old) => Array.from({ length: most }, (_, k) => (k === i ? e.target.value : old[k] ?? "")))} className={select}>
              <option value="">None</option>
              {all.map((t) => <option key={t.key} value={t.key} disabled={picks.some((p, k) => k !== i && p === t.key)}>{t.name}</option>)}
            </select></label>
        ))}
      </div>
      <div className="grid items-start gap-3 lg:grid-cols-[1fr_300px]">
        <Panel title="Chat">
          <div data-look="chat" className="flex flex-col gap-2.5 rounded-b-lg bg-[#0b0d12] px-4 py-3.5 text-[15px] text-white">
            {lines.map((l) => (
              <div key={l.player} className="leading-7 [&>img]:mr-1.5 [&>span]:mr-1.5">
                {l.worn.map((t) => <Look key={t.key} picture={t.picture} words={t.words} name={t.name} pack={pack} size={18} />)}
                {(l.rank.words || (pack && l.rank.chat)) && <Look picture={l.rank.chat} words={l.rank.words} name={l.rank.name} pack={pack} size={18} />}
                <span><MiniMessage text={painted(l.rank.nameColour, l.player)} /><span className="text-[#AAAAAA]">:</span> <span className="text-[#E8E8E8]">{l.says}</span></span>
              </div>
            ))}
          </div>
        </Panel>
        <Panel title="Tab list">
          <div data-look="tab" className="flex flex-col gap-1 rounded-b-lg bg-[#0b0d12] p-2.5 text-[15px]">
            {[...lines].sort((a, b) => b.rank.order - a.rank.order).map((l) => (
              <div key={l.player} className="flex min-h-[26px] flex-wrap items-center gap-x-1.5 rounded-sm bg-white/[0.07] px-2 py-1">
                {/* Without the pack the tab list has only the tags staff gave: it would be full of words. */}
                {l.worn.filter((t) => t.inTab || (pack && PICTURES[t.picture])).map((t) => <Look key={t.key} picture={t.picture} words={t.words} name={t.name} pack={pack} size={18} />)}
                {(l.rank.words || (pack && l.rank.icon)) && <Look picture={l.rank.icon} words={l.rank.words} name={l.rank.name} pack={pack} size={18} />}
                <MiniMessage text={painted(l.rank.nameColour, l.player)} />
              </div>
            ))}
          </div>
        </Panel>
      </div>
      <p className="m-0 text-faint">The players are made up, and Minecraft's own letters look different. Level tags and the verified mark are left out.</p>
    </Section>
  );
}
