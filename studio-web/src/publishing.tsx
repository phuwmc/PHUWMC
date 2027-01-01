import { Code } from "lucide-react";
import { useState } from "react";
import { Confirm } from "@/components/ui/alert-dialog";
import type { PublishState } from "./api";
import type { SharedFile } from "./lib/shared-file";
import { Button, Empty, Panel, Status } from "./ui";

/** Unpublished changes, Discard and Publish: the same on every page that edits a settings file. */
export function PublishButtons({ f, blocked = false }: { f: SharedFile; /** The file has a mistake, so it can't be published. */ blocked?: boolean }) {
  const [asking, setAsking] = useState(false);
  return (
    <>
      {f.file && !window.location.hash.startsWith("#/configuration/") && <a href={`#/configuration/${f.file.path}?text`} aria-label={`Edit ${f.file.path} as text`} title={`Edit ${f.file.path} as text`} className="grid size-9 place-items-center rounded-md text-muted-foreground hover:bg-accent hover:text-foreground"><Code size={16} /></a>}
      {f.dirty && <span className="rounded-full border border-warn/40 px-3 py-1 text-warn">Unpublished changes</span>}
      <Button variant="outline" disabled={!f.dirty || f.busy} onClick={() => setAsking(true)}>Discard</Button>
      <Button disabled={!f.dirty || f.busy || blocked} onClick={f.publish}>{f.busy ? "Publishing…" : f.file?.path.startsWith("@theme-") ? "Save in the theme" : f.file?.path.startsWith("@") ? `Publish to ${f.file.path.slice(1, f.file.path.indexOf("/"))}` : "Publish to network"}</Button>
      <Confirm open={asking} onOpenChange={setAsking} title="Discard your changes?" action="Discard changes" destructive onConfirm={f.discard}>
        This goes back to what was saved last. This cannot be undone.
      </Confirm>
    </>
  );
}

export function PublishStatus({ dirty, result }: { dirty: boolean; result: PublishState | null }) {
  return (
    <Panel title="Publish status">
      {!result ? <Empty>{dirty ? "Publish to send this change to the servers." : "Nothing waiting to be published."}</Empty> : (
        <>
          {result.servers.map((s, i) => (
            <div key={s.server} className={`flex items-center gap-3 px-4 py-3 ${i > 0 ? "border-t border-border" : ""}`}>
              <span className="flex-1">{s.server}</span>
              {s.state === "applied" ? <Status tone="good">Applied</Status> : s.state === "waiting" ? <Status tone="warn" busy>Waiting for the server</Status>
                : s.state === "replaced" ? <Status tone="idle">Replaced by a newer version</Status> : <Status tone="idle">Offline, applies on start</Status>}
            </div>
          ))}
          <p className="m-0 border-t border-border px-4 py-3 text-faint">A server shows Applied only after it has reported this exact version.</p>
        </>
      )}
    </Panel>
  );
}
