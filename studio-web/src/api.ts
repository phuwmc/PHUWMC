// Every call to the Studio's backend goes through here. The session lives in a cookie the page cannot read.

export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

// When someone last touched the page. Requests a page makes by itself after that do not keep the session alive.
let touched = Date.now();
for (const kind of ["pointerdown", "keydown", "wheel", "touchstart"]) {
  window.addEventListener(kind, () => { touched = Date.now(); }, { passive: true, capture: true });
}
const unattended = (): Record<string, string> => (Date.now() - touched > 60_000 ? { "X-Studio-Unattended": "1" } : {});

async function call<T>(path: string, body?: unknown): Promise<T> {
  let response: Response;
  try {
    response = await fetch("/api/" + path, {
      method: body === undefined ? "GET" : "POST",
      credentials: "same-origin",
      headers: body === undefined ? unattended() : { "Content-Type": "application/json", "X-Studio": "1" },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new ApiError(0, "The Studio could not be reached. Check your connection.");
  }
  let data: any = null;
  try {
    data = await response.json();
  } catch {
    /* an answer without a body */
  }
  if (!response.ok) {
    throw new ApiError(response.status, data?.error ?? "Something went wrong.");
  }
  return data as T;
}

export type ServerRow = {
  server: string;
  online: boolean;
  lastSeenAgoMs: number;
  status: { players?: string[]; ids?: Record<string, string>; data?: Record<string, string> } | null;
};
export type FileRow = { path: string; hash: string; content: string; origin: string; updated: number };
export type PublishState = {
  id: number;
  path: string;
  hash: string;
  appliedEverywhere: boolean;
  replaced: boolean;
  servers: { server: string; state: "applied" | "waiting" | "pending-offline" | "replaced"; appliedAt: number | null }[];
};
export type AuditRow = { time: number; username: string; action: string; detail: string | null };

export type PlayerRow = { uuid: string; name: string; lastSeen: number; rank?: string | null; server?: string };
export type Punishment = { id: number; type: string; reason: string; actor: string; created: number; expires?: number; ended?: number; endedBy?: string; endNote?: string };
export type Profile = PlayerRow & {
  coins?: number; levels: { xp?: number; level?: number }; playtime: { total?: number; afk?: number }; verifiedAt?: number; punishments: Punishment[];
  coinLog: { time: number; kind: string; amount: number; actor: string; note?: string; spent: number }[];
  games: { game: string; played: number; wins: number; losses: number; kills: number; deaths: number; playMs: number }[];
};
export type Broadcast = { id: number; body: string; target: string; inGames: boolean; nextAt?: number; everyMinutes: number; state: "waiting" | "sent" | "missed" | "cancelled"; lastSent?: number; seen: { server: string; players: number }[] };
export type Named = Punishment & { uuid: string; name: string };
export type Report = { id: number; reporter: string; reporterName: string; target: string; targetName: string; reason: string; created: number; handledBy?: string; handledAt?: number };
export type ModerationState = { active: Named[]; recent: Named[]; reports: Report[]; handled: Report[] };
export type Economy = {
  totals: { coins: number; players: number; most: number }; richest: { uuid: string; name: string; coins: number }[]; weekCut: boolean;
  week: { kind: string; times: number; made: number; gone: number; moved: number }[];
  latest: { id: number; time: number; kind: string; amount: number; actor: string; note?: string; fromId?: string; toId?: string; fromName?: string; toName?: string }[];
};
export type Games = {
  played: { game: string; matches: number; players: number; last: number; week: number }[];
  matches: { id: number; game: string; arena: string; started: number; ended?: number; players: number; winner?: string; winnerName?: string }[];
};
export type Release = { version: string; size: number; notes: string; published: string };
export type ChatLine = { id: number; time: number; uuid?: string; name: string; body: string; inGame: number };
export type PlannedEvent = { id: string; name: string; coins: number; xp: number; from: number; to: number; repeatDays: number };
export type TimelineEntry = { kind: string; time: number; until?: number; what?: string; detail?: string; amount?: number };
export type Timeline = { entries: TimelineEntry[]; notes: { id: number; note: string; author: string; time: number }[] };
export type Analytics = {
  today: number; since?: number; days: { day: number; players: number; ms: number }[]; newPlayers: { day: number; players: number }[];
  hours: { hour: number; players: number; most: number }[]; games: { game: string; matches: number; players: number }[]; back: { fresh: number; came: number };
};
export type PackState = { on: boolean; url: string; sha1: string; required: boolean; prompt: string; packs: { sha1: string; name: string; size: number; time: number }[] };
export type BoardState = { url: string; on: boolean; hasKey: boolean; result: string; pushed: number; figures: string };
export type DiscordConfig = {
  apply: { on: boolean; channel: string; decide: string; votes: number; wait: number; staff: ApplyKind; build: ApplyKind };
  guild: string;
  chat: { on: boolean; channel: string; toGame: boolean; servers: boolean };
  top: { on: boolean; channel: string };
  staff: { on: boolean; channel: string; role: string; servers: string; reports: string; fresh: string; punishments: string };
  weekly: { on: boolean; channel: string; day: number; hour: number; zone: string };
  roles: { on: boolean; both: boolean; map: Record<string, string> };
  welcome: { on: boolean; role: string };
  tickets: { on: boolean; channel: string };
  nights: { channel: string };
  about: { on: boolean; channel: string; ip: string; note: string; games: Record<string, { text?: string; kind?: string; hidden?: boolean }> };
};
export type GameMode = { id: string; name: string; kind: string; text: string; usualKind: string; usualText: string; online: boolean; maps: number; hidden: boolean };
export type Ticket = { id: number; name: string; about: string; opened: number; thread: string; claimedBy: string | null; closedBy: string | null; closed: number | null };
export type Night = { id: number; title: string; body: string; starts: number; ends: number; state: "planned" | "on" | "over" | "cancelled"; people: number };
export type WeekState = {
  on: boolean; hour: number; times: number; channel: string; now?: { game: string; name: string; ends: number } | null;
  games: { id: string; name: string }[]; before: { name: string; began: number }[]; channels: { id: string; name: string }[];
};
/** One question of a form: what is asked, and a smaller line under it. */
export type ApplyKind = { open: boolean; hours: number; days: number; clean: number; questions: [string, string][] };
export type Application = { id: number; kind: string; uuid: string; player: string; name: string; time: number; state: "open" | "accepted" | "declined"; by: string; facts: string; answers: [string, string][]; votes: { name: string; score: number }[]; average: string };
export type DiscordState = {
  applications: Application[]; site: boolean;
  token: boolean; connected: boolean; problem: string; reads: boolean; joins: boolean; usualRank: string; bot: string; invite: string; said: string;
  guilds: { id: string; name: string }[]; channels: { id: string; name: string }[]; roles: { id: string; name: string; color: number; why: string }[];
  ranks: { id: string; name: string; color: number }[]; config: DiscordConfig; games: GameMode[]; kinds: Record<string, string>; problems: Record<string, string>;
  lacks: string[]; tickets: Ticket[];
  links: { uuid: string; player: string; name: string; discord: string; time: number; here: number; boosts: number }[];
};
export type GameMap = { game: string; arena: string; on: boolean; state: "ready" | "playing" | "off" | "unfinished" | "unsaved"; problem: string; note: string; photo: number };
export type MapsState = { server: string; known: boolean; maps: GameMap[]; played: { arena: string; game: string; matches: number; month: number; players: number; ms?: number; last: number }[] };
export type CosmeticKind = "trail" | "arrow" | "win" | "kill" | "tag";
export type MadeData = {
  kind: CosmeticKind; name: string; icon: string; get: "buy" | "free" | "gift"; price: number; about: string[];
  layers?: { particle: string; motion: string; colours: string[]; amount: number; size: number }[]; sound?: string;
  text?: string; where?: "chat" | "head" | "both"; bold?: boolean; colours?: string[];
};
export type MadeCosmetic = { id: number; live: boolean; updated: number; have: number; wear: number; data: MadeData };
export type CosmeticsState = { list: MadeCosmetic[]; servers: { server: string; state: "ready" | "waiting" | "off" | "old" }[] };
/** Something to show to one player in the game (the plugin's class Preview). */
export type Shown = { kind: "chat" | "actionbar" | "title" | "sound" | "menu" | "moment"; seconds?: string; text?: string; more?: string; style?: string; sound?: string; volume?: string; pitch?: string; menu?: string; yaml?: string };
/** A published change: the version it replaced (id) and the one that came (next; 0 is the file as it is now). */
export type FileChange = { path: string; id: number; next: number; time: number; origin: string };
export type Theme = { id: number; name: string; fromDay: string; untilDay: string; made: number; on: boolean; due: boolean };
export type ThemesState = { themes: Theme[]; files: string[]; ready: boolean; usual: number };
/** Tags of one player. special: ids of ranks.yml; the others are keys such as "event-og". given, taken: decided by hand. */
export type PlayerTags = { special: string[]; have: string[]; given: string[]; taken: string[]; shown: string[]; most: number };
/** How many players have each. staff: tags of ranks.yml by id. earned: all other tags by their key, such as "event-og". */
export type TagCounts = { players: number; ranks: Record<string, number>; staff: Record<string, number>; earned: Record<string, number> };
export type SharingState = { servers: { server: string; online: boolean; state: "on" | "restart" | "off" | ""; lobby: boolean }[]; files: { count: number; newest: number; origin: string } };
export type OwnFile = { server: string; path: string };
export type SessionAction = "start" | "skip" | "restart-game" | "restart" | "stop";
type Changed = { ok: true; what: string };
export type Version = { id: number; hash: string; origin: string; updated: number };
export type FileInfo = { path: string; hash: string; origin: string; updated: number };
export type ServerFile = { path: string; inStep: boolean; reported: boolean; updated: number };
export type TodoStatus = "idea" | "todo" | "doing" | "done";
export type Todo = { id: number; title: string; note: string | null; status: TodoStatus; updated: number };
export type SecurityState = { username: string; twoStep: boolean; recoveryLeft: number };

export const api = {
  state: () => call<{ setupNeeded: boolean; signedIn: boolean }>("state"),
  setup: (code: string, username: string, password: string) => call<{ ok: true }>("setup", { code, username, password }),
  login: (username: string, password: string, code: string) => call<{ ok: boolean; codeNeeded?: boolean }>("login", { username, password, code }),
  todo: () => call<{ items: Todo[] }>("todo"),
  todoSave: (item: { id?: number; title: string; note: string; status: TodoStatus }) => call<{ ok: true }>("todo/save", item),
  todoDelete: (id: number) => call<{ ok: true }>("todo/delete", { id }),
  security: () => call<SecurityState>("security"),
  twoStepStart: (password: string) => call<{ secret: string; link: string }>("two-step/start", { password }),
  twoStepConfirm: (code: string) => call<{ recoveryCodes: string[] }>("two-step/confirm", { code }),
  twoStepOff: (password: string, code: string) => call<{ ok: true }>("two-step/off", { password, code }),
  logout: () => call<{ ok: true }>("logout", {}),
  servers: () => call<{ servers: ServerRow[] }>("servers"),
  file: (path: string) => call<FileRow>("file?path=" + encodeURIComponent(path)),
  publish: (path: string, content: string, baseHash: string) => call<{ id: number; hash: string }>("publish", { path, content, baseHash }),
  published: (id: number) => call<PublishState>("publish?id=" + id),
  players: (q: string) => call<{ players: PlayerRow[] }>("players?q=" + encodeURIComponent(q)),
  player: (uuid: string) => call<Profile>("player?uuid=" + encodeURIComponent(uuid)),
  playerRank: (uuid: string, rank: string) => call<Changed>("player/rank", { uuid, rank }),
  playerCoins: (uuid: string, amount: number, reason: string) => call<Changed>("player/coins", { uuid, amount, reason }),
  playerPunish: (uuid: string, type: string, reason: string, minutes?: number) => call<Changed>("player/punish", { uuid, type, reason, minutes }),
  playerLift: (uuid: string, type: string) => call<Changed>("player/lift", { uuid, type }),
  broadcasts: () => call<{ broadcasts: Broadcast[] }>("broadcasts"),
  broadcastAdd: (b: { body: string; target: string; inGames: string; at?: number; everyMinutes?: number }) => call<Changed>("broadcasts/add", b),
  broadcastCancel: (id: number) => call<Changed>("broadcasts/cancel", { id }),
  chat: (after: number) => call<{ lines: ChatLine[] }>("chat?after=" + after),
  chatSay: (body: string) => call<Changed>("chat/say", { body }),
  events: () => call<{ events: PlannedEvent[] }>("events"),
  eventAdd: (e: { name: string; coins: number; xp: number; from: number; to: number; repeatDays: number }) => call<Changed>("events/add", e),
  eventCancel: (id: string) => call<Changed>("events/cancel", { id }),
  timeline: (uuid: string) => call<Timeline>("player/timeline?uuid=" + encodeURIComponent(uuid)),
  noteAdd: (uuid: string, note: string) => call<Changed>("player/note", { uuid, note }),
  noteDelete: (id: number) => call<Changed>("player/note/delete", { id }),
  playerTags: (uuid: string) => call<PlayerTags>("player/tags?uuid=" + encodeURIComponent(uuid)),
  playerTag: (uuid: string, key: string, have: boolean) => call<Changed>("player/tag", { uuid, key, have: have ? "yes" : "no" }),
  playerTagsShow: (uuid: string, keys: string[]) => call<Changed>("player/tags/show", { uuid, keys }),
  tagHolders: (key: string) => call<{ players: { uuid: string; name: string }[] }>("tag?key=" + encodeURIComponent(key)),
  gift: (uuid: string, what: "xp" | "cosmetic", value: string, ask: number) => call<Changed>("player/gift", { uuid, what, value, ask }),
  analytics: () => call<Analytics>("analytics?offset=" + -new Date().getTimezoneOffset()),
  maps: () => call<MapsState>("maps"),
  mapNote: (arena: string, note: string) => call<Changed>("maps/note", { arena, note }),
  mapSwitch: (arena: string, on: boolean, ask: number) => call<Changed>("maps/switch", { arena, on: String(on), ask }),
  mapPhotoDelete: (arena: string) => call<Changed>("maps/photo/delete", { arena }),
  mapPhoto: async (arena: string, picture: Blob) => {
    const r = await fetch("/api/maps/photo?arena=" + encodeURIComponent(arena), { method: "POST", headers: { "X-Studio": "1" }, body: picture });
    const out = await r.json().catch(() => ({ error: "The upload was cut off." }));
    if (!r.ok) throw new ApiError(r.status, out.error ?? "The upload did not work.");
    return out as Changed;
  },
  show: (uuid: string, what: Shown, ask: number) => call<Changed>("show", { uuid, ask, ...what }),
  changes: () => call<{ changes: FileChange[] }>("changes"),
  favourites: () => call<{ pages: string[] }>("favourites"),
  favouritesSave: (pages: string[]) => call<{ pages: string[] }>("favourites", { pages }),
  themes: () => call<ThemesState>("themes"),
  themeAdd: (name: string, from: number) => call<Changed>("themes/add", { name, from }),
  themeChange: (t: { id: number; name: string; fromDay: string; untilDay: string }) => call<Changed>("themes/change", t),
  themeUse: (id: number) => call<Changed>("themes/use", { id }),
  themeDelete: (id: number) => call<Changed>("themes/delete", { id }),
  tags: () => call<TagCounts>("tags"),
  cosmetics: () => call<CosmeticsState>("cosmetics"),
  // Sizes go in tenths: the Studio's backend only takes whole numbers.
  cosmeticSave: (id: number, live: boolean, d: MadeData) => call<Changed>("cosmetics/save", { ...d, ...(id ? { id } : {}), live: String(live), about: d.about.join("\n"), bold: String(!!d.bold), layers: d.layers?.map((l) => ({ ...l, size: Math.round(l.size * 10) })) }),
  cosmeticDelete: (id: number) => call<Changed>("cosmetics/delete", { id }),
  releases: () => call<{ releases: Release[] }>("releases"),
  update: (version: string, code: string) => call<Changed>("update", { version, code }),
  restart: (server: string, minutes: number) => call<Changed>("restart", { server, minutes }),
  restartCancel: (server: string) => call<Changed>("restart", { server, cancel: "yes" }),
  plugin: (server: string, action: "remove" | "back", plugin: string, code: string, ask: number) => call<Changed>("plugin", { server, action, plugin, code, ask }),
  answer: (ask: number) => call<{ answered: boolean; done?: boolean; text?: string }>("answer?ask=" + ask),
  economy: () => call<Economy>("economy"),
  games: () => call<Games>("games"),
  session: (action: SessionAction, ask: number) => call<Changed>("session", { action, ask }),
  sessionAnswer: (ask: number) => call<{ answered: boolean; done?: boolean; text?: string }>("session?ask=" + ask),
  moderation: () => call<ModerationState>("moderation"),
  reportHandle: (id: number) => call<Changed>("reports/handle", { id }),
  files: () => call<{ files: FileInfo[]; own: OwnFile[] }>("files"),
  own: (server: string, path: string, action: "make" | "drop") => call<Changed>("own", { server, path, action }),
  backup: () => call<Changed>("backup", {}),
  restore: (uuid: string, file: string, code: string, ask: number) => call<Changed>("backup/restore", { uuid, file, code, ask }),
  pack: () => call<PackState>("pack"),
  packUse: (p: { on: string; required: string; sha1: string; url: string; prompt: string; site: string }) => call<Changed>("pack", p),
  packUpload: async (file: File) => {
    const r = await fetch("/api/pack/upload?name=" + encodeURIComponent(file.name), { method: "POST", headers: { "X-Studio": "1" }, body: file });
    const out = await r.json().catch(() => ({ error: "The upload was cut off." }));
    if (!r.ok) throw new ApiError(r.status, out.error ?? "The upload did not work.");
    return out as { sha1: string; size: number };
  },
  discord: () => call<DiscordState>("discord"),
  discordSave: (config: DiscordConfig) => call<Changed>("discord", config),
  discordDo: (what: "reconnect" | "test-chat" | "test-staff" | "weekly" | "make-roles") => call<Changed>("discord/do", { what }),
  discordLink: (player: string, discord: string) => call<Changed>("discord/link", { player, discord }),
  discordUnlink: (uuid: string) => call<Changed>("discord/unlink", { uuid }),
  applyDecide: (id: number, accept: boolean) => call<Changed>("discord/apply/decide", { id, accept: String(accept) }),
  ticketClose: (id: number) => call<Changed>("discord/ticket/close", { id }),
  nights: () => call<{ nights: Night[]; ready: boolean }>("nights"),
  nightAdd: (n: { title: string; body: string; starts: number; ends: number; tell: string }) => call<Changed>("nights/add", n),
  nightCancel: (id: number) => call<Changed>("nights/cancel", { id }),
  week: () => call<WeekState>("week"),
  weekSave: (w: { on: string; hour: number; times: number; channel: string }) => call<Changed>("week", w),
  weekPick: (game: string) => call<Changed>("week/pick", { game }),
  weekPost: () => call<Changed>("week/post", {}),
  sharing: () => call<SharingState>("sharing"),
  sharingStart: (server: string) => call<Changed>("sharing/start", { server }),
  board: () => call<BoardState>("board"),
  boardSave: (url: string, on: boolean) => call<Changed>("board", { url, on: String(on) }),
  boardKey: () => call<{ key: string }>("board/key", {}),
  history: (path: string) => call<{ versions: Version[] }>("history?path=" + encodeURIComponent(path)),
  version: (path: string, id: number) => call<{ content: string }>(`history/version?path=${encodeURIComponent(path)}&id=${id}`),
  server: (name: string) => call<{ files: ServerFile[] }>("server?name=" + encodeURIComponent(name)),
  audit: () => call<{ entries: AuditRow[] }>("audit"),
};

export function ago(ms: number): string {
  const s = Math.max(0, Math.round(ms / 1000));
  if (s < 60) return s + " s ago";
  if (s < 3600) return Math.round(s / 60) + " min ago";
  if (s < 86400) return Math.round(s / 3600) + " h ago";
  return Math.round(s / 86400) + " d ago";
}
