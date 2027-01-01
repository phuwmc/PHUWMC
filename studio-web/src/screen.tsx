// A player's whole screen. Everything on it is a door to the page where it is changed.
import { useEffect, useState, type ReactNode } from "react";
import { parse } from "yaml";
import { api } from "./api";
import { shipped } from "./configuration";
import { Item } from "./item";
import { MiniMessage } from "./lib/minimessage";
import { fill } from "./richtext";
import { Button, Panel } from "./ui";
import { example } from "./visual";

const FILES = ["tab.yml", "hud.yml", "hub-items.yml", "chat.yml", "messages.yml", "moments.yml", "nametags.yml", "launchpads.yml"];
const strings = (v: unknown): string[] => (Array.isArray(v) ? v.map((x) => String(x ?? "")) : v === undefined || v === null ? [] : [String(v)]);
const T = ({ t }: { t: string }) => <MiniMessage text={fill(t)} word={example} />;
// What the plugin puts in the chat format.
const CHAT: Record<string, string> = { verified: "", level: "%level_tag%", gap: " ", prefix: "%rank_prefix%", tags: "", name: "<gold>Alex</gold>", player: "<gold>Alex</gold>", message: "<white>hello!</white>", separator: ": ", suffix: "" };
const BARS: Record<string, string> = { pink: "#ec00b8", blue: "#00b7ec", red: "#ec3500", green: "#1dec00", yellow: "#e9ec00", purple: "#7b00ec", white: "#ececec" };

/** A part of the screen with a name that shows when it is pointed at. */
function Door({ to, name, className = "", children }: { to: string; name: string; className?: string; children: ReactNode }) {
  return <a href={"#/" + to} aria-label={`Change ${name}`} className={`group/door absolute block rounded-sm text-white no-underline outline-offset-2 hover:outline-2 hover:outline-[#ffaa00] focus-visible:outline-2 focus-visible:outline-[#ffaa00] ${className}`}>{children}
    <span aria-hidden="true" className="pointer-events-none absolute top-full left-1/2 z-10 mt-1 hidden -translate-x-1/2 rounded bg-popover px-2 py-1 font-sans text-xs whitespace-nowrap text-foreground shadow-lg group-hover/door:block group-focus-visible/door:block">Change {name}</span></a>;
}

