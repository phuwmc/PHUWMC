// branding.yml: the network's own colours, and where every colour is used.
import { useEffect, useState } from "react";
import { api } from "./api";
import type { PageProps } from "./appearance";
import { everyFile, fileName } from "./configuration";
import { USUAL } from "./lib/brand";
import { uses, type Use } from "./lib/colours";
import { MiniMessage } from "./lib/minimessage";
import { nameOf } from "./lib/settings";
import { fill } from "./richtext";
import { Button, Empty, Panel } from "./ui";
import { example } from "./visual";

const WHERE: Record<string, string> = {
  primary: "Headings, names and the server's name in front of messages", "primary-dark": "Borders and lines", "primary-light": "The end of fades", highlight: "Commands to type", text: "Ordinary text", muted: "Hints", accent: "Coins, rewards and levels",
  success: "It worked", info: "Tips", error: "Something is wrong", background: "Dark background", surface: "Panels",
};
const HEX = /^#[0-9a-f]{6}$/i;
const plain = (s: string) => s.replace(/<[^>]*>/g, "").trim();

/** Every settings file as the servers have it now; what they have not sent is as it ships. */
async function everything(): Promise<{ path: string; text: string; name: string }[]> {
  const ship = await everyFile(), there = new Set((await api.files()).files.map((f) => f.path).filter((p) => !p.startsWith("@")));
  const wanted = [...ship.map((f) => f.path)], out: { path: string; text: string; name: string }[] = [];
  const one = async () => { for (let p = wanted.shift(); p; p = wanted.shift()) { const own = there.has(p) ? await api.file(p).then((f) => f.content).catch(() => null) : null; out.push({ path: p, text: own ?? ship.find((f) => f.path === p)!.text, name: fileName(p) }); } };
  await Promise.all(Array.from({ length: 6 }, one));
  return out.sort((a, b) => a.name.localeCompare(b.name));
}

function Places({ list }: { list: Use[] }) {
  const [all, setAll] = useState(false);
  return (
    <div className="max-h-96 overflow-y-auto border-t border-border bg-background/40">
      {(all ? list : list.slice(0, 40)).map((u, i) => <a key={i} href={"#/" + u.to} className={`block px-4 py-2 text-foreground no-underline hover:bg-accent/40 ${i ? "border-t border-border" : ""}`}><span className="text-muted-foreground">{u.label}</span>{plain(u.text) && <span className="mt-0.5 block truncate rounded bg-[#0b0d12] px-2 py-0.5 text-[14px] text-white"><MiniMessage text={fill(u.text)} word={example} /></span>}</a>)}
      {!all && list.length > 40 && <button type="button" onClick={() => setAll(true)} className="w-full cursor-pointer py-2 text-sidebar-primary hover:underline">Show all {list.length}</button>}
    </div>
  );
}

