/* Hologram Animator - textures for the preview.
   Without anything loaded, items and blocks get simple generated textures. Loading a resource pack
   or the Minecraft client jar (.minecraft/versions/<version>/<version>.jar) gives the real ones;
   only item and block textures are kept (in this browser), not the whole file.
   Glyphs (rank textures) come from the Rank Studio project automatically, or from a loaded PHUWMC pack. */
(function () {
  "use strict";
  const S = window.STUDIO, PX = window.PX;
  const KEY = "hologram-animator:textures";
  const T = (window.HoloTextures = {});
  let store = { items: {}, blocks: {}, glyphs: [], source: "" };
  let glyphMap = {};
  const imageCache = new Map();

  T.source = () => store.source;
  T.counts = () => ({ items: Object.keys(store.items).length, blocks: Object.keys(store.blocks).length, glyphs: Object.keys(glyphMap).length });
  T.glyphs = () => glyphMap;

  T.init = async function () {
    try {
      const saved = await S.store.get(KEY);
      if (saved && saved.items) store = saved;
    } catch (e) { /* nothing saved */ }
    await rebuildGlyphs();
  };

  async function rebuildGlyphs() {
    glyphMap = {};
    // 1. Glyphs from Rank Studio's autosaved project (always the newest designs).
    try {
      const E = window.RankEngine, saved = E && (await S.store.get("rank-studio:project"));
      if (saved) {
        const project = await E.deserialize(saved);
        if (E.useProject) E.useProject(project);
        for (const t of project.textures) {
          if (t.kind === "space") continue;
          const r = E.render(t), d = E.displayOf(t, r.h);
          glyphMap[t.name.toLowerCase()] = { img: r.buf, height: d.height, ascent: d.ascent, from: "Rank Studio" };
        }
      }
    } catch (e) { /* Rank Studio not used yet */ }
    // 2. Glyphs from a loaded pack (only names Rank Studio doesn't have).
    for (const g of store.glyphs || []) {
      if (glyphMap[g.name]) continue;
      try { glyphMap[g.name] = { img: await PX.bufferFromDataURL(await S.blobToDataURL(g.png)), height: g.height, ascent: g.ascent, from: "pack" }; } catch (e) { /* skip */ }
    }
  }
  T.refreshGlyphs = rebuildGlyphs;

  /** Reads a resource pack or client jar and keeps its item, block and PHUWMC glyph textures. */
  T.loadFile = async function (file, onProgress) {
    const buf = await file.arrayBuffer();
    const want = (n) => /^assets\/minecraft\/textures\/(item|block)\/[a-z0-9_]+\.png$/.test(n) || n === "phuwmc-glyphs.json" || /^assets\/[a-z0-9_.-]+\/textures\/font\/[^/]+\.png$/.test(n) || n === "pack.mcmeta";
    if (onProgress) onProgress("Reading " + file.name + "…");
    const files = await window.ZIP.unzip(buf, want);
    const next = { items: {}, blocks: {}, glyphs: [], source: file.name };
    for (const n in files) {
      const m = /^assets\/minecraft\/textures\/(item|block)\/([a-z0-9_]+)\.png$/.exec(n);
      if (!m) continue;
      (m[1] === "item" ? next.items : next.blocks)[m[2]] = new Blob([files[n]], { type: "image/png" });
    }
    if (files["phuwmc-glyphs.json"]) {
      const man = JSON.parse(new TextDecoder().decode(files["phuwmc-glyphs.json"]));
      const ns = (man.font || "phuwmc:ranks").split(":")[0];
      for (const g of man.glyphs || []) {
        const png = files[`assets/${ns}/textures/font/${g.name}.png`];
        if (g.type !== "space" && png) next.glyphs.push({ name: g.name.toLowerCase(), height: g.height, ascent: g.ascent, png: new Blob([png], { type: "image/png" }) });
      }
    }
    const added = Object.keys(next.items).length + Object.keys(next.blocks).length + next.glyphs.length;
    if (!added) throw new Error("No item, block or PHUWMC glyph textures were found in " + file.name + ".");
    // A pack adds to what's loaded (so a small pack can sit on top of the vanilla jar).
    store = {
      items: Object.assign({}, store.items, next.items),
      blocks: Object.assign({}, store.blocks, next.blocks),
      glyphs: next.glyphs.concat((store.glyphs || []).filter((g) => !next.glyphs.some((x) => x.name === g.name))),
      source: store.source && store.source !== file.name ? store.source + " + " + file.name : file.name,
    };
    imageCache.clear();
    await S.store.set(KEY, store);
    await rebuildGlyphs();
    return { items: Object.keys(next.items).length, blocks: Object.keys(next.blocks).length, glyphs: next.glyphs.length };
  };

  T.clear = async function () {
    store = { items: {}, blocks: {}, glyphs: [], source: "" };
    imageCache.clear();
    await S.store.del(KEY);
    await rebuildGlyphs();
  };

  /** Loads a texture blob into a canvas (first animation frame only). */
  async function canvasOf(blob) {
    const img = await PX.loadImage(await S.blobToDataURL(blob));
    const w = img.width, h = Math.min(img.height, img.width);
    const c = document.createElement("canvas");
    c.width = w; c.height = h;
    c.getContext("2d").drawImage(img, 0, 0, w, h, 0, 0, w, h);
    return c;
  }
  function cached(key, make) {
    if (!imageCache.has(key)) imageCache.set(key, make().catch(() => null));
    return imageCache.get(key);
  }
  const bare = (id) => String(id || "").toLowerCase().replace(/^minecraft:/, "").replace(/\[.*$/, "");

  /** Item sprite canvas, or null when the item has no flat texture (blocks used as items). */
  T.item = function (id) {
    const n = bare(id);
    const blob = store.items[n];
    if (blob) return cached("i:" + n, () => canvasOf(blob));
    return Promise.resolve(null);
  };
  T.hasItem = (id) => !!store.items[bare(id)];

  /** Block faces {top, side, bottom} as canvases, or null when not loaded. */
  T.block = function (id) {
    const n = bare(id);
    return cached("b:" + n, async () => {
      const base = n.replace(/_(stairs|slab|wall|fence|fence_gate|pressure_plate|button|trapdoor|door)$/, "");
      const candidates = [n, base, base + "_planks", base.replace(/_wood$/, "_log"), base.replace(/^stripped_/, "stripped_") , base + "_block"];
      const pick = (...names) => { for (const x of names) if (store.blocks[x]) return store.blocks[x]; return null; };
      let side = null, top = null, bottom = null;
      for (const c of candidates) {
        side = side || pick(c + "_side", c, c.replace(/_wood$/, "_log"));
        top = top || pick(c + "_top", c + "_end", c);
        bottom = bottom || pick(c + "_bottom", c + "_top", c);
      }
      if (!side && !top) return null;
      const [s, t, b] = await Promise.all([side || top, top || side, bottom || top || side].map(canvasOf));
      // Grass and leaves are grey in the textures (Minecraft colours them by biome).
      if (/grass_block|^grass$|leaves|vine|fern|lily_pad/.test(n)) { tint(t, "#79c05a"); if (/leaves|vine|fern/.test(n)) tint(s, "#79c05a"); }
      return { top: t, side: s, bottom: b };
    });
  };
  function tint(c, hex) {
    const ctx = c.getContext("2d"), d = ctx.getImageData(0, 0, c.width, c.height), [r, g, b] = PX.rgba(hex);
    for (let i = 0; i < d.data.length; i += 4) { d.data[i] = d.data[i] * r / 255; d.data[i + 1] = d.data[i + 1] * g / 255; d.data[i + 2] = d.data[i + 2] * b / 255; }
    ctx.putImageData(d, 0, 0);
  }

  /* ---------- Generated textures (when nothing is loaded) ---------- */
  const PALETTE = [
    [/amethyst/, "#9a5cc6"], [/diamond/, "#4fe0d6"], [/emerald/, "#2fcf63"], [/gold/, "#f2cb3a"], [/iron/, "#d8d8d8"], [/netherite/, "#4a4146"],
    [/copper/, "#c46f4d"], [/redstone|red_/, "#c4352b"], [/lapis|blue_/, "#2f55b8"], [/quartz|white_|snow/, "#ece6df"], [/obsidian|black_/, "#1d1627"],
    [/blackstone/, "#2d2830"], [/deepslate/, "#4d4d55"], [/stone|cobble|andesite|gravel/, "#8a8a8a"], [/granite/, "#9b6b58"], [/diorite/, "#c8c8c8"],
    [/grass|moss|leaves|green_|lime_/, "#5ea23b"], [/dirt|mud|brown_/, "#7a5536"], [/sand/, "#dccf9c"], [/oak|planks|wood|log|barrel|chest|crafting/, "#a07f4c"],
    [/spruce/, "#6e5233"], [/birch/, "#d4c48a"], [/dark_oak/, "#4b331a"], [/jungle/, "#a3734c"], [/acacia/, "#b05a33"], [/cherry/, "#e7b3b4"], [/mangrove/, "#773a33"],
    [/crimson/, "#7b3a4f"], [/warped/, "#2b8f84"], [/glass|ice|cyan_|light_blue/, "#9fd8f0"], [/purple_|purpur/, "#a77aa7"], [/magenta|pink_/, "#e27fb4"],
    [/orange_|pumpkin|honey/, "#e88a2a"], [/yellow_|hay/, "#e9d24a"], [/gray_|grey_/, "#5f6468"], [/brick|terracotta/, "#9a5a47"], [/prismarine/, "#5fa597"],
    [/beacon|sea_lantern|glowstone|shroomlight/, "#f6efc9"], [/tnt/, "#d1402f"], [/bookshelf/, "#8c6a3c"], [/end_stone/, "#e2e3a8"], [/nether/, "#6e2f2f"],
  ];
  T.colorOf = function (id) {
    const n = bare(id);
    for (const [re, c] of PALETTE) if (re.test(n)) return c;
    let h = 0; for (const ch of n) h = (h * 31 + ch.charCodeAt(0)) >>> 0;
    const hue = (h % 360) / 60, c = 0.45 * (1 - Math.abs(2 * 0.55 - 1)), x = c * (1 - Math.abs((hue % 2) - 1)), m = 0.55 - c / 2;
    const [r, g, b] = hue < 1 ? [c, x, 0] : hue < 2 ? [x, c, 0] : hue < 3 ? [0, c, x] : hue < 4 ? [0, x, c] : hue < 5 ? [x, 0, c] : [c, 0, x];
    return PX.hex([r, g, b].map((v) => Math.round((v + m) * 255)));
  };

  /** A 16x16 noisy block texture in the block's colour. */
  T.generatedBlock = function (id) {
    const n = bare(id), base = PX.rgba(T.colorOf(id));
    let seed = 7; for (const ch of n) seed = (seed * 131 + ch.charCodeAt(0)) >>> 0;
    const rand = () => { seed = (seed * 1664525 + 1013904223) >>> 0; return seed / 4294967296; };
    const make = (shade) => {
      const b = new PX.Buffer(16, 16);
      for (let y = 0; y < 16; y++) for (let x = 0; x < 16; x++) {
        let c = PX.mix(base, rand() < 0.5 ? [0, 0, 0, 255] : [255, 255, 255, 255], rand() * 0.18);
        if (x === 0 || y === 0 || x === 15 || y === 15) c = PX.darken(c, 0.12);
        b.set(x, y, PX.darken(c, shade));
      }
      if (/glass/.test(n)) for (let y = 1; y < 15; y++) for (let x = 1; x < 15; x++) { const c = b.get(x, y); c[3] = 70; b.set(x, y, c); }
      return b.toCanvas();
    };
    return { top: make(0), side: make(0.08), bottom: make(0.2), transparent: /glass|ice/.test(n) };
  };

  const ICON_FOR = [
    [/sword/, "sword"], [/axe/, "axe"], [/pickaxe|shovel|hoe|mace|hammer/, "hammer"], [/trident|stick|rod|staff/, "staff"], [/bow|arrow/, "arrow"], [/shield/, "shield"],
    [/helmet|cap/, "helmet"], [/chestplate|tunic|elytra/, "chestplate"], [/boots/, "boots"], [/diamond/, "diamond"], [/emerald/, "emerald"],
    [/amethyst|shard|crystal|prismarine|quartz/, "crystal"], [/redstone|ruby/, "ruby"], [/gold_ingot|iron_ingot|ingot|nugget|coin/, "coin"], [/potion|bottle/, "potion"],
    [/heart|apple/, "heart"], [/nether_star|star/, "star"], [/book|enchanted/, "book"], [/paper|map|scroll/, "scroll"], [/key|tripwire/, "key"], [/totem|crown/, "crown"],
    [/blaze|fire|flame/, "flame"], [/snow|ice/, "snowflake"], [/skull|head|bone/, "skull"], [/feather|wing/, "wing"], [/leaf|seed|wheat|sapling|kelp/, "leaf"],
    [/flower|poppy|tulip|dandelion|rose/, "flower"], [/clock|compass/, "sun"], [/ender|pearl|eye/, "moon"],
  ];
  /** Item sprite drawn from the Studio's icon library, coloured like the item. */
  T.generatedItem = function (id) {
    const n = bare(id);
    let key = "gem";
    for (const [re, k] of ICON_FOR) if (re.test(n)) { key = k; break; }
    const buf = PX.iconBuffer(key, { color: T.colorOf(id) });
    const size = Math.max(16, buf.w, buf.h), out = new PX.Buffer(size, size);
    out.draw(buf, Math.floor((size - buf.w) / 2), Math.floor((size - buf.h) / 2));
    return out.toCanvas();
  };
})();
