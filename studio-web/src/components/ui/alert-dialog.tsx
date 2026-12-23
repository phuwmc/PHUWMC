import type { ReactNode } from "react";
import { AlertDialog as A } from "radix-ui";
import { Button } from "./button";

/** Asks before something that cannot be taken back or that players will notice. */
export function Confirm({ open, onOpenChange, title, children, action, destructive, onConfirm }: {
  open: boolean; onOpenChange: (open: boolean) => void; title: string; children: ReactNode; action: string; destructive?: boolean; onConfirm: () => void;
}) {
  return (
    <A.Root open={open} onOpenChange={onOpenChange}>
      <A.Portal>
        <A.Overlay className="fixed inset-0 z-50 bg-black/60" />
        <A.Content className="fixed top-1/2 left-1/2 z-50 flex w-[calc(100%-2rem)] max-w-md -translate-x-1/2 -translate-y-1/2 flex-col gap-4 rounded-lg border border-input bg-popover p-5 shadow-2xl">
          <A.Title className="m-0 text-base font-semibold">{title}</A.Title>
          <A.Description asChild><div className="text-muted-foreground">{children}</div></A.Description>
          <div className="flex flex-wrap justify-end gap-2">
            <A.Cancel asChild><Button variant="outline">Cancel</Button></A.Cancel>
            <A.Action asChild><Button variant={destructive ? "destructive" : "default"} onClick={onConfirm}>{action}</Button></A.Action>
          </div>
        </A.Content>
      </A.Portal>
    </A.Root>
  );
}
