# PHUWMC Core

One plugin for the PHUWMC server that handles **ranks and permissions, chat formatting, the tab list, rank nametags, AFK, custom rank textures (with a resource pack generator), the server list MOTD, holograms (including animated, clickable ones made in the Creator Studio) and spawn**. It replaces separate tab, rank, hologram, MOTD and spawn plugins, and it needs no other plugins (no LuckPerms or Vault). PlaceholderAPI is optional: when it's installed, its placeholders work in PHUWMC text too.

| | |
|---|---|
| Server | Paper 26.3 |
| Java | 25 |
| Jar | `PHUWMC-Core-1.0.0.jar` (one file) |
| Data folder | `plugins/PHUWMC/` |

---

## Contents

1. [Installing](#1-installing)
2. [First-time setup](#2-first-time-setup)
3. [Files](#3-files)
4. [Ranks and permissions (`ranks.yml`)](#4-ranks-and-permissions-ranksyml)
5. [Chat (`chat.yml`)](#5-chat-chatyml)
6. [Tab list (`tab.yml`)](#6-tab-list-tabyml)
7. [MOTD (`motd.yml`)](#7-motd-motdyml)
8. [Holograms](#8-holograms)
9. [Spawn (`spawn.yml`)](#9-spawn-spawnyml)
10. [Colours and gradients](#10-colours-and-gradients)
11. [Nametags (`nametags.yml`)](#11-nametags-nametagsyml)
12. [AFK (`afk.yml`)](#12-afk-afkyml)
13. [Custom textures and the resource pack](#13-custom-textures-and-the-resource-pack)
14. [PHUWMC Creator Studio](#14-phuwmc-creator-studio)
15. [Placeholders and animations](#15-placeholders-and-animations)
16. [Commands](#16-commands)
17. [Permissions](#17-permissions)
18. [Reloading](#18-reloading)
19. [Moving from SimpleChat](#19-moving-from-simplechat)
20. [Building from source](#20-building-from-source)
21. [Verification status and test checklist](#21-verification-status-and-test-checklist)
22. [Known limitations](#22-known-limitations)

---

## 1. Installing

1. Stop the server.
2. Put `PHUWMC-Core-1.0.0.jar` in `plugins/`.
3. **Remove plugins that do the same job**, because two plugins can't both control chat, the tab list or `/spawn`. That includes SimpleChat (its ranks are imported automatically, see [Moving from SimpleChat](#19-moving-from-simplechat)), and tab, MOTD, hologram or hub plugins such as TAB, FancyHolograms, DecentHolograms and DeluxeHub.
4. Start the server. `plugins/PHUWMC/` is created with every config file.

> **Note:** since Minecraft 26.3, a **newly created** server has `white-list=true` in `server.properties`. If players can't join, either add them with `whitelist add <name>` or run `whitelist off`.

## 2. First-time setup

1. **Make yourself Admin.** Join once, then in the server console (no slash):
   ```
   rank set YourName admin
   ```
2. **Set the spawn.** Stand where new players should appear and run `/setspawn`.
3. **Make a hologram** (optional). Stand somewhere and run `/hologram create welcome <gray>Welcome to PHUWMC!`, then `/hologram edit welcome` to add lines.
4. Edit any file in `plugins/PHUWMC/`, then run `/phuwmc reload`.

## 3. Files

```
plugins/PHUWMC/
  config.yml      turn modules on/off, server name, animations
  ranks.yml       ranks, prefixes, colours, permissions
  chat.yml        chat format
  tab.yml         tab list
  motd.yml        server list message, player count, icon
  holograms.yml   holograms (also edited in game)
  spawn.yml       spawn teleports, join/quit/welcome messages, protection, rules, server info
  nametags.yml    rank lines above player names
  afk.yml         /afk and auto-AFK
  resourcepack.yml  sending the resource pack, self-hosting
  resourcepack/   pack.zip from the generator goes here
  messages.yml    every command message
  icons/          server list icons (server-icon.png is your logo, scaled to 64x64)
  data/
    players.yml   player ranks by UUID (managed by /rank)
    spawns.yml    spawn points (managed by /setspawn)
```

Every file has comments explaining each setting.

**Turning features off.** In `config.yml`:
```yaml
modules:
  ranks: true
  chat: true
  tab: true
  motd: true
  holograms: true
  spawn: true
  nametags: true
  afk: true
  resourcepack: true
```
Set one to `false` and run `/phuwmc reload`. That module stops completely: its listeners and timers are removed, and holograms and tab names are cleared. Its commands stay registered until the next restart, but reply "this feature is turned off".

**Colours and formatting.** All text uses [MiniMessage](https://docs.advntr.dev/minimessage/format.html):
- `<red>`, `<#FF5555>`, `<bold>`
- `<gradient:#55FFFF:#AA55FF>text</gradient>`
- `<rainbow>`, `<hover:show_text:'...'>`, `<click:run_command:'/spawn'>`

Put HEX colours inside quotes in YAML (`"#FF5555"`), because a bare `#` starts a comment.

**Mistakes in config files are safe:**
- A wrong value (for example a bad colour) is replaced with the built-in default, and the console names the exact setting.
- Broken YAML (a bad indent, say) means the file is not loaded at all. The previous settings stay active, and the console shows the line with the error.

## 4. Ranks and permissions (`ranks.yml`)

The four starting ranks are **Admin, Mod, Patron and Guest**. You can rename, restyle or remove them, or add more. A rank looks like this:

```yaml
ranks:
  mod:
    display-name: "Mod"        # shown in /rank messages
    weight: 50                 # seniority; also tab list order (higher = nearer the top)
    show-prefix: true          # false = no tag (like Guest)
    prefix: "MOD"
    prefix-color: "#55E6FF"
    prefix-bold: true
    name-color: "#AEF3FF"      # username colour in chat and tab
    chat-color: ""             # optional message colour just for this rank
    chat-format: ""            # optional whole chat format just for this rank
    tab-format: ""             # optional tab name format just for this rank
    inherits: [patron]         # also gets Patron's permissions (and Patron's from Guest)
    can-manage: []             # ranks this rank can hand out with /rank set
    permissions:
      - phuwmc.spawn.others
      - minecraft.command.kick
      - -phuwmc.hideplayers    # a leading - denies a node, even if inherited
```

**Permissions are explicit.**
- A rank gets only the nodes listed under it, plus whatever it inherits.
- Nothing dangerous is granted automatically: the Admin rank gets `phuwmc.admin` (every PHUWMC command) and **no vanilla commands**.
- Add vanilla commands yourself if you want them, for example `minecraft.command.gamemode` or `minecraft.command.ban`.
- `*` is deliberately not supported.

**Every player also holds `phuwmc.group.<rank>`** (for example `phuwmc.group.mod`), so other plugins can check a player's rank.

**Who can change ranks:**
- **The console and server operators** can set any rank. This is how you create the first Admin.
- **Other players** need `phuwmc.rank.set` (Admins get it through `phuwmc.admin`). Their own rank's `can-manage` list must also include **both** the player's current rank and the new rank.
- With the defaults, an Admin can promote or demote Mods, Patrons and Guests, but can't touch other Admins. Add `admin` to Admin's `can-manage` list to allow that.

**Default rank.** `default-rank: guest` is what players get when they have no assigned rank. It can't be a rank that grants `phuwmc.admin` or `phuwmc.rank.set`, because that would hand rank management to every new player.

**How ranks are stored:**
- Assigned ranks are kept by UUID in `data/players.yml`, so they survive name changes and restarts.
- Offline players can be managed if they've joined before. The plugin never contacts Mojang to look up a name.
- If you delete a rank from `ranks.yml`, its players aren't deleted. They use the default rank until the rank is restored (`/rank view` shows this).

**Applying changes.** Changing a rank (with `/rank set` or `/rank reload`) updates the player's permissions, chat style and tab list straight away, with no rejoin needed.

## 5. Chat (`chat.yml`)

```yaml
format: "<prefix><name><gray>:</gray> <message>"
message-color: "#E8E8E8"
prefixes-enabled: true
color-usernames: true
plain-name-color: "white"
```

The format accepts these placeholders:
- `<prefix>` is the rank tag plus a space. It's empty for ranks with `show-prefix: false`, which is why Guests appear as just their grey name.
- `<name>` is the username in the rank's colour.
- `<rank>` is the rank's display name.
- `<message>` is the chat message. It's required.

Player messages are always shown as plain text, so players can't type `<red>` or `<click:...>` tags. Individual ranks can use their own colour or format through `chat-color` and `chat-format` in `ranks.yml`.

The chat module only changes how messages look. It never cancels and re-sends them, so other plugins (mutes, filters, Discord bridges) keep working. Players without `phuwmc.chat` can't use public chat.

## 6. Tab list (`tab.yml`)

The default looks like:

```
              PHUWMC              (animated gradient)
     Welcome back, Phuw
     Online Players: 4

ADMIN Phuw
MOD Player2
PATRON Player3
Player4

    Type /rules to read the server rules   (rotating tips)
             Ping: 23ms
```

- **Header and footer:** set the `lines`, turn either one off with `enabled: false`, or rotate between whole versions with `frames`.
- **Player names:** `player-names.format` sets how names look, and `sort-by-rank` lists higher ranks first. Individual ranks can override the format with `tab-format`.
- **`update-interval-ticks`** controls refreshes for animations and ping. Set it to `0` to update only when someone joins, leaves or changes rank. Only text that actually changed is sent to players.

## 7. MOTD (`motd.yml`)

- **MOTD sets:**
  - `motds.default`: one or more two-line MOTDs, shown at random or in turn (`rotation`).
  - `motds.maintenance`: used while the whitelist is on, but only if you turn on `conditions.maintenance-when-whitelisted`. It's **off by default**, because Minecraft 26.3 turns the whitelist on by default for new servers, so a server using the whitelist normally would always look like it's down for maintenance.
  - `motds.full`: used when the server is full.
- **Player count:**
  - `hide-count` hides it completely.
  - `max-players` sets a fake maximum, or `online+1`.
  - `hover` replaces the names shown when hovering over the count.
  - `count-text` replaces the count with your own text.
- **Icons:** put images in `plugins/PHUWMC/icons/`. Any size works, because they're scaled to 64x64. Your logo is included as `server-icon.png`, and each MOTD can use its own icon.

Use `/motd preview` to see the current MOTD in chat, and `/motd reload` to apply changes.

## 8. Holograms

Holograms are made with text display entities, one per line.

- **Commands:**
  - `/hologram create <name> [text]` creates one just above where you stand.
  - `/hologram edit <name>` opens a **clickable editor** where you can edit, remove or insert lines, add a line, move, teleport, change spacing or delete.
  - `addline`, `setline`, `insertline`, `removeline`, `movehere`, `teleport`, `spacing`, `delete`, `list`, `reload` (see `/hologram help`).
- **Styling:** `holograms.yml` holds the defaults (line spacing, facing, background, shadow, see-through, size, view range), and each hologram can override them.
- **Animations and placeholders:** use `%animation:title%` or `%online_players%` in a line. Only holograms that use them are refreshed, and only while their chunk is loaded.

**How they stay lightweight:**
- The entities are never saved into the world. They're created from `holograms.yml` when their chunk loads and removed when it unloads.
- This means they can't duplicate or leave stray entities after a crash. Any leftover tagged display is removed when its chunk loads.
- Changes are saved immediately, and they survive restarts.

**Editing the file by hand:**
- Run `/hologram reload` after editing `holograms.yml`, and before using any `/hologram` command, or in-game edits will overwrite your changes.
- A broken entry stays in the file (the console says why) and is simply not shown.

### Animated holograms (from the Hologram Animator)

Holograms designed in the Creator Studio's [Hologram Animator](#hologram-animator) are files in `plugins/PHUWMC/holograms/`, one `.json` per hologram. They can mix **text, items and blocks**, animate each one, react to **clicks** and to players **coming near**, and show **personal text** such as `%player_name%`.

| Command | What it does |
|---|---|
| `/hologram files` | Lists every file: shown, waiting for its chunk, unloaded, or not loaded and why. Click a name to teleport. |
| `/hologram load <file> here` | Reads the file, places the hologram where you stand and saves that position into the file. |
| `/hologram load <file>` | Reads the file again (after you replace it with a new export) and shows it. Works from the console when the file has a location. |
| `/hologram unload <file>` | Hides it and saves `enabled: false`. The file is kept; `load` shows it again. |
| `/hologram teleport <file>`, `/hologram movehere <file>` | Same as for normal holograms. |
| `/hologram export <name>` | Writes a normal (holograms.yml) hologram to `holograms/export/<name>.json`, so it can be opened and animated in the editor. |
| `/hologram reload` | Reloads `holograms.yml` and every file. |

**How they work:**
- Each element is one display entity (text, item or block). Clickable elements get one invisible click box (an interaction entity). Personal text uses one entity per nearby player (within 48 blocks), and only that player sees it.
- Movement is sent every `updateTicks` (2 by default) and players' games smooth it in between, so animations look fluid without sending every tick. Raise it for very many holograms.
- Like normal holograms, the entities are never saved into the world: they appear when the chunk loads, disappear when it unloads, and leftovers after a crash are removed.
- Clicks: right click, left click or both, with a cooldown per player. Actions can send a message, run a command as the player or the console (`%player_name%` is replaced), play a sound, or replay the element's click animations.
- "Approach" animations start when any player who can see the element comes within the radius, and start again the next time someone comes near after everyone left.
- Distance and visibility rules (only within / further than a distance, a permission, a list of names) are applied per player.
- The animation maths is shared with the editor: the plugin's unit tests check it gives the same results as the editor's preview for 364 cases, and every editor template is loaded by the plugin in the automatic server test.

**Files with problems** are reported in the console and in `/hologram files` (with the reason), and simply not shown. Unknown item or block ids show a barrier or stone, with a console warning.

The file format is documented in `studio/spec/hologram-format.md`.

## 9. Spawn (`spawn.yml`)

- **Spawn points:**
  - `/setspawn` sets the main spawn.
  - `/setspawn <name>` sets extra named spawns, and players use `/spawn <name>`.
  - With `per-world-spawns: true`, `/setspawn world_nether` makes `/spawn` take players in the Nether to that point.
- **Teleports:** on first join (default on), on every join (default off), with an optional delay, and after death when the player has no bed or respawn anchor.
- **Messages:** join, quit and first-join broadcasts (`custom`, `vanilla` or `none`), a private welcome message with a separate first-join version, and an optional title.
- **Protection** covers a circle around the main spawn (`radius`):
  - stops block breaking and placing
  - stops interaction (optional)
  - stops PvP and fall damage, or all damage
  - stops hunger
  - stops explosion damage to blocks
  - sends players who fall into the void back to spawn

  Players with `phuwmc.spawn.bypass` (operators by default) can still build.
- **Other commands:** `/rules` and `/serverinfo` (text set in `spawn.yml`), and `/hideplayers`, which hides or shows other players. The hide setting resets when the player leaves. Staff with `phuwmc.hideplayers.exempt` stay visible.

## 10. Colours and gradients

Every piece of text the plugin controls accepts the same formatting. That covers rank prefixes, names, chat, the tab list, nametags, holograms, the MOTD, join messages and every message in messages.yml.

| Write | Result |
|---|---|
| `<#8A2BE2>text` or `<color:#8A2BE2>` | HEX colour |
| `<gradient:#FF0000:#0000FF>text</gradient>` | Gradient (any number of colours) |
| `<rainbow>text</rainbow>` | Rainbow |
| `&#FF5555text`, `&x&F&F&5&5&5&5text` | HEX in "&" style |
| `&c`, `&l`, `&o`, `&r`... | Classic colour and style codes |
| `<bold>`, `<italic>`, `<underlined>`... | Styles |
| `✦ ★ ⚔ ❤` | Any Unicode symbol |
| `<glyph:admin>` or `:admin:` | A texture from your resource pack (see the resource pack section below) |

Settings that take one colour also accept a gradient. These are the colour settings in `ranks.yml` (`prefix-color`, `name-color`, `chat-color`) and `chat.yml`. Write them as `"#FF0000 to #0000FF"`, `"#8A2BE2 to #FF69B4 to #00FFFF"` or `rainbow`. For example:

```yaml
ranks:
  admin:
    prefix: "ADMIN"
    prefix-color: "#FF0000 to #0000FF"   # gradient tag
    name-color: "#8A2BE2 to #FF69B4"     # gradient username
  mod:
    prefix: "<bold>✦</bold> MOD"          # Unicode symbol inside the prefix
```

Players can use colours in their own chat messages if they have `phuwmc.chat.color`, which the Admin rank has by default. They can type MiniMessage colours, gradients or `&` codes, but click, hover and other interactive tags are never allowed. Players with `phuwmc.chat.glyphs` can use pack textures in chat by typing `:name:`.

## 11. Nametags (`nametags.yml`)

Shows the player's rank on its own line above their normal Minecraft name:

```
   [Helper]        <- nametags.yml lines (any text, colours, gradients, textures)
   Hart_2          <- the normal name
```

- **Lines:** the default line is `%rank_tag%%afk%`, the rank prefix plus `[AFK]` while AFK. You can add more lines.
  - Ranks can override the lines with `nametag:` in ranks.yml.
  - Players whose lines come out empty (Guest, who has no prefix) get no extra tag.
- **Updates:**
  - The tag changes the moment a rank or AFK status changes, with no rejoin needed.
  - Animations and placeholders refresh every `update-interval-ticks`.
- **Look:** `height` above the head, `scale`, `background` (default, none or a colour), `shadow` and `see-through-walls`.
- **Visibility:**
  - Sneaking players' tags fade (`sneak-opacity-percent`).
  - Your own tag is hidden by default (`hide-own-tag`).
  - Tags are hidden for invisible, spectating or dead players, and from anyone who can't see the player (vanish plugins).

**How it works:**
- Each tag is a text display that **follows** its player every tick, with the same movement smoothing the game uses for players.
- It does **not** ride on the player. Paper refuses to teleport a player who carries a passenger, so a riding tag would break `/spawn`, `/tp`, homes, portals and other plugins' teleports.
- Tags are never saved into the world.
- `height` (default 0.8) may need adjusting to sit neatly above the normal name on your server.

## 12. AFK (`afk.yml`)

- **`/afk`** toggles AFK. While AFK:
  - the player's tab name turns grey with `[AFK]` (`tab-format`)
  - their nametag shows `[AFK]` (`%afk%`)
  - everyone is told (`broadcast`)
- **Auto-AFK:** after **5 minutes** without activity (`auto-afk-minutes`, 0 turns it off). Players with `phuwmc.afk.exempt` are never marked automatically.
- **Coming back:** looking around, walking to another block, chatting, using a command or interacting ends AFK. Movement in the first 3 seconds after typing `/afk` doesn't count.
- **Sleeping:** AFK players don't count towards the players needed to skip the night (`skip-sleep-vote`).

## 13. Custom textures and the resource pack

Custom rank textures use Minecraft's **font system**:
- The resource pack holds a font, `phuwmc:ranks`, that maps each texture (a PNG) to a private-use Unicode character (U+E000 and up). It never replaces normal letters, so it can't clash with other packs.
- The plugin reads the texture **names** from the pack, so you write `<glyph:helper>` or `:helper:` instead of invisible characters.

### 1. Make the pack: Rank Studio (or the classic generator)

The best tool is **Rank Studio** in the Creator Studio (`studio/index.html`; see the Creator Studio section). The original single-page generator below still works.

Open the file in any browser. It needs no install or internet, and it opens with the PHUWMC badges ready to edit.

- **+ Badge:** a pixel-art rank label from text. Choose:
  - text colour, background or a two-colour gradient
  - an icon (square, heart, star, crown, sword, diamond, check, flame, shield) and its colour
  - border, bold, text shadow and padding
- **+ Symbol:** a single 8×8 icon in any colour.
- **+ Upload PNG:** your own texture, at any size. Set the height it shows at in game (9px fits a text line).
- **+ Gap:** invisible spacing, including negative spacing, to fine-tune combinations such as `:admin::gap::star:`.
- **Character settings:** each texture's character, height and ascent (vertical position) can be changed. "Centre on the text line" works these out for you.
- **Preview:** shows the tab list, a nametag above a player and chat lines drawn with your textures, as you type. Lettering is an approximation of Minecraft's font.
- **Export pack ZIP** builds the complete pack:
  - `pack.mcmeta` (format 97 for 26.3)
  - `pack.png`
  - the font JSON
  - the textures
  - `phuwmc-glyphs.json`, the names the plugin reads
- **Import pack** loads an exported pack back in for editing. Your work is also kept in the browser between visits.

### 2. Install it

1. Save the export as `plugins/PHUWMC/resourcepack/pack.zip`.
2. Run `/resourcepack reload`. The console confirms how many textures it found.
3. Use the textures anywhere, for example `prefix: "<glyph:helper>"` with `prefix-color: "white"`. White keeps a texture's real colours, because Minecraft tints textures with the text colour. `/resourcepack glyphs` lists every texture; click one to copy its tag.

### 3. How players get it (`resourcepack.yml`)

- **Hosting (`hosting.mode: self-host`):** the plugin serves the ZIP itself from port **8163**. Open that port on your host, the same way as the game port.
  - The download address is built from the address each player used to join. Set `public-address` if that doesn't reach the machine, for example behind a proxy.
  - The plugin works out the SHA-1 checksum automatically.
  - Alternatively, use `hosting.mode: url` and upload the same ZIP somewhere yourself.
- **On join:** players are asked to download it (`prompt`, after `delay-ticks`).
- **Required:** with `required: true`, players who decline are kicked with *"This server requires you to install the resource pack"*, plus instructions. They can rejoin and accept. A failed download gets its own message. Staff with `phuwmc.resourcepack.bypass` are never kicked.
- **Changing the pack:** after `/resourcepack reload` with a new pack, everyone online gets it again (`resend-on-change`).
- **Commands:**
  - `/resourcepack` lets players download it again.
  - `/resourcepack info` shows the file, checksum, hosting and download address.

**Limitations:**
- **Players without the pack** see empty boxes where textures should be. The tab list and nametags look the same to every player, so they can't show text instead to just those players. That's why the pack is required by default.
- **The server list (MOTD)** is drawn before the pack downloads, so don't use textures there. Colours and gradients are fine.
- **Bedrock players** (Geyser) can't use Java resource packs.

## 14. PHUWMC Creator Studio

`studio/` is a set of browser tools for PHUWMC. Open `studio/index.html` by double-clicking it. It needs no install, no server and no internet, and work in every tool is autosaved in the browser.

| Tool | What it does |
|---|---|
| **01 Rank Studio** (`studio/rank-studio/`) | Layered pixel editor for rank textures; exports the resource pack the plugin reads |
| **02 Hologram Animator** (`studio/hologram-animator/`) | 3D hologram editor with an animation timeline; exports the files the plugin loads with `/hologram load` |
| Classic pack generator (`tools/resource-pack-generator.html`) | The original single-page generator, kept as-is. Its packs open in Rank Studio. |

### Rank Studio

- **Textures:** a project holds any number of rank textures and gaps.
  - **+ Template:** 14 styles: Classic, Medieval, Fantasy, RPG, Neon, Royal, Crystal, Fire, Ice, Minimalist, Pill, Tag, Arrow and Outlined text.
  - **+ Rank set:** one template applied to a list of names at once.
  - **+ Blank**, **+ PNG** and **+ Gap**.
- **Layers** (top of the list is drawn in front). You can rename (double-click), reorder (drag, or Up and Down), hide, lock, set opacity, duplicate, delete, and rasterize (turn into pixels).
  - **Background:** shapes are rectangle, rounded, pill, cut corners, banner, tag, arrow or plaque. Each has a solid or gradient fill, a border, a bevel and patterns (stripes, dots, checker, scanlines, shine, sparkles).
  - **Text:** fonts are Standard 5×7, Small 3×5, Bold or Wide, at 1× or 2×, with letter spacing. Colour can be solid or a gradient (horizontal, vertical or diagonal, up to 4 colours). Icons can be inserted into text as `:name:`.
  - **Icon:** 51 original pixel icons in 9 categories (weapons, armour, gems, royal, potions, magic, nature, symbols, decor). Each has a changeable main colour, automatic outline and shading, and 1× or 2× size. **My icons** holds uploaded PNGs, reusable across the project.
  - **Pixels:** free drawing.
  - **Effects:** text, icon and pixel layers can each have an outline (with or without corners), a drop shadow and a top highlight.
- **Auto size:** a texture can resize to fit its text and icons, with padding and gap settings. Change the text and the background follows.
- **Pixel tools:**
  - pencil (B) and eraser (E); right-click erases
  - fill bucket (G) and colour picker (I)
  - line (L), rectangle (U) and ellipse (O), filled or outlined
  - selection (M): drag to select, drag inside to move, Delete, Ctrl+C / Ctrl+V, Enter to place
  - move (V)
- **Editing:**
  - colour with opacity, and recent colours
  - undo and redo (Ctrl+Z, Ctrl+Shift+Z; 100 steps)
  - zoom (+, −, 0 to fit, Ctrl+scroll) and pixel grid (#)
- **Preview:** a tab list, a nametag above a player and chat lines drawn with your textures, plus a gallery of every texture. The rank line takes combinations like `:star::helper:`.
- **Files:**
  - **Save project** downloads a `.phuwmcpack` file.
  - **Open** reads `.phuwmcpack` files and any PHUWMC pack ZIP. Badges from the classic generator become editable layers.
  - **Export pack ZIP** writes:
    - `pack.mcmeta` (format 97)
    - `pack.png`
    - `assets/<ns>/font/<path>.json`
    - one PNG per texture
    - `phuwmc-glyphs.json` (what the plugin reads)
    - `phuwmc-rankstudio.json`, the full project, so an exported pack can be reopened and edited
  - **Pack settings:** description, font id, format and icon.

The exported pack is installed the same way as before: `plugins/PHUWMC/resourcepack/pack.zip`, then `/resourcepack reload`. The plugin's server test uses a pack exported from Rank Studio.

### Hologram Animator

- **Elements:** add **text**, **items** and **blocks**, rename, reorder, duplicate, delete, and hide them in the preview (hiding doesn't change the file).
- **3D preview** (three.js, bundled in `studio/vendor/`, works offline):
  - orbit, pan and zoom; **Frame** (F) fits the hologram; **Player view** looks through the preview player's eyes
  - a gizmo to **move (W), rotate (E) and scale (R)** the selected element, with snapping to 1/16 block, 15° and 0.1
  - a ground at the hologram's origin (where you stand for `/hologram load … here`) and a player figure for scale
  - text uses Minecraft's 1/40-block pixel grid, background, shadow, alignment, line width and facing (billboard); items and blocks use real textures when loaded (see below)
  - yellow boxes show click areas, rings show approach radii and distance rules, and move paths are drawn as lines
- **Text:** MiniMessage with buttons for colours, bold, italic, underline, gradient, rainbow, new line, placeholders and **glyphs**. Rank textures from Rank Studio appear automatically as `<glyph:name>` or `:name:`. A live preview is drawn under the text box.
- **Animations** (Animation tab and the timeline): float, spin, bounce, pulse, grow, move along a path, keyframes (position, rotation, scale, opacity), fade, typewriter, rainbow and colour cycle. They combine. Each has start, length, speed, repeat (loop, back and forth, once), pause between cycles, eight easings (with a curve preview), and a trigger: straight away, when a player comes near, or when clicked.
- **Timeline:** one row per animation. Drag a bar to change when it starts and its right edge to change its length; repeats are drawn faded after it. Drag the ruler to scrub. Play/pause (Space), back to start (Home), 0.25×–2× speed, zoom.
- **Testing in the preview:**
  - **Interact** mode: left or right click elements like a player. Their actions run in a chat box in the corner (messages are drawn in colour; commands and sounds are described).
  - **Approach** triggers every approach animation; dragging the preview player near the hologram does it the same way the plugin does.
  - **Click selected** and **Test click** click the selected element; **Reset triggers** forgets them.
- **Click tab:** actions (message, player command, console command, sound, replay click animations), button, cooldown and click-area size.
- **Hologram tab:** file name, shown or hidden, a fixed location (or none, to place it in game), update rate, view range, who can see it, the preview player's name and position, and **checks** that warn about problems (for example player placeholders without "each player sees their own copy").
- **Files:**
  - **New** starts from a template: Blank, Spawn welcome, Item showcase, Teleport sign or Orbiting gems.
  - **Open** reads a hologram `.json` (one exported from here, or from `/hologram export`). Files can also be dropped on the page.
  - **Export for plugin** downloads `<name>.json` and shows the exact commands to load it.
  - **Textures** loads real item and block textures from the Minecraft client jar (`.minecraft/versions/26.3/26.3.jar`) or any resource pack, and glyphs from a PHUWMC pack. Only those textures are kept, in the browser. Without them, items and blocks get generated stand-in textures.
  - Undo and redo (Ctrl+Z, Ctrl+Shift+Z), autosave in the browser.

**What the preview can't show exactly:** the letters use the Studio's own pixel font rather than Minecraft's (sizes and spacing match, the letter shapes differ slightly); items with 3D models (like chests or tridents) show as flat sprites or cubes; permission and player-name visibility rules aren't simulated. Check the result in game.

**Adding a tool:** create `studio/<tool>/index.html` that loads `shared/studio.css`, `tools.js` and `shared/studio.js`, and calls `STUDIO.shell({tool: "<id>"})`. Then add one entry to `studio/tools.js`. The homepage and every sidebar pick it up automatically.

## 15. Placeholders and animations

These placeholders work in the tab list, MOTD, holograms, join, quit and welcome messages, rules and server info.

| Placeholder | Value | Needs a player |
|---|---|---|
| `%player_name%` | Username | yes |
| `%player_name_colored%` | Username in rank colour | yes |
| `%player_displayname%` | Display name (nicknames from other plugins) | yes |
| `%player_ping%` | Ping in ms | yes |
| `%player_world%` | World name | yes |
| `%rank%` | Rank name in its colour | yes |
| `%rank_name%` | Rank name, plain | yes |
| `%rank_id%` | Rank id, e.g. `mod` | yes |
| `%rank_prefix%` | Rank tag plus a space (empty for Guest) | yes |
| `%rank_tag%` | Rank tag without the trailing space (used on nametags) | yes |
| `%rank_color%` | Opening colour tag for the rank's name colour | yes |
| `%afk%` | `tag` from afk.yml while AFK, otherwise empty | yes |
| `%online_players%` | Players online | no |
| `%max_players%` | Server slots | no |
| `%server_name%` | `server-name` from config.yml | no |
| `%tps%` | Server TPS | no |
| `%animation:<name>%` | Current frame of an animation | no |

Placeholders that need a player do nothing in the MOTD and normal holograms, because those are the same for everyone. Animated holograms can show them: turn on "Each player sees their own copy" for that text.

**PlaceholderAPI** (optional): when PlaceholderAPI is installed, any of its placeholders (for example `%vault_eco_balance%` with its expansions) also work everywhere in the table above, after PHUWMC's own. PHUWMC also offers its placeholders to other plugins as `%phuwmc_<name>%`, for example `%phuwmc_rank%`, `%phuwmc_rank_prefix%` or `%phuwmc_afk%` (converted to legacy colour codes, which other plugins expect). Without PlaceholderAPI nothing changes.

**Animations** are defined in `config.yml` and can be used anywhere above:
```yaml
animations:
  title:
    interval-ticks: 4          # 20 ticks = 1 second per frame
    frames:
      - "<gradient:#55FFFF:#AA55FF:-1.0>PHUWMC</gradient>"
      - "<gradient:#55FFFF:#AA55FF:0>PHUWMC</gradient>"
```

## 16. Commands

| Command | What it does | Permission |
|---|---|---|
| `/phuwmc` | Help | everyone |
| `/phuwmc info` | Version and module status | `phuwmc.info` |
| `/phuwmc reload [module]` | Reload everything, or one module | `phuwmc.reload` |
| `/rank` | Rank help | everyone |
| `/rank list` | List ranks | `phuwmc.rank.list` |
| `/rank view <player>` | Show a player's rank (short form: `/rank <player>`) | `phuwmc.rank.view` |
| `/rank set <player> <rank>` | Give a rank (short form: `/rank <player> <rank>`) | `phuwmc.rank.set` + `can-manage` |
| `/rank remove <player>` | Reset to the default rank | `phuwmc.rank.set` + `can-manage` |
| `/rank reload` | Reload ranks.yml | `phuwmc.rank.reload` |
| `/tab reload` / `refresh` | Reload or redraw the tab list | `phuwmc.tab.admin` |
| `/motd reload` / `preview` | Reload or preview the MOTD | `phuwmc.motd.admin` |
| `/hologram ...` (alias `/holo`) | All hologram commands | `phuwmc.hologram.admin` |
| `/spawn [name]` | Teleport to spawn | `phuwmc.spawn` |
| `/spawn <name> <player>` | Send another player to spawn | `phuwmc.spawn.others` |
| `/spawn reload` | Reload spawn.yml | `phuwmc.spawn.reload` |
| `/setspawn [name]` | Set the main or a named spawn | `phuwmc.spawn.set` |
| `/delspawn <name>` | Delete a spawn | `phuwmc.spawn.set` |
| `/rules` | Show the rules | `phuwmc.rules` |
| `/serverinfo` | Show server info | `phuwmc.serverinfo` |
| `/hideplayers` | Hide or show other players | `phuwmc.hideplayers` |
| `/afk` (alias `/away`) | Toggle AFK | `phuwmc.afk` |
| `/resourcepack` (alias `/rp`) | Download the resource pack again | `phuwmc.resourcepack` |
| `/resourcepack info` / `glyphs` | Pack details / list textures | `phuwmc.resourcepack.admin` |
| `/resourcepack send <player\|all>` | Send the pack again | `phuwmc.resourcepack.admin` |
| `/resourcepack reload` | Reload resourcepack.yml and the pack file | `phuwmc.resourcepack.admin` |

- **Console:** every command except the ones that need a position (`/setspawn`, `/hologram create`, `movehere`, `teleport`, `load … here`) works from the console without the slash.
- **Tab completion:** every command tab-completes, and players only see the options they're allowed to use.
- **Name clashes:** if another plugin uses the same command name, use the `phuwmc:` prefix, for example `/phuwmc:spawn`.

## 17. Permissions

| Node | Default | Meaning |
|---|---|---|
| `phuwmc.admin` | op | All management nodes below |
| `phuwmc.reload`, `phuwmc.info` | op | `/phuwmc reload`, `/phuwmc info` |
| `phuwmc.rank.list`, `phuwmc.rank.view` | everyone | List ranks, view a player's rank |
| `phuwmc.rank.set` | op | Set and remove ranks (players are also limited by `can-manage`) |
| `phuwmc.rank.reload` | op | `/rank reload` |
| `phuwmc.chat` | everyone | Send public chat |
| `phuwmc.chat.color` | op (and the Admin rank) | Colours, gradients and & codes in own chat messages |
| `phuwmc.chat.glyphs` | op (and the Admin rank) | Pack textures in chat with `:name:` |
| `phuwmc.afk` | everyone | `/afk` |
| `phuwmc.afk.exempt` | nobody | Never marked AFK automatically |
| `phuwmc.resourcepack` | everyone | `/resourcepack` (download again) |
| `phuwmc.resourcepack.admin` | op | `/resourcepack reload`, `send`, `info`, `glyphs` |
| `phuwmc.resourcepack.bypass` | nobody | Not kicked for declining the required pack |
| `phuwmc.tab.admin`, `phuwmc.motd.admin`, `phuwmc.hologram.admin` | op | Tab, MOTD and hologram commands |
| `phuwmc.spawn` | everyone | `/spawn` |
| `phuwmc.spawn.others`, `phuwmc.spawn.set`, `phuwmc.spawn.reload` | op | Send others to spawn, set spawns, reload |
| `phuwmc.spawn.bypass` | op | Build and interact inside spawn protection |
| `phuwmc.rules`, `phuwmc.serverinfo`, `phuwmc.hideplayers` | everyone | `/rules`, `/serverinfo`, `/hideplayers` |
| `phuwmc.hideplayers.exempt` | nobody | Stay visible to players using `/hideplayers` |
| `phuwmc.group.<rank>` | automatic | Held by every player of that rank, for other plugins to check |

Ranks hand out permissions through `ranks.yml`. To take an "everyone" permission away from a rank, add it with a `-`, for example `- -phuwmc.hideplayers`.

## 18. Reloading

| Command | Reloads |
|---|---|
| `/phuwmc reload` | config.yml, messages.yml and every module, starting or stopping modules to match config.yml |
| `/phuwmc reload <module>` | One module (resourcepack, ranks, chat, afk, tab, nametags, motd, holograms or spawn) |
| `/rank reload`, `/tab reload`, `/motd reload`, `/hologram reload`, `/spawn reload`, `/resourcepack reload` | That module's file |

The data files (`data/players.yml`, `data/spawns.yml`) are managed by commands and aren't reloaded from disk. Only edit them while the server is stopped.

Don't use Bukkit's `/reload` (Paper does not support it). Restart the server instead when updating the jar.

## 19. Moving from SimpleChat

On first start, if `plugins/SimpleChat/ranks.yml` exists and `plugins/PHUWMC/data/players.yml` does not, every player's rank is copied across automatically (the file format is the same). The console says when this happens. Then:

1. Delete the SimpleChat jar, because both plugins use `/rank`.
2. SimpleChat's colours are already PHUWMC's defaults. If you changed them in SimpleChat's `config.yml`, copy them into `ranks.yml` (`tag-color` is now `prefix-color`, `show-tag` is `show-prefix`, `tag-bold` is `prefix-bold`).
3. SimpleChat's `simplechat.*` permission nodes become `phuwmc.*` (see [Permissions](#17-permissions)).

## 20. Building from source

Requires JDK 25.

```
./gradlew build          (Windows: gradlew.bat build)
```

The jar is written to `build/libs/PHUWMC-Core-1.0.0.jar`. The build pins Paper API `26.3.build.273-stable`. To try another build, run `./gradlew build -PpaperApi=26.3.build.<n>-stable`.

Every push to GitHub is also built automatically by GitHub Actions (`.github/workflows/build.yml`) with JDK 25 and the real Paper API. The jar can be downloaded from each run's **Artifacts** section.

**Code layout** (`src/main/java/com/phuwmc/core/`):

```
PHUWMCCore           start-up, module manager, reloads
PhuwmcCommand        /phuwmc
core/                shared code: config loading and validation, messages, placeholders,
                     background file saving, module and command base classes
ranks/               ranks.yml, data/players.yml, permissions, /rank, PlayerRankChangeEvent
chat/                chat format (from SimpleChat)
tab/                 tab list
motd/                server list
holograms/           holograms (holograms.yml) and animated/ (Creator Studio files: format,
                     animation maths shared with the editor, entities, clicks, commands)
spawn/               spawn, join messages, protection, /rules, /serverinfo, /hideplayers
nametags/            rank lines above player names
afk/                 /afk, auto-AFK, PlayerAfkChangeEvent
resourcepack/        reading the pack, its glyph names, the built-in web server, sending to players
```

**Unit tests** (`./gradlew test`, part of `build`) check the animated-hologram code against the editor: `studio/spec/animation-cases.json` (made by `node studio/spec/make-cases.js` from the editor's own animation code) and the editor's templates in `studio/spec/templates/` (made by `node studio/spec/export-templates.js`). CI regenerates both and fails if they're out of date.

The resource pack generator is `tools/resource-pack-generator.html`, built from `tools/src/generator.html` by `python3 tools/build.py`.

Other plugins can react to rank changes by listening for `com.phuwmc.core.ranks.PlayerRankChangeEvent`.

## 21. Verification status and test checklist

**Tested automatically on every push.** GitHub Actions does all of the following:

1. Compiles with JDK 25 against Paper API `26.3.build.273-stable`. There are no compile warnings and no deprecated API.
2. **Downloads the newest Paper 26.3 server, starts it with the plugin, and runs these checks** (`.github/scripts/server-test.sh`):
   - **Startup:** the plugin enables, all six modules start with no errors or stack traces, and every config file is created.
   - **Server list:** a real ping returns the PHUWMC MOTD and the icon.
   - **Console commands:**
     - `/phuwmc info` and `/phuwmc reload` (which reports every module) work.
     - `/rank list` works, and `/rank view` and `/rank set` on an unknown player give a clear error.
     - `/motd preview`, `/rules`, `/serverinfo`, `/tab refresh` and `/hologram list` work.
     - `/setspawn` from the console politely says it needs a player.
   - **Holograms:**
     - A 3-line hologram (one blank line) creates exactly 2 display entities.
     - Reloading twice doesn't duplicate them.
     - Switching the module off in config.yml removes them, and switching it back on restores them.
     - Unloading the chunk removes them, and loading it again brings them back.
   - **Disabled modules:** their commands reply "this feature is turned off".
   - **Resource pack and textures** (using a pack exported by the generator):
     - The pack is read with all 6 of its glyphs.
     - The built-in web server starts, serves the exact file (checksum checked), and returns 404 for anything else.
     - `/resourcepack info` and `glyphs` work.
     - `:admin:` and `<glyph:heart>` turn into the pack's characters U+E000 and U+E004.
   - **Colours:** `&#FF0000` codes and `<gradient>` produce the right HEX colours.
   - **Animated holograms** (using the example file from the format spec):
     - `/hologram load` spawns exactly the item, the block and the click box; `/hologram files` lists it.
     - The spinning item's rotation really changes between two reads a second apart.
     - `unload` removes them and saves `enabled: false`; `load` brings them back and saves `enabled: true`; `/phuwmc reload` doesn't duplicate them; unloading and loading the chunk removes and restores them.
     - A broken file is reported (in the console and `/hologram files`) and the others still load; a file without a location asks for `here` when loaded from the console.
     - All five editor templates load without a single warning.
     - `/hologram export` writes a valid file with one element per line.
   - **New modules:** nametags, AFK and the resource pack start and reload cleanly.
3. **Unit tests** compare the plugin's animation code with the editor's for 364 cases (every animation type, easing, repeat mode and trigger), and read every editor template.
4. **Tests the generator** in a headless browser: the page loads without errors, the export is a valid ZIP whose font JSON, PNGs and manifest are correct, re-importing restores every texture, and the phone layout doesn't scroll sideways. (This was run during development, not on every push.)
   - **Broken YAML:** a broken `tab.yml` is reported in the console, the reload command says the old settings are still active, and fixing the file reloads cleanly.

**Not tested yet.** Anything that needs a real player connected has not been tested:
- how textures look in the game client, and whether the pack download prompt and kick work
- nametag position and following
- `/afk` and auto-AFK
- chat formatting
- the tab list as a player sees it
- join, quit and welcome messages
- spawn teleports and protection
- hologram editing in game
- animated holograms as a player sees them: smoothness, text size and position, clicks, approach animations, personal text, distance rules
- PlaceholderAPI (it isn't installed on the test server, so the hook has only been compiled against its API)
- `/hideplayers`

Please go through this list on a test server (or a copy of your world) before using it on the live server.

**Ranks and chat**
- [ ] `rank set YourName admin` from the console works, and you get the ADMIN prefix in chat and tab straight away.
- [ ] Each rank's chat line looks right. A Guest has no tag and a grey name.
- [ ] A Guest typing `<red>hello` sees it appear literally.
- [ ] A non-op Admin can `/rank set` a Guest to Patron, but not another Admin.
- [ ] A non-op Guest can't set ranks, reload, or see admin commands in tab completion.
- [ ] Ranks survive a rejoin and a full restart, and offline players can be changed.
- [ ] A permission added to a rank in `ranks.yml` works after `/rank reload`, without a rejoin.

**Tab list**
- [ ] The header and footer show, the title animates, and ping updates.
- [ ] Names are sorted Admin → Mod → Patron → Guest and update immediately on `/rank set`.

**Holograms in game**
- [ ] `/hologram create test` works, and so do the buttons in `/hologram edit test`.
- [ ] Holograms survive a restart and look right from different angles.
- [ ] Export a template from the Hologram Animator, put it in `plugins/PHUWMC/holograms/`, and `/hologram load <name> here`. It looks like the preview, animations are smooth, clicking runs the actions (with the cooldown), approach animations play when you walk up, and personal text shows your own name.
- [ ] After a restart it's back in the same place; `/hologram unload` and `load` work.
- [ ] With PlaceholderAPI installed, `/papi parse me %phuwmc_rank%` shows your rank, and a PlaceholderAPI placeholder works in the tab list.

**Resource pack and textures**
- [ ] Port 8163 is open on your host. When you join, the download prompt appears, and the pack loads.
- [ ] Declining kicks you with the "requires the resource pack" message, and rejoining lets you accept.
- [ ] `/resourcepack glyphs` shows the textures as pictures (not boxes).
- [ ] A rank with `prefix: "<glyph:helper>"` and `prefix-color: "white"` shows the badge in chat, tab and nametag.

**Nametags and AFK**
- [ ] The rank line sits just above the normal name (adjust `height` in nametags.yml if it overlaps or floats).
- [ ] The tag follows you smoothly when walking, sprinting, riding and swimming, and survives `/spawn`, portals and death.
- [ ] Sneaking fades it; invisibility and spectator mode hide it; another player sees it, but you don't see your own.
- [ ] `/rank set` changes the nametag immediately.
- [ ] `/afk` greys your tab name with [AFK] and broadcasts it; moving brings you back. Standing still for 5 minutes marks you AFK.

**Spawn**
- [ ] `/setspawn`, `/spawn`, and a first join on a new account all go to spawn.
- [ ] Join, quit and welcome messages show.
- [ ] A non-op can't break blocks at spawn. PvP and fall damage are blocked there, and falling into the void returns you to spawn.
- [ ] `/hideplayers` hides and shows players.

## 22. Known limitations

- **Per-player text only in animated holograms, and it costs entities.** Normal holograms show the same text to everyone. In animated holograms, "each player sees their own copy" gives every nearby player their own text entity (hidden from everyone else), which is fine for a few holograms at spawn but not for hundreds.
- **Items and blocks can't fade.** Minecraft only has opacity for text, so fade and keyframe opacity only affect text elements.
- **Click boxes don't rotate or move with animations.** Minecraft's click areas are upright boxes at the element's position.
- **Disabled modules keep their commands until a restart.** Paper registers commands at startup. The commands still answer, but they say the feature is off.
- **Wildcard permissions** (`*` or `plugin.*`) aren't supported in `ranks.yml`. List nodes individually, or use a plugin's own parent node (like `phuwmc.admin`).
- **Players without the resource pack see boxes** instead of textures in the tab list and nametags, which look the same for every viewer. The pack is required by default for this reason.
- **Nametag height** depends on the client's rendering. The default `height: 0.8` is a starting point to fine-tune in game.
- **Self-hosting the pack needs one open port** (8163 by default). If your host can't open one, use `hosting.mode: url`.
- **Folia is not supported.**