export function Colours({ y, set }: PageProps) {
  const colours = Object.entries<any>(y.colors ?? {}), fades = Object.keys(y.gradients ?? {});
  const [found, setFound] = useState<Map<string, Use[]> | null>(null);
  const [failed, setFailed] = useState(false);
  const [open, setOpen] = useState("");
  const names = [...colours.map(([k]) => k), ...fades].join(" ");
  useEffect(() => { let live = true; everything().then((files) => live && setFound(uses(files, names.split(" ")))).catch(() => live && setFailed(true)); return () => { live = false; }; }, [names]);
  const count = (k: string) => found?.get(k)?.length ?? 0;
  const show = (k: string) => found && count(k) > 0 && <button type="button" aria-expanded={open === k} onClick={() => setOpen(open === k ? "" : k)} className="cursor-pointer whitespace-nowrap text-sidebar-primary hover:underline">{count(k) === 1 ? "1 place" : `${count(k)} places`}</button>;
  const other = [...(found?.entries() ?? [])].filter(([k]) => k.startsWith("#")).sort((a, b) => b[1].length - a[1].length);
  return (
    <div className="grid items-start gap-5 lg:grid-cols-2">
      <div className="flex min-w-0 flex-col gap-5">
        <Panel title="The network's colours">{colours.map(([k, v], i) => (
          <div key={k} data-colour={k} className={i ? "border-t border-border" : ""}><div className="flex items-center gap-3 px-4 py-2.5">
            <input type="color" id={"c-" + k} value={HEX.test(String(v)) ? String(v) : "#ffffff"} onChange={(e) => set(["colors", k], e.target.value.toUpperCase())} className="h-9 w-11 shrink-0 cursor-pointer rounded-md border border-input bg-background p-1" />
            <label htmlFor={"c-" + k} className="min-w-0 flex-1"><span className="font-medium">{nameOf(k)}</span><span className="block text-muted-foreground">{WHERE[k] ?? ""}</span></label>
            <span className="flex flex-col items-end"><input aria-label={`${nameOf(k)} as a number`} key={String(v)} defaultValue={String(v)} onBlur={(e) => { const c = e.target.value.trim().replace(/^#?/, "#"); if (HEX.test(c)) set(["colors", k], c.toUpperCase()); else e.target.value = String(v); }} onKeyDown={(e) => { if (e.key === "Enter") e.currentTarget.blur(); }} className="h-7 w-20 rounded border border-transparent bg-transparent px-1 text-right text-muted-foreground hover:border-input" />{show(k)}</span>
            {USUAL.colours[k] && USUAL.colours[k].toLowerCase() !== String(v).toLowerCase() && <button type="button" onClick={() => set(["colors", k], USUAL.colours[k])} className="cursor-pointer text-sidebar-primary hover:underline">Usual</button>}
          </div>{open === k && <Places list={found?.get(k) ?? []} />}</div>))}
          {fades.map((k) => <div key={k} data-colour={k} className="border-t border-border"><div className="flex items-center gap-3 px-4 py-2.5"><span className="min-w-0 flex-1 text-[15px]"><MiniMessage text={`<${k}><bold>${nameOf(k)}`} /><span className="block text-muted-foreground">A fade. Its colours are under <a href="#/configuration/branding.yml?gradients" className="underline">all settings</a>.</span></span>{show(k)}</div>{open === k && <Places list={found?.get(k) ?? []} />}</div>)}</Panel>
      </div>
      <div className="flex min-w-0 flex-col gap-5 lg:sticky lg:top-4">
        <Panel title="Preview"><div className="flex flex-col gap-1 rounded-b-lg bg-[#0b0d12] p-4 text-[15px]">
          {["<dark_gray>[<brand>Nano Games</brand>]</dark_gray> <text>Welcome back, <primary>Alex</primary>!", "<dark_gray>[<brand>Nano Games</brand>]</dark_gray> <text>You won <accent>25 coins</accent>.", "<muted>Type <highlight>/game</highlight> to play.", "<success>✔ Saved.", "<info>Tip: hold shift.", "<error>You can't do that here."].map((t) => <div key={t} className="min-h-5 whitespace-pre-wrap"><MiniMessage text={t} /></div>)}</div></Panel>
        <Panel title="Other colours in your settings">
          {failed ? <Empty>The settings could not be read.</Empty> : !found ? <Empty>Looking through every setting…</Empty> : <>
            <p className="m-0 border-b border-border px-4 py-3 text-muted-foreground">These have their own number, so they stay as they are when you change a colour on the left.</p>
            <div className="flex flex-wrap gap-2 p-4">{other.slice(0, 60).map(([k, l]) => <Button key={k} type="button" variant="outline" aria-expanded={open === k} onClick={() => setOpen(open === k ? "" : k)} className="h-8 gap-2 px-2"><span className="size-4 rounded-sm border border-input" style={{ background: k }} />{k}<span className="text-faint">{l.length}</span></Button>)}</div>
            {open.startsWith("#") && <><p className="m-0 px-4 pb-2">{open}</p><Places list={found.get(open) ?? []} /></>}</>}
        </Panel>
      </div>
    </div>
  );
}
