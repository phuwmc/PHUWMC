/* PHUWMC Creator Studio - the list of tools, grouped into categories.
   To add a tool: create a folder next to this file with an index.html that loads
   shared/studio.css, tools.js and shared/studio.js and calls STUDIO.shell({tool: "<id>"}),
   then add one entry below with the id of its category. The homepage and every sidebar update automatically.

   status: "ready" (opens) or "planned" (shown as "Coming soon"). */
window.PHUWMC_CATEGORIES = [
  { id: "resource-pack", name: "Resource Pack", description: "Textures, glyphs and the pack players download." },
  { id: "hologram", name: "Hologram", description: "Floating text, items and blocks, animated." },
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
    summary: "PHUWMC Icons, pixel glyphs and your pack",
    start: "Browse the library",
    description: "Browse the PHUWMC Icons and hundreds of pixel glyphs and Unicode symbols, preview them on game backgrounds at every GUI scale, pick the ones you want and generate phuwmcpack.zip, with no character clashes.",
    tags: ["PHUWMC Icons", "Previews", "Pack generator", "Conflict check"],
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
    id: "hud-studio",
    category: "hud",
    num: "04",
    name: "HUD Studio",
    icon: "hud",
    href: "hud-studio/index.html",
    status: "ready",
    summary: "Sidebar, boss bars and action bar (hud.yml)",
    start: "Edit the HUD",
    description: "Design the sidebar presets, boss bars and action bar players see, on a live player-screen preview, check them the way the plugin does, and export a hud.yml ready to reload.",
    tags: ["Player-screen preview", "Sidebar presets", "Boss bars", "YAML import/export"],
  },
  {
    id: "announcement-editor",
    category: "server",
    num: "05",
    name: "Announcement Editor",
    icon: "megaphone",
    href: "announcement-editor/index.html",
    status: "ready",
    summary: "Chat announcements (announcements.yml)",
    start: "Edit announcements",
    description: "Write the timed chat announcements with a live chat preview, check them the way the plugin does, and export an announcements.yml ready to reload.",
    tags: ["Chat preview", "MiniMessage", "Checks", "YAML import/export"],
  },
  {
    id: "interface-gallery",
    category: "resource-pack",
    num: "06",
    name: "Interface Gallery",
    icon: "pack",
    href: "interface-gallery/index.html",
    status: "ready",
    summary: "Menu window and the interface overhaul",
    start: "Browse the textures",
    description: "See every interface texture PHUWMC adds to the pack: its own menu window, and Minecraft's windows, buttons, tooltips and hotbar in the same slate style. Search them and view them at any size.",
    tags: ["Menu window", "Containers", "Buttons", "HUD"],
  },
];

/* Links that are not tools but belong in the Studio. */
window.PHUWMC_EXTRAS = [
  { name: "Classic pack generator", href: "../tools/resource-pack-generator.html", icon: "classic", description: "The original single-page generator. Packs it made open in Rank Studio too." },
];
