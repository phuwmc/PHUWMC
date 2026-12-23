import { useEffect, useState, type FormEvent } from "react";
import { api, ApiError, type Todo, type TodoStatus } from "./api";
import { Confirm } from "@/components/ui/alert-dialog";
import { Button, Empty, Field, Notice, Panel } from "./ui";

const STATUS: Record<TodoStatus, string> = { doing: "In progress", todo: "To do", idea: "Idea", done: "Done" };
const LOOK: Record<TodoStatus, string> = { doing: "text-sidebar-primary", todo: "text-foreground", idea: "text-muted-foreground", done: "text-faint" };
const SECTIONS: { title: string; holds: TodoStatus[]; empty: string }[] = [
  { title: "Now", holds: ["doing", "todo"], empty: "Nothing to do right now." },
  { title: "Future projects", holds: ["idea"], empty: "No ideas saved yet." },
  { title: "Done", holds: ["done"], empty: "Finished items collect here." },
];

export function TodoPage() {
  const [items, setItems] = useState<Todo[] | null>(null);
  const [title, setTitle] = useState("");
  const [status, setStatus] = useState<TodoStatus>("todo");
  const [open, setOpen] = useState<Todo | null>(null);
  const [deleting, setDeleting] = useState<Todo | null>(null);
  const [error, setError] = useState("");

  const load = () => api.todo().then((r) => setItems(r.items));
  const act = async (work: () => Promise<unknown>) => {
    setError("");
    try { await work(); await load(); return true; } catch (e) { setError(e instanceof ApiError ? e.message : "Something went wrong."); return false; }
  };
  useEffect(() => { act(async () => {}); }, []);

  const add = async (e: FormEvent) => { e.preventDefault(); if (await act(() => api.todoSave({ title, note: "", status }))) setTitle(""); };
  const save = async (e: FormEvent) => { e.preventDefault(); if (open && await act(() => api.todoSave({ id: open.id, title: open.title, note: open.note ?? "", status: open.status }))) setOpen(null); };

  return (
    <>
      <h1 className="m-0 text-xl font-semibold">To-do and future projects</h1>
      <form onSubmit={add} className="flex flex-wrap items-end gap-2">
        <div className="min-w-56 flex-1"><Field id="new-title" label="Add a job or an idea" value={title} onChange={(e) => setTitle(e.target.value)} maxLength={200} required /></div>
        <Choose id="new-status" value={status} onChange={setStatus} />
        <Button type="submit" className="h-9">Add</Button>
      </form>
      {error && <Notice>{error}</Notice>}
      <Confirm open={deleting !== null} onOpenChange={(o) => !o && setDeleting(null)} title="Delete this item?" action="Delete" destructive
        onConfirm={() => { const d = deleting; if (d) act(() => api.todoDelete(d.id)).then((ok) => ok && setOpen(null)); }}>“{deleting?.title}” is removed from the list for good.</Confirm>
      {!items ? !error && <p className="text-muted-foreground">Loading…</p> : SECTIONS.map((s) => {
        const rows = items.filter((i) => s.holds.includes(i.status)).sort((a, b) => s.holds.indexOf(a.status) - s.holds.indexOf(b.status));
        return (
          <Panel key={s.title} title={s.title}>
            {rows.length === 0 ? <Empty>{s.empty}</Empty> : rows.map((i, n) => (
              <div key={i.id} className={n > 0 ? "border-t border-border" : ""}>
                {open?.id === i.id ? (
                  <form onSubmit={save} className="flex flex-col gap-3 p-4">
                    <Field id="edit-title" label="Title" value={open.title} onChange={(e) => setOpen({ ...open, title: e.target.value })} maxLength={200} required />
                    <div className="flex flex-col gap-1.5">
                      <label htmlFor="edit-note" className="text-muted-foreground">Note</label>
                      <textarea id="edit-note" rows={3} maxLength={5000} value={open.note ?? ""} onChange={(e) => setOpen({ ...open, note: e.target.value })} className="rounded-md border border-input bg-background px-3 py-2 text-foreground" />
                    </div>
                    <Choose id="edit-status" value={open.status} onChange={(v) => setOpen({ ...open, status: v })} />
                    <div className="flex gap-2">
                      <Button type="submit">Save</Button><Button type="button" variant="outline" onClick={() => setOpen(null)}>Cancel</Button>
                      <Button type="button" variant="destructive" className="ml-auto" onClick={() => setDeleting(i)}>Delete</Button>
                    </div>
                  </form>
                ) : (
                  <button onClick={() => setOpen(i)} className="flex w-full items-start gap-3 px-4 py-3 text-left hover:bg-accent/40">
                    <span className="min-w-0 flex-1 break-words">{i.title}{i.note && <span className="mt-0.5 block whitespace-pre-line text-muted-foreground">{i.note}</span>}</span>
                    <span className={LOOK[i.status]}>{STATUS[i.status]}</span>
                  </button>
                )}
              </div>
            ))}
          </Panel>
        );
      })}
    </>
  );
}

function Choose({ id, value, onChange }: { id: string; value: TodoStatus; onChange: (v: TodoStatus) => void }) {
  return (
    <div className="flex flex-col gap-1.5">
      <label htmlFor={id} className="text-muted-foreground">Status</label>
      <select id={id} value={value} onChange={(e) => onChange(e.target.value as TodoStatus)} className="h-9 rounded-md border border-input bg-background px-2 text-foreground">
        {(Object.keys(STATUS) as TodoStatus[]).map((s) => <option key={s} value={s}>{STATUS[s]}</option>)}
      </select>
    </div>
  );
}
