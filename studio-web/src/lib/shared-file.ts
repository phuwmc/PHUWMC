// One settings file being edited. The draft outlives the page, so moving around the Studio never loses an edit.
import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from "react";
import { toast } from "sonner";
import { api, ApiError, type FileRow, type PublishState } from "@/api";

const drafts = new Map<string, { baseHash: string; text: string }>();
const listeners = new Set<() => void>();
let snapshot: string[] = [];
const changed = () => { snapshot = [...drafts.keys()].sort(); listeners.forEach((l) => l()); };
window.addEventListener("beforeunload", (e) => { if (drafts.size) e.preventDefault(); });

/** The files with changes that are not published yet. */
export function useDrafts(): string[] {
  return useSyncExternalStore((l) => { listeners.add(l); return () => listeners.delete(l); }, () => snapshot);
}

export function useSharedFile(path: string) {
  const [file, setFile] = useState<FileRow | null>(null);
  const [text, setTextState] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<PublishState | null>(null);
  const poll = useRef<number | undefined>(undefined);
  const current = useRef(path);
  current.current = path;

  const load = useCallback(async () => {
    try {
      const f = await api.file(path);
      if (current.current !== path) return;
      const draft = drafts.get(path);
      setFile(f);
      setTextState(draft ? draft.text : f.content);
      setError(draft && draft.baseHash !== f.hash ? "This file changed on the network after you started editing it. Discard your changes to see the new version." : "");
    } catch (e) {
      if (current.current === path) setError(e instanceof ApiError ? e.message : "Could not load this file.");
    }
  }, [path]);
  useEffect(() => {
    setFile(null); setResult(null); setError("");
    load();
    return () => window.clearInterval(poll.current);
  }, [load]);

  const setText = (next: string) => {
    if (!file) return;
    setTextState(next);
    setResult(null);
    if (next === file.content) drafts.delete(path);
    else drafts.set(path, { baseHash: drafts.get(path)?.baseHash ?? file.hash, text: next });
    changed();
  };
  const discard = () => { drafts.delete(path); changed(); setResult(null); load(); };
  const publish = async () => {
    if (!file) return;
    setBusy(true);
    setError("");
    try {
      const sent = await api.publish(path, text, drafts.get(path)?.baseHash ?? file.hash);
      drafts.delete(path);
      changed();
      window.clearInterval(poll.current);
      const check = async () => {
        try {
          const s = await api.published(sent.id);
          if (current.current !== path) return;
          setResult(s);
          if (s.appliedEverywhere || s.replaced) window.clearInterval(poll.current);
          if (s.appliedEverywhere) toast.success(path.startsWith("@theme-") ? "Saved in the theme" : path.startsWith("@") ? `Applied on ${path.slice(1, path.indexOf("/"))}` : "Applied on every server", { id: "publish-" + sent.id });
        } catch { /* asked again in a moment */ }
      };
      poll.current = window.setInterval(check, 1500);
      await load();
      await check();
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "The change was not published.");
    } finally {
      setBusy(false);
    }
  };
  return { file, text, setText, error, busy, result, dirty: file !== null && text !== file.content, publish, discard, reload: load };
}
export type SharedFile = ReturnType<typeof useSharedFile>;
