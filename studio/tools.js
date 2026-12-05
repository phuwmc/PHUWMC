/* PHUWMC Creator Studio - the list of tools, grouped into categories.
   To add a tool: create a folder next to this file with an index.html that loads
   shared/studio.css, tools.js and shared/studio.js and calls STUDIO.shell({tool: "<id>"}),
   then add one entry below with the id of its category. The homepage and every sidebar update automatically.

   status: "ready" (opens) or "planned" (shown as "Coming soon"). */
window.PHUWMC_CATEGORIES = [
  { id: "resource-pack", name: "Resource Pack", description: "Textures, glyphs and the pack players download." },
  { id: "hologram", name: "Hologram", description: "Floating text, items and blocks, animated." },
  { id: "npc", name: "NPC", description: "The server's characters: skins, poses and what they do when clicked." },
  { id: "hud", name: "HUD", description: "What players see on screen: action bar, boss bars, titles and the scoreboard." },
  { id: "server", name: "Server", description: "The plugin's server files, edited with a live preview." },
  { id: "future", name: "Future", description: "Room for what comes next." },
];

window.PHUWMC_TOOLS = [
  {
    id: "rank-studio",
    category: "resource-pack",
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
    id: "glyph-library",
    category: "resource-pack",
    num: "02",
    name: "Glyph Library",
    icon: "glyph",
    href: "glyph-library/index.html",
    status: "ready",
    summary: "Pixel glyphs and Unicode symbols",
    start: "Browse the library",
    description: "Browse hundreds of ready-made pixel glyphs and Unicode symbols, star favourites, draw your own, and add them to your resource pack without character clashes.",
    tags: ["Pixel glyphs", "Unicode symbols", "Favourites", "Conflict check"],
  },
  {
    id: "hologram-animator",
    category: "hologram",
    num: "03",
    name: "Hologram Animator",
    icon: "holo",
    href: "hologram-animator/index.html",
    status: "ready",
    summary: "Hologram editor and animation timeline",
    description: "Build text, item and block holograms in 3D, animate each element on a timeline, and export a file PHUWMC loads with one command.",
    tags: ["3D preview", "Timeline", "Click actions"],
  },
  {
    id: "npc-studio",
    category: "npc",
    num: "04",
    name: "NPC Studio",
    icon: "npc",
    href: "npc-studio/index.html",
    status: "ready",
    summary: "NPCs (npcs.yml)",
    start: "Edit NPCs",
    description: "Edit the server's NPCs: skins, poses, names, holograms, greetings and what happens when a player clicks them, with a preview of each one and the matching /npc commands.",
    tags: ["Skins", "Poses", "Click actions", "YAML import/export"],
  },
  {
    id: "hud-studio",
    category: "hud",
    num: "05",
    name: "HUD Studio",
    icon: "hud",
    status: "planned",
    summary: "On-screen text and bars",
    description: "Design the action bar, boss bars, titles and sidebar players see, with a live in-game preview and the files to load them.",
    tags: ["Action bar", "Boss bars", "Titles", "Sidebar"],
  },
  {
    id: "announcement-editor",
    category: "server",
    num: "06",
    name: "Announcement Editor",
    icon: "megaphone",
    href: "announcement-editor/index.html",
    status: "ready",
    summary: "Chat announcements (announcements.yml)",
    start: "Edit announcements",
    description: "Write the timed chat announcements with a live chat preview, check them the way the plugin does, and export an announcements.yml ready to reload.",
    tags: ["Chat preview", "MiniMessage", "Checks", "YAML import/export"],
  },
];

/* Links that are not tools but belong in the Studio. */
window.PHUWMC_EXTRAS = [
  { name: "Classic pack generator", href: "../tools/resource-pack-generator.html", icon: "classic", description: "The original single-page generator. Packs it made open in Rank Studio too." },
];
