import { Dices, Pause, Play, Plus, X } from "lucide-react";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { Switch } from "@/components/ui/switch";
import { api, ApiError, type CosmeticKind, type CosmeticsState, type MadeCosmetic, type MadeData } from "./api";
import { Item } from "./item";
import { useMinecraft } from "./lib/minecraft";
import { MiniMessage } from "./lib/minimessage";
import { LOOKS, MOTIONS, Scene, type Layer } from "./lib/particles";
import { Button, Empty, Field, Notice, Panel, Status } from "./ui";

const say = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong.");
const SELECT = "h-9 w-full min-w-0 rounded-md border border-input bg-background px-2 text-foreground";
const KINDS: [CosmeticKind, string, string][] = [
  ["trail", "Trail", "Particles behind a walking player"], ["arrow", "Arrow trail", "Particles behind arrows"], ["win", "Win effect", "When they win a game"],
  ["kill", "Kill effect", "Where they knock someone out"], ["tag", "Tag", "A short text with their name"],
];
const NAME = Object.fromEntries(KINDS.map(([k, n]) => [k, n])) as Record<CosmeticKind, string>;
const SOUNDS: [string, string][] = [["", "No sound"], ["sparkle", "Sparkle"], ["chime", "Chime"], ["level", "Level up"], ["pop", "Pop"], ["boom", "Boom"], ["totem", "Totem"], ["souls", "Souls"], ["bell", "Bell"], ["roar", "Dragon roar"], ["teleport", "Teleport"]];
const ICONS = ["NETHER_STAR", "BLAZE_POWDER", "GOLD_INGOT", "GOLD_BLOCK", "DIAMOND", "EMERALD", "AMETHYST_SHARD", "REDSTONE", "GLOWSTONE_DUST", "ENDER_PEARL", "ENDER_EYE", "DRAGON_BREATH", "FIREWORK_ROCKET", "FIRE_CHARGE", "SOUL_TORCH", "SNOWBALL", "ICE", "PRISMARINE_CRYSTALS", "HEART_OF_THE_SEA", "WATER_BUCKET", "LAVA_BUCKET", "CHERRY_SAPLING", "POPPY", "SUNFLOWER", "PUMPKIN", "JACK_O_LANTERN", "SKELETON_SKULL", "BONE", "SCULK", "ECHO_SHARD", "NOTE_BLOCK", "MUSIC_DISC_CAT", "CAKE", "COOKIE", "GOLDEN_APPLE", "TOTEM_OF_UNDYING", "NAME_TAG", "ARROW", "SPECTRAL_ARROW", "TRIDENT", "FEATHER", "SLIME_BALL", "PINK_DYE", "PURPLE_DYE", "LIGHT_BLUE_DYE", "LIME_DYE", "ORANGE_DYE", "WHITE_DYE"];
const title = (id: string) => id.charAt(0) + id.slice(1).toLowerCase().replaceAll("_", " ");
const PALETTES: [string, string[]][] = [
  ["Nano gold", ["#FFAA00", "#FFE14D", "#FFF6C9"]], ["Rainbow", ["#FF3B3B", "#FF9A1F", "#FFE14D", "#3EE35A", "#3B9DFF", "#7D3BE0"]], ["Sunset", ["#FF5E5B", "#FF9A62", "#FFD56B"]],
  ["Ocean", ["#1B4DFF", "#27B7F5", "#A6F0FF"]], ["Toxic", ["#5DFF3B", "#B6FF1F", "#1E8A2E"]], ["Candy", ["#FF6FB5", "#FFB3DA", "#9AE5FF"]], ["Royal", ["#5B1FA6", "#A24BE0", "#FFD43B"]], ["Halloween", ["#FF7A1F", "#6E2BA8", "#2B2B2B"]],
];
const layer = (particle: string, motion: string, amount = 2, colours = PALETTES[0]![1], size = 1.1): Layer => ({ particle, motion, amount, size, colours: particle === "DUST" ? colours : [] });
const START: Record<Exclude<CosmeticKind, "tag">, Layer[]> = {
  trail: [layer("DUST", "ORBIT", 1), layer("END_ROD", "DRIFT", 1)], arrow: [layer("DUST", "SPIRAL", 2), layer("CRIT", "LINE", 1)],
  win: [layer("DUST", "SPIRAL", 3), layer("FIREWORK", "FOUNTAIN", 2)], kill: [layer("SOUL_FIRE_FLAME", "SPIRAL", 2), layer("SCULK_SOUL", "FOUNTAIN", 1)],
};
type Draft = { id: number; live: boolean; have: number; wear: number; data: MadeData };

