// Whole looks to switch between: colours, tab list, sidebar and server list lines, saved together.
import { useCallback, useEffect, useState, type FormEvent } from "react";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { api, ApiError, type Theme, type ThemesState } from "./api";
import { MiniMessage } from "./lib/minimessage";
import { BrandProvider, readBrand, USUAL, type Brand } from "./lib/brand";
import { setValue } from "./lib/settings";
import { Button, Empty, Field, Notice, Panel, Status } from "./ui";

// Starting points: only the colours differ, everything else is a copy of the look that is on.
const STARTS: [string, Record<string, string>, [string, string][]][] = [
  ["Christmas", { primary: "#E5484D", "primary-dark": "#A8252B", "primary-light": "#FF8A8A", highlight: "#FFD9D9", accent: "#3FB97A" }, [["12-01", "12-31"]]],
  ["Halloween", { primary: "#FF7A1A", "primary-dark": "#B34E08", "primary-light": "#FFA35C", highlight: "#FFD6B8", accent: "#A56BFF" }, [["10-01", "10-31"]]],
  ["Summer", { primary: "#2FB8E6", "primary-dark": "#1A7FA3", "primary-light": "#7FD8F5", highlight: "#CFF1FC", accent: "#FFC93C" }, [["01-01", "02-29"]]],
  ["Easter", { primary: "#7BC96F", "primary-dark": "#4C8F42", "primary-light": "#A9E09F", highlight: "#E0F5DC", accent: "#F5A3C7" }, []],
];
const MONTHS = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"];
const say = (d: string) => `${Number(d.slice(3))} ${MONTHS[Number(d.slice(0, 2)) - 1]}`;
const fail = (e: unknown) => (e instanceof ApiError ? e.message : "Something went wrong.");
const SELECT = "h-9 rounded-md border border-input bg-background px-2 text-foreground";

function Day({ id, label, value, change }: { id: string; label: string; value: string; change: (v: string) => void }) {
  const [m, d] = value ? value.split("-") : ["", ""];
  const most = m ? new Date(Date.UTC(2028, Number(m), 0)).getUTCDate() : 31;
  return (
    <fieldset className="m-0 flex min-w-0 gap-2 border-0 p-0"><legend className="mb-1.5 p-0 text-muted-foreground">{label}</legend>
      <select id={id} aria-label={`${label}, day`} value={d} onChange={(e) => change(`${m || "01"}-${e.target.value}`)} className={SELECT}><option value="" disabled>Day</option>{Array.from({ length: most }, (_, i) => String(i + 1).padStart(2, "0")).map((x) => <option key={x} value={x}>{Number(x)}</option>)}</select>
      <select aria-label={`${label}, month`} value={m} onChange={(e) => { const top = new Date(Date.UTC(2028, Number(e.target.value), 0)).getUTCDate(); change(`${e.target.value}-${String(Math.min(top, Number(d || 1))).padStart(2, "0")}`); }} className={SELECT}><option value="" disabled>Month</option>{MONTHS.map((x, i) => <option key={x} value={String(i + 1).padStart(2, "0")}>{x}</option>)}</select>
    </fieldset>
  );
}

export function Themes() {
  const [s, setS] = useState<ThemesState | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [name, setName] = useState("");
  const [start, setStart] = useState("");
  const load = useCallback(() => api.themes().then(setS).catch((e) => setError(fail(e))), []);
  useEffect(() => { load(); const t = window.setInterval(load, 8000); return () => window.clearInterval(t); }, [load]);
  const act = async (work: () => Promise<{ what: string }>) => { setBusy(true); setError(""); try { toast.success((await work()).what); await load(); return true; } catch (e) { setError(fail(e)); return false; } finally { setBusy(false); } };
  const add = async (e: FormEvent) => {
    e.preventDefault();
    const pick = STARTS.find(([n]) => n === start), title = name.trim() || start;
    const ok = await act(async () => {
      const r = await api.themeAdd(title, 0);
      if (pick) {
        // The copy gets its own colours. Its files are published like any other, but no server reads them.
        const made = (await api.themes()).themes.at(-1)!, path = `@theme-${made.id}/branding.yml`, f = await api.file(path);
        let text = f.content;
        for (const [k, v] of Object.entries(pick[1])) text = setValue(text, ["colors", k], v);
        if (text !== f.content) await api.publish(path, text, f.hash);
      }
      return r;
    });
    if (ok) { setName(""); setStart(""); }
  };
  if (!s) return error ? <Notice>{error}</Notice> : <p className="text-muted-foreground">Loading…</p>;
  return (
    <>
      <p className="m-0 max-w-prose text-muted-foreground">A theme is a whole look: the colours, the tab list, the sidebar and the lines in the server list. Change a theme as long as you like, then switch it on for everyone with one tap, or let it come and go by itself on the days you choose.</p>
      {error && <Notice>{error}</Notice>}
      {!s.ready && <Notice tone="warn">Your servers have not shared these files yet. <a href="#/configuration" className="underline">Switch on shared settings</a> first.</Notice>}
      {s.ready && !s.themes.some((t) => t.on) && s.themes.length > 0 && <Notice tone="warn">What players see now is not saved as a theme. When you switch to another one, it is kept as a theme by itself.</Notice>}
      <div className="grid items-start gap-4 lg:grid-cols-2">{s.themes.map((t) => <Card key={t.id} t={t} busy={busy} act={act} />)}</div>
      {s.ready && s.themes.length === 0 && <Panel><Empty>No themes yet. Save the look you have now, and start one for Christmas or Halloween.</Empty></Panel>}
      {s.ready && <Panel title="New theme">
        <form onSubmit={add} className="flex flex-col gap-4 p-4">
          <div role="group" aria-label="Start from" className="flex flex-wrap gap-2">{["", ...STARTS.map(([n]) => n)].map((n) => <button key={n} type="button" aria-pressed={start === n} onClick={() => setStart(n)} className={`flex cursor-pointer items-center gap-2 rounded-md border px-3 py-1.5 ${start === n ? "border-ring bg-accent text-foreground" : "border-input text-muted-foreground hover:text-foreground"}`}>
            {n && <span className="flex">{[STARTS.find(([x]) => x === n)![1].primary, STARTS.find(([x]) => x === n)![1].accent].map((c) => <span key={c} className="size-3" style={{ background: c }} />)}</span>}{n || "The look that is on now"}</button>)}</div>
          <div className="flex flex-wrap items-end gap-3"><div className="min-w-48 flex-1"><Field id="t-name" label="Name" placeholder={start || "Normal"} value={name} maxLength={60} onChange={(e) => setName(e.target.value)} required={!start} /></div><Button type="submit" className="h-9" disabled={busy || (!name.trim() && !start)}>Save as a theme</Button></div>
          <p className="m-0 text-faint">It is a copy of what is on now{start ? `, with ${start} colours` : ""}. Nothing changes for players until you switch it on.</p>
        </form></Panel>}
    </>
  );
}

