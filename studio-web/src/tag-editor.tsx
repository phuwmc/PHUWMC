// Making and changing a tag: one players earn (cosmetics.yml, tags: earned) or one staff give (ranks.yml, tags).
import { useState, type ReactNode } from "react";
import { Confirm } from "@/components/ui/alert-dialog";
import { MiniMessage } from "./lib/minimessage";
import { PICTURES } from "./lib/pictures";
import { addEntry, removeEntry, setValue, valueAt, type Path } from "./lib/settings";
import type { SharedFile } from "./lib/shared-file";
import { readDay, type Earned } from "./lib/tag-days";
import { Button, Field, Notice, Panel } from "./ui";

export type How = "staff" | "yearly" | "once" | "easter" | "first" | "streak" | "champion" | "booster";
export type Draft = { id: string; isNew: boolean; how: How; name: string; text: string; colour: string; group: string; icon: string; about: string; from: string; until: string; before: number; after: number; count: number };

const HOWS: [How, string][] = [["yearly", "Playing on certain days, every year"], ["once", "Playing on certain days, one time"], ["easter", "Playing around Easter"], ["first", "Being one of the first players"], ["streak", "Coming online many days in a row"], ["champion", "Being #1 on the leaderboard (one player)"], ["booster", "Boosting your Discord server"], ["staff", "Staff give it by hand"]];
const COLOURS = ["#F2A728", "#E5484D", "#EB8338", "#8DCE70", "#25A65C", "#3CB4DB", "#2F8FE5", "#A56BFF", "#F5A3C7", "#9AA3B8"];
export const fresh = (): Draft => ({ id: "", isNew: true, how: "yearly", name: "", text: "", colour: "#F2A728", group: "Seasonal", icon: "NAME_TAG", about: "", from: "", until: "", before: 9, after: 1, count: 30 });
const isMap = (v: unknown): v is Record<string, any> => !!v && typeof v === "object" && !Array.isArray(v);
const slug = (s: string) => s.toLowerCase().normalize("NFD").replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "").slice(0, 32);