export function Screen() {
  const [y, setY] = useState<Record<string, any> | null>(null);
  const [tab, setTab] = useState(false);
  const [scene, setScene] = useState("lobby");
  useEffect(() => { Promise.all(FILES.map((p) => api.file(p).then((f) => f.content).catch(() => shipped(p)).then((t) => { try { return [p, parse(t) ?? {}]; } catch { return [p, {}]; } }))).then((l) => setY(Object.fromEntries(l))); }, []);
  if (!y) return <p className="text-muted-foreground">Loading…</p>;
  const hud = y["hud.yml"], side = Object.values<any>(hud.sidebars ?? {}).find((s) => s?.enabled !== false), bars = Object.entries<any>(hud["boss-bars"] ?? {}), bar = bars.find(([, b]) => b?.enabled), action = hud["action-bar"];
  const head = y["tab.yml"], m = y["moments.yml"], win = m?.sumo?.win ?? {}, count = m?.sumo?.countdown ?? {}, go = m?.round?.go ?? {};
  const title = scene === "win" ? ["appearance/moments/sumo.win", win.title, win.small] : scene === "countdown" ? ["appearance/moments/sumo.countdown", count.title, count.small] : scene === "go" ? ["appearance/moments/round.go", go.title, go.small] : null;
  const items = Object.values<any>(y["hub-items.yml"]?.items ?? {}), chat = String(y["chat.yml"]?.format ?? "");
  const lines = strings(side?.lines).slice(0, 15), first = strings(side?.title)[0] ?? "";
  const says = String(y["messages.yml"]?.quests?.playtime?.text ?? y["messages.yml"]?.quests?.playtime ?? "");
  return (
    <>
      <p className="m-0 text-muted-foreground">This is what a player sees, with made-up details. Choose anything on it to change it.</p>
      <div className="flex flex-wrap gap-2">{[["lobby", "In the lobby"], ["countdown", "A countdown"], ["go", "A game begins"], ["win", "A win"]].map(([id, n]) => <Button key={id} type="button" variant={scene === id ? "default" : "outline"} aria-pressed={scene === id} onClick={() => setScene(id)}>{n}</Button>)}<Button type="button" variant={tab ? "default" : "outline"} aria-pressed={tab} onClick={() => setTab(!tab)}>The tab list</Button></div>
      <div className="overflow-x-auto rounded-lg border border-border">
        <div aria-label="A player's screen" className="mc-flat relative h-[560px] min-w-[760px] overflow-hidden bg-linear-to-b from-[#6f9fd8] from-55% to-[#5b7d4c] to-55% text-[14px]">
          {!tab && (bar ? <Door to="appearance/sidebar" name="the boss bar" className="top-2 left-1/2 w-72 -translate-x-1/2 text-center"><T t={String(bar[1].text ?? "")} /><span className="mt-0.5 block h-1.5 bg-black/50"><span className="block h-full w-2/5" style={{ background: BARS[bar[1].color] ?? BARS.white }} /></span></Door>
            : <Door to="appearance/sidebar" name="the boss bar (it is off)" className="top-2 left-1/2 w-60 -translate-x-1/2 border border-dashed border-white/50 py-1 text-center text-white/80"><span className="font-sans text-xs">No boss bar</span></Door>)}
          {title && !tab && <Door to={String(title[0])} name="what is in the middle" className="top-[30%] left-1/2 w-max max-w-[60%] -translate-x-1/2 px-3 text-center"><span className="block text-[44px] leading-tight"><T t={String(title[1] ?? "")} /></span><span className="block text-[22px]"><T t={String(title[2] ?? "")} /></span></Door>}
          {!title && !tab && <Door to="configuration/nametags.yml" name="the names over heads" className="top-[34%] left-1/2 -translate-x-1/2 text-center"><span className="bg-black/30 px-1"><T t="%rank_tag_only% <gold>Alex</gold>" /></span><span className="mx-auto mt-1 block h-8 w-8 bg-[#b58d6e]" /><span className="mx-auto block h-14 w-10 bg-[#ffaa00]" /><span className="mx-auto block h-12 w-8 bg-[#3b4a7a]" /></Door>}
          {side && !tab && <Door to="appearance/sidebar" name="the sidebar" className="top-1/2 right-1 min-w-44 -translate-y-1/2 bg-black/40"><span className="block bg-black/25 px-2 text-center"><T t={first} /></span><span className="block px-1 pb-0.5">{lines.map((l, i) => { const [a, ...b] = l.split("<right>"); return <span key={i} className="flex min-h-4 justify-between gap-3"><span>{a ? <T t={a} /> : " "}</span>{b.length > 0 && <span><T t={b.join("")} /></span>}</span>; })}</span></Door>}
          {tab && <Door to="appearance/tab" name="the tab list" className="top-2 left-1/2 w-max max-w-[70%] -translate-x-1/2 bg-black/55 px-4 py-2 text-center">{strings(head.header?.frames?.[0] ?? head.header?.lines).filter((l) => !l.includes("%server_address%")).map((l, i) => <span key={i} className="block min-h-4 whitespace-pre-wrap">{l ? <T t={l} /> : " "}</span>)}<span className="mx-auto my-1 block w-56 text-left">{["<pic:rank_icon_patron:'PATRON'> <gold>Alex", "<gray>Bo", "<gray>Cara"].map((n) => <span key={n} className="mb-px block bg-white/15 px-1.5"><T t={n} /></span>)}</span>{strings(head.footer?.frames?.[0] ?? head.footer?.lines).filter((l) => !l.includes("%server_address%")).map((l, i) => <span key={i} className="block min-h-4 whitespace-pre-wrap">{l ? <T t={l} /> : " "}</span>)}</Door>}
          {chat && <Door to="configuration/chat.yml?format" name="how players' chat looks" className="bottom-[118px] left-1 w-[46%] bg-black/40 px-1.5 py-1 text-left"><T t={chat.replace(/<(\w+)>/g, (all, k) => CHAT[k] ?? all)} /></Door>}
          <Door to="communication/messages" name="what is said in chat" className="bottom-16 left-1 w-[46%] bg-black/40 px-1.5 py-1 text-left [overflow-wrap:anywhere]"><span className="block"><T t={"<dark_gray>[<brand>Nano Games</brand>]</dark_gray> " + (says || "<text>Welcome back!")} /></span></Door>
          <Door to="appearance/sidebar" name={action?.enabled ? "the line over the hotbar" : "the line over the hotbar (it is off)"} className="bottom-[74px] left-1/2 w-max min-w-40 -translate-x-1/2 translate-x-[10%] text-center">{action?.enabled ? <T t={String(action.text ?? "")} /> : <span className="block border border-dashed border-white/50 px-2 py-0.5 font-sans text-xs text-white/80">Nothing over the hotbar</span>}</Door>
          <Door to="configuration/hub-items.yml" name="the hotbar" className="bottom-2 left-1/2 flex -translate-x-1/2 border-2 border-black/70 bg-black/40">{Array.from({ length: 9 }, (_, i) => { const it = items.find((x) => Number(x?.slot) === i + 1); return <span key={i} className="grid size-11 place-items-center border border-white/25">{it && <Item id={String(it.material)} size={30} />}</span>; })}</Door>
        </div>
      </div>
      <Panel title="Not on this screen"><div className="flex flex-wrap gap-x-6 gap-y-2 p-4">{([["appearance/menus", "Menus"], ["appearance/holograms", "Holograms and leaderboards"], ["appearance/motd", "The server list"], ["ranks", "Ranks and their colours"], ["appearance/colours", "The network's colours"], ["appearance/moments", "Every title and sound"]] as const).map(([to, n]) => <a key={to} href={"#/" + to} className="text-sidebar-primary hover:underline">{n}</a>)}</div></Panel>
    </>
  );
}
