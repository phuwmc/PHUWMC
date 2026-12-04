/* PHUWMC Creator Studio - the list of tools.
   To add a tool: create a folder next to this file with an index.html that loads
   shared/studio.css, tools.js and shared/studio.js and calls STUDIO.shell({tool: "<id>"}),
   then add one entry below. The homepage and every sidebar update automatically.

   status: "ready" (opens) or "planned" (shown under "Coming later"). */
window.PHUWMC_TOOLS = [
  {
    id: "rank-studio",
    num: "01",
    name: "Rank Studio",
    icon: "pack",
    href: "rank-studio/index.html",
    status: "ready",
    summary: "Resource pack generator",
    description: "Design rank textures in a layered pixel editor with templates, an icon library and live in-game preview, then export the resource pack PHUWMC reads.",
    tags: ["Pixel editor", "Layers", "Templates", "Pack export"],
  },
  {
    id: "hologram-animator",
    num: "02",
    name: "Hologram Animator",
    icon: "holo",
    href: "hologram-animator/index.html",
    status: "ready",
    summary: "Hologram editor and animation timeline",
    description: "Build text, item and block holograms in 3D, animate each element on a timeline, and export a file PHUWMC loads with one command.",
    tags: ["3D preview", "Timeline", "Click actions"],
  },
  {
    id: "glyph-library",
    num: "03",
    name: "Glyph Library",
    icon: "glyph",
    href: "glyph-library/index.html",
    status: "ready",
    summary: "Pixel glyphs and Unicode symbols",
    start: "Browse the library",
    description: "Browse hundreds of ready-made pixel glyphs and Unicode symbols, star favourites, draw your own, and add them to your resource pack without character clashes.",
    tags: ["Pixel glyphs", "Unicode symbols", "Favourites", "Conflict check"],
  },
];

/* Links that are not tools but belong in the Studio. */
window.PHUWMC_EXTRAS = [
  { name: "Classic pack generator", href: "../tools/resource-pack-generator.html", icon: "classic", description: "The original single-page generator. Packs it made open in Rank Studio too." },
];
