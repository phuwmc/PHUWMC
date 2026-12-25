import { useMemo, useState, type ReactNode } from "react";
import { Command } from "cmdk";
import { Search } from "lucide-react";

export type CommandEntry = { id: string; label: string; group: string; words?: string; note?: string; icon?: ReactNode; run: () => void };

/** Every typed word has to be in the name or its keywords. Loose matching put half the settings files under "guest". */
function score(_id: string, search: string, keywords: string[] = []): number {
  const name = (keywords[0] ?? "").toLowerCase();
  const all = keywords.join(" ").toLowerCase();
  const typed = search.trim().toLowerCase();
  if (!typed.split(/\s+/).every((w) => all.includes(w))) return 0;
  return name === typed ? 1 : name.startsWith(typed) ? 0.8 : name.includes(typed) ? 0.6 : 0.3;
}

/** The Ctrl K search: type a few letters, press Enter. */
export function CommandMenu({ open, onOpenChange, entries: fixed, find }: { open: boolean; onOpenChange: (open: boolean) => void; entries: CommandEntry[]; find?: (query: string) => CommandEntry[] }) {
  const [query, setQuery] = useState("");
  // What is found by meaning goes with the typed words, so the filter below keeps it.
  const entries = useMemo(() => {
    const typed = query.trim().toLowerCase(), found = typed.length > 1 && find ? find(query).map((e) => ({ ...e, words: query })) : [];
    // A page, a rank or a file that is called what was typed comes before everything that only has to do with it.
    const called = typed.length > 1 ? fixed.filter((e) => e.label.toLowerCase().startsWith(typed)) : [];
    return [...called, ...found, ...fixed.filter((e) => !called.includes(e))];
  }, [query, find, fixed]);
  const groups = [...new Set(entries.map((e) => e.group))];
  return (
    <Command.Dialog filter={score} open={open} onOpenChange={(o) => { onOpenChange(o); if (!o) setQuery(""); }} label="Search the Studio" overlayClassName="fixed inset-0 z-50 bg-black/60"
      contentClassName="fixed top-[15vh] left-1/2 z-50 w-[calc(100%-2rem)] max-w-lg -translate-x-1/2 overflow-hidden rounded-lg border border-input bg-popover shadow-2xl">
      <div className="flex items-center gap-2.5 border-b border-border px-4">
        <Search size={16} aria-hidden="true" className="shrink-0 text-faint" />
        <Command.Input value={query} onValueChange={setQuery} style={{ outline: "none" }} placeholder="What do you want to change?" className="h-11 w-full border-0 bg-transparent text-sm text-foreground outline-none placeholder:text-faint" />
      </div>
      <Command.List className="max-h-80 overflow-y-auto p-1.5">
        <Command.Empty className="px-3 py-6 text-center text-muted-foreground">Nothing found.</Command.Empty>
        {groups.map((g) => (
          <Command.Group key={g} heading={g} className="[&_[cmdk-group-heading]]:px-2.5 [&_[cmdk-group-heading]]:pt-2.5 [&_[cmdk-group-heading]]:pb-1 [&_[cmdk-group-heading]]:text-[11px] [&_[cmdk-group-heading]]:font-semibold [&_[cmdk-group-heading]]:text-faint">
            {entries.filter((e) => e.group === g).map((e) => (
              <Command.Item key={e.id} value={e.id} keywords={[e.label, e.words ?? ""]} onSelect={() => { onOpenChange(false); setQuery(""); e.run(); }}
                className="flex cursor-pointer items-center gap-2.5 rounded-md px-2.5 py-2 text-muted-foreground data-[selected=true]:bg-accent data-[selected=true]:text-accent-foreground">
                {e.icon}<span className="min-w-0"><span className="block">{e.label}</span>{e.note && <span className="line-clamp-1 block text-xs text-faint">{e.note}</span>}</span>
              </Command.Item>
            ))}
          </Command.Group>
        ))}
      </Command.List>
    </Command.Dialog>
  );
}
