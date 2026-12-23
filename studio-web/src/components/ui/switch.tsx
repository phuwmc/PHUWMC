import type { ComponentProps } from "react";
import { Switch as S } from "radix-ui";

export function Switch(props: ComponentProps<typeof S.Root>) {
  return (
    <S.Root {...props} className="inline-flex h-5 w-9 shrink-0 cursor-pointer items-center rounded-full border border-transparent bg-input p-0.5 transition-colors data-[state=checked]:bg-primary">
      <S.Thumb className="block size-3.5 rounded-full bg-white transition-transform data-[state=checked]:translate-x-4" />
    </S.Root>
  );
}