function fresh(kind: CosmeticKind): Draft {
  const data: MadeData = { kind, name: "", icon: kind === "tag" ? "NAME_TAG" : "NETHER_STAR", get: "buy", price: 1500, about: [] };
  return { id: 0, live: false, have: 0, wear: 0, data: kind === "tag" ? { ...data, text: "Champion", where: "both", bold: true, colours: ["#FFAA00", "#FFE14D"] } : { ...data, layers: START[kind], sound: kind === "win" ? "sparkle" : "" } };
}

const any = <T,>(list: T[]) => list[Math.floor(Math.random() * list.length)]!;
function surprise(kind: Exclude<CosmeticKind, "tag">): Layer[] {
  const palette = any(PALETTES)[1], motions = [...MOTIONS[kind]].sort(() => Math.random() - 0.5);
  return Array.from({ length: any([1, 2, 2, 3]) }, (_, i) => layer(i === 0 && Math.random() < 0.6 ? "DUST" : any(Object.keys(LOOKS)), motions[i]![0], any([1, 1, 2, 3]), palette, any([0.8, 1.1, 1.5])));
}

const tagText = (d: MadeData) => { const c = d.colours ?? ["#FFFFFF"], t = d.text || "Tag"; return (c.length > 1 ? `<gradient:${c.join(":")}>` : `<${c[0]}>`) + (d.bold ? "<bold>" : "") + t; };

/** The moving picture. It is drawn on its own clock, so typing in the form never makes it stutter. */
function Preview({ data }: { data: MadeData }) {
  const canvas = useRef<HTMLCanvasElement>(null), scene = useRef<Scene>(null), label = useRef<HTMLDivElement>(null);
  const [playing, setPlaying] = useState(() => !window.matchMedia("(prefers-reduced-motion: reduce)").matches);
  useMinecraft();
  scene.current ??= new Scene(data.kind, data.layers ?? []);
  useEffect(() => scene.current!.set(data.kind, data.layers ?? []), [data.kind, data.layers]);
  useEffect(() => {
    const el = canvas.current!, g = el.getContext("2d")!, s = scene.current!;
    let last = 0, behind = 0, frame = 0;
    const paint = (part: number) => {
      const dpr = Math.min(2, window.devicePixelRatio || 1), w = el.clientWidth, h = el.clientHeight;
      if (el.width !== Math.round(w * dpr) || el.height !== Math.round(h * dpr)) { el.width = Math.round(w * dpr); el.height = Math.round(h * dpr); }
      g.setTransform(dpr, 0, 0, dpr, 0, 0);
      const top = s.draw(g, w, h, part);
      if (label.current) label.current.style.transform = `translate(-50%, -100%) translate(${top[0]}px, ${top[1]}px)`;
    };
    // A picture that stands still shows it halfway, not an empty floor.
    if (!playing) { if (!last) for (let i = 0; i < 26; i++) s.step(); paint(0); const o = new ResizeObserver(() => paint(0)); o.observe(el); return () => o.disconnect(); }
    const loop = (now: number) => {
      behind = Math.min(200, behind + (last ? now - last : 0));
      last = now;
      while (behind >= 50) { s.step(); behind -= 50; }
      paint(behind / 50);
      frame = requestAnimationFrame(loop);
    };
    frame = requestAnimationFrame(loop);
    return () => cancelAnimationFrame(frame);
  }, [playing, data]);
  const from = useRef<number | null>(null);
  return (
    <div className="relative overflow-hidden rounded-t-lg">
      <canvas ref={canvas} role="img" aria-label={`Preview of this ${NAME[data.kind].toLowerCase()}`} className="block h-52 w-full cursor-grab touch-pan-y active:cursor-grabbing sm:h-80 xl:h-96"
        onPointerDown={(e) => { from.current = e.clientX; e.currentTarget.setPointerCapture(e.pointerId); }} onPointerUp={() => { from.current = null; }} onPointerCancel={() => { from.current = null; }}
        onPointerMove={(e) => { if (from.current !== null) { scene.current!.turn -= (e.clientX - from.current) / 120; from.current = e.clientX; if (!playing) setPlaying(true); } }} />
      {data.kind === "tag" && data.where !== "chat" && <div ref={label} className="pointer-events-none absolute top-0 left-0 bg-black/40 px-1.5 py-0.5 text-center text-[15px] leading-tight whitespace-nowrap"><MiniMessage text={tagText(data)} /><span className="block text-white">PlayerName</span></div>}
      <div className="absolute right-3 bottom-3"><Button type="button" variant="outline" aria-label={playing ? "Pause the preview" : "Play the preview"} onClick={() => setPlaying(!playing)}>{playing ? <Pause size={16} /> : <Play size={16} />}</Button></div>
    </div>
  );
}

