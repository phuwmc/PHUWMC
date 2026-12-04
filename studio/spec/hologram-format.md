# PHUWMC hologram file format (`phuwmc-hologram` v1)

One JSON file per hologram, written by the Hologram Animator and read by the PHUWMC plugin from
`plugins/PHUWMC/holograms/<name>.json`. Both sides follow this document; animation maths is defined by
`studio/shared/holo-anim.js`, and `studio/spec/animation-cases.json` checks the plugin's Java port against it.

Units: distances in **blocks**, angles in **degrees**, times in **ticks** (20 ticks = 1 second).
Coordinates: Minecraft's (+Y up, +X east, +Z south).

```json
{
  "format": "phuwmc-hologram",
  "version": 1,
  "name": "spawn_welcome",
  "enabled": true,
  "location": { "world": "world", "x": 0.5, "y": 72.0, "z": 0.5 },
  "orientation": { "mode": "elements", "yaw": 0, "pitch": 0 },
  "settings": { "updateTicks": 2, "viewRange": 1.0 },
  "visibility": { "showWithin": 0, "permission": "", "players": [] },
  "elements": [ ... ]
}
```

| Field | Meaning |
|---|---|
| `name` | a–z, 0–9, `-`, `_` (max 32). The plugin uses the file name, this is informational. |
| `enabled` | `false` keeps the file but does not show the hologram (`/hologram unload`). |
| `location` | Where the hologram's origin is. Omitted = placed at the player who runs `/hologram load`, then saved here. |
| `orientation.mode` | `elements` = each element's own `billboard`; `static` = every element fixed, like a sign; `player` = every element turns to face players. |
| `orientation.yaw` | The direction the whole hologram faces, in Minecraft's yaw: `0` south, `90` west, `180` north, `-90` east. Turns the layout (element positions) in every mode, and fixed elements' rotation. |
| `orientation.pitch` | Tilt of the whole hologram, −90 to 90 (positive leans the top towards readers). Plugin rotation = `rotateY(−yaw)·rotateX(pitch)`, applied before each element's own rotation. |
| `settings.updateTicks` | How often (1–20) animations are sent to players. Movement between updates is smoothed by the client. |
| `settings.viewRange` | Display view range multiplier (1.0 = normal). |
| `visibility.showWithin` | Only players within this many blocks see it (0 = normal entity tracking). |
| `visibility.permission` | Only players with this permission see it ("" = everyone). |
| `visibility.players` | Only these player names see it (empty = everyone). |

## Elements

```json
{
  "id": "title", "type": "text", "name": "Title",
  "position": [0, 1.5, 0], "rotation": [0, 0, 0], "scale": [1, 1, 1],
  "billboard": "center",
  "text": { "text": "<gradient:#55e6ff:#aa55ff>PHUWMC</gradient>", "lineWidth": 200, "background": "default",
            "shadow": false, "seeThrough": false, "alignment": "center", "opacity": 255, "perPlayer": false },
  "item":  { "id": "minecraft:diamond_sword", "display": "fixed" },
  "block": { "id": "minecraft:amethyst_block" },
  "glow": "", "brightness": -1,
  "proximity": { "within": 0, "beyond": 0 },
  "animations": [ ... ],
  "click": { "actions": [ ... ], "button": "any", "cooldown": 10, "hitbox": [0, 0] }
}
```

