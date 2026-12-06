/* PHUWMC Creator Studio - HUD Studio player-screen preview.
   Draws a Minecraft-like game view on a canvas at the game's GUI size (one canvas pixel = one GUI pixel), with
   the sidebar, boss bars and action bar placed the way the Minecraft client places them. Text goes through the
   shared MiniMessage renderer (shared/mctext.js); %placeholders% get the "Preview as" values.
   The sky, ground, hotbar, hearts and items are simple shapes drawn here (no game textures). */
(function () {
  "use strict";
  const MC = window.MCText, HM = window.HudModel;

  /* ---------- Sample values ---------- */
  /** The plugin's default ranks (ranks.yml): name and colour, for %rank%. */
  const RANKS = { Guest: "#AAAAAA", Patron: "#FFAA00", Mod: "#55E6FF", Admin: "#FF5555" };
  /** levels.yml's default tiers, for %level_tag%. */
  const TIERS = [[1, 5, "<#B8BEC8>[<level>]</#B8BEC8>"], [6, 10, "<#5BE37D>[<level>]</#5BE37D>"], [11, 15, "<#4FC3F7>[<level>]</#4FC3F7>"],
    [16, 20, "<#B57BFF>[<level>]</#B57BFF>"], [21, 30, "<#FF5FA8>[<level>]</#FF5FA8>"], [31, 40, "<#FFA53D>[<level>]</#FFA53D>"],
    [41, 49, "<bold><gradient:#F5B841:#FF5A75>[<level>]</gradient></bold>"], [50, 50, "<bold><gradient:#ED1C43:#F5B841:#FFF4CC:#F5B841:#ED1C43>[<level>]</gradient></bold>"]];
  /** "Preview as" fields: [key, label, default]. */
  const EDITABLE = [
    ["player_name", "Player name", "Steve"], ["rank", "Rank", "Guest"], ["level", "Level", "12"], ["coins", "Coins", "1,250"],
    ["playtime", "Playtime", "3d 4h"], ["online_players", "Players online", "24"], ["team", "Team", "Builders"], ["xp_progress", "Level progress (%)", "40"],
  ];
  const FIXED = {
    server_name: "PHUWMC", max_players: "100", xp: "340", xp_next: "160", tps: "20.0", mc_version: "26.3", player_ping: "38",
    discord_link: "https://discord.gg/CyUtxre6W8", afk: "", verified: "", verified_status: "no", community_progress: "18", community_goal: "50",
    playtime_hours: "76", team_members: "4", team_leader: "Alex", team_rank: "3", coins_name: "Coins",
  };
  const escText = (s) => String(s).replace(/\\/g, "\\\\").replace(/</g, "\\<");
  const intOf = (v, d) => { const n = parseInt(String(v).replace(/[^\d-]/g, ""), 10); return Number.isFinite(n) ? n : d; };
  function levelTag(level) {
    const n = intOf(level, 1);
    const t = TIERS.find((x) => n >= x[0] && n <= x[1]);
    return (t ? t[2] : "<gray>[<level>]</gray>").replace("<level>", String(n));
  }
  /** Every placeholder value for the current "Preview as" values (s) and world. */
  function values(s, world) {
    const v = {};
    for (const [k, , d] of EDITABLE) v[k] = s && s[k] != null ? String(s[k]) : d;
    const rankName = v.rank.trim() || "Guest";
    const col = RANKS[Object.keys(RANKS).find((r) => r.toLowerCase() === rankName.toLowerCase())] || "#AAAAAA";
    const pct = Math.max(0, Math.min(100, intOf(v.xp_progress, 0)));
    const filled = Math.round((pct / 100) * 20);
    return Object.assign({}, FIXED, {
      player_name: escText(v.player_name), player_displayname: escText(v.player_name), player_name_colored: `<${col}>${escText(v.player_name)}</${col}>`,
      rank: `<${col}>${escText(rankName)}</${col}>`, rank_name: escText(rankName), rank_id: rankName.toLowerCase().replace(/[^a-z0-9_-]/g, ""), rank_color: `<${col}>`,
      rank_prefix: "", rank_tag: "", level: String(intOf(v.level, 1)), level_tag: levelTag(v.level), xp_progress: String(pct),
      level_bar: "<primary>" + "|".repeat(filled) + "</primary><dark_gray>" + "|".repeat(20 - filled) + "</dark_gray>",
      coins: escText(v.coins), playtime: escText(v.playtime), online_players: escText(v.online_players), team: escText(v.team),
      player_world: escText(world || "world"),
    });
  }
  /** Fills in %placeholders% (unknown ones stay as they are, like the plugin). Returns {text, used: [{key, value|null}]}. */
  function fill(text, vals) {
    const used = new Map();
    const out = String(text == null ? "" : text).replace(/%([a-zA-Z0-9_:\-]+)%/g, (m, k) => {
      const key = k.toLowerCase(), v = vals[key];
      used.set(key, v == null ? null : v);
      return v == null ? m : v;
    });
    return { text: out, used: [...used].map(([key, value]) => ({ key, value })) };
  }

  /* ---------- What is on screen ---------- */
  /**
   * What a player would see. opts: {samples, world, perms, tick, showOff, sidebarMode: "match"|"selected", selected: {kind, index}, frame}
   * Returns {sidebar: {index, id, title, frame, frames, lines, cut}|null, why, bars: [...], action: text|null, used: Set}
   */
  function scene(doc, opts) {
    const vals = values(opts.samples, opts.world), perms = opts.perms || {}, world = opts.world || "world";
    const used = new Map();
    const f = (t) => { const r = fill(t, vals); r.used.forEach((u) => used.set(u.key, u.value)); return r.text; };
    const pick = HM.presetFor(doc, world, perms);
    let index = pick.index;
    if (opts.sidebarMode === "selected" && opts.selected && opts.selected.kind === "sb" && doc.sidebars[opts.selected.index]) index = opts.selected.index;
    let sidebar = null;
    if (index >= 0) {
      const s = doc.sidebars[index], frames = s.title && s.title.length ? s.title : [""];
      const per = HM.titleTicksOf(s.titleInterval);
      const frame = opts.frame != null ? Math.min(opts.frame, frames.length - 1) : Math.floor((opts.tick || 0) / per) % frames.length;
      const lines = (s.lines || []).slice(0, HM.MAX_LINES);
      sidebar = { index, id: s.id, frame, frames: frames.length, per, title: f(frames[frame]).replace(/\n/g, " "), lines: lines.map((l) => f(l).replace(/\n/g, " ")), cut: Math.max(0, (s.lines || []).length - HM.MAX_LINES) };
    }
    const bars = [];
    doc.bars.forEach((b, i) => {
      const sel = opts.selected && opts.selected.kind === "bar" && opts.selected.index === i;
      if (b.enabled === false && !opts.showOff && !sel) return;
      if (!HM.matches(b, world, perms).ok && !sel) return;
      const color = HM.COLORS.includes(String(b.color).toLowerCase()) ? String(b.color).toLowerCase() : "red";
      const st = HM.styleKey(String(b.style)), style = HM.STYLES.includes(st) ? st : "progress";
      const p = HM.progressOf(f(b.progress));
      bars.push({ index: i, id: b.id, text: f(b.text).replace(/\n/g, " "), color, style, progress: Number.isNaN(p) ? 0 : p, off: b.enabled === false });
    });
    const a = doc.actionBar;
    const aSel = opts.selected && opts.selected.kind === "action";
    const action = a && (a.enabled || opts.showOff || aSel) && (HM.matches(a, world, perms).ok || aSel) ? f(a.text).replace(/\n/g, " ") : null;
    return { sidebar, why: pick.why, firstMatch: pick.index, bars, action, actionOff: !!(a && !a.enabled), used };
  }

  /* ---------- Drawing ---------- */
  const SIZES = { 4: [480, 270], 3: [640, 360], 2: [960, 540] };
  const BAR_COLORS = {
    pink: ["#ec5fd2", "#5c1f52"], blue: ["#2db5f0", "#103c58"], red: ["#ee3240", "#561418"], green: ["#41da3c", "#165214"],
    yellow: ["#ebe03b", "#575214"], purple: ["#9b40ef", "#36185a"], white: ["#eeeeee", "#565656"],
  };
  const textCache = new Map();
  /** Renders one line of MiniMessage. Returns {canvas, w} where w is the text's width in GUI pixels. */
  function text(t, shadow) {
    const k = (shadow ? "s" : "n") + t;
    if (textCache.has(k)) return textCache.get(k);
    const r = MC.render(t, { alignment: "left", lineWidth: 100000, background: "none", shadow: !!shadow });
    const out = { canvas: r.canvas, w: r.empty ? 0 : r.w - 2, obf: r.obfuscated };
    if (!r.obfuscated) { if (textCache.size > 600) textCache.clear(); textCache.set(k, out); }
    return out;
  }
  /** Draws text with its top-left letter pixel at (x, y), like Minecraft's drawString. */
  const put = (ctx, r, x, y) => { if (r.w) ctx.drawImage(r.canvas, Math.round(x) - 1, Math.round(y) - 1); };

  /** A small seeded random generator, so the scene looks the same every time. */
  function rng(seed) { return () => { seed = (seed * 1664525 + 1013904223) >>> 0; return seed / 4294967296; }; }
  const bgCache = new Map();
  /** Sky, clouds, hills, a tree and grass, as plain blocks. */
  function background(W, H) {
    const key = W + "x" + H;
    if (bgCache.has(key)) return bgCache.get(key);
    const c = document.createElement("canvas"); c.width = W; c.height = H;
    const x = c.getContext("2d"), r = rng(7), u = W / 480;
    const horizon = Math.round(H * 0.58);
    const sky = x.createLinearGradient(0, 0, 0, horizon);
    sky.addColorStop(0, "#5b8ee6"); sky.addColorStop(0.65, "#8db4f2"); sky.addColorStop(1, "#b9d3f7");
    x.fillStyle = sky; x.fillRect(0, 0, W, horizon);
    // sun
    const s = Math.round(22 * u);
    x.fillStyle = "#fff8c8"; x.fillRect(Math.round(W * 0.16), Math.round(H * 0.12), s, s);
    x.fillStyle = "#fffbe6"; x.fillRect(Math.round(W * 0.16) + 3, Math.round(H * 0.12) + 3, s - 6, s - 6);
    // clouds: flat blocks
    const block = Math.round(8 * u);
    for (let i = 0; i < 7; i++) {
      const cx = Math.round(r() * W), cy = Math.round((0.06 + r() * 0.28) * H), cols = 3 + Math.floor(r() * 5);
      for (let k = 0; k < cols; k++) for (let j = 0; j < 2; j++) {
        if (r() < 0.25 && j === 0) continue;
        x.fillStyle = j === 0 ? "rgba(255,255,255,.92)" : "rgba(236,240,248,.9)";
        x.fillRect(cx + k * block, cy + j * Math.round(block * 0.6), block, Math.round(block * 0.6));
      }
    }
    // distant hills: stepped blocks, two layers
    const layer = (base, amp, step, colTop, colBody, seed) => {
      const rr = rng(seed);
      let h = amp * rr();
      for (let px = 0; px < W; px += step) {
        h = Math.max(0, Math.min(amp, h + (rr() - 0.5) * amp * 0.5));
        const top = Math.round(base - h);
        x.fillStyle = colBody; x.fillRect(px, top, step, horizon - top + 2);
        x.fillStyle = colTop; x.fillRect(px, top, step, Math.max(1, Math.round(step / 3)));
      }
    };
    layer(horizon, 46 * u, Math.round(10 * u), "#6f9cc0", "#7fa7c6", 11);
    layer(horizon, 26 * u, Math.round(12 * u), "#4f8a3a", "#3f6f30", 23);
    // ground: grass rows in perspective (rows get taller towards the bottom)
    let y = horizon, row = 0;
    while (y < H) {
      const h = Math.max(2, Math.round((3 + row * row * 0.9) * u));
      const shade = row % 2 ? "#5d9a3d" : "#66a443";
      x.fillStyle = shade; x.fillRect(0, y, W, h);
      // a few darker and lighter patches
      const n = 6 + row * 2;
      for (let i = 0; i < n; i++) {
        x.fillStyle = r() < 0.5 ? "rgba(40,80,25,.15)" : "rgba(160,210,110,.12)";
        x.fillRect(Math.round(r() * W), y, Math.max(2, Math.round(h * (0.8 + r()))), h);
      }
      y += h; row++;
    }
    // a tree on the left
    const tx = Math.round(W * 0.08), ty = horizon + Math.round(10 * u), b = Math.round(6 * u);
    x.fillStyle = "#6b4a2b"; x.fillRect(tx + b, ty - b * 4, b, b * 5);
    x.fillStyle = "#2f6e24"; x.fillRect(tx - b, ty - b * 8, b * 5, b * 4);
    x.fillStyle = "#3a8a2d"; x.fillRect(tx, ty - b * 9, b * 3, b * 2);
    x.fillStyle = "#28601f"; x.fillRect(tx - b, ty - b * 5, b * 5, b);
    // a block in front
    const bx = Math.round(W * 0.66), by = Math.round(H * 0.7), bs = Math.round(26 * u);
    x.fillStyle = "#7a5233"; x.fillRect(bx, by, bs, bs);
    x.fillStyle = "#6a462b"; x.fillRect(bx + bs, by - Math.round(bs * 0.3), Math.round(bs * 0.3), bs);
    x.fillStyle = "#4f9c34"; x.fillRect(bx, by - Math.round(bs * 0.3), bs, Math.round(bs * 0.3));
    x.fillStyle = "#5bb03c"; x.fillRect(bx + Math.round(bs * 0.3), by - Math.round(bs * 0.3), bs, Math.round(bs * 0.3) - 0);
    x.fillStyle = "#4a8e30"; x.fillRect(bx, by, bs, Math.max(2, Math.round(bs * 0.18)));
    bgCache.set(key, c);
    return c;
  }

  /** 9x9 icons for health and hunger (o outline, r/w colours). */
  const HEART = [".ooo.ooo.", "orrrorrro", "orwrrrrro", "orrrrrrro", ".orrrrro.", "..orrro..", "...oro...", "....o....", "........."];
  const FOOD = ["....ooo..", "...obbbo.", "..obbwbbo", ".obbbbbo.", ".obbbbbo.", "..obbbo..", ".owooo...", "owo......", ".o......."];
  function icon(ctx, rows, x, y, pal) {
    rows.forEach((row, j) => { for (let i = 0; i < row.length; i++) { const c = pal[row[i]]; if (c) { ctx.fillStyle = c; ctx.fillRect(x + i, y + j, 1, 1); } } });
  }
  function items(ctx, sx, sy) {
    // slot 1: a sword
    const s = (x, y, c) => { ctx.fillStyle = c; ctx.fillRect(sx + x, sy + y, 1, 1); };
    for (let i = 0; i < 9; i++) { s(5 + i, 10 - i, "#e8eef2"); s(6 + i, 10 - i, "#a9b6be"); s(5 + i, 11 - i, "#7f8c94"); }
    s(3, 11, "#5c3b1e"); s(4, 12, "#5c3b1e"); s(2, 13, "#7a5230"); s(3, 12, "#7a5230"); s(3, 9, "#5c3b1e"); s(4, 10, "#3e3e3e"); s(6, 13, "#5c3b1e"); s(5, 12, "#3e3e3e");
    // slot 2: a grass block
    const g = (x, y, w, h, c) => { ctx.fillStyle = c; ctx.fillRect(sx + 20 + x, sy + y, w, h); };
    g(2, 3, 12, 11, "#86603a"); g(2, 3, 12, 4, "#5daf3a"); g(2, 7, 12, 1, "#4d9a2e"); g(4, 9, 2, 2, "#6e4d2c"); g(9, 11, 2, 1, "#6e4d2c"); g(10, 4, 2, 1, "#79c94f"); g(4, 5, 2, 1, "#79c94f");
    // slot 3: an apple
    const a = (x, y, w, h, c) => { ctx.fillStyle = c; ctx.fillRect(sx + 40 + x, sy + y, w, h); };
    a(4, 5, 8, 8, "#d42a2a"); a(3, 6, 10, 6, "#d42a2a"); a(5, 13, 6, 1, "#a81c1c"); a(5, 6, 2, 2, "#ff8a8a"); a(7, 2, 1, 3, "#5c3b1e"); a(8, 2, 3, 2, "#3f9a2d");
    // slot 5: a torch
    const t = (x, y, w, h, c) => { ctx.fillStyle = c; ctx.fillRect(sx + 80 + x, sy + y, w, h); };
    t(7, 5, 2, 9, "#7a5230"); t(7, 3, 2, 2, "#ffd84a"); t(7, 2, 2, 1, "#fff2a8");
  }

  /** The bottom of the screen: crosshair, hotbar, XP bar, hearts and hunger. */
  function survivalHud(ctx, W, H, vals) {
    const cx = Math.floor(W / 2);
    // crosshair
    ctx.fillStyle = "rgba(235,235,235,.85)";
    ctx.fillRect(cx - 4, Math.floor(H / 2), 9, 1); ctx.fillRect(cx, Math.floor(H / 2) - 4, 1, 9);
    // hotbar 182x22 with 9 slots of 20
    const hx = cx - 91, hy = H - 22;
    ctx.fillStyle = "rgba(18,18,20,.78)"; ctx.fillRect(hx, hy, 182, 22);
    ctx.fillStyle = "#4a4a50"; ctx.fillRect(hx, hy, 182, 1); ctx.fillRect(hx, hy + 21, 182, 1); ctx.fillRect(hx, hy, 1, 22); ctx.fillRect(hx + 181, hy, 1, 22);
    for (let i = 0; i < 9; i++) {
      const x = hx + 1 + i * 20;
      ctx.fillStyle = "rgba(70,70,78,.55)"; ctx.fillRect(x + 2, hy + 3, 16, 16);
      ctx.fillStyle = "rgba(30,30,34,.9)"; ctx.fillRect(x + 2, hy + 3, 16, 1); ctx.fillRect(x + 2, hy + 3, 1, 16);
      ctx.fillStyle = "rgba(140,140,150,.5)"; ctx.fillRect(x + 2, hy + 18, 16, 1); ctx.fillRect(x + 17, hy + 3, 1, 16);
    }
    items(ctx, hx + 3, hy + 3);
    // selected slot (the first)
    const sx = hx - 1, sy = hy - 1;
    ctx.fillStyle = "#0e0e10"; ctx.fillRect(sx, sy, 24, 1); ctx.fillRect(sx, sy + 23, 24, 1); ctx.fillRect(sx, sy, 1, 24); ctx.fillRect(sx + 23, sy, 1, 24);
    ctx.fillStyle = "#f2f2f2"; ctx.fillRect(sx + 1, sy + 1, 22, 2); ctx.fillRect(sx + 1, sy + 21, 22, 2); ctx.fillRect(sx + 1, sy + 1, 2, 22); ctx.fillRect(sx + 21, sy + 1, 2, 22);
    // XP bar 182x5
    const xy = H - 29, pct = Math.max(0, Math.min(100, intOf(vals.xp_progress, 0))) / 100;
    ctx.fillStyle = "#0b0f08"; ctx.fillRect(hx, xy, 182, 5);
    ctx.fillStyle = "#23331a"; ctx.fillRect(hx + 1, xy + 1, 180, 3);
    const fw = Math.floor(pct * 183);
    if (fw > 0) { ctx.fillStyle = "#7ee020"; ctx.fillRect(hx + 1, xy + 1, Math.min(180, fw - 1), 3); ctx.fillStyle = "#b8ff6a"; ctx.fillRect(hx + 1, xy + 1, Math.min(180, fw - 1), 1); }
    const lvl = String(intOf(vals.level, 1));
    const lb = text("<#000000>" + lvl), lg = text("<#80ff20>" + lvl), lx = cx - Math.floor(lg.w / 2), ly = H - 35;
    for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) put(ctx, lb, lx + dx, ly + dy);
    put(ctx, lg, lx, ly);
    // hearts (left) and hunger (right)
    for (let i = 0; i < 10; i++) icon(ctx, HEART, hx + i * 8, H - 39, { o: "#1a0a0a", r: "#e0262a", w: "#ff9d9d" });
    for (let i = 0; i < 10; i++) icon(ctx, FOOD, hx + 182 - 9 - i * 8, H - 39, { o: "#2a1606", b: "#c9772e", w: "#f1e4cc" });
  }

  /** One boss bar (182x5) at (x, y). */
  function bossBar(ctx, x, y, bar) {
    const [fg, bg] = BAR_COLORS[bar.color] || BAR_COLORS.red;
    ctx.fillStyle = "#0c0c0e"; ctx.fillRect(x, y, 182, 5);
    ctx.fillStyle = bg; ctx.fillRect(x + 1, y + 1, 180, 3);
    const w = Math.min(182, Math.floor(bar.progress * 183));
    if (w > 0) {
      ctx.fillStyle = fg; ctx.fillRect(x + 1, y + 1, Math.max(0, Math.min(180, w - 1)), 3);
      ctx.fillStyle = "rgba(255,255,255,.38)"; ctx.fillRect(x + 1, y + 1, Math.max(0, Math.min(180, w - 1)), 1);
    }
    const n = HM.SEGMENTS[bar.style] || 1;
    for (let i = 1; i < n; i++) {
      const nx = x + Math.round((i * 182) / n);
      ctx.fillStyle = "rgba(0,0,0,.62)"; ctx.fillRect(nx, y + 1, 1, 3);
    }
    return w;
  }

  /**
   * Draws scene sc on canvas (sized to the GUI). Returns layout facts used by tests and the status line:
   * {sidebar: {x, y, w, h}, bars: [{x, y, fill}], hiddenBars}
   */
  function draw(canvas, sc, opts) {
    const [W, H] = SIZES[opts.scale] || SIZES[4];
    if (canvas.width !== W || canvas.height !== H) { canvas.width = W; canvas.height = H; }
    const ctx = canvas.getContext("2d");
    ctx.imageSmoothingEnabled = false;
    ctx.drawImage(background(W, H), 0, 0);
    const vals = values(opts.samples, opts.world);
    const facts = { bars: [], hiddenBars: 0, sidebar: null, obfuscated: false };
    survivalHud(ctx, W, H, vals);

    // Action bar: centred, its middle 68 pixels above the bottom, with a shadow.
    if (sc.action != null && sc.action !== "") {
      const r = text(sc.action, true);
      put(ctx, r, Math.floor(W / 2) - Math.floor(r.w / 2), H - 68 - 4);
      facts.action = { y: H - 72, w: r.w };
      facts.obfuscated = facts.obfuscated || r.obf;
    }

    // Boss bars: from y = 12 down, 19 apart, while above a third of the screen.
    let j = 12;
    for (let i = 0; i < sc.bars.length; i++) {
      if (j >= H / 3) { facts.hiddenBars = sc.bars.length - i; break; }
      const b = sc.bars[i], x = Math.floor(W / 2) - 91;
      const fill = bossBar(ctx, x, j, b);
      const r = text(b.text, true);
      put(ctx, r, Math.floor(W / 2) - Math.floor(r.w / 2), j - 9);
      facts.bars.push({ index: b.index, x, y: j, fill });
      facts.obfuscated = facts.obfuscated || r.obf;
      j += 19;
    }

    // Sidebar (Gui.displayScoreboardSidebar): right side, title on a darker strip, lines left-aligned, no numbers, no shadow.
    const sb = sc.sidebar;
    if (sb && sb.lines.length) {
      const tr = text(sb.title, false), lr = sb.lines.map((l) => text(l, false));
      const maxW = Math.max(tr.w, ...lr.map((r) => r.w));
      const n = lr.length, hgt = n * 9, bottom = Math.floor(H / 2) + Math.floor(hgt / 3);
      const left = W - maxW - 3, right = W - 3 + 2, top = bottom - n * 9;
      ctx.fillStyle = "rgba(0,0,0,.4)"; ctx.fillRect(left - 2, top - 10, right - (left - 2), 9);
      ctx.fillStyle = "rgba(0,0,0,.3)"; ctx.fillRect(left - 2, top - 1, right - (left - 2), bottom - (top - 1));
      put(ctx, tr, left + Math.floor(maxW / 2) - Math.floor(tr.w / 2), top - 9);
      lr.forEach((r, k) => put(ctx, r, left, bottom - (n - k) * 9));
      facts.sidebar = { x: left - 2, y: top - 10, w: right - (left - 2), h: bottom - top + 10 };
      facts.obfuscated = facts.obfuscated || tr.obf || lr.some((r) => r.obf);
    }
    return facts;
  }

  window.HudPreview = { EDITABLE, RANKS, values, fill, scene, draw, SIZES, BAR_COLORS, levelTag };
})();
