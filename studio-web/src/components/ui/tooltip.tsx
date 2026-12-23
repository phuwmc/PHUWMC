import type { ReactNode } from "react";
import { Tooltip as T } from "radix-ui";

export const TooltipProvider = T.Provider;

/** Shows `label` beside `children` on hover or keyboard focus. With no label it adds nothing. */
export function Tooltip({ label, children }: { label?: string; children: ReactNode }) {
  if (!label) return <>{children}</>;
  return (
    <T.Root>
      <T.Trigger asChild>{children}</T.Trigger>
      <T.Portal>
        <T.Content side="right" sideOffset={8} className="z-50 animate-enter rounded-md border border-input bg-popover px-2.5 py-1.5 text-popover-foreground shadow-lg">{label}</T.Content>
      </T.Portal>
    </T.Root>
  );
}
