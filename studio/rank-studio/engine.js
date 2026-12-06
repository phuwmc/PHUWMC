/* Rank Studio engine: the layered texture document, rendering, templates and pack export.
   No UI code here, so it can be tested on its own. */
(function () {
  "use strict";
  const PX = window.PX;
  const uid = () => Math.random().toString(36).slice(2, 10);
  const E = (window.RankEngine = {});
  E.uid = uid;

  /* ---------------- Defaults ---------------- */
  const solid = (c) => ({ type: "solid", dir: "h", colors: [c] });
  const grad = (dir, ...colors) => ({ type: "gradient", dir, colors });
  E.solid = solid; E.grad = grad;
  const noFx = () => ({ outline: { on: false, color: "#101114", diagonal: false }, shadow: { on: false, color: "#00000080", dx: 0, dy: 1 }, highlight: { on: false, strength: 35 } });

  E.layer = function (type, props) {
    const base = { id: uid(), type, name: { pixel: "Pixels", text: "Text", icon: "Icon", frame: "Background" }[type], visible: true, locked: false, opacity: 100, x: 0, y: 0, flow: type === "text" || type === "icon", effects: noFx() };
    if (type === "text") Object.assign(base, { text: "RANK", font: "bold", scale: 1, spacing: 1, fill: solid("#ffffff") });
    if (type === "icon") Object.assign(base, { icon: "star", color: "", outline: true, outlineColor: "#1b1b1f", shade: true, scale: 1 });
    if (type === "frame") Object.assign(base, { style: "rect", fill: solid("#3d7be0"), border: { on: true, color: "#101114", width: 1 }, bevel: false, pattern: { type: "none", color: "#ffffff", opacity: 18 } });
    if (type === "pixel") base.buf = null;
    return deepMerge(base, props || {});
  };
  E.texture = function (name, layers, extra) {
    return Object.assign({ id: uid(), name, kind: "art", char: 0, advance: 1, size: { fit: true, w: 32, h: 9 }, layout: { padX: 3, padY: 1, gap: 2 }, display: { auto: true, height: 9, ascent: 8 }, layers: layers || [] }, extra || {});
  };
  E.space = (name, advance) => ({ id: uid(), name, kind: "space", char: 0, advance: advance == null ? -1 : advance, layers: [], size: { fit: false, w: 1, h: 1 }, layout: {}, display: {} });
  E.newProject = () => ({ format: "phuwmc-rankstudio", version: 1, name: "PHUWMC Ranks", pack: { description: "Rank textures for PHUWMC", font: "phuwmc:ranks", min: 97, max: 97, icon: null, logo: { on: true, png: null } }, textures: [], myIcons: [], selected: null });

  function deepMerge(a, b) {
    for (const k in b) {
      if (b[k] && typeof b[k] === "object" && !Array.isArray(b[k]) && !(b[k] instanceof PX.Buffer) && a[k] && typeof a[k] === "object") deepMerge(a[k], b[k]);
      else a[k] = b[k];
    }
    return a;
  }
  E.deepMerge = deepMerge;

  /* ---------------- Icons (library and uploaded) ---------------- */
  const myIconCache = new Map();
  E.registerMyIcon = function (icon, buf) { myIconCache.set(icon.id, buf); };
  E.iconSource = function (layer) {
    if (String(layer.icon).startsWith("my:")) {
      const b = myIconCache.get(layer.icon.slice(3));
      return b ? b.clone() : new PX.Buffer(8, 8);
    }
    return PX.iconBuffer(layer.icon, { color: layer.color || undefined, outline: layer.outline, outlineColor: layer.outlineColor, shade: layer.shade });
  };
  function scaleBuf(b, s) {
    if (s === 1) return b;
    const o = new PX.Buffer(b.w * s, b.h * s);
    for (let y = 0; y < o.h; y++) for (let x = 0; x < o.w; x++) o.set(x, y, b.get(Math.floor(x / s), Math.floor(y / s)));
    return o;
  }

  /* ---------------- Text with inline :icon: and :texture: tokens ---------------- */
  // Text layers can also show another texture of the open project, e.g. "ADMIN :crown_gold:".
  let current = null;
  const rendering = new Set();
  /** Sets the project whose textures :name: tokens in text layers refer to. */
  E.useProject = function (project) { current = project || null; };
  function textureNamed(name) {
    if (!current) return null;
    const t = current.textures.find((q) => q.name === name && q.kind === "art");
    return t && !rendering.has(t.id) ? t : null;
  }
  function textRuns(text) {
    const out = [], re = /:([a-z0-9_:\-]{1,40}):/g;
    let last = 0, m;
    while ((m = re.exec(text))) {
      const key = m[1];
      if (PX.ICONS[key] || key.startsWith("my:") || textureNamed(key)) { if (m.index > last) out.push({ t: text.slice(last, m.index) }); out.push({ icon: key }); last = re.lastIndex; }
    }
    if (last < text.length) out.push({ t: text.slice(last) });
    return out;
  }
  function textBuffer(layer) {
    const runs = textRuns(layer.text || ""), s = layer.scale || 1, gap = (layer.spacing == null ? 1 : layer.spacing) * s;
    const parts = runs.map((r) => {
      if (r.icon && !PX.ICONS[r.icon] && !r.icon.startsWith("my:")) { const t = textureNamed(r.icon); return { buf: scaleBuf(t ? E.render(t).buf : new PX.Buffer(1, 1), s) }; }
      if (r.icon) return { buf: scaleBuf(E.iconSource({ icon: r.icon, outline: false, shade: true, color: "" }), s) };
      const m = PX.measureText(r.t, { font: layer.font, scale: s, spacing: layer.spacing });
      return { text: r.t, w: m.w, h: m.h };
    });
    const lineH = Math.max(1, ...parts.map((p) => (p.buf ? p.buf.h : p.h)));
    const w = Math.max(1, parts.reduce((a, p) => a + (p.buf ? p.buf.w : p.w), 0) + gap * Math.max(0, parts.length - 1));
    const out = new PX.Buffer(w, lineH);
    let x = 0;
    for (const p of parts) {
      if (p.buf) { out.draw(p.buf, x, Math.floor((lineH - p.buf.h) / 2)); x += p.buf.w + gap; continue; }
      const tmp = new PX.Buffer(Math.max(1, p.w), p.h);
      PX.drawText(tmp, p.text, 0, 0, { font: layer.font, scale: s, spacing: layer.spacing, fill: { type: "solid", colors: ["#ffffff"] } });
      // The fill is measured across the whole layer, so gradients flow over icons and words alike.
      for (let yy = 0; yy < tmp.h; yy++) for (let xx = 0; xx < tmp.w; xx++) {
        if (!tmp.alpha(xx, yy)) continue;
        const ty = yy + Math.floor((lineH - p.h) / 2);
        out.set(x + xx, ty, PX.fillAt(layer.fill, x + xx, ty, w, lineH));
      }
      x += p.w + gap;
    }
    return out;
  }

  /* ---------------- Effects ---------------- */
  function effectMargin(fx) {
    const m = { l: 0, t: 0, r: 0, b: 0 };
    if (fx.outline.on) { m.l++; m.t++; m.r++; m.b++; }
    if (fx.shadow.on) { m.r += Math.max(0, fx.shadow.dx); m.b += Math.max(0, fx.shadow.dy); m.l += Math.max(0, -fx.shadow.dx); m.t += Math.max(0, -fx.shadow.dy); }
    return m;
  }
  E.applyEffects = function (buf, fx) {
    const m = effectMargin(fx);
    let b = m.l || m.t || m.r || m.b ? buf.resized(buf.w + m.l + m.r, buf.h + m.t + m.b, m.l, m.t) : buf.clone();
    if (fx.highlight.on) b = PX.highlight(b, [255, 255, 255, 255], (fx.highlight.strength || 35) / 100);
    if (fx.outline.on) b = PX.outline(b, PX.rgba(fx.outline.color), fx.outline.diagonal);
    if (fx.shadow.on) b = PX.shadow(b, PX.rgba(fx.shadow.color), fx.shadow.dx | 0, fx.shadow.dy | 0);
    return { buf: b, ox: m.l, oy: m.t };
  };

  /** The layer's pixels (text/icon only) with effects, plus where its content starts. */
  E.contentOf = function (layer) {
    let raw = layer.type === "text" ? textBuffer(layer) : scaleBuf(E.iconSource(layer), layer.scale || 1);
    return E.applyEffects(raw, layer.effects);
  };

  /* ---------------- Frames (procedural backgrounds) ---------------- */
  E.FRAME_STYLES = [["rect", "Rectangle"], ["rounded", "Rounded"], ["pill", "Pill"], ["chamfer", "Cut corners"], ["banner", "Banner"], ["tag", "Tag"], ["arrow", "Arrow"], ["shield", "Plaque"]];
  E.PATTERNS = [["none", "None"], ["stripes", "Stripes"], ["dots", "Dots"], ["checker", "Checker"], ["scanlines", "Scanlines"], ["shine", "Top shine"], ["sparkle", "Sparkles"]];
  function inFrame(style, x, y, w, h) {
    const mid = (h - 1) / 2;
    switch (style) {
      case "rounded": return !((x === 0 || x === w - 1) && (y === 0 || y === h - 1));
      case "pill": {
        const r = h / 2;
        if (w < h) return true;
        const cx = x < r ? r : x > w - r ? w - r : x + 0.5;
        return (x + 0.5 - cx) ** 2 + (y + 0.5 - r) ** 2 <= r * r + 0.3;
      }
      case "chamfer": { const c = Math.max(1, Math.min(3, Math.floor(h / 3))); return x + y >= c && w - 1 - x + y >= c && x + (h - 1 - y) >= c && w - 1 - x + (h - 1 - y) >= c; }
      case "banner": { const d = Math.max(1, Math.min(3, Math.floor(h / 3))); const k = d * (1 - Math.abs(y - mid) / Math.max(1, mid)); return x >= k - 0.01 && w - 1 - x >= k - 0.01; }
      case "tag": return x >= Math.abs(y - mid) - 0.01;
      case "arrow": return w - 1 - x >= Math.abs(y - mid) - 0.01;
      case "shield": return !((y === h - 1) && (x < 2 || x > w - 3)) && !((x === 0 || x === w - 1) && (y === 0 || y === h - 1));
      default: return true;
    }
  }
  function frameBuffer(layer, w, h) {
    const b = new PX.Buffer(w, h), inside = (x, y) => x >= 0 && y >= 0 && x < w && y < h && inFrame(layer.style, x, y, w, h);
    const bw = layer.border && layer.border.on ? Math.max(1, Math.min(3, layer.border.width | 0)) : 0;
    const edgeDist = (x, y) => { for (let d = 1; d <= 3; d++) if (!inside(x - d, y) || !inside(x + d, y) || !inside(x, y - d) || !inside(x, y + d)) return d; return 9; };
    const pat = layer.pattern || { type: "none" }, pc = PX.rgba(pat.color || "#ffffff"), pa = (pat.opacity == null ? 18 : pat.opacity) / 100;
    for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
      if (!inside(x, y)) continue;
      const d = edgeDist(x, y);
      if (d <= bw) { b.set(x, y, PX.rgba(layer.border.color)); continue; }
      let c = PX.fillAt(layer.fill, x, y, w, h);
      if (layer.bevel) { if (!inside(x, y - 1 - bw) || !inside(x - 1 - bw, y)) c = PX.lighten(c, 0.28); else if (!inside(x, y + 1 + bw) || !inside(x + 1 + bw, y)) c = PX.darken(c, 0.25); }
      b.set(x, y, c);
      let hit = false;
      switch (pat.type) {
        case "stripes": hit = (x + y) % 4 < 2; break;
        case "dots": hit = x % 3 === 1 && y % 3 === 1; break;
        case "checker": hit = (x + y) % 2 === 0; break;
        case "scanlines": hit = y % 2 === 0; break;
        case "shine": hit = y < h / 2; break;
        case "sparkle": hit = ((x * 7 + y * 13) % 17 === 0); break;
      }
      if (hit) b.blend(x, y, [pc[0], pc[1], pc[2], 255], pa);
    }
    return b;
  }

  /* ---------------- Layout and rendering ---------------- */
  /** Works out the canvas size and where each text/icon layer sits. */
  E.layout = function (tex) {
    const lay = tex.layout || { padX: 3, padY: 1, gap: 2 };
    const contents = new Map();
    for (const l of tex.layers) if ((l.type === "text" || l.type === "icon") && l.visible) contents.set(l.id, E.contentOf(l));
    const flow = tex.layers.filter((l) => contents.has(l.id) && l.flow);
    const border = Math.max(0, ...tex.layers.filter((l) => l.type === "frame" && l.visible && l.border && l.border.on).map((l) => l.border.width | 0), 0);
    const flowW = flow.reduce((a, l) => a + contents.get(l.id).buf.w, 0) + (lay.gap | 0) * Math.max(0, flow.length - 1);
    const flowH = Math.max(0, ...flow.map((l) => contents.get(l.id).buf.h));
    let w, h;
    if (tex.size.fit) {
      w = Math.max(1, flowW + 2 * (lay.padX | 0) + 2 * border);
      h = Math.max(1, flowH + 2 * (lay.padY | 0) + 2 * border);
      tex.size.w = w; tex.size.h = h;
    } else { w = Math.max(1, tex.size.w | 0); h = Math.max(1, tex.size.h | 0); }
    const pos = new Map();
    let x = Math.round((w - flowW) / 2);
    for (const l of flow) {
      const c = contents.get(l.id);
      pos.set(l.id, { x: x + (l.x | 0), y: Math.round((h - c.buf.h) / 2) + (l.y | 0) });
      x += c.buf.w + (lay.gap | 0);
    }
    for (const [id, c] of contents) if (!pos.has(id)) { const l = tex.layers.find((q) => q.id === id); pos.set(id, { x: l.x | 0, y: l.y | 0 }); }
    return { w, h, contents, pos };
  };

  /** Renders every layer; returns the final image and each layer's own pixels (for the editor). */
  E.render = function (tex) {
    rendering.add(tex.id);
    try { return renderTexture(tex); } finally { rendering.delete(tex.id); }
  };
  function renderTexture(tex) {
    const L = E.layout(tex), out = new PX.Buffer(L.w, L.h), parts = [];
    for (const l of tex.layers) {
      if (l.type === "pixel") {
        if (!l.buf || l.buf.w !== L.w || l.buf.h !== L.h) l.buf = l.buf ? l.buf.resized(L.w, L.h, 0, 0) : new PX.Buffer(L.w, L.h);
      }
      if (!l.visible) { parts.push({ layer: l, buf: null }); continue; }
      let b, x = 0, y = 0;
      if (l.type === "frame") b = frameBuffer(l, L.w, L.h);
      else if (l.type === "pixel") { const fx = l.effects; b = fx.outline.on || fx.shadow.on || fx.highlight.on ? E.applyEffects(l.buf, fx).buf.crop({ x: effectMargin(fx).l, y: effectMargin(fx).t, w: L.w, h: L.h }) : l.buf; }
      else { const c = L.contents.get(l.id); b = c.buf; const p = L.pos.get(l.id); x = p.x; y = p.y; }
      out.draw(b, x, y, (l.opacity == null ? 100 : l.opacity) / 100);
      parts.push({ layer: l, buf: b, x, y });
    }
    return { buf: out, w: L.w, h: L.h, parts };
  }

  /** Auto display size: 1:1 pixels, vertically centred on the text line. */
  E.displayOf = function (tex, h) {
    if (tex.display && !tex.display.auto) return { height: tex.display.height | 0 || h, ascent: tex.display.ascent | 0 };
    return { height: h, ascent: Math.min(h, Math.max(1, Math.round(h / 2 + 3.5))) };
  };

  /* ---------------- Templates ---------------- */
  const T = (id, name, desc, build) => ({ id, name, desc, build });
  const fx = (o) => deepMerge(noFx(), o || {});
  const txt = (text, fill, o) => E.layer("text", Object.assign({ name: "Rank text", text, fill }, o || {}));
  const icon = (key, o) => E.layer("icon", Object.assign({ name: "Icon", icon: key }, o || {}));
  const frame = (o) => E.layer("frame", Object.assign({ name: "Background" }, o || {}));
  E.TEMPLATES = [
    T("classic", "Classic", "Solid plate with a drop shadow", (t, c) => [frame({ fill: solid(c || "#3d7be0"), border: { on: true, color: "#0f1420", width: 1 } }), txt(t, solid("#ffffff"), { effects: fx({ shadow: { on: true, color: "#00000070", dx: 0, dy: 1 } }) })]),
    T("medieval", "Medieval", "Parchment banner with a sword", (t) => [frame({ style: "banner", fill: grad("v", "#f3e2b0", "#c9a25f"), border: { on: true, color: "#4a2c12", width: 1 }, pattern: { type: "none" } }), icon("sword", { outlineColor: "#3b220d" }), txt(t, solid("#3b220d"), { font: "standard" })]),
    T("fantasy", "Fantasy", "Magic gradient with a crystal", (t) => [frame({ style: "chamfer", fill: grad("h", "#8e4bff", "#ff5fb7"), border: { on: true, color: "#2a0d40", width: 1 }, pattern: { type: "sparkle", color: "#ffffff", opacity: 35 } }), icon("crystal", { color: "#b8f3ff", outlineColor: "#2a0d40" }), txt(t, solid("#ffffff"), { effects: fx({ outline: { on: true, color: "#3a1060" } }) })]),
    T("rpg", "RPG", "Bevelled steel plate with a shield", (t) => [frame({ style: "shield", bevel: true, fill: grad("v", "#6e93ba", "#2f4a6b"), border: { on: true, color: "#10182a", width: 1 } }), icon("shield", { color: "#d9443a", outlineColor: "#10182a" }), txt(t, solid("#f0f4ff"), { effects: fx({ shadow: { on: true, color: "#0b1220a0", dx: 1, dy: 1 } }) })]),
    T("neon", "Neon", "Dark sign with glowing letters", (t) => [frame({ style: "rounded", fill: solid("#120a1e"), border: { on: true, color: "#ff3df2", width: 1 }, pattern: { type: "scanlines", color: "#ffffff", opacity: 6 } }), icon("lightning", { color: "#3df5ff", outline: false }), txt(t, grad("h", "#3df5ff", "#ff3df2"), { effects: fx({ outline: { on: true, color: "#3a0a4a" } }) })]),
    T("royal", "Royal", "Purple and gold with a crown", (t) => [frame({ style: "pill", fill: grad("v", "#7a3cf0", "#3a138a"), border: { on: true, color: "#f5c542", width: 1 } }), icon("crown", { outlineColor: "#3a138a" }), txt(t, grad("v", "#fff6c4", "#f5c542"), { effects: fx({ shadow: { on: true, color: "#1e0848c0", dx: 0, dy: 1 } }) })]),
    T("crystal", "Crystal", "Icy glass with a gem", (t) => [frame({ style: "chamfer", fill: grad("v", "#e4fcff", "#6fd3f0"), border: { on: true, color: "#1d5f86", width: 1 }, pattern: { type: "shine", color: "#ffffff", opacity: 30 } }), icon("gem", { color: "#2ec5e6", outlineColor: "#1d5f86" }), txt(t, solid("#0d3b57"))]),
    T("fire", "Fire", "Hot gradient with a flame", (t) => [frame({ fill: grad("v", "#ffd04a", "#ff6a1a", "#c8141a"), border: { on: true, color: "#4a0a05", width: 1 } }), icon("flame", { outlineColor: "#4a0a05" }), txt(t, grad("v", "#ffffff", "#ffe08a"), { effects: fx({ outline: { on: true, color: "#6a0f05" } }) })]),
    T("ice", "Ice", "Frosted plate with a snowflake", (t) => [frame({ style: "rounded", fill: grad("v", "#f4fbff", "#9fd8ff"), border: { on: true, color: "#3a7bb8", width: 1 }, pattern: { type: "dots", color: "#ffffff", opacity: 55 } }), icon("snowflake", { color: "#ffffff", outlineColor: "#3a7bb8" }), txt(t, solid("#1e4f8a"))]),
    T("minimal", "Minimalist", "Just coloured letters", (t, c) => [icon("dot", { color: c || "#ff5a75", outline: false }), txt(t, solid("#e9ebf0"), { font: "standard" })]),
    T("pill", "Pill", "Flat rounded label", (t, c) => [frame({ style: "pill", fill: solid(c || "#4a8fe8"), border: { on: false, color: "#000000", width: 1 } }), txt(t, solid("#ffffff"))]),
    T("tag", "Tag", "Price-tag shape with a coin", (t) => [frame({ style: "tag", fill: grad("h", "#2dd4a3", "#0f9b7a"), border: { on: true, color: "#063b2e", width: 1 } }), icon("coin", { outlineColor: "#063b2e" }), txt(t, solid("#ffffff"), { effects: fx({ shadow: { on: true, color: "#06302680", dx: 0, dy: 1 } }) })]),
    T("arrow", "Arrow", "Points at the player name", (t, c) => [frame({ style: "arrow", fill: grad("h", c || "#ff5f6d", "#ffc371"), border: { on: true, color: "#3d0c11", width: 1 } }), txt(t, solid("#ffffff"), { effects: fx({ shadow: { on: true, color: "#00000060", dx: 0, dy: 1 } }) })]),
    T("outline", "Outlined text", "Gradient letters with an outline, no background", (t) => [txt(t, grad("h", "#ff5a75", "#ed1c43"), { effects: fx({ outline: { on: true, color: "#0b0c10" } }) })]),
  ];
  E.fromTemplate = function (templateId, name, text, color) {
    const t = E.TEMPLATES.find((x) => x.id === templateId) || E.TEMPLATES[0];
    const layers = t.build(text, color);
    // Vertical padding stays small so ranks sit close to the 9px text line (icons and outlines already add height).
    const bare = t.id === "outline" || t.id === "minimal";
    const tex = E.texture(name, layers, { layout: { padX: bare ? 0 : 3, padY: bare || t.id !== "pill" ? 0 : 1, gap: 2 } });
    if (["tag", "arrow", "banner", "medieval"].includes(t.id)) tex.layout.padX = 5;
    tex.template = t.id;
    return tex;
  };

  /* ---------------- Characters ---------------- */
  // Textures use the Private Use Area U+E000-U+F8FF. Each texture without a character gets the
  // lowest free one, so characters never collide inside a project.
  E.PUA_FIRST = 0xe000; E.PUA_LAST = 0xf8ff;
  E.assignChars = function (project, avoid) {
    const used = new Set(project.textures.filter((t) => t.char).map((t) => t.char));
    if (avoid) for (const c of avoid) used.add(c);
    let next = E.PUA_FIRST;
    for (const t of project.textures) if (!t.char) {
      while (used.has(next)) next++;
      if (next > E.PUA_LAST) throw new Error("No free private-use characters are left (U+E000-U+F8FF).");
      t.char = next; used.add(next);
    }
  };
  /** A texture name that follows the pack rules (a-z, 0-9, _ and -) and isn't used yet: name, name_2, name_3... */
  E.uniqueName = function (project, base) {
    base = String(base || "glyph").toLowerCase().replace(/[^a-z0-9_-]/g, "_").replace(/_+/g, "_").replace(/^_|_$/g, "").slice(0, 28) || "glyph";
    let n = base, i = 2;
    while (project.textures.some((t) => t.name === n)) n = base + "_" + i++;
    return n;
  };
  /**
   * Adds a pixel glyph as a new texture: one "pixel" layer, fixed size, fixed in-game height.
   * g: {name, buffer: PX.Buffer, height, ascent, preset}. The character comes from assignChars.
   */
  E.addGlyphTexture = function (project, g) {
    const buf = g.buffer.clone(), h = g.height || buf.h;
    const tex = E.texture(E.uniqueName(project, g.name), [E.layer("pixel", { name: g.layerName || "Glyph", buf })], {
      size: { fit: false, w: buf.w, h: buf.h }, layout: { padX: 0, padY: 0, gap: 0 },
      display: { auto: false, height: h, ascent: g.ascent == null ? Math.min(h, 7) : g.ascent },
    });
    if (g.preset) tex.preset = g.preset;
    project.textures.push(tex);
    E.assignChars(project);
    return tex;
  };
  /** Gives the textures with the listed characters new free characters (also avoiding `avoid`). Returns [{name, from, to}]. */
  E.reassignChars = function (project, chars, avoid) {
    const clash = new Set(chars), changes = [], moved = project.textures.filter((t) => clash.has(t.char));
    moved.forEach((t) => { changes.push({ name: t.name, from: t.char }); t.char = 0; });
    E.assignChars(project, new Set([...(avoid || []), ...clash]));
    changes.forEach((c, i) => (c.to = moved[i].char));
    return changes;
  };
  E.hex4 = (n) => (n || 0).toString(16).toUpperCase().padStart(4, "0");

  /* ---------------- Save / open projects ---------------- */
  E.serialize = function (project) {
    const strip = (o) => JSON.parse(JSON.stringify(o, (k, v) => (v instanceof PX.Buffer ? undefined : v)));
    const out = strip(Object.assign({}, project, { textures: undefined }));
    out.textures = project.textures.map((t) => {
      const c = strip(Object.assign({}, t, { layers: undefined }));
      c.layers = t.layers.map((l) => { const s = strip(l); if (l.type === "pixel" && l.buf) s.png = l.buf.toDataURL(); return s; });
      return c;
    });
    out.savedAt = new Date().toISOString();
    return out;
  };
  E.deserialize = async function (data) {
    if (!data || data.format !== "phuwmc-rankstudio") throw new Error("This is not a Rank Studio project.");
    const p = Object.assign(E.newProject(), data);
    p.pack = Object.assign(E.newProject().pack, data.pack || {});
    p.myIcons = data.myIcons || [];
    for (const ic of p.myIcons) { try { E.registerMyIcon(ic, await PX.bufferFromDataURL(ic.png)); } catch (e) { /* skip broken icon */ } }
    p.textures = [];
    for (const t of data.textures || []) {
      const tex = Object.assign(E.texture(t.name), t);
      tex.layers = [];
      for (const l of t.layers || []) {
        const layer = deepMerge(E.layer(l.type), l);
        if (l.type === "pixel") { layer.buf = l.png ? await PX.bufferFromDataURL(l.png) : null; delete layer.png; }
        tex.layers.push(layer);
      }
      p.textures.push(tex);
    }
    return p;
  };

  /* ---------------- Resource pack export ---------------- */
  const json = (o) => JSON.stringify(o, null, 2).replace(/[\u007f-￿]/g, (c) => "\\u" + c.charCodeAt(0).toString(16).padStart(4, "0"));
  const pngBytes = (buf) => new Promise((res) => buf.toCanvas().toBlob((b) => b.arrayBuffer().then((a) => res(new Uint8Array(a))), "image/png"));

  E.problems = function (project) {
    const p = [], names = new Set(), chars = new Set();
    if (!project.textures.length) p.push("Add at least one texture.");
    if (!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/.test(project.pack.font)) p.push("The font id must look like phuwmc:ranks.");
    for (const t of project.textures) {
      if (!/^[a-z0-9_-]{1,32}$/.test(t.name)) p.push(`"${t.name}" is not a valid name (a-z, 0-9, - and _).`);
      if (names.has(t.name)) p.push(`Two textures are called "${t.name}".`);
      if (chars.has(t.char)) p.push(`Two textures use U+${E.hex4(t.char)}.`);
      names.add(t.name); chars.add(t.char);
      if (t.kind === "art") { const d = E.displayOf(t, E.render(t).h); if (d.ascent > d.height) p.push(`"${t.name}": ascent is larger than height.`); }
    }
    return p;
  };

  /** The logo glyphs the PHUWMC plugin uses: name, height, ascent (as its resourcepack.yml defaults). */
  E.LOGO_GLYPHS = [["logo", 32, 8], ["logo_hud", 24, 16]];

  E.buildPack = async function (project) {
    E.useProject(project);
    E.assignChars(project);
    const [ns, path] = project.pack.font.split(":");
    const files = [], providers = [], spaces = {}, manifest = [];
    files.push({ name: "pack.mcmeta", data: json({ pack: { min_format: project.pack.min | 0, max_format: project.pack.max | 0, description: project.pack.description } }) });
    let iconBytes = null;
    if (project.pack.icon) iconBytes = new Uint8Array(await (await fetch(project.pack.icon)).arrayBuffer());
    for (const t of project.textures) {
      const ch = String.fromCharCode(t.char);
      if (t.kind === "space") { spaces[ch] = t.advance | 0; manifest.push({ name: t.name, char: ch, type: "space", advance: t.advance | 0 }); continue; }
      const r = E.render(t), d = E.displayOf(t, r.h);
      files.push({ name: `assets/${ns}/textures/font/${t.name}.png`, data: await pngBytes(r.buf) });
      providers.push({ type: "bitmap", file: `${ns}:font/${t.name}.png`, height: d.height, ascent: d.ascent, chars: [ch] });
      manifest.push({ name: t.name, char: ch, type: "image", height: d.height, ascent: d.ascent, width: r.w });
      if (!iconBytes) {
        const icon = new PX.Buffer(64, 64), sc = Math.max(1, Math.floor(Math.min(56 / r.w, 56 / r.h)));
        for (let y = 0; y < 64; y++) for (let x = 0; x < 64; x++) icon.set(x, y, PX.fillAt(grad("d", "#262a33", "#101217"), x, y, 64, 64));
        const big = new PX.Buffer(r.w * sc, r.h * sc);
        for (let y = 0; y < big.h; y++) for (let x = 0; x < big.w; x++) big.set(x, y, r.buf.get(Math.floor(x / sc), Math.floor(y / sc)));
        icon.draw(big, Math.round((64 - big.w) / 2), Math.round((64 - big.h) / 2));
        iconBytes = await pngBytes(icon);
      }
    }
    // The server logo, for %logo% (tab list) and %logo_hud% (sidebar title) in the PHUWMC plugin.
    // Two sizes of one image; a texture of the project with the same name wins.
    const logo = Object.assign({ on: true, png: null }, project.pack.logo || {});
    if (logo.on) {
      const src = logo.png || window.PHUWMC_LOGO_PNG;
      const bytes = new Uint8Array(await (await fetch(src)).arrayBuffer());
      let w = 64, h = 64;
      try { const bmp = await createImageBitmap(new Blob([bytes], { type: "image/png" })); w = bmp.width; h = bmp.height; } catch (e) { /* keep 64x64 */ }
      const used = new Set(project.textures.map((t) => t.char));
      let next = 0xE8FF;
      let added = false;
      for (const [name, height, ascent] of E.LOGO_GLYPHS) {
        if (project.textures.some((t) => t.name === name)) continue;
        while (used.has(next)) next--;
        const ch = String.fromCharCode(next); used.add(next);
        providers.push({ type: "bitmap", file: `${ns}:font/phuwmc_logo.png`, height, ascent, chars: [ch] });
        manifest.push({ name, char: ch, type: "image", height, ascent, width: Math.round(w * height / h), "added-by": "Rank Studio (server logo)" });
        added = true;
      }
      if (added) files.push({ name: `assets/${ns}/textures/font/phuwmc_logo.png`, data: bytes });
    }
    if (iconBytes) files.push({ name: "pack.png", data: iconBytes });
    if (Object.keys(spaces).length) providers.push({ type: "space", advances: spaces });
    files.push({ name: `assets/${ns}/font/${path}.json`, data: json({ providers }) });
    // Read by the PHUWMC plugin: glyph names -> characters.
    files.push({ name: "phuwmc-glyphs.json", data: json({ generator: "PHUWMC Creator Studio - Rank Studio", version: 1, name: project.name, font: project.pack.font, glyphs: manifest }) });
    // The full editable project, so the pack can be reopened in Rank Studio. Minecraft ignores it.
    files.push({ name: "phuwmc-rankstudio.json", data: JSON.stringify(E.serialize(project)) });
    return window.ZIP.zip(files);
  };

  /* ---------------- Import packs (Rank Studio or the classic generator) ---------------- */
  const OLD_ICONS = { square: "square", heart: "heart", star: "star", crown: "crown", sword: "sword", diamond: "diamond", check: "check", flame: "flame", shield: "shield" };
  E.importPack = async function (arrayBuffer) {
    const files = await window.ZIP.unzip(arrayBuffer), dec = new TextDecoder();
    if (files["phuwmc-rankstudio.json"]) return E.deserialize(JSON.parse(dec.decode(files["phuwmc-rankstudio.json"])));
    const man = files["phuwmc-glyphs.json"];
    if (!man) throw new Error("This pack has no phuwmc-glyphs.json, so it wasn't made by a PHUWMC tool.");
    const m = JSON.parse(dec.decode(man)), [ns] = (m.font || "phuwmc:ranks").split(":"), p = E.newProject();
    p.name = m.name || p.name; p.pack.font = m.font || p.pack.font;
    if (files["pack.mcmeta"]) { const meta = JSON.parse(dec.decode(files["pack.mcmeta"])).pack || {}; p.pack.description = meta.description || p.pack.description; p.pack.min = meta.min_format || 97; p.pack.max = meta.max_format || 97; }
    for (const g of m.glyphs || []) {
      const char = g.char.charCodeAt(0);
      if (g.type === "space") { const s = E.space(g.name, g.advance); s.char = char; p.textures.push(s); continue; }
      let tex;
      if (g.badge) {
        // A badge from the classic generator becomes editable layers.
        const b = g.badge, layers = [frame({ fill: b.bg1 === b.bg2 ? solid(b.bg1) : grad("h", b.bg1, b.bg2), border: { on: !!b.border, color: b.borderColor || "#000000", width: 1 } })];
        if (b.icon && b.icon !== "none") layers.push(icon(OLD_ICONS[b.icon] || "square", { color: b.iconColor, outline: false }));
        layers.push(txt(b.text, solid(b.fg), { font: b.bold ? "bold" : "standard", effects: fx({ shadow: { on: !!b.shadow, color: "#00000070", dx: 1, dy: 1 } }) }));
        tex = E.texture(g.name, layers, { layout: { padX: b.padX | 0, padY: b.padY | 0, gap: 2 } });
      } else if (g.symbol) {
        tex = E.texture(g.name, [icon(OLD_ICONS[g.symbol.shape] || "star", { color: g.symbol.color, outline: false })], { layout: { padX: 0, padY: 0, gap: 0 } });
      } else {
        const png = files[`assets/${ns}/textures/font/${g.name}.png`];
        if (!png) continue;
        const buf = await PX.bufferFromDataURL(URL.createObjectURL(new Blob([png], { type: "image/png" })));
        tex = E.texture(g.name, [E.layer("pixel", { name: "Imported", buf })], { size: { fit: false, w: buf.w, h: buf.h } });
      }
      tex.char = char;
      if (g.height) tex.display = { auto: false, height: g.height, ascent: g.ascent == null ? 8 : g.ascent };
      p.textures.push(tex);
    }
    return p;
  };

  E.sampleProject = function () {
    const p = E.newProject();
    p.textures.push(E.fromTemplate("fire", "admin", "ADMIN"));
    p.textures.push(E.fromTemplate("crystal", "mod", "MOD"));
    p.textures.push(E.fromTemplate("royal", "patron", "PATRON"));
    p.textures.push(E.fromTemplate("classic", "helper", "Helper", "#1d6fe0"));
    const heart = E.texture("heart", [icon("heart")], { layout: { padX: 0, padY: 0, gap: 0 } });
    p.textures.push(heart);
    p.textures.push(E.space("gap", -1));
    E.assignChars(p);
    p.selected = p.textures[0].id;
    return p;
  };
})();
