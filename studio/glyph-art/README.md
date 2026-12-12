# PHUWMC Icons: source art

The PHUWMC Icons are the detailed 16×16 glyphs in the Glyph Library's first seven
categories (Player & Social, Economy & Rewards, Progression, Server & Navigation,
Gameplay, Seasonal & Special, Interface). The plugin's menus and HUD use them.

| File | What it is |
|---|---|
| `icons.src.js` | **The original artwork.** Every icon, drawn flat on a 14×14 grid. Edit this. |
| `build.js` | Shades and outlines the art and writes everything below. |
| `sheet.png` | A picture of the whole set. |
| `../shared/glyph-icons.js` | The icons as Glyph Library presets (generated). |
| `../assets/glyphs/icons/<id>.png` | The Minecraft-ready textures, one per icon (generated). |
| `../spec/glyph-registry.json` | Every pixel glyph in the Library: id, name, category, size (generated). |
| `src/main/resources/pack-extras/icons/` | The same textures inside the plugin (generated). |

After changing `icons.src.js`, run `node studio/glyph-art/build.js` and commit the
result. CI runs `build.js --check` and fails when the generated files are out of date.

## Names

An icon's id is `icon_<name>` (a-z, 0-9, `_`, at most 32 characters). That one id is the
texture's file name, the name in the pack (`:icon_home:`, `<glyph:icon_home>`), the name
in the Studio and the name the plugin looks up. Ids are never reused or renamed: a
renamed icon would break every config that mentions it.

## Drawing an icon

```js
I("home", "Home", C.NAV, "Places", ["home", "house"], { r: "red", p: "paper", c: "cyan", d: "brown" },
  ["......rr......", ".....rrrr.....", ...14 rows of 14 characters...]);
```

- Draw **flat**: one letter per colour region, `.` for empty. No shading, no outline.
- `colours` gives each letter a ramp from the Glyph Library (`gold`, `red`, `blue`,
  `stone`, `skin`...; the list is `RAMPS` in `shared/glyph-presets.js`).
  `ramp-` is one tone darker, `ramp+` one tone lighter.
- Each letter is shaded as its own raised piece. `ramp@b` shades the letter as part of
  region `b` instead: use it for flat details and stripes (the continents on the globe,
  the bands of the egg).
- `w` (white), `k` (ink) and `x` (dark grey) are small details drawn on top: eyes,
  highlights, lines of text. They are never shaded.
- A region letter in CAPITALS forces the highlight tone on that pixel.

`build.js` then does the same thing to every icon, which is what keeps the set consistent:
light comes from the top left, every region gets a one-pixel bevel, and the shape gets a
one-pixel outline in a dark shade of the colour it surrounds. The outline is why 14×14
art becomes a 16×16 texture.

## Finished pixel art (the minigame icons)

```js
P("sumo", "Sumo", C.GAME, "Minigames", ["sumo"], { "0": "#281410", "1": "#ffe25a", ... },
  ["................................", ...32 rows of 32 characters...]);
```

`P` is for art that is already finished: the rows are the whole **32x32** texture, each
letter is one exact colour (`#rrggbb`), and `build.js` adds nothing (no shading, no
outline). The four minigame icons (`icon_pillars`, `icon_sumo`, `icon_turfwars`,
`icon_buildbattle`) are made this way: three-dimensional block scenes with a dark and a
yellow outline, which need more pixels than 16x16 gives. A game's icon is set in
`minigames.yml` (`games.<id>.icon`).

- They are shown at the same size as every other icon (8 pixels tall in text, one slot in
  a menu), with twice the detail.
- In a menu slot they are pixel-exact at GUI scale 2 and 4. In a line of text they are
  exact at GUI scale 4 only; at smaller scales Minecraft skips pixels, so the fine
  outline looks rougher there.
- At most 58 colours per icon (one letter each).

## Size in game

The textures are 16×16 but are shown **8 pixels tall** (font height 8, ascent 7), the
same as the Library's 8×8 glyphs, so they sit on a line of text. That gives twice the
detail. They are pixel-exact at GUI scale 2 and 4; at GUI scale 1 and 3 Minecraft has to
squeeze 16 texture pixels into 8 or 24 screen pixels, so some lines look uneven. Rank
Studio can change one glyph's height (16 = full size, twice as tall as text).

## Adding your own glyphs without code

The Glyph Library's **Create glyph** draws or uploads a PNG and keeps it under
"My glyphs" in the browser; **Export** there saves them as a file to keep or share.
