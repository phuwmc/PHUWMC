/* PHUWMC Creator Studio - the list of tools, grouped into categories.
   To add a tool: create a folder next to this file with an index.html that loads
   shared/studio.css, tools.js and shared/studio.js and calls STUDIO.shell({tool: "<id>"}),
   then add one entry below with the id of its category. The homepage and every sidebar update automatically.

   status: "ready" (opens) or "planned" (shown as "Coming soon"). */
window.PHUWMC_CATEGORIES = [
  { id: "hologram", name: "Hologram", description: "Floating text, items and blocks, animated." },
  { id: "hud", name: "HUD", description: "What players see on screen: action bar, boss bars, titles and the scoreboard." },
  { id: "text", name: "Text & chat", description: "Write and convert the text players read in chat, menus and names." },
  { id: "server", name: "Server", description: "The plugin's server files, edited with a live preview." },
  { id: "future", name: "Future", description: "Room for what comes next." },
];

window.PHUWMC_TOOLS = [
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
    id: "rank-editor",
    category: "server",
    num: "09",
    name: "Rank Editor",
    icon: "crown",
    href: "rank-editor/index.html",
    status: "ready",
    summary: "Rank tags and colours (ranks.yml)",
    start: "Edit ranks",
    description: "Pick each rank's tag, tag colour, name colour and chat colour with swatches and gradients, see it in chat, the tab list and above a player, then export your ranks.yml with only the look changed.",
    tags: ["No colour codes", "Live preview", "Keeps permissions", "YAML import/export"],
  },
  {
    id: "small-text",
    category: "text",
    num: "07",
    name: "Small Text",
    icon: "text",
    href: "small-text/index.html",
    status: "ready",
    summary: "Small caps converter (ᴘʜᴜᴡᴍᴄ)",
    start: "Convert text",
    description: "Turn normal text into ꜱᴍᴀʟʟ ᴄᴀᴘꜱ for chat, menus, holograms and names. MiniMessage tags and placeholders are left alone, and a chat preview shows how it looks in game.",
    tags: ["Small caps", "Keeps tags", "Chat preview", "One-click copy"],
  },
  {
    id: "party-games",
    category: "server",
    num: "08",
    name: "Party Games",
    icon: "spark",
    href: "party-games/index.html",
    status: "ready",
    summary: "The minigame session (party.yml)",
    start: "Edit Party Games",
    description: "Choose which games a Party Games session plays and in what order, how many players it takes, the coins each place pays, betting, stars and the rewards at the end, then export a party.yml ready to reload.",
    tags: ["Game order", "Coins and bets", "Stars", "YAML import/export"],
  },
];

/* Links that are not tools but belong in the Studio. */
window.PHUWMC_EXTRAS = [];
