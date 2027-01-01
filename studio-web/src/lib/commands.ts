// The commands of the plugin: what the servers say they have, who may use each, and what the owner made of them (commands.yml, manage).
export type Cmd = { name: string; aliases: string[]; permission: string; open: boolean; module: string; about: string };
export type Own = { name: string; about: string; does: "message" | "menu" | "command"; message: string[]; menu: string; command: string; for: "everyone" | "staff"; enabled: boolean };
export type Manage = { off: string[]; names: Record<string, string[]>; own: Own[] };

/** "name|other names|permission|module|what it does;..." as a server reports it. A permission that everyone has by itself ends in "+". */
export const readList = (text: string | undefined): Cmd[] => (text ?? "").split(";").filter(Boolean).map((l) => { const [name, aliases = "", permission = "", module = "", ...about] = l.split("|"); return { name, aliases: aliases.split(",").filter(Boolean), permission: permission.replace(/\+$/, ""), open: permission.endsWith("+"), module, about: about.join("|") }; });

const strings = (v: unknown): string[] => (Array.isArray(v) ? v.map(String) : v === undefined || v === null || v === "" ? [] : [String(v)]);
export const bare = (s: string) => s.trim().toLowerCase().replace(/^\/+/, "");

export function readManage(y: any): Manage {
  const m = y?.manage ?? {}, map = (v: any): Record<string, any> => (v && typeof v === "object" && !Array.isArray(v) ? v : {});
  return {
    off: strings(m["turned-off"]).map(bare),
    names: Object.fromEntries(Object.entries(map(m["other-names"])).map(([k, v]) => [bare(k), strings(v).map(bare)])),
    own: Object.entries(map(m.own)).filter(([, o]) => o && typeof o === "object").map(([name, o]) => ({ name: bare(name), about: String(o.about ?? ""), does: o.does === "menu" || o.does === "command" ? o.does : "message", message: strings(o.message),
      menu: String(o.menu ?? ""), command: bare(String(o.command ?? "")), for: o.for === "staff" ? "staff" : "everyone", enabled: o.enabled !== false })),
  };
}

/** An own command as the file has it: only what belongs to what it does. */
export const writeOwn = (o: Own) => ({ about: o.about, does: o.does, ...(o.does === "message" ? { message: o.message } : o.does === "menu" ? { menu: o.menu } : { command: o.command }), for: o.for, enabled: o.enabled });

/** Why this can't be the name of a command, or "". */
export function wrongName(name: string, all: Cmd[], m: Manage, except = ""): string {
  const n = bare(name);
  if (!n) return "Give it a name.";
  if (!/^[a-z0-9_-]{1,32}$/.test(n)) return "Only letters, numbers, - and _.";
  if (n === except) return "";
  const has = all.find((c) => c.name === n || c.aliases.includes(n));
  if (has) return `/${n} is ${has.name === n ? "a command" : "another name for /" + has.name} already.`;
  if (Object.values(m.names).some((l) => l.includes(n)) || m.own.some((o) => o.name === n)) return `/${n} is used already.`;
  return "";
}

// Commands that do nearly the same, so that one of them can go.
const ALIKE = [["game", "play", "join"], ["spawn", "lobby", "hub"], ["leave", "lobby"], ["rewards", "daily", "quests", "playtimerewards"], ["cosmetics", "tags", "collection", "wardrobe"], ["team", "party"], ["menu", "help"]];
export const alike = (name: string, all: Cmd[]): string[] => [...new Set(ALIKE.filter((l) => l.includes(name)).flat())].filter((n) => n !== name && all.some((c) => c.name === n));

/** The ranks that may use a permission, highest first; null when the lowest rank has it and so everyone. */
export function ranksWith(y: any, node: string, open = false): string[] | null {
  const ranks: Record<string, any> = y?.ranks ?? {}, lowest = String(y?.["default-rank"] ?? "");
  if (!node) return null;
  const may = (id: string, seen: string[] = []): boolean | undefined => {
    const r = ranks[id];
    if (!r || seen.includes(id)) return undefined;
    const list = strings(r.permissions), fits = (p: string) => p === node || p === "*" || (p.endsWith("*") && node.startsWith(p.slice(0, -1)));
    if (list.some((p) => p.startsWith("-") && fits(p.slice(1)))) return false;
    if (list.some(fits)) return true;
    for (const i of strings(r.inherits)) { const up = may(i, [...seen, id]); if (up !== undefined) return up; }
    return undefined;
  };
  if (open && may(lowest) !== false) return null;
  if (may(lowest)) return null;
  return Object.keys(ranks).filter((id) => may(id)).sort((a, b) => Number(ranks[b].weight ?? 0) - Number(ranks[a].weight ?? 0)).map((id) => String(ranks[id]["display-name"] ?? id).replace(/<[^>]*>/g, ""));
}
