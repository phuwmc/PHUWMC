/* PHUWMC Creator Studio - Glyph Library presets.
   Original pixel-art glyphs (they go into the resource pack) and Unicode symbols that Minecraft's
   default font already draws (they work in chat without any pack).

   Pixel art is written as rows of palette letters:
     .  transparent        k  outline           w  white            x  dark grey (inner lines)
     1 2 3 4  main colour ramp, light to dark (P)
     5 6 7 8  second ramp (S)
     A B C D  third ramp (T)
   Each design names its ramps; colour variants swap ramps, so one drawing gives gold, silver and bronze.

   window.GLYPH_PRESETS = { categories, pixel: [...], unicode: [...], ramps, render(preset) -> PX.Buffer } */
(function () {
  "use strict";

  const RAMPS = {
    gold: ["#fff4b8", "#ffd43b", "#f0a020", "#a8600c"],
    silver: ["#ffffff", "#d9dee6", "#a3adbb", "#646e7e"],
    bronze: ["#ffd8b0", "#e59a5c", "#b5652f", "#6d3818"],
    diamond: ["#e0fffd", "#6af2ee", "#26bfc4", "#13707a"],
    red: ["#ffb4a8", "#ff5c4d", "#d42a2f", "#7e1222"],
    orange: ["#ffd9a3", "#ffa23a", "#e2661a", "#8c3509"],
    yellow: ["#fffbc8", "#ffeb57", "#e1bf1e", "#86680d"],
    green: ["#d0ffbc", "#70e06c", "#2fa64b", "#145c2c"],
    cyan: ["#d8f7ff", "#5fd4ff", "#1f95e0", "#0d4f8c"],
    blue: ["#c9dcff", "#5c93ff", "#2d55dd", "#16297e"],
    purple: ["#efd6ff", "#b87cff", "#7d3be0", "#3f1984"],
    pink: ["#ffd6ec", "#ff7fc4", "#e0458f", "#86194f"],
    brown: ["#e7b98a", "#b67a43", "#83502a", "#4d2c15"],
    stone: ["#d6d6d6", "#a4a4a4", "#747474", "#474747"],
    dark: ["#a89dab", "#6b6270", "#463f4b", "#26222a"],
    bone: ["#ffffff", "#f1ede2", "#cdc5b1", "#8d846f"],
    ice: ["#f4fcff", "#c6ecff", "#86c8ef", "#3f80bd"],
    fire: ["#fff3a0", "#ffb830", "#ff6a1a", "#c21f10"],
    brand: ["#ffe3ea", "#ff5a75", "#ed1c43", "#8a0f27"],
    leaf: ["#c8f59a", "#7fcf45", "#4a9a2a", "#25581a"],
    paper: ["#ffffff", "#f3ead2", "#d8c9a0", "#9a8659"],
    teal: ["#c8fff0", "#4fe0c0", "#1fa58c", "#0d5c50"],
    skin: ["#ffe3c9", "#f4bd94", "#d18f63", "#8c5536"],
  };
  const FIXED = { k: "#17181f", w: "#ffffff", x: "#3a3f4b" };

  const C = { RANKS: "Ranks & Status", FANT: "Fantasy & RPG", DECO: "Decorative", CURR: "Currency & Economy", MISC: "Miscellaneous" };
  const CATEGORIES = [
    { id: C.RANKS, subs: ["Crowns", "Stars", "Rank symbols", "VIP", "Achievements", "Staff"] },
    { id: C.FANT, subs: ["Weapons", "Shields & armour", "Magic", "Gems & crystals", "Runes", "Potions", "Skulls & spooky"] },
    { id: C.DECO, subs: ["Corners & borders", "Dividers", "Brackets", "Arrows", "Sparkles", "Shapes", "Fleurons"] },
    { id: C.CURR, subs: ["Coins", "Money", "Shopping", "Trading", "Treasure"] },
    { id: C.MISC, subs: ["Hearts", "Alerts", "Checks & crosses", "Social", "Utility", "Weather"] },
  ];

  const pixel = [];
  const designs = new Set();
  const cap = (s) => s.charAt(0).toUpperCase() + s.slice(1);

  /** Palette for a set of ramps {p, s, t} plus extra letters. */
  function paletteOf(r, extra) {
    const pal = Object.assign({}, FIXED);
    const put = (ramp, letters) => { const c = RAMPS[ramp]; if (c) letters.split("").forEach((l, i) => (pal[l] = c[i])); };
    put(r.p, "1234"); put(r.s, "5678"); put(r.t, "ABCD");
    return Object.assign(pal, extra || {});
  }

  /**
   * Adds a design. o: {id, name, cat, sub, tags, rows, p, s, t, pal, variants: [[suffix, label, {p,s,t}]], height, ascent}
   * Without variants the design is one glyph; with variants each variant is one glyph (id_suffix).
   */
  function D(o) {
    const rows = o.rows, h = rows.length, w = Math.max(...rows.map((r) => r.length));
    rows.forEach((r, i) => { if (r.length !== w) throw new Error(`glyph ${o.id}: row ${i} is ${r.length} wide, expected ${w}`); });
    designs.add(o.design || o.id);
    const base = { p: o.p, s: o.s, t: o.t };
    const list = o.variants || [[null, null, {}]];
    for (const [suffix, label, ramps] of list) {
      const r = Object.assign({}, base, ramps);
      const id = suffix ? o.id + "_" + suffix : o.id;
      const name = label ? (o.nameFor ? o.nameFor(label) : label + " " + o.name.toLowerCase()) : o.name;
      pixel.push({
        id, name, category: o.cat, sub: o.sub, design: o.design || o.id,
        tags: [...new Set([...(o.tags || []), ...(label ? [label.toLowerCase()] : []), ...(r.p ? [r.p] : [])])],
        kind: "pixel", w, h, rows: rows.slice(), palette: paletteOf(r, o.pal),
        height: o.height || (h > 8 ? Math.min(h, 12) : h), ascent: o.ascent != null ? o.ascent : h > 8 ? Math.min(h, 12) - 1 : Math.min(h, 7),
      });
    }
  }

  /* ---------- Transforms for rotated/mirrored variants ---------- */
  const flipX = (rows) => rows.map((r) => r.split("").reverse().join(""));
  const flipY = (rows) => rows.slice().reverse();
  const rot90 = (rows) => { const h = rows.length, w = rows[0].length, out = []; for (let x = 0; x < w; x++) { let s = ""; for (let y = h - 1; y >= 0; y--) s += rows[y][x]; out.push(s); } return out; };
  /** Re-shades a rotated drawing so light still comes from the top left. */
  function reshade(rows) {
    const h = rows.length, w = rows[0].length, on = (x, y) => y >= 0 && y < h && x >= 0 && x < w && rows[y][x] !== ".";
    return rows.map((r, y) => r.split("").map((c, x) => {
      if (!/[1-4]/.test(c)) return c;
      if (!on(x, y - 1) || !on(x - 1, y)) return on(x + 1, y) && on(x, y + 1) ? "1" : "2";
      if (!on(x, y + 1) || !on(x + 1, y)) return "3";
      return "2";
    }).join(""));
  }

  /* ---------- Overlays (symbols on discs, digits on medals) ---------- */
  function overlay(rows, sym, ox, oy, letter) {
    const out = rows.map((r) => r.split(""));
    sym.forEach((r, y) => r.split("").forEach((c, x) => { if (c !== ".") out[oy + y][ox + x] = letter || c; }));
    return out.map((r) => r.join(""));
  }
  const DISC = ["..1223..", ".122223.", "12222233", "12222233", "12222233", "12222333", ".233334.", "..3344.."];
  /** A 9x9 shaded coin (rim + face) for coins that carry a symbol. */
  function coinRows() {
    const out = [];
    for (let y = 0; y < 9; y++) {
      let r = "";
      for (let x = 0; x < 9; x++) {
        const d = Math.hypot(x - 4, y - 4);
        if (d > 4.6) { r += "."; continue; }
        if (d > 3.6) { r += x + y <= 7 ? "2" : x + y >= 10 ? "4" : "3"; continue; }
        r += x + y <= 5 ? "1" : x + y >= 11 ? "3" : "2";
      }
      out.push(r);
    }
    return out;
  }
  const COIN = ["..1223..", ".133334.", "13222243", "13222243", "13222243", "13222243", ".344444.", "..3444.."];
  const SYM = {
    dollar: ["..s..", ".ssss", "s.s..", ".sss.", "..s.s", "ssss.", "..s.."],
    euro: ["..sss", ".s...", "ssss.", ".s...", "ssss.", ".s...", "..sss"],
    pound: ["..ss.", ".s..s", ".s...", "sss..", ".s...", ".s...", "sssss"],
    yen: ["s...s", ".s.s.", "..s..", "sssss", "..s..", "sssss", "..s.."],
    p: ["ssss.", "s...s", "s...s", "ssss.", "s....", "s....", "s...."],
    star: [".ss.", "ssss", ".ss.", "s..s"],
    one: [".s.", "ss.", ".s.", ".s.", "sss"],
    two: ["ss.", "..s", ".s.", "s..", "sss"],
    three: ["ss.", "..s", ".s.", "..s", "ss."],
    info: ["s", ".", "s", "s", "s"],
    excl: ["s", "s", "s", ".", "s"],
    quest: [".ss.", "s..s", "..s.", "....", "..s."],
    plus: [".ss.", "ssss", "ssss", ".ss."],
    minus: ["ssss", "ssss"],
    check: ["....s", "...s.", "s.s..", ".s..."],
    cross: ["s..s", ".ss.", ".ss.", "s..s"],
  };

  /* ================================================================
     RANKS & STATUS
     ================================================================ */
  const METALS = [["gold", "Gold", { p: "gold" }], ["silver", "Silver", { p: "silver" }], ["bronze", "Bronze", { p: "bronze" }]];
  D({ id: "crown", name: "Crown", cat: C.RANKS, sub: "Crowns", tags: ["king", "queen", "royal", "owner", "rank"], p: "gold", s: "red", t: "blue",
    rows: ["........", "1..21..2", "21.22.23", "22222223", "262BB263", "22222223", "34444444", "........"],
    variants: [...METALS, ["diamond", "Diamond", { p: "diamond", s: "purple", t: "red" }]] });
  D({ id: "crown_king", name: "King's crown", cat: C.RANKS, sub: "Crowns", tags: ["king", "royal", "owner", "emperor"], p: "gold", s: "red", t: "blue",
    pal: { f: "#f4f1ea", F: "#2b2b33" },
    rows: ["...12...", "..1223..", "2..23..3", "22.22.33", "2B2662B3", "22222233", "fFffffFf", "........"],
    variants: [["gold", "Gold", {}], ["silver", "Silver", { p: "silver", s: "purple" }]], nameFor: (l) => l + " king's crown" });
  D({ id: "laurel", name: "Laurel wreath", cat: C.RANKS, sub: "Crowns", tags: ["winner", "champion", "victory"], p: "leaf", s: "red",
    rows: ["2......3", "12....34", ".2....3.", "12....34", ".2....3.", "122..344", "..2..3..", "...56..."],
    variants: [["green", "Green", {}], ["gold", "Gold", { p: "gold" }]] });

  D({ id: "star", name: "Star", cat: C.RANKS, sub: "Stars", tags: ["favourite", "rating", "vip", "rank"], p: "gold",
    rows: ["...12...", "..1223..", "12222233", ".222233.", "..2233..", ".23..34.", ".3....4.", "........"],
    variants: [...METALS, ["red", "Red", { p: "red" }], ["blue", "Blue", { p: "blue" }], ["green", "Green", { p: "green" }], ["purple", "Purple", { p: "purple" }], ["cyan", "Cyan", { p: "cyan" }]] });
  D({ id: "sparkle", name: "Sparkle", cat: C.RANKS, sub: "Stars", tags: ["shine", "twinkle", "new", "magic"], p: "gold",
    rows: ["...1....", "...2....", "..121...", "122w233.", "..232...", "...3....", "...4....", "........"],
    variants: [["gold", "Gold", {}], ["white", "White", { p: "ice" }], ["cyan", "Cyan", { p: "cyan" }], ["pink", "Pink", { p: "pink" }]] });
  D({ id: "shooting_star", name: "Shooting star", cat: C.RANKS, sub: "Stars", tags: ["wish", "comet", "fast"], p: "gold", t: "gold",
    rows: [".....1..", ".....2..", "...12w23", "..A..3..", ".AB..4..", "AB......", "B.......", "........"],
    variants: [["gold", "Gold", {}], ["cyan", "Cyan", { p: "cyan", t: "cyan" }]] });
  D({ id: "star_badge", name: "Star badge", cat: C.RANKS, sub: "Stars", tags: ["badge", "rank", "member"], p: "blue", s: "gold",
    rows: ["..1223..", ".122223.", "12255233", "22555533", "22255333", "22533533", ".233334.", "..3444.."],
    variants: [["blue", "Blue", {}], ["red", "Red", { p: "red" }], ["purple", "Purple", { p: "purple" }]] });

  D({ id: "chevron_rank1", name: "Rank stripe I", cat: C.RANKS, sub: "Rank symbols", tags: ["military", "private", "level 1", "chevron"], p: "gold",
    rows: ["........", "........", "...12...", "..1223..", ".12..23.", "12....23", "2......3", "........"],
    variants: [["gold", "Gold", {}], ["silver", "Silver", { p: "silver" }]], nameFor: (l) => l + " rank stripe I" });
  D({ id: "chevron_rank2", name: "Rank stripes II", cat: C.RANKS, sub: "Rank symbols", tags: ["military", "corporal", "level 2", "chevron"], p: "gold",
    rows: ["...12...", "..1223..", ".12..23.", "12.12.23", "2.1223.3", ".12..23.", "12....23", "2......3"],
    variants: [["gold", "Gold", {}], ["silver", "Silver", { p: "silver" }]], nameFor: (l) => l + " rank stripes II" });
  D({ id: "level_up", name: "Level up", cat: C.RANKS, sub: "Rank symbols", tags: ["promote", "rank up", "arrow", "upgrade"], p: "green",
    rows: ["..1223..", ".12ww23.", "12wwww33", "222ww233", "222ww233", "222ww333", ".233334.", "..3444.."],
    variants: [["green", "Green", {}], ["gold", "Gold", { p: "gold" }], ["blue", "Blue", { p: "blue" }]] });
  D({ id: "rank_diamond", name: "Diamond insignia", cat: C.RANKS, sub: "Rank symbols", tags: ["rank", "elite", "premium"], p: "diamond",
    rows: ["...12...", "..1..3..", ".1.12.3.", "1.1223.3", "2.2334.4", ".2.34.4.", "..3..4..", "...34..."],
    variants: [["cyan", "Cyan", {}], ["purple", "Purple", { p: "purple" }]], nameFor: (l) => l + " diamond insignia" });
  D({ id: "skull_rank", name: "Skull insignia", cat: C.RANKS, sub: "Rank symbols", tags: ["pvp", "killer", "hardcore"], p: "bone", s: "red",
    rows: ["..1222..", ".122223.", "12k22k33", "12k22k33", ".222233.", "..2k3k..", "..2333..", "........"] });

  // Text badges (wide). Drawn from the Studio's 3x5 pixel font.
  const SMALL = { A: [2, 5, 7, 5, 5], B: [6, 5, 6, 5, 6], D: [6, 5, 5, 5, 6], E: [7, 4, 6, 4, 7], F: [7, 4, 6, 4, 4], G: [3, 4, 5, 5, 3], H: [5, 5, 7, 5, 5], I: [7, 2, 2, 2, 7], K: [5, 5, 6, 5, 5], L: [4, 4, 4, 4, 7], M: [5, 7, 7, 5, 5], N: [6, 5, 5, 5, 5], O: [2, 5, 5, 5, 2], P: [6, 5, 6, 4, 4], R: [6, 5, 6, 5, 5], S: [3, 4, 2, 1, 6], T: [7, 2, 2, 2, 2], U: [5, 5, 5, 5, 7], V: [5, 5, 5, 5, 2], W: [5, 5, 7, 7, 5], C: [3, 4, 4, 4, 3], "+": [0, 2, 7, 2, 0], "!": [2, 2, 2, 0, 2], "%": [5, 1, 2, 4, 5] };
  function badgeRows(text) {
    const glyphs = text.split("").map((ch) => SMALL[ch] || SMALL.O);
    const tw = glyphs.length * 4 - 1, w = tw + 6, h = 9, rows = [];
    for (let y = 0; y < h; y++) {
      let r = "";
      for (let x = 0; x < w; x++) {
        const corner = (x === 0 || x === w - 1) && (y === 0 || y === h - 1);
        if (corner) { r += "."; continue; }
        const edge = x === 0 || y === 0 || x === w - 1 || y === h - 1;
        if (edge) { r += "4"; continue; }
        r += y === 1 ? "1" : y >= h - 3 ? "3" : "2";
      }
      rows.push(r.split(""));
    }
    glyphs.forEach((g, i) => g.forEach((bits, y) => { for (let c = 0; c < 3; c++) if (bits & (4 >> c)) rows[2 + y][3 + i * 4 + c] = "w"; }));
    return rows.map((r) => r.join(""));
  }
  const BADGE = (id, text, sub, tags, p, extraVariants) => D({ id: "badge_" + id, design: "badge_" + id, name: text + " badge", cat: sub === "Shopping" ? C.CURR : C.RANKS, sub, tags: ["badge", "text", text.toLowerCase(), ...tags], p, s: p, rows: badgeRows(text), height: 9, ascent: 8, variants: extraVariants });
  BADGE("vip", "VIP", "VIP", ["donor", "supporter"], "gold");
  BADGE("vip_plus", "VIP+", "VIP", ["donor", "supporter"], "green");
  BADGE("mvp", "MVP", "VIP", ["donor", "most valuable"], "cyan");
  BADGE("mvp_plus", "MVP+", "VIP", ["donor"], "blue");
  BADGE("pro", "PRO", "VIP", ["premium"], "purple");
  BADGE("hero", "HERO", "VIP", ["premium"], "red");
  BADGE("elite", "ELITE", "VIP", ["premium"], "dark");
  BADGE("legend", "LEGEND", "VIP", ["premium"], "orange");
  BADGE("owner", "OWNER", "Staff", ["staff", "founder"], "red");
  BADGE("admin", "ADMIN", "Staff", ["staff"], "orange");
  BADGE("mod", "MOD", "Staff", ["staff", "moderator"], "green");
  BADGE("helper", "HELPER", "Staff", ["staff", "support"], "cyan");
  BADGE("dev", "DEV", "Staff", ["staff", "developer"], "purple");
  BADGE("builder", "BUILDER", "Staff", ["staff", "build team"], "brown");
  BADGE("new", "NEW", "Achievements", ["fresh", "label"], "green");
  BADGE("hot", "HOT", "Achievements", ["trending", "label"], "fire");
  BADGE("live", "LIVE", "Achievements", ["stream", "label"], "red");
  BADGE("afk", "AFK", "Achievements", ["away", "label"], "stone");
  BADGE("beta", "BETA", "Achievements", ["test", "label"], "blue");
  BADGE("sale", "SALE", "Shopping", ["discount", "shop"], "red");
  BADGE("free", "FREE", "Shopping", ["gift", "shop"], "teal");
  BADGE("shop", "SHOP", "Shopping", ["store", "buy"], "gold");

  D({ id: "medal", name: "Medal", cat: C.RANKS, sub: "Achievements", tags: ["award", "winner", "prize"], p: "gold", s: "red",
    rows: ["5......8", "56....78", ".56..78.", "..1223..", ".122223.", ".122233.", ".223334.", "..3344.."], variants: METALS });
  D({ id: "trophy", name: "Trophy", cat: C.RANKS, sub: "Achievements", tags: ["cup", "winner", "champion", "event"], p: "gold",
    rows: [".122233.", "21222334", "2.2223.4", ".222233.", "..2233..", "...23...", "..2334..", ".344444."], variants: METALS });
  D({ id: "rosette", name: "Award rosette", cat: C.RANKS, sub: "Achievements", tags: ["ribbon", "prize", "first"], p: "blue", t: "gold",
    rows: ["..1223..", ".12AB23.", ".1ABBC3.", ".12CD33.", "..2334..", "..2..3..", ".23..34.", ".3....4."],
    variants: [["blue", "Blue", {}], ["red", "Red", { p: "red" }], ["green", "Green", { p: "green" }], ["purple", "Purple", { p: "purple" }]], nameFor: (l) => l + " award rosette" });
  [["first", "First place", SYM.one, "gold"], ["second", "Second place", SYM.two, "silver"], ["third", "Third place", SYM.three, "bronze"]].forEach(([id, name, sym, p]) =>
    D({ id: "place_" + id, name, cat: C.RANKS, sub: "Achievements", tags: ["podium", "rank", "number", "leaderboard"], p, pal: { s: "#ffffff" }, rows: overlay(DISC, sym, 3, 1, "w").map((r, y) => (y === 6 ? r : r)) }));
  D({ id: "target", name: "Target", cat: C.RANKS, sub: "Achievements", tags: ["goal", "bullseye", "aim", "quest"], s: "red",
    rows: ["..6666..", ".6wwww7.", "6w6666w7", "6w6ww7w7", "6w6ww7w7", "6w7777w8", ".7wwww8.", "..7788.."] });
  D({ id: "finish_flag", name: "Finish flag", cat: C.RANKS, sub: "Achievements", tags: ["race", "checkered", "parkour", "complete"], s: "brown",
    pal: { x: "#30343d" },
    rows: ["6wxwxwx.", "6xwxwxw.", "6wxwxwx.", "6xwxwxw.", "6.......", "6.......", "7.......", "7......."] });
  D({ id: "verified", name: "Verified", cat: C.RANKS, sub: "Achievements", tags: ["check", "official", "trusted"], p: "blue",
    rows: overlay(DISC, SYM.check, 2, 2, "w"),
    variants: [["blue", "Blue", {}], ["gold", "Gold", { p: "gold" }], ["green", "Green", { p: "green" }]], nameFor: (l) => l + " verified badge" });
  D({ id: "xp_orb", name: "Experience orb", cat: C.RANKS, sub: "Achievements", tags: ["xp", "level", "points"], p: "leaf",
    rows: ["........", "..1223..", ".1w2223.", ".122223.", ".222233.", ".223334.", "..3344..", "........"],
    variants: [["green", "Green", {}], ["gold", "Gold", { p: "gold" }]], nameFor: (l) => l + " experience orb" });

  D({ id: "shield_check", name: "Staff shield", cat: C.RANKS, sub: "Staff", tags: ["moderator", "protect", "verified", "staff"], p: "blue",
    rows: overlay(["12222233", "12222233", "12222233", "12222233", ".122233.", ".122233.", "..2233..", "...34..."], SYM.check, 1, 1, "w"),
    variants: [["blue", "Blue", {}], ["green", "Green", { p: "green" }], ["red", "Red", { p: "red" }]], nameFor: (l) => l + " staff shield" });
  D({ id: "ban_hammer", name: "Ban hammer", cat: C.RANKS, sub: "Staff", tags: ["moderator", "punish", "ban", "gavel"], p: "silver", s: "brown",
    rows: [".122223.", "11222233", ".233334.", "...56...", "...56...", "...56...", "...67...", "...78..."],
    variants: [["iron", "Iron", {}], ["gold", "Gold", { p: "gold" }]], nameFor: (l) => l + " ban hammer" });
  D({ id: "wrench", name: "Wrench", cat: C.RANKS, sub: "Staff", tags: ["admin", "settings", "fix", "tool", "developer"], p: "silver",
    rows: [".....2..", "....22.3", "....2233", "...2233.", "..223...", ".223....", "223.....", "23......"] });
  D({ id: "eye", name: "Watching eye", cat: C.RANKS, sub: "Staff", tags: ["spectate", "vanish", "moderator", "see"], p: "stone", s: "cyan",
    rows: ["........", "..3333..", ".3w56w3.", "3w5kk6w3", "3w6kk7w3", ".3w67w3.", "..3333..", "........"] });
  D({ id: "sheriff_star", name: "Sheriff star", cat: C.RANKS, sub: "Staff", tags: ["police", "law", "moderator", "badge"], p: "gold",
    rows: ["...12...", "1..22..3", ".122223.", "122ww233", "122ww233", ".223334.", "2..33..4", "...34..."] });
  D({ id: "clipboard", name: "Report clipboard", cat: C.RANKS, sub: "Staff", tags: ["report", "notes", "list", "task"], p: "brown", s: "silver",
    rows: ["..5667..", "2ww67ww3", "2wxxxxw3", "2wwwwww3", "2wxxxww3", "2wwwwww3", "2wxxxxw3", "33444444"] });
  D({ id: "code", name: "Code", cat: C.RANKS, sub: "Staff", tags: ["developer", "dev", "html", "brackets"], p: "cyan",
    rows: ["....2...", "..1.23..", ".1..2.3.", "1..2...3", ".1.2..3.", "..12.3..", "...2....", "........"] });
  D({ id: "bug", name: "Bug", cat: C.RANKS, sub: "Staff", tags: ["developer", "beta", "tester", "beetle"], p: "red", s: "dark",
    pal: { x: "#2b2d36" }, rows: ["...xx...", "..xxxx..", ".12x223.", "1k2x2k23", "122x2233", "1k2x2k33", ".22x333.", "..3x34.."] });
  D({ id: "headset", name: "Support headset", cat: C.RANKS, sub: "Staff", tags: ["helper", "support", "call", "audio"], p: "stone", s: "blue",
    rows: ["..1222..", ".2....3.", "2......3", "56....78", "56....78", "56....78", ".6......", "..566..."] });
  D({ id: "pickaxe", name: "Builder pickaxe", cat: C.RANKS, sub: "Staff", tags: ["builder", "mining", "tool"], p: "silver", s: "brown",
    rows: [".122233.", "12.56.34", "1..56..4", "...56...", "...56...", "...56...", "...67...", "...78..."],
    variants: [["iron", "Iron", {}], ["diamond", "Diamond", { p: "diamond" }], ["gold", "Gold", { p: "gold" }]], nameFor: (l) => l + " pickaxe" });
  D({ id: "siren", name: "Siren light", cat: C.RANKS, sub: "Staff", tags: ["alert", "police", "emergency"], p: "red",
    rows: ["w......w", ".w.12.w.", "..1w23..", "..1223..", ".122223.", ".122233.", "xxxxxxxx", "........"],
    variants: [["red", "Red", {}], ["blue", "Blue", { p: "blue" }]], nameFor: (l) => l + " siren" });

  /* ================================================================
     FANTASY & RPG
     ================================================================ */
  const SWORD = ["......12", ".....123", "....123.", "A..123..", ".A123...", ".5A3....", "5.5A....", "55..A..."];
  D({ id: "sword", name: "Sword", cat: C.FANT, sub: "Weapons", tags: ["weapon", "pvp", "fight", "blade"], p: "silver", s: "brown", t: "gold", rows: SWORD,
    variants: [["iron", "Iron", {}], ["gold", "Gold", { p: "gold", t: "silver" }], ["diamond", "Diamond", { p: "diamond" }], ["netherite", "Netherite", { p: "dark", t: "red" }]] });
  D({ id: "dagger", name: "Dagger", cat: C.FANT, sub: "Weapons", tags: ["weapon", "knife", "rogue", "assassin"], p: "silver", s: "brown", t: "gold",
    rows: ["...1....", "...12...", "...12...", "...12...", "..ABCC..", "...56...", "...67...", "...B...."],
    variants: [["iron", "Iron", {}], ["gold", "Gold", { p: "gold", t: "red" }]] });
  D({ id: "axe", name: "Battle axe", cat: C.FANT, sub: "Weapons", tags: ["weapon", "viking", "chop", "tool"], p: "silver", s: "brown",
    rows: ["..1223..", ".12235..", "12223.6.", "1223.6..", ".23.6...", "...6....", "..6.....", ".7......"],
    variants: [["iron", "Iron", {}], ["gold", "Gold", { p: "gold" }], ["diamond", "Diamond", { p: "diamond" }]] });
  D({ id: "bow", name: "Bow", cat: C.FANT, sub: "Weapons", tags: ["weapon", "archer", "ranged", "hunter"], p: "brown", s: "silver",
    rows: ["122.....", "2.w.....", "2..w....", ".2..w...", "..2..w..", "...2..w.", "....2..w", ".....23."] });
  D({ id: "arrow", name: "Arrow", cat: C.FANT, sub: "Weapons", tags: ["weapon", "archer", "projectile"], p: "silver", s: "brown", t: "red",
    rows: [".....122", "......23", ".....5.3", "....5...", "...5....", "A.5.....", ".B......", "B.C....."] });
  D({ id: "trident", name: "Trident", cat: C.FANT, sub: "Weapons", tags: ["weapon", "ocean", "spear", "poseidon"], p: "cyan",
    rows: ["1.1.2.3.", "2.2.3.3.", ".2223 3.".replace(" ", "3"), "...23...", "...23...", "...23...", "...23...", "...34..."].map((r) => r.slice(0, 8)),
    variants: [["aqua", "Aqua", {}], ["gold", "Gold", { p: "gold" }]], nameFor: (l) => l + " trident" });
  D({ id: "mace", name: "Mace", cat: C.FANT, sub: "Weapons", tags: ["weapon", "club", "knight"], p: "stone", s: "brown",
    rows: ["..1.2...", ".12223..", "1222233.", ".2233 3.".replace(" ", "3"), "..3456..", "....56..", ".....67.", "......78"].map((r) => r.slice(0, 8)) });
  D({ id: "crossed_swords", name: "Crossed swords", cat: C.FANT, sub: "Weapons", tags: ["pvp", "battle", "duel", "fight", "war"], p: "silver", s: "brown", t: "gold",
    rows: ["2......2", "12....23", ".12..23.", "..1223..", "..A23A..", ".A5..5A.", "56....56", "6......6"],
    variants: [["iron", "Iron", {}], ["gold", "Gold", { p: "gold", t: "red" }]], nameFor: (l) => l + " crossed swords" });

  D({ id: "shield", name: "Knight shield", cat: C.FANT, sub: "Shields & armour", tags: ["defence", "guard", "knight", "tank"], p: "red", s: "gold",
    rows: ["56666667", "51226227", "52666667", "61226237", ".612237.", ".612337.", "..6237..", "...67..."],
    variants: [["red", "Red", {}], ["blue", "Blue", { p: "blue" }], ["green", "Green", { p: "green" }], ["purple", "Purple", { p: "purple", s: "silver" }]], nameFor: (l) => l + " knight shield" });
  D({ id: "shield_round", name: "Round shield", cat: C.FANT, sub: "Shields & armour", tags: ["defence", "viking", "wood"], p: "brown", s: "silver",
    rows: ["..5666..", ".512237.", "5122 237".replace(" ", "2"), "612ww237", "6223w337", "6223 337".replace(" ", "3"), ".733347.", "..7778.."] });
  D({ id: "helmet", name: "Knight helmet", cat: C.FANT, sub: "Shields & armour", tags: ["armour", "knight", "tank", "guard"], p: "silver", s: "red",
    rows: ["...55...", "..1226..", ".122223.", "12222233", "1xxxxxx3", "12x22x33", "12222233", "34....44"],
    variants: [["iron", "Iron", {}], ["gold", "Gold", { p: "gold" }], ["diamond", "Diamond", { p: "diamond", s: "purple" }]] });
  D({ id: "chestplate", name: "Chestplate", cat: C.FANT, sub: "Shields & armour", tags: ["armour", "tank", "defence"], p: "silver",
    rows: ["12....23", "122..233", "12222233", ".122223.", ".122233.", ".122233.", ".223334.", ".344444."],
    variants: [["iron", "Iron", {}], ["gold", "Gold", { p: "gold" }], ["diamond", "Diamond", { p: "diamond" }]] });

  D({ id: "wand", name: "Magic wand", cat: C.FANT, sub: "Magic", tags: ["magic", "wizard", "spell", "mage"], p: "gold", s: "brown",
    rows: [".....1..", "....121.", ".....1w.", "....5.1.", "...5....", "..5.....", ".6......", "7......."],
    variants: [["gold", "Gold", {}], ["purple", "Purple", { p: "purple" }]], nameFor: (l) => l + " magic wand" });
  D({ id: "orb_staff", name: "Orb staff", cat: C.FANT, sub: "Magic", tags: ["wizard", "mage", "magic", "staff"], p: "purple", s: "brown",
    rows: ["..122...", ".1w223..", ".12233..", "..334...", "...5....", "...5....", "...6....", "...7...."],
    variants: [["purple", "Purple", {}], ["cyan", "Cyan", { p: "cyan" }], ["red", "Red", { p: "red" }]], nameFor: (l) => l + " orb staff" });
  D({ id: "spellbook", name: "Spellbook", cat: C.FANT, sub: "Magic", tags: ["book", "magic", "enchant", "lore"], p: "purple", s: "gold", t: "paper",
    rows: [".1222223", "1122222 3".replace(" ", "3").slice(0, 8), "12256223", "12566523", "12256223", "12222233", "1BBBBBB3", ".3333334"],
    variants: [["purple", "Purple", {}], ["red", "Red", { p: "red" }], ["green", "Green", { p: "green" }]], nameFor: (l) => l + " spellbook" });
  D({ id: "scroll", name: "Scroll", cat: C.FANT, sub: "Magic", tags: ["quest", "paper", "map", "lore"], p: "paper", s: "brown",
    rows: [".5666667", "56122236", ".122223.", ".1x2x23.", ".122223.", ".1xx223.", "56222337", ".6777778"] });
  D({ id: "crystal_ball", name: "Crystal ball", cat: C.FANT, sub: "Magic", tags: ["fortune", "seer", "magic", "orb"], p: "purple", s: "gold",
    rows: ["..1223..", ".1w2223.", "12w22233", "12222233", ".223334.", "..3344..", ".566667.", "56777778"],
    variants: [["purple", "Purple", {}], ["cyan", "Cyan", { p: "cyan" }]], nameFor: (l) => l + " crystal ball" });
  D({ id: "fireball", name: "Fireball", cat: C.FANT, sub: "Magic", tags: ["fire", "spell", "blaze", "attack"], p: "fire",
    rows: ["....1...", "..1.2.1.", ".1.1223.", "..12w23.", ".12ww23.", ".122233.", "..2334..", "...44..."] });
  D({ id: "magic_circle", name: "Magic circle", cat: C.FANT, sub: "Magic", tags: ["rune", "ritual", "summon", "portal"], p: "purple",
    rows: ["..2223..", ".2..3.3.", "2.2333.3", "2.3.3..3", "2.32.3.3", "2..3...3", ".3.3..3.", "..3333.."].map((r) => r),
    variants: [["purple", "Purple", {}], ["cyan", "Cyan", { p: "cyan" }]], nameFor: (l) => l + " magic circle" });
  D({ id: "lightning", name: "Lightning bolt", cat: C.FANT, sub: "Magic", tags: ["thunder", "energy", "power", "fast", "storm"], p: "yellow",
    rows: ["....122.", "...123..", "..123...", ".1222223", "....223.", "...223..", "..223...", "..34...."],
    variants: [["yellow", "Yellow", {}], ["cyan", "Cyan", { p: "cyan" }], ["purple", "Purple", { p: "purple" }]] });
  D({ id: "moon", name: "Crescent moon", cat: C.FANT, sub: "Magic", tags: ["night", "sleep", "magic", "dark"], p: "yellow",
    rows: ["..122...", ".12.....", "12......", "12......", "12......", "223...4.", ".2333 4.".replace(" ", "4"), "..3444.."] });
  D({ id: "potion_magic", name: "Enchant sparkles", cat: C.FANT, sub: "Magic", tags: ["enchant", "glint", "buff"], p: "purple",
    rows: ["1.......", "2...1...", "...121..", "..12w23.", "...232..", ".1..3...", "121.....", ".3......"] });

  const GEM_CUT = ["........", ".122223.", "1w12w223", "22222333", ".222233.", "..2233..", "...34...", "........"];
  D({ id: "gem", name: "Gem", cat: C.FANT, sub: "Gems & crystals", tags: ["jewel", "diamond", "treasure", "rich"], p: "diamond", rows: GEM_CUT,
    variants: [["diamond", "Diamond", {}], ["ruby", "Ruby", { p: "red" }], ["emerald", "Emerald", { p: "green" }], ["amethyst", "Amethyst", { p: "purple" }], ["topaz", "Topaz", { p: "orange" }], ["sapphire", "Sapphire", { p: "blue" }]],
    nameFor: (l) => l });
  D({ id: "gem_oval", name: "Cabochon", cat: C.FANT, sub: "Gems & crystals", tags: ["jewel", "stone", "treasure"], p: "red",
    rows: ["........", "..1223..", ".1w2223.", ".122223.", ".222233.", ".223334.", "..3344..", "........"],
    variants: [["red", "Red", {}], ["blue", "Blue", { p: "blue" }], ["green", "Green", { p: "green" }], ["purple", "Purple", { p: "purple" }]], nameFor: (l) => l + " cabochon" });
  D({ id: "crystal", name: "Crystal shard", cat: C.FANT, sub: "Gems & crystals", tags: ["amethyst", "magic", "mana"], p: "purple",
    rows: ["...12...", "..1w23..", "..1223..", "..1223..", "..1223..", "..1233..", "..2334..", "...34..."],
    variants: [["purple", "Purple", {}], ["cyan", "Cyan", { p: "cyan" }], ["pink", "Pink", { p: "pink" }], ["green", "Green", { p: "green" }]], nameFor: (l) => l + " crystal" });
  D({ id: "crystal_cluster", name: "Crystal cluster", cat: C.FANT, sub: "Gems & crystals", tags: ["amethyst", "geode", "cave"], p: "purple", s: "stone",
    rows: ["....1...", "...123..", ".1.123..", ".12w23.1", "1223231 2".replace(" ", "").slice(0, 8), "12232332", "56666667", ".777778."],
    variants: [["purple", "Purple", {}], ["cyan", "Cyan", { p: "cyan" }]], nameFor: (l) => l + " crystal cluster" });
  D({ id: "gem_heart", name: "Heart gem", cat: C.FANT, sub: "Gems & crystals", tags: ["love", "jewel", "valentine"], p: "red",
    rows: ["........", ".12.23..", "1w12223.", "12222233", ".222233.", "..2233..", "...34...", "........"].map((r) => r),
    variants: [["ruby", "Ruby", {}], ["pink", "Pink", { p: "pink" }]], nameFor: (l) => l + " heart gem" });
  D({ id: "gem_square", name: "Square-cut gem", cat: C.FANT, sub: "Gems & crystals", tags: ["emerald", "jewel", "treasure"], p: "green",
    rows: ["........", ".122223.", ".1w1123.", ".122223.", ".122233.", ".233334.", ".344444.", "........"],
    variants: [["emerald", "Emerald", {}], ["sapphire", "Sapphire", { p: "blue" }]], nameFor: (l) => l + " square gem" });

  // Runes: a stone tablet with a glowing Elder Futhark letter.
  const RUNES = {
    fehu: ["s.s.", "ss.s", "s.s.", "s...", "s..."], uruz: ["sss.", "s..s", "s..s", "s..s", "s..s"], thurisaz: ["s...", "ss..", "s.s.", "ss..", "s..."],
    ansuz: ["s...", "ss..", "s.s.", "ss..", "s.s."], raido: ["ss..", "s.s.", "ss..", "s.s.", "s..s"], kenaz: ["..s.", ".s..", "s...", ".s..", "..s."],
    algiz: ["s.s.s", ".sss.", "..s..", "..s..", "..s.."], sowilo: ["...s", "..s.", ".ss.", ".s..", "s..."],
  };
  const RUNE_NAMES = { fehu: "Fehu (wealth)", uruz: "Uruz (strength)", thurisaz: "Thurisaz (thorn)", ansuz: "Ansuz (wisdom)", raido: "Raido (journey)", kenaz: "Kenaz (torch)", algiz: "Algiz (protection)", sowilo: "Sowilo (sun)" };
  const TABLET = [".122223.", "12222223", "12222223", "12222223", "12222223", "12222233", "12222333", ".333344."];
  Object.keys(RUNES).forEach((k) => {
    const sym = RUNES[k], ox = sym[0].length >= 5 ? 1 : 2;
    D({ id: "rune_" + k, name: "Rune " + RUNE_NAMES[k], cat: C.FANT, sub: "Runes", tags: ["rune", "norse", "viking", "magic", k], p: "stone", s: "cyan", rows: overlay(TABLET, sym, ox, 1, "6") });
  });

  const FLASK = ["...55...", "...wx...", "..xwwx..", ".x1223x.", "x1w2223x", "x1222233", ".x2333x.", "..xxxx.."];
  const POTION_COLOURS = [["red", "Red", { p: "red" }], ["blue", "Blue", { p: "blue" }], ["green", "Green", { p: "green" }], ["purple", "Purple", { p: "purple" }], ["yellow", "Yellow", { p: "yellow" }], ["pink", "Pink", { p: "pink" }]];
  D({ id: "potion", name: "Potion", cat: C.FANT, sub: "Potions", tags: ["brew", "alchemy", "buff", "drink"], s: "brown", pal: { x: "#c9d6e3" }, rows: FLASK, variants: POTION_COLOURS });
  D({ id: "potion_tall", name: "Tall potion", cat: C.FANT, sub: "Potions", tags: ["brew", "alchemy", "elixir"], s: "brown", pal: { x: "#c9d6e3" },
    rows: ["...56...", "...xx...", "..xwwx..", "..x12x..", "..1w23..", "..1223..", "..1233..", "..xxxx.."], variants: POTION_COLOURS.slice(0, 4), nameFor: (l) => l + " tall potion" });
  D({ id: "potion_splash", name: "Splash potion", cat: C.FANT, sub: "Potions", tags: ["brew", "throw", "alchemy"], s: "brown", pal: { x: "#c9d6e3" },
    rows: ["..55....", "..wx.1..", ".xwwx..1", "x1223x..", "x1w223x.", "x12233x.", ".xxxxx.1", "..1..1.."], variants: [["red", "Red", { p: "red" }], ["green", "Green", { p: "green" }]], nameFor: (l) => l + " splash potion" });
  D({ id: "cauldron", name: "Cauldron", cat: C.FANT, sub: "Potions", tags: ["brew", "witch", "alchemy"], p: "dark", s: "leaf",
    rows: ["..5..6..", ".5.66.5.", "12666623", "12222233", "12222233", ".122233.", ".223334.", "33....44"] });

  D({ id: "skull", name: "Skull", cat: C.FANT, sub: "Skulls & spooky", tags: ["death", "kill", "pvp", "danger", "pirate"], p: "bone",
    rows: [".122223.", "12222223", "12222233", "1kk22kk3", "1kk22kk3", ".222k33.", "..2333..", "..k3k3.."],
    variants: [["bone", "Bone", {}], ["gold", "Gold", { p: "gold" }]], nameFor: (l) => (l === "Bone" ? "Skull" : l + " skull") });
  D({ id: "skull_crossbones", name: "Skull and crossbones", cat: C.FANT, sub: "Skulls & spooky", tags: ["pirate", "poison", "danger", "death"], p: "bone",
    rows: ["1.1223.3", ".122223.", ".1k22k3.", "..2kk3..", "...23...", "2.1..3.3", ".2....3.", "2......3"] });
  D({ id: "demon_skull", name: "Demon skull", cat: C.FANT, sub: "Skulls & spooky", tags: ["devil", "nether", "boss", "evil"], p: "red", s: "bone",
    rows: ["5......8", "56....78", ".612237.", "12222233", "1kw22wk3", ".222233.", "..2kk3..", "..2333.."] });
  D({ id: "ghost", name: "Ghost", cat: C.FANT, sub: "Skulls & spooky", tags: ["spooky", "halloween", "vanish", "spirit"], p: "ice",
    rows: ["..1223..", ".122223.", "12k22k33", "12k22k33", "12222233", "12222233", "12222333", "2.23.3.4"] });
  D({ id: "bone", name: "Bone", cat: C.FANT, sub: "Skulls & spooky", tags: ["dog", "skeleton", "drop"], p: "bone",
    rows: [".1......", "1121....", ".1223...", "..223...", "...223..", "...3223.", "....3433", "......4."] });
  D({ id: "tombstone", name: "Tombstone", cat: C.FANT, sub: "Skulls & spooky", tags: ["grave", "rip", "death", "halloween"], p: "stone", s: "leaf",
    rows: ["..1223..", ".122223.", ".12x223.", ".1xxx23.", ".12x223.", ".122233.", ".122233.", "56666667"] });
  D({ id: "pumpkin", name: "Jack-o'-lantern", cat: C.FANT, sub: "Skulls & spooky", tags: ["halloween", "pumpkin", "spooky"], p: "orange", s: "leaf", t: "yellow",
    rows: ["...56...", ".122223.", "1AA22AA3", "12A22A33", "12222233", "1AAAAA33", ".2A3A33.", "..3444.."] });

  /* ================================================================
     DECORATIVE
     ================================================================ */
  const CORNER = ["12222223", "2wAAAAB3", "2A......", "2A.1....", "2A......", "2A......", "2B......", "3......."];
  const corners = (id, name, rows, ramps, label) => {
    const tl = rows, tr = flipX(tl), bl = flipY(tl), br = flipY(flipX(tl));
    [["tl", "top left", tl], ["tr", "top right", tr], ["bl", "bottom left", bl], ["br", "bottom right", br]].forEach(([k, n, r]) =>
      D({ id: id + "_" + k, design: id, name: name + " " + n, cat: C.DECO, sub: "Corners & borders", tags: ["corner", "border", "frame", "menu", label], rows: r, ...ramps }));
  };
  corners("corner_gold", "Gold corner", CORNER, { p: "gold", t: "gold" }, "gold");
  corners("corner_silver", "Silver corner", CORNER, { p: "silver", t: "silver" }, "silver");
  corners("corner_round", "Rounded corner", ["..1222..", ".2......", "2.......", "2.......", "2.......", "........", "........", "........"], { p: "cyan" }, "rounded");
  D({ id: "border_h", name: "Border tile", cat: C.DECO, sub: "Corners & borders", tags: ["border", "frame", "line", "tile"], p: "gold",
    rows: ["22222222", "w1w1w1w1", "........", "........", "........", "........", "........", "........"] });
  D({ id: "border_chain", name: "Chain border", cat: C.DECO, sub: "Corners & borders", tags: ["border", "chain", "tile"], p: "silver",
    rows: ["........", "........", ".12..12.", "2..33..3", ".23..23.", "........", "........", "........"] });

  D({ id: "divider", name: "Ornate divider", cat: C.DECO, sub: "Dividers", tags: ["line", "separator", "scoreboard", "menu"], p: "gold",
    rows: ["........", "........", "...12...", "22213222", "33324333", "...34...", "........", "........"],
    variants: [["gold", "Gold", {}], ["silver", "Silver", { p: "silver" }], ["cyan", "Cyan", { p: "cyan" }]], nameFor: (l) => l + " ornate divider" });
  D({ id: "divider_left", name: "Divider end (left)", cat: C.DECO, sub: "Dividers", tags: ["line", "separator", "cap"], p: "gold",
    rows: ["........", "........", ".1......", "1222222 2".replace(" ", "").slice(0, 8), "23333333", ".3......", "........", "........"] });
  D({ id: "divider_right", name: "Divider end (right)", cat: C.DECO, sub: "Dividers", tags: ["line", "separator", "cap"], p: "gold",
    rows: flipX(["........", "........", ".1......", "12222222", "23333333", ".3......", "........", "........"]) });
  D({ id: "divider_line", name: "Divider line", cat: C.DECO, sub: "Dividers", tags: ["line", "separator", "tile"], p: "gold",
    rows: ["........", "........", "........", "22222222", "33333333", "........", "........", "........"] });
  D({ id: "divider_diamond", name: "Diamond divider", cat: C.DECO, sub: "Dividers", tags: ["line", "separator", "gem"], p: "silver", s: "cyan",
    rows: ["........", "........", "...56...", "22566722", "33677833", "...78...", "........", "........"] });
  D({ id: "divider_wave", name: "Wave divider", cat: C.DECO, sub: "Dividers", tags: ["line", "water", "separator"], p: "cyan",
    rows: ["........", "........", ".12...12", "2..2.2..", "....3...", "........", "........", "........"] });
  D({ id: "divider_dots", name: "Dotted divider", cat: C.DECO, sub: "Dividers", tags: ["line", "dots", "separator"], p: "silver",
    rows: ["........", "........", "........", ".12..12.", ".23..23.", "........", "........", "........"] });

  const BRACKET = ["..122...", ".12.....", ".2......", "12......", ".2......", ".2......", ".23.....", "..334..."];
  D({ id: "bracket_left", name: "Fancy bracket (left)", cat: C.DECO, sub: "Brackets", tags: ["bracket", "frame", "rank", "tag"], p: "gold", rows: BRACKET,
    variants: [["gold", "Gold", {}], ["silver", "Silver", { p: "silver" }]], nameFor: (l) => l + " bracket (left)" });
  D({ id: "bracket_right", name: "Fancy bracket (right)", cat: C.DECO, sub: "Brackets", tags: ["bracket", "frame", "rank", "tag"], p: "gold", rows: reshade(flipX(BRACKET)),
    variants: [["gold", "Gold", {}], ["silver", "Silver", { p: "silver" }]], nameFor: (l) => l + " bracket (right)" });
  const SQB = ["1222....", "2.......", "2.......", "2.......", "2.......", "2.......", "2.......", "3333...."];
  D({ id: "square_left", name: "Square bracket (left)", cat: C.DECO, sub: "Brackets", tags: ["bracket", "frame"], p: "cyan", rows: SQB });
  D({ id: "square_right", name: "Square bracket (right)", cat: C.DECO, sub: "Brackets", tags: ["bracket", "frame"], p: "cyan", rows: reshade(flipX(SQB)) });
  const GUIL = ["........", "...1..1.", "..12.12.", ".12.12..", ".23.23..", "..23.23.", "...3..3.", "........"];
  D({ id: "guillemet_left", name: "Double angle (left)", cat: C.DECO, sub: "Brackets", tags: ["quote", "arrow", "chevron"], p: "silver", rows: GUIL });
  D({ id: "guillemet_right", name: "Double angle (right)", cat: C.DECO, sub: "Brackets", tags: ["quote", "arrow", "chevron"], p: "silver", rows: reshade(flipX(GUIL)) });

  const ARROW = ["....1...", "....21..", "....221.", "12222222", "23333333", "....332.", "....33..", "....3..."];
  [["right", ARROW], ["down", rot90(ARROW)], ["left", rot90(rot90(ARROW))], ["up", rot90(rot90(rot90(ARROW)))]].forEach(([dir, r]) =>
    D({ id: "arrow_" + dir, design: "arrow_bold", name: "Arrow " + dir, cat: C.DECO, sub: "Arrows", tags: ["arrow", "direction", dir, "pointer"], p: "cyan", rows: reshade(r) }));
  const CHEV2 = ["........", "1...1...", "21..21..", ".21..21.", ".32..32.", "32..32..", "3...3...", "........"];
  D({ id: "chevrons_right", design: "chevrons", name: "Double chevron right", cat: C.DECO, sub: "Arrows", tags: ["arrow", "next", "fast forward"], p: "gold", rows: CHEV2 });
  D({ id: "chevrons_left", design: "chevrons", name: "Double chevron left", cat: C.DECO, sub: "Arrows", tags: ["arrow", "back", "rewind"], p: "gold", rows: reshade(flipX(CHEV2)) });
  D({ id: "arrow_return", name: "Return arrow", cat: C.DECO, sub: "Arrows", tags: ["arrow", "back", "undo", "teleport"], p: "green",
    rows: ["........", "..1.....", ".12.....", "1222222.", ".23...3.", "..3...3.", ".....33.", "..3333.."] });
  D({ id: "arrow_triangle", name: "Pointer", cat: C.DECO, sub: "Arrows", tags: ["arrow", "play", "select", "cursor"], p: "silver",
    rows: ["12......", "1222....", "122222..", "1222222 ".replace(" ", "3"), "122233..", "1233....", "34......", "........"] });

  D({ id: "twinkle", name: "Twinkle", cat: C.DECO, sub: "Sparkles", tags: ["star", "shine", "magic"], p: "gold",
    rows: ["...1....", ".1.2.1..", "..121...", "122w223.", "..232...", ".3.3.3..", "...4....", "........"],
    variants: [["gold", "Gold", {}], ["white", "White", { p: "ice" }]], nameFor: (l) => l + " twinkle" });
  D({ id: "glitter", name: "Glitter", cat: C.DECO, sub: "Sparkles", tags: ["sparkle", "shine", "new"], p: "yellow",
    rows: ["......1.", ".1...121", "121...1.", ".1......", "....1...", "...121..", "....1...", "........"] });
  D({ id: "sparkles_three", name: "Three sparkles", cat: C.DECO, sub: "Sparkles", tags: ["sparkle", "magic", "new", "clean"], p: "cyan",
    rows: ["..1.....", ".121....", "..1...1.", "......2.", ".1..1232", "121..2..", ".1...3..", "........"] });
  D({ id: "dot", name: "Dot", cat: C.DECO, sub: "Shapes", tags: ["bullet", "point", "circle"], p: "silver",
    rows: ["........", "........", "..12....", ".1223...", ".2233...", "..33....", "........", "........"].map((r) => "." + r.slice(0, 7)),
    variants: [["white", "White", {}], ["gold", "Gold", { p: "gold" }], ["red", "Red", { p: "red" }], ["green", "Green", { p: "green" }]], nameFor: (l) => l + " dot" });
  D({ id: "diamond_shape", name: "Diamond shape", cat: C.DECO, sub: "Shapes", tags: ["rhombus", "bullet", "shape"], p: "purple",
    rows: ["...1....", "..112...", ".11223..", "1122233.", ".22333..", "..233...", "...3....", "........"],
    variants: [["purple", "Purple", {}], ["gold", "Gold", { p: "gold" }], ["cyan", "Cyan", { p: "cyan" }]], nameFor: (l) => l + " diamond" });
  D({ id: "circle", name: "Circle", cat: C.DECO, sub: "Shapes", tags: ["round", "ball", "shape"], p: "blue", rows: ["........", "..1223..", ".1w2223.", ".122223.", ".222233.", ".223334.", "..3344..", "........"] });
  D({ id: "ring", name: "Ring", cat: C.DECO, sub: "Shapes", tags: ["circle", "hollow", "shape"], p: "gold", rows: ["..1223..", ".12..23.", "12....33", "2......3", "2......3", "23....34", ".33..34.", "..3344.."] });
  D({ id: "square", name: "Square", cat: C.DECO, sub: "Shapes", tags: ["block", "box", "shape"], p: "red", rows: ["........", ".111112.", ".122223.", ".122223.", ".122223.", ".122233.", ".233334.", "........"] });
  D({ id: "triangle", name: "Triangle", cat: C.DECO, sub: "Shapes", tags: ["shape", "pyramid"], p: "green", rows: ["........", "...12...", "...123..", "..1223..", "..12233.", ".122233.", ".2333344", "........"] });
  D({ id: "hexagon", name: "Hexagon", cat: C.DECO, sub: "Shapes", tags: ["shape", "honeycomb", "tile"], p: "yellow", rows: ["...11...", ".111222.", "12222223", "12222223", "12222233", "22222333", ".233333.", "...33..."] });
  D({ id: "cube", name: "Cube", cat: C.DECO, sub: "Shapes", tags: ["block", "3d", "box"], p: "cyan", s: "blue",
    rows: ["...11...", ".111111.", "11111111", "22221166", "22226666", "22226666", ".222666.", "...26..."] });

  D({ id: "fleur_de_lis", name: "Fleur-de-lis", cat: C.DECO, sub: "Fleurons", tags: ["royal", "lily", "france", "ornament"], p: "gold",
    rows: ["...12...", "...23...", "12.23.23", "2.1223.3", ".222233.", "...23...", ".122233.", "...34..."],
    variants: [["gold", "Gold", {}], ["silver", "Silver", { p: "silver" }], ["blue", "Blue", { p: "blue" }]], nameFor: (l) => l + " fleur-de-lis" });
  D({ id: "flourish_left", name: "Flourish (left)", cat: C.DECO, sub: "Fleurons", tags: ["swirl", "ornament", "scroll"], p: "gold",
    rows: ["........", "..122...", ".2..3...", ".2.1....", "..2....1", "...22222", "........", "........"] });
  D({ id: "flourish_right", name: "Flourish (right)", cat: C.DECO, sub: "Fleurons", tags: ["swirl", "ornament", "scroll"], p: "gold",
    rows: reshade(flipX(["........", "..122...", ".2..3...", ".2.1....", "..2....1", "...22222", "........", "........"])) });
  D({ id: "flower", name: "Flower", cat: C.DECO, sub: "Fleurons", tags: ["nature", "garden", "spring", "blossom"], p: "pink", s: "leaf", t: "yellow",
    rows: ["...12...", ".1212.3.", "..2AB3..", ".12BC33.", "..3333..", "...6.7..", "..56.7..", "...67..."].map((r) => r),
    variants: [["pink", "Pink", {}], ["red", "Red", { p: "red" }], ["blue", "Blue", { p: "cyan" }]], nameFor: (l) => l + " flower" });
  D({ id: "clover", name: "Four-leaf clover", cat: C.DECO, sub: "Fleurons", tags: ["luck", "nature", "irish"], p: "leaf",
    rows: [".12..23.", "1222 223".replace(" ", "2"), "12222233", ".2233 3.".replace(" ", "3"), "12222233", "12233233", ".23.3...", "....3..."].map((r) => r.slice(0, 8)) });
  D({ id: "leaf", name: "Leaf", cat: C.DECO, sub: "Fleurons", tags: ["nature", "eco", "plant"], p: "leaf",
    rows: [".....122", "...12223", "..12w233", ".1223333", ".1233334", ".2333 4.".replace(" ", "4"), "4.344...", "........"].map((r) => r.slice(0, 8)) });

  /* ================================================================
     CURRENCY & ECONOMY
     ================================================================ */
  D({ id: "coin", name: "Coin", cat: C.CURR, sub: "Coins", tags: ["money", "currency", "gold", "balance"], p: "gold",
    rows: overlay(COIN, [".ww", "w..", "w..", "..."], 2, 2, "1"), variants: METALS });
  [["dollar", "Dollar coin", SYM.dollar, ["usd", "$", "cash"]], ["euro", "Euro coin", SYM.euro, ["eur", "€"]], ["pound", "Pound coin", SYM.pound, ["gbp", "£", "sterling"]], ["yen", "Yen coin", SYM.yen, ["jpy", "¥"]]].forEach(([id, name, sym, tags]) =>
    D({ id: "coin_" + id, name, cat: C.CURR, sub: "Coins", tags: ["money", "currency", "coin", ...tags], p: "gold", rows: overlay(coinRows(), sym, 2, 1, "4"), height: 9, ascent: 8,
      variants: id === "dollar" ? [["gold", "Gold", {}], ["silver", "Silver", { p: "silver" }]] : undefined, nameFor: (l) => l + " dollar coin" }));
  D({ id: "coin_phuwmc", name: "PHUWMC coin", cat: C.CURR, sub: "Coins", tags: ["phuwmc", "p", "server coin", "token", "money"], p: "brand", pal: { s: "#ffffff" },
    rows: overlay(coinRows(), SYM.p, 2, 1, "w"), height: 9, ascent: 8, variants: [["brand", "Brand", {}], ["gold", "Gold", { p: "gold" }]], nameFor: (l) => (l === "Brand" ? "PHUWMC coin" : "PHUWMC coin (gold)") });
  D({ id: "token", name: "Star token", cat: C.CURR, sub: "Coins", tags: ["token", "credits", "vote", "reward"], p: "purple", pal: {},
    rows: overlay(COIN, SYM.star, 2, 2, "w") });
  D({ id: "coin_stack", name: "Coin stack", cat: C.CURR, sub: "Coins", tags: ["money", "savings", "bank", "balance"], p: "gold",
    rows: ["..1222..", ".233334.", "..1222..", ".233334.", ".122223.", "12333344", ".122223.", ".344444."], variants: [["gold", "Gold", {}], ["silver", "Silver", { p: "silver" }]], nameFor: (l) => l + " coin stack" });

  D({ id: "banknote", name: "Banknote", cat: C.CURR, sub: "Money", tags: ["money", "cash", "bill", "dollar"], p: "green",
    rows: ["........", "12222223", "2w2112w3", "2212 223".replace(" ", "2"), "2w2112w3", "23333334", "........", "........"],
    variants: [["green", "Green", {}], ["blue", "Blue", { p: "blue" }]], nameFor: (l) => l + " banknote" });
  D({ id: "money_bag", name: "Money bag", cat: C.CURR, sub: "Money", tags: ["money", "loot", "rich", "sack"], p: "brown", s: "gold",
    rows: ["..2..3..", "...23...", "..5667..", ".122223.", "12256233", "12565233", ".225633.", "..3444.."] });
  D({ id: "gold_bar", name: "Ingot", cat: C.CURR, sub: "Money", tags: ["bar", "bullion", "rich", "bank"], p: "gold",
    rows: ["........", "........", "..1111..", ".122223.", "12222233", "23333334", "........", "........"], variants: [["gold", "Gold", {}], ["silver", "Silver", { p: "silver" }], ["netherite", "Netherite", { p: "dark" }]], nameFor: (l) => l + " ingot" });
  D({ id: "wallet", name: "Wallet", cat: C.CURR, sub: "Money", tags: ["money", "balance", "pay"], p: "brown", s: "gold", t: "green",
    rows: ["........", "..A.B...", ".12222 3".replace(" ", "2"), "12222233", "12222566", "12222576", "12222333", ".3333344"].map((r) => r.slice(0, 8)) });
  D({ id: "credit_card", name: "Card", cat: C.CURR, sub: "Money", tags: ["pay", "bank", "card", "buy"], p: "blue", s: "gold",
    rows: ["........", "12222223", "xxxxxxxx", "22222223", "25622223", "23333334", "........", "........"],
    variants: [["blue", "Blue", {}], ["gold", "Gold", { p: "gold", s: "silver" }], ["black", "Black", { p: "dark" }]], nameFor: (l) => l + " card" });
  D({ id: "chart_up", name: "Chart up", cat: C.CURR, sub: "Trading", tags: ["profit", "stocks", "grow", "stats"], p: "green", s: "stone",
    rows: [".....222", "......22", "5....2.2", "5...2...", "5.22....", "52......", "5.......", "66666667"] });
  D({ id: "chart_down", name: "Chart down", cat: C.CURR, sub: "Trading", tags: ["loss", "stocks", "drop", "stats"], p: "red", s: "stone",
    rows: ["5.......", "52......", "5.22....", "5...2...", "5....2.2", "5.....22", "5....222", "66666667"] });

  D({ id: "cart", name: "Shopping cart", cat: C.CURR, sub: "Shopping", tags: ["shop", "buy", "store", "basket"], p: "silver", s: "dark",
    rows: ["11......", ".2222223", ".2x2x2x3", ".2222223", "..23333.", "..2.....", "..222223", "..6...6."] });
  D({ id: "shopping_bag", name: "Shopping bag", cat: C.CURR, sub: "Shopping", tags: ["shop", "buy", "store", "gift"], p: "orange", s: "brown",
    rows: ["..5..6..", ".5....6.", "12222223", "12222233", "12222233", "12222233", "12222333", "23333334"],
    variants: [["orange", "Orange", {}], ["pink", "Pink", { p: "pink" }]], nameFor: (l) => l + " shopping bag" });
  D({ id: "price_tag", name: "Price tag", cat: C.CURR, sub: "Shopping", tags: ["price", "sale", "label", "cost"], p: "yellow",
    rows: ["........", "..122223", ".1222223", "12k22223", "22222233", ".2333333", "..344444", "........"],
    variants: [["red", "Red", { p: "red" }], ["yellow", "Yellow", {}], ["green", "Green", { p: "green" }]], nameFor: (l) => l + " price tag" });
  D({ id: "receipt", name: "Receipt", cat: C.CURR, sub: "Shopping", tags: ["bill", "invoice", "purchase", "history"], p: "paper",
    rows: [".122223.", ".1xxx23.", ".122223.", ".1xx223.", ".122223.", ".1xxx23.", ".122233.", ".2.3.3.."] });
  D({ id: "shop_stall", name: "Shop stall", cat: C.CURR, sub: "Shopping", tags: ["market", "store", "shop", "trader"], p: "red", s: "brown",
    rows: ["12w2w2w3", "2w2w2w23", ".1.2.3..", ".5....6.", ".5....6.", ".567766.", ".5....6.", "........"] });
  D({ id: "discount", name: "Discount burst", cat: C.CURR, sub: "Shopping", tags: ["sale", "percent", "deal", "offer"], p: "red",
    rows: overlay(coinRows(), ["ss..s", "ss.s.", "..s..", ".s.ss", "s..ss"], 2, 2, "w"), height: 9, ascent: 8 });

  D({ id: "contract", name: "Contract", cat: C.CURR, sub: "Trading", tags: ["deal", "agreement", "trade", "sign"], p: "paper", s: "red",
    rows: ["1222223.", "1xxxx23.", "1222223.", "1xxx223.", "1222255.", "12225665", "23335667", ".....77."] });
  D({ id: "scales", name: "Scales", cat: C.CURR, sub: "Trading", tags: ["trade", "balance", "law", "fair", "justice"], p: "gold",
    rows: ["...12...", "12222223", "2..23..3", "2..23..3", "12.23.23", "22.23.33", "...23...", ".122233."] });
  D({ id: "swap", name: "Swap arrows", cat: C.CURR, sub: "Trading", tags: ["trade", "exchange", "convert", "arrows"], p: "green", s: "red",
    rows: [".....2..", "......2.", ".2222222", "..6...3.", ".6...3..", "6666666.", ".7......", "..7....."] });

  D({ id: "chest", name: "Chest", cat: C.CURR, sub: "Treasure", tags: ["loot", "crate", "storage", "reward"], p: "brown", s: "stone",
    rows: ["........", ".122223.", "12222233", "56677667", "12266233", "12222233", "23333334", "........"],
    variants: [["wood", "Wooden", {}], ["royal", "Royal", { p: "purple", s: "gold" }], ["ender", "Dark", { p: "dark", s: "teal" }]], nameFor: (l) => l + " chest" });
  D({ id: "chest_open", name: "Open treasure chest", cat: C.CURR, sub: "Treasure", tags: ["loot", "reward", "treasure", "gold"], p: "brown", s: "gold",
    rows: ["12222233", "2xxxxxx3", "25656563", "56565656", "12266233", "12222233", "23333334", "........"] });
  D({ id: "gold_pile", name: "Gold pile", cat: C.CURR, sub: "Treasure", tags: ["loot", "rich", "hoard", "coins"], p: "gold",
    rows: ["........", "........", "...12...", "..1w23..", ".122233.", ".1222333", "12222333", "23333334"] });
  D({ id: "gem_pile", name: "Gem pile", cat: C.CURR, sub: "Treasure", tags: ["loot", "jewels", "rich", "hoard"], p: "gold", s: "red", t: "diamond",
    rows: ["........", "...56...", "..567.AB", ".12.7ABC", "1222 2BC".replace(" ", "2").slice(0, 8), "1222 233".replace(" ", "2").slice(0, 8), "12222333", "23333334"] });
  D({ id: "key", name: "Key", cat: C.CURR, sub: "Treasure", tags: ["unlock", "crate key", "access", "door"], p: "gold",
    rows: [".122....", "1..2....", "2..3....", ".2333334", "....3.3.", "....4.4.", "........", "........"].map((r) => r),
    variants: [["gold", "Gold", {}], ["silver", "Silver", { p: "silver" }], ["diamond", "Diamond", { p: "diamond" }]], nameFor: (l) => l + " key" });
  D({ id: "piggy_bank", name: "Piggy bank", cat: C.CURR, sub: "Treasure", tags: ["savings", "bank", "money"], p: "pink",
    rows: ["...xx...", ".1222 2.".replace(" ", "2"), "1222k223", "12222222", "12222233", ".222333.", ".2.3..3.", "........"].map((r) => r.slice(0, 8)) });
  D({ id: "treasure_map", name: "Treasure map", cat: C.CURR, sub: "Treasure", tags: ["map", "pirate", "quest", "x marks"], p: "paper", s: "red",
    rows: ["12223223", "2x2x2223", "22222x23", "22x22223", "2222 5.5".replace(" ", "2").slice(0, 8), "2x2223.5", "22x22533", "33334433"].map((r) => r.replace(".", "2")) });

  /* ================================================================
     MISCELLANEOUS
     ================================================================ */
  const HEART = ["........", ".12..23.", "1w122223", "12222223", "22222233", ".222233.", "..2333..", "...34..."];
  D({ id: "heart", name: "Heart", cat: C.MISC, sub: "Hearts", tags: ["love", "health", "like", "favourite"], p: "red", rows: HEART,
    variants: [["red", "Red", {}], ["pink", "Pink", { p: "pink" }], ["gold", "Gold", { p: "gold" }], ["purple", "Purple", { p: "purple" }], ["blue", "Blue", { p: "cyan" }], ["green", "Green", { p: "green" }], ["white", "White", { p: "ice" }]],
    nameFor: (l) => l + " heart" });
  D({ id: "heart_half", name: "Half heart", cat: C.MISC, sub: "Hearts", tags: ["health", "damage", "hp"], p: "red", s: "dark",
    rows: ["........", ".12..67.", "1w126667", "12226667", "22226677", ".222677.", "..2677..", "...67..."] });
  D({ id: "heart_empty", name: "Empty heart", cat: C.MISC, sub: "Hearts", tags: ["health", "hp", "outline"], p: "red",
    rows: ["........", ".23..23.", "2..22..3", "2......3", "2......3", ".2....3.", "..2..3..", "...33..."] });
  D({ id: "heart_broken", name: "Broken heart", cat: C.MISC, sub: "Hearts", tags: ["sad", "breakup", "death"], p: "red",
    rows: ["........", ".12..23.", "1w12.223", "1222.223", "222.2233", ".22.233.", "..2.33..", "...34..."] });
  D({ id: "heart_sparkle", name: "Sparkling heart", cat: C.MISC, sub: "Hearts", tags: ["love", "special", "shine"], p: "pink", s: "yellow",
    rows: ["......5.", ".12..565", "1w122263", "12222223", "22222233", ".222233.", "..2333..", "...34..."] });
  D({ id: "hearts_two", name: "Two hearts", cat: C.MISC, sub: "Hearts", tags: ["love", "couple", "friends"], p: "pink", s: "red",
    rows: [".1.2....", "1222....", "2223.56.", ".23.5667", "...56667", "....667.", ".....7..", "........"] });
  D({ id: "heart_plus", name: "Health boost", cat: C.MISC, sub: "Hearts", tags: ["heal", "health", "medic", "regen"], p: "red",
    rows: ["........", ".12..23.", "1w1ww223", "12wwww23", "222ww233", ".222233.", "..2333..", "...34..."] });

  D({ id: "warning", name: "Warning", cat: C.MISC, sub: "Alerts", tags: ["caution", "alert", "danger", "attention"], p: "yellow",
    rows: ["...12...", "...12...", "..1kk3..", "..2kk3..", ".122233.", ".12kk33.", "12222334", "23333444"],
    variants: [["yellow", "Yellow", {}], ["red", "Red", { p: "red" }]], nameFor: (l) => l + " warning" });
  D({ id: "alert", name: "Alert", cat: C.MISC, sub: "Alerts", tags: ["exclamation", "important", "notice"], p: "red", rows: overlay(DISC, SYM.excl, 3, 1, "w").map((r, y) => (y >= 1 && y <= 5 ? r.slice(0, 4) + (r[3] === "w" ? "w" : r[4]) + r.slice(5) : r)) });
  D({ id: "info", name: "Info", cat: C.MISC, sub: "Alerts", tags: ["information", "help", "about"], p: "blue", rows: overlay(DISC, SYM.info, 3, 1, "w").map((r) => r.replace(/w(.)/g, (m, c, i) => "w" + (r[i + 1] === "." ? c : "w")).slice(0, 8)) });
  D({ id: "question", name: "Question", cat: C.MISC, sub: "Alerts", tags: ["help", "faq", "unknown", "ask"], p: "purple", rows: overlay(DISC, SYM.quest, 2, 1, "w") });
  D({ id: "forbidden", name: "Forbidden", cat: C.MISC, sub: "Alerts", tags: ["no", "blocked", "ban", "stop"], p: "red",
    rows: ["..1223..", ".12..23.", "12..2.33", "2..2...3", "2..2...3", "23.2..34", ".33..34.", "..3344.."].map((r) => r) });
  D({ id: "stop_sign", name: "Stop sign", cat: C.MISC, sub: "Alerts", tags: ["stop", "halt", "octagon"], p: "red",
    rows: ["..1223..", ".122223.", "12222233", "1wwwwww3", "1wwwwww3", "22222333", ".233334.", "..3444.."] });

  D({ id: "check", name: "Check mark", cat: C.MISC, sub: "Checks & crosses", tags: ["yes", "done", "ok", "tick", "accept"], p: "green",
    rows: ["........", "......12", ".....123", "12..123.", "222223..", ".2223...", "..33....", "........"] });
  D({ id: "cross", name: "Cross mark", cat: C.MISC, sub: "Checks & crosses", tags: ["no", "wrong", "close", "deny", "x"], p: "red",
    rows: ["........", ".12..12.", ".223223.", "..2223..", "..2233..", ".23..23.", ".34..34.", "........"] });
  D({ id: "check_circle", name: "Check circle", cat: C.MISC, sub: "Checks & crosses", tags: ["yes", "done", "ok", "success"], p: "green", rows: overlay(DISC, SYM.check, 2, 2, "w") });
  D({ id: "cross_circle", name: "Cross circle", cat: C.MISC, sub: "Checks & crosses", tags: ["no", "error", "fail", "deny"], p: "red", rows: overlay(DISC, SYM.cross, 2, 2, "w") });
  D({ id: "checkbox_on", name: "Checkbox (ticked)", cat: C.MISC, sub: "Checks & crosses", tags: ["toggle", "on", "enabled", "task"], p: "silver", s: "green",
    rows: ["........", "2222222.", "2.....5.", "2.5..5.3", "2..55..3", "2......3", "23333333", "........"].map((r) => r) });
  D({ id: "checkbox_off", name: "Checkbox (empty)", cat: C.MISC, sub: "Checks & crosses", tags: ["toggle", "off", "disabled", "task"], p: "silver",
    rows: ["........", "2222222.", "2.....3.", "2.....3.", "2.....3.", "2.....3.", "3333333.", "........"] });
  D({ id: "plus", name: "Plus", cat: C.MISC, sub: "Checks & crosses", tags: ["add", "more", "new", "positive"], p: "green", rows: overlay(DISC, SYM.plus, 2, 2, "w") });
  D({ id: "minus", name: "Minus", cat: C.MISC, sub: "Checks & crosses", tags: ["remove", "less", "negative"], p: "red", rows: overlay(DISC, SYM.minus, 2, 3, "w") });

  D({ id: "chat", name: "Chat bubble", cat: C.MISC, sub: "Social", tags: ["message", "talk", "comment", "discussion"], p: "silver",
    rows: ["........", ".122223.", "12222223", "12222223", "12222233", ".223333.", ".23.....", ".3......"],
    variants: [["white", "White", {}], ["blue", "Blue", { p: "blue" }], ["green", "Green", { p: "green" }]], nameFor: (l) => l + " chat bubble" });
  D({ id: "typing", name: "Typing", cat: C.MISC, sub: "Social", tags: ["message", "dots", "chat", "wait"], p: "blue", s: "silver",
    rows: ["........", ".122223.", "12222223", "1626262 3".replace(" ", "").slice(0, 8), "12222233", ".223333.", "...334..", "....4..."] });
  D({ id: "megaphone", name: "Megaphone", cat: C.MISC, sub: "Social", tags: ["announce", "broadcast", "news", "shout"], p: "red", s: "silver",
    rows: [".....12.", "...1222.", "5612222.", "56222 23".replace(" ", "2"), "5622223.", "...2333.", ".6..334.", ".7......"].map((r) => r.slice(0, 8)) });
  D({ id: "link", name: "Link", cat: C.MISC, sub: "Social", tags: ["url", "chain", "website", "connect"], p: "silver",
    rows: ["....122.", "...2..3.", "...2.3..", "..12..3.", ".2..23..", ".2.3....", ".2..3...", "..33...."] });
  D({ id: "globe", name: "Globe", cat: C.MISC, sub: "Social", tags: ["world", "website", "earth", "internet"], p: "cyan", s: "green",
    rows: ["..1223..", ".156623.", "12566223", "12256233", "12225633", "22256333", ".233364.", "..3344.."] });
  D({ id: "play", name: "Play button", cat: C.MISC, sub: "Social", tags: ["video", "media", "stream", "start"], p: "purple",
    rows: ["..1223..", ".12w223.", "122ww233", "122www33", "122ww233", "222w2333", ".233334.", "..3444.."] });
  D({ id: "music", name: "Music note", cat: C.MISC, sub: "Social", tags: ["song", "sound", "radio", "jukebox"], p: "purple",
    rows: ["...1222.", "...2..3.", "...2..3.", "...2..3.", ".122.23.", "1223223.", ".33.33..", "........"],
    variants: [["purple", "Purple", {}], ["cyan", "Cyan", { p: "cyan" }], ["gold", "Gold", { p: "gold" }]], nameFor: (l) => l + " music note" });
  D({ id: "music_single", name: "Quaver", cat: C.MISC, sub: "Social", tags: ["song", "sound", "note"], p: "pink",
    rows: ["...12...", "...2.2..", "...2..3.", "...2....", "...2....", ".122....", "1223....", ".33....."] });
  D({ id: "camera", name: "Camera", cat: C.MISC, sub: "Social", tags: ["photo", "screenshot", "media"], p: "dark", s: "cyan",
    rows: ["........", "..11....", "12222223", "12256 23".replace(" ", "6"), "12567823".replace("8", "7"), "12267823".replace("8", "7").replace("78", "77"), "23333334", "........"].map((r) => r.slice(0, 8)) });
  D({ id: "at_sign", name: "At sign", cat: C.MISC, sub: "Social", tags: ["mention", "email", "tag", "@"], p: "cyan",
    rows: ["..1222..", ".2....3.", "2..223.3", "2.2..3.3", "2.2..3.3", "2..3333.", ".2......", "..3333.."] });
  D({ id: "mail", name: "Mail", cat: C.MISC, sub: "Social", tags: ["message", "letter", "email", "inbox"], p: "paper", s: "red",
    rows: ["........", "12222223", "2w2222w3", "22w22w23", "222ww223", "22222223", "33333334", "........"] });
  D({ id: "share", name: "Share", cat: C.MISC, sub: "Social", tags: ["share", "network", "send"], p: "blue",
    rows: ["......12", "....2.23", "..2.....", "12......", "23......", "..3.....", "....3.12", "......23"] });
  D({ id: "thumbs_up", name: "Thumbs up", cat: C.MISC, sub: "Social", tags: ["like", "good", "approve", "vote"], p: "yellow", s: "blue",
    rows: ["...1....", "..12....", "..12....", "5612222.", "5622223.", "5622233.", "5622333.", "56.333.."] });
  D({ id: "users", name: "Players", cat: C.MISC, sub: "Social", tags: ["people", "friends", "party", "online", "group"], p: "cyan", s: "blue",
    rows: ["..56....", ".5667.12", ".56671223", "..77.233".slice(0, 8), ".567..23", "56667122", "56677223", "........"].map((r) => r.slice(0, 8)) });

  D({ id: "clock", name: "Clock", cat: C.MISC, sub: "Utility", tags: ["time", "cooldown", "timer", "schedule"], p: "silver",
    rows: ["..1223..", ".1wwww3.", "1wwwxww3", "1wwwxww3", "1wwwxxw3", "2wwwwww3", ".2wwww3.", "..3334.."] });
  D({ id: "gear", name: "Gear", cat: C.MISC, sub: "Utility", tags: ["settings", "config", "options", "cog"], p: "silver",
    rows: [".1.12.3.", "11222233", ".222223.", "122..233", "122..333", ".223333.", "22333344", ".3.34.4."],
    variants: [["silver", "Silver", {}], ["gold", "Gold", { p: "gold" }]], nameFor: (l) => l + " gear" });
  D({ id: "lock", name: "Lock", cat: C.MISC, sub: "Utility", tags: ["private", "secure", "locked", "protect"], p: "gold", s: "silver",
    rows: ["..5666..", ".5....7.", ".5....7.", "12222223", "1222x223", "1222x233", "12222333", "23333334"] });
  D({ id: "unlock", name: "Unlocked", cat: C.MISC, sub: "Utility", tags: ["open", "public", "unlocked"], p: "gold", s: "silver",
    rows: ["..5666..", ".5....7.", ".5......", "12222223", "1222x223", "1222x233", "12222333", "23333334"] });
  D({ id: "bell", name: "Bell", cat: C.MISC, sub: "Utility", tags: ["notification", "alarm", "ring", "alert"], p: "gold",
    rows: ["...12...", "..1223..", ".122223.", ".122223.", ".122233.", "12222333", "33333344", "...34..."] });
  D({ id: "home", name: "Home", cat: C.MISC, sub: "Utility", tags: ["house", "spawn", "base", "sethome"], p: "red", s: "paper", t: "brown",
    rows: ["...12...", "..1223..", ".122223.", "12222233", ".566667.", ".56AB67.", ".56AB67.", ".77BC88."] });
  D({ id: "compass", name: "Compass", cat: C.MISC, sub: "Utility", tags: ["navigate", "direction", "explore", "warp"], p: "gold", s: "red",
    rows: ["..1223..", ".1ww5w3.", "1www5ww3", "1ww55ww3", "1wwxxww3", "2wwxwww3", ".2wxww3.", "..3344.."] });
  D({ id: "power", name: "Power", cat: C.MISC, sub: "Utility", tags: ["on", "off", "toggle", "shutdown"], p: "green",
    rows: ["...12...", ".1.23.2.", "12.23.23", "2..23..3", "2......3", "23....34", ".33..34.", "..3344.."],
    variants: [["green", "Green", {}], ["red", "Red", { p: "red" }]], nameFor: (l) => l + " power" });
  D({ id: "search", name: "Search", cat: C.MISC, sub: "Utility", tags: ["find", "magnifier", "lookup", "inspect"], p: "silver", s: "brown",
    rows: [".1222...", "1w...3..", "2.....3.", "2.....3.", "2.....3.", ".2..33..", "..333.56", "......67"].map((r, y) => (y === 1 ? "1w...3.." : r)) });
  D({ id: "hourglass", name: "Hourglass", cat: C.MISC, sub: "Utility", tags: ["time", "wait", "cooldown", "loading"], p: "brown", s: "yellow",
    rows: ["12222233", ".5w666.", ".56667.", "..567..", "..5.7..", ".5.6.7.", ".56667.", "12222233"].map((r) => (r.length === 7 ? r + "." : r)) });
  D({ id: "calendar", name: "Calendar", cat: C.MISC, sub: "Utility", tags: ["date", "event", "schedule", "daily"], p: "red", s: "paper",
    rows: [".x....x.", "12x22x23", "23333334", "56565657", "65656567", "56565657", "67777778", "........"] });
  D({ id: "pin", name: "Map pin", cat: C.MISC, sub: "Utility", tags: ["location", "warp", "waypoint", "marker"], p: "red",
    rows: ["..1223..", ".122223.", "12wwk233", "12wkw233", ".222233.", "..2233..", "...34...", "...4...."] });
  D({ id: "flag", name: "Flag", cat: C.MISC, sub: "Utility", tags: ["claim", "team", "capture", "checkpoint"], p: "red", s: "stone",
    rows: ["51222...", "5122223.", "512223..", "5233334.", "5.......", "5.......", "6.......", "7......."],
    variants: [["red", "Red", {}], ["blue", "Blue", { p: "blue" }], ["green", "Green", { p: "green" }], ["yellow", "Yellow", { p: "yellow" }]], nameFor: (l) => l + " flag" });
  D({ id: "trash", name: "Bin", cat: C.MISC, sub: "Utility", tags: ["delete", "trash", "remove", "clear"], p: "stone",
    rows: ["..1223..", "12222233", "........", ".1x2x23.", ".1x2x23.", ".1x2x33.", ".1x3x33.", "..3444.."] });
  D({ id: "pencil", name: "Pencil", cat: C.MISC, sub: "Utility", tags: ["edit", "write", "rename", "builder"], p: "yellow", s: "pink", t: "paper",
    rows: [".....56.", "....5678", "...1278.", "..1223..", ".1223...", ".B23....", "BCD.....", "D......."] });
  D({ id: "signal_full", design: "signal", name: "Signal (good)", cat: C.MISC, sub: "Utility", tags: ["ping", "connection", "network", "latency"], p: "green",
    rows: [".......2", ".......2", ".....2.2", ".....2.2", "...2.2.2", "...2.2.2", ".2.2.2.2", ".3.3.3.3"] });
  D({ id: "signal_mid", design: "signal", name: "Signal (ok)", cat: C.MISC, sub: "Utility", tags: ["ping", "connection", "network", "latency"], p: "yellow", pal: { g: "#4a4f5c" },
    rows: [".......g", ".......g", ".....2.g", ".....2.g", "...2.2.g", "...2.2.g", ".2.2.2.g", ".3.3.3.g"] });
  D({ id: "signal_low", design: "signal", name: "Signal (bad)", cat: C.MISC, sub: "Utility", tags: ["ping", "lag", "connection", "network"], p: "red", pal: { g: "#4a4f5c" },
    rows: [".......g", ".......g", ".....g.g", ".....g.g", "...g.g.g", "...g.g.g", ".2.g.g.g", ".3.g.g.g"] });
  D({ id: "battery", name: "Battery", cat: C.MISC, sub: "Utility", tags: ["energy", "charge", "power", "level"], p: "silver", s: "green",
    rows: ["........", "1222222.", "2566xx3.", "256 6xx33".replace(" ", "6").slice(0, 8), "2677xx3.", "3333333.", "........", "........"].map((r) => r.slice(0, 8)) });
  D({ id: "lightbulb", name: "Light bulb", cat: C.MISC, sub: "Utility", tags: ["idea", "tip", "hint", "light"], p: "yellow", s: "stone",
    rows: ["..1223..", ".1w2223.", ".122223.", ".122233.", "..2333..", "..5667..", "..6677..", "...77..."] });

  D({ id: "sun", name: "Sun", cat: C.MISC, sub: "Weather", tags: ["day", "sunny", "summer", "light"], p: "yellow",
    rows: ["1..1...3", ".1.12.3.", "..1223..", "1122223 3".replace(" ", "").slice(0, 8), "..2233..", ".3.34.4.", "3..3...4", "........"] });
  D({ id: "cloud", name: "Cloud", cat: C.MISC, sub: "Weather", tags: ["weather", "sky", "cloudy"], p: "ice",
    rows: ["........", "........", "...122..", ".1122223", "12222223", "22222233", ".333333.", "........"] });
  D({ id: "rain", name: "Rain cloud", cat: C.MISC, sub: "Weather", tags: ["weather", "rain", "storm"], p: "stone", s: "cyan",
    rows: ["...122..", ".1122223", "12222223", "22222233", ".333333.", ".6..6..6", "6..6..6.", "........"] });
  D({ id: "snowflake", name: "Snowflake", cat: C.MISC, sub: "Weather", tags: ["winter", "cold", "ice", "frozen", "christmas"], p: "ice",
    rows: ["...1....", ".1.2.1..", "..121...", "122w223.", "..232...", ".3.3.3..", "...3....", "........"].map((r) => r) });
  D({ id: "fire", name: "Flame", cat: C.MISC, sub: "Weather", tags: ["fire", "hot", "streak", "burn"], p: "fire",
    rows: ["...1....", "..12....", "..122.1.", ".12232 2".replace(" ", "2"), ".122w23.", "1223w233", "1223 233".replace(" ", "w"), ".233334."].map((r) => r.slice(0, 8)),
    variants: [["orange", "Orange", {}], ["blue", "Blue", { p: "cyan" }], ["green", "Soul", { p: "teal" }]], nameFor: (l) => l + " flame" });
  D({ id: "rainbow", name: "Rainbow", cat: C.MISC, sub: "Weather", tags: ["colours", "pride", "weather"], pal: { r: "#ff5c4d", o: "#ffa23a", y: "#ffeb57", g: "#70e06c", b: "#5c93ff" },
    rows: ["........", "..rrrr..", ".roooor.", "royyyyor", "royggyor", "rogb.bgo".replace(".", "b").replace("bb", "b.").slice(0, 8), "........", "........"].map((r) => r) });
  D({ id: "tree", name: "Tree", cat: C.MISC, sub: "Weather", tags: ["nature", "forest", "plant"], p: "leaf", s: "brown",
    rows: ["...12...", "..1223..", ".122223.", "12222233", ".223333.", "..2334..", "...56...", "...67..."] });

  /* ================================================================
     UNICODE SYMBOLS (no resource pack needed)
     ================================================================ */
  const unicode = [];
  const U = (cat, sub, tags, list) => {
    for (const item of list) {
      const [ch, name, extra] = item;
      unicode.push({ char: ch, code: ch.codePointAt(0), id: "u" + ch.codePointAt(0).toString(16), name, category: cat, sub, tags: tags.concat(extra || []), kind: "unicode" });
    }
  };
  // Ranks & Status
  U(C.RANKS, "Stars", ["star"], [["★", "Black star"], ["☆", "White star"], ["✦", "Four-pointed star"], ["✧", "Four-pointed star outline"], ["✩", "Stress outlined star"], ["✪", "Circled star"], ["✫", "Open centre star"], ["✬", "Black centre star"], ["✭", "Outlined star"], ["✮", "Heavy outlined star"], ["✯", "Pinwheel star"], ["✰", "Shadowed star"], ["✶", "Six-pointed star"], ["✷", "Eight-pointed star"], ["✸", "Heavy eight-pointed star"], ["✹", "Twelve-pointed star"], ["⋆", "Star operator"], ["✡", "Six-pointed star outline"], ["⁂", "Asterism"], ["⍟", "Circled star operator"], ["✵", "Eight-pointed pinwheel star"], ["✴", "Eight-pointed black star"], ["✳", "Eight-spoked asterisk"], ["❂", "Circled open star"], ["❉", "Balloon spoked asterisk"], ["❊", "Teardrop propeller asterisk"], ["❋", "Heavy propeller asterisk"]]);
  U(C.RANKS, "Crowns", ["royal", "rank"], [["♔", "White chess king", ["crown", "king"]], ["♕", "White chess queen", ["crown", "queen"]], ["♚", "Black chess king", ["crown", "king"]], ["♛", "Black chess queen", ["crown", "queen"]], ["♖", "White chess rook"], ["♗", "White chess bishop"], ["♘", "White chess knight"], ["♙", "White chess pawn"], ["♜", "Black chess rook"], ["♝", "Black chess bishop"], ["♞", "Black chess knight"], ["♟", "Black chess pawn"], ["⚜", "Fleur-de-lis", ["lily"]]]);
  U(C.RANKS, "Rank symbols", ["rank", "level"], [["Ⅰ", "Roman numeral one"], ["Ⅱ", "Roman numeral two"], ["Ⅲ", "Roman numeral three"], ["Ⅳ", "Roman numeral four"], ["Ⅴ", "Roman numeral five"], ["Ⅵ", "Roman numeral six"], ["Ⅶ", "Roman numeral seven"], ["Ⅷ", "Roman numeral eight"], ["Ⅸ", "Roman numeral nine"], ["Ⅹ", "Roman numeral ten"], ["Ⅺ", "Roman numeral eleven"], ["Ⅻ", "Roman numeral twelve"], ["ⅰ", "Small roman one"], ["ⅱ", "Small roman two"], ["ⅲ", "Small roman three"], ["ⅳ", "Small roman four"], ["ⅴ", "Small roman five"], ["Ω", "Omega", ["greek"]], ["Σ", "Sigma", ["greek"]], ["Δ", "Delta", ["greek"]], ["Φ", "Phi", ["greek"]], ["Ψ", "Psi", ["greek"]], ["Λ", "Lambda", ["greek"]], ["Π", "Pi", ["greek"]], ["Θ", "Theta", ["greek"]], ["Ξ", "Xi", ["greek"]], ["α", "Alpha", ["greek"]], ["β", "Beta", ["greek"]], ["γ", "Gamma", ["greek"]], ["δ", "Small delta", ["greek"]], ["ε", "Epsilon", ["greek"]], ["λ", "Small lambda", ["greek"]], ["μ", "Mu", ["greek"]], ["π", "Small pi", ["greek"]], ["σ", "Small sigma", ["greek"]], ["φ", "Small phi", ["greek"]], ["ω", "Small omega", ["greek"]]]);
  U(C.RANKS, "Achievements", ["number", "level"], [["①", "Circled one"], ["②", "Circled two"], ["③", "Circled three"], ["④", "Circled four"], ["⑤", "Circled five"], ["⑥", "Circled six"], ["⑦", "Circled seven"], ["⑧", "Circled eight"], ["⑨", "Circled nine"], ["⑩", "Circled ten"], ["❶", "Black circled one"], ["❷", "Black circled two"], ["❸", "Black circled three"], ["❹", "Black circled four"], ["❺", "Black circled five"], ["⑴", "Parenthesised one"], ["⑵", "Parenthesised two"], ["⑶", "Parenthesised three"], ["⒈", "One full stop"], ["⒉", "Two full stop"], ["⒊", "Three full stop"], ["⁰", "Superscript zero"], ["¹", "Superscript one"], ["²", "Superscript two"], ["³", "Superscript three"], ["⁴", "Superscript four"], ["⁵", "Superscript five"], ["⁶", "Superscript six"], ["⁷", "Superscript seven"], ["⁸", "Superscript eight"], ["⁹", "Superscript nine"], ["⁺", "Superscript plus"], ["₀", "Subscript zero"], ["₁", "Subscript one"], ["₂", "Subscript two"], ["₃", "Subscript three"], ["ᴬ", "Modifier capital A"], ["ᴮ", "Modifier capital B"], ["ᴰ", "Modifier capital D"], ["ᴱ", "Modifier capital E"], ["ᴳ", "Modifier capital G"], ["ᴴ", "Modifier capital H"], ["ᴵ", "Modifier capital I"], ["ᴷ", "Modifier capital K"], ["ᴹ", "Modifier capital M"], ["ᴺ", "Modifier capital N"], ["ᴼ", "Modifier capital O"], ["ᴾ", "Modifier capital P"], ["ᴿ", "Modifier capital R"], ["ᵀ", "Modifier capital T"], ["ᵁ", "Modifier capital U"], ["ᵂ", "Modifier capital W"]]);
  U(C.RANKS, "Staff", ["tool"], [["⚒", "Hammer and pick", ["builder", "mining"]], ["⚔", "Crossed swords", ["pvp", "battle"]], ["⚖", "Scales", ["justice", "moderator"]], ["⚙", "Gear", ["settings", "admin"]], ["⚑", "Black flag", ["report"]], ["⚐", "White flag", ["report"]], ["⛏", "Pick", ["mining", "builder"]], ["✎", "Pencil", ["edit"]], ["✐", "Upper right pencil", ["edit"]], ["✂", "Scissors", ["cut"]], ["⌚", "Watch", ["time"]], ["⌛", "Hourglass", ["wait"]], ["⏳", "Hourglass with sand", ["wait"]], ["☤", "Caduceus", ["medic"]], ["⚕", "Staff of Aesculapius", ["medic", "heal"]], ["⚚", "Staff of Hermes"], ["☯", "Yin yang"], ["☮", "Peace symbol"], ["⚓", "Anchor", ["navy", "port"]]]);
  // Fantasy & RPG
  U(C.FANT, "Weapons", ["weapon"], [["⚔", "Crossed swords", ["pvp", "duel"]], ["⚒", "Hammer and pick (forge)", ["smith"]], ["⛏", "Pick (mining)"], ["⸸", "Inverted dagger"], ["†", "Dagger (blade)"], ["➶", "Arrow (bow)"], ["➹", "Feathered arrow"], ["⛨", "Shield cross", ["defence"]]].filter((x) => x[0] !== "⚔"));
  U(C.FANT, "Magic", ["magic"], [["☄", "Comet"], ["⚡", "Lightning", ["energy", "fast"]], ["☽", "First quarter moon", ["night"]], ["☾", "Last quarter moon", ["night"]], ["✺", "Sixteen-pointed asterisk"], ["❈", "Heavy sparkle"], ["❇", "Sparkle"], ["❆", "Heavy chevron snowflake", ["ice"]], ["❅", "Tight trifoliate snowflake", ["ice"]], ["❄", "Snowflake", ["ice", "winter"]], ["☬", "Adi Shakti"], ["⚛", "Atom", ["science"]], ["⚗", "Alembic", ["alchemy", "potion", "brew"]], ["☉", "Sun (alchemy)", ["gold"]], ["☿", "Mercury"], ["♀", "Venus", ["female"]], ["♂", "Mars", ["male"]], ["♃", "Jupiter"], ["♄", "Saturn"], ["♅", "Uranus"], ["♆", "Neptune"], ["♇", "Pluto"], ["♈", "Aries"], ["♉", "Taurus"], ["♊", "Gemini"], ["♋", "Cancer"], ["♌", "Leo"], ["♍", "Virgo"], ["♎", "Libra"], ["♏", "Scorpius"], ["♐", "Sagittarius"], ["♑", "Capricorn"], ["♒", "Aquarius"], ["♓", "Pisces"], ["☥", "Ankh", ["life"]], ["☩", "Cross of Jerusalem"], ["☨", "Cross of Lorraine"], ["✠", "Maltese cross"], ["☸", "Wheel of dharma"]]);
  U(C.FANT, "Runes", ["rune", "norse"], [["ᚠ", "Rune fehu"], ["ᚢ", "Rune uruz"], ["ᚦ", "Rune thurisaz"], ["ᚨ", "Rune ansuz"], ["ᚱ", "Rune raido"], ["ᚲ", "Rune kaunan"], ["ᚷ", "Rune gebo"], ["ᚹ", "Rune wunjo"], ["ᚺ", "Rune hagalaz"], ["ᚾ", "Rune naudiz"], ["ᛁ", "Rune isaz"], ["ᛃ", "Rune jera"], ["ᛇ", "Rune eihwaz"], ["ᛈ", "Rune perth"], ["ᛉ", "Rune algiz"], ["ᛊ", "Rune sowilo"], ["ᛏ", "Rune tiwaz"], ["ᛒ", "Rune berkanan"], ["ᛖ", "Rune ehwaz"], ["ᛗ", "Rune mannaz"], ["ᛚ", "Rune laguz"], ["ᛜ", "Rune ingwaz"], ["ᛞ", "Rune dagaz"], ["ᛟ", "Rune othalan"]]);
  U(C.FANT, "Skulls & spooky", ["spooky"], [["☠", "Skull and crossbones", ["death", "danger"]], ["☢", "Radioactive", ["danger"]], ["☣", "Biohazard", ["danger", "toxic"]], ["⚰", "Coffin", ["death"]], ["⚱", "Funeral urn"], ["☗", "Black shogi piece"], ["☖", "White shogi piece"]]);
  // Decorative
  U(C.DECO, "Corners & borders", ["box", "border", "frame"], [["═", "Double horizontal"], ["║", "Double vertical"], ["╔", "Double down and right"], ["╗", "Double down and left"], ["╚", "Double up and right"], ["╝", "Double up and left"], ["╠", "Double vertical and right"], ["╣", "Double vertical and left"], ["╦", "Double down and horizontal"], ["╩", "Double up and horizontal"], ["╬", "Double cross"], ["─", "Light horizontal"], ["━", "Heavy horizontal"], ["│", "Light vertical"], ["┃", "Heavy vertical"], ["┌", "Light down and right"], ["┐", "Light down and left"], ["└", "Light up and right"], ["┘", "Light up and left"], ["├", "Light vertical and right"], ["┤", "Light vertical and left"], ["┬", "Light down and horizontal"], ["┴", "Light up and horizontal"], ["┼", "Light cross"], ["┏", "Heavy down and right"], ["┓", "Heavy down and left"], ["┗", "Heavy up and right"], ["┛", "Heavy up and left"], ["╭", "Arc down and right"], ["╮", "Arc down and left"], ["╯", "Arc up and left"], ["╰", "Arc up and right"], ["╱", "Diagonal rising"], ["╲", "Diagonal falling"], ["╳", "Diagonal cross"], ["▀", "Upper half block"], ["▄", "Lower half block"], ["█", "Full block"], ["▌", "Left half block"], ["▐", "Right half block"], ["░", "Light shade"], ["▒", "Medium shade"], ["▓", "Dark shade"]]);
  U(C.DECO, "Dividers", ["line", "separator"], [["┄", "Light triple dash"], ["┅", "Heavy triple dash"], ["┈", "Light quadruple dash"], ["┉", "Heavy quadruple dash"], ["╌", "Light double dash"], ["╍", "Heavy double dash"], ["‐", "Hyphen"], ["–", "En dash"], ["—", "Em dash"], ["―", "Horizontal bar"], ["‗", "Double low line"], ["‾", "Overline"], ["⁓", "Swung dash"], ["〰", "Wavy dash"], ["≈", "Almost equal", ["wave", "math"]], ["∿", "Sine wave"], ["⌇", "Wavy line"], ["•", "Bullet"], ["·", "Middle dot"], ["∙", "Bullet operator"], ["‣", "Triangular bullet"], ["⁃", "Hyphen bullet"], ["◦", "White bullet"], ["⦁", "Z notation spot"], ["⦾", "Circled white bullet"], ["⦿", "Circled bullet"]]);
  U(C.DECO, "Brackets", ["bracket", "quote"], [["«", "Left double angle quote"], ["»", "Right double angle quote"], ["‹", "Left single angle quote"], ["›", "Right single angle quote"], ["⟦", "Left white square bracket"], ["⟧", "Right white square bracket"], ["⟨", "Left angle bracket"], ["⟩", "Right angle bracket"], ["⟪", "Left double angle bracket"], ["⟫", "Right double angle bracket"], ["【", "Left black lenticular bracket"], ["】", "Right black lenticular bracket"], ["〔", "Left tortoise shell bracket"], ["〕", "Right tortoise shell bracket"], ["「", "Left corner bracket"], ["」", "Right corner bracket"], ["『", "Left white corner bracket"], ["』", "Right white corner bracket"], ["〖", "Left white lenticular bracket"], ["〗", "Right white lenticular bracket"], ["❨", "Medium left parenthesis"], ["❩", "Medium right parenthesis"], ["❪", "Flattened left parenthesis"], ["❫", "Flattened right parenthesis"], ["❬", "Medium left angle"], ["❭", "Medium right angle"], ["❮", "Heavy left angle quote"], ["❯", "Heavy right angle quote"], ["❰", "Heavy left angle bracket"], ["❱", "Heavy right angle bracket"], ["❲", "Light left tortoise bracket"], ["❳", "Light right tortoise bracket"], ["❴", "Medium left curly bracket"], ["❵", "Medium right curly bracket"], ["“", "Left double quote"], ["”", "Right double quote"], ["‘", "Left single quote"], ["’", "Right single quote"], ["„", "Low double quote"]]);
  U(C.DECO, "Arrows", ["arrow"], [["←", "Left arrow"], ["↑", "Up arrow"], ["→", "Right arrow"], ["↓", "Down arrow"], ["↔", "Left right arrow"], ["↕", "Up down arrow"], ["↖", "North west arrow"], ["↗", "North east arrow"], ["↘", "South east arrow"], ["↙", "South west arrow"], ["↩", "Left arrow with hook", ["return"]], ["↪", "Right arrow with hook"], ["↺", "Anticlockwise arrow", ["refresh"]], ["↻", "Clockwise arrow", ["refresh", "reload"]], ["⇐", "Left double arrow"], ["⇑", "Up double arrow"], ["⇒", "Right double arrow"], ["⇓", "Down double arrow"], ["⇔", "Left right double arrow"], ["⇄", "Right over left arrows", ["swap", "trade"]], ["⇅", "Up down arrows"], ["⇆", "Left over right arrows"], ["⇧", "Upwards white arrow", ["shift"]], ["⇨", "Rightwards white arrow"], ["⇦", "Leftwards white arrow"], ["⇩", "Downwards white arrow"], ["➜", "Heavy round-tipped arrow"], ["➤", "Arrowhead", ["pointer"]], ["➥", "Curving down right arrow"], ["➦", "Curving up right arrow"], ["➔", "Heavy wide-headed arrow"], ["➙", "Heavy right arrow"], ["➛", "Drafting point arrow"], ["➝", "Triangle-headed arrow"], ["➞", "Heavy triangle-headed arrow"], ["➟", "Dashed triangle arrow"], ["➠", "Heavy dashed triangle arrow"], ["➡", "Black right arrow"], ["⬅", "Black left arrow"], ["⬆", "Black up arrow"], ["⬇", "Black down arrow"], ["➢", "3D top-lit arrowhead"], ["➣", "3D bottom-lit arrowhead"], ["➧", "Squat black arrow"], ["➨", "Heavy concave arrow"], ["➩", "Right-shaded white arrow"], ["➪", "Left-shaded white arrow"], ["➫", "Back-tilted shadowed arrow"], ["➬", "Front-tilted shadowed arrow"], ["➭", "Heavy lower right shadowed arrow"], ["➮", "Heavy upper right shadowed arrow"], ["➯", "Notched lower right shadowed arrow"], ["➱", "Notched upper right shadowed arrow"], ["➲", "Circled heavy white arrow"], ["➳", "White-feathered arrow"], ["➵", "Black-feathered arrow"], ["➸", "Heavy black-feathered arrow"], ["➺", "Teardrop-barbed arrow"], ["➻", "Heavy teardrop-shanked arrow"], ["➼", "Wedge-tailed arrow"], ["➽", "Heavy wedge-tailed arrow"], ["⤴", "Arrow pointing up then right"], ["⤵", "Arrow pointing right then down"]]);
  U(C.DECO, "Sparkles", ["sparkle"], [["✢", "Four teardrop-spoked asterisk"], ["✣", "Four balloon-spoked asterisk"], ["✤", "Heavy four balloon-spoked asterisk"], ["✥", "Four club-spoked asterisk"], ["✱", "Heavy asterisk"], ["✲", "Open centre asterisk"], ["✻", "Teardrop-spoked asterisk"], ["✼", "Open centre teardrop asterisk"], ["✽", "Heavy teardrop-spoked asterisk"], ["✾", "Six petalled florette"], ["✿", "Black florette", ["flower"]], ["❀", "White florette", ["flower"]], ["❁", "Eight petalled florette", ["flower"]], ["❃", "Heavy teardrop pinwheel asterisk"], ["❄", "Snowflake (sparkle)"], ["❋", "Propeller asterisk (sparkle)"], ["※", "Reference mark"], ["⁕", "Flower punctuation mark"], ["⁎", "Low asterisk"], ["⁑", "Two asterisks"], ["∗", "Asterisk operator"]].filter((x) => !["❄", "❋"].includes(x[0])));
  U(C.DECO, "Shapes", ["shape", "geometric"], [["■", "Black square"], ["□", "White square"], ["▢", "Rounded square"], ["▣", "Square in square"], ["▤", "Square with horizontal fill"], ["▥", "Square with vertical fill"], ["▦", "Square with grid fill"], ["▧", "Square with diagonal fill"], ["▨", "Square with crosshatch"], ["▩", "Square with diagonal crosshatch"], ["▪", "Black small square"], ["▫", "White small square"], ["▬", "Black rectangle"], ["▭", "White rectangle"], ["▮", "Black vertical rectangle"], ["▯", "White vertical rectangle"], ["▰", "Black parallelogram"], ["▱", "White parallelogram"], ["▲", "Black up triangle"], ["△", "White up triangle"], ["▴", "Small up triangle"], ["▵", "Small white up triangle"], ["▶", "Black right triangle", ["play"]], ["▷", "White right triangle"], ["▸", "Small right triangle"], ["▹", "Small white right triangle"], ["►", "Black right pointer"], ["▻", "White right pointer"], ["▼", "Black down triangle"], ["▽", "White down triangle"], ["▾", "Small down triangle"], ["▿", "Small white down triangle"], ["◀", "Black left triangle"], ["◁", "White left triangle"], ["◂", "Small left triangle"], ["◃", "Small white left triangle"], ["◄", "Black left pointer"], ["◅", "White left pointer"], ["◆", "Black diamond"], ["◇", "White diamond"], ["◈", "Diamond in diamond"], ["◊", "Lozenge"], ["○", "White circle"], ["◌", "Dotted circle"], ["◍", "Circle with vertical fill"], ["◎", "Bullseye"], ["●", "Black circle"], ["◐", "Circle left half black"], ["◑", "Circle right half black"], ["◒", "Circle lower half black"], ["◓", "Circle upper half black"], ["◔", "Circle upper right quadrant"], ["◕", "Circle all but upper left"], ["◉", "Fisheye"], ["◘", "Inverse bullet"], ["◙", "Inverse white circle"], ["◢", "Lower right triangle"], ["◣", "Lower left triangle"], ["◤", "Upper left triangle"], ["◥", "Upper right triangle"], ["◧", "Square left half black"], ["◨", "Square right half black"], ["◩", "Square upper left diagonal"], ["◪", "Square lower right diagonal"], ["◫", "Square with vertical bisector"], ["◬", "Triangle with dot"], ["◭", "Triangle left half black"], ["◮", "Triangle right half black"], ["◯", "Large circle"], ["⬛", "Large black square"], ["⬜", "Large white square"], ["⬟", "Black pentagon"], ["⬠", "White pentagon"], ["⬡", "White hexagon"], ["⬢", "Black hexagon"], ["⬣", "Horizontal black hexagon"], ["⬤", "Black large circle"], ["⬥", "Black medium diamond"], ["⬦", "White medium diamond"], ["⬧", "Black medium lozenge"], ["⬨", "White medium lozenge"], ["⬩", "Black small diamond"], ["⬪", "Black small lozenge"], ["⬫", "White small lozenge"], ["⚪", "Medium white circle"], ["⚫", "Medium black circle"], ["❖", "Black diamond minus white X"], ["❍", "Shadowed white circle"], ["❏", "Lower right drop-shadowed square"], ["❐", "Upper right drop-shadowed square"], ["❑", "Lower right shadowed square"], ["❒", "Upper right shadowed square"]]);
  U(C.DECO, "Fleurons", ["ornament", "text"], [["❦", "Floral heart"], ["❧", "Rotated floral heart bullet"], ["☙", "Reversed rotated floral heart"], ["❡", "Curved stem paragraph sign"], ["¶", "Pilcrow"], ["§", "Section sign"], ["†", "Dagger"], ["‡", "Double dagger"], ["※", "Reference mark (ornament)"], ["⁜", "Dotted cross"], ["⁘", "Four dot punctuation"], ["⁙", "Five dot punctuation"], ["⁖", "Three dot punctuation"], ["∴", "Therefore"], ["∵", "Because"], ["⸙", "Palm branch"], ["⚘", "Flower", ["nature"]], ["☘", "Shamrock", ["luck"]], ["✾", "Florette (ornament)"], ["❥", "Rotated heavy heart bullet", ["love"]], ["❣", "Heart exclamation", ["love"]], ["❢", "Heavy teardrop exclamation"], ["‼", "Double exclamation"], ["⁇", "Double question"], ["⁈", "Question exclamation"], ["⁉", "Exclamation question"], ["©", "Copyright"], ["®", "Registered"], ["™", "Trade mark"], ["℗", "Sound recording copyright"], ["℠", "Service mark"], ["№", "Numero sign"], ["℃", "Degree Celsius"], ["℉", "Degree Fahrenheit"], ["°", "Degree"], ["℮", "Estimated"], ["⅍", "Aktieselskab"], ["ℹ", "Information source"]].filter((x) => !["※", "✾"].includes(x[0])));
  // Currency & Economy
  U(C.CURR, "Money", ["currency", "money"], [["$", "Dollar"], ["€", "Euro"], ["£", "Pound"], ["¥", "Yen"], ["¢", "Cent"], ["₿", "Bitcoin"], ["₩", "Won"], ["₹", "Rupee"], ["₽", "Ruble"], ["₱", "Peso"], ["₦", "Naira"], ["₫", "Dong"], ["₪", "Shekel"], ["₺", "Lira"], ["₴", "Hryvnia"], ["₸", "Tenge"], ["₡", "Colon"], ["₲", "Guarani"], ["₵", "Cedi"], ["₭", "Kip"], ["₮", "Tugrik"], ["₣", "Franc"], ["₤", "Lira (old)"], ["¤", "Currency sign"], ["ƒ", "Florin"], ["฿", "Baht"], ["₳", "Austral"], ["₥", "Mill"], ["₠", "Euro-currency"], ["₢", "Cruzeiro"]]);
  U(C.CURR, "Trading", ["math", "trade"], [["±", "Plus-minus"], ["×", "Multiply"], ["÷", "Divide"], ["≈", "Almost equal (trade)"], ["≠", "Not equal"], ["≤", "Less or equal"], ["≥", "Greater or equal"], ["∞", "Infinity"], ["√", "Square root"], ["∑", "Sum"], ["∏", "Product"], ["∆", "Increment"], ["∇", "Nabla"], ["∫", "Integral"], ["∂", "Partial"], ["%", "Percent"], ["‰", "Per mille"], ["‱", "Per ten thousand"], ["½", "One half"], ["⅓", "One third"], ["¼", "One quarter"], ["¾", "Three quarters"], ["⅛", "One eighth"], ["∈", "Element of"], ["∩", "Intersection"], ["∪", "Union"], ["⊕", "Circled plus"], ["⊖", "Circled minus"], ["⊗", "Circled times"], ["⊙", "Circled dot"], ["≡", "Identical"], ["∝", "Proportional"], ["∠", "Angle"], ["⊥", "Perpendicular"], ["∥", "Parallel"]].filter((x) => x[0] !== "≈"));
  U(C.CURR, "Treasure", ["card", "game"], [["♠", "Spade"], ["♣", "Club"], ["♥", "Heart suit"], ["♦", "Diamond suit"], ["♤", "White spade"], ["♧", "White club"], ["♡", "White heart suit"], ["♢", "White diamond suit"], ["⚀", "Die face one"], ["⚁", "Die face two"], ["⚂", "Die face three"], ["⚃", "Die face four"], ["⚄", "Die face five"], ["⚅", "Die face six"], ["⛀", "White draughts man"], ["⛁", "White draughts king"], ["⛂", "Black draughts man"], ["⛃", "Black draughts king"]]);
  // Miscellaneous
  U(C.MISC, "Hearts", ["love", "heart"], [["❤", "Heavy black heart"], ["♥", "Black heart suit (love)"], ["❥", "Heart bullet"], ["❣", "Heart exclamation (love)"], ["❦", "Floral heart (love)"], ["❧", "Floral heart bullet (love)"], ["♡", "White heart (love)"], ["❧", ""]].filter((x) => x[1] && !["♥", "❥", "❣", "❦", "❧", "♡"].includes(x[0])));
  U(C.MISC, "Checks & crosses", ["check", "cross"], [["✓", "Check mark", ["yes"]], ["✔", "Heavy check mark", ["yes"]], ["✗", "Ballot X", ["no"]], ["✘", "Heavy ballot X", ["no"]], ["✕", "Multiplication X", ["close"]], ["✖", "Heavy multiplication X", ["close"]], ["☐", "Ballot box", ["todo"]], ["☑", "Ballot box with check", ["done"]], ["☒", "Ballot box with X", ["fail"]], ["⊘", "Circled division slash", ["blocked"]], ["⊠", "Squared times"], ["⊞", "Squared plus"], ["⊟", "Squared minus"], ["＋", "Fullwidth plus"], ["－", "Fullwidth minus"], ["⨯", "Vector cross product"], ["✙", "Outlined Greek cross"], ["✚", "Heavy Greek cross", ["health", "medic"]], ["✛", "Open centre cross"], ["✜", "Heavy open centre cross"], ["✝", "Latin cross"], ["✞", "Shadowed Latin cross"], ["✟", "Outlined Latin cross"]]);
  U(C.MISC, "Alerts", ["alert"], [["⚠", "Warning sign"], ["‼", "Double exclamation (alert)"], ["❗", "Heavy exclamation"], ["❓", "Question ornament"], ["❔", "White question ornament"], ["❕", "White exclamation ornament"], ["¿", "Inverted question"], ["¡", "Inverted exclamation"], ["⛔", "No entry"], ["⛌", "Crossing lanes"], ["⚡", "High voltage (alert)"]].filter((x) => !["‼", "⚡"].includes(x[0])));
  U(C.MISC, "Social", ["social"], [["☎", "Telephone", ["call"]], ["☏", "White telephone", ["call"]], ["✆", "Telephone location"], ["✉", "Envelope", ["mail"]], ["✍", "Writing hand"], ["✌", "Victory hand", ["peace"]], ["☛", "Black right pointing index"], ["☚", "Black left pointing index"], ["☜", "White left pointing index"], ["☝", "White up pointing index"], ["☞", "White right pointing index"], ["☟", "White down pointing index"], ["☺", "Smiling face", ["happy"]], ["☻", "Black smiling face", ["happy"]], ["☹", "Frowning face", ["sad"]], ["♩", "Quarter note", ["music"]], ["♪", "Eighth note", ["music"]], ["♫", "Beamed eighth notes", ["music"]], ["♬", "Beamed sixteenth notes", ["music"]], ["♭", "Flat", ["music"]], ["♮", "Natural", ["music"]], ["♯", "Sharp", ["music", "hashtag"]], ["@", "At sign", ["mention"]], ["#", "Number sign", ["hashtag"]], ["&", "Ampersand"], ["⌘", "Place of interest"], ["⏎", "Return symbol"], ["⌨", "Keyboard"], ["✈", "Airplane", ["travel"]], ["⛵", "Sailboat"], ["⚽", "Football", ["sport"]], ["⚾", "Baseball", ["sport"]], ["⛳", "Golf flag", ["sport"]], ["♿", "Wheelchair"], ["♲", "Universal recycling"], ["♻", "Recycling", ["eco"]]]);
  U(C.MISC, "Utility", ["utility"], [["⌂", "House", ["home"]], ["⏻", "Power symbol", ["power"]], ["⏼", "Power on-off"], ["⏸", "Pause"], ["⏹", "Stop"], ["⏺", "Record"], ["⏩", "Fast forward"], ["⏪", "Rewind"], ["⏫", "Fast up"], ["⏬", "Fast down"], ["⏭", "Next track"], ["⏮", "Previous track"], ["⏯", "Play pause"], ["⌖", "Position indicator", ["target", "crosshair"]], ["⌗", "Viewdata square"], ["⌕", "Telephone recorder"], ["⌛", "Hourglass (utility)"], ["⏰", "Alarm clock"], ["⏱", "Stopwatch"], ["⏲", "Timer clock"], ["☖", "Shogi (utility)"], ["⚿", "Squared key", ["lock"]], ["⛓", "Chains", ["link"]], ["⛨", "Black cross on shield", ["medic", "guard"]], ["⛫", "Castle"], ["⛺", "Tent", ["camp"]], ["⛽", "Fuel pump"], ["⛟", "Truck"], ["⛩", "Shrine"], ["⛪", "Church"], ["⛰", "Mountain"], ["⛲", "Fountain"], ["⛱", "Umbrella on ground"]].filter((x) => !["⌛", "☖"].includes(x[0])));
  U(C.MISC, "Weather", ["weather"], [["☀", "Sun"], ["☁", "Cloud"], ["☂", "Umbrella", ["rain"]], ["☃", "Snowman", ["winter"]], ["☔", "Umbrella with rain"], ["⛄", "Snowman without snow"], ["⛅", "Sun behind cloud"], ["⛆", "Rain"], ["⛈", "Thunder cloud and rain"], ["☼", "White sun with rays"], ["☈", "Thunderstorm"], ["☇", "Lightning"], ["♨", "Hot springs"], ["❅", "Snowflake (weather)"]].filter((x) => x[0] !== "❅"));

  // Drop accidental duplicates (the same character listed twice keeps its first entry).
  const seen = new Set();
  for (let i = unicode.length - 1; i >= 0; i--) { /* keep first: walk forward below */ }
  const uniq = [];
  for (const u of unicode) { if (seen.has(u.char)) continue; seen.add(u.char); uniq.push(u); }

  /* ---------- Rendering ---------- */
  const cache = new Map();
  function render(p) {
    if (cache.has(p.id)) return cache.get(p.id).clone();
    const PX = window.PX, b = new PX.Buffer(p.w, p.h), col = {};
    for (let y = 0; y < p.h; y++) for (let x = 0; x < p.w; x++) {
      const ch = p.rows[y][x];
      if (ch === "." || ch === " ") continue;
      const hex = p.palette[ch];
      if (!hex) continue;
      b.set(x, y, col[hex] || (col[hex] = PX.rgba(hex)));
    }
    cache.set(p.id, b);
    return b.clone();
  }

  // Sanity: unique ids.
  const ids = new Set();
  for (const p of pixel) { if (ids.has(p.id)) throw new Error("Duplicate glyph id " + p.id); if (!/^[a-z0-9_]{1,32}$/.test(p.id)) throw new Error("Bad glyph id " + p.id); ids.add(p.id); }

  window.GLYPH_PRESETS = { categories: CATEGORIES, pixel, unicode: uniq, ramps: RAMPS, designs: designs.size, render };
})();
