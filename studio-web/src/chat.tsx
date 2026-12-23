import { useEffect, useRef, useState, type FormEvent } from "react";
import { api, ApiError, type ChatLine } from "./api";
import { MiniMessage } from "./lib/minimessage";
import { Button, Empty, Notice, Panel } from "./ui";

const clock = (t: number) => new Date(t).toLocaleTimeString("en-AU", { hour: "numeric", minute: "2-digit" });
const day = (t: number) => new Date(t).toLocaleDateString("en-AU", { weekday: "long", day: "numeric", month: "long" });

/** Public chat from every server, in one list, as it is written. */
export function LiveChat() {
  const [lines, setLines] = useState<ChatLine[] | null>(null);
  const [text, setText] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const box = useRef<HTMLDivElement>(null);
  const last = useRef(0);
  const load = async () => {
    try {
      const got = (await api.chat(last.current)).lines;
      const el = box.current;
      // Someone reading further up is left where they are.
      const follow = !el || el.scrollHeight - el.scrollTop - el.clientHeight < 60;
      if (got.length) last.current = got[got.length - 1].id;
      setLines((old) => [...(old ?? []), ...got.filter((g) => !old?.some((o) => o.id === g.id))].slice(-500));
      setError("");
      if (follow) requestAnimationFrame(() => box.current?.scrollTo({ top: box.current.scrollHeight }));
    } catch (e) { setError(e instanceof ApiError ? e.message : "Something went wrong."); }
  };
  useEffect(() => { load(); const t = window.setInterval(load, 2000); return () => window.clearInterval(t); }, []);
  const send = async (e: FormEvent) => {
    e.preventDefault();
    setBusy(true);
    try { await api.chatSay(text.trim()); setText(""); await load(); } catch (x) { setError(x instanceof ApiError ? x.message : "Something went wrong."); } finally { setBusy(false); }
  };
  return (
    <Panel title="Live chat">
      <div ref={box} role="log" aria-label="Chat" className="h-[55vh] min-h-72 overflow-y-auto px-4 py-3">
        {!lines ? <Empty>Loading…</Empty> : lines.length === 0 ? <Empty>Nobody has said anything yet. New messages appear here by themselves.</Empty> : lines.map((l, i) => (
          <div key={l.id}>
            {(i === 0 || day(lines[i - 1].time) !== day(l.time)) && <p className="mt-2 mb-1 text-center text-faint">{day(l.time)}</p>}
            <p className="m-0 py-0.5 break-words"><span className="mr-2 text-faint tabular-nums">{clock(l.time)}</span>
              {l.uuid ? <a href={`#/players/${l.uuid}`} className="font-medium text-foreground hover:underline">{l.name}</a> : <span className="font-medium text-sidebar-primary">You</span>}
              {!!l.inGame && <span className="text-faint"> in a game</span>}<span className="text-faint">: </span>{l.uuid ? l.body : <MiniMessage text={l.body} />}</p>
          </div>
        ))}
      </div>
      <form onSubmit={send} className="flex gap-2 border-t border-border p-4">
        <label htmlFor="chat-text" className="sr-only">Message to every server</label>
        <input id="chat-text" value={text} onChange={(e) => setText(e.target.value)} maxLength={256} autoComplete="off" placeholder="Message to every server" className="h-9 min-w-0 flex-1 rounded-md border border-input bg-background px-3 text-foreground placeholder:text-faint" />
        <Button type="submit" className="h-9" disabled={busy || !text.trim()}>Send</Button>
      </form>
      {error && <div className="px-4 pb-4"><Notice>{error}</Notice></div>}
      <p className="m-0 px-4 pb-4 text-faint">Players see it with the tag OWNER in front (chat: from-studio in messages.yml). Kept for 7 days. Private messages and staff chat are not shown here.</p>
    </Panel>
  );
}