/** A tag as it is in the files now. */
export function draftOf(key: string, cosmetics: any, ranks: any): Draft | null {
  const staff = key.startsWith("special-"), id = key.replace(/^(special|event)-/, ""), t = staff ? ranks?.tags?.[id] : cosmetics?.tags?.earned?.[id];
  if (!isMap(t)) return null;
  const d = { ...fresh(), id, isNew: false, name: String(t.name ?? id) };
  if (staff) {
    const m = /^<(#[0-9a-f]{6})>([^<]*)$/i.exec(String(t.display ?? ""));
    // Words with more than one colour are left as they are written.
    return { ...d, how: "staff", colour: m?.[1] ?? "", text: m?.[2] ?? String(t.display ?? id) };
  }
  const e = t as Earned, from = readDay(e["played-from"]), until = readDay(e["played-until"]);
  const how: How = e["first-players"] ? "first" : e["streak-days"] ? "streak" : e["champion-wins"] ? "champion" : e["discord-booster"] ? "booster" : from?.easter !== undefined ? "easter" : from?.year ? "once" : "yearly";
  return { ...d, how, text: String(t.text ?? d.name), colour: String(t.colour ?? "#FFFFFF"), group: String(t.group ?? ""), icon: String(t.icon ?? "NAME_TAG"), about: String(t.about ?? ""), from: String(e["played-from"] ?? ""), until: String(e["played-until"] ?? ""),
    before: -(from?.easter ?? -9), after: until?.easter ?? 1, count: Number(e["first-players"] ?? e["streak-days"] ?? e["champion-wins"] ?? 30) };
}

const easter = (n: number) => (n === 0 ? "easter" : `easter${n > 0 ? "+" : "-"}${Math.abs(n)}`);
/** The settings that say how it is earned, and only those of this sort. */
export function earning(d: Draft): Record<string, unknown> {
  switch (d.how) {
    case "first": return { "first-players": d.count };
    case "streak": return { "streak-days": d.count };
    case "champion": return { "champion-wins": d.count };
    case "booster": return { "discord-booster": true };
    case "easter": return { "played-from": easter(-d.before), "played-until": easter(d.after) };
    default: return { "played-from": d.from, "played-until": d.until };
  }
}
const SORTS = ["first-players", "streak-days", "champion-wins", "discord-booster", "played-from", "played-until"];

/** What is not right yet, in words; "" when it can be saved. */
export function wrong(d: Draft, taken: string[]): string {
  const id = d.isNew ? slug(d.name) : d.id;
  if (!d.name.trim()) return "Give it a name.";
  if (!id) return "The name needs at least one letter or number.";
  if (d.isNew && taken.includes(id)) return "There is a tag with that name already.";
  if (!d.text.trim()) return "Write what the tag says.";
  if (d.how === "yearly" && (!readDay(d.from) || !readDay(d.until) || readDay(d.from)!.year || readDay(d.until)!.year)) return "Choose the first and the last day.";
  if (d.how === "once" && !readDay(d.from)?.year) return "Choose the first day.";
  if (d.how === "once" && d.until && d.until < d.from) return "The last day is before the first.";
  if (["first", "streak", "champion"].includes(d.how) && !(d.count >= 1)) return "Type a number of 1 or more.";
  return "";
}

/** The text of the file with this tag in it. */
export function saved(d: Draft, text: string): string {
  const id = d.isNew ? slug(d.name) : d.id, staff = d.how === "staff", parent: Path = staff ? ["tags"] : ["tags", "earned"], at = [...parent, id];
  const display = d.colour ? `<${d.colour}>${d.text.trim()}` : d.text.trim();
  if (d.isNew) return addEntry(text, parent, id, staff ? { name: d.name.trim(), display, permissions: [] } : { group: d.group, name: d.name.trim(), text: d.text.trim(), colour: d.colour, icon: d.icon, about: d.about.trim(), ...earning(d) });
  let out = text;
  const put = (key: string, v: unknown) => { const now = valueAt(out, [...at, key]); if (now === v) return; out = now === undefined ? addEntry(out, at, key, v) : setValue(out, [...at, key], v); };
  if (staff) { put("name", d.name.trim()); put("display", display); return out; }
  for (const [k, v] of Object.entries({ group: d.group, name: d.name.trim(), text: d.text.trim(), colour: d.colour, about: d.about.trim() })) put(k, v);
  const want = earning(d);
  for (const [k, v] of Object.entries(want)) put(k, v);
  for (const k of SORTS) if (!(k in want) && valueAt(out, [...at, k]) !== undefined) out = removeEntry(out, [...at, k]);
  return out;
}

const SELECT = "h-9 min-w-0 rounded-md border border-input bg-background px-2 text-foreground";
const MONTHS = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"];
function YearDay({ id, label, value, change }: { id: string; label: string; value: string; change: (v: string) => void }) {
  const d = readDay(value), two = (n: number) => String(n).padStart(2, "0");
  return <fieldset className="m-0 flex gap-2 border-0 p-0"><legend className="mb-1.5 p-0 text-muted-foreground">{label}</legend>
    <select id={id} aria-label={`${label}, day`} value={d?.day ?? ""} onChange={(e) => change(`${two(d?.month || 1)}-${two(Number(e.target.value))}`)} className={SELECT}><option value="" disabled>Day</option>{Array.from({ length: new Date(Date.UTC(2028, d?.month || 1, 0)).getUTCDate() }, (_, i) => <option key={i} value={i + 1}>{i + 1}</option>)}</select>
    <select aria-label={`${label}, month`} value={d?.month ?? ""} onChange={(e) => { const m = Number(e.target.value); change(`${two(m)}-${two(Math.min(d?.day || 1, new Date(Date.UTC(2028, m, 0)).getUTCDate()))}`); }} className={SELECT}><option value="" disabled>Month</option>{MONTHS.map((m, i) => <option key={m} value={i + 1}>{m}</option>)}</select></fieldset>;
}

export function TagEditor({ start, taken, cosmetics, ranks, close }: { start: Draft; taken: string[]; cosmetics: SharedFile; ranks: SharedFile; close: () => void }) {
  const [d, setD] = useState(start);
  const [removing, setRemoving] = useState(false);
  const set = (v: Partial<Draft>) => setD({ ...d, ...v });
  const staff = d.how === "staff", f = staff ? ranks : cosmetics, id = d.isNew ? slug(d.name) : d.id, problem = wrong(d, taken);
  const picture = PICTURES["tag_" + (staff && id === "event" ? "event" : id.replace(/-/g, "_"))];
  const number = (label: string, key: "count" | "before" | "after", hint?: string): ReactNode => <div className="w-40"><Field id={"tag-" + key} label={label} inputMode="numeric" value={String(d[key])} onChange={(e) => set({ [key]: Number(e.target.value.replace(/\D/g, "").slice(0, 7)) })} hint={hint} /></div>;
  if (!f.file) return <Notice tone="warn">Your servers have not shared {staff ? "ranks.yml" : "cosmetics.yml"} yet, so tags can't be changed here. <a href="#/configuration" className="underline">Shared settings</a></Notice>;
  return (
    <Panel title={d.isNew ? "New tag" : `Change ${start.name}`}>
      <form className="flex flex-col gap-5 p-4" onSubmit={(e) => { e.preventDefault(); if (!problem) { f.setText(saved(d, f.text)); close(); } }}>
        <div className="flex flex-wrap items-center gap-x-3 gap-y-2 rounded-md bg-[#0b0d12] px-3 py-2.5 text-[15px] text-white" aria-label="Preview">{picture ? <img src={picture} alt={d.name} style={{ height: 18, imageRendering: "pixelated" }} className="w-auto" /> : <MiniMessage text={d.colour ? `<${d.colour}>${d.text || "Your tag"}` : d.text || "Your tag"} />}<span><MiniMessage text="<#F09A08><bold>PATRON</bold> Alex</#F09A08><gray>:</gray> hello everyone" /></span></div>
        <div className="flex flex-col gap-1.5"><label htmlFor="tag-how" className="text-muted-foreground">How players get it</label>
          <select id="tag-how" value={d.how} disabled={!d.isNew && staff} onChange={(e) => { const how = e.target.value as How; set({ how, from: "", until: "", group: ["yearly", "easter"].includes(how) ? "Seasonal" : how === "booster" ? "Special" : "Rare", count: how === "first" ? 100 : how === "champion" ? 5 : 30 }); }} className={SELECT}>{HOWS.filter(([h]) => d.isNew || h !== "staff" || staff).map(([h, l]) => <option key={h} value={h}>{l}</option>)}</select></div>
        <div className="flex flex-wrap gap-4">
          {d.how === "yearly" && <><YearDay id="tag-from" label="First day" value={d.from} change={(from) => set({ from })} /><YearDay id="tag-until" label="Last day" value={d.until} change={(until) => set({ until })} /></>}
          {d.how === "once" && <><Field id="tag-from" label="First day" type="date" value={d.from} onChange={(e) => set({ from: e.target.value })} /><Field id="tag-until" label="Last day" type="date" value={d.until} onChange={(e) => set({ until: e.target.value })} hint="Empty: until you set one" /></>}
          {d.how === "easter" && <>{number("Days before Easter Sunday", "before")}{number("Days after it", "after")}</>}
          {d.how === "first" && number("How many players", "count")}{d.how === "streak" && number("Days in a row", "count")}{d.how === "champion" && number("Wins at least", "count")}
          {staff && <p className="m-0 text-muted-foreground">You give it to players {d.isNew ? "once it is published: open it on this page, or open the player" : "below"}. In the game: /rank tag add &lt;player&gt; {id || "name"}</p>}
        </div>
        <div className="grid gap-4 sm:grid-cols-2">
          <Field id="tag-name" label="Name" maxLength={40} value={d.name} onChange={(e) => set({ name: e.target.value, ...(d.isNew && (d.text === d.name || !d.text) ? { text: e.target.value } : {}) })} />
          <Field id="tag-text" label="What it says" maxLength={60} value={d.text} onChange={(e) => set({ text: e.target.value })} hint={picture ? "Players with the resource pack see its picture instead." : "There is no picture for it in the resource pack, so everyone sees these words."} />
          {!staff && <Field id="tag-about" label="Description" maxLength={120} value={d.about} onChange={(e) => set({ about: e.target.value })} />}
          {!staff && <div className="flex flex-col gap-1.5"><label htmlFor="tag-group" className="text-muted-foreground">Listed under</label><select id="tag-group" value={d.group} onChange={(e) => set({ group: e.target.value })} className={SELECT}>{[...new Set(["Special", "Seasonal", "Rare", d.group])].filter(Boolean).map((g) => <option key={g}>{g}</option>)}</select></div>}
        </div>
        {(d.colour || !staff) && <div className="flex flex-wrap items-center gap-2"><label htmlFor="tag-colour" className="text-muted-foreground">Colour</label><input id="tag-colour" type="color" value={d.colour} onChange={(e) => set({ colour: e.target.value.toUpperCase() })} className="h-9 w-11 cursor-pointer rounded-md border border-input bg-background p-1" />{COLOURS.map((c) => <button key={c} type="button" aria-label={`Colour ${c}`} onClick={() => set({ colour: c })} className="size-7 cursor-pointer rounded border border-input" style={{ background: c }} />)}</div>}
        <div className="flex flex-wrap items-center gap-2"><Button type="submit" disabled={!!problem}>{d.isNew ? "Add the tag" : "Keep these changes"}</Button><Button type="button" variant="ghost" onClick={close}>Cancel</Button><span className="text-faint">{problem || "Nothing reaches the servers until you publish."}</span>{!d.isNew && <Button type="button" variant="destructive" className="ml-auto" onClick={() => setRemoving(true)}>Delete</Button>}</div>
      </form>
      <Confirm open={removing} onOpenChange={setRemoving} title={`Delete the tag ${start.name}?`} action="Delete" destructive onConfirm={() => { f.setText(removeEntry(f.text, staff ? ["tags", d.id] : ["tags", "earned", d.id])); close(); }}>Once you publish, nobody shows it any more and nobody can earn it. Who has it now has it again if you ever make a tag with the same name.</Confirm>
    </Panel>
  );
}