function Card({ t, busy, act }: { t: Theme; busy: boolean; act: (work: () => Promise<{ what: string }>) => Promise<boolean> }) {
  const [brand, setBrand] = useState<Brand>(USUAL);
  const [open, setOpen] = useState(false);
  const [asking, setAsking] = useState<"" | "use" | "delete">("");
  const [d, setD] = useState({ name: t.name, fromDay: t.fromDay, untilDay: t.untilDay });
  useEffect(() => { api.file(`@theme-${t.id}/branding.yml`).then((f) => setBrand(readBrand(f.content))).catch(() => {}); }, [t.id]);
  return (
    <section aria-label={t.name} className="flex min-w-0 flex-col gap-3 rounded-lg border border-border bg-card p-4">
      <div className="flex items-center gap-3"><h2 className="m-0 min-w-0 flex-1 truncate text-sm font-semibold">{t.name}</h2>{t.on ? <Status tone="good">On now</Status> : t.due ? <Status tone="warn" busy>Its days are now</Status> : null}</div>
      <BrandProvider brand={brand}><div className="rounded-md bg-[#0b0d12] px-3 py-2.5 text-[15px] text-white"><MiniMessage text="<brand><bold>Nano Games</bold></brand> <text>You won <accent>25 coins</accent>. <muted>Try <highlight>/games" /></div></BrandProvider>
      <p className="m-0 text-muted-foreground">{t.fromDay ? `By itself from ${say(t.fromDay)} to ${say(t.untilDay)}, every year. Your usual look comes back after.` : "Switched on by hand."}</p>
      {open && <form className="flex flex-col gap-3 border-t border-border pt-3" onSubmit={async (e) => { e.preventDefault(); if (await act(() => api.themeChange({ id: t.id, ...d }))) setOpen(false); }}>
        <Field id={`t-name-${t.id}`} label="Name" value={d.name} maxLength={60} onChange={(e) => setD({ ...d, name: e.target.value })} required />
        <div className="flex flex-wrap gap-4"><Day id={`t-from-${t.id}`} label="First day" value={d.fromDay} change={(v) => setD({ ...d, fromDay: v })} /><Day id={`t-until-${t.id}`} label="Last day" value={d.untilDay} change={(v) => setD({ ...d, untilDay: v })} /></div>
        <div className="flex flex-wrap gap-2">{STARTS.filter(([, , days]) => days.length > 0).map(([n, , [days]]) => <Button key={n} type="button" variant="ghost" onClick={() => setD({ ...d, fromDay: days[0], untilDay: days[1] })}>{n} days</Button>)}{d.fromDay && <Button type="button" variant="ghost" onClick={() => setD({ ...d, fromDay: "", untilDay: "" })}>No dates</Button>}</div>
        <div className="flex gap-2"><Button type="submit" disabled={busy || !!d.fromDay !== !!d.untilDay}>Save</Button><Button type="button" variant="destructive" className="ml-auto" disabled={busy} onClick={() => setAsking("delete")}>Delete</Button></div>
      </form>}
      <div className="flex flex-wrap gap-2"><Button disabled={busy || t.on} onClick={() => setAsking("use")}>{t.on ? "On now" : "Switch on"}</Button><a href={`#/appearance/@theme-${t.id}/`} className="inline-flex h-8 items-center rounded-md border border-input px-3 text-foreground no-underline hover:bg-accent">Change it</a><Button variant="ghost" aria-expanded={open} onClick={() => { setD({ name: t.name, fromDay: t.fromDay, untilDay: t.untilDay }); setOpen(!open); }}>Name and dates</Button></div>
      <Confirm open={asking === "use"} onOpenChange={(o) => !o && setAsking("")} title={`Switch on ${t.name}?`} action="Switch it on" onConfirm={() => act(() => api.themeUse(t.id))}>Every player sees it within seconds. What is on now is kept, so you can go back.</Confirm>
      <Confirm open={asking === "delete"} onOpenChange={(o) => !o && setAsking("")} title={`Delete ${t.name}?`} action="Delete for good" destructive onConfirm={() => act(() => api.themeDelete(t.id))}>What players see now does not change.</Confirm>
    </section>
  );
}
