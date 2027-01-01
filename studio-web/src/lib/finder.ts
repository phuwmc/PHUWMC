// "coins for winning" -> the setting that does it. Every settings file PHUWMC ships is read once, with its descriptions.
import { flatten, nameOf, readSettings } from "./settings.ts";

export type Goal = { label: string; words: string; to: string };
export type Found = { label: string; note: string; to: string };

/** What people come to do, in their words, and the page for it. */
export const GOALS: Goal[] = [
  { label: "Make a new tag", words: "create add tag title earn season prefix", to: "tags" },
  { label: "Change a rank's name or colour", words: "rank prefix colour name staff patron guest manager", to: "ranks" },
  { label: "Give someone a tag, or take one away", words: "give player tag add set remove take badge title", to: "players" },
  { label: "Give someone a rank, coins or XP", words: "give player rank coins money xp level add remove", to: "players" },
  { label: "Ban, mute or warn a player", words: "ban mute kick warn punish freeze unban", to: "players" },
  { label: "Change what a message says", words: "message text sentence chat wording say translate", to: "communication/messages" },
  { label: "Send an announcement", words: "announce broadcast tell everyone message all", to: "communication" },
  { label: "Change the automatic messages", words: "tips automatic repeating messages interval announcements", to: "communication/automatic" },
  { label: "Change the sidebar", words: "scoreboard sidebar right side lines", to: "appearance/sidebar" },
  { label: "Change the tab list", words: "tab list header footer players", to: "appearance/tab" },
  { label: "Change the lines in the server list", words: "motd server list description lines", to: "appearance/motd" },
  { label: "Change the server's colours", words: "colour brand theme gold primary accent", to: "appearance/colours" },
  { label: "Make a look for Christmas or Halloween", words: "theme season christmas halloween easter summer look decoration", to: "appearance/themes" },
  { label: "Change a sound or a title of a game", words: "sound title countdown timer win lose go moment particles pitch volume noise event", to: "appearance/moments" },
  { label: "Switch a command off or rename it", words: "command slash off on rename alias own custom make disable", to: "communication/commands" },
  { label: "See a whole player's screen", words: "screen hud sidebar boss bar action bar title chat look", to: "appearance/screen" },
  { label: "Change a hologram", words: "hologram floating text sign spawn", to: "appearance/holograms" },
  { label: "Change a leaderboard's text", words: "leaderboard board top wins hologram", to: "appearance/holograms" },
  { label: "Change a menu", words: "menu gui button item inventory slot", to: "appearance/menus" },
  { label: "Coins for winning a game", words: "coins money reward win winning play kill game payout", to: "minigames" },
  { label: "Change how a game plays", words: "game minigame rules round time length speed lives kit players", to: "minigames" },
  { label: "Switch a game off or change the order", words: "disable turn off game order session rotation", to: "minigames" },
  { label: "Switch a map off", words: "map arena disable photo", to: "maps" },
  { label: "Plan double coins", words: "double coins xp event weekend boost multiplier", to: "events" },
  { label: "Make a trail or an effect", words: "cosmetic trail particle effect kill win arrow make", to: "cosmetics" },
  { label: "Set up Discord", words: "discord bot roles channel link ticket chat", to: "discord" },
  { label: "Upload the resource pack", words: "resource pack texture pictures upload glyph", to: "resource-pack" },
  { label: "Restart a server or update the plugin", words: "restart update version jar server plugin", to: "servers" },
  { label: "Undo a change", words: "undo revert back history mistake earlier version", to: "audit" },
  { label: "Get a player's things back", words: "backup restore lost items inventory rollback", to: "backups" },
];

