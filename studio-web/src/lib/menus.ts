// Where the buttons of a menu (menus.yml) are, and how one is moved.
import { putValue, type Path } from "./settings.ts";

const strings = (v: unknown): string[] => (Array.isArray(v) ? v.map(String) : v === undefined || v === null ? [] : [String(v)]);
/** slot: 13, or slots: [10, 11, "19-25"]. */
export const slotsOf = (item: any): number[] => strings(item?.slots !== undefined ? item.slots : item?.slot).flatMap((s) => { const m = /^(\d+)-(\d+)$/.exec(s.trim()); return m ? Array.from({ length: Math.min(54, Number(m[2]) - Number(m[1]) + 1) }, (_, i) => Number(m[1]) + i) : [Number(s)]; }).filter((n) => Number.isInteger(n) && n >= 0 && n < 54);

export const itemsOf = (menu: any): [string, any][] => Object.entries<any>(menu?.items ?? {}).filter(([, i]) => i && typeof i === "object");
/** What is seen in each place; where two have the same one, the first. */
export function places(menu: any): Map<number, string> {
  const m = new Map<number, string>();
  itemsOf(menu).forEach(([k, i]) => slotsOf(i).forEach((s) => { if (!m.has(s)) m.set(s, k); }));
  return m;
}

/** Every button on a place. Two can share one: ON shows while a setting is on, OFF while it is not. */
export const allAt = (menu: any, slot: number): string[] => itemsOf(menu).filter(([, i]) => slotsOf(i).includes(slot)).map(([k]) => k);

/** The file with one button in another place. Whatever is there comes to where this one was. from: null for one without a place. */
export function moveItem(text: string, id: string, menu: any, item: string, from: number | null, to: number): string {
  if (from === to) return text;
  const at = (k: string): Path => ["menus", id, "items", k], other = places(menu).get(to);
  const put = (t: string, k: string, was: number | null, is: number): string => {
    const i = menu.items[k];
    if (i.slots === undefined) return putValue(t, [...at(k), "slot"], is);
    const all = slotsOf(i), next = was === null ? [...all, is] : all.map((s) => (s === was ? is : s));
    return putValue(t, [...at(k), "slots"], [...new Set(next)].sort((a, b) => a - b));
  };
  if (other === item) return text;
  // ON and OFF share a place, so they go together.
  const with_ = (k: string, slot: number) => menu.items[k].slots !== undefined ? [k] : [k, ...allAt(menu, slot).filter((o) => o !== k && menu.items[o].slots === undefined)];
  let t = text;
  for (const k of from === null ? [item] : with_(item, from)) t = put(t, k, from, to);
  if (other && from !== null) for (const k of with_(other, to)) t = put(t, k, to, from);
  return t;
}

/** The first empty place, from the second row's middle on. */
export function freePlace(menu: any, rows: number): number {
  const taken = places(menu), all = Array.from({ length: rows * 9 }, (_, i) => i);
  return [...all.filter((s) => s > 9 && s < (rows - 1) * 9 && s % 9 > 0 && s % 9 < 8), ...all].find((s) => !taken.has(s)) ?? -1;
}
export const newName = (menu: any, like: string) => { let n = 1, k = like; while (menu?.items?.[k] !== undefined) k = `${like}-${++n}`; return k; };

/** What a click can do (the top of menus.yml), in words. "": nothing comes after it. */
export const ACTIONS: [string, string, string][] = [["menu", "Opens another menu", "menu"], ["command", "Runs a command and closes", "command"], ["run", "Runs a command, menu stays open", "command"], ["toggle", "Switches a setting of the player", "sidebar, bossbar, music…"], ["message", "Shows a message", "text"], ["ask", "Asks for words, then runs a command", "Question | command {input}"], ["confirm", "Asks if they are sure, then runs a command", "Question | command"], ["suggest", "Puts a command in chat", "command"], ["back", "Goes back", ""], ["close", "Closes the menu", ""], ["refresh", "Shows the newest values", ""], ["module", "Turns a part of the plugin on, off or reloads it (admins)", "toggle minigames"]];
export const readAction = (s: string): [string, string] => { const m = /^\s*(\S*)\s?(.*)$/s.exec(s)!; return [m[1].toLowerCase(), m[2]]; };
export const writeAction = ([a, b]: [string, string]) => (ACTIONS.find((x) => x[0] === a)?.[2] === "" ? a : `${a} ${b}`.trim());
