// "Show me in game": what is being written, shown to one player on the server. Nothing is saved or published by it.
import { Eye } from "lucide-react";
import { useState } from "react";
import { toast } from "sonner";
import { Confirm } from "@/components/ui/alert-dialog";
import { api, ApiError, type Shown } from "./api";
import { Button } from "./ui";

type Who = { uuid: string; name: string; server: string };
const KEY = "studio-show-to";
const remembered = () => { try { return localStorage.getItem(KEY) ?? ""; } catch { return ""; } };
const remember = (uuid: string) => { try { localStorage.setItem(KEY, uuid); } catch { /* asked again next time */ } };

async function online(): Promise<Who[]> {
  const { servers } = await api.servers();
  return servers.filter((s) => s.online).flatMap((s) => (s.status?.players ?? []).map((name) => ({ name, uuid: s.status?.ids?.[name] ?? "", server: s.server }))).filter((p) => p.uuid);
}

async function send(who: Who, what: Shown) {
  const ask = Date.now() * 100 + Math.floor(Math.random() * 100);
  await api.show(who.uuid, what, ask);
  for (let i = 0; i < 16; i++) {
    await new Promise((r) => setTimeout(r, 500));
    const a = await api.answer(ask);
    if (a.answered) { if (a.done) toast.success(`Shown to ${who.name} in the game`); else toast.error(a.text ?? "It could not be shown."); return; }
  }
  toast.error(`${who.server} did not answer. It needs PHUWMC ${what.kind === "moment" ? "3.106.0" : "3.90.0"} or newer.`);
}

export function ShowButton({ what, label = "Show me in game", small }: { what: () => Shown | Shown[]; label?: string; small?: boolean }) {
  const [busy, setBusy] = useState(false);
  const [people, setPeople] = useState<Who[] | null>(null);
  const [who, setWho] = useState("");
  const go = async (to: Who) => {
    setBusy(true);
    try { for (const w of [what()].flat()) await send(to, w); } catch (e) { toast.error(e instanceof ApiError ? e.message : "Something went wrong."); } finally { setBusy(false); }
  };
  const click = async () => {
    setBusy(true);
    try {
      const all = await online(), me = all.find((p) => p.uuid === remembered());
      if (me) return void (await go(me));
      if (all.length === 0) toast.error("Nobody is on the server. Join it first, then press this again.");
      else { setPeople(all); setWho(all[0].uuid); }
    } catch (e) { toast.error(e instanceof ApiError ? e.message : "Something went wrong."); } finally { setBusy(false); }
  };
  return (
    <>
      <Button type="button" variant={small ? "ghost" : "outline"} size={small ? "icon" : "default"} disabled={busy} onClick={click} aria-label={label} title={label}><Eye size={15} />{!small && (busy ? "Showing…" : label)}</Button>
      <Confirm open={!!people} onOpenChange={(o) => !o && setPeople(null)} title="Which player are you?" action="Show it" onConfirm={() => { const p = people?.find((x) => x.uuid === who); setPeople(null); if (p) { remember(p.uuid); go(p); } }}>
        <p className="mt-0">Only this player sees it. The Studio remembers your choice on this device.</p>
        <select aria-label="Player" value={who} onChange={(e) => setWho(e.target.value)} className="h-9 w-full rounded-md border border-input bg-background px-2 text-foreground">{people?.map((p) => <option key={p.uuid} value={p.uuid}>{p.name} ({p.server})</option>)}</select>
      </Confirm>
    </>
  );
}

/** Forgets who "me" is, for the line under a preview. */
export function NotMe() {
  const [has, setHas] = useState(() => !!remembered());
  return has ? <button type="button" className="cursor-pointer text-faint underline" onClick={() => { remember(""); setHas(false); }}>Show to another player</button> : null;
}