function Colours({ value, change, most = 6 }: { value: string[]; change: (c: string[]) => void; most?: number }) {
  return (
    <div className="flex flex-col gap-2">
      <div className="flex flex-wrap items-center gap-2">
        {value.map((c, i) => (
          <span key={i} className="relative">
            <input type="color" aria-label={`Colour ${i + 1}`} value={c} onChange={(e) => change(value.map((x, k) => (k === i ? e.target.value.toUpperCase() : x)))} className="block h-9 w-11 cursor-pointer rounded-md border border-input bg-background p-1" />
            {value.length > 1 && <button type="button" aria-label={`Remove colour ${i + 1}`} onClick={() => change(value.filter((_, k) => k !== i))} className="absolute -top-2 -right-2 grid size-5 cursor-pointer place-items-center rounded-full border border-input bg-popover text-muted-foreground hover:text-foreground"><X size={12} /></button>}
          </span>
        ))}
        {value.length < most && <Button type="button" variant="outline" aria-label="Add a colour" className="h-9" onClick={() => change([...value, value[value.length - 1] ?? "#FFFFFF"])}><Plus size={16} /></Button>}
      </div>
      <div className="flex flex-wrap gap-1.5">
        {PALETTES.map(([name, colours]) => <button key={name} type="button" title={name} aria-label={`Use the ${name} colours`} onClick={() => change(colours.slice(0, most))} className="h-6 w-10 cursor-pointer rounded border border-input hover:border-ring" style={{ background: `linear-gradient(90deg, ${colours.join(", ")})` }} />)}
      </div>
    </div>
  );
}

function LayerForm({ kind, value, at, change, remove }: { kind: CosmeticKind; value: Layer; at: number; change: (l: Layer) => void; remove?: () => void }) {
  const id = (x: string) => `c-${at}-${x}`, dust = value.particle === "DUST";
  return (
    <fieldset className="m-0 flex min-w-0 flex-col gap-3 rounded-md border border-border p-3">
      <legend className="sr-only">Layer {at + 1}</legend>
      <div className="flex items-center"><span className="flex-1 font-semibold">Layer {at + 1}</span>{remove && <Button type="button" variant="ghost" onClick={remove}>Remove</Button>}</div>
      <div className="grid gap-3 sm:grid-cols-2">
        <div className="flex min-w-0 flex-col gap-1.5"><label htmlFor={id("p")} className="text-muted-foreground">Particle</label>
          <select id={id("p")} value={value.particle} onChange={(e) => change({ ...value, particle: e.target.value, colours: e.target.value === "DUST" ? (value.colours.length ? value.colours : PALETTES[0]![1]) : [] })} className={SELECT}>{Object.entries(LOOKS).map(([k, l]) => <option key={k} value={k}>{l.label}</option>)}</select></div>
        <div className="flex min-w-0 flex-col gap-1.5"><label htmlFor={id("m")} className="text-muted-foreground">Movement</label>
          <select id={id("m")} value={value.motion} onChange={(e) => change({ ...value, motion: e.target.value })} className={SELECT}>{MOTIONS[kind].map(([k, l]) => <option key={k} value={k}>{l}</option>)}</select></div>
        {!["ORBIT", "HALO"].includes(value.motion) && <div className="flex flex-col gap-1.5"><label htmlFor={id("a")} className="text-muted-foreground">How many: {value.amount}</label><input id={id("a")} type="range" min={1} max={5} value={value.amount} onChange={(e) => change({ ...value, amount: Number(e.target.value) })} className="h-9 w-full accent-[var(--primary)]" /></div>}
        {dust && <div className="flex flex-col gap-1.5"><label htmlFor={id("s")} className="text-muted-foreground">How big: {value.size}</label><input id={id("s")} type="range" min={3} max={30} value={Math.round(value.size * 10)} onChange={(e) => change({ ...value, size: Number(e.target.value) / 10 })} className="h-9 w-full accent-[var(--primary)]" /></div>}
      </div>
      {dust && <Colours value={value.colours} change={(colours) => change({ ...value, colours })} />}
    </fieldset>
  );
}

