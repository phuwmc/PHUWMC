# PHUWMC Core

One plugin for the PHUWMC server that handles **ranks and permissions, chat formatting, the tab list, the server list MOTD, holograms and spawn**. It replaces separate tab, rank, hologram, MOTD and spawn plugins, and it needs no other plugins (no LuckPerms, Vault or PlaceholderAPI).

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
4. [Ranks and permissions](#4-ranks-and-permissions-ranksyml)
5. [Chat](#5-chat-chatyml)
6. [Tab list](#6-tab-list-tabyml)
7. [MOTD](#7-motd-motdyml)
8. [Holograms](#8-holograms)
9. [Spawn](#9-spawn-spawnyml)
10. [Placeholders and animations](#10-placeholders-and-animations)
11. [Commands](#11-commands)
12. [Permissions](#12-permissions)
13. [Reloading](#13-reloading)
14. [Moving from SimpleChat](#14-moving-from-simplechat)
15. [Building from source](#15-building-from-source)
16. [Verification status and test checklist](#16-verification-status-and-test-checklist)
17. [Known limitations](#17-known-limitations)

---

## 1. Installing

1. Stop the server.
2. Put `PHUWMC-Core-1.0.0.jar` in `plugins/`.
3. **Remove plugins that do the same job**, because two plugins can't both control chat, the tab list or `/spawn`. That includes SimpleChat (its ranks are imported automatically, see [section 14](#14-moving-from-simplechat)), and tab, MOTD, hologram or hub plugins such as TAB, FancyHolograms, DecentHolograms and DeluxeHub.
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

## 10. Placeholders and animations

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
| `%rank_color%` | Opening colour tag for the rank's name colour | yes |
| `%online_players%` | Players online | no |
| `%max_players%` | Server slots | no |
| `%server_name%` | `server-name` from config.yml | no |
| `%tps%` | Server TPS | no |
| `%animation:<name>%` | Current frame of an animation | no |

Placeholders that need a player do nothing in the MOTD and holograms, because those are the same for everyone.

**Animations** are defined in `config.yml` and can be used anywhere above:
```yaml
animations:
  title:
    interval-ticks: 4          # 20 ticks = 1 second per frame
    frames:
      - "<gradient:#55FFFF:#AA55FF:-1.0>PHUWMC</gradient>"
      - "<gradient:#55FFFF:#AA55FF:0>PHUWMC</gradient>"
```

## 11. Commands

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

- **Console:** every command except the ones that need a position (`/setspawn`, `/hologram create`, `movehere`, `teleport`) works from the console without the slash.
- **Tab completion:** every command tab-completes, and players only see the options they're allowed to use.
- **Name clashes:** if another plugin uses the same command name, use the `phuwmc:` prefix, for example `/phuwmc:spawn`.

## 12. Permissions

| Node | Default | Meaning |
|---|---|---|
| `phuwmc.admin` | op | All management nodes below |
| `phuwmc.reload`, `phuwmc.info` | op | `/phuwmc reload`, `/phuwmc info` |
| `phuwmc.rank.list`, `phuwmc.rank.view` | everyone | List ranks, view a player's rank |
| `phuwmc.rank.set` | op | Set and remove ranks (players are also limited by `can-manage`) |
| `phuwmc.rank.reload` | op | `/rank reload` |
| `phuwmc.chat` | everyone | Send public chat |
| `phuwmc.tab.admin`, `phuwmc.motd.admin`, `phuwmc.hologram.admin` | op | Tab, MOTD and hologram commands |
| `phuwmc.spawn` | everyone | `/spawn` |
| `phuwmc.spawn.others`, `phuwmc.spawn.set`, `phuwmc.spawn.reload` | op | Send others to spawn, set spawns, reload |
| `phuwmc.spawn.bypass` | op | Build and interact inside spawn protection |
| `phuwmc.rules`, `phuwmc.serverinfo`, `phuwmc.hideplayers` | everyone | `/rules`, `/serverinfo`, `/hideplayers` |
| `phuwmc.hideplayers.exempt` | nobody | Stay visible to players using `/hideplayers` |
| `phuwmc.group.<rank>` | automatic | Held by every player of that rank, for other plugins to check |

Ranks hand out permissions through `ranks.yml`. To take an "everyone" permission away from a rank, add it with a `-`, for example `- -phuwmc.hideplayers`.

## 13. Reloading

| Command | Reloads |
|---|---|
| `/phuwmc reload` | config.yml, messages.yml and every module, starting or stopping modules to match config.yml |
| `/phuwmc reload <module>` | One module (ranks, chat, tab, motd, holograms or spawn) |
| `/rank reload`, `/tab reload`, `/motd reload`, `/hologram reload`, `/spawn reload` | That module's file |

The data files (`data/players.yml`, `data/spawns.yml`) are managed by commands and aren't reloaded from disk. Only edit them while the server is stopped.

Don't use Bukkit's `/reload` (Paper does not support it). Restart the server instead when updating the jar.

## 14. Moving from SimpleChat

On first start, if `plugins/SimpleChat/ranks.yml` exists and `plugins/PHUWMC/data/players.yml` does not, every player's rank is copied across automatically (the file format is the same). The console says when this happens. Then:

1. Delete the SimpleChat jar, because both plugins use `/rank`.
2. SimpleChat's colours are already PHUWMC's defaults. If you changed them in SimpleChat's `config.yml`, copy them into `ranks.yml` (`tag-color` is now `prefix-color`, `show-tag` is `show-prefix`, `tag-bold` is `prefix-bold`).
3. SimpleChat's `simplechat.*` permission nodes become `phuwmc.*` (see [section 12](#12-permissions)).

## 15. Building from source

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
holograms/           holograms
spawn/               spawn, join messages, protection, /rules, /serverinfo, /hideplayers
```

Other plugins can react to rank changes by listening for `com.phuwmc.core.ranks.PlayerRankChangeEvent`.

## 16. Verification status and test checklist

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
   - **Broken YAML:** a broken `tab.yml` is reported in the console, the reload command says the old settings are still active, and fixing the file reloads cleanly.

**Not tested yet.** Anything that needs a real player connected has not been tested:
- chat formatting
- the tab list as a player sees it
- join, quit and welcome messages
- spawn teleports and protection
- hologram editing in game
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

**Spawn**
- [ ] `/setspawn`, `/spawn`, and a first join on a new account all go to spawn.
- [ ] Join, quit and welcome messages show.
- [ ] A non-op can't break blocks at spawn. PvP and fall damage are blocked there, and falling into the void returns you to spawn.
- [ ] `/hideplayers` hides and shows players.

## 17. Known limitations

- **No per-player placeholders in holograms.** Holograms are real (lightweight) entities that everyone sees the same way. Per-player text would need packet-level code tied to Minecraft internals, which breaks on updates.
- **Disabled modules keep their commands until a restart.** Paper registers commands at startup. The commands still answer, but they say the feature is off.
- **Wildcard permissions** (`*` or `plugin.*`) aren't supported in `ranks.yml`. List nodes individually, or use a plugin's own parent node (like `phuwmc.admin`).
- **Tab-list nametags above heads are not changed.** Only the tab list and chat show ranks.
- **Folia is not supported.**
