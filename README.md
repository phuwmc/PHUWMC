# PHUWMC Core

One plugin for the PHUWMC server that handles **ranks and permissions, chat formatting, the tab list, rank nametags, AFK, custom rank textures (with a resource pack generator), the server list MOTD, holograms (including animated, clickable ones made in the Creator Studio), spawn, private messages, playtime and coins, moderation (bans, mutes, warnings, freeze, vanish), rules and verification, levels 1-50 with rewards, community chat rewards, anti-spam, a first-join welcome gift and hidden vanilla commands**, all in the PHUWMC red branding. It replaces separate tab, rank, hologram, MOTD and spawn plugins, and it needs no other plugins (no LuckPerms or Vault). PlaceholderAPI is optional: when it's installed, its placeholders work in PHUWMC text too.

| | |
|---|---|
| Server | Paper 26.3 |
| Java | 25 |
| Jar | `phuwmc-core-<version>.jar` (one file; what changed in each version is in [CHANGELOG.md](CHANGELOG.md)) |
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
13. [General commands (`commands.yml`)](#13-general-commands-commandsyml)
14. [Private messages](#14-private-messages)
15. [Playtime and coins (`playtime.yml`, `economy.yml`)](#15-playtime-and-coins-playtimeyml-economyyml)
16. [Moderation (`moderation.yml`)](#16-moderation-moderationyml)
17. [Vanish](#17-vanish)
18. [Moderation menus (`/mod`, `moderation-gui.yml`)](#18-moderation-menus-mod-moderation-guiyml)
19. [Rules and verification (`rules.yml`, `verification.yml`)](#19-rules-and-verification-rulesyml-verificationyml)
20. [Levels (`levels.yml`, `level-rewards.yml`)](#20-levels-levelsyml-level-rewardsyml)
21. [Community rewards (`community-rewards.yml`)](#21-community-rewards-community-rewardsyml)
22. [Anti-spam (`antispam.yml`)](#22-anti-spam-antispamyml)
23. [First join (`first-join.yml`)](#23-first-join-first-joinyml)
24. [Hidden commands (`commands.yml`)](#24-hidden-commands-commandsyml)
25. [Branding (`branding.yml`)](#25-branding-brandingyml)
26. [Announcements (`announcements.yml`)](#26-announcements-announcementsyml)
27. [Voting (CustomVoting + `/phuwmc reward`)](#27-voting-customvoting--phuwmc-reward)
28. [Teams (`teams.yml`, `/team`, `/topteams`)](#28-teams-teamsyml-team-topteams)
29. [Studio Link (`studio-link.yml`, `/studio`)](#29-studio-link-studio-linkyml-studio)
30. [HUD (`hud.yml`, `/hud`)](#30-hud-hudyml-hud)
31. [NPCs with FancyNpcs](#31-npcs-with-fancynpcs)
32. [WorldGuard and nightcore](#32-worldguard-and-nightcore)
33. [Gameplay: sleep, homes, /back, /tpa, staff /tp, graves, portals](#33-gameplay-sleep-homes-back-tpa-staff-tp-graves-portals)
34. [Locator heads (`locator.yml`)](#34-locator-heads-locatoryml)
35. [Ambient sounds (`ambient-sounds.yml`)](#35-ambient-sounds-ambient-soundsyml)
36. [Custom textures and the resource pack](#36-custom-textures-and-the-resource-pack)
37. [PHUWMC Creator Studio](#37-phuwmc-creator-studio)
38. [Placeholders and animations](#38-placeholders-and-animations)
39. [Commands](#39-commands)
40. [Permissions](#40-permissions)
41. [Reloading](#41-reloading)
42. [Moving from SimpleChat](#42-moving-from-simplechat)
43. [Building from source](#43-building-from-source)
44. [Verification status and test checklist](#44-verification-status-and-test-checklist)
45. [Known limitations](#45-known-limitations)
46. [Random challenges (`challenges.yml`)](#46-random-challenges-challengesyml)
47. [Death messages (`death-messages.yml`)](#47-death-messages-death-messagesyml)
48. [Menus (`menus.yml`, `/menu`)](#48-menus-menusyml-menu)
49. [Hotbar HUD (`hud.yml`)](#49-hotbar-hud-hudyml)
50. [PHUWMC Icons and the interface art](#50-phuwmc-icons-and-the-interface-art)
51. [Minigames (`minigames.yml`, `pillars.yml`, `/minigames`)](#51-minigames-minigamesyml-pillarsyml-minigames)
52. [Inventories per world (`inventories.yml`)](#52-inventories-per-world-inventoriesyml)

---

## 1. Installing

1. Stop the server.
2. Put `phuwmc-core-<version>.jar` in `plugins/`. When updating, delete the old `phuwmc-core-*.jar` first: the file name changes with every version, and two copies can't run side by side.
3. **Remove plugins that do the same job**, because two plugins can't both control chat, the tab list or `/spawn`. That includes SimpleChat (its ranks are imported automatically, see [Moving from SimpleChat](#42-moving-from-simplechat)), and tab, MOTD, hologram or hub plugins such as TAB, FancyHolograms, DecentHolograms and DeluxeHub. PHUWMC also has its own `/msg`, `/ban`, `/mute`, `/kick`, `/vanish`, `/fly` and coins, so remove plugins like EssentialsX, LiteBans, AdvancedBan or SuperVanish rather than run them side by side. (Vanilla `/ban` lists still work alongside PHUWMC's bans.)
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
  spawn.yml       spawn teleports, join/quit/welcome messages, protection, server info
  rules.yml       the rules shown by /rules
  verification.yml  accepting the rules: the ✓, its reward, reminders, /pay needs it
  levels.yml      XP per hour, the level curve, level colours, level-up messages
  level-rewards.yml  coins, XP, permissions and commands at chosen levels
  community-rewards.yml  coins and XP for every 50 chat messages
  antispam.yml    chat cooldowns, duplicate, flood, caps and repeated-character checks
  first-join.yml  a new player's first visit: broadcast, welcome, 10-coin gift
  announcements.yml  timed broadcasts
  challenges.yml  random event challenges (one at a time, first to finish wins)
  moderation-gui.yml  the /mod menus
  menus.yml       /menu and every menu it opens; the shared look of all PHUWMC menus
  branding.yml    the PHUWMC colour palette (<primary>, <brand>...) used everywhere
  nametags.yml    rank tags and the player's name above their head
  sleep.yml       multiplayer sleep: how many must sleep, weather
  homes.yml       /home: how many homes per rank
  back.yml        /back: cost, confirm, countdown
  tpa.yml         /tpa: expiry, cooldown, countdown, cost, request sound
  graves.yml      graves: expiry, what happens then, the name above
  portals.yml     custom-shaped Nether portals: frame blocks, size limits
  afk.yml         /afk and auto-AFK
  resourcepack.yml  sending the resource pack, self-hosting
  resourcepack/   phuwmcpack.zip (the server's only pack) goes here
  commands.yml    /discord, game mode, /fly, private messages, which commands players see
  economy.yml     coins: names, starting balance, limits
  playtime.yml    saving playtime, hourly coin rewards, /playtimetop
  moderation.yml  limits for Mods, ban/kick screens, mute and freeze rules, vanish
  glyphs.yml      :name: shortcodes for Unicode symbols (no pack needed)
  teams.yml       team size, names, /team tp cost and countdown, /topteams scoring
  holograms/      animated holograms from the Hologram Animator (one .json each)
  messages.yml    every command message
  icons/          server list icons (server-icon.png is your logo, scaled to 64x64)
  data/
    players.yml   player ranks by UUID (managed by /rank)
    spawns.yml    spawn points (managed by /setspawn)
    phuwmc.db     SQLite database: playtime, coins and their history, moderation history,
                  vanish, /fly state, verification, XP and levels, one-time rewards,
                  community progress (managed by commands; back it up with the server stopped)
    applied-upgrades.yml  default-text updates already applied (don't edit)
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
  messaging: true
  commands: true
  economy: true
  playtime: true
  moderation: true
  levels: true
  verification: true
  antispam: true
  community: true
  firstjoin: true
  announcements: true
  teams: true
  ambient: true
  locator: true
  hud: true
  studiolink: true
  sleep: true
  homes: true
  back: true
  graves: true
  tpa: true
  portals: true
  challenges: true
```
Set one to `false` and run `/phuwmc reload`. That module stops completely: its listeners and timers are removed, and holograms and tab names are cleared. Its commands stay registered until the next restart, but reply "this feature is turned off".

**Colours and formatting.** All text uses [MiniMessage](https://docs.advntr.dev/minimessage/format.html):
- `<red>`, `<#FF5555>`, `<bold>`
- `<gradient:#ED1C43:#FF6F8A>text</gradient>`
- the PHUWMC palette: `<primary>`, `<highlight>`, `<accent>`, `<success>`, `<brand>` (see [Branding](#25-branding-brandingyml))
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

**Operators.** `op-rank: admin` ties the Admin rank to being an operator: `/op <player>` gives it (and an operator who joins without it gets it), `/deop <player>` takes it away again, back to the default rank. A player whose rank is above it (an Owner) keeps theirs. `op-rank: none` turns this off.

**How ranks are stored:**
- Assigned ranks are kept by UUID in `data/players.yml`, so they survive name changes and restarts.
- Offline players can be managed if they've joined before. The plugin never contacts Mojang to look up a name.
- If you delete a rank from `ranks.yml`, its players aren't deleted. They use the default rank until the rank is restored (`/rank view` shows this).

**Applying changes.** Changing a rank (with `/rank set` or `/rank reload`) updates the player's permissions, chat style and tab list straight away, with no rejoin needed.


### Extra tags (Build Team)

Besides their one rank, a player can hold any number of **tags**: for teams such as the Build Team, which staff and ranked players can be part of too. Tags sit to the **left** of the rank tag in chat, the tab list and nametags, e.g. `⚒ ADMIN Phuw`.

```yaml
tags:
  bt:
    name: "Build Team"
    display: "<white>:bt:</white>"   # your pack's bt glyph (⚒ without a pack)
    permissions: []                  # extra permissions for holders (they also get phuwmc.tag.bt)
```

- `/rank tag add <player> bt`, `/rank tag remove <player> bt` (`phuwmc.rank.tag`, Admins), `/rank tag list [player]`.
- Tags are saved with the player in `data/players.yml` and kept when their rank changes or is removed.
- Add more tags under `tags:`; their order there is the order they're shown in. If your `ranks.yml` is older and has no `tags:` section, the Build Team tag above is used; copy the section in to change it.
- Placeholders: `%rank_prefix%` and `%rank_tag%` now include tags first; `%rank_tags%` is the tags alone, and `%rank_prefix_only%` the rank tag alone.

## 5. Chat (`chat.yml`)

```yaml
format: "<verified><level><prefix><name><gray>:</gray> <message>"
message-color: "#E8E8E8"
prefixes-enabled: true
color-usernames: true
plain-name-color: "white"
```

This gives `✓ [50] [Admin] Phuw: Hello!` for a verified level-50 Admin, and `[3] Steve: hi` for a new Guest.

The format accepts these placeholders:
- `<verified>` is the green ✓ plus a space for players who accepted the rules (see [Rules and verification](#19-rules-and-verification-rulesyml-verificationyml)), and empty otherwise.
- `<level>` is the player's coloured level plus a space (see [Levels](#20-levels-levelsyml-level-rewardsyml)).
- `<prefix>` is the rank tag plus a space. It's empty for ranks with `show-prefix: false`, which is why Guests appear as just their grey name.
- `<name>` is the username in the rank's colour.
- `<rank>` is the rank's display name.
- `<message>` is the chat message. It's required.

**Hovering a name** shows a card about the player, and **clicking it** puts `/msg <name> ` in the chat box. Both are set in `chat.yml` → `name-hover`:

```yaml
name-hover:
  enabled: true
  lines:
    - "%player_name_colored%"
    - "<gray>Rank: %rank%"
    - "<gray>Level: <white>%level%"
    - "<gray>Playtime: <white>%playtime%"
    - "<gray>Joined: <white><joined>"
    - "<gray>Team: <white>%team%"
  date-format: "d MMM yyyy"
  click: "/msg <player> "
```

- `<joined>` is the date of the player's first join; `<player>` is their name. PHUWMC's placeholders work (PlaceholderAPI ones don't here, because chat runs off the main thread).
- A line whose placeholders are all empty is left out, so `Team:` only shows for players in a team.
- Only the name gets the hover and click; links and text in the message are untouched.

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


**The server logo** sits above the title: the header starts with `%logo%`. It's made from your **server icon**: `plugins/PHUWMC/icons/server-icon.png` (the one motd.yml shows), else Minecraft's own `server-icon.png` in the server folder (`logo.image` in resourcepack.yml picks another PNG). PHUWMC adds it to the resource pack players get (your `phuwmcpack.zip` isn't changed). Change the icon and run `/resourcepack reload`. A resource pack is the only way to show a picture in text, so players need PHUWMC's pack: `/resourcepack check <player>` says whether their game loaded it and, if `%logo%` is empty, exactly why (the console says it too). Its size and the space below it are `logo:` in `resourcepack.yml`. Without a resource pack, `%logo%` is simply empty.

## 7. MOTD (`motd.yml`)

- **MOTD sets:**
  - `motds.default`: one or more two-line MOTDs. The default looks like the PHUWMC logo: **PHUWMC** in bold red, with `Community Server • v26.3` underneath (`%mc_version%` fills in the version).
  - `rotation`: `random` (a different one at each refresh), `sequential`, or `timed` (everyone sees the same one, changing every `rotation-seconds`).
  - Your own sets (any name) used between two dates every year with `scheduled` (for example a winter event from `12-20` to `01-05`).
  - `motds.maintenance`: used while the whitelist is on, but only if you turn on `conditions.maintenance-when-whitelisted`. It's **off by default**, because Minecraft 26.3 turns the whitelist on by default for new servers, so a server using the whitelist normally would always look like it's down for maintenance.
  - `motds.full`: used when the server is full.
- **Player count:**
  - `hide-count` hides it completely.
  - `max-players` sets a fake maximum, or `online+1`.
  - `hover` replaces the names shown when hovering over the count.
  - `count-text` replaces the count with your own text.
- **Text:** HEX, gradients, the branding tags and `glyphs.yml` symbols (`:star:` → ★) all work. Resource pack glyphs can't: the server list is drawn before the pack is downloaded, so they'd show as boxes.
- **Icons:** put images in `plugins/PHUWMC/icons/`. Any size works, because they're scaled to 64x64. Your logo is included as `server-icon.png`, and each MOTD can use its own icon.

Use `/motd preview` to see the current MOTD in chat, and `/motd reload` to apply changes without a restart.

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

### Leaderboards with player heads

These placeholders give the top 10, worked out every minute, for hologram lines:

| Placeholder (1 to 10) | |
|---|---|
| `%top_coins_1_name%`, `%top_coins_1_value%`, `%top_coins_1_head%` | Richest players: name, coins (with the coin symbol), face |
| `%top_level_1_...%` | Highest levels |
| `%top_playtime_1_...%` | Most playtime |
| `%top_stars_1_...%`, `%top_kills_1_...%`, `%top_wins_1_...%` | All time: Party Games stars, kills in every game, Party Games sessions won |
| `%top_stars_match_1_...%`, `%top_kills_match_1_...%`, `%top_coins_match_1_...%` | The last finished Party Games session: most stars, kills and coins. They change when a session ends (kept in `data/last-match.yml`) |
| `%topteam_1_name%`, `%topteam_1_score%`, `%topteam_1_head%` | Top teams (the head is the leader's) |

`_head` draws the player's face inside the text (Minecraft 1.21.9+, no resource pack); `<head:Name>` does the same in any PHUWMC text. For example, a hologram line `"<accent>#1</accent> %top_coins_1_head% <white>%top_coins_1_name%</white> <gray>%top_coins_1_value%"`. Try any of these with `/phuwmc parse <text>`.

### Facing: like a sign, or towards players

Every hologram either **turns to face whoever looks at it** (the default) or is **fixed like a sign**: it keeps one direction and tilt wherever players stand.

| Command | What it does |
|---|---|
| `/hologram face <name> player` | Turns to face each player |
| `/hologram face <name> north` | Fixed, readable from the north (also `south`, `east`, `west`) |
| `/hologram face <name> <degrees> [tilt]` | Fixed, any direction (Minecraft yaw: 0 south, 90 west, 180 north, -90 east), tilted -90 to 90 |
| `/hologram faceme <name>` | Fixed, turned so it's readable from where you stand |
| `/hologram rotate <name> <degrees>` | Turns a fixed hologram |
| `/hologram nudge <name> <up\|down\|north\|south\|east\|west> [blocks]` | Moves it a little (0.1 blocks by default) |

These work for both normal and animated holograms, and `/hologram edit` has buttons for them. In `holograms.yml` a hologram can have `facing: north` (or `player`, or a number) and `pitch: -15`. In an animated hologram's file it's the `orientation` setting, which the Hologram Animator sets on its Hologram tab: **Each element decides**, **Fixed, like a sign** or **Always faces players**, with a compass for the direction and a tilt slider.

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
  - `/setspawnfirsttime` sets the first-time spawn (the intro area): a brand-new player arrives there on their very first join, once, and at the main spawn every time after that. `/delspawn firsttime` removes it.
  - Everyone arrives at spawn every time they join (`teleport.on-every-join: true`), whatever happened when they left: logging out, a disconnect, a crash, or leaving during a minigame. Admins (`phuwmc.spawn.keep-place`, part of `phuwmc.admin`) stay where they logged out, except when they logged out during a minigame.
  - With `per-world-spawns: true`, `/setspawn world_nether` makes `/spawn` take players in the Nether to that point.
- **Teleports:** on first join (default on), on every join (default off), with an optional delay, and after death when the player has no bed or respawn anchor.
- **Spawn pad:** `teleport.spread-radius: 1` (default) puts each arriving player (join, respawn, `/spawn`, void rescue, freeze) on a random safe block of the 3x3 pad around the spawn, so players don't stand inside each other. `2` = 5x5, `0` = the exact spot. A block is used only if it has a solid floor and room to stand, with no lava, fire, cactus or the like; if none is safe the exact spawn is used. Facing is kept. Named spawns (`/spawn <name>`) are exact.
- **Messages:** join and quit broadcasts (`custom`, `vanilla` or `none`), a private welcome message and an optional title. A player's very first join is handled by `first-join.yml` (see [First join](#23-first-join-first-joinyml)). The welcome is sent before the resource pack has finished loading, so even a player who accepts the pack sees the glyph fallbacks on that one message.
- **Protection** covers a circle around the main spawn (`radius`):
  - stops block breaking and placing
  - stops interaction (optional)
  - stops PvP and fall damage, or all damage
  - stops hunger
  - stops explosion damage to blocks
  - sends players who fall into the void back to spawn

  Players with `phuwmc.spawn.bypass` (operators by default) can still build. With WorldGuard installed, its regions decide building and PvP inside them (see [WorldGuard and nightcore](#32-worldguard-and-nightcore)).
- **Other commands:** `/serverinfo` (text set in `spawn.yml`), and `/hideplayers`, which hides or shows other players. The hide setting resets when the player leaves. Staff with `phuwmc.hideplayers.exempt` stay visible.
- **`/hideplayers` is for Patrons and Admins only** (`phuwmc.hideplayers`, given to the `patron` and `admin` ranks; Mods inherit Patron, so `mod` has `-phuwmc.hideplayers`). Existing servers get these three lines once, through the `6.0-hideplayers-patron` ranks upgrade; remove one afterwards and it stays removed. If you renamed or added ranks, give them `phuwmc.hideplayers` yourself. `/hideplayers` only lasts for the current visit: it is kept in memory and reset when the player leaves the server (quitting or being kicked) and when they join, so everyone is visible again on the next join. A player who loses the permission (Patron) therefore doesn't keep others hidden after rejoining. It only hides players from the one who used it, so what others see doesn't change.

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

Shows the player's rank tags and their name above their head, as one centred group:

```
  [BT] [ADMIN]      <- the rank tag, with extra tags (Build Team...) to its left
   PlayerName       <- the player's name, in their rank's name colour
```

- **Lines:** `%rank_tag%%afk%` (extra tags, then the rank prefix, plus `[AFK]` while AFK) and `%player_name_colored%`. You can change or add lines; ranks can override them with `nametag:` in ranks.yml.
  - Every line is centred on what is actually drawn: lines that come out empty are left out (a Guest has no rank tag, so only their name shows), and spaces at either end of a line are ignored. The tags and the name centre as one block whatever their widths, glyphs, colours or gradients.
  - **Minecraft's own name is hidden** (`hide-vanilla-name: true`), so the name doesn't appear twice. This uses a scoreboard team (`phuwmc_names`, name tags "never") on every scoreboard players are looking at, including the HUD's sidebars. A player another plugin has put in its own team keeps their vanilla name (the console says so).
- **Updates:**
  - The tag changes the moment a rank, tag or AFK status changes, with no rejoin needed.
  - Animations and placeholders refresh every `update-interval-ticks`.
- **Look:** `height` above the head (0.3: the name sits about where Minecraft's own name would), `scale`, `background` (default, none or a colour), `shadow` and `see-through-walls`.
- **Visibility:**
  - Sneaking players' tags fade (`sneak-opacity-percent`).
  - You see your own tag in third-person view (F5) by default (`hide-own-tag: false`). Minecraft itself never shows you your own name, so testing alone always looked as if the name was missing; other players do see it.
  - Tags are hidden for invisible, spectating or dead players, and from anyone who can't see the player (vanish plugins).
  - The `/nametag` command has been removed (it only switched seeing your own tag). The automatic tags are unchanged.

**How it works:**
- Each tag is a text display that **rides** on its player (`mode: ride`, the default). Every game client attaches it to the player itself, so it moves exactly with them with no delay, also in your own third-person view.
- Since Paper 1.21.10 a teleport simply drops passengers instead of failing, so `/spawn`, `/tp`, portals and other plugins' teleports keep working. The tag is put back on the next tick, or recreated in the new world.
- `mode: follow` is the older way: the tag is moved to the player every tick and trails slightly behind (by the player's ping). Use it only if another plugin has trouble with players carrying a passenger.
- Tags are never saved into the world.
- `height` (default 0.3) may need adjusting on your server.

## 12. AFK (`afk.yml`)

- **`/afk`** toggles AFK. While AFK:
  - the player's tab name turns grey with `[AFK]` (`tab-format`)
  - their nametag shows `[AFK]` (`%afk%`)
  - everyone is told (`broadcast`)
- **Auto-AFK:** after **5 minutes** without activity (`auto-afk-minutes`, 0 turns it off). Players with `phuwmc.afk.exempt` are never marked automatically.
- **Coming back:** looking around, walking to another block, chatting, using a command or interacting ends AFK. Movement in the first 3 seconds after typing `/afk` doesn't count.
- **Sleeping:** AFK players don't count towards the players needed to skip the night (`skip-sleep-vote`).
- **What counts as activity:** walking to another block (pressing a movement or jump key, so water currents and bubble columns pushing an idle player don't count), looking around (10° or more inside the AFK Pool), any key press, chatting, commands, clicking (also on air, and also where WorldGuard blocks the click), swinging the arm, inventory clicks and dropping items.

### AFK Pool (`afk.yml` → `pool:`)

A place where AFK players earn a small reward: the same coins and XP as everything else (the `afk-pool` kind in `coin_log`, levels as usual), paid through PHUWMC's economy and levels on the database thread.

**Setting it up**
1. Stand where players should arrive and type **`/setafkpool`**. That's the `/afkpool` point.
2. Choose the pool area, any of:
   - **a WorldGuard region** (recommended): `region: afk_pool` in `afk.yml` → `pool:`, then `/phuwmc reload afk`. Make the region in WorldGuard yourself; PHUWMC only reads it.
   - **a WorldGuard flag:** `/rg flag <region> phuwmc-afk-pool allow` on any region (see [WorldGuard flag](#afk-pool-worldguard-flag) below).
   - **a box:** stand in two opposite corners and type `/setafkpool pos1` and `/setafkpool pos2`.
   - **neither:** a cube `radius` blocks (default 5) around the point.
3. `/setafkpool info` shows the point, the area, the reward and who's earning. `/setafkpool clearbox` removes the corners. Locations are saved in `data/afk-pool.yml`.
4. Players use **`/afkpool`**: a 3-second countdown (`teleport.countdown-seconds`), cancelled by moving, like `/home` and `/team tp`.

**How rewards are earned (anti-exploit).** Being *in* the pool and being *idle* are tracked separately, and a reward needs both for one whole interval:
- A player becomes idle only after `afk-after-seconds` (45) with **no activity**, counted from when they entered (idle time outside doesn't count). Then the interval (`reward.interval-seconds`, 600) starts. Any activity cancels it, so an autoclicker, jumping, swimming, sneaking, looking around and tiny movements all restart the wait; nothing is paid for part of an interval.
- Water currents and bubble columns don't count as moving, so an idle player floating in water can still earn.
- Leaving, disconnecting, dying, riding something (boats, minecarts, animals), creative or spectator mode and being frozen stop rewards at once.
- After leaving (or logging out), rewards can't start again for `reentry-cooldown-seconds` (45), so walking in and out, or relogging, earns nothing.
- Caps: `reward.max-per-session` (12, per visit/login) and `reward.max-per-day` (24, per player per server day, kept in the database, so restarts don't reset it). 0 = no cap.
- Each reward is claimed in the database before it's paid, and only one reward can be in flight per player, so nothing is paid twice.
- Rewards go to players with `phuwmc.afkpool` (everyone by default).

**`reward-mode`** (`replace` by default): what happens to the normal AFK playtime reward while someone is in the pool.
- `stack`: pool time also counts as AFK playtime (`playtime.yml` `afk-coins-per-hour`, `levels.yml` `afk-xp-per-hour`), so pool players get both. With the defaults that's 6 coins and 30 XP an hour from the pool, plus the small AFK playtime reward.
- `replace` (default): AFK time while a player is in the pool only pays the pool reward; it still counts towards total playtime and `/playtime`, but not the AFK playtime coins or XP.

Other settings: `enabled`, `look-threshold-degrees` (10), `check-interval-ticks` (20), `mark-afk` (mark idle pool players AFK, quietly un-marked when they leave), `enter-message`, `reward.notify`, `teleport.max-move`. Messages are under `afk-pool:` in `messages.yml`. Servers that already have an `afk.yml` get the `pool:` section added at the end once, with its comments; nothing else in the file changes.

#### AFK Pool WorldGuard flag

WorldGuard Extra Flags Plus has no AFK pool flag: its 4.4.6 source registers 49 flags and none mentions AFK ([GitHub](https://github.com/tinsware/WorldGuardExtraFlagsPlus), [Modrinth flag list](https://modrinth.com/plugin/worldguard-extraflags-plus)). So PHUWMC adds its own WorldGuard flag, **`phuwmc-afk-pool`** (allow/deny, deny by default). It is a soft dependency: PHUWMC registers it in its `onLoad`, before WorldGuard locks its flag list, only when WorldGuard is installed, and all WorldGuard code for it is in one class that is never loaded otherwise. PHUWMC only registers the flag; it never sets it on a region and never edits WorldGuard's region files.

To make a region the pool:
1. Select or stand in the region and run **`/rg flag <region> phuwmc-afk-pool allow`**.
2. Leave `pool.source: auto` in `afk.yml` (the default), then `/phuwmc reload afk`. With `auto`, flagged regions count **as well as** the named region (`pool.region`) or the `/setafkpool` box. Use `pool.source: flag` if only flagged regions should count, or `box` / `region` to ignore the flag.
3. `/setafkpool info` lists the areas that count. `/afkpool` still takes players to the `/setafkpool` point, so set that point inside the region.

WorldGuard decides between overlapping regions and parent regions as it does for its own flags, so a higher-priority region with `phuwmc-afk-pool deny` inside an allowed one is not the pool. Don't set the flag on `__global__`, or the whole world is the pool.

**WorldGuard and WorldGuard Extra Flags Plus in the pool region.** Use a plain region and leave these off it, or they work against the pool:
- `teleport-on-entry` / `teleport-on-exit`, `command-on-entry` / `command-on-exit`, `console-command-on-entry` / `console-command-on-exit` and anything with `repeat` or a timer: they can teleport players out (cycling the cooldown) or give a second, unchecked reward.
- `fly`, `fly-speed`, `walk-speed`, `hide-players`, `glide`, `godmode`, `frostwalker`, `nether-portals`: not needed, and `fly`/`fly-speed` override `/fly` and `/flyspeed` while inside.
- `entry deny`, `entry-permission`, `entry-min-level`, `player-count-limit`: these block the `/afkpool` teleport (players see "something blocked the teleport").
- Fine to use: `pvp deny`, `mob-spawning deny`, `build deny`, `use deny`, `greeting`/`farewell`, `item-drop deny`, `invincible allow`. Clicks that WorldGuard blocks still count as activity.

## 13. General commands (`commands.yml`)

- **`/discord`** sends your Discord invite as a clickable link. The invite lives in one place, `commands.yml` → `discord.link` (PHUWMC's is `https://discord.gg/CyUtxre6W8`). Anywhere else, write `%discord_link%` and it's filled in, so changing the link once changes it everywhere: the Discord announcement already uses it. An old placeholder link is replaced automatically, once; a link you set yourself is kept. With **DiscordSRV** installed, `/discord` on its own still shows this invite, and anything after it (`/discord link`, `/discord unlink`...) goes to DiscordSRV's account linking. Set the same invite as `DiscordInviteLink` in DiscordSRV's config, so both agree.
- **`/gms`, `/gmc`, `/gmsp`** switch to survival, creative or spectator. Each has its own permission, so you can, say, give Mods `/gms` and `/gmsp` but not `/gmc`. With `phuwmc.gamemode.others`, `/gmc <player>` changes someone else's.
- **`/fly`** turns flight on or off with a message. `/fly <player>` needs `phuwmc.fly.others`.
  - It's remembered when players leave and come back, and after restarts, but only while they still have the permission.
  - It's kept when changing worlds (`fly.keep-on-world-change`), except in `fly.disabled-worlds`.
  - Landing after flight is turned off doesn't hurt (`fly.no-fall-damage-seconds`).
  - Creative and spectator players always fly, so `/fly` leaves them alone.
  - It comes back after dying (Minecraft switches it off when you respawn) and after `/gmc` then `/gms`.
- **`/flyspeed <1-20>`** (Admins, `phuwmc.flyspeed`) sets your own flight speed; `/flyspeed reset` goes back to normal. It doesn't turn flight on or off, so `/fly` works as before.
  - **Mapping:** level *n* is `0.1 + (n − 1) × 0.9 / 19` in Bukkit's 0–1 flight-speed range. 1 = 0.1 (Minecraft's normal speed), 10 ≈ 0.53, 20 = 1.0 (10× normal). Other values (0, 21, `fast`) get a clear error; tab completion offers 1–20.
  - The speed lasts until you change it, rejoin or the server restarts (Minecraft resets it on join).
  - A WorldGuard Extra Flags Plus `fly-speed` region overrides it while you're inside (you're told), and restores your old speed when you leave.
  - `commands.yml` → `flyspeed.enabled: false` turns it off.
- **Join sounds** (in `spawn.yml` → `join-sounds`): what the joining player hears, what a brand-new player hears, what everyone else hears, and a different sound per rank. Every sound plays only for one player (nobody nearby hears it), so it's "client-side". Any Minecraft sound name works, and so do custom sounds from your resource pack. Vanished staff don't trigger any.

## 14. Private messages

`/msg <player> <message>` (also `/tell`, `/w`, `/m`) and `/r <message>` (also `/reply`).

- Shown as `[You → Name] message` and `[Name → You] message`, with names in their rank colour. Change the format in `commands.yml` → `private-messages.format`.
- `/r` answers whoever you last messaged or last heard from, whichever was more recent.
- Players with `phuwmc.chat.color` can use colours and gradients, and those with `phuwmc.chat.glyphs` can use `:name:` textures and symbols, just like in chat.
- Clear replies when the player is offline, when there's nobody to reply to, and when you try to message yourself.
- Muted players can't send but still receive. Vanished staff can't be found (players get "not online").
- The receiver hears a soft sound (only them). Messages are written to the console log (`log-to-console`).
- The console can message players too, and players can `/r` the console.

## 15. Playtime and coins (`playtime.yml`, `economy.yml`)

**Playtime** is all the time a player is online, AFK time included. It's saved every minute and when they leave, so a crash loses at most a minute.

| Command | |
|---|---|
| `/playtime` (alias `/pt`) | `Your playtime: 12d 4h 32m`, your place on the leaderboard and when your next reward comes |
| `/playtime <player>` | Someone else's, online or offline (Mod) |
| `/playtimetop [page]` | The leaderboard, 10 per page, with your own place |

**Coins** are whole numbers, stored in the database.

| Command | |
|---|---|
| `/coins` (also `/balance`, `/bal`) | `Your balance: ⛃ 250 Coins` |
| `/coins <player>` | Someone else's (Mod) |
| `/pay <player> <amount>` | Sends coins. Checks you have enough; no negatives, no decimals, not yourself. The other player can be offline. |
| `/givecoins <player> <amount>` | Creates coins (Admin). Always logged. |

**How coins look** is set in `economy.yml` → `currency`, and used by every coin message: balances, payments, the hourly reward, verification, first-join, community and level rewards, and the moderation menus. The symbol is chosen per player.

```yaml
currency:
  singular: "Coin"
  plural: "Coins"
  symbol: "<white>:coin_gold:</white>"   # "" for none. Players with the pack see this.
  fallback: ""                           # empty = the glyphs.yml symbol (⛃), for everyone else
  format: "<symbol> <amount> <name>"     # e.g. "<amount> <name> <symbol>"
```

- `:coin_gold:` is your resource pack's coin glyph. A player who has loaded the pack sees it. Everyone else sees `fallback`, or ⛃ from `glyphs.yml` when `fallback` is empty. A private-use pack character is never sent to someone without the pack. `/coins` and challenge rewards use this.
- `<coin>` in any PHUWMC text is the symbol, for your own messages.
- In reward messages, `<coins_amount>` is the paid amount written this way; `<coins>` is still just the number.
- Untouched reward messages from older versions switch to `<coins_amount>` once; edited ones are kept.

**Safety.** All coin changes happen one at a time on the database's own thread, each as a single step that only takes coins if they're there. So two payments at the same moment can never spend the same coins, and a crash can never leave coins taken from one player but not given to the other. Every payment, gift and reward is recorded (who, when, how much) in the `coin_log` table. The unit tests send 800 payments at once and check that no coin appears or disappears.

**Hourly reward.** Every 60 minutes of playtime pays **5 coins**, or **1 coin** if the player was AFK for more than half of that hour. The console logs each one and the player gets a message and a sound.
- It runs on the saved playtime, not a session timer: 45 minutes today and 15 tomorrow pay 5 coins, and the next reward needs another full hour.
- The time and the coins are saved together, so reconnecting or restarting can never pay an hour twice.
- Change the amounts, the interval and the AFK share in `playtime.yml`.

Placeholders: `%playtime%`, `%playtime_hours%`, `%coins%`, `%coins_name%` (and `%phuwmc_coins%` etc. through PlaceholderAPI).

## 16. Moderation (`moderation.yml`)

| Command | What it does | Default rank |
|---|---|---|
| `/ban <player> [time] [reason]` | Bans. The player sees the reason, who banned them and the time left. No time = permanent. | Mod (at most 1 day), Admin |
| `/mute <player> [time] [reason]` | Blocks chat, `/msg`, `/tell`, `/r`, `/me` and the commands in `mute.blocked-commands`. They can still read. | Mod (at most 7 days), Admin |
| `/warn <player> [reason]` | A formal warning. Offline players see it when they next join. | Mod |
| `/kick <player> [reason]` | Disconnects with the reason | Mod |
| `/freeze <player> [time] [reason]` | Teleports to spawn and holds them: no moving, jumping, flying, teleporting, commands, building, items or damage. Survives rejoining and restarts. | Mod (at most 1 day), Admin |
| `/banish <player> [reason]` | After `/banish confirm`: clears their inventory (and optionally ender chest), sets their rank to the lowest (Guest) through the rank system, and kicks them. If they're offline, the rank changes now and the inventory is cleared when they next join. | Admin |
| `/unban`, `/unmute`, `/unfreeze <player> [reason]` | Lifts it (aliases: `/pardon`) | Mod |
| `/mod [player]` | The moderation menus (the one staff command; history is in here) | `phuwmc.moderation.gui` |

**Durations:** `y` years, `m` months, `w` weeks, `d` days, `h` hours, `min` minutes, `s` seconds, combined like `1w2d`, `2d5h` or `1h30min`; `perm` for permanent. Months are 30 days and years 365.

**Who can do what:**
- Staff can only punish players of a **lower** rank (by weight in `ranks.yml`). The console can punish anyone.
- Staff without `phuwmc.moderation.unlimited` (Mods) are limited to `limits` in `moderation.yml` (ban 1 day, mute 7 days, freeze 1 day) and can't give permanent punishments.
- Mods can't lift or replace a punishment given by an Admin or the console. Admins have the final say.
- Banning someone already banned replaces the old ban (the history shows it as "replaced").

**Records.** Every action is kept in the database forever, including expired and lifted ones, and logged to the console. Online staff with `phuwmc.moderation.notify` see each action. `notify.announce-bans` / `announce-kicks` also tell everyone. Bans, mutes and freezes are checked from memory, so joining and chatting never wait for the disk, and they're loaded back at startup.

## 17. Vanish

`/vanish` (alias `/v`, Mod and up) hides you from everyone without `phuwmc.vanish.see`:
- You're not drawn, not in the tab list, and not in the server-list player count or hover list, `%online_players%` or PHUWMC's command suggestions. `/msg` to you says "not online".
- No join, quit, death or advancement messages; you don't pick up items, set off pressure plates or get targeted by mobs.
- Optionally, players see the normal quit message when you vanish and the join message when you reappear (`vanish.fake-join-quit-messages`).
- A reminder sits above your hotbar. Other staff are told when you vanish.
- It's saved, so you're still vanished after reconnecting or a restart (hidden before anyone sees you arrive).

What Paper can't hide: opening a chest still moves its lid for nearby players, and other plugins' commands may still list or accept your name.

## 18. Moderation menus (`/mod`, `moderation-gui.yml`)

`/mod` opens a menu for everything the moderation commands do (it is the only menu command: `/moderation`, `/modmenu`, `/staffmenu`, `/history` and `/modlog` were removed; a player's history is on their page). `/mod <player>` goes straight to one player. Mods and Admins have it (`phuwmc.moderation.gui`).

**Player heads show real skins, also for offline players.** A head only carries a skin when the server hands it the player's signed skin data, which it has only while they're online. So PHUWMC keeps that data from every join in `data/skins.yml`, and for someone it has never seen join it asks Mojang once in the background (the head shows the skin from the next time the menu opens). The same applies to every player head PHUWMC draws in menus.

**Main menu**

| Button | What it does |
|---|---|
| Player Management | Search by name (an exact name opens that player) |
| Online Players | Everyone online that you can see |
| All Players | Everyone who has ever joined, most recent first, with search |
| Active Bans / Active Mutes / Frozen Players | Left-click opens the player, right-click lifts it |
| Player Warnings | Every warning, newest first |
| Vanished Staff | Staff in vanish (if you can see them) |
| Moderation History | Every action: who, what, why and when |
| Your Vanish | Turn vanish on or off |
| Reload / Settings | Admins only: shows the Mod limits and reloads `moderation.yml` and the menus |

**Player page.** Their head shows their rank, ✓, level, playtime, coins, team, join date, current ban/mute/freeze, number of warnings and actions, and when they were last seen (read fresh every time the page opens). Below it are the actions you're allowed to use on them: **Ban, Mute, Freeze** (or **Unban, Unmute, Unfreeze** while active), **Warn**, **Kick** (online only), **Banish** (Admins), and their **History** (everything, with pages).

**Taking an action** is a few clicks, all inside Minecraft:
1. **How long** (ban, mute, freeze): a duration picker. **◀ Shorter** and **Longer ▶** step through the presets (1, 5, 10 and 30 minutes, 1, 6 and 12 hours, 1, 3, 7, 14 and 30 days, Permanent). The coloured bar shows where you are; click anywhere along it to jump. Every preset also has its own button. Durations over your limit are locked. **Custom duration…** opens a text box for anything else, like `2d12h`. Permanent is shown in red, everything else as Temporary.
2. **Why:** pick a ready-made reason, **Type a reason…** (a text box; for Warn it's the warning the player sees, for Kick the message on their kick screen), or no reason (the default one).
3. **Review:** the player, action, duration (temporary or permanent) and reason, each clickable to change. **Confirm** does it; **Cancel** does nothing.

Unban, unmute and unfreeze show what was given and by whom, with an optional note, then Confirm. **Banish** asks a second time, with the buttons swapped so a double click can't confirm it.

Minecraft's inventory menus can't have real sliders or typing fields, so the picker uses buttons and a clickable bar, and typing uses Minecraft's own pop-up text boxes (Java 1.21.6+). If the player goes offline while you're in the menus, bans, mutes and warnings still apply; a kick tells you they've left.

**Same rules, same records.** The menus and the commands both go through one moderation service. Rank order, Mod limits ("Mods can't ban for more than 1 day"), not undoing a higher rank's decision, staff notifications and the history all work identically. A button only appears if you may use it, and everything is checked again at the moment you confirm.

Items can't be taken out of the menus. Each form only works once and only for the person it was shown to. Every action is recorded with the staff member, player, action, reason, length and time, plus whether it came from a command or the menu.

`moderation-gui.yml` sets the menu titles, every button's item, name and lore, the duration presets and where the picker starts (`default-duration`), the ready-made reasons and the text-box wording. An untouched old `durations:` list is updated to the new presets once.

## 19. Rules and verification (`rules.yml`, `verification.yml`)

New players are asked to read the rules and accept them. Accepting **verifies** them: a green **✓** appears before their name in chat (`✓ [12] [Admin] Phuw: Hello!`), and they get a one-time reward.

- **`/rules`** shows `rules.yml` (header, rules, then a footer). Players who haven't accepted see a clickable **[ ✓ I ACCEPT THE RULES ]** button at the end; it runs `/rules accept`.
- **`/rules accept`** only works after the player has opened `/rules` in this session, so nobody accepts without seeing them.
- **Saved by UUID** in `data/phuwmc.db`: it stays across reconnects, restarts, rank changes and level changes. Verified players are never asked again.
- **Reward:** 25 coins and 100 XP by default (`verification.yml`). It's paid once per player, ever: in the same database step that records the acceptance, so double-clicking or a crash can't pay twice.
- **Reminders:** unverified players are reminded 3 seconds after joining and every 10 minutes (`reminder`).
- **Needs verification:** `/pay` (add more in `blocked-commands`). Unverified players are told to read the rules first.
- **Staff:** `/verify <player>` shows whether someone has accepted and when (Mod). `/verify reset <player>` makes them accept again (Admin); they don't get the reward a second time.
- The check mark is `symbol` in `verification.yml` (it has a hover text). By default it is `:check:`: the `check` glyph from your resource pack, or the ✔ symbol from `glyphs.yml` if the pack has no glyph by that name. `unverified-symbol` is shown for players who haven't accepted (empty by default).

Rules used to live in `spawn.yml`. If you had changed them there, they are copied into `rules.yml` the first time it's created.

## 20. Levels (`levels.yml`, `level-rewards.yml`)

Players have a level from **1 to 50**, shown before their rank in chat and in the tab list.

**XP.** Every hour of **active** play gives 100 XP (counted to the second; partial hours carry over between sessions and restarts). AFK time gives no XP, so a level always reflects real activity (AFK still earns its 1 coin an hour). Verification, community rewards and milestones add a little extra.

**The curve** gets steadily harder, so early levels come quickly and level 50 is a long-term achievement:

| Level | 2 | 5 | 10 | 15 | 20 | 25 | 30 | 40 | 50 |
|---|---|---|---|---|---|---|---|---|---|
| Total XP | 115 | 675 | 2,675 | 6,520 | 12,640 | 21,405 | 33,140 | 66,645 | 115,215 |
| Active play | ~1 h | ~7 h | ~27 h | ~65 h | ~126 h | ~214 h | ~331 h | ~666 h | ~1,152 h |

Change it with `curve` (base, factor, exponent, rounding) or set single levels with `curve.overrides`. `/level curve` lists every level. When the curve changes, everyone is moved to their new level at once.

**Earlier playtime counts.** The first time a player joins after this update, their active playtime so far is turned into XP once (`backfill-existing-playtime`). They get a message saying what it earned them.

**Colours** are set per range of levels in `tiers` (and per single level in `levels`), with HEX, gradients and branding tags:

| Levels | Default look |
|---|---|
| 1–5 | grey |
| 6–10 | green |
| 11–15 | cyan |
| 16–20 | purple |
| 21–30 | pink |
| 31–40 | gold/orange |
| 41–49 | bold gold→red gradient |
| 50 | bold red/gold gradient that **moves** (`{phase}`) in the tab list, nametags and holograms |

Rank colours stay separate and never change with the level.

**Level up.** The player sees "PHUWMC LEVEL UP! Congratulations! You've reached Level 15.", a title and a sound. Reaching level 10, 20, 30, 40 or 50 is announced to everyone (`broadcast-levels`). The chat tag and tab list update straight away.

**Milestone rewards** (`level-rewards.yml`): coins, extra XP, permissions (kept while at that level or higher) and console commands, for any level you list. Only listed levels give anything. Each milestone is paid once per player, ever, even after a reset. The defaults give coins at 5, 10, 15, 20, 25, 30, 40 and 50.

**Commands:** `/level` (aliases `/lvl`, `/levels`) shows your level, XP, a progress bar and roughly how long until the next level. `/level <player>` (Mod), `/leveltop` (everyone), `/level givexp|setxp <player> <amount>` (Admin).

## 21. Community rewards (`community-rewards.yml`)

Every **50 public chat messages** pay **5 coins and 25 XP** (both configurable, no daily cap). Playtime stays the main way to level; this is a small extra for taking part.

- Only real public chat counts. Commands (including `/msg` and `/r`), messages blocked by anti-spam, messages from muted players, messages under 3 letters or digits, and a message that's the same as the player's previous counted one don't count. At most one message counts every 3 seconds.
- Progress is saved in the database after every counted message, so leaving and rejoining changes nothing. The count and the reward are saved in one step.
- Every 10 counted messages the action bar shows `Community Rewards: 30/50 messages` (`progress-every`). Placeholders: `%community_progress%` and `%community_goal%`.

## 22. Anti-spam (`antispam.yml`)

Checks every public chat message. A blocked message isn't sent, the player gets a short explanation, and it never counts for community rewards. The limits are loose on purpose, so normal conversation is never interrupted:

| Check | Default |
|---|---|
| Cooldown between messages | 1.5 s (Guest 2 s, Patron 1 s; set per rank in `by-rank`) |
| Same message again | once per 30 s. Case, spaces, punctuation and stretched letters don't matter; short replies like "ok" or "lol" may repeat |
| Flood | at most 5 messages in 8 s |
| Repeated characters | more than 5 in a row are **shortened** ("heyyyyyyyy" → "heyyyyy"); numbers are never changed |
| Capitals | messages with 8+ letters and over 70% capitals are sent in **lower case** |
| Formatting | more than 8 colour codes/tags (only matters for players allowed to use colours) |
| Auto-mute | off by default; when on, 6 blocked messages within 60 s mute the player for 5 minutes through `/mute` (so it's in the `/mod` history) |

Mutes are checked first: a muted player sees the mute message, never an anti-spam warning. Mods and Admins (`phuwmc.antispam.bypass`) aren't checked.

## 23. First join (`first-join.yml`)

The first time a player ever joins:
- Everyone sees **"Steve has joined for the first time!"** in yellow, right after the normal join message (so it looks like Minecraft's own join line).
- The new player gets a welcome message and title (instead of `spawn.yml`'s "welcome back" lines), then the rules reminder.
- They receive **10 coins** as a welcome gift, recorded in the coin history.

"First join" is decided once per UUID in the database, together with the gift, so it can never happen twice, even after a world reset. Players who had joined before this update count as returning players and don't get the gift.

## 24. Hidden commands (`commands.yml`)

Players only see the commands meant for them; operators see and use everything as normal.

- **Tab completion** only lists PHUWMC's commands that the player's rank may use, plus `allowed` (by default `/trigger`, which datapacks use). Vanilla commands such as `/me`, `/list`, `/help`, `/plugins` and `/version` are gone.
- **Typing a hidden command**, including every `namespace:command` form (`/minecraft:me`, `/bukkit:plugins`, `/phuwmc:pay`), gives "Unknown or incomplete command" instead of running it. This also closes `/me` as a way around mutes and anti-spam.
- `mode: hide-vanilla` hides only Minecraft/Bukkit/Paper commands instead, if you add other plugins and don't want to list their commands in `allowed`.
- Permissions still decide what anyone can run; hiding never gives a command to anyone. The console is never affected. Ops (or `phuwmc.commands.seeall`) see everything.

## 25. Branding (`branding.yml`)

One palette for the whole plugin, built around **PHUWMC red `#ED1C43`**:

| Tag | Colour | Used for |
|---|---|---|
| `<primary>` | `#ED1C43` | headers, the `[PHUWMC]` prefix, the logo |
| `<primary-dark>` | `#B3122F` | borders, separators |
| `<primary-light>` | `#FF5A75` | gradient ends |
| `<highlight>` | `#FFB3C1` | commands to type, clickable text |
| `<accent>` | `#F5B841` | coins, rewards, levels |
| `<success>` | `#3DDC84` | the verified ✓, confirmations |
| `<info>` | `#4FC3F7` | tips |
| `<error>` | `#FF5555` | problems |
| `<text>`, `<muted>` | `#E8E8E8`, `#9AA0AE` | text, hints |
| `<background>`, `<surface>` | `#15171D`, `#252934` | website and menus |

Gradients are tags too: `<brand>PHUWMC</brand>` (red shimmer) and `<prestige>` (gold), with an optional phase for animations (`<brand:0.5>`). Change a colour in `branding.yml`, run `/phuwmc reload`, and every message using the tag follows. The Creator Studio uses the same colours. Rank colours are separate and never change with the branding.

Red is used for emphasis rather than everywhere: commands are soft rose, values white, coins gold, and success green.

**Existing servers:** the first start of this version recolours the default texts in your `messages.yml`, `config.yml`, `tab.yml`, `motd.yml`, `spawn.yml` and `moderation.yml` to the new palette, adds the ✓ and level to `chat.yml` and the tab list, and replaces the old default server icon with the PHUWMC logo. **Only values still exactly as shipped are changed; anything you edited is kept.** It runs once (recorded in `data/applied-upgrades.yml`).

## 26. Announcements (`announcements.yml`)

Messages broadcast to everyone online on a timer. The Creator Studio's **Announcement Editor** (`studio/announcement-editor/`) edits this file with a live chat preview (see the Creator Studio section).

```yaml
first-delay: 2m      # wait after a start or reload before the first one
min-gap: 30s         # at least this long between any two announcements
style: announcement  # a style from messages.yml (see below)
spacing: true        # an empty line above and below each one
header: ""           # extra lines around every announcement
footer: ""
sound: [...]         # played to everyone who receives one

announcements:
  discord:
    enabled: true
    interval: 10m          # 30s, 10m (minutes), 2h, 1h30m
    mode: rotate           # rotate (in order), random, or fixed (always the first)
    permission: ""         # optional: only players with this permission
    worlds: []             # optional: only these worlds
    messages:
      - |
        <brand><bold>PHUWMC</bold></brand> <dark_gray>»</dark_gray> <white>Discord
        <gray>Join our Discord to stay up to date with server news!
        <click:open_url:'%discord_link%'><highlight><underlined>Click here to join</underlined></highlight></click>
```

- **Text:** every announcement can use:
  - HEX (`<#ED1C43>`), gradients and the branding tags
  - `<bold>`, `<italic>`, `<underlined>`, `<strikethrough>`
  - Unicode, resource pack glyphs (`:check:`) and named prefixes (`<prefix:announcement>`)
  - clickable and hoverable text
  - per-player placeholders (`%player_name%`, `%level%`, …)
  - several lines with `|`, with blank lines between them
- **Timing:** one timer checks once a second and sends at most one announcement at a time, so two never arrive together.
  - While nobody is online, nothing is sent and nothing piles up.
  - Each announcement's place in its rotation and its last send time are saved in `data/announcements.yml`, so after a restart the rotation carries on and the intervals are kept (after `first-delay`).
- **Safety:** broken entries (bad interval, no messages, unknown style) are skipped with a clear warning in the console; the others keep running. An interval under 10 seconds is raised to 10 seconds.

| Command | What it does |
|---|---|
| `/announcements` | Help |
| `/announcements list` | Every announcement: on/off, interval, mode, number of messages, when it's next |
| `/announcements toggle <id>` | Switch one on or off. Only its `enabled:` line in `announcements.yml` changes; the rest of the file stays exactly as you wrote it |
| `/announcements broadcast <id> [n]` | Send it now (optionally message number `n`) |
| `/announcements preview <id> [n]` | Show it only to you |
| `/announcements next [send]` | What's next and when (`send` sends it now) |
| `/announcements reload` | Reload `announcements.yml` (also `/phuwmc reload announcements`) |

Permission: `phuwmc.announcements` (Admin).

### Message styles (`messages.yml`)

Announcements use a formatting system that any message can use, so command feedback can be customised the same way:

- **`prefixes`:** named prefixes. `<prefix>` is the main one, `<prefix:staff>` a named one.
- **`styles`:** named looks.
  - Each is a template where `<message>` is the text, e.g. `success: "<prefix><success><message>"`.
  - The built-in styles are `default`, `info`, `success`, `error`, `denied`, `notify`, `staff`, `announcement` and `plain`, and you can add your own.
- **Messages:** any message can stay one line (shown in the `default` style, exactly as before) or become a section:
  ```yaml
  no-permission:
    style: error
    text: "You can't do that."   # or a list of lines
    channel: chat                # or actionbar
    sound:
      - sound: minecraft:block.note_block.bass
  ```

The `/announcements` replies are written this way as examples. Other commands can move over one message at a time, without code changes.

**Ready for the Creator Studio.** Each announcement is plain data: id, enabled, interval, mode, messages, style, spacing, permission and worlds. The file is checked and loaded the same way whoever writes it, so a future Studio editor can create, edit, preview and switch announcements by writing this same file.

## 27. Voting (CustomVoting + `/phuwmc reward`)

PHUWMC does not run voting. It does not listen for votes, it does not open a vote port, and it does not register `/vote`. **[CustomVoting](https://www.spigotmc.org/resources/customvoting-1-14-26-3.28103/)** does the vote sites, `/vote`, vote parties, streaks and top voters. **NuVotifier** receives the votes. PHUWMC only pays coins and XP when a reward command asks it to. It does not depend on either plugin: the server starts the same way if they are not installed.

**Install**
1. Put **NuVotifier** and **CustomVoting** in `plugins/` and restart. NuVotifier listens on port 8192 by default, the port PHUWMC used before 1.0.1, so a host port that already forwards to 8192 (for example Minehut's TCP port) keeps working. PHUWMC itself never binds that port.

**Old keys, if that folder is still there**

PHUWMC no longer reads `plugins/PHUWMC/data/votifier/`. If it is left over from before 1.0.1, move the keys yourself so the vote sites keep working. Do not paste a key or a token into chat, a ticket, git, or this file.

1. Stop the server.
2. Copy `public.key` and `private.key` from `plugins/PHUWMC/data/votifier/rsa/` into NuVotifier's `plugins/Votifier/rsa/`, replacing the two files NuVotifier generated. Keep those filenames.
3. Open `plugins/PHUWMC/data/votifier/tokens.yml`. Copy the value of `tokens.default` into NuVotifier's `plugins/Votifier/config.yml` under `tokens:` as `default:`.
4. Start the server. The vote sites do not need new keys.
5. If `plugins/PHUWMC/data/votifier/` was never there, skip this. Use the keys NuVotifier generated, and register those with the vote sites.

**The reward command**

In CustomVoting (`/votesettings` → Rewards, or its config), add this command and leave CustomVoting's money reward at 0. That money is paid through Vault, and PHUWMC coins are not a Vault economy, so a money reward would not pay PHUWMC coins. One command is the whole payout:

```
phuwmc reward %PLAYER% <coins> <xp> vote
```

Replace `<coins>` and `<xp>` with the amounts you want, for example `phuwmc reward %PLAYER% 15 50 vote`.

**Test**

As an operator, run CustomVoting's `/fakevote <name>`. One vote runs that command once. The console logs `[Rewards] ... paid <name> <coins> coins and <xp> XP (vote)`. An online player sees `rewards.for-vote` in messages.yml ("Thanks for voting!"). An offline player who has joined before is paid into their balance. A name that has never joined is refused.

**What players can type**

`/vote`, `/votes` and `/votetop` are in `commands.yml` under `command-visibility.allowed`, so PHUWMC's command allowlist does not hide them. CustomVoting's own permissions still apply (`customvoting.vote` and `customvoting.votetop` are on for everyone by default). Admin commands such as `/fakevote`, `/votesettings` and `/voteparty` stay hidden from normal players; operators see every command. Servers that still have the default allowlist (`trigger` only) gain these three labels on startup. If you already changed `allowed`, add `vote`, `votes` and `votetop` yourself, or players are told the command does not exist. Add any other CustomVoting label the same way when a rank that is not an operator should use it.

**What PHUWMC does**

- Pays the coins and XP from that one command, once, including level-ups and milestone rewards, and logs it.
- Shows `rewards.for-vote` when the reason's first word is `vote`. Remove that line and the player sees `rewards.received` instead.
- Lets CustomVoting's PlaceholderAPI placeholders through in the HUD, tab list, holograms and announcements: `%CV_PLAYER_VOTES%`, `%CV_SERVER_VOTES%`, `%CV_VOTE_PARTY_UNTIL%` and the rest.
- Ignores a leftover `modules.votes` line in config.yml. The console says voting was removed in 1.0.1 and that the line can be deleted. Deleting it changes nothing else.

**What PHUWMC does not do**

- It does not receive votes, open port 8192, register `/vote`, or ship `votes.yml`.
- It does not grant `votifier.*`, `customvoting.*` or `phuwmc.vote`.
- It does not pay a second time. Nothing in PHUWMC listens for a vote. The old `votes` table in `data/phuwmc.db` is kept and unused; new votes are not written there, and nothing is deleted from it.

## 28. Teams (`teams.yml`, `/team`, `/topteams`)

Players can form teams of up to 10 (`max-members`). The player who creates a team leads it.

| Command | |
|---|---|
| `/team create <name>` | Start a team (3 to 16 letters, numbers, `-` or `_`) |
| `/team invite <player>` | Leader: invite an online player. They get clickable **[Accept]** and **[Deny]**; the invite lasts 5 minutes (`invite-expiry`). |
| `/team accept`, `/team deny` | Answer an invite |
| `/team info [team or player]` | Members (online in green, the leader marked ★), total levels and coins, score and place |
| `/team list` | Every team |
| `/team tp <player>` | Teleport to an online teammate |
| `/team leave` | Leave. The leader first passes it on with `/team transfer <player>`, or closes it with `/team disband` (asks to confirm). |
| `/team kick <player>` | Leader: remove a member (online or not) |
| `/topteams [page]` (also `/teamtop`) | The leaderboard, 10 per page, with your team's place |

**`/team tp`** costs 1 coin (`teleport.cost`) and starts a 3-second countdown (`countdown-seconds`). Moving more than half a block, the teammate leaving, or being frozen cancels it. The coin is only taken when the teleport actually happens, and refunded if it's blocked. It's a separate command, so `/tp` and other plugins' teleports are untouched.

**Score.** `/topteams` ranks teams by **all their members added up**:

```
score = total levels × 100 + total coins × 1
```

So one level counts as much as 100 coins. Change the weights in `top.level-weight` and `top.coin-weight`, and set `top.min-members` to leave very small teams off the leaderboard.

**Placeholders:** `%team%`, `%team_members%`, `%team_leader%`, `%team_rank%`. For a leaderboard hologram, `%topteam_1_name%`, `%topteam_1_score%`, `%topteam_1_members%`, `%topteam_1_level%` (total levels) and `%topteam_1_coins%` (total coins), with 1 to 10 for the place. The chat hover shows the team for players in one.

## 29. Studio Link (`studio-link.yml`, `/studio`)

The Creator Studio can send files straight to the server. **Nothing changes until an admin runs `/studio apply`.**

1. `/studio link` (Admins, `phuwmc.studio.admin`) gives a one-time code, valid for 10 minutes.
2. In the Studio, click **Not linked to a server** at the bottom of the sidebar (or any **Send to server** button) and enter your server's address, the Studio Link port (8164 by default; it must be open on your host) and the code. The sidebar then shows **Linked to <server>**. The link is kept in that browser only; click it again to link another server or unlink.
3. Send files with **Send to server**: in the Announcement Editor and HUD Studio next to Download, in the Hologram Animator's Export dialog, and **Send pack to server** in Rank Studio. Admins online are told, and `/studio status` lists what's waiting.
4. `/studio apply [file]` checks each file, backs up the current one into `backups/<date>/`, puts the new one in place and reloads that part of the plugin. `/studio discard` throws them away.

Only `announcements.yml`, `hud.yml`, `holograms/<name>.json` and `resourcepack/phuwmcpack.zip` are accepted, each up to `max-upload-mb`. A wrong code or token is refused, and too many wrong tries from one address are blocked for a minute. `/studio unlink` forgets every linked Studio.

## 30. HUD (`hud.yml`, `/hud`)

Each player gets their own **hotbar HUD** (see [Hotbar HUD](#49-hotbar-hud-hudyml)), **sidebar**, **boss bars** and an optional always-on **action bar**, drawn for them, so placeholders show their own values.

- **Sidebar presets** (`sidebars:`): each has a title (one line, or frames that rotate), up to 15 lines, and optional `worlds` and `permission`. A player gets the first preset that matches them, so you can have one for the lobby and one for survival, or one for staff. No score numbers are shown on the right.
- **The default sidebar** shows the server logo as its title, the rank's tag (its glyph, `%rank_prefix%`) and name, level and level bar, coins, playtime, team and players online. `%rank%` is the rank's *name*; `%rank_prefix%` is its tag.
- **The logo in the sidebar:** `%logo%` in a sidebar title shows the logo at a size made for the sidebar (`%logo_hud%`, set by `logo.hud` in resourcepack.yml). It reaches up above the sidebar and down into its first line, which is why the default sidebar starts with an empty line.
- **Boss bars** (`boss-bars:`): text, colour, style and progress. Progress can be a placeholder, e.g. `%xp_progress%` for level progress. The example ships switched off.
- **Action bar** (`action-bar:`): a line above the hotbar, refreshed every 2 seconds. Switched off by default.
- `/hud hotbar|sidebar|bossbar|actionbar|all [on|off]` lets each player hide parts for themselves (remembered), and `/hud layout [name]` picks a hotbar HUD layout. `/hud title <player|all> <title> [| subtitle]` (`phuwmc.hud.admin`) shows a title.
- The sidebar gives each player their own scoreboard, so vanilla scoreboard teams or objectives from datapacks don't show for players who have a sidebar.

## 31. NPCs with FancyNpcs

PHUWMC has no NPCs of its own: use **[FancyNpcs](https://hangar.papermc.io/Oliver/FancyNpcs)** (`/npc`). The two are tested together on Paper 26.3, and PHUWMC's data shows up in your NPCs.

- **PHUWMC placeholders in NPCs:** install **PlaceholderAPI**. Then every PHUWMC placeholder works in FancyNpcs as `%phuwmc_<name>%`, in display names, hologram lines and even skins:
  - `/npc displayname shop <gold>Shop <gray>(%phuwmc_online_players% online)`
  - a leaderboard NPC that wears the richest player's skin: `/npc skin top1 %phuwmc_top_coins_1_name%` and `/npc displayname top1 <accent>#1 %phuwmc_top_coins_1_name% <gray>%phuwmc_top_coins_1_value%`
  - the same for `top_level_N`, `top_playtime_N` and `topteam_N` (see [Leaderboards with player heads](#leaderboards-with-player-heads)).
- **PHUWMC commands from NPCs:** give an NPC a player-command action, e.g. `/npc action shop ANY_CLICK add player_command vote` for the vote menu, or `spawn`, `rules`, `team info`, `discord`. These work for every player.
- **Other plugins' commands from NPCs:** PHUWMC hides other plugins' commands from players (`command-visibility` in `commands.yml`). If an NPC makes a player run another plugin's command, add that command to `command-visibility.allowed`. Commands an NPC runs as the console are never affected.
- `/npc` is FancyNpcs' command; as with other admin commands, only ops and staff with FancyNpcs' permissions see it.
- **Resource pack glyphs in NPCs:** with PlaceholderAPI, `%phuwmc_glyph_<name>%` puts any glyph from your pack (the same names as `/glyphs` and `:name:`) into display names, hologram lines and dialogue, mixed with ordinary text, colours and HEX: `/npc displayname shop %phuwmc_glyph_coin_gold% <#FFD700>Shopkeeper`. In `/glyphs`, **shift-click** a glyph to put its placeholder in your chat box. It is written as MiniMessage with the glyph's font, so FancyNpcs draws the texture, and a player without the pack gets the glyphs.yml symbol instead (never an empty box). Nothing changes in your pack. You can also type `<font:phuwmc:ranks>` yourself around a character; a pasted private-use character without its font shows as a box. *Tested:* the placeholders through `papi parse` on the CI server. *Not tested:* how FancyNpcs itself draws them, because no game client could look at an NPC in CI; check one NPC in game first (see the test list).

## 32. WorldGuard and nightcore

Both are optional. PHUWMC finds them when they're installed, and `/phuwmc integrations` shows what it's doing with each one (and PlaceholderAPI, FancyNpcs and DiscordSRV). They're tested together with PHUWMC on Paper 26.3 in every CI run.

**[WorldGuard](https://modrinth.com/plugin/worldguard)** (needs WorldEdit):

- **Spawn protection steps aside inside regions.** PHUWMC protects a circle around spawn (`spawn.yml`). Inside a WorldGuard region, WorldGuard's flags decide building, interacting, PvP and explosions instead, so a region you set up at spawn (a build area, a PvP arena) works the way you flagged it. PHUWMC still handles hunger, fall damage and the void there. Set `protection.worldguard-regions-decide: false` to have PHUWMC protect the whole circle as well.
- **Ambient sounds by region:** `region: spawn` instead of `location`/`range` plays a sound to everyone inside that region, whatever its shape (see [Ambient sounds](#35-ambient-sounds-ambient-soundsyml)).
- **`%region%`** is the region a player is in (the highest-priority one, empty outside regions). It works in the HUD, scoreboard, tab list and chat, and as `%phuwmc_region%` through PlaceholderAPI.
- PHUWMC never undoes something WorldGuard has blocked (it only ever blocks more), so flags such as `pvp`, `build`, `send-chat` and `entry` keep working with `/spawn`, `/team tp`, chat and moderation.
- `/phuwmc integrations x y z [world]` lists the regions at a spot, highest priority first.
- **The AFK Pool can be a region** (`afk.yml` → `pool.region`) or any region with PHUWMC's own flag `phuwmc-afk-pool: allow`; see [AFK Pool WorldGuard flag](#afk-pool-worldguard-flag) and the flags to leave off the pool region.
- **WorldGuard Extra Flags Plus** works next to PHUWMC (tested in CI). Its `fly-speed` flag overrides `/flyspeed` inside a region, `fly` overrides `/fly`, and its `hide-players` hides players separately from `/hideplayers` (leaving the region shows them again even if `/hideplayers` is on; type it again).

**[nightcore](https://modrinth.com/plugin/nightcore)** is the library NightExpress's plugins run on (ExcellentShop, ExcellentCrates and others). PHUWMC doesn't need it and still runs without it (everything PHUWMC does stays inside PHUWMC). When nightcore is installed:

- **PHUWMC coins become a nightcore currency** with the id `phuwmc_coins` (`economy.yml` → `nightcore`). Put that id where a NightExpress plugin asks for a currency, and shops, crates and rewards are priced in PHUWMC coins.
- Every purchase and reward goes through PHUWMC's own coin ledger: balances stay in `data/phuwmc.db`, `max-balance` still applies, a purchase the player can't afford changes nothing, and each change is in `coin_log` with kind `nightcore`.
- PHUWMC starts before ExcellentShop, ExcellentCrates, ExcellentJobs, ExcellentQuests, ExcellentClaims and SunLight, so the currency is there when they load.
- `/phuwmc integrations <player>` reads a balance back through nightcore, the same way those plugins do.

## 33. Gameplay: sleep, homes, /back, /tpa, staff /tp, graves, portals

Each has its own file and can be switched off in `config.yml` (`modules:`). Messages are in `messages.yml` (`sleep:`, `homes:`, `back:`, `tpa:`, `graves:`), and coin amounts use the coin symbol from `economy.yml`.

### Multiplayer sleep (`sleep.yml`)

- The night is skipped once **25%** (`percentage`) of the players in the Overworld are asleep, rounded up: 1 of 1–4 players, 2 of 5–8, and so on. Rain and thunderstorms are cleared at the same time (`clear-weather`).
- It uses Minecraft's own rule (`playersSleepingPercentage`), so beds, the falling-asleep delay and waking up are exactly vanilla. PHUWMC sets the percentage, puts the old value back if the module is switched off, and tells everyone in the world who is sleeping and how many more are needed.
- Players in the Nether or the End never count, and nor do spectators, AFK players (`ignore-afk`) or vanished staff (`ignore-vanished`).

### Homes (`homes.yml`, `/home`)

- `/home set <name>`, `/home <name>`, `/home list` (click a home to go), `/home delete <name>`. `/home` alone goes to your only home, or lists them.
- How many homes comes from the rank: `limits: {default: 1, patron: 3}`. Add any rank id from ranks.yml. Setting an existing name moves that home and doesn't count again.
- Homes are stored in `data/phuwmc.db` with the world, position and facing, so they survive restarts. If a home's world isn't loaded, the player is told instead of being teleported.
- Names are a–z, 0–9, `-` and `_`, up to 16; command words (`set`, `list`, `delete`...) can't be names.
- Optional stand-still countdown (`teleport.countdown-seconds`, 0 by default).

### `/back` (`back.yml`)

- Takes you back to where you last teleported **from**: before `/home`, `/spawn`, `/tp`, `/tpa`, `/team tp` or `/back` itself. Ender pearls, portals and PHUWMC's own teleports (joining at spawn, the void rescue, being frozen) don't count.
- The place is saved on the player, so it survives a restart.
- **It costs 5 coins** (`cost`) and asks first:
  1. `/back` shows where it goes and the price, with a **[Confirm]** button.
  2. `/back confirm` (within 30 seconds) starts a 3-second countdown. Stand still.
  3. The coins are taken only when the teleport happens. Moving, the place becoming unavailable or the teleport failing costs nothing. Confirming twice doesn't start a second countdown.
- Without enough coins, it says how many you have.
- **Free from the AFK Pool:** while a player stands in the AFK Pool, `/back` costs nothing (the confirm message says so), so coming back from being AFK is free. Anywhere else it's the normal price.

### Teleport requests (`tpa.yml`)

- `/tpa <player>` asks to go to them. `/tpahere <player>` asks them to come to you.
- The other player answers with `/tpaccept` or `/tpdeny` (also `/tpyes` and `/tpno`), or clicks **[Accept]** or **[Deny]** (the click runs `/tpaccept <their name>`).
- Requests expire after 60 seconds. There is a 10-second wait between requests. `/tpacancel` takes yours back.
- `/tptoggle` stops requests reaching you; staff with `phuwmc.tpa.bypass` still can.
- The player who gets a request hears the XP pickup sound (`request-sound` in tpa.yml; `[]` turns it off). Only they hear it, and nothing plays when requests are turned off.
- The player who moves stands still for 3 seconds (the same countdown as `/team tp` and `/back`). `cost` charges them only if it happens; it's 0 by default. `/back` works afterwards.

### Staff-only `/tp`

- Minecraft's own `/tp` and `/teleport` are for **Mods and Admins only**. The Mod rank grants `minecraft.command.teleport` and `minecraft.command.tp` in ranks.yml (added to existing files once), and Admins inherit them. No countdown, no cost.
- Everyone else doesn't see `/tp` in the command list or tab completion, and typing it gets "Unknown command". The command allowlist now shows a Minecraft command to players whose rank grants its permission by name; permissions everyone has by default, like `/me`, still stay hidden. The server checks the permission when the command runs as well.
- **The moderation dashboard:** a player's profile has a **Teleport to <player>** button for staff who may use `/tp`, while that player is online. It runs exactly `/tp <player>` as you, with the same permission, and tells you if they've just left.

### Graves (`graves.yml`, `/graves`)

- **When a player dies, everything they would drop goes into a grave** where they died: a block with their head on it, with their name, item count and time left above it.
- **Collecting:**
  - The owner right-clicks it to get everything back exactly as it was: enchantments, names, lore, custom model data, shulker contents. Items that don't fit drop at their feet.
  - Their XP is kept and given back too (`keep-xp`).
  - The player is told where the grave is, on death and again after respawning.
- **Protection:**
  - Only the owner can open it until it expires (`expire-after`, 2h).
  - It can't be broken, blown up, pushed by pistons or washed away.
- **Nothing is lost or doubled:**
  - The grave is saved in `data/phuwmc.db` before the block appears; if saving fails, the items drop as normal.
  - Opening it marks it collected in the database first, in one step that only one click can win. If the player leaves at that moment, the grave is kept.
  - Graves survive restarts and chunks unloading, and the name reappears when the area loads.
- **Where it goes:**
  - The death spot, or the nearest free block within `search-radius`.
  - Death in the void uses the top block of that column.
  - If there's nowhere at all (the End's void), the grave has no block and the player collects it with `/graves claim <id>`.
- **Expiry (`on-expire`):**
  - `unlock`: anyone may open it (the default).
  - `drop`: the items fall out there.
  - `delete`: the items are gone.
- **Staff (`phuwmc.graves.admin`, Admins):**
  - `/graves list [player]` lists open graves.
  - `/graves inspect <id>` shows the items without taking them.
  - `/graves recover <id> [player]` gives them to you or to a player.
  - `/graves tp <id>` goes to a grave.
- Works in every world and dimension. `disabled-worlds` turns it off per world. With `keepInventory` on, no grave is made.

### Custom Nether portals (`portals.yml`)

- Build a frame of obsidian (and **crying obsidian**, `crying-obsidian: true`) of **any shape**: an arch, a circle, an L, a staircase. It must be closed all the way round in one flat upright plane. Light it with flint and steel or a fire charge.
- Normal rectangles light the vanilla way. For other shapes, PHUWMC fills the enclosed space with ordinary portal blocks.
- **Travel and linking are vanilla:** the blocks are real portal blocks, so going to the Nether, finding or building the portal there and coming back all work as usual. Breaking a frame block breaks the portal.
- **No accidents:**
  - Only fire lit by a player counts.
  - The frame must have no gaps, and the inside must be empty (air or fire).
  - The size is limited: `max-width`, `max-height` and `max-blocks`; vanilla's largest is 21×21.
- Works in the Overworld and the Nether (`worlds` to choose).

## 34. Locator heads (`locator.yml`)

Minecraft's locator bar (above the hotbar, 1.21.6+) shows nearby players as coloured dots. With locator heads on, each player shows as **their own face**.

- The bar can only draw pictures from the resource pack, so PHUWMC saves each player's face (cut from their skin, hat layer included) in `data/faces/` when they join, and adds the faces to the pack it serves (your `phuwmcpack.zip` isn't changed).
- A new face is in the pack from the next server restart or `/resourcepack reload`, so everyone online always has the same pack. Until then a brand-new player shows as a normal dot.
- `color: white` keeps faces in their real colours (the bar tints its icons otherwise). Skins are downloaded again every `refresh-skins-every` (7 days).
- Needs a resource pack and an online-mode server, since skins come from Mojang.
- **When your host sends the pack** (Minehut's Resource Packs page, or `hosting.mode: url`), PHUWMC can't add faces to that pack, so it serves a small **second pack with only the faces** (`phuwmc-faces.zip`) on `hosting.port` (8163) and sends it as well; Minecraft stacks the two. On Minehut, add a TCP port with internal port **8163** and put the address and External Port it shows in `resourcepack.yml` → `hosting.public-address`, e.g. `"ext1.minehut.me:10763"` (without the "TCP" label Minehut shows in front of it). `/resourcepack check` shows the faces pack's link; the console logs who loaded it, or why a download failed. `hosting.extra-pack: false` turns it off.
- **If the faces pack won't download** ("1 out of 1 pack(s) failed to download"): `/resourcepack check` test-downloads it from this machine and from its public link, and says what answers at that address (nothing, NuVotifier, or something else). A Minehut TCP port does one job: the vote port can't also serve packs.
- **No port to spare?** `/resourcepack combine` writes `resourcepack/upload/phuwmc-combined.zip`: your host's pack plus everyone's faces, one pack. Upload it on your host's resource pack page. While the host's pack has the faces, PHUWMC sends no second pack; faces of players who join later appear after the next combine and upload.
- Mods such as *Locator Heads* draw heads on the player's own computer instead; they work only for players who install them, and need nothing from the server.

## 35. Ambient sounds (`ambient-sounds.yml`)

Sounds that play now and then to players near a spot (a fountain, a forest, a cave) or anywhere in a world (wind, distant birds). Each player hears them on their own timer, and only they hear their copy, so it costs almost nothing. Vanilla sounds and your resource pack's own sounds both work.

```yaml
sounds:
  spawn-birds:
    world: world
    location: [0, 70, 0]   # leave out to play anywhere in the world
    range: 32
    pool:                  # one is picked at random each time
      - sound: minecraft:entity.parrot.ambient
        volume: 0.6
        pitch: [0.9, 1.2]  # a random pitch in between
        weight: 3          # picked 3 times as often
    interval: 6s-15s       # time between plays, random in this range
    category: ambient      # which volume slider controls it
    time: day              # any, day or night
```

With WorldGuard installed, `region: <id>` (instead of `location` and `range`) plays a sound to everyone inside that region.

The examples in the file are switched off (`enabled: false`); set your own spots and switch them on, then `/phuwmc reload ambient`.

## 36. Custom textures and the resource pack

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
- **Export phuwmcpack.zip** builds the complete pack:
  - `pack.mcmeta` (format 97 for 26.3)
  - `pack.png`
  - the font JSON
  - the textures
  - `phuwmc-glyphs.json`, the names the plugin reads
- **Import pack** loads an exported pack back in for editing. Your work is also kept in the browser between visits.

### 2. Install it

**The server's pack is always `plugins/PHUWMC/resourcepack/phuwmcpack.zip`.** No other file is read or sent. An older `pack.zip` is renamed to `phuwmcpack.zip` once (with a console line), other ZIPs in the folder are ignored with a warning, and the `served-pack.zip` copy older versions wrote is deleted.

1. Put the export (`phuwmcpack.zip`) in `plugins/PHUWMC/resourcepack/`, or send it from Rank Studio with **Send pack to server** and run `/studio apply`.
2. Run `/resourcepack reload`. The console prints one line: how many glyphs it found and from where, the pack's format and the server's, the size and SHA-1, how it is sent, and the result of the pack check.
3. Use the textures anywhere, for example `prefix: "<glyph:helper>"` with `prefix-color: "white"`. White keeps a texture's real colours, because Minecraft tints textures with the text colour. `/resourcepack glyphs` lists every texture; click one to copy its tag.

**The pack check.** Every time the pack loads, PHUWMC checks it the way Minecraft reads it and prints anything wrong in the console:
- `pack.mcmeta`: present at the top of the ZIP (not inside a folder), a description, valid `min_format`/`max_format`, and whether they include the server's own format (read from the server jar, e.g. 97.1 for 26.3).
- Every JSON file parses; fonts have valid providers; every bitmap's image exists, is a real PNG and splits evenly into its characters; `ascent` is not above `height`; no character is drawn twice in a font.
- Every glyph name in `phuwmc-glyphs.json` points to a character the font really draws (otherwise `:name:` would show a box). A pack made without Rank Studio still gets glyph names: one per image, from its file name.
- Sounds in `sounds.json` and textures in models that aren't in the pack, paths Minecraft ignores (capital letters, spaces), duplicate files, and the 250 MB limit.
- A Rank Studio project file (`.phuwmcpack`, which is JSON) renamed to `.zip` is recognised and explained.

Errors don't stop the pack being sent unless it can't be used at all (not a ZIP, no `pack.mcmeta`); then the previous pack stays.

### 3. How players get it (`resourcepack.yml`)

- **Hosting (`hosting.mode: self-host`, the default):** the plugin serves the pack itself from port **8163**, at `http://<address>:8163/<sha1>/phuwmcpack.zip`. Open that port on your host, the same way as the game port.
  - What is sent is `phuwmcpack.zip` plus PHUWMC's additions (the logo and the locator-bar faces), built in memory; `phuwmcpack.zip` itself is never changed or copied. The checksum sent is that of exactly those bytes. `phuwmc-additions: false` sends `phuwmcpack.zip` exactly as it is.
  - When the pack changes, the previous version stays downloadable for 10 minutes, so a player sent the old link mid-update doesn't fail.
  - The download address is built from the address each player used to join. Set `public-address` if that doesn't reach the machine: behind a proxy, or a domain with an SRV record (the domain's IP isn't the server's).
- **Your host sends the pack (Minehut's Resource Packs page, or `resource-pack=` in server.properties):** with `hosting.mode: auto` (the default) PHUWMC notices and steps aside. It doesn't send a pack itself or open a port; it downloads the pack your host sends to learn the glyph names. You upload and update the pack in **one place: your host's page**. If that pack has no logo, PHUWMC writes `resourcepack/upload/phuwmcpack.zip` (the same pack with the logo added) and the console says to upload that one on your host's page in place of the old one, then restart. Existing servers switch from `self-host` to `auto` once.
- **Hosting (`hosting.mode: url`):** upload `phuwmcpack.zip` somewhere and put its **direct download** link in `hosting.url`. On every load PHUWMC downloads that link itself, checks it, and sends players the checksum and glyph names of what is really there, so they always match. If it differs from your local `phuwmcpack.zip`, or the link is broken or a web page, the console says so. PHUWMC can't change a file it doesn't send, so for the logo it writes **`resourcepack/upload/phuwmcpack.zip`**: your pack with the logo added. Upload that file to your link instead and run `/resourcepack reload`, and `%logo%` works (the console says so while the logo is missing). Locator faces still need self-hosting.
- **On join:** players are asked to download it (`prompt`, after `delay-ticks`).
- **Required:** with `required: true`, players who decline are kicked with *"This server requires you to install the resource pack"*, plus instructions. They can rejoin and accept. A failed download gets its own message. Staff with `phuwmc.resourcepack.bypass` are never kicked.
- **Changing the pack:** after `/resourcepack reload` with a new pack, everyone online gets it again (`resend-on-change`).
- **Commands:**
  - `/resourcepack` lets players download it again.
  - `/resourcepack info` shows the file, checksum, hosting and download address.
  - `/resourcepack check [player]` lists the check results, shows the exact link and SHA-1 a player is sent, then **downloads that link** from the server and says whether it matches. (Some hosts can't reach their own public address even when players can; then try the link in a browser.)
- **When a player's download fails,** the console names the player, the link and the usual cause (port not open, wrong address, or a pack their game couldn't apply).

**Limitations:**
- **Players without the pack** see empty boxes where textures should be. The tab list and nametags look the same to every player, so they can't show text instead to just those players. That's why the pack is required by default.
- **The server list (MOTD)** is drawn before the pack downloads, so don't use textures there. Colours and gradients are fine.
- **Bedrock players** (Geyser) can't use Java resource packs.

## 37. PHUWMC Creator Studio

`studio/` is a set of browser tools for PHUWMC. Open `studio/index.html` by double-clicking it. It needs no install, no server and no internet, and work in every tool is autosaved in the browser.

Every page has the same sidebar: the logo, a search box (press `/` to jump to it, Enter opens the first match), and every tool in one list. Click the heart next to a tool to pin it to the top under **Favourites** (kept in that browser). On a phone the list opens from the menu button in the top bar. The interface uses a recreation of Minecraft's font ([Minecraft Font](https://github.com/IdreesInc/Minecraft-Font) by Idrees Hassan, SIL Open Font License, in `studio/assets/fonts/`), plus PHUWMC's own pixel small capitals and superscript digits for the characters it lacks (`studio/shared/mc-extra-glyphs.js`; rebuild the font with `python3 fonts/build-extras.py` from `studio/`).

Text boxes for MiniMessage (Announcement Editor, HUD Studio, Hologram Animator, Small Text) share one formatting bar: bold, italic, underline, strikethrough, obfuscated, a **colour wheel**, gradient (two colours or a preset), rainbow, brand, small caps, reset, new line and placeholders, plus each tool's own buttons (Link, Command and Hover in announcements; Glyph and Symbols in holograms). Every colour box in the Studio opens the same colour wheel, with Minecraft's 16 colours, PHUWMC's colours and recent picks.

The tools:

| Category | Tool | What it does |
|---|---|---|
| Resource Pack | **01 Rank Studio** (`studio/rank-studio/`) | Layered pixel editor for rank textures; exports the resource pack the plugin reads |
| Resource Pack | **02 Glyph Library** (`studio/glyph-library/`) | 383 pixel glyphs and 734 Unicode symbols to browse, copy, favourite and add to your pack; draw or upload your own |
| Hologram | **03 Hologram Animator** (`studio/hologram-animator/`) | 3D hologram editor with an animation timeline; exports the files the plugin loads with `/hologram load` |
| HUD | **04 HUD Studio** (`studio/hud-studio/`) | Edits `hud.yml` (sidebar presets, boss bars, action bar) on a live player-screen preview, with the plugin's own checks; imports and exports the file |
| Server | **05 Announcement Editor** (`studio/announcement-editor/`) | Edits `announcements.yml` with a live chat preview and the plugin's own checks; imports and exports the file |
| Text & chat | **07 Small Text** (`studio/small-text/`) | Converts text to ꜱᴍᴀʟʟ ᴄᴀᴘꜱ as you type and back again. MiniMessage tags, `%placeholders%`, `{variables}`, `:glyphs:` and colour codes are left alone; options for small numbers (¹²³) and keeping capital letters; copy button, in-game chat preview and a letter grid |
| Future | | Room for the tools that come next |
| | Classic pack generator (`tools/resource-pack-generator.html`) | The original single-page generator, kept as-is. Its packs open in Rank Studio. |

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
- **Colours:**
  - **Colours in this texture:** every colour the texture uses, as swatches. Click one to change it everywhere in that texture, using the colour wheel.
  - **Recolour:** turn the hue, saturation and brightness of one texture or all of them, with a before/after preview.
  - **Variant:** a copy with new text and shifted colours, for ranks that come in steps (VIP, VIP+, MVP).
  - Icons that use their built-in colours keep them; give the icon a colour (or rasterize it) to recolour it too.
- **Rank set from ranks.yml:** **Load from ranks.yml** fills the list with every rank that shows a prefix, highest weight first, with its `prefix-color` and its key as the texture name. Lines can also be typed as `VIP #55FF55`.
- **PNG:** download one texture or all of them (as a .zip) at 1×, 2×, 4×, 8× or 16×, with sharp pixels. Useful for Discord role icons and the website.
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
- **Preview:** a tab list, a nametag above a player and chat lines drawn with your textures, plus a gallery of every texture. The background can be day, sunset, night, the Nether, the End, dark or light, to check contrast. The rank line takes combinations like `:star::helper:`.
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

The exported pack is `phuwmcpack.zip`: put it in `plugins/PHUWMC/resourcepack/` and run `/resourcepack reload` (or use **Send pack to server**). The plugin's server test uses a pack exported from Rank Studio.

- **Server logo** (Pack settings): every export includes your server logo as the glyphs `logo` and `logo_hud`, so `%logo%` works in the tab list and sidebar whoever sends the pack, including Minehut's Resource Packs page. It's the PHUWMC logo until you choose your own PNG (e.g. `server-icon.png`); untick it to leave it out.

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

### Glyph Library

- **The PHUWMC Icons** come first: 80 detailed 16×16 icons in seven categories (Player & Social, Economy & Rewards, Progression, Server & Navigation, Gameplay, Seasonal & Special, Interface). They are the icons the plugin's menus and hotbar HUD use. See [PHUWMC Icons and the interface art](#50-phuwmc-icons-and-the-interface-art).
- **Preview where it will be seen:** the detail panel shows the selected glyph on a chat, menu, tooltip or light background, and at its real size next to text for GUI scale 1 to 4.
- **Your pack in one place:** **Open my pack ZIP** (Pack & conflicts) loads the `phuwmcpack.zip` your server uses now, with every glyph keeping its name and character. **Select shown** picks everything in view that isn't in the pack yet, and **Generate phuwmcpack.zip** builds the pack: font definitions, textures and `phuwmc-glyphs.json`, with no JSON to edit.
- **Two more kinds of symbol**, both searchable and in five more categories (Ranks & Status, Fantasy & RPG, Decorative, Currency & Economy, Miscellaneous), each with sub-categories such as crowns, staff, swords, runes, potions, borders, arrows, coins, shopping, hearts, warnings and social icons:
  - **383 pixel glyphs** (232 original designs plus colour variants, mostly 8×8, with 9×9 coins and badges like VIP, MVP, OWNER, ADMIN). These go into the resource pack, so players need the pack to see them.
  - **734 Unicode symbols** (★ ⚔ ❤ ➜ ⛃ …) that Minecraft's own font draws, marked "no pack needed". Copy and paste them anywhere.
- **Previews, copy and favourites:** a large preview, buttons to copy the symbol, `<glyph:name>`, `:name:` or the pack character, and a star to favourite. Favourites are shared by every tool.
- **Add to pack:** pick one or many and add them to your pack (the Rank Studio project), then generate the pack here or export it in Rank Studio. The library shows which glyphs are already in the pack and their character (U+E0xx).
- **No clashes:** characters are given out by Rank Studio's allocator, which skips every character already used and stays inside the private-use area (U+E000–U+F8FF). **Pack & conflicts** lists your pack's characters, and **Import pack ZIP** checks another PHUWMC pack against your project, with one-click fixes for clashing characters or names.
- **Create your own:** draw in a pixel editor (8×8, 9×9, 16×9 or 16×16; pencil, eraser, fill, picker, mirror, undo) or upload a PNG (scaled down if needed), with a live chat preview. They go into **My glyphs**, can be added to the pack, and can be exported or imported as a file.
- **Also inside the other tools:** Rank Studio has a **Glyph Library** button (adds the glyph to the project; with a text layer selected it can insert `:name:`), and the Hologram Animator's **Glyph** and **Symbols** buttons insert into hologram text (a glyph not yet in the pack can be added in one click).

### HUD Studio

- **Open a file:** **Import file** (or drop a `hud.yml` on the page) or **Paste YAML**. On first use it starts from the plugin's default `hud.yml`; **New** goes back to it. A file with no `sidebars`, `boss-bars` or `action-bar` section gets the plugin's built-in one filled in (that's what the plugin uses too), and the notes say so. Comments aren't kept; settings the editor doesn't know are kept as they are.
- **Sidebar presets** are listed in order, numbered, because a player gets the **first** one that is on and matches their world and permission. **+ Add**, **Up**/**Down**, **Duplicate** and **Remove** work on the list. Each preset has an on/off switch, a name, worlds, a permission, title frames (add, reorder, remove; **Show** pauses the preview on one) with the time each frame shows, and up to 15 lines (add, empty line, reorder, duplicate, remove). Buttons insert bold, `<brand>`, a gradient, a colour or a placeholder into the line you were typing in.
- **Boss bars:** on/off, name, text, colour (pink, blue, red, green, yellow, purple, white), style (progress or 6, 10, 12, 20 notches), progress (`0` to `1`, or a placeholder giving 0-100 such as `%xp_progress%`; the hint says how full that makes it), worlds and permission. **Action bar:** on/off, text, worlds and permission. **File settings:** the update interval.
- **Player screen:** a 16:9 game view (plain sky, hills and grass, drawn by the Studio, no game textures) with the HUD placed where the Minecraft client draws it: the sidebar on the right (translucent box, title centred on a darker strip, lines left-aligned, no score numbers), the boss bars at the top centre, coloured, notched and filled by their progress (only as many as fit in the top third of the screen, like the game), and the action bar above the hotbar, hearts and XP bar. Text is drawn with the Studio's MiniMessage renderer. Title frames animate at their interval (**Pause**/**Play**). **GUI scale** switches between 4, 3 and 2 on a 1080p screen, and **Full screen** enlarges the view.
- **Preview as:** the world, the permissions the player has (every permission used in the file is listed), and sample values for player name, rank, level (`%level_tag%` uses the default level colours), coins, playtime, players online, team and level progress (`%xp_progress%`). The list under the screen shows which preset that player gets and why the others were skipped. **Open preset** shows the preset you are editing whoever the player is, and **Show parts that are off** draws switched-off bars too.
- **Checks** follow the plugin: at most 15 lines (the rest is marked "not shown"), colours and styles from the lists above, progress a number from 0 to 1 (or 0-100) or a placeholder, the frame interval a whole number of ticks of at least 1, the update interval 2 to 200, names not empty, without a dot and different from each other. Notes point out a preset that can never be shown because an earlier one already matches all its players, a sidebar with no lines (Minecraft doesn't show it), and empty text. Problems are marked next to the field and counted at the top; the **YAML** tab lists them all.
- **Export:** **Download .yml** or **Copy YAML** give the same file (the **YAML** tab shows it). Text is always quoted, so the file reads back exactly the same, in the Studio and on the server. Put it in `plugins/PHUWMC/` and run `/phuwmc reload hud`, or use **Send to server** ([Studio Link](#29-studio-link-studio-linkyml-studio)) and `/studio apply`.

**What the preview can't show exactly:** the letters use the Studio's pixel font rather than Minecraft's (sizes and spacing match), placeholders show sample values rather than each player's own, and players who hid parts with `/hud` aren't simulated.

### Announcement Editor

- **Open a file:** **Import file** (or drop an `announcements.yml` on the page) or **Paste YAML**. On first use it starts from the plugin's default announcements; **New** goes back to them. Comments in an imported file aren't kept (the exported file starts with a short guide instead); settings the editor doesn't know are kept as they are.
- **Announcements** are listed on the left with their interval, mode, message count and an on/off dot. **+ Add**, **Duplicate** and **Remove** work on the list; Undo and Redo (Ctrl+Z, Ctrl+Shift+Z) cover every change.
- **Each announcement:** on/off switch, name, interval (`30s`, `10m` = minutes, `1h30m`), mode (rotate, random, fixed), style, spacing, permission and worlds.
- **Messages** are edited as multi-line MiniMessage text, with buttons to insert bold, italic, underline, `<brand>`, a gradient, a link, a command, a hover, a colour or a placeholder. Next to each one is a **chat preview** of exactly what players receive (spacing, header, style and footer included): colours, HEX, gradients, `<bold>`/`<italic>`/`<underlined>`, the branding tags (`<primary>`, `<accent>`, `<highlight>`, `<success>`, `<error>`, `<info>`, `<brand>`…) and `<prefix>`. Text inside `<click>` or `<hover>` is underlined and shows its hover text and click action as a tooltip. `%placeholders%` get sample values, which you can change under **Preview values**.
- **File settings:** first delay, minimum gap, default style, spacing, header, footer and the sound list.
- **Checks** follow the plugin: names use letters, numbers, `-` and `_` (up to 32) and must be different, the interval must be a time of at least 10s, every announcement needs a message, and mode must be rotate, random or fixed. Problems are marked next to the field and counted at the top; the **YAML** tab lists them all.
- **Export:** **Download .yml** or **Copy YAML** give the same file (the **YAML** tab shows it). Multi-line messages are written as `|` blocks and other text is quoted where YAML needs it, so the file reads back exactly the same. Put it in `plugins/PHUWMC/` and run `/announcements reload`, or use **Send to server** ([Studio Link](#29-studio-link-studio-linkyml-studio)) and `/studio apply`.

## 38. Placeholders and animations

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
| `%discord_link%` | The Discord invite from `commands.yml` | no |
| `%region%` | The WorldGuard region the player is in (highest priority; empty outside regions or without WorldGuard) | yes |
| `%afk%` | `tag` from afk.yml while AFK, otherwise empty | yes |
| `%verified%` | The ✓ (plus a space) once they accepted the rules, otherwise empty | yes |
| `%verified_status%` | `yes` or `no` | yes |
| `%level%` | Level number | yes |
| `%level_tag%` | Coloured level, e.g. `[15]` (level 50 animates) | yes |
| `%xp%`, `%xp_next%`, `%xp_progress%` | Total XP, XP still needed for the next level, percent into the level | yes |
| `%level_bar%` | A small progress bar | yes |
| `%community_progress%`, `%community_goal%` | Counted chat messages towards the next community reward, and the goal (50) | yes / no |
| `%challenge%`, `%challenge_time%` | The open challenge's objective, and the time left (empty when none is running) | no |
| `%coins%`, `%playtime%`, `%playtime_hours%` | Balance and playtime | yes |
| `%online_players%` | Players online | no |
| `%max_players%` | Server slots | no |
| `%server_name%` | `server-name` from config.yml | no |
| `%tps%` | Server TPS | no |
| `%mc_version%` | Minecraft version, e.g. `26.3` | no |
| `%animation:<name>%` | Current frame of an animation | no |

Placeholders that need a player do nothing in the MOTD and normal holograms, because those are the same for everyone. Animated holograms can show them: turn on "Each player sees their own copy" for that text.

**Symbols.** `:star:`, `:heart:`, `:swords:`, `:coin:` and 70 more from `glyphs.yml` become ordinary Unicode symbols (★ ❤ ⚔ ⛀) that need no resource pack. Add your own there. Pack textures with the same name win. Symbols added in newer PHUWMC versions (such as `coin_gold`) work even if your `glyphs.yml` is older; your own value wins for any name it has.

**PlaceholderAPI** (optional): when PlaceholderAPI is installed, any of its placeholders (for example `%vault_eco_balance%` with its expansions) also work everywhere in the table above, after PHUWMC's own. PHUWMC also offers its placeholders to other plugins as `%phuwmc_<name>%`, for example `%phuwmc_rank%`, `%phuwmc_rank_prefix%` or `%phuwmc_afk%` (converted to legacy colour codes, which other plugins expect). Without PlaceholderAPI nothing changes.

**Glyphs in other plugins (FancyNpcs names, holograms, dialogue):** `%phuwmc_glyph_<name>%` gives a pack glyph from the same registry as `/glyphs` and `:name:`, written as MiniMessage with its font (`<font:phuwmc:ranks><white>\uE005</white></font>`), so any plugin that reads MiniMessage shows the texture. Mix it with text, colours and HEX as usual, e.g. `/npc displayname shop %phuwmc_glyph_coin_gold% <#FFD700>Shopkeeper`. Without the pack the player gets the glyphs.yml symbol for that name, or nothing (never an empty box). `%phuwmc_glyphchar_<name>%` gives only the character, for plugins that put text in the default font themselves. In `/glyphs`, **shift-click** a glyph to put its `%phuwmc_glyph_<name>%` in your chat box. You can also type the font tag yourself in anything that reads MiniMessage; a pasted private-use character on its own shows as a box, because it needs the font. Glyphs added to the pack appear after `/resourcepack reload`. Both placeholders need PlaceholderAPI, and FancyNpcs's PlaceholderAPI support.

**Animations** are defined in `config.yml` and can be used anywhere above:
```yaml
animations:
  title:
    interval-ticks: 4          # 20 ticks = 1 second per frame
    frames:
      - "<brand:-1.0>PHUWMC</brand>"
      - "<brand:0>PHUWMC</brand>"
```

## 39. Commands

| Command | What it does | Permission |
|---|---|---|
| `/phuwmc` | Help | everyone |
| `/phuwmc info` | Version and module status | `phuwmc.info` |
| `/menu [name]` (`/menus`, `/gui`) | The server menu, or one menu by name | `phuwmc.menu` |
| `/menu profile [player]` | Your profile, or an online player's | `phuwmc.menu` |
| `/settings` | Your HUD, visibility and teleport settings | `phuwmc.menu` |
| `/hud hotbar\|sidebar\|bossbar\|actionbar\|all [on\|off]` | Show or hide parts of your HUD | `phuwmc.hud` |
| `/hud layout [name]` | Pick a hotbar HUD layout | `phuwmc.hud` |
| `/phuwmc reload [module]` | Reload everything, or one module | `phuwmc.reload` |
| `/phuwmc parse <text>` | Show text with its placeholders filled in | `phuwmc.info` |
| `/phuwmc integrations [player \| x y z [world]]` | What PHUWMC does with WorldGuard, nightcore, PlaceholderAPI, FancyNpcs and DiscordSRV; regions at a spot; a balance read through nightcore | `phuwmc.info` |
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
| `/setspawnfirsttime` | Set where brand-new players arrive, once | `phuwmc.spawn.set` |
| `/delspawn <name>` | Delete a spawn | `phuwmc.spawn.set` |
| `/announcements` (list, toggle, broadcast, preview, next, reload) | Timed announcements | `phuwmc.announcements` |
| `/rules` | Show the rules (with the accept button) | `phuwmc.rules` |
| `/rules accept` | Accept the rules (after reading them) | `phuwmc.rules` |
| `/verify <player>` | Whether someone accepted the rules, and when | `phuwmc.verify.check` |
| `/verify reset <player>` | Make them accept again (no second reward) | `phuwmc.verify.reset` |
| `/level [player]` (aliases `/lvl`, `/levels`) | Level, XP and progress | `phuwmc.level` (`phuwmc.level.others`) |
| `/level curve` | XP and play time for every level | `phuwmc.level` |
| `/level givexp`, `/level setxp <player> <amount>` | Change someone's XP | `phuwmc.level.admin` |
| `/leveltop [page]` | Highest levels | `phuwmc.level.top` |
| `/serverinfo` | Show server info | `phuwmc.serverinfo` |
| `/hideplayers` | Hide or show other players | `phuwmc.hideplayers` (Patron and Admin) |
| `/afk` (alias `/away`) | Toggle AFK | `phuwmc.afk` |
| `/afkpool` | Teleport to the AFK Pool (countdown) | `phuwmc.afkpool` |
| `/setafkpool [pos1 \| pos2 \| clearbox \| info]` | Set the pool point (where you stand), its box corners, or show its settings | `phuwmc.afkpool.admin` |
| `/resourcepack` (alias `/rp`) | Download the resource pack again | `phuwmc.resourcepack` |
| `/resourcepack info` / `glyphs` | Pack details / list textures | `phuwmc.resourcepack.admin` |
| `/resourcepack check [player]` | Check the pack and test-download the link a player gets | `phuwmc.resourcepack.admin` |
| `/resourcepack combine` | One pack (your host's pack + locator faces) to upload to your host | `phuwmc.resourcepack.admin` |
| `/resourcepack send <player\|all>` | Send the pack again | `phuwmc.resourcepack.admin` |
| `/resourcepack reload` | Reload resourcepack.yml and the pack file | `phuwmc.resourcepack.admin` |
| `/discord` | Discord invite | `phuwmc.discord` |
| `/team ...`, `/topteams` | Teams and the team leaderboard | `phuwmc.team`, `phuwmc.team.tp`, `phuwmc.team.top` (everyone) |
| `/phuwmc reward <player> <coins> <xp> [reason]` | Pay coins and XP (for CustomVoting's and other plugins' reward commands) | `phuwmc.reward` |
| `/gms`, `/gmc`, `/gmsp [player]` | Game mode (another player needs `phuwmc.gamemode.others`) | `phuwmc.gamemode.survival` / `.creative` / `.spectator` |
| `/fly [player]` | Toggle flight | `phuwmc.fly` (`phuwmc.fly.others`) |
| `/flyspeed <1-20 \| reset>` | Set your own flight speed | `phuwmc.flyspeed` |
| `/msg`, `/tell`, `/w <player> <message>` | Private message | `phuwmc.msg` |
| `/r`, `/reply <message>` | Reply | `phuwmc.msg` |
| `/playtime [player]` | Playtime | `phuwmc.playtime` (`phuwmc.playtime.others`) |
| `/playtimetop [page]` | Playtime leaderboard | `phuwmc.playtime.top` |
| `/coins [player]` | Balance | `phuwmc.coins` (`phuwmc.coins.others`) |
| `/pay <player> <amount>` | Send coins | `phuwmc.pay` |
| `/givecoins <player> <amount>` | Create coins | `phuwmc.coins.give` |
| `/ban`, `/mute`, `/freeze <player> [time] [reason]` | Punish | `phuwmc.ban` / `.mute` / `.freeze` |
| `/warn`, `/kick <player> [reason]` | Warn, kick | `phuwmc.warn` / `.kick` |
| `/unban`, `/unmute`, `/unfreeze <player>` | Lift | `phuwmc.unban` / `.unmute` / `.unfreeze` |
| `/banish <player>`, `/banish confirm` | Banish | `phuwmc.banish` |
| `/vanish` | Vanish | `phuwmc.vanish` |
| `/home [name]`, `/home set\|delete <name>`, `/home list` (alias `/homes`) | Homes | `phuwmc.homes` |
| `/back`, `/back confirm` | Go back to where you last teleported from (costs coins) | `phuwmc.back` |
| `/tpa`, `/tpahere <player>` | Ask to teleport to a player, or them to you | `phuwmc.tpa` |
| `/tpaccept`, `/tpdeny [player]` (`/tpyes`, `/tpno`), `/tpacancel`, `/tptoggle` | Answer, cancel or block teleport requests | `phuwmc.tpa` |
| `/deathmessages <test\|list\|reload>` | Try, list and reload the custom death messages | `phuwmc.deathmessages` |
| `/tp`, `/teleport` | Minecraft's teleport, for Mods and Admins only | `minecraft.command.teleport` (Mod rank) |
| `/graves` (alias `/grave`), `/graves claim <id>` | Your graves and where they are | `phuwmc.graves` |
| `/graves list [player]`, `inspect <id>`, `recover <id> [player]`, `tp <id>` | Look after anyone's graves | `phuwmc.graves.admin` |
| `/glyphs [filter]` | Every glyph in the pack; click one to copy its `:name:` | `phuwmc.glyphs` |
| `/challenge` (alias `/challenges`) | The current random challenge, and your progress | `phuwmc.challenge` |
| `/challenge start [id]`, `stop`, `reload` | Start one now, end it with no winner, or reload `challenges.yml` | `phuwmc.challenge.admin` |

- **Console:** every command except the ones that need a position (`/setspawn`, `/hologram create`, `movehere`, `teleport`, `load … here`) works from the console without the slash.
- **Tab completion:** every command tab-completes, and players only see the options they're allowed to use.
- **Name clashes:** if another plugin uses the same command name, use the `phuwmc:` prefix, for example `/phuwmc:spawn`.

## 40. Permissions

| Node | Default | Meaning |
|---|---|---|
| `phuwmc.admin` | op | All management nodes below |
| `phuwmc.reload`, `phuwmc.info` | op | `/phuwmc reload`, `/phuwmc info` |
| `phuwmc.menu` | everyone | `/menu` (profile, statistics, settings and leaderboards are inside it). Each button still needs its feature's own permission |
| `phuwmc.rank.list`, `phuwmc.rank.view` | everyone | List ranks, view a player's rank |
| `phuwmc.rank.set` | op | Set and remove ranks (players are also limited by `can-manage`) |
| `phuwmc.rank.reload` | op | `/rank reload` |
| `phuwmc.chat` | everyone | Send public chat |
| `phuwmc.chat.color` | op (and the Admin rank) | Colours, gradients and & codes in own chat messages |
| `phuwmc.chat.glyphs` | op (and the Admin rank) | Pack textures in chat with `:name:` |
| `phuwmc.afk` | everyone | `/afk` |
| `phuwmc.afk.exempt` | nobody | Never marked AFK automatically |
| `phuwmc.afkpool` | everyone | `/afkpool`, and earning AFK Pool rewards |
| `phuwmc.afkpool.admin` | op (and Admin) | `/setafkpool` |
| `phuwmc.resourcepack` | everyone | `/resourcepack` (download again) |
| `phuwmc.resourcepack.admin` | op | `/resourcepack reload`, `send`, `info`, `glyphs` |
| `phuwmc.resourcepack.bypass` | nobody | Not kicked for declining the required pack |
| `phuwmc.tab.admin`, `phuwmc.motd.admin`, `phuwmc.hologram.admin` | op | Tab, MOTD and hologram commands |
| `phuwmc.spawn` | everyone | `/spawn` |
| `phuwmc.spawn.others`, `phuwmc.spawn.set`, `phuwmc.spawn.reload` | op | Send others to spawn, set spawns, reload |
| `phuwmc.spawn.bypass` | op | Build and interact inside spawn protection |
| `phuwmc.rules`, `phuwmc.serverinfo` | everyone | `/rules`, `/serverinfo` |
| `phuwmc.hideplayers` | op (and the Patron and Admin ranks) | `/hideplayers` |
| `phuwmc.hideplayers.exempt` | nobody | Stay visible to players using `/hideplayers` |
| `phuwmc.discord`, `phuwmc.msg`, `phuwmc.playtime`, `phuwmc.playtime.top`, `phuwmc.coins`, `phuwmc.pay` | everyone | `/discord`, private messages, playtime, coins, `/pay` |
| `phuwmc.gamemode.survival`, `.creative`, `.spectator` | op (and Mod) | `/gms`, `/gmc`, `/gmsp` |
| `phuwmc.fly` | op (and Mod) | `/fly` |
| `phuwmc.gamemode.others`, `phuwmc.fly.others` | op (and Admin) | Change someone else's game mode or flight |
| `phuwmc.flyspeed` | op (and Admin) | `/flyspeed` |
| `phuwmc.playtime.others`, `phuwmc.coins.others` | op (and Mod) | Someone else's playtime or balance |
| `phuwmc.coins.give` | op (and Admin) | `/givecoins` |
| `phuwmc.kick`, `.warn`, `.mute`, `.unmute`, `.ban`, `.unban`, `.freeze`, `.unfreeze`, `.history` | op (and Mod) | Moderation commands |
| `phuwmc.moderation.unlimited` | op (and Admin) | No duration limits, permanent punishments, override anyone's punishments |
| `phuwmc.moderation.notify` | op (and Mod) | See moderation actions in chat |
| `phuwmc.banish` | op (and Admin) | `/banish` |
| `phuwmc.vanish`, `phuwmc.vanish.see` | op (and Mod) | `/vanish`, see vanished staff |
| `phuwmc.staff` | op | Every Mod moderation node at once (also `verify.check`, `level.others`, `antispam.bypass`) |
| `phuwmc.announcements` | op (and Admin) | `/announcements` |
| `phuwmc.challenge` | everyone | `/challenge` — see the current random challenge |
| `phuwmc.challenge.admin` | op (and Admin, through `phuwmc.admin`) | `/challenge start`, `stop`, `reload` |
| `phuwmc.moderation.gui` | op (and Mod) | `/mod` (each action still needs its own permission) |
| `phuwmc.verify.check` | op (and Mod) | `/verify <player>` |
| `phuwmc.verify.reset` | op (and Admin) | `/verify reset` |
| `phuwmc.level`, `phuwmc.level.top` | everyone | `/level`, `/level curve`, `/leveltop` |
| `phuwmc.level.others` | op (and Mod) | `/level <player>` |
| `phuwmc.level.admin` | op (and Admin) | `/level givexp`, `/level setxp` |
| `phuwmc.antispam.bypass` | op (and Mod) | Not checked by anti-spam |
| `phuwmc.homes`, `phuwmc.back`, `phuwmc.tpa`, `phuwmc.graves` | everyone | `/home`, `/back`, teleport requests, `/graves` |
| `phuwmc.tpa.bypass` | op | Send requests to players who used `/tptoggle` |
| `phuwmc.graves.admin` | op (and Admin) | `/graves list`, `inspect`, `recover`, `tp` for anyone's graves |
| `phuwmc.glyphs` | op (and Admin) | `/glyphs` |
| `minecraft.command.teleport`, `minecraft.command.tp` | op (and Mod) | Minecraft's `/tp` |
| `phuwmc.commands.seeall` | op | See and use every command, including Minecraft's (permissions still apply) |
| `phuwmc.group.<rank>` | automatic | Held by every player of that rank, for other plugins to check |

Ranks hand out permissions through `ranks.yml`. To take an "everyone" permission away from a rank, add it with a `-`, for example `- -phuwmc.hideplayers`.

**Existing servers:** when this version first starts, it adds the new staff permissions (including `/verify`, `/level` and anti-spam bypass) to your `mod` and `admin` ranks in `ranks.yml` (only nodes the rank doesn't already list, granted or denied), says so in the console, and records it in `applied-upgrades` so it happens only once. Patron gets nothing new (no `/fly`). Remove any you don't want.

## 41. Reloading

| Command | Reloads |
|---|---|
| `/phuwmc reload` | config.yml, messages.yml and every module, starting or stopping modules to match config.yml |
| `/phuwmc reload <module>` | One module, by its id under `modules:` in config.yml (resourcepack, ranks, chat, afk, tab, nametags, motd, holograms, spawn, messaging, commands, economy, playtime, moderation, levels, verification, antispam, community, firstjoin, announcements, teams, ambient, locator, hud, studiolink, sleep, homes, back, graves, tpa, portals, challenges) |
| `/rank reload`, `/tab reload`, `/motd reload`, `/hologram reload`, `/spawn reload`, `/resourcepack reload` | That module's file |

The data files (`data/players.yml`, `data/spawns.yml`, `data/phuwmc.db`) are managed by commands and aren't reloaded from disk. Only edit or copy them while the server is stopped.

Don't use Bukkit's `/reload` (Paper does not support it). Restart the server instead when updating the jar.

## 42. Moving from SimpleChat

On first start, if `plugins/SimpleChat/ranks.yml` exists and `plugins/PHUWMC/data/players.yml` does not, every player's rank is copied across automatically (the file format is the same). The console says when this happens. Then:

1. Delete the SimpleChat jar, because both plugins use `/rank`.
2. SimpleChat's colours are already PHUWMC's defaults. If you changed them in SimpleChat's `config.yml`, copy them into `ranks.yml` (`tag-color` is now `prefix-color`, `show-tag` is `show-prefix`, `tag-bold` is `prefix-bold`).
3. SimpleChat's `simplechat.*` permission nodes become `phuwmc.*` (see [Permissions](#40-permissions)).

## 43. Building from source

Requires JDK 25.

```
./gradlew build          (Windows: gradlew.bat build)
```

The jar is written to `build/libs/phuwmc-core-<version>.jar` (the version is in `build.gradle.kts`). The build pins Paper API `26.3.build.273-stable`. To try another build, run `./gradlew build -PpaperApi=26.3.build.<n>-stable`.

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
spawn/               spawn, join messages, protection, /serverinfo, /hideplayers
nametags/            rank lines above player names
afk/                 /afk, auto-AFK, PlayerAfkChangeEvent
resourcepack/        reading the pack, its glyph names, the built-in web server, sending to players, /glyphs
commands/            /discord, /gms /gmc /gmsp, /fly, which commands players see
messaging/           /msg, /tell, /r
playtime/            playtime tracking, hourly rewards (PlaytimeStore), /playtime, /playtimetop
economy/             coins (CoinLedger: all balance changes), /coins, /pay, /givecoins
moderation/          punishments (Punishments: the history), bans, mutes, freeze, banish, vanish, /mod menus
core/Database        the SQLite connection, its single database thread and schema upgrades
verify/              /rules, accepting them, the check mark and /verify
levels/              levels 1-50, XP, the curve, milestone rewards, /level, /leveltop
antispam/            chat cooldowns, duplicates, flood, caps and repeated characters
community/           coins and XP for chatting
firstjoin/           the first-visit broadcast, welcome and gift
announcements/       timed broadcasts, /announcements
challenges/          random event challenges, /challenge
teams/               /team, /team tp, /topteams
ambient/             sounds near a spot or across a world
locator/             player faces on the locator bar
hud/                 sidebar, boss bars, action bar, /hud
studio/              Creator Studio link, /studio
sleep/               multiplayer sleep
homes/               /home
teleport/            /back, /tpa, and the shared teleport countdown
graves/              a grave where a player died, until they collect it
portals/             custom-shaped Nether portals
integrations/        WorldGuard regions and nightcore coins, loaded only when those plugins are installed
```

**Unit tests** (`./gradlew test`, part of `build`) check the animated-hologram code against the editor: `studio/spec/animation-cases.json` (made by `node studio/spec/make-cases.js` from the editor's own animation code) and the editor's templates in `studio/spec/templates/` (made by `node studio/spec/export-templates.js`). CI regenerates both and fails if they're out of date.

The resource pack generator is `tools/resource-pack-generator.html`, built from `tools/src/generator.html` by `python3 tools/build.py`.

Other plugins can react to rank changes by listening for `com.phuwmc.core.ranks.PlayerRankChangeEvent`.

## 44. Verification status and test checklist

**Tested automatically on every push.** GitHub Actions does all of the following:

1. Compiles with JDK 25 against Paper API `26.3.build.273-stable`. There are no compile warnings and no deprecated API.
2. **Downloads the newest Paper 26.3 server, starts it with the plugin, and runs these checks** (`.github/scripts/server-test.sh`, through RCON). Together with the bot script in step 4, that is **517 named checks**: 281 from RCON and 236 from the bots. Each named check is one `PASS` line.
   - **Startup:** the plugin enables with no errors or stack traces. 25 modules start cleanly, including challenges. verification, sleep, homes, back, graves, tpa and portals start switched off, their YAML files are still created, and they are switched on before the other checks. Every config file is created.
   - **Menus, the hotbar HUD and the interface art:** the menus module starts cleanly; the pack players get holds PHUWMC's interface fonts, icon items and menu window, and your own font file is unchanged by them; `/resourcepack combine` includes them; `/glyphs` lists the PHUWMC Icons in their own group. Bot players then use them: one without the pack (normal chest window, glass frame, plain symbols, every button of the main menu, Back, the coins leaderboard with real balances, a settings toggle, `/profile` for yourself and for someone else, statistics, rules, ranks, the players list, homes, an unknown menu, a command button, no hotbar HUD) and one with it (PHUWMC's window in the title, icon items, no glass frame, the hotbar HUD with real coins and level, `/hud layout`, `/hud hotbar on|off`).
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
   - **Other plugins:** FancyNpcs, PlaceholderAPI, WorldEdit, WorldGuard and nightcore start next to PHUWMC with no errors; `%phuwmc_...%` works through PlaceholderAPI; `/phuwmc integrations` lists the WorldGuard regions at a spot in priority order; PHUWMC coins are registered in nightcore and a balance read through nightcore matches the database, also after a reload.
   - **AFK Pool, `/flyspeed`, `/hideplayers`:** an old `afk.yml` gets the `pool:` section once (keeping edits), an old `ranks.yml` gets `/hideplayers` for Patron and Admin once, the pool reads a WorldGuard region or a box, both reward modes load, the console is told these commands need a player, and WorldGuard Extra Flags Plus starts next to PHUWMC. The bot test (`afk-pool-bot.js`) checks who can use `/flyspeed` and `/hideplayers`, the mapped fly speed, `/setafkpool`, `/afkpool`, a reward after a full idle interval, no rewards for an autoclicker, the per-visit and daily caps, the re-entry cooldown across a relog, leaving, and a boat.
   - **Resource pack and textures** (using a pack exported by the generator):
     - The small test pack is read as 8 glyphs (its own 6, plus the logo in tab and sidebar sizes). The owner's phuwmcpack.zip is read as 36 (its 34, plus the logo) and the pack check reports no problems.
     - The built-in web server starts, serves the exact file (checksum checked), and returns 404 for anything else.
     - `/resourcepack info` and `glyphs` work.
     - `:admin:` and `<glyph:heart>` turn into the pack's characters U+E000 and U+E004.
   - **Colours:** `&#FF0000` codes and `<gradient>` produce the right HEX colours.
   - **Storage:** the SQLite database opens on the real server (driver downloaded by Paper from `plugin.yml` → `libraries`) and has the PHUWMC tables; an old `ranks.yml` gets the new staff permissions exactly once and keeps its own.
   - **General commands:** `/discord` sends the link; `/gmc`, `/fly`, `/msg`, `/tell`, `/w`, `/r` and `/reply` are PHUWMC's (not vanilla's) and answer correctly from the console.
   - **Coins and playtime** (with two made-up offline players): `/givecoins` adds coins (with thousands separators) and writes `coin_log`; `/coins <player>` shows the saved balance; negative, non-numeric and unknown-player cases are refused; `/playtime <player>` and `/playtimetop` work.
   - **Moderation:** `/ban` with times, combined times (`1w2d`), minutes (`30min`) and permanent; replacing a ban; `/mute`, `/warn`, `/freeze`, `/unban`, `/unmute`, `/unfreeze`; `/kick` needs the player online; `/banish` asks for confirmation, runs once and resets the rank through `players.yml`; the database has every action; offline players' warning, banish and end of freeze wait for their next join.
   - **Hologram facing:** `/hologram face` (direction, degrees with tilt, player), `rotate`, `nudge` on normal and animated holograms, saved to their files; bad input is explained.
   - **Symbols:** `:swords:` from `glyphs.yml` becomes ⚔ without a pack; unknown shortcodes stay as typed.
   - **Animated holograms** (using the example file from the format spec):
     - `/hologram load` spawns exactly the item, the block and the click box; `/hologram files` lists it.
     - The spinning item's rotation really changes between two reads a second apart.
     - `unload` removes them and saves `enabled: false`; `load` brings them back and saves `enabled: true`; `/phuwmc reload` doesn't duplicate them; unloading and loading the chunk removes and restores them.
     - A broken file is reported (in the console and `/hologram files`) and the others still load; a file without a location asks for `here` when loaded from the console.
     - All five editor templates load without a single warning.
     - `/hologram export` writes a valid file with one element per line.
   - **Nametags, AFK and the resource pack** reload cleanly.
   - **Branding upgrade:** an old `messages.yml` has its untouched default texts turned PHUWMC red while an edited message is kept; the old default icon is replaced; the upgrade is recorded so it runs once; messages really use `#ED1C43`.
   - **Verification and levels:** `/verify` and `/verify reset` on an offline player; the new files are created; `/level givexp` (2,700 XP = level 10), the level 5 and 10 milestone coins paid once and **not again after `/level setxp 0` and levelling again**; reward flags, XP and milestone coins in the database; `/leveltop` by name; `/level curve` (115,215 XP for level 50); database schema 8; an old `ranks.yml` gets the new permissions once; `chat.yml` has the ✓ and level; anti-spam, community and first-join modules start and reload.
3. **Unit tests** compare the plugin's animation code with the editor's for 364 cases (every animation type, easing, repeat mode and trigger), and read every editor template. They also check:
   - the database (schema upgrades, rolled-back transactions change nothing)
   - coins: payments, refusals, the maximum balance, and **800 payments sent at the same time from shared balances: no balance goes negative and no coin appears or disappears**
   - playtime rewards: your 45 + 15 minute example across a restart, mostly-AFK hours paying 1 coin, several hours at once, the leaderboard
   - the duration parser (every unit, combinations, permanent, invalid input) and formatting
   - moderation history: expired, replaced and lifted punishments stay in the history; pending actions are taken once
   - levels: the curve's totals (level 10 = 2,675 XP, level 50 = 115,215), playtime XP carrying partial hours and ignoring AFK, the earlier-playtime backfill happening once, milestones paid once (also after a reset, and chained milestones), **50 simultaneous "accept" clicks paying the verification reward exactly once**
   - anti-spam: normal conversation passes untouched ("ok" twice, "1000000"), cooldown, duplicates (case, punctuation and stretched letters ignored), flood, shortening repeated letters, lowering caps, blocking modes, formatting
   - community rewards: one reward per 50 messages, progress kept across a restart
   - branding: palette tags and gradients, changing the palette, every default message parses, the default-text upgrade keeps edited values
   - the files copied on startup are exactly the YAML in `src/main/resources` (apart from `plugin.yml`), and `softdepend` is exactly the plugins the code looks up, with no hard depend
4. **Plays as a bot** (`.github/scripts/bot-test.sh`): a second Paper 26.3 server with ViaVersion and ViaBackwards lets a bot player (mineflayer, a 1.21.4 client) join and play through the new features. It checks the first-join broadcast and 10-coin gift, the rules reminder, that `/me` and `/minecraft:tell` are refused and missing from tab completion (only PHUWMC commands and `/trigger` are listed, nothing namespaced), that `/pay` needs verification, that `/rules accept` needs `/rules` first, accepting (25 coins and 100 XP), the chat line before (`[1] Newbie: …`) and after (`✓ [1] Newbie: …`) verifying, anti-spam blocking a duplicate and a too-fast message, a community reward (set to 5 messages for the test), the level-up message and `[2]` in chat straight after, the balance (40 coins), and that rejoining is not a first join, brings no reminder and keeps the ✓. The same run also covers teams, the HUD, nametags, moderation menus, ambient sounds, flight, the resource pack a player downloads, multiplayer sleep, homes, `/back`, `/tpa`, graves and custom portals. This step doesn't stop a dev build if ViaVersion itself breaks on a new Minecraft version.
5. **Tests the generator** in a headless browser: the page loads without errors, the export is a valid ZIP whose font JSON, PNGs and manifest are correct, re-importing restores every texture, and the phone layout doesn't scroll sideways. (This was run during development, not on every push.)
   - **Broken YAML:** a broken `tab.yml` is reported in the console, the reload command says the old settings are still active, and fixing the file reloads cleanly.

**Not tested yet.** Apart from what the bot covers above, anything that needs a real game client has not been tested:
- how textures look in the game client, and whether the pack download prompt and kick work
- nametag position and following
- `/afk` and auto-AFK
- chat formatting
- the tab list as a player sees it
- join, quit and welcome messages
- spawn teleports and protection
- hologram editing in game
- animated holograms as a player sees them: smoothness, text size and position, clicks, approach animations, personal text, distance rules
- fixed holograms seen in game (which side is the front, tilt direction)
- `/fly`, `/gmc` etc. on a player, flight after world changes and rejoining, the soft landing
- private messages between two players, `/r`, the sound, colours in messages
- join sounds
- coins and rewards with real players: `/pay` between two players, an hourly reward arriving in game
- a banned player trying to join (the ban screen), a muted player chatting, a frozen player trying to move, teleport and use commands, `/banish` on an online player, warnings shown on join
- vanish as seen by another player: tab list, player count in the server list, no join message after rejoining
- PlaceholderAPI with a player (CI installs it and checks `%phuwmc_...%` from the console)
- WorldGuard with a player: building in a region at spawn, a region ambient sound, `%region%` on screen (CI installs WorldEdit and WorldGuard and checks that region lookups are right)
- nightcore with a real NightExpress plugin buying something (CI installs nightcore and checks that a balance read through it matches PHUWMC's database; buying and refunds are covered by unit tests against a stand-in ledger)
- `/hideplayers` hiding players from a second real client (the bot test checks who can use it)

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
- [ ] `/hologram face test north`, then walk around it: it doesn't turn, and reads correctly from the north. `/hologram faceme test` turns it towards you.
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
- [ ] The tag stays exactly above you when walking, sprinting, riding and swimming (also in F5), and survives `/spawn`, portals and death.
- [ ] Sneaking fades it; invisibility and spectator mode hide it; another player sees it, but you don't see your own.
- [ ] `/rank set` changes the nametag immediately.
- [ ] `/afk` greys your tab name with [AFK] and broadcasts it; moving brings you back. Standing still for 5 minutes marks you AFK.

**Spawn**
- [ ] `/setspawn`, `/spawn`, and a first join on a new account all go to spawn.

**New commands, coins and moderation** (with a second account, or a friend, as a Guest)
- [ ] You hear the join chime; the other player hears a ping when you join. `/discord` shows a clickable link.
- [ ] As a Mod: `/gmc`, `/gms`, `/fly` work; as a Guest they say no permission. `/fly`, leave and rejoin: still flying. Go through a Nether portal: still allowed to fly. Die with flight on: after respawning you can still double-tap jump to fly.
- [ ] Coin messages (`/coins`, `/pay`, rewards) show your `:coin_gold:` glyph before the amount.
- [ ] `/msg Friend hi`, Friend does `/r hello`. Both see the right `[You → …]` lines. `/msg Offline hi` says they're not online.
- [ ] `/playtime` and `/playtimetop`. Set `rewards.interval-minutes: 1` in playtime.yml, `/phuwmc reload playtime`, wait a minute: +5 coins. Go AFK for a minute: +1. Set it back to 60 afterwards.
- [ ] `/givecoins Friend 100`, Friend `/pay You 30`: both balances right. `/pay You 1000` is refused.
- [ ] As a Mod: `/ban Friend 2d test` is refused (over 1 day); `/ban Friend 1h test` works and Friend sees the ban screen when rejoining. As Admin, `/unban Friend`.
- [ ] `/mute Friend 10min`: Friend can't chat or `/msg`, but receives messages. `/freeze Friend 5min`: Friend is sent to spawn, can't walk, jump, fly, `/spawn` or `/tp`; rejoining keeps them frozen. `/unfreeze`.
- [ ] `/mod Friend` → **History** lists everything with who did it and when.
- [ ] `/vanish`: Friend can't see you, you're gone from their tab list and the server list count; rejoin: still vanished, no join message.
- [ ] `/banish Friend test`, then `/banish confirm`: inventory empty, rank Guest, kicked.
- [ ] Join, quit and welcome messages show.
- [ ] A non-op can't break blocks at spawn. PvP and fall damage are blocked there, and falling into the void returns you to spawn.
- [ ] `/hideplayers` hides and shows players as a Patron and an Admin; a Guest and a Mod get no such command.

**AFK Pool, `/flyspeed`** (the bot checks rewards, caps, the cooldown, an autoclicker and a boat with fast test settings; these need your check in game)
- [ ] `/flyspeed 1`, `10`, `20` feel right (20 is very fast), `/flyspeed reset` is normal, and `/fly` still turns flight on and off.
- [ ] Make the pool a WorldGuard region (`pool.region`), `/setafkpool` inside it, `/afkpool` from elsewhere.
- [ ] Stand still in the pool: after 45 s the action bar says you're idle, and 10 minutes later you get the reward (`/coins`, `/level`). Moving, jumping, clicking or looking around restarts it; floating in water doesn't.
- [ ] Walking out says rewards stopped; walking straight back in says to wait.
- [ ] In a WGEFP `fly-speed` region, `/flyspeed` warns that the region overrides it, and your speed comes back when you leave.


**Verification, levels and rewards** (the bot checks the basics; these are what only you can judge)
- [ ] On a new account: the yellow "has joined for the first time!" line, the welcome title and the 10-coin gift look right, then the rules reminder.
- [ ] `/rules`: the accept button is easy to see and clicking it works; the ✓ shows in chat with its hover text, before the level and rank.
- [ ] The level tag colours look right next to your rank badges (try `/level setxp You 115215` for level 50 and watch it animate in the tab list).
- [ ] On an existing account: the "your playtime so far earned you … XP" message, and a sensible level.
- [ ] Chatting normally with friends never triggers anti-spam; spamming does.
- [ ] As an op, every command is still there; as a Guest, tab completion only shows PHUWMC commands.
- [ ] The server list shows the red PHUWMC MOTD and the logo icon.
- [ ] In third-person view (F5) you see your own rank tag above your head.
- [ ] With FancyNpcs and PlaceholderAPI: an NPC named `%phuwmc_top_coins_1_name%` shows the richest player, and a `player_command vote` action opens the vote menu.
- [ ] With WorldGuard: make a region at spawn with `build allow`; a player can build inside it but not elsewhere in the spawn circle. `/phuwmc integrations` in the region lists it, and `%region%` on the HUD shows its id.
- [ ] With WorldGuard: an ambient sound with `region: <id>` plays only inside that region.
- [ ] With nightcore and a NightExpress plugin (e.g. ExcellentShop): set an item's currency to `phuwmc_coins`, buy it, and `/coins` goes down by the price; with too few coins the purchase is refused.
- [ ] The sidebar looks right (title animates, your coins and level are yours); `/hud sidebar off` hides it and it stays hidden after rejoining.
- [ ] **Menus:** `/menu` opens with PHUWMC's own window (dark, red header, the title in white, slots lined up with the items). The buttons are the PHUWMC Icons, not Minecraft items. Hovering a button shows its name and lore. Back, Close and every button work.
- [ ] If the window is a pixel or two off the items, or the "Inventory" label shows through, send a screenshot: the picture's offsets are two numbers in the plugin.
- [ ] `/mod` and a grave open with the same window.
- [ ] **Hotbar HUD:** coins sit left of the hotbar and the level and XP bar right of it, level with the hotbar, clear of the off-hand slot; the rotating panel sits one line above. Numbers are readable and the panels have a dark backdrop. `/hud layout minimal` and `/hud layout strip` change it; `/hud hotbar` hides it.
- [ ] A teleport countdown or other action bar message still appears above the hotbar while the HUD is showing.
- [ ] **PHUWMC Icons** look sharp in a menu title and in chat (`:icon_home:` after adding it to your pack in the Glyph Library) at your GUI scale.
- [ ] After a restart, other players show as their faces on your locator bar (not dots).
- [ ] The tab list shows the server logo above PHUWMC (adjust `logo.height`, `ascent` and `space-lines` in resourcepack.yml if it overlaps).
- [ ] The sidebar title shows the server logo, and the rank line shows the rank's glyph (adjust `logo.hud` in resourcepack.yml if the logo overlaps).
- [ ] Nametags: a friend sees your rank tag(s) with your name under it, centred together (e.g. `:bt:` then `:admin:`, name below), and no second vanilla name. Change your rank or tags: it updates at once.

**Moderation menus** (the bot checks that the menus open, list players and show the right buttons for a Mod; the pop-up forms need a real 26.3 client)
- [ ] `/mod` → a player → **Ban**: the picker's ◀ ▶, bar and presets feel right; durations over your limit are locked; **Custom duration…** accepts `2d12h`; **Type a reason…** opens a text box; the review screen shows everything.
- [ ] After confirming, the player page refreshes and shows **Unban**; the History page shows the ban like one made with `/ban`.
- [ ] As a Mod, a ban over 1 day isn't offered, and you can't lift an Admin's ban.
- [ ] Banish asks twice. Esc on a form closes it without doing anything.

**Voting, chat hover and Discord** (the bot checks the hover text; `/phuwmc reward` is checked from the console; these need your check in game)
- [ ] With NuVotifier and CustomVoting installed: `/fakevote <you>` (or a real vote) runs `phuwmc reward`, and you get "Thanks for voting!" with the coins and XP.
- [ ] Hover over a name in chat: rank, level, playtime and join date; clicking the name puts `/msg <name> ` in the chat box.
- [ ] Teams with a friend: create, invite (click Accept), `/team info`, `/team tp` (stand still 3 s, 1 coin taken; walking cancels it), `/topteams`, leave, disband.
- [ ] With DiscordSRV installed: `/discord` shows the PHUWMC invite, and `/discord link` gives DiscordSRV's linking code.

**Random challenges** (the automatic tests cover the oak-log win, a creative player seeing but not finishing it, the coin fallback for a client without the pack, a Guest being refused, the timer, and a command reward. These are what only you can judge)
- [ ] A challenge appears in chat in the announcement style, with a boss bar counting down, including for a creative or spectator player. `/challenge` shows your own progress. Creative and spectator progress stays at zero.
- [ ] A jump on land counts once. A jump in water, on a ladder, or in a minecart does not count.
- [ ] Picking up cobblestone from a block you broke during the challenge counts. Dropping it and picking it up, another player's drop, a chest broken before the challenge, a dropper or dispenser, and `/give` do not.
- [ ] With the resource pack loaded, the winner line and `/coins` show the coin glyph. With the pack declined, both show the fallback (⛃) and never the private-use character.
- [ ] Killing a hostile mob, crafting a diamond pickaxe, catching a fish, and walking 100 blocks each complete the matching challenge. The first player to finish is named, with the XP and the extra reward, and a second player does not get it.
- [ ] If the time runs out, chat says there was no winner. `/challenge stop` does the same. `/challenge start jump` runs that one immediately.
- [ ] Inside a WorldGuard region that blocks the action (no breaking, no crafting), that action does not count.

## 45. Known limitations

- **Per-player text only in animated holograms, and it costs entities.** Normal holograms show the same text to everyone. In animated holograms, "each player sees their own copy" gives every nearby player their own text entity (hidden from everyone else), which is fine for a few holograms at spawn but not for hundreds.
- **Items and blocks can't fade.** Minecraft only has opacity for text, so fade and keyframe opacity only affect text elements.
- **Click boxes don't rotate or move with animations.** Minecraft's click areas are upright boxes at the element's position.
- **Menus and the hotbar HUD look their best only with PHUWMC's interface art.** It travels with the resource pack. Without it a player still gets every menu, as a normal chest window with Minecraft items, and no hotbar HUD. How the window, the icon items and the HUD look in a real game client has not been checked yet (CI has no game client); see the checklist.
- **The hotbar HUD is drawn on the action bar line.** PHUWMC's own action bar messages are shown with it. An action bar message from Minecraft itself or another plugin shows until the HUD's next redraw (up to a second), then the HUD replaces it.
- **The hotbar HUD is measured from the middle of the screen**, which is where Minecraft draws the hotbar. It can sit beside or above the hotbar; it can't be pinned to a screen corner, because the server is never told how wide a player's screen is.
- **HUD text has its own small font** with letters, digits and common punctuation. Other characters show as `?`.
- **PHUWMC Icons are 16×16 shown 8 pixels tall.** They are pixel-exact at GUI scale 2 and 4. At GUI scale 1 and 3 some of their lines look uneven.
- **Menu lists show online data.** The players list and profiles are for online players; the leaderboards update once a minute.
- **Disabled modules keep their commands until a restart.** Paper registers commands at startup. The commands still answer, but they say the feature is off.
- **Wildcard permissions** (`*` or `plugin.*`) aren't supported in `ranks.yml`. List nodes individually, or use a plugin's own parent node (like `phuwmc.admin`).
- **Players without the resource pack see boxes** instead of textures in the tab list and nametags, which look the same for every viewer. The pack is required by default for this reason.
- **Nametag height** depends on the client's rendering. The default `height: 0.8` is a starting point to fine-tune in game.
- **Self-hosting the pack needs one open port** (8163 by default). If your host can't open one, use `hosting.mode: url`.
- **Folia is not supported.**
- **The SQLite driver is downloaded by Paper** on the first start (from Maven Central, through `libraries` in plugin.yml) and kept in `libraries/`. A server with no internet access at all would need it copied there by hand.
- **Vanish can't hide everything.** Opening a chest still animates its lid for nearby players, and other plugins' commands may still list or accept vanished names.
- **Commands over RCON** that read the database (coins, playtime, moderation) wait up to a few milliseconds for it, so RCON gets the reply. In game the server never waits.
- **Months and years in durations are fixed lengths** (30 and 365 days).
- **Level 50's animation only moves where text is redrawn** (tab list, nametags, holograms). A chat message can't change after it's sent, so chat shows one moment of the gradient.
- **Resource pack glyphs can't be used in the MOTD.** The server list is drawn before the pack is downloaded; plain Unicode symbols work.
- **Anti-spam can't judge what a message means.** Someone can still type 50 different short sentences for a community reward; the minimum length, the repeat check and the 3-second counting gap make that slow, not impossible.
- **The moderation forms are Minecraft's own dialogs** (added in 1.21.6). Paper still marks the dialog API as experimental, so a future Paper update could need a small change there.
- **Hidden commands use an allowlist.** If you add another plugin, add its commands to `command-visibility.allowed` in `commands.yml` (or switch to `mode: hide-vanilla`), or non-op players won't see them.
- **"Cosmetics" as level rewards** are permissions or console commands: PHUWMC has no cosmetics shop of its own.
- **AFK Pool limits:** the per-visit cap starts again on rejoin (the daily cap and re-entry cooldown still apply); "a day" is the server's time zone; there's no per-IP limit, so alts can each earn their own daily cap; a reward already being paid when a player logs out still arrives (that interval was complete). On land, being pushed to another block (by a piston or another player) counts as activity and restarts the wait; keep the pool area simple.
- **Random challenges share the announcements clock.** If the announcements module is off, challenges do not start and do not time out. Challenge lines use the announcement style and sound, and they do not wait for `min-gap`. A region or spawn protection that cancels the action (breaking, picking up, crafting) means that action does not count.

## 46. Random challenges (`challenges.yml`)

One challenge is open at a time. It starts on its own, the first eligible player to finish it wins, and chat says who won and what they received — or that it ended with no winner. The timer is the announcements module's once-a-second clock (no second scheduler). The lines use the announcement style, header, footer and sound. They do not wait for `min-gap`, so the winner is announced in the same second.

`/challenge` shows the objective and, for you, your progress. `%challenge%` and `%challenge_time%` are empty when nothing is running.

| Command | What it does | Permission |
|---|---|---|
| `/challenge`, `/challenge status` (alias `/challenges`) | The current challenge and your progress | `phuwmc.challenge` (everyone) |
| `/challenge start [id]` | Start one now. With no id, a weighted random enabled challenge. With an id, that one, even if it is turned off | `phuwmc.challenge.admin` |
| `/challenge stop` | End it and announce that nobody wins | `phuwmc.challenge.admin` |
| `/challenge reload` | Reload `challenges.yml` | `phuwmc.challenge.admin` |

`phuwmc.challenge.admin` is a child of `phuwmc.admin`, so the Admin rank and operators already have it.

**Timing.** After a start or a reload, the first challenge waits `start-delay` (3m). It opens only when at least `min-players` eligible players are online; an empty server stays due and opens on the next second someone eligible is there. The challenge lasts `duration` (5m). After it ends, the next one waits `cooldown` (2m) plus a random time from `min-interval` to `max-interval` (10m–18m). `enabled: false` stops the automatic clock. `/challenge start` still runs one.

**Who can win.** Players in `modes` (survival and adventure) and, if `worlds` is not empty, in one of those worlds. Creative and spectator players still get the announcement, the boss bar and the end-of-challenge message, and they cannot make progress or win. Joining late is allowed; progress starts at zero for that challenge and is kept if they disconnect and come back before it ends.

**The seven defaults.** `count` is fixed. Set `min` and `max` instead to roll the number when the challenge starts. `weight` (default 1) is how often that challenge is picked.

| id | What the first player has to do |
|---|---|
| `jump` | Jump 20 times. Flight, elytra, vehicles, ladders and water do not count, on both the jump and the statistic. Those two signals are one jump only on the same server tick or the next one. |
| `oak-logs` | Break 10 oak logs. A log a player placed during the challenge does not count, including after a piston pushes or pulls it. Once that block is broken or destroyed, a natural block in the same spot can count. Stripped logs do not count unless you add them. |
| `hunt` | Kill one hostile mob. Name a mob (`zombie`) instead of `hostile` to require that mob. |
| `diamond-pickaxe` | Craft one diamond pickaxe. A shift-click counts every pickaxe the grid can make. |
| `cobblestone` | Pick up 16 cobblestone that appeared after this challenge started. A block's own drop counts, and a mob's loot-table drop counts. The credit is the amount Paper puts on the picked-up stack (what entered the inventory). The amount left on the ground is not subtracted again, so room for 10 of a 16-pile credits 10. A block a player placed during the challenge does not count, including after a piston moves it. Once that block is gone, a natural block in the same spot can count. Items stored in a block, equipment that actually fell, item frames, armor stands, chest boats, another player's drop, a dispenser, and `/give` do not. Progress does not carry into the next challenge. |
| `fish` | Catch one fish (cod, salmon, pufferfish or tropical fish). Junk does not count. `any` counts every successful catch. |
| `travel` | Travel 100 blocks horizontally, on foot, swimming or with an elytra. A move longer than `travel-max-step` (16) is a teleport and does not count. Boats and minecarts do not count unless `travel-vehicles` is true. |

**Rewards.** Every winner gets `guaranteed-xp` (50) plus one roll from `reward-pool`. Each entry has a `weight`, a `min` and a `max`, and a type: `coins`, `bonus-xp`, or `command`. The default pool is 20–60 coins (weight 55) or 30–80 bonus XP (weight 45). Coin amounts in the winner line and in `/coins` use that player's own symbol: the resource-pack glyph when they have the pack, and `currency.fallback` in `economy.yml` (or the glyphs.yml symbol, ⛃) when they do not. A private-use pack character is never sent to someone without the pack. `:name:` glyphs in the objective, the reward sentence, the boss bar and the action bar follow the same rule. Optional `text:` on a reward entry replaces that sentence (`%xp%`, `%coins%`, `%amount%`, `%bonus%`). A command entry runs once, as console, after the coins and XP are saved. Placeholders: `%player%`, `%uuid%`, `%amount%`, `%challenge%`, `%objective%`. The file's command example is a comment, so nothing runs it until you add an entry with a weight. Coins and XP go through the economy and levels modules, on the database thread. The same challenge cannot be paid twice. If the economy or levels module is off, that half is skipped and the announcement does not claim it was given.

**Adding a challenge of an existing type** is a new block under `challenges:` (an id, a type, a count, and the block, item or mob). **Adding a type** is a code change: register the id, emit a signal from the one listener, and add an `objective-...` line in `messages.yml`.

Sentences players read are in `messages.yml` under `challenges:`. `/challenge reload` reloads the file. A challenge that is already open keeps its objective; the new settings apply to the next one.

## 47. Death messages (`death-messages.yml`)

PHUWMC replaces Minecraft's death messages with its own. There is still exactly one message per death: everyone gets it, the console logs it, and chat bridges such as DiscordSRV see it. Turn the module off in `config.yml` (`deathmessages: false`) to get Minecraft's back.

- **Categories:** `player` and `player-ranged` (killed by a player), `mob` and `mob-ranged`, `fall`, `drowning`, `lava`, `fire`, `explosion`, `void`, `suffocation`, `starvation`, `freezing`, `lightning`, `magic`, `prickle` (cactus, berry bushes), `falling-block`, `kinetic`, `kill` (`/kill`) and `other`. Each lists Minecraft's damage types it covers, so you can move a type or add a category.
- **Random variations:** give a category several messages; one is picked each time, never the same twice in a row. `with-killer:` lines are used when someone is to blame (pushed into lava, knocked off a ledge).
- **Mobs:** `mobs:` gives one kind of mob its own lines (the default file has `creeper` and `warden`), used for anything it kills.
- **Placeholders:** `{player}`, `{killer}` (a player's name, a named mob's name, or the mob type), `{weapon}` (the killer's held item, with its tooltip on hover), `{death_cause}` (the category's `name`), and every PHUWMC `%placeholder%` for the player who died.
- **Formatting:** MiniMessage colours, HEX (`<#FF5555>`), gradients, ordinary Unicode (☠ ⚔ ❄) and pack glyphs (`:skull:` or `<glyph:skull>`). If someone online has no resource pack, they get the same message with glyphs.yml symbols instead of pack glyphs.
- Vanished staff still die quietly, and the `show_death_messages` gamerule still turns all of them off.
- `/deathmessages test <category|all> [killer]` shows a message to you only. `/deathmessages list` lists the categories. `/deathmessages reload` (or `/phuwmc reload deathmessages`) applies edits with no restart.

## 48. Menus (`menus.yml`, `/menu`)

`/menu` opens the server menu: one place to reach everything, with every value the player's real one.

| Menu | What it shows | Opens from |
|---|---|---|
| `main` | Your head with level, coins, playtime and team, and a button per feature | `/menu` |
| `profile` | Rank, first join, team, level and XP, coins, playtime, rules; for another player also Message, Teleport request and Pay | `/menu profile [player]`, the players list |
| `stats` | Playtime, level, coins, kills, deaths, distance, fish | profile, main |
| `ranks` | Every rank, highest first; yours is the enchanted book | main |
| `coins` | Balance, pay, richest players, how to earn | main |
| `rewards` | What pays coins and XP: playing, levels, chat, the rules, challenges, voting, Discord | main |
| `teams` | Your team, create/invite/accept/leave, teleport, all teams, top teams | main |
| `leaderboards`, `top-coins`, `top-levels`, `top-playtime`, `top-teams` | The top 10 of each, as player heads | main |
| `travel` | Spawn, homes, /back, teleport to a player or teammate, AFK Pool, graves | main |
| `homes` | Your homes: click to go, right-click to delete, a button to set one | travel, main |
| `players` | Everyone online, by rank; a click opens their profile | travel, server |
| `settings` | Hotbar HUD, sidebar, boss bars, hide players, teleport requests, AFK, the resource pack | `/settings`, main |
| `server` | Players online, version, TPS, Discord, rules, help | main |
| `rules` | The rules from rules.yml, and Read and accept | main |
| `help` | The commands, grouped by what they do | main |
| `afk` | The AFK Pool, your AFK status | main |
| `challenges` | The running challenge and its time left | main |
| Staff | Opens `/mod` (only for `phuwmc.moderation.gui`) | main |

There is no cosmetics menu: the plugin has no cosmetics yet, and a button that did nothing would be worse than none.

**How the menus stay honest**
- A button is left out when its module is off, when the player lacks its permission, or when it runs a command the server doesn't have (the Voting button needs a `/vote` command, for example CustomVoting's).
- A click checks the permission again, and then runs the command exactly as if the player had typed it: whatever stops a typed command (being frozen, `/pay` before accepting the rules, hidden commands) stops the button too.
- `menus.yml` is checked when it loads: a button that opens a menu that doesn't exist is reported.

**One look for every menu.** `/menu`, `/mod` and graves all get the same window:
- With PHUWMC's interface art, the window is PHUWMC's own (dark, red header, white title) and buttons are the PHUWMC Icons.
- Without it, the window is the normal chest with a glass frame (`theme.filler`) and Minecraft items (`material`). Glyphs in text fall back to the plain symbols in glyphs.yml.
- `theme.background: false` switches the drawn window off for everyone.

**Editing.** Each menu in `menus.yml` is a title, a number of rows and buttons. The file's header explains every setting. The short version:

```yaml
menus:
  main:
    title: "<bold>PHUWMC</bold> Menu"
    glyph: icon_compass
    rows: 6
    items:
      homes:
        slot: 20                 # 0 = top left, 9 per row
        icon: icon_home          # the PHUWMC Icon shown as the item
        material: RED_BED        # the item for players without the interface art
        module: homes            # hidden when that module is off
        name: "<primary><bold>Homes"
        lore: ["<gray>You have <white>%homes%</white> of <white>%homes_limit%</white> homes."]
        click: ["menu homes"]    # menu, back, close, command, run, suggest, message, console, refresh
```

- The bottom row is kept for **Back**, **Close** and the page buttons, which every menu gets by itself.
- A menu you don't have in your file uses the built-in one, so new menus in an update appear without editing. `enabled: false` removes one.
- Open menus redraw their values every `theme.refresh-seconds`.
- New placeholders for menus (they work in any PHUWMC text): `%first_join%`, `%homes%`, `%homes_limit%`, `%stat_deaths%`, `%stat_player_kills%`, `%stat_mob_kills%`, `%stat_distance%`, `%stat_jumps%`, `%stat_fish%`, `%hud_hotbar%`, `%hud_sidebar%`, `%hud_bossbar%`, `%hud_actionbar%` (on/off) and `%hud_layout%`.

## 49. Hotbar HUD (`hud.yml`)

Small panels beside and above the hotbar: coins on the left, level and XP bar on the right, and one line above that takes turns showing playtime, players online, your team, the running challenge and AFK.

- **It is drawn with PHUWMC's interface art**, so it has its own icons, panels and progress bar and is not a scoreboard. Only players who have the art see it.
- **Layouts** (`hotbar-hud.layouts`): `classic`, `minimal` (coins and level, no panels) and `strip` (one row above the hotbar). Players choose with `/hud layout <name>` and switch the HUD with `/hud hotbar`; both are remembered. Add your own layouts in `hud.yml`.
- **A panel** has an `anchor` (left or right of the hotbar, or center), a `row` (0 = level with the hotbar, 1 and 2 beside the hearts and armour, 3 above them for centred panels), an `offset` in pixels, an `icon` (any PHUWMC Icon), `text` with placeholders, a `color`, an optional `bar` (`%xp_progress%`) and `backdrop`. `show-if`, `permission` and `worlds` decide who sees it and when. `cycle:` gives a panel several faces that take turns; a face with nothing to show (no team, no challenge) is skipped.
- **Not everything at once:** the default shows two values all the time and rotates the rest through one panel.
- `hotbar-hud.update-interval-ticks` is how often it redraws (20 = once a second, at most 40).
- It hides in Spectator mode, where there is no hotbar.
- **How it works:** the HUD is one line of action bar text. Spacing characters move each panel sideways from the middle of the screen, and four fonts with a lowered baseline (`phuwmc:hud0` to `hud3`) put the rows beside and above the hotbar. Every panel moves back by exactly as much as it moved out, so the line has no width and a real action bar message still appears centred.

## 50. PHUWMC Icons and the interface art

**The PHUWMC Icons** are 80 original icons, 16×16, in seven categories:

| Category | Icons |
|---|---|
| Player & Social | profile, friends, team, party, player settings, online, statistics, chat, mail |
| Economy & Rewards | gold coin, silver coin, currency, treasure chest, shop, rewards, daily rewards, voting |
| Progression | XP, level, level up, achievement, trophy, challenge, quest, leaderboard |
| Server & Navigation | home, spawn, compass, teleport, world, warps, settings, information, help, rules |
| Gameplay | sword, pickaxe, diamond, emerald, heart, shield, armour, fishing, mining, farming |
| Seasonal & Special | Christmas, Halloween, Easter, Valentine's Day, Pride, birthday, sale, special event |
| Interface | playtime, AFK, AFK Pool, back, next, close, confirm, rank, patron, staff, vanish, notifications, locked, grave, cosmetics |

- **Each minigame has its own icon** (Gameplay, Minigames): `icon_pillars` (five pillars), `icon_sumo` (the platform), `icon_turfwars` (a floating island half blue, half red) and `icon_buildbattle` (a floating island with a plot and a house); Capture the Wool has `icon_ctw` (an island with red, white and blue wool). They are three-dimensional, drawn 32×32 with a yellow outline, and shown at the same size as the other icons: sharpest in a menu slot at GUI scale 2 and 4, and in text at GUI scale 4. It is the game's `icon:` in `minigames.yml`, so it shows on the game's button in `/minigames`, in `/stats`, in the title of the game's own menu and arena list, and at the top of its stats page. A server that still had the old icons (trophy, target, sword, pickaxe) is moved to the new ones once; an icon you chose yourself is kept.
- **One name everywhere.** An icon's id (`icon_home`) is its texture's file name, its name in text (`:icon_home:`, `<glyph:icon_home>`), its name in the Studio, and the `icon:` of a menu button or HUD panel.
- **Where they are kept.** `studio/glyph-art/icons.src.js` is the original artwork (flat colours on a 14×14 grid). `node studio/glyph-art/build.js` shades and outlines every icon the same way and writes the Minecraft-ready PNGs (`studio/assets/glyphs/icons/`), the Glyph Library's data, `studio/spec/glyph-registry.json` (every glyph in the Library) and the copies inside the plugin. `studio/glyph-art/README.md` explains how to draw one. CI fails if the generated files don't match the art.
- **They show 8 pixels tall**, like the 8×8 glyphs, so they sit on a line of text with twice the detail.

**The interface art** is what the plugin adds to the pack for its menus and HUD: the icons as a font and as items, the menu window and the HUD's fonts. It is separate from your glyphs:
- It lives in PHUWMC's own files (`assets/phuwmc/font/ui.json`, `hud0-3.json`, `items/ui/`, `textures/font/ui/`), so your font (`phuwmc:ranks`) and your `phuwmcpack.zip` are never changed.
- **Self-hosting:** it is added to what PHUWMC sends, like the logo. Nothing to do.
- **Your host sends the pack (Minehut, `hosting.url`):** it travels in the second pack PHUWMC serves (the one that carries the locator faces), or run `/resourcepack combine` and upload `resourcepack/upload/phuwmc-combined.zip`, which has everything in one file. After a plugin update that changes the art, combine and upload again; until then PHUWMC says so in the console and uses the plain look.
- A glyph in your own pack with the same name as an icon wins in text.
- `phuwmc-interface: false` in `resourcepack.yml` keeps it out of the pack.
- You do **not** need to add the icons to your pack in the Studio for the menus to use them. Add them there when you want them in your own font, for example to use `:icon_home:` in chat for players who only have your host's pack.

---

## 51. Minigames (`minigames.yml`, `pillars.yml`, `/minigames`)

One framework for every minigame, with **Pillars of Fortune** (solo, up to 16 players) as the
first game. A player picks a game from the menu or an NPC, waits in that game's lobby, is
moved to a free arena when enough people have joined, plays, and goes back to the hub with
exactly what they had before.

**How it fits together**

- **The hub** is your normal lobby. `/minigames sethub` marks where players return to.
- **Players wait in the Party Games lobby** (`/minigames setwaiting`, standing where they should wait), and each game has one or more **arenas**. A game tried on its own with `/game test` waits there too, unless it was given its own lobby (`/minigames setwaiting <game>`, hidden from Tab).
- **Arenas are separate from the game.** An arena is a box in a world plus numbered points
  (pillars, cages). The game only says which points it needs.
- **A player's own things are safe.** On joining, their inventory, armour, XP, health, food,
  effects, game mode and position are saved to disk and cleared; on leaving, on the match ending,
  or the next time they join after a crash, everything comes back. Nothing from a game comes home.
- **After a match the arena is put back** block by block from a saved copy, then opens again.

**Setting up Pillars of Fortune**

1. `/minigames world create pillars`: an empty void world. `/minigames world tp pillars`.
2. Build the arena: one pillar per player (2 to 8), spaced apart.
3. `/minigames createarena <name> pillars`.
4. Stand at one corner of the arena's box and run `/minigames setarena <name> 1`, then the
   opposite corner with `2`. Leave room above and below: leaving the box means being out.
5. Stand on each pillar and run `/minigames setpillar <name>`. Each call adds the next pillar.
6. `/minigames validate <name>` lists anything missing.
7. `/minigames enable <name>` saves the copy the arena is restored from. After changing the
   build later, run `/minigames save <name>`.
8. In your lobby: `/minigames sethub`, and `/minigames setwaiting pillars` where players wait.
9. For an NPC, give it the command `join pillars`.

**Players**

| Command | What it does |
|---|---|
| `/minigames` | The games menu |
| `/join <game>` | Join that game (with several arenas, the arena menu opens) |
| `/join <arena>` | Join that arena |
| `/leave` | Leave the lobby or the match |
| `/menu minigame-stats [player]` | Minigame statistics, per game |
| `/leaderboards` (`/lb`) | The leaderboards menu: richest, levels, playtime, teams, AFK, longest bow shot in any minigame, most wool captured |
| `/minigames top <game>` | Most wins |

**Staff**

| Command | Who | What it does |
|---|---|---|
| `/minigames arenas` | Mod | Every arena and what it's doing |
| `/spectate` | Everyone | Watch a game that is being played, as a spectator: with one game on it goes straight there, with several a menu lets you pick; `/leave` to stop. Mods and Admins get the staff list and watch unseen (vanished) |
| `/mod` → Live Games | Mod | The same, as a menu |
| `/minigames stop <arena>` | Admin | End a match now, with no winner and no rewards |
| `/minigames forcestart <game>` | Admin | Start a lobby without waiting |
| `/minigames reset <arena>` | Admin | Put an arena back from its saved copy |
| `/minigames disable <arena>` | Admin | Take an arena out of use |
| `/minigames reload` | Admin | Re-read the files |

**Settings.** `minigames.yml` holds each game's player counts and rewards, the lobby countdown,
the commands allowed in a game, the lobby scoreboard and chat. `pillars.yml` holds the cage
block, the start countdown, how often items arrive, the match time limit, the scoreboard and
the item table (categories with weights, and items that never appear).

**Rewards** are paid once per match: for playing, per kill (capped) and for winning. A match
with fewer than two players or shorter than `min-seconds` pays nothing, and leaving while
still alive forfeits the play reward.

**Placeholders** for NPCs and holograms: `%phuwmc_minigame_<game>_players%` (everyone in that
game now: in its lobby or in a match), `_waiting%`, `_playing%`,
`_max%`, `_min%`, `_name%`, `_status%`; `%phuwmc_minigames_players%` is every game together.

## 52. Inventories per world (`inventories.yml`)

Worlds are put into groups, and each group has its own inventory, armour, ender chest, XP,
health and food. Walking from a `lobby` world into a `survival` world swaps what you carry;
walking back swaps it again. Worlds in the same group (a survival world with its Nether and
End) share one.

```yaml
groups:
  survival:
    worlds: ["survival*"]
  lobby:
    worlds: [lobby]
  pillarsoffortune:
    worlds: ["pillarsoffortune*"]
```

The names are placeholders: put your real world names in. `*` matches the rest of a name.

- Players in a minigame are left alone: the minigame keeps and returns their things itself.
- `phuwmc.inventories.bypass` (Admins only by default) keeps one inventory across groups. It
  never applies inside a game.
- `/inventories status` shows the groups and which one you are in; `/inventories reload` re-reads the file.

## 53. Launch pads (`launchpads.yml`)

Step on a gold pressure plate and you're thrown forward (the way you look) and up. There's
nothing to set up per pad: place the plate and it works.

- **Power:** `power.forward` (speed along the way you look; 0 = straight up) and `power.up`.
- **Sound:** `sound.sound`, `volume`, `pitch`. Any Minecraft or resource-pack sound, heard by players
  nearby. `""` = none.
- **Trail:** `trail.particle` (cloud, firework, end_rod, flame...; `dust` uses `trail.color`), `count`,
  `spread`, `every-ticks`, `max-seconds`. Follows the player until they land.
- **Limits:** `plate` (another plate type), `block-below` (only plates on that block launch),
  `worlds`, `permission`, `cooldown-ticks`, `skip-in-minigames` (on: plates in arenas stay plates).
- The landing takes no fall damage (`no-fall-damage`).
- Module switch: `modules.launchpads` in config.yml. Apply changes with `/phuwmc reload launchpads`.

## 54. Floating logos (`logos.yml`, `/logo`)

Big pixel-art pictures floating in the world, like game logos over the hub NPCs. Each logo is
one display entity showing a picture from the server's resource pack: no blocks, nothing saved
in the world.

1. Put PNG pictures in `plugins/PHUWMC/logos/` (file names: a-z, 0-9, `-` and `_`; up to
   512 x 512 pixels; a transparent background works best). PHUWMC starts the folder with
   `pillars.png`, `sumo.png` and `buildbattle.png`.
2. Run `/logo reload`. New pictures are added to the resource pack and players get the new pack.
3. Stand where the logo should go, look the way it should face, and run
   `/logo place <picture> [blocks wide] [name]`. It appears three blocks above your feet.

| Command | What it does |
| --- | --- |
| `/logo list` | The pictures in the folder and the logos placed |
| `/logo place <picture> [blocks wide] [name]` | Places one above where you stand |
| `/logo move <name>` | Brings it to where you stand |
| `/logo nudge <name> <up\|down\|north\|south\|east\|west> [blocks]` | Moves it a little (0.5 blocks unless you say) |
| `/logo size <name> <blocks wide>` | 0.5 to 64 blocks |
| `/logo rotate <name> <north\|south\|east\|west\|degrees>` | Turns it |
| `/logo teleport <name>`, `/logo remove <name>` | |
| `/logo reload` | Reads `logos.yml` and the folder again |

- A logo is a real 3D sign: it reads the right way round from the front and backwards from behind.
  If players see the back, turn it with `/logo rotate`.
- Logos are 3D: the picture is pushed out `thickness` picture pixels deep, with sides in each
  pixel's own colour (shaded darker by the game) and holes where the picture is see-through.
- `logos.yml`: `default-size`, `thickness` (in picture pixels, 1 to 16), `full-bright` (on: bright at night),
  `view-range`, and the placed logos themselves.
- Players who refused the resource pack don't see logos. Permission: `phuwmc.logo.admin` (admins).
- Module switch: `modules.logos` in config.yml.

## 55. Turf Wars (`turfwars.yml`)

Mineplex's Turf Wars: Red against Blue (1 v 1 up to 8 v 8) on a floor split into lines.

- **Build time** (40 s, then 20 s each round): no fighting. Build with wool, only above your own turf
  (64 wool in round 1, 32 after; running low gives 1 back every 5 s up to 4).
- **Combat time** (90 s): bows. An arrow hit kills (Shredder arrows do 9 damage); arrows break
  wool. Each kill takes lines from the other team: 3 in round 1, 4 in round 2, and so on. The
  dead player is back at their spawn at once with 6 wool, with one life fewer.
- **The border:** you can't step onto the other team's turf, you're thrown back. Infiltrators can
  during combat, getting slower the longer they stay. Standing by the enemy spawn hurts.
- **Winning:** take every line, or knock every player of the other team out (3 lives each), or
  have more lines after 15 minutes (equal = draw). Everyone on the winning team gets the win reward.

Kits (the nether star in slot 9): Marksman (free), Infiltrator (750 coins: iron sword, crosses the
border) and Shredder (1,500 coins: a full draw fires a spray of arrows). Bought once with coins and
kept for good; the kit a player picked last is saved and used again next match. Prices and every number above are in
`turfwars.yml`.

Arena: `/minigames createarena turfwars <name>`, `setarena <name> 1|2` (a box round the map; its
bottom is the "fell out" height), `setpoint <name> red 1` and `blue 1` (spawns; add more numbers to
spread a team out), then stand on the floor at two opposite corners for `setpoint <name> floor 1`
and `floor 2`. The blocks under those corners' area are the turf: PHUWMC colours them red and blue
(air is left alone) and puts them back after the match. Lines run across the line between the
two spawns. Statistics, leaderboards and `/stats` work as for every game.

Kills, bow shots and killstreaks (13 Dec):

- **Bow distance:** when an arrow from a player's bow hits someone on the other team in combat,
  PHUWMC measures how far apart the two were at that moment. A bow kill says it
  (`Tia shot Tom from 42 blocks`), and a hit or kill from `long-shot-blocks` (30) or further gets its
  own line. Misses, arrows in blocks and other damage are never measured. Each player's longest hit
  is kept as a record.
- **Coins per kill:** a kill pays 7 coins and 8 XP (`minigames.yml` → `games.turfwars.rewards.kill`;
  it was 2 coins). The killer is told at once; the coins arrive with the match's other rewards when
  it ends, once per match, up to `max-kills-paid` kills, and only in a match that counts (two or
  more players, at least `min-seconds` long). Your own death or a team mate never counts as a kill.
- **Killstreak:** `killstreak.kills` (5) kills in a row without dying are announced to the match and
  give the player `killstreak.xp-bonus` (0.25 = a quarter more) of the XP the match pays them. It is
  unlocked once per player per match and kept when the streak ends; it is paid as its own reward
  when the match ends, so it can't be paid twice or stacked.
- **Statistics:** best killstreak, longest bow hit and coins from kills are on the Turf Wars page in
  `/stats` (`%minigame_turfwars_best_killstreak%`, `_longest_hit%`, `_kill_coins%`), the current
  streak is on the match sidebar (`%mg_streak%`), and there are two more leaderboards:
  `/minigames top longest-hit turfwars` and `/minigames top killstreak turfwars` (also from the
  stats page).

Lives, faster capture, back to your turf, teams (14 Dec):

- **Lives:** `lives` (3). The life a player starts on counts: they can die twice and come back
  twice, and are out on the third death. A player who is out is a spectator of the match (the
  same as in every other game) and still wins if their team does. Lives are kept per player for the
  match; leaving the game or the server is leaving for good, so reconnecting can't reset them.
  `lives: 0` = nobody is ever out. The sidebar shows your lives (`%mg_lives%`, `%mg_lives_bar%`)
  and how many players each team still has (`%mg_red_alive%`, `%mg_blue_alive%`).
- **Two ways to win:** all of the other team's turf, or nobody left on the other team. Either ends
  the match at once: after that no kill, respawn or line counts.
- **Turf per kill:** `lines-per-kill.first-round` is now 3 (it was 1), plus `more-each-round` (1)
  each round after. Each team starts with half the floor's lines, so on a 50-block floor that is
  about 6 kills more than the other team instead of about 13. An untouched `turfwars.yml` is moved
  to 3 once; a number you set is kept. One death moves the line once, whatever happens in the same
  moment. Each team's share is shown as a whole percentage that always adds up to 100
  (`%mg_red_percent%`, `%mg_blue_percent%`).
- **Back to your turf:** `return-to-turf.seconds` (30). After a respawn that isn't on their own
  team's turf, a player has that long to stand on it again. The time left is above the hotbar
  (`%mg_return%` for the sidebar), red with a beep from `warn-at-seconds` (10). Getting back stops
  the clock; running out costs a life and the next respawn starts a new clock (or the player is
  out). Only a respawn starts it. `seconds: 0` = off.
- **Teams and parties** (`minigames.yml` → `team-balance`, for every team game): players in the same
  PHUWMC team (`/team`) when the match starts are put on the same side while the sides stay even
  (`max-size-difference: 1`); a party too big for that is split as evenly as possible (4 friends in
  a game of 6 go 2 and 2). `keep-parties-together: false` = players just take turns.

## 55a. Capture the Wool (`ctw.yml`)

Red against Blue, 2 to 16 players, on floating islands (`/join ctw`). Each team's wool sits at its
base. A player punches (or right-clicks) the **other** team's wool to take it, carries it home and places it in a free
slot of their own team's monument: a capture. The wool is then back at the other base and can be
taken again. The first team with 3 captures wins (`captures-to-win`); after `max-seconds` (20
minutes) the team with more captures wins, equal is a draw.

- **The wool** is always in exactly one place: at its base (a block), carried by one player (a
  marked item in hotbar slot 9, with a line above the hotbar), or dropped. The carrier glows in
  their own team's colour so everyone can find them; the glow stops the moment they capture, die,
  leave, or the wool goes home. Only the
  marked item scores: wool mined from the map can't be put in a monument. It can't be dropped,
  put in a chest, placed anywhere else, or scored for its own team. If the item ever goes missing
  the wool is put back at its base.
- **Dying with it** (`wool.drop-on-death: true`): it lies where the carrier died for
  `wool.return-seconds` (30). The other team picks it up by walking onto it, its own team sends it
  home by walking onto it, and left alone it goes home by itself. Falling into the void or leaving
  the game with it sends it straight home. `false` = it always goes straight home.
- **The monument:** up to three slots per team (points `redmonument 1-3`, `bluemonument 1-3`). A
  captured wool stays in its slot for the rest of the match and can't be broken; nothing else can
  be placed there. The next free slot sparkles for the carrier.
- **Building:** everyone can place and break blocks anywhere inside the arena's box (blocks you dig
  up can be placed again), except within `spawn-protection-radius` (2) of a spawn point. Leaving
  the box is a death. The framework's arena copy puts everything back after the match.
- **Kit** (`kit.items`): iron sword, bow, 64 arrows, 32 steak, and leather armour in the team's
  colour. Given at the start and again after every death; nothing leaves the game. Add blocks or a
  pickaxe there if your map needs bridging.
- **Respawn:** at once, at the team's spawn, safe for `respawn-protection-seconds` (3).
- **Bonuses** (`rewards`, paid with the match's rewards when it ends): each wool a player captures
  is worth `capture.xp-multiplier` and `coin-multiplier` (1.0 = as much again) of that player's own
  match XP and coins; a **perfect run** (one player makes every capture, in a match that started
  with `perfect-run.min-players`, 5) pays 500 coins; the **first bow kill** of the match pays 100.
  Each is paid once per match, and only in a match that counts (`minigames.yml` → `games.ctw`).
- **Teams:** even sides, parties kept together (`minigames.yml` → `team-balance`).
- **Sidebar:** score of each team out of 3, where each wool is (Safe, Taken by, Dropped), what you
  carry (`%mg_red%`, `%mg_blue%`, `%mg_target%`, `%mg_red_wool%`, `%mg_blue_wool%`, `%mg_carrying%`).

Arena: `/minigames createarena ctw <name>`, `setarena <name> 1|2` (a box round the whole map),
`setpoint <name> red 1` and `blue 1` (spawns), `setpoint <name> redwool 1` and `bluewool 1` (stand
in the spot where each team's wool block sits), `setpoint <name> redmonument 1`, `2`, `3` and the
same for `bluemonument` (stand in each empty spot where a captured wool goes; it needs a block
beside or under it to place against), then `validate` and `enable`. Statistics, leaderboards,
`/stats`, the results area and `/spectate` work as for every game. Icon: `icon_ctw`.

## 55b. Watching games (`/spectate`, and the notice when you join)

- **`/spectate` is for everyone** (it needs only `phuwmc.minigames`, which every rank has). With
  one game being played it goes straight there; with several it opens the `spectate` menu
  (`menus.yml`: game, arena, players, time) or lists them in chat; with none it says so. A player
  who watches is a spectator of that match: flying, unseen by the players, unable to touch, hurt or
  build, with no statistics; `/leave` goes back with everything they had. Mods and Admins get their
  own list (`live-games`) and watch unseen, vanished, as before.
- **Told when you join:** a player who joins the server while a game is starting or being played
  is told in chat a few seconds later, with the game's name and `/spectate` (click to run).
  `minigames.yml` → `join-notice` (`enabled`, `delay-seconds: 3`, `cooldown-seconds: 600` so
  reconnecting doesn't repeat it); the text is `minigames.join-live-one` and `join-live-many` in
  `messages.yml` (several games are listed by name, each once).

## 55b2. Joining late, leaving and coming back (`minigames.yml` → `rejoin`)

- **Joining a game in progress.** A player who joins while a match is being played goes straight in when the game has room: a free spawn (Sumo), pillar (Pillars of Fortune) or plot (Build Battle, until the tour begins), or the team with fewer players (Turf Wars, Capture the Wool). Nobody else is moved. With no room, or in a round or role game, they watch and play the next one. In Party Games a new player joins the session being played, with the starting coins.
- **Leaving and coming back.** A player who leaves alive (`/leave`, or disconnecting) keeps their place for `keep-seconds` (120). `/join` (or simply reconnecting) puts them back at the same spot with the same items, health, effects, team, kills and score. The others play on meanwhile, and the match can end without them.
- **No free lives.** A player hit by another in the last `combat-seconds` (12) who leaves is out for good, and the attacker gets the kill. A player who was already out comes back to watch. A finished match can't be come back to. Round and role games (Block Party, Tag, Murder Mystery, Hide and Seek, Hunters, Sniper Rifles, King of the Ladder) keep the old rule: leaving is going out. Rewards count only the time a player actually played.
- **Staff:** `/minigames player <name>` shows the match a player belongs to, whether they are playing, away, out or watching, their team, kills and where they left.
- `rejoin.enabled: false` puts the old behaviour back (leaving is going out); `late-join: false` makes new players wait for the next match.

## 55b3. Particle trails (`cosmetics.yml` → `trails`, `trail-options`)

- `/cosmetics` → **Trails**: 30 trails plus None, 28 a page. Left-click uses or buys one; right-click tries it on for 10 seconds. "Other players' trails" hides everyone else's trails for that player only.
- A trail is drawn only while the player moves, every `every-ticks` ticks (2), for players within `range` blocks (48). Vanished, AFK and spectating players show none, and with `in-games: false` (the default) nobody shows one inside a match.
- Keys are built in (see the file); names, icons, prices and descriptions can change, and taking an entry out removes it from the menu. Prices set the rarity shown in the menu: up to 300 Common, 800 Rare, 1,500 Epic, above that Legendary.
- Each trail uses a particle Minecraft already has, so the resource pack doesn't change. A particle a future Minecraft version renames is skipped without breaking the rest.

## 55b4. Blocks that run a command (`/blockcmd`)

Turn any block into a "crate": look at it (within 6 blocks) and type
- `/blockcmd set <command>`: right-clicking it runs the command as the player (their permissions apply). Start with `console:` to run it from the console; `{player}` is the player's name. Example: `/blockcmd set casino`.
- `/blockcmd left <command>` (or `none`): left-clicking runs this one, like a crate's preview. Example: `/blockcmd left claw prizes`.
- `/blockcmd title <line | line>` (or `none`): a title floating over the block, in small caps (ᴄᴀꜱɪɴᴏ); MiniMessage colours, placeholders and `:glyphs:` work.
- `/blockcmd sparkles <style>` (or `off`): particles around the block: sparkles, flame, soul, gold, rainbow, dragon, ender, hearts, notes, enchant, emerald, bubbles, smoke, witch, totem, snow, cherry, lava, rain, crit, magic, electric or firework.
- `/blockcmd info`, `/blockcmd remove`, `/blockcmd list`.

The block can't be broken (also not by ops: `/blockcmd remove` first), blown up, burnt or pushed, and its own use (a chest or shulker box opening, a door) is replaced by the command. Sneaking ops can hit it without running anything. Saved in `data/block-commands.yml`; permission `phuwmc.blockcmd` (ops).

## 55c. Build Battle: the winner's celebration (`buildbattle.yml` → `winner-effect`)

When the winner is announced, particles play around the winning plot (the plot, not where the
winner stands) for everyone looking at the result: two streams spiralling up around it and bursts
like fireworks above it. `style` (`spiral`, `fireworks`, `both`), `particle`, `burst-particle`
(Minecraft's particle names that need no colour or block), `seconds` (8) and `amount` (6, at most
40). It is particles and sounds only, a fixed number each step, and stops with the result screen.

## 56. Smaller additions (12 Dec)

- **Second and third place pay:** `minigames.yml` → `games.<game>.rewards.second` and `third`
  (coins and XP). Second and third are the last two out, or Build Battle's next best scores.
  Turf Wars has none (the whole winning team wins). A `minigames.yml` without them uses the
  built-in amounts (15 coins/60 XP and 10 coins/40 XP).
- **New statistics:** top-three finishes for every game (`%minigame_<game>_top3%`) and Build
  Battle's best score (`%minigame_buildbattle_best_score%`), on the stats pages in `/stats`.
- **Big arenas:** `minigames.yml` → `max-arena-blocks` (default 4,000,000, up to 40,000,000). A box
  of any size up to that can be saved and put back (before, a box over 16,000,000 saved but could
  not be read back, so the arena switched itself off after its first match). After moving a corner
  the saved copy is for the old box: `/minigames setarena` says so, `/minigames enable` saves a
  new copy by itself, and `/minigames save` refuses a box over the limit. An arena whose saved copy
  is for a different box doesn't count as ready (it could be played in but not put back afterwards):
  `/minigames validate` says so, and an Admin who is online is told in chat when a restore fails.
- **Build Battle entity cap:** `buildbattle.yml` → `plot.max-entities` (default 20) armour stands,
  item frames, paintings, boats and minecarts per plot.
- **Pause screen button:** `menus.yml` → `pause-button`. A PHUWMC button on the Esc screen opens a
  small window of buttons that run commands (Menu, Profile, Minigames, Stats, Rules, Discord by
  default). PHUWMC writes a tiny data pack for it into the main world's `datapacks` folder, so a
  change shows after the next restart. `enabled: false` removes it (after a restart).
- `/hideplayers` is fully gone: its permission is taken off the ranks in `ranks.yml` once.

## 57. Posed podium figures (`minigames.yml` → `results.poses`)

With **BetterModel** installed, the three figures on a results podium are player models wearing the
players' skins, each holding a still pose from the approved mockup. Without BetterModel they are plain
mannequins, as before. (The animated lobby NPCs of 1.x-2.3 are gone: FancyNpcs NPCs look as
FancyNpcs shows them.)

- **Poses:** `standing`, `arms-crossed`, `hands-on-hips`, `waving`, `thinking`, `pointing`, `salute`,
  `sword-salute`, `sword-shoulder`, `cheering`, `dab`, `flex`, `bowing`.
- **Per place** (`results.poses.first`, `second`, `third`): a list; one is picked at random each time.
  `none` = a plain mannequin for that place.
- **Never the same pose twice:** no two figures on a podium hold the same pose. If all of a place's
  poses are taken, it gets any pose nobody has.
- **Try it:** `/minigames previewpodium` (admins) stands three figures in your skin on that
  game's pedestals (`party` = Party Games), and says which poses they took.
- The model is `plugins/BetterModel/players/phuwmc_podium.bbmodel`, written by PHUWMC when the server
  starts (the old `phuwmc_npc.bbmodel` is removed). If BetterModel hasn't loaded it yet, PHUWMC asks it
  to reload once. BetterModel needs `module.player-animation: true` (its default).
- The model is made by `tools/podium-poses/make-model.js` from the mockup's poses (`poses.js`) and
  BetterModel's player rig (`steve.bbmodel`, MIT).

## 58. Cosmetics (`cosmetics.yml`, `/cosmetics`)

Win effects and Pillars of Fortune cages, as in the approved mockup. Open with `/cosmetics`, the
Cosmetics button on your own profile, or on each game's page. Each one is bought once with coins and
kept for good (a `reward_flags` row, like Turf Wars kits); the one a player picks is saved.

- **Win effects** play where the winner stands when a game ends, before the podium (in team games,
  for every winner): Fireworks (free), Lightning 500, Firework show 800, Totem burst 1000, Rainbow
  helix 1500, Dragon roar 2500. Their fireworks hurt nobody and the lightning is only for show.
  They play again a moment after the players arrive in the game's results area, where the winners
  now stand (`minigames.yml` → `results.win-effects`, on by default).
- **Cages** for Pillars of Fortune: Glass (free), Tinted 250, Ice 400, Honey 600, Slime 600,
  Amethyst 900, Gold 1500. Any block can be added. Without the module, `pillars.yml`'s cage is used.
- Names, icons, prices and descriptions are in `cosmetics.yml`; the first entry of each list is
  what players have until they pick something.

## 59. Weather and time (`weather-time.yml`, `/setweather`, `/settime`)

The weather and the time of day only change when an admin changes them. By default every world is
clear at noon. `/setweather <clear|rain|thunder|cycle>` and `/settime <day|noon|sunset|night|midnight|sunrise|0-23999|cycle>`
set them on every world and save the choice; `cycle` gives Minecraft's own weather or day and night
back. Permission: `phuwmc.weathertime.admin` (op). Module switch: `modules.weathertime`.

Also: **kill effects** (cosmetics: none, blood, hearts, flames, souls, confetti, lightning, explosion,
ender) play where the player you knocked out was, in every minigame; the equipped cosmetic shines
in the menu. **`/join` joins a game, not a map**: players are put in the best arena (admins and the
console can still name one), and the game pages no longer have "Choose an arena".

## 60. Faster projectiles (`arrows.yml`)

Like the ASAP plugin: in minigames, every bow shot flies 1.4 times as fast, and each Power level
adds 0.2 more (Power I 1.68x, Power III 2.24x, Power V up to the 2.5x cap), so arrows reach further,
drop less and are easier to aim. Snowballs, eggs, thrown tridents and wind charges fly 1.3 times as
fast. `keep-damage: true` keeps the damage what it would be at normal speed (Minecraft would
otherwise make faster arrows hit harder); `damage-per-power-level` adds extra damage on purpose.
`where: everywhere` uses it on the whole server; `skip-games` leaves chosen games alone;
`ender-pearls` and `crossbows` are off by default. Extra arrows a game adds to a shot (Turf Wars'
Shredder) are sped up the same way. Module switch: `modules.arrows`.

**Snowball and egg hits** (`arrows.yml`, `snowball-hits`): on the whole server, a snowball or egg
that hits a player pushes them back and makes them flinch, as in old Minecraft, also where PvP is
off (the hub). `knockback` (0.4), `damage` (0 = none; real damage follows the usual PvP rules),
`in-minigames`. Players in creative or spectator mode aren't pushed.


## 61. Casino (`casino.yml`, `/casino`)

A double-or-nothing slot machine played with PHUWMC coins. `/casino` (alias `/slots`, everyone:
`phuwmc.casino`) opens a menu with the bets (100, 500 and 1,000 coins by default). A click spins the
machine: three reels of glinting gold symbols spin fast, slow down and stop left to right. Three of
the same on the middle line wins **double the bet**; anything else loses it.

- **The server decides, then the reels show it.** A click picks the result (`win-chance`, 0.45 by
  default) and settles it in one database transaction: the bet is taken and, on a win, double is
  paid. Only then do the reels move, so closing the menu, clicking, leaving or a restart during a
  spin can neither change nor undo it, and nothing is paid twice. The balance on screens catches up
  when the reels stop.
- **One spin at a time** per player, with a short wait between spins (`cooldown-seconds`). A bet the
  player can't afford is refused before anything is taken.
- **After a spin:** Play again (the same bet), Back to the casino, Close.
- **Wins are announced** to the whole server with the total won (`messages.yml` `casino.announce`;
  `announce.from` sets a minimum). Losses never are.
- **Settings:** the bets (amount, icon, item, name), the reel symbols, the timings
  (`first-reel-seconds`, `next-reel-seconds`, `fastest-step-ticks`, `slowest-step-ticks`), sounds.
- **Icons:** six gold PHUWMC Icons drawn for it: `coin_stack`, `coin_stacks`, `coin_pile`,
  `coin_bag`, `gold_bar` and `jackpot` (with `coin_gold`). Players without PHUWMC's interface art see
  the Minecraft items set in `casino.yml`.
- Every bet and result is in the coin log (kind `casino`).
- **One gamble every 5 minutes** (`cooldown-seconds: 300`). `%casino_cooldown%` shows each player
  their own wait ("4m 12s", or `cooldown-ready` when they can play); in an Animator hologram, tick
  "Each player sees their own copy". `%casino_cooldown_seconds%` gives the seconds.
- **Effects:** opening the casino plays the loom's pattern sound. A win lifts the player for 3
  seconds, glowing through the rainbow, with celebration shooting into the sky for everyone
  around (`effects.win`). A loss plays a sad sound everyone nearby hears (`effects.lose-sound`).
- To open it by walking into an area, give a WorldGuard region (with WorldGuard ExtraFlags Plus)
  `command-on-entry: [/casino]`.

### The claw (`/claw`, `casino.yml` → `claw`)

Stars (one for each Party Games win) buy a grab at the claw: a random cosmetic the player doesn't
have yet. Only players with a star can open it.
- A click on **Grab** picks the prize on the server from the cosmetics the player doesn't own, and
  takes the star and gives the cosmetic in one database transaction. Then a belt of cosmetics rolls
  under the claw, slows down and stops on the prize. Leaving or closing the menu changes nothing.
- Wins are announced: "Steve just won Win effect: Lightning on the claw!" (`claw.announce`).
- `claw.cost` stars per grab (1), `claw.spin-seconds`, step speeds, `claw.announce`.
- Admins: `/claw give <player> <stars>` (a negative number takes stars; `phuwmc.claw.admin`).
- The player's stars also show on the sidebar (`:star_gold:` under the coins) and on their
  profile's Statistics page (where "Fish caught" was).

### Glyphs as menu icons
A menu `icon:` can name one of the resource pack's own glyphs: `icon: coin_gold` shows `:coin_gold:`
exactly as the pack draws it, `icon: star_gold` shows `:star_gold:`. PHUWMC copies each glyph's
picture into the served pack as an item (`phuwmc:glyph/<name>`). A PHUWMC Icon of that exact name
still wins (icon_home), and a name the pack doesn't have falls back to the PHUWMC Icon without
"icon_" (coin_gold = icon_coin_gold).
