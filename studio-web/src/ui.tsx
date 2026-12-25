// The Studio's small set of building blocks. Pages are assembled from these so every page looks and behaves alike.
import type { InputHTMLAttributes, ReactNode } from "react";

export { Button } from "@/components/ui/button";

export function Field({ label, hint, id, ...rest }: InputHTMLAttributes<HTMLInputElement> & { label: string; hint?: string; id: string }) {
  return (
    <div className="flex flex-col gap-1.5">
      <label htmlFor={id} className="text-muted-foreground">{label}</label>
      <input id={id} {...rest} className="h-9 rounded-md border transition-colors hover:border-ring/50 border-input bg-background px-3 text-foreground placeholder:text-faint" />
      {hint && <p className="m-0 text-faint">{hint}</p>}
    </div>
  );
}

export function Panel({ title, action, children }: { title?: string; action?: ReactNode; children: ReactNode }) {
  return (
    <section className="min-w-0 rounded-lg border border-border bg-card">
      {title && (
        <div className="flex items-center gap-3 border-b border-border px-4 py-3">
          <h2 className="m-0 flex-1 text-sm font-semibold">{title}</h2>
          {action}
        </div>
      )}
      {children}
    </section>
  );
}

const DOT = { good: "bg-good", warn: "bg-warn", bad: "bg-destructive", idle: "bg-faint" } as const;

/** `busy` lets the dot breathe while something is still on its way. */
export function Status({ tone, busy, children }: { tone: keyof typeof DOT; busy?: boolean; children: ReactNode }) {
  return (
    <span className="inline-flex items-center gap-1.5">
      <span aria-hidden="true" className={`size-2 rounded-full ${DOT[tone]} ${busy ? "animate-pulse-dot" : ""}`} />
      {children}
    </span>
  );
}

export function Notice({ tone = "bad", children }: { tone?: "bad" | "good" | "warn"; children: ReactNode }) {
  const look = tone === "bad" ? "border-destructive/40 text-destructive" : tone === "good" ? "border-good/40 text-good" : "border-warn/40 text-warn";
  return <p role={tone === "bad" ? "alert" : "status"} className={`m-0 rounded-md border px-3 py-2 ${look}`}>{children}</p>;
}

/** The chosen tab of a row that is wider than a phone is brought into view. */
export const inView = (a: HTMLElement | null) => { const row = a?.parentElement; if (a && row && row.scrollWidth > row.clientWidth) row.scrollLeft = a.offsetLeft - row.offsetLeft - (row.clientWidth - a.clientWidth) / 2; };

export function Empty({ children }: { children: ReactNode }) {
  return <p className="m-0 px-4 py-6 text-center text-muted-foreground">{children}</p>;
}
