// What a change did, in words, and taking it back.
import { Undo2 } from "lucide-react";
import { useCallback, useEffect, useMemo, useState } from "react";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { ago, api, ApiError, type FileChange } from "./api";
import { fileName, ownerOf } from "./configuration";
import { MiniMessage } from "./lib/minimessage";
import { differences, takeBack, type Difference } from "./lib/settings";
import { Button, Empty, Notice, Panel } from "./ui";

const HEX = /^#[0-9a-f]{6}$/i;
function Value({ v }: { v: unknown }) {
  if (v === undefined) return <span className="text-faint">not there</span>;
  if (typeof v === "boolean") return <>{v ? "on" : "off"}</>;
  if (Array.isArray(v) || (v && typeof v === "object")) return <span className="line-clamp-4 break-words whitespace-pre-wrap">{Array.isArray(v) ? v.map((x) => (x && typeof x === "object" ? JSON.stringify(x) : String(x))).join("\n") || "empty" : JSON.stringify(v)}</span>;
  const s = String(v ?? "");
  if (HEX.test(s)) return <span className="inline-flex items-center gap-1.5"><span className="size-3 rounded-sm border border-input" style={{ background: s }} />{s}</span>;
  return s === "" ? <span className="text-faint">empty</span> : s.includes("<") ? <span className="line-clamp-4 break-words"><MiniMessage text={s} /></span> : <span className="break-words">{s}</span>;
}

export function Differences({ list, undo }: { list: Difference[]; undo?: (d: Difference) => void }) {
  const [all, setAll] = useState(false);
  if (list.length === 0) return <p className="m-0 text-muted-foreground">Only comments or the layout of the file.</p>;
  return (
    <ul className="m-0 flex list-none flex-col gap-2.5 p-0">
      {(all ? list : list.slice(0, 12)).map((d) => (
        <li key={JSON.stringify(d.path)} className="min-w-0">
          <div className="flex items-start gap-2"><span className="min-w-0 flex-1 font-medium">{d.name}</span>{undo && <button type="button" onClick={() => undo(d)} className="cursor-pointer text-sidebar-primary hover:underline">Undo</button>}</div>
          <div className="grid gap-x-3 sm:grid-cols-[1fr_auto_1fr]"><div className="min-w-0 text-muted-foreground"><Value v={d.from} /></div><span aria-label="became" className="text-faint">→</span><div className="min-w-0"><Value v={d.to} /></div></div>
        </li>
      ))}
      {!all && list.length > 12 && <li><button type="button" onClick={() => setAll(true)} className="cursor-pointer text-sidebar-primary hover:underline">Show {list.length - 12} more</button></li>}
    </ul>
  );
}

const from = (o: string) => (o === "studio" ? "the Studio" : o);

/** One change that was published. Opened, it says what changed; Undo takes back this one and leaves later changes alone. */
export function ChangeRow({ c, first, done, name = true }: { c: FileChange; first: boolean; done: () => void; name?: boolean }) {
  const [open, setOpen] = useState(false);
  const [texts, setTexts] = useState<[string, string] | null>(null);
  const [error, setError] = useState("");
  const [asking, setAsking] = useState(false);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    if (!open || texts) return;
    Promise.all([api.version(c.path, c.id), c.next ? api.version(c.path, c.next) : api.file(c.path)]).then(([a, b]) => setTexts([a.content, b.content])).catch((e) => setError(e instanceof ApiError ? e.message : "Could not load it."));
  }, [open, texts, c]);
  const list = useMemo(() => (texts ? differences(...texts) : []), [texts]);
  const undo = async () => {
    if (!texts) return;
    setBusy(true); setError("");
    try {
      const now = await api.file(c.path), back = takeBack(now.content, ...texts);
      if (back === null) { setError("Something in this change was changed again later, so it can't be taken back on its own. Open the file and choose an earlier version there."); return; }
      await api.publish(c.path, back, now.hash);
      toast.success(`${fileName(c.path)}: undone, and sent to the servers`);
      done();
    } catch (e) { setError(e instanceof ApiError ? e.message : "Something went wrong."); } finally { setBusy(false); }
  };
  return (
    <div className={first ? "" : "border-t border-border"}>
      <button type="button" aria-expanded={open} onClick={() => setOpen(!open)} className="flex w-full cursor-pointer flex-wrap items-center gap-x-3 px-4 py-2.5 text-left hover:bg-accent/40">
        {name && <span className="font-medium">{fileName(c.path)}{ownerOf(c.path) && <span className="text-muted-foreground"> on {ownerOf(c.path)}</span>}</span>}<span className={`flex-1 ${name ? "text-muted-foreground" : ""}`}>{ago(Date.now() - c.time)}, from {from(c.origin)}</span><span className="text-sidebar-primary">{open ? "Close" : "What changed"}</span>
      </button>
      {open && <div className="flex flex-col gap-3 px-4 pb-4">
        {error && <Notice>{error}</Notice>}
        {!texts ? !error && <p className="m-0 text-muted-foreground">Loading…</p> : <><Differences list={list} /><div className="flex flex-wrap gap-2"><Button variant="outline" disabled={busy} onClick={() => setAsking(true)}><Undo2 size={14} />Undo this change</Button><Button variant="ghost" onClick={() => { window.location.hash = "/configuration/" + c.path; }}>Open the file</Button></div></>}
      </div>}
      <Confirm open={asking} onOpenChange={setAsking} title="Undo this change?" action="Undo it now" onConfirm={undo}>These settings go back to what they were, on the servers too. Anything changed since then stays. You can undo the undo.</Confirm>
    </div>
  );
}

export function useChanges() {
  const [list, setList] = useState<FileChange[] | null>(null);
  const load = useCallback(() => { api.changes().then((r) => setList(r.changes)).catch(() => setList([])); }, []);
  useEffect(load, [load]);
  return { list, load };
}

export function RecentChanges() {
  const { list, load } = useChanges();
  return <Panel title="Settings changed lately">{!list ? <Empty>Loading…</Empty> : list.length === 0 ? <Empty>Nothing has been changed yet.</Empty> : list.slice(0, 15).map((c, i) => <ChangeRow key={c.path + c.id} c={c} first={i === 0} done={load} />)}</Panel>;
}
