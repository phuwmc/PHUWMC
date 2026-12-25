// The pictures of the resource pack (pack/pictures), by name: "tag_og", "rank_manager", "coin".
const FILES = import.meta.glob<string>("../../../pack/pictures/*.png", { eager: true, import: "default", query: "?url" });
export const PICTURES: Record<string, string> = Object.fromEntries(Object.entries(FILES).map(([path, url]) => [path.replace(/^.*\/|\.png$/g, ""), url]));
