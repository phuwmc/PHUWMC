// The Studio's small set of building blocks. Pages are assembled from these so every page looks and behaves alike.
import type { ButtonHTMLAttributes, InputHTMLAttributes, ReactNode } from "react";

export function Button({ variant = "primary", className = "", ...rest }: ButtonHTMLAttributes<HTMLButtonElement> & { variant?: "primary" | "quiet" }) {
  const look = variant === "primary"
    ? "bg-accent-strong text-white hover:bg-accent disabled:bg-surface disabled:text-faint"
    : "border border-line text-ink hover:bg-surface disabled:text-faint";
  return <button {...rest} className={`inline-flex h-8 items-center justify-center gap-2 rounded-md px-3 font-medium transition-colors disabled:cursor-not-allowed ${look} ${className}`} />;
}

export function Field({ label, hint, id, ...rest }: InputHTMLAttributes<HTMLInputElement> & { label: string; hint?: string; id: string }) {
  return (
    <div className="flex flex-col gap-1.5">
      <label htmlFor={id} className="text-soft">{label}</label>
      <input id={id} {...rest} className="h-9 rounded-md border border-line bg-bg px-3 text-ink placeholder:text-faint" />
      {hint && <p className="m-0 text-faint">{hint}</p>}
    </div>
  );
}

export function Panel({ title, action, children }: { title?: string; action?: ReactNode; children: ReactNode }) {
  return (
    <section className="min-w-0 rounded-lg border border-surface bg-side">
      {title && (
        <div className="flex items-center gap-3 border-b border-surface px-4 py-3">
          <h2 className="m-0 flex-1 text-sm font-semibold">{title}</h2>
          {action}
        </div>
      )}
      {children}
    </section>
  );
}

const DOT = { good: "bg-good", warn: "bg-warn", bad: "bg-bad", idle: "bg-faint" } as const;

export function Status({ tone, children }: { tone: keyof typeof DOT; children: ReactNode }) {
  return (
    <span className="inline-flex items-center gap-1.5">
      <span aria-hidden="true" className={`size-2 rounded-full ${DOT[tone]}`} />
      {children}
    </span>
  );
}

export function Notice({ tone = "bad", children }: { tone?: "bad" | "good" | "warn"; children: ReactNode }) {
  const look = tone === "bad" ? "border-bad/40 text-bad" : tone === "good" ? "border-good/40 text-good-soft" : "border-warn/40 text-warn";
  return <p role={tone === "bad" ? "alert" : "status"} className={`m-0 rounded-md border px-3 py-2 ${look}`}>{children}</p>;
}

export function Empty({ children }: { children: ReactNode }) {
  return <p className="m-0 px-4 py-6 text-center text-soft">{children}</p>;
}