const SMALL = new Set("a an the for of to in on at my i want change changing set setting how much many do does when is are it and or with what where make get gets".split(" "));
const ALSO: Record<string, string[]> = {
  money: ["coins"], cash: ["coins"], coin: ["coins"], win: ["win", "wins", "winner"], long: ["seconds", "minutes", "time", "max"], length: ["seconds", "minutes", "max"], time: ["seconds", "minutes", "time"], duration: ["seconds", "minutes"],
  colour: ["colour", "color"], color: ["colour", "color"], price: ["price", "cost"], cost: ["price", "cost"], fast: ["speed"], quick: ["speed"], sidebar: ["scoreboard", "sidebar"], scoreboard: ["scoreboard", "sidebar"], limit: ["max", "limit", "most"], maximum: ["max", "most"],
  minimum: ["min", "least"], house: ["homes", "home"], death: ["death", "graves"], party: ["party", "teams"], start: ["start", "countdown", "first"], jump: ["launchpads", "jump"], fly: ["fly", "flight"], noise: ["sound", "sounds"], music: ["music", "song"], join: ["join", "first"], teleport: ["teleport", "tpa", "warmup", "delay"],
  build: ["build", "buildbattle", "plot"], hide: ["hide", "hiding"], night: ["sleep", "night"], reward: ["rewards", "reward"], prize: ["rewards", "coins"], chat: ["chat", "message"], bet: ["betting", "bet"], vote: ["voting", "vote"], afk: ["afk"], daily: ["quests", "daily"],
};
const stem = (w: string) => w.replace(/(nn|mm|tt|pp)ing$/, (m) => m[0]).replace(/(ing|ed|es|s)$/, (m, _g, i) => (i > 2 ? "" : m));
/** The words of a search that say something, each with what else it may be called. */
export function terms(query: string): string[][] {
  const all = query.toLowerCase().replace(/[^a-z0-9% ]+/g, " ").split(/\s+/).filter(Boolean), good = all.filter((w) => !SMALL.has(w));
  return (good.length ? good : all).map((w) => { const s = stem(w); return [...new Set([w, s, ...(ALSO[w] ?? []), ...(ALSO[s] ?? [])])].filter((x) => x.length > 1); });
}

type Entry = { path: string; dots: string; name: string; file: string; help: string; first: string };
export function index(files: { path: string; text: string; name: string }[]): Entry[] {
  return files.flatMap(({ path, text, name }) => flatten(readSettings(text)).filter((s) => s.kind !== "group").map((s) => ({
    path, dots: s.path.join("."), first: nameOf(s.key).toLowerCase(), name: s.path.map(String).map(nameOf).join(" / "), file: name, help: s.help })));
}

/** Whether a word (or the start of one) is in a text. */
const has = (text: string, w: string) => { const i = text.indexOf(w); return i >= 0 && (i === 0 || !/[a-z0-9]/.test(text[i - 1])); };

export function search(all: Entry[], query: string, most = 14): Found[] {
  const want = terms(query);
  if (want.length === 0) return [];
  const hits: [number, Entry][] = [];
  for (const e of all) {
    const name = e.name.toLowerCase(), file = `${e.file} ${e.path}`.toLowerCase(), help = e.help.toLowerCase();
    let score = 0;
    for (const any of want) {
      let best = 0;
      any.forEach((w, i) => { const own = i < 2 ? 1 : 0.8; best = Math.max(best, has(e.first, w) ? 5 * own : has(name, w) ? 4 * own : has(file, w) ? 3 * own : has(help, w) ? 1.5 * own : 0); });
      if (best === 0) { score = 0; break; }
      score += best;
    }
    if (score > 0) hits.push([score - e.dots.split(".").length * 0.1 + (e.path === "minigames.yml" ? 1.2 : 0) + want.filter((any) => ` ${name.replace(/[^a-z0-9]+/g, " ")} `.includes(` ${any[1] ?? any[0]} `)).length * 0.6, e]);
  }
  hits.sort((a, b) => b[0] - a[0]);
  // The same setting of nineteen games is one answer and not nineteen: the first few of each file.
  const kinds = new Map<string, number>(), out: Found[] = [];
  for (const [, e] of hits) {
    const kind = e.path;
    const n = (kinds.get(kind) ?? 0) + 1;
    kinds.set(kind, n);
    if (n > (e.path === "minigames.yml" ? 4 : 3)) continue;
    const game = e.path === "minigames.yml" ? /^games\.([a-z]+)\.(rewards|enabled|min-players)/.exec(e.dots)?.[1] : undefined;
    if (game) { out.push({ label: e.name.replace(/^Games \/ /, ""), note: "On the page of this game", to: "minigames/" + game }); if (out.length >= most) break; continue; }
    out.push({ label: e.name, note: e.file + (e.help ? ": " + e.help.split("\n")[0].slice(0, 110) : ""), to: `configuration/${e.path}?${encodeURIComponent(e.dots)}` });
    if (out.length >= most) break;
  }
  return out;
}

export function goals(query: string): Goal[] {
  const want = terms(query);
  if (want.length === 0) return [];
  return GOALS.map((g): [number, Goal] => { const t = `${g.label} ${g.words}`.toLowerCase(); return [want.filter((any) => any.some((w) => has(t, w))).length, g]; }).filter(([n]) => n >= Math.max(1, want.length * 0.6)).sort((a, b) => b[0] - a[0]).slice(0, 4).map(([, g]) => g);
}
