// When a tag of cosmetics.yml (tags.earned) can be earned, in words, and whether that is now. The days are read as the
// plugin reads them (its class EventTag): "2026-12-31", "12-31" for every year, or "easter-7".

export type Earned = {
  "first-players"?: number; "played-from"?: string; "played-until"?: string; "streak-days"?: number; "champion-wins"?: number; "discord-booster"?: boolean;
};
type Day = { year: number; month: number; day: number; easter?: number };

const MONTHS = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"];

export function readDay(text: unknown): Day | null {
  const t = String(text ?? "").toLowerCase().replace(/ /g, "");
  const e = /^easter(?:([+-]\d{1,2}))?$/.exec(t);
  if (e) return { year: 0, month: 0, day: 0, easter: Number(e[1] ?? 0) };
  const d = /^(?:(\d{4})-)?(\d{1,2})-(\d{1,2})$/.exec(t);
  return d ? { year: Number(d[1] ?? 0), month: Number(d[2]), day: Number(d[3]) } : null;
}

const pad = (y: number, m: number, d: number) => `${y}-${String(m).padStart(2, "0")}-${String(d).padStart(2, "0")}`;

function easterSunday(y: number): [number, number] {
  const f = Math.floor, a = y % 19, b = f(y / 100), c = y % 100, h = (19 * a + b - f(b / 4) - f((b - f((b + 8) / 25) + 1) / 3) + 15) % 30, l = (32 + 2 * (b % 4) + 2 * f(c / 4) - h - (c % 4)) % 7;
  const n = h + l - 7 * f((a + 11 * h + 22 * l) / 451) + 114;
  return [f(n / 31), (n % 31) + 1];
}

/** The day in a year, as 2026-12-31. */
export function dayIn(d: Day, year: number): string {
  if (d.easter !== undefined) {
    const [m, day] = easterSunday(year), t = new Date(Date.UTC(year, m - 1, day + d.easter));
    return pad(t.getUTCFullYear(), t.getUTCMonth() + 1, t.getUTCDate());
  }
  const y = d.year || year;
  return pad(y, d.month, Math.min(d.day, new Date(Date.UTC(y, d.month, 0)).getUTCDate()));
}

function words(d: Day): string {
  if (d.easter !== undefined) {
    const n = Math.abs(d.easter);
    return n === 0 ? "Easter Sunday" : d.easter === 1 ? "Easter Monday" : `${n} ${n === 1 ? "day" : "days"} ${d.easter < 0 ? "before" : "after"} Easter Sunday`;
  }
  // 29 February stands for the end of the month.
  return d.month === 2 && d.day === 29 ? "the end of February" : `${d.day} ${MONTHS[d.month - 1]}${d.year ? " " + d.year : ""}`;
}

export function when(t: Earned): string {
  if (t["first-players"]) return `The first ${t["first-players"]} players to join`;
  if (t["streak-days"]) return `${t["streak-days"]} days in a row. Lost when they miss a day`;
  if (t["champion-wins"]) return `The most wins in a game, at least ${t["champion-wins"]}. Lost when someone passes them`;
  if (t["discord-booster"]) return "Given by the Discord bot while they boost, once their account is linked";
  const from = readDay(t["played-from"]), until = readDay(t["played-until"]);
  if (!from) return "";
  if (!until) return `Since ${words(from)}, until you set an end`;
  return `${capital(words(from))} to ${words(until)}${from.year ? "" : ", every year"}`;
}
const capital = (s: string) => s.charAt(0).toUpperCase() + s.slice(1);

/** Whether someone who plays today earns it. Undefined for tags that are not about days. today: 2026-12-31. */
export function onDay(t: Earned, today: string): boolean | undefined {
  const from = readDay(t["played-from"]), until = readDay(t["played-until"]);
  if (!from) return undefined;
  let y = Number(today.slice(0, 4));
  if (!from.year && dayIn(from, y) > today) y--;
  const start = dayIn(from, y);
  let end = until && dayIn(until, y);
  if (until && end! < start) end = dayIn(until, y + 1); // over New Year
  return today >= start && (!end || today <= end);
}

export function isOn(t: Earned, zone: string): boolean | undefined {
  let today: string;
  try {
    today = new Intl.DateTimeFormat("en-CA", { timeZone: zone, year: "numeric", month: "2-digit", day: "2-digit" }).format(new Date());
  } catch {
    today = new Intl.DateTimeFormat("en-CA", { timeZone: "Australia/Brisbane", year: "numeric", month: "2-digit", day: "2-digit" }).format(new Date());
  }
  return onDay(t, today);
}
