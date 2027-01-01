// An item as it looks in the game.
import { itemPicture } from "./lib/item-picture";
import { useDrawn } from "./lib/minecraft";

/** size: how large, in pixels; the first letters of its name until its picture is there. */
export function Item({ id, size = 32 }: { id: string; size?: number }) {
  const url = useDrawn(id && `${id} ${size}`, (f) => itemPicture(f, id, 64));
  const name = id.replace(/^minecraft:/i, "");
  return url ? <img src={url} alt={name.toLowerCase().replace(/_/g, " ")} width={size} height={size} className="block max-w-none" style={{ imageRendering: "pixelated" }} />
    : <span aria-hidden="true" className="text-[10px] font-bold">{name.split(/[_ ]/).map((w) => w[0] ?? "").join("").slice(0, 3).toUpperCase()}</span>;
}
