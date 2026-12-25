// Choosing one of Minecraft's sounds by name. To hear one it is played to you in the game: the sounds themselves are
// Mojang's, so the Studio has no copies of them.
import { Search } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import { ShowButton } from "./show";
import { Button } from "./ui";

const FIRST = ["ui.button.click", "entity.experience_orb.pickup", "entity.player.levelup", "block.note_block.pling", "block.note_block.bell", "block.note_block.chime", "block.note_block.bass", "entity.villager.yes", "entity.villager.no",
  "ui.toast.challenge_complete", "entity.firework_rocket.launch", "entity.firework_rocket.twinkle", "block.amethyst_block.chime", "block.beacon.activate", "entity.ender_dragon.growl", "block.anvil.land", "entity.item.pickup", "block.chest.open"];
// What people type, for what Minecraft calls it.
const ALSO: Record<string, string> = { ding: "pling bell chime experience_orb", coin: "experience_orb pling", win: "levelup challenge_complete firework", lose: "villager.no bass", scary: "warden cave ghast elder_guardian sculk", bang: "explode anvil", click: "ui.button.click lever", magic: "enchant illusioner amethyst", music: "note_block music", door: "door piston" };
const plain = (s: string) => s.replace(/^minecraft:/, "");
const words = (s: string) => { const t = plain(s).split("."); return (t[0] === "ui" || t[0] === "music" ? t : t.slice(1)).join(" ").replace(/_/g, " "); };

export const isSound = (key: string, value: unknown) => typeof value === "string" && (/sound/i.test(key) || /^(minecraft:)?(block|entity|ui|item|music|ambient|event)\.[a-z0-9_.]+$/.test(value));

export function SoundPicker({ id, value, change, volume, pitch }: { id: string; value: string; change: (v: string) => void; volume?: number; pitch?: number }) {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [all, setAll] = useState<string[]>([]);
  useEffect(() => { if (open && all.length === 0) import("./lib/sounds.json").then((m) => setAll(m.default as string[])); }, [open, all.length]);
  const hits = useMemo(() => {
    const typed = query.toLowerCase().split(/\s+/).filter(Boolean);
    if (typed.length === 0) return FIRST;
    const one = (s: string, w: string) => s.includes(w.replace(/ /g, "_")) || (ALSO[w] ?? "").split(" ").some((a) => a && s.includes(a));
    return all.filter((s) => typed.every((w) => one(s, w)));
  }, [all, query]);
  const what = (sound: string) => () => ({ kind: "sound" as const, sound, volume: String(volume ?? 1), pitch: String(pitch ?? 1) });
  return (
    <div className="flex w-full min-w-0 max-w-xl flex-col gap-2">
      <div className="flex items-center gap-2">
        <input id={id} value={value} onChange={(e) => change(e.target.value)} placeholder="No sound" className="h-9 min-w-0 flex-1 rounded-md border border-input bg-background px-3 text-foreground placeholder:text-faint" />
        {value && <ShowButton small label="Play it to me in the game" what={what(value)} />}
        <Button type="button" variant="outline" className="h-9" aria-expanded={open} onClick={() => setOpen(!open)}>{open ? "Close" : "Choose"}</Button>
      </div>
      {open && (
        <div className="rounded-md border border-input bg-background">
          <label className="flex items-center gap-2 border-b border-border px-3"><Search size={14} aria-hidden="true" className="text-faint" /><input aria-label="Search the sounds" value={query} onChange={(e) => setQuery(e.target.value)} placeholder="bell, level up, scary…" className="h-9 w-full border-0 bg-transparent text-foreground outline-none placeholder:text-faint" /></label>
          <div className="max-h-64 overflow-y-auto">
            {hits.slice(0, 80).map((s) => (
              <div key={s} className={`flex items-center gap-2 px-1.5 py-0.5 ${plain(value) === s ? "bg-accent" : ""}`}>
                <button type="button" onClick={() => { change(value.startsWith("minecraft:") ? "minecraft:" + s : s); setOpen(false); }} className="min-w-0 flex-1 cursor-pointer rounded px-1.5 py-1 text-left hover:bg-accent/60"><span className="block first-letter:uppercase">{words(s)}</span><span className="block truncate text-faint">{s}</span></button>
                <ShowButton small label={`Play ${words(s)} to me in the game`} what={what(s)} />
              </div>
            ))}
            {hits.length === 0 && <p className="m-0 px-3 py-4 text-muted-foreground">{all.length ? "No sound is called that." : "Loading…"}</p>}
            {hits.length > 80 && <p className="m-0 px-3 py-2 text-faint">The first 80 of {hits.length}. Type another word.</p>}
          </div>
          {!query && <p className="m-0 border-t border-border px-3 py-2 text-faint">Often used. Type to search all of Minecraft's sounds.</p>}
        </div>
      )}
    </div>
  );
}
