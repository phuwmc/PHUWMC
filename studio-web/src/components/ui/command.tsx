import type { ReactNode } from "react";
import { Command } from "cmdk";
import { Search } from "lucide-react";

export type CommandEntry = { id: string; label: string; group: string; words?: string; icon?: ReactNode; run: () => void };

/** The Ctrl K search: type a few letters, press Enter. */
export function CommandMenu({ open, onOpenChange, entries }: { open: boolean; onOpenChange: (open: boolean) => void; entries: CommandEntry[] }) {
  const groups = [...new Set(entries.map((e) => e.group))];
  return (
    <Command.Dialog open={open} onOpenChange={onOpenChange} label="Search the Studio" overlayClassName="fixed inset-0 z-50 bg-black/60"
      contentClassName="fixed top-[15vh] left-1/2 z-50 w-[calc(100%-2rem)] max-w-lg -translate-x-1/2 overflow-hidden rounded-lg border border-input bg-popover shadow-2xl">
      <div className="flex items-center gap-2.5 border-b border-border px-4">
        <Search size={16} aria-hidden="true" className="shrink-0 text-faint" />
        <Command.Input style={{ outline: "none" }} placeholder="Go to a page, a rank or a settings file" className="h-11 w-full border-0 bg-transparent text-sm text-foreground outline-none placeholder:text-faint" />
      </div>
      <Command.List className="max-h-80 overflow-y-auto p-1.5">
        <Command.Empty className="px-3 py-6 text-center text-muted-foreground">Nothing found.</Command.Empty>
        {groups.map((g) => (
          <Command.Group key={g} heading={g} className="[&_[cmdk-group-heading]]:px-2.5 [&_[cmdk-group-heading]]:pt-2.5 [&_[cmdk-group-heading]]:pb-1 [&_[cmdk-group-heading]]:text-[11px] [&_[cmdk-group-heading]]:font-semibold [&_[cmdk-group-heading]]:text-faint">
            {entries.filter((e) => e.group === g).map((e) => (
              <Command.Item key={e.id} value={e.id} keywords={[e.label, e.words ?? ""]} onSelect={() => { onOpenChange(false); e.run(); }}
                className="flex cursor-pointer items-center gap-2.5 rounded-md px-2.5 py-2 text-muted-foreground data-[selected=true]:bg-accent data-[selected=true]:text-accent-foreground">
                {e.icon}{e.label}
              </Command.Item>
            ))}
          </Command.Group>
        ))}
      </Command.List>
    </Command.Dialog>
  );
}