| Field | Meaning |
|---|---|
| `type` | `text`, `item` or `block`. Only the matching `text`/`item`/`block` object is used. |
| `position` | Offset from the hologram origin. Items and text are centred on it; blocks too (the plugin compensates for block displays drawing from their corner). |
| `rotation` | `[x, y, z]` degrees, applied in Y, X, Z order (Three.js Euler order `YXZ`; JOML `rotateY().rotateX().rotateZ()`). |
| `scale` | `[x, y, z]` multipliers. |
| `billboard` | `fixed`, `vertical` (turns left/right to face players), `horizontal`, or `center` (always faces players). |
| `text.text` | MiniMessage, `&` codes, `<glyph:name>` / `:name:` textures, `%placeholders%` (and PlaceholderAPI when installed). |
| `text.background` | `default`, `none`, `#RRGGBB` (25% opacity) or `#AARRGGBB`. |
| `text.perPlayer` | `true` = every player sees their own copy, so player placeholders like `%player_name%` work. Costs one entity per viewer. |
| `item.display` | `fixed`, `ground`, `gui`, `head`, `thirdperson_righthand`, ... (Minecraft's item display transforms). |
| `block.id` | Block data, e.g. `minecraft:oak_stairs[facing=east]`. |
| `glow` | `""` = no glow, or `#RRGGBB` outline glow colour (items and blocks). |
| `brightness` | `-1` = world lighting, `0`–`15` = fixed light level. |
| `proximity.within` | Element visible only to players within this distance (0 = off). |
| `proximity.beyond` | Element visible only to players further than this (0 = off). |

## Animations (clips)

Every element has any number of clips; their effects combine (offsets and rotations add, scales and opacity multiply,
text effects apply in order).

```json
{ "type": "float", "start": 0, "duration": 40, "speed": 1, "loop": "loop", "gap": 0,
  "easing": "sine", "trigger": "always", "radius": 6, "enabled": true, ... type fields ... }
```

| Field | Meaning |
|---|---|
| `start` | Delay before the clip starts (ticks). |
| `duration` | Length of one cycle (ticks, ≥ 1). Divided by `speed`. |
| `loop` | `loop`, `pingpong` (forwards then backwards) or `once` (plays then holds the end). |
| `gap` | Pause after each cycle (ticks), holding the end state. |
| `easing` | `linear`, `sine`, `ease-in`, `ease-out`, `ease-in-out`, `back`, `bounce`, `elastic`. |
| `trigger` | `always`; `approach` = starts when a player comes within `radius`; `click` = starts when the element is clicked. Until triggered the clip holds its start state. Triggered clips restart on each new trigger. |

Clip progress `p` (0–1): `d = duration / speed`; `local = tick − start − triggerTick`;
`once`: `p = clamp(local / d)`; otherwise cycle length `d + gap`, `p = min(1, (local mod cycle) / d)`,
and `pingpong` reverses every second cycle. `e = easing(p)`.

| Type | Fields | Effect |
|---|---|---|
| `float` | `axis` (x/y/z), `amplitude` | offset += amplitude · sin(2π·e) |
| `spin` | `axis`, `degrees` | rotation += degrees · e |
| `bounce` | `height` | offset.y += height · 4e(1−e) |
| `pulse` | `from`, `to` | scale ×= from + (to−from)·(½ − ½cos 2πe) |
| `grow` | `from`, `to` | scale ×= from + (to−from)·e |
| `fade` | `from`, `to` (0–255) | opacity ×= lerp/255 (text only; items and blocks can't fade) |
| `move` | `points` `[[x,y,z],...]` | offset += point along the path |
| `keyframes` | `keys` `[{t, position?, rotation?, scale?, opacity?}]` | each property interpolates between the keys that set it |
| `typewriter` | – | shows the first ⌊e·n⌋ visible characters (tags kept) |
| `rainbow` | – | wraps the text in a moving rainbow gradient |
| `colorcycle` | `colors` | wraps the text in a colour cycling through the list |

## Click actions

```json
{ "type": "player_command", "value": "spawn" }
```

| Type | Value |
|---|---|
| `player_command` | Command run by the player (no slash). `%player_name%` is replaced. |
| `console_command` | Command run by the console. `%player_name%` is replaced. |
| `message` | MiniMessage sent to the player. |
| `sound` | Sound key, e.g. `minecraft:entity.experience_orb.pickup`. |
| `play` | Restarts this element's `click`-triggered clips (they also restart on any click). |

`click.button`: `left`, `right` or `any`. `click.cooldown`: ticks per player between clicks.
`click.hitbox`: `[width, height]` of the click area in blocks (`[0, 0]` = sized from the element).