const SERVER = { ready: ["good", "Up to date"], waiting: ["warn", "Getting it"], off: ["idle", "Cosmetics are off there"], old: ["idle", "Needs plugin 3.81.0"] } as const;

export function CosmeticsPage() {
  const [state, setState] = useState<CosmeticsState | null>(null);
  const [draft, setDraft] = useState<Draft>(() => fresh("trail"));
  const [saved, setSaved] = useState("");
  const [leave, setLeave] = useState<Draft | null>(null);
  const [removing, setRemoving] = useState<MadeCosmetic | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const load = useCallback(() => api.cosmetics().then((r) => { setState(r); return r; }), []);
  useEffect(() => { load().catch((e) => setError(say(e))); const t = window.setInterval(() => load().catch(() => {}), 5000); return () => window.clearInterval(t); }, [load]);
  const d = draft.data, set = (part: Partial<MadeData>) => setDraft((x) => ({ ...x, data: { ...x.data, ...part } }));
  const layers = d.layers ?? [];
  const changed = JSON.stringify(d) !== saved && (draft.id > 0 || d.name.trim() !== "" || JSON.stringify(d) !== JSON.stringify(fresh(d.kind).data));
  const show = (x: Draft) => { setDraft(x); setSaved(x.id ? JSON.stringify(x.data) : ""); setError(""); };
  const open = (x: Draft) => (changed ? setLeave(x) : show(x));
  const asDraft = (m: MadeCosmetic): Draft => ({ ...m, data: { ...m.data, about: m.data.about ?? [] } });
  // Only what a server says it has is called in the game.
  const there = !!state?.servers.some((s) => s.state === "ready");
  const where = (live: boolean) => <Status tone={!live ? "idle" : there ? "good" : "warn"}>{!live ? "Not in the game" : there ? "In the game" : "Waiting for a server"}</Status>;
  const save = async (live: boolean) => {
    setBusy(true);
    setError("");
    try {
      await api.cosmeticSave(draft.id, live, { ...d, about: d.about.map((l) => l.trim()).filter(Boolean) });
      toast.success(live ? "Saved. The servers are getting it." : draft.live ? `${d.name} is out of the game` : "Saved");
      const r = await load(), it = draft.id ? r.list.find((m) => m.id === draft.id) : r.list[0];
      if (it) show(asDraft(it));
    } catch (e) { setError(say(e)); } finally { setBusy(false); }
  };
  const groups = useMemo(() => KINDS.map(([k, , ]) => [k, state?.list.filter((m) => m.data.kind === k) ?? []] as const).filter(([, l]) => l.length), [state]);
  return (
    <div className="grid items-start gap-5 xl:grid-cols-[minmax(0,1fr)_20rem]">
      <div className="flex min-w-0 flex-col gap-5">
        {/* It stays in view while the form under it is used, on a phone too. */}
        <div className="sticky top-0 z-10"><Panel>
          <Preview data={d} />
          <div className="flex flex-wrap items-center gap-x-4 gap-y-2 border-t border-border px-4 py-3">
            <span className="min-w-0 flex-1 text-faint">{d.kind === "arrow" ? "Slower than in the game. " : ""}{d.kind === "tag" ? "Drag to turn." : "Drag to turn. The game draws the particles a little differently."}</span>
            {d.kind !== "tag" && <Button type="button" variant="outline" onClick={() => set({ layers: surprise(d.kind as Exclude<CosmeticKind, "tag">) })}><Dices size={16} /> Surprise me</Button>}
          </div>
          {d.kind === "tag" && d.where !== "head" && <div className="border-t border-border bg-black/40 px-4 py-3 text-[15px]"><MiniMessage text={`${tagText(d)}<reset> <white>PlayerName<gray>: <#E8E8E8>hello everyone`} /></div>}
        </Panel></div>
        <Panel title={draft.id ? `Change ${JSON.parse(saved || "{}").name ?? d.name}` : "Make a new one"} action={draft.id ? where(draft.live) : undefined}>
          <form className="flex flex-col gap-4 p-4" onSubmit={(e) => { e.preventDefault(); save(true); }}>
            {!draft.id && (
              <div role="group" aria-label="What it is" className="grid grid-cols-2 gap-2 sm:grid-cols-5">
                {KINDS.map(([k, n, about]) => <button key={k} type="button" aria-pressed={d.kind === k} onClick={() => { if (k !== d.kind) setDraft((x) => ({ ...fresh(k), data: { ...fresh(k).data, name: x.data.name, price: x.data.price, get: x.data.get, about: x.data.about } })); }} className={`cursor-pointer rounded-md border p-3 text-left ${d.kind === k ? "border-primary bg-primary/10" : "border-input bg-background hover:border-ring"}`}><span className="block font-semibold text-foreground">{n}</span><span className="text-faint">{about}</span></button>)}
              </div>
            )}
            {d.kind === "tag" ? (
              <div className="grid gap-4 sm:grid-cols-2">
                <Field id="c-text" label="The tag" value={d.text ?? ""} maxLength={24} onChange={(e) => set({ text: e.target.value })} required />
                <div className="flex min-w-0 flex-col gap-1.5"><label htmlFor="c-where" className="text-muted-foreground">Players see it</label><select id="c-where" value={d.where} onChange={(e) => set({ where: e.target.value as MadeData["where"] })} className={SELECT}><option value="both">In chat and over their head</option><option value="chat">Only in chat</option><option value="head">Only over their head</option></select></div>
                <Colours value={d.colours ?? ["#FFFFFF"]} change={(colours) => set({ colours })} />
                <label htmlFor="c-bold" className="flex items-center gap-3"><Switch id="c-bold" checked={!!d.bold} onCheckedChange={(bold) => set({ bold })} /><span>Bold</span></label>
              </div>
            ) : (
              <>
                {layers.map((l, i) => <LayerForm key={i} kind={d.kind} value={l} at={i} change={(n) => set({ layers: layers.map((x, k) => (k === i ? n : x)) })} remove={layers.length > 1 ? () => set({ layers: layers.filter((_, k) => k !== i) }) : undefined} />)}
                <div className="flex flex-wrap items-end gap-4">
                  {layers.length < 3 && <Button type="button" variant="outline" onClick={() => set({ layers: [...layers, layer("END_ROD", MOTIONS[d.kind].find(([m]) => !layers.some((l) => l.motion === m))?.[0] ?? MOTIONS[d.kind][0]![0], 1)] })}><Plus size={16} /> Add a layer</Button>}
                  {(d.kind === "win" || d.kind === "kill") && <div className="flex min-w-40 flex-col gap-1.5"><label htmlFor="c-sound" className="text-muted-foreground">Sound, only in the game</label><select id="c-sound" value={d.sound ?? ""} onChange={(e) => set({ sound: e.target.value })} className={SELECT}>{SOUNDS.map(([k, l]) => <option key={k} value={k}>{l}</option>)}</select></div>}
                </div>
              </>
            )}
            <div className="grid gap-4 border-t border-border pt-4 sm:grid-cols-2">
              <Field id="c-name" label="Name in the shop" value={d.name} maxLength={40} placeholder="Midas storm" onChange={(e) => set({ name: e.target.value })} required />
              <div className="flex min-w-0 flex-col gap-1.5"><label htmlFor="c-icon" className="text-muted-foreground">Item in the menu</label><div className="flex items-center gap-2"><span className="grid size-9 shrink-0 place-items-center rounded-md bg-[#8b8b8b] text-white"><Item id={d.icon} /></span><select id="c-icon" value={d.icon} onChange={(e) => set({ icon: e.target.value })} className={SELECT}>{(ICONS.includes(d.icon) ? ICONS : [d.icon, ...ICONS]).map((i) => <option key={i} value={i}>{title(i)}</option>)}</select></div></div>
              <div className="flex min-w-0 flex-col gap-1.5"><label htmlFor="c-get" className="text-muted-foreground">How players get it</label><select id="c-get" value={d.get} onChange={(e) => set({ get: e.target.value as MadeData["get"], price: e.target.value === "buy" ? d.price || 1500 : d.price })} className={SELECT}><option value="buy">They buy it with coins</option><option value="free">Everyone has it for free</option><option value="gift">Only when you give it to them</option></select></div>
              {d.get === "buy" && <Field id="c-price" label="Price in coins" type="number" min={1} max={1000000000} value={d.price || ""} onChange={(e) => set({ price: Math.floor(Number(e.target.value)) })} required />}
              <div className="flex flex-col gap-1.5 sm:col-span-2"><label htmlFor="c-about" className="text-muted-foreground">Description, up to three short lines</label><textarea id="c-about" rows={2} value={d.about.join("\n")} onChange={(e) => set({ about: e.target.value.split("\n").slice(0, 3).map((l) => l.slice(0, 60)) })} className="w-full rounded-md border border-input bg-background px-3 py-2 text-foreground" /></div>
            </div>
            {error && <Notice>{error}</Notice>}
            <div className="flex flex-wrap items-center gap-2">
              <Button type="submit" className="h-9" disabled={busy || !d.name.trim() || (draft.live && !changed)}>{draft.live ? "Save, also in the game" : "Put it in the game"}</Button>
              {draft.live ? <Button type="button" variant="outline" className="h-9" disabled={busy} onClick={() => save(false)}>Take it out of the game</Button> : <Button type="button" variant="outline" className="h-9" disabled={busy || !d.name.trim() || !changed} onClick={() => save(false)}>Save for later</Button>}
              {draft.id > 0 && <Button type="button" variant="ghost" className="ml-auto h-9" disabled={busy} onClick={() => setRemoving(state?.list.find((m) => m.id === draft.id) ?? null)}>Delete</Button>}
            </div>
            <p className="m-0 text-faint">It is added to /cosmetics on every server within a few seconds, without a restart.{d.get === "gift" ? " Give it on a player's page, under XP and gifts." : ""} Taken out, nobody can use it, but who has it gets it back when it returns.</p>
          </form>
        </Panel>
      </div>
      <div className="flex min-w-0 flex-col gap-5">
        <Panel title="Your cosmetics" action={<Button type="button" variant="outline" onClick={() => open(fresh(d.kind))}><Plus size={16} /> New</Button>}>
          {!state ? <Empty>Loading…</Empty> : groups.length === 0 ? <Empty>Nothing yet. The first one you save shows up here.</Empty> : groups.map(([k, list]) => (
            <div key={k} className="border-b border-border py-2 last:border-b-0">
              <h3 className="m-0 px-4 py-1 text-xs font-normal text-faint">{NAME[k]}s</h3>
              {list.map((m) => (
                <button key={m.id} type="button" aria-current={m.id === draft.id} onClick={() => m.id !== draft.id && open(asDraft(m))} className={`flex w-full cursor-pointer items-center gap-3 px-4 py-2 text-left hover:bg-accent ${m.id === draft.id ? "bg-accent" : ""}`}>
                  <span className="min-w-0 flex-1 break-words text-foreground">{m.data.kind === "tag" ? <MiniMessage text={tagText(m.data)} /> : m.data.name}<span className="block text-faint">{m.data.get === "free" ? `${m.wear} wearing it` : `${m.have} ${m.have === 1 ? "player has" : "players have"} it, ${m.wear} wearing it`}</span></span>
                  {where(m.live)}
                </button>
              ))}
            </div>
          ))}
        </Panel>
        <Panel title="Servers">{!state ? <Empty>Loading…</Empty> : state.servers.length === 0 ? <Empty>No server is online. They get it when they start.</Empty> : state.servers.map((s) => <div key={s.server} className="flex items-center gap-3 border-b border-border px-4 py-2.5 last:border-b-0"><span className="flex-1">{s.server}</span><Status tone={SERVER[s.state][0]} busy={s.state === "waiting"}>{SERVER[s.state][1]}</Status></div>)}</Panel>
      </div>
      <Confirm open={!!leave} onOpenChange={(o) => !o && setLeave(null)} title="Leave without saving?" action="Leave it" destructive onConfirm={() => { if (leave) show(leave); }}>What you changed on {d.name || "this one"} is not saved.</Confirm>
      <Confirm open={!!removing} onOpenChange={(o) => !o && setRemoving(null)} title={`Delete ${removing?.data.name}?`} action="Delete for good" destructive onConfirm={async () => { const m = removing; if (!m) return; setBusy(true); try { await api.cosmeticDelete(m.id); toast.success("Deleted"); show(fresh(m.data.kind)); await load(); } catch (e) { setError(say(e)); } finally { setBusy(false); } }}>{removing?.have ? `${removing.have} players have it and lose it. Their coins are not given back. ` : ""}To only hide it for a while, take it out of the game instead.</Confirm>
    </div>
  );
}
