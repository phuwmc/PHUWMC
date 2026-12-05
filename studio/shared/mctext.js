/* PHUWMC Creator Studio - draws Minecraft-style text (MiniMessage, & codes, glyphs) into pixels.
   Used by the Hologram Animator preview. It is a close preview, not Minecraft's exact font:
   letters use the Studio's 5x7 pixel font on Minecraft's 1 pixel = 1/40 block grid.

   MCText.render(text, opts) -> {canvas, w, h} where w and h are in Minecraft text pixels.
   opts: {lineWidth, background: "default"|"none"|"#RRGGBB"|"#AARRGGBB", shadow, alignment, opacity (0-255),
          glyphs: {name: {img, height, ascent, char}}, placeholders: {key: value}} */
(function () {
  "use strict";
  const PX = window.PX;
  const NAMED = {
    black: "#000000", dark_blue: "#0000aa", dark_green: "#00aa00", dark_aqua: "#00aaaa", dark_red: "#aa0000",
    dark_purple: "#aa00aa", gold: "#ffaa00", gray: "#aaaaaa", grey: "#aaaaaa", dark_gray: "#555555", dark_grey: "#555555",
    blue: "#5555ff", green: "#55ff55", aqua: "#55ffff", red: "#ff5555", light_purple: "#ff55ff", yellow: "#ffff55", white: "#ffffff",
  };
  // PHUWMC branding.yml tags (the plugin's defaults): <primary>, <accent>, <brand>...
  const PALETTE = {
    primary: "#ed1c43", "primary-dark": "#b3122f", "primary-light": "#ff5a75", highlight: "#ffb3c1",
    background: "#15171d", surface: "#252934", text: "#e8e8e8", muted: "#9aa0ae", accent: "#f5b841",
    success: "#3ddc84", info: "#4fc3f7", error: "#ff5555",
  };
  for (const k in PALETTE) { NAMED[k] = PALETTE[k]; NAMED[k.replace("-", "_")] = PALETTE[k]; }
  const BRAND_GRADIENTS = { brand: ["#ed1c43", "#ff6f8a", "#ed1c43"], prestige: ["#f5b841", "#ffe08a", "#f5b841"] };
  function expandBrand(text) {
    return text
      .replace(/<(brand|prestige)(:-?[0-9]*\.?[0-9]+)?>/gi, (m, n, ph) => "<gradient:" + BRAND_GRADIENTS[n.toLowerCase()].join(":") + (ph || "") + ">")
      .replace(/<\/(brand|prestige)>/gi, "</gradient>");
  }
  const LEGACY = "0123456789abcdef".split("");
  const LEGACY_HEX = ["#000000", "#0000aa", "#00aa00", "#00aaaa", "#aa0000", "#aa00aa", "#ffaa00", "#aaaaaa", "#555555", "#5555ff", "#55ff55", "#55ffff", "#ff5555", "#ff55ff", "#ffff55", "#ffffff"];
  const DECOS = { bold: "bold", b: "bold", italic: "italic", i: "italic", em: "italic", underlined: "underlined", u: "underlined", strikethrough: "strikethrough", st: "strikethrough", obfuscated: "obfuscated", obf: "obfuscated" };
  const IGNORED = /^(hover|click|insert|insertion|font|lang|tr|translate|key|sel|selector|score|nbt|data|transition|pride)\b/;

  function colorOf(v) {
    if (!v) return null;
    v = v.toLowerCase();
    if (NAMED[v]) return NAMED[v];
    if (/^#[0-9a-f]{6}$/.test(v)) return v;
    if (/^#[0-9a-f]{3}$/.test(v)) return "#" + v[1] + v[1] + v[2] + v[2] + v[3] + v[3];
    return null;
  }
  const rgb = (hex) => [parseInt(hex.slice(1, 3), 16), parseInt(hex.slice(3, 5), 16), parseInt(hex.slice(5, 7), 16)];
  const toHex = (c) => "#" + c.map((v) => Math.round(Math.max(0, Math.min(255, v))).toString(16).padStart(2, "0")).join("");
  function lerpStops(stops, t) {
    if (stops.length === 1) return stops[0];
    const f = Math.max(0, Math.min(1, t)) * (stops.length - 1), j = Math.min(stops.length - 2, Math.floor(f)), k = f - j;
    const a = rgb(stops[j]), b = rgb(stops[j + 1]);
    return toHex(a.map((v, i) => v + (b[i] - v) * k));
  }
  function hsv(h) {
    const f = (n) => { const k = (n + h * 6) % 6; return 255 * (1 - Math.max(0, Math.min(k, 4 - k, 1))); };
    return toHex([f(5), f(3), f(1)]);
  }

  /** Converts & and § codes into MiniMessage so one parser handles both. */
  function legacyToMini(s) {
    return s
      .replace(/[&§]#([0-9a-fA-F]{6})/g, "<#$1>")
      .replace(/[&§]x([&§][0-9a-fA-F]){6}/g, (m) => "<#" + m.replace(/[&§x]/g, "").slice(0, 6) + ">")
      .replace(/[&§]([0-9a-fk-orA-FK-OR])/g, (m, c) => {
        c = c.toLowerCase();
        const i = LEGACY.indexOf(c);
        if (i >= 0) return "<reset><color:" + LEGACY_HEX[i] + ">";
        return { k: "<obfuscated>", l: "<bold>", m: "<strikethrough>", n: "<underlined>", o: "<italic>", r: "<reset>" }[c];
      });
  }

  /** Splits a tag's body at ":" outside quotes and removes the quotes: click:open_url:'https://x' -> [click, open_url, https://x]. */
  function splitArgs(body) {
    const parts = [];
    let cur = "", q = null;
    for (let i = 0; i < body.length; i++) {
      const c = body[i];
      if (q) {
        if (c === "\\" && (body[i + 1] === q || body[i + 1] === "\\")) { cur += body[++i]; continue; }
        if (c === q) { q = null; continue; }
        cur += c;
      } else if ((c === "'" || c === '"') && cur === "") q = c;
      else if (c === ":") { parts.push(cur); cur = ""; }
      else cur += c;
    }
    parts.push(cur);
    return parts;
  }

  /**
   * Parses text into characters with styles. Returns [{ch, color, bold, italic, underlined, strikethrough, obfuscated, glyph,
   * click: {action, value}, hover: {action, value}}] where ch "\n" is a line break. Characters inside the same <click> or
   * <hover> share the same click/hover object. The array's unknownTags lists tags that were kept as text.
   */
  function parse(text, glyphs) {
    glyphs = glyphs || {};
    text = expandBrand(legacyToMini(String(text || "")));
    // :name: shortcodes for known glyphs
    text = text.replace(/:([a-z0-9_-]+):/gi, (m, n) => (glyphs[n.toLowerCase()] ? "<glyph:" + n.toLowerCase() + ">" : m));
    const out = [];
    out.unknownTags = [];
    const stack = [{ tag: "root", color: "#ffffff" }];
    const gradients = []; // open gradient/rainbow ranges
    const style = () => {
      const s = { color: "#ffffff" };
      for (const f of stack) {
        if (f.color) s.color = f.color;
        if (f.deco) s[f.deco] = f.value;
        if (f.click) s.click = f.click;
        if (f.hover) s.hover = f.hover;
      }
      return s;
    };
    // A tag may hold quoted arguments with < > inside: <hover:show_text:'<gray>Hi'>.
    const re = /\\([<\\])|<((?:[^<>'"]|'[^']*'|"[^"]*")*)>|([\s\S])/g;
    let m;
    while ((m = re.exec(text))) {
      if (m[1]) { out.push(Object.assign({ ch: m[1] }, style())); continue; }
      if (m[3] != null) { out.push(Object.assign({ ch: m[3] }, style())); continue; }
      const raw = m[2], body = raw.replace(/^\//, ""), closing = raw.startsWith("/");
      const parts = splitArgs(body), name = parts[0].toLowerCase();
      if (closing) {
        // close the most recent matching tag
        for (let k = stack.length - 1; k > 0; k--) {
          if (stack[k].tag === name || (DECOS[name] && stack[k].deco === DECOS[name])) {
            const g = stack[k].gradient;
            if (g) { g.end = out.length; gradients.push(g); }
            stack.length = k;
            break;
          }
        }
        continue;
      }
      if (name === "reset") { stack.length = 1; continue; }
      if (name === "newline" || name === "br") { out.push(Object.assign({ ch: "\n" }, style())); continue; }
      if (name === "glyph") {
        const g = glyphs[(parts[1] || "").toLowerCase()];
        out.push(Object.assign({ ch: "￼", glyph: g || { missing: parts[1] || "?" } }, style()));
        continue;
      }
      const named = colorOf(name);
      if (named) { stack.push({ tag: name, color: named }); continue; }
      if (name === "color" || name === "colour" || name === "c") { stack.push({ tag: name, color: colorOf(parts[1]) || "#ffffff" }); continue; }
      if (name[0] === "!" && DECOS[name.slice(1)]) { stack.push({ tag: name.slice(1), deco: DECOS[name.slice(1)], value: false }); continue; }
      if (DECOS[name]) { stack.push({ tag: name, deco: DECOS[name], value: parts[1] !== "false" }); continue; }
      if (name === "gradient") {
        const stops = parts.slice(1).map(colorOf).filter(Boolean);
        const last = parts[parts.length - 1];
        const phase = parts.length > 1 && !colorOf(last) && !isNaN(parseFloat(last)) ? parseFloat(last) : 0;
        const g = { start: out.length, stops: stops.length ? (stops.length === 1 ? [stops[0], stops[0]] : stops) : ["#ffffff", "#000000"], phase };
        stack.push({ tag: name, gradient: g });
        continue;
      }
      if (name === "rainbow") {
        let phase = parseFloat((parts[1] || "0").replace("!", "")) || 0;
        stack.push({ tag: name, gradient: { start: out.length, rainbow: true, reverse: (parts[1] || "").startsWith("!"), phase } });
        continue;
      }
      if (name === "click" && parts.length > 1) { stack.push({ tag: name, click: { action: (parts[1] || "").toLowerCase(), value: parts.slice(2).join(":") } }); continue; }
      if (name === "hover" && parts.length > 1) { stack.push({ tag: name, hover: { action: (parts[1] || "").toLowerCase(), value: parts.slice(2).join(":") } }); continue; }
      if (IGNORED.test(name)) { stack.push({ tag: name }); continue; }
      // Unknown tags stay as text, like MiniMessage does.
      if (!closing) out.unknownTags.push("<" + raw + ">");
      for (const ch of "<" + raw + ">") out.push(Object.assign({ ch }, style()));
    }
    for (let k = stack.length - 1; k > 0; k--) if (stack[k].gradient) { stack[k].gradient.end = out.length; gradients.push(stack[k].gradient); }
    // Colour gradient ranges (inner ranges were pushed first, so outer ones are applied before... keep innermost)
    gradients.sort((a, b) => (b.end - b.start) - (a.end - a.start));
    for (const g of gradients) {
      const idx = [];
      for (let i = g.start; i < g.end; i++) if (out[i].ch !== "\n") idx.push(i);
      const n = idx.length;
      idx.forEach((i, k) => {
        let t = n <= 1 ? 0 : k / (n - 1);
        if (g.rainbow) { let h = (k / Math.max(1, n)) + g.phase; if (g.reverse) h = -h; out[i].color = hsv(h - Math.floor(h)); return; }
        if (g.phase) { t = t + (g.phase < 0 ? 1 + g.phase : g.phase); t = t > 1 ? t - Math.floor(t) : t; }
        out[i].color = lerpStops(g.stops, t);
      });
    }
    return out;
  }

  /* Symbols often used on servers that the Studio's pixel font doesn't have (7 rows, w bits wide). */
  const EXTRA = {
    "»": { w: 5, rows: [0, 0x14, 0x0a, 0x05, 0x0a, 0x14, 0] }, "«": { w: 5, rows: [0, 0x05, 0x0a, 0x14, 0x0a, 0x05, 0] },
    "•": { w: 3, rows: [0, 0, 0x2, 0x7, 0x2, 0, 0] }, "·": { w: 1, rows: [0, 0, 0, 1, 0, 0, 0] },
    "★": { w: 7, rows: [0x08, 0x08, 0x7f, 0x3e, 0x1c, 0x36, 0x22] }, "☆": { w: 7, rows: [0x08, 0x14, 0x77, 0x22, 0x14, 0x2a, 0x22] },
    "❤": { w: 7, rows: [0, 0x36, 0x7f, 0x7f, 0x3e, 0x1c, 0x08] }, "♥": { w: 7, rows: [0, 0x36, 0x7f, 0x7f, 0x3e, 0x1c, 0x08] },
    "✔": { w: 6, rows: [0, 0x01, 0x02, 0x24, 0x28, 0x10, 0] }, "✓": { w: 6, rows: [0, 0x01, 0x02, 0x24, 0x28, 0x10, 0] },
    "✖": { w: 5, rows: [0, 0x11, 0x0a, 0x04, 0x0a, 0x11, 0] }, "✗": { w: 5, rows: [0, 0x11, 0x0a, 0x04, 0x0a, 0x11, 0] },
    "→": { w: 6, rows: [0, 0x04, 0x02, 0x3f, 0x02, 0x04, 0] }, "←": { w: 6, rows: [0, 0x08, 0x10, 0x3f, 0x10, 0x08, 0] },
    "↑": { w: 5, rows: [0x04, 0x0e, 0x15, 0x04, 0x04, 0x04, 0] }, "↓": { w: 5, rows: [0, 0x04, 0x04, 0x04, 0x15, 0x0e, 0x04] },
    "▶": { w: 4, rows: [0x8, 0xc, 0xe, 0xf, 0xe, 0xc, 0x8] }, "◀": { w: 4, rows: [0x1, 0x3, 0x7, 0xf, 0x7, 0x3, 0x1] },
    "♦": { w: 5, rows: [0x04, 0x0e, 0x1f, 0x1f, 0x0e, 0x04, 0] }, "◆": { w: 5, rows: [0x04, 0x0e, 0x1f, 0x1f, 0x0e, 0x04, 0] },
    "✦": { w: 5, rows: [0x04, 0x04, 0x0e, 0x1f, 0x0e, 0x04, 0x04] }, "⚡": { w: 5, rows: [0x03, 0x06, 0x0c, 0x1f, 0x06, 0x0c, 0x08] },
    "|": { w: 1, rows: [1, 1, 1, 1, 1, 1, 1] }, "▪": { w: 3, rows: [0, 0, 0x7, 0x7, 0x7, 0, 0] }, "■": { w: 5, rows: [0, 0x1f, 0x1f, 0x1f, 0x1f, 0x1f, 0] },
    "─": { w: 6, rows: [0, 0, 0, 0x3f, 0, 0, 0] }, "━": { w: 6, rows: [0, 0, 0x3f, 0x3f, 0, 0, 0] }, "°": { w: 3, rows: [0x2, 0x5, 0x2, 0, 0, 0, 0] },
  };

  /* ---------- Layout ---------- */
  const FONT = { lineHeight: 10, cell: 7, top: 1 }; // pixel font is 7 tall; Minecraft lines are 9 + 1

  /* Other symbols (★ ⚔ ✦ ...) are drawn by the browser's font at Minecraft size and snapped to pixels,
     so the preview shows something close instead of "?". Rows: 8 bit masks, baseline after row 7. */
  const fallbackCache = new Map();
  function fallbackOf(ch) {
    if (EXTRA[ch] || (PX.hasChar && PX.hasChar(ch, "standard")) || typeof document === "undefined") return null;
    if (fallbackCache.has(ch)) return fallbackCache.get(ch);
    let out = null;
    try {
      const W = 16, H = 11, c = document.createElement("canvas");
      c.width = W; c.height = H;
      const x = c.getContext("2d");
      x.font = '9px "DejaVu Sans", "Segoe UI Symbol", "Apple Symbols", "Noto Sans Symbols 2", "Noto Sans Symbols", sans-serif';
      x.fillStyle = "#fff"; x.textBaseline = "alphabetic"; x.fillText(ch, 1, 8);
      const d = x.getImageData(0, 0, W, H).data, on = (i, j) => d[(j * W + i) * 4 + 3] >= 110;
      let l = W, r = -1;
      for (let j = 0; j < 9; j++) for (let i = 0; i < W; i++) if (on(i, j)) { l = Math.min(l, i); r = Math.max(r, i); }
      if (r >= 0) {
        const w = Math.min(9, r - l + 1), rows = [];
        for (let j = 1; j < 9; j++) { let bits = 0; for (let i = 0; i < w; i++) if (on(l + i, j)) bits |= 1 << (w - 1 - i); rows.push(bits); }
        out = { w, rows };
      }
    } catch (e) { out = null; }
    fallbackCache.set(ch, out);
    return out;
  }
  const extraOf = (ch) => EXTRA[ch] || fallbackOf(ch);

  function advance(c) {
    if (c.ch === " ") return 4;
    if (c.glyph) {
      if (!c.glyph.img) return 9;
      const h = c.glyph.height || 8;
      return Math.round(c.glyph.img.w * (h / c.glyph.img.h)) + 1;
    }
    if (extraOf(c.ch)) return extraOf(c.ch).w + 1 + (c.bold ? 1 : 0);
    const m = PX.measureText(c.ch, { font: "standard", spacing: 0 });
    return Math.max(1, m.w) + 1 + (c.bold ? 1 : 0);
  }

  function layout(chars, lineWidth) {
    const lines = [[]];
    let width = 0, lastSpace = -1;
    for (const c of chars) {
      if (c.ch === "\n") { lines.push([]); width = 0; lastSpace = -1; continue; }
      const line = lines[lines.length - 1], a = advance(c);
      if (width + a > lineWidth && line.length) {
        if (c.ch === " ") { lines.push([]); width = 0; lastSpace = -1; continue; }
        if (lastSpace >= 0) {
          const rest = line.splice(lastSpace);
          rest.shift();
          lines.push(rest);
          width = rest.reduce((s, x) => s + advance(x), 0);
        } else { lines.push([]); width = 0; }
        lastSpace = -1;
      }
      const cur = lines[lines.length - 1];
      if (c.ch === " ") lastSpace = cur.length;
      cur.push(c);
      width += a;
    }
    return lines.map((l) => ({ chars: l, w: Math.max(0, l.reduce((s, x) => s + advance(x), 0) - (l.length ? 1 : 0)) }));
  }

  const OBF = "ABCDEFGHJKLMNOPRSTUVWXYZabdeghkmnopqrsuvwxyz0123456789#%&";

  function drawChar(buf, c, x, y, color, opacity, shadow) {
    if (c.glyph) {
      const g = c.glyph;
      if (!g.img) {
        // A glyph the preview doesn't have: a dashed box.
        for (let i = 0; i < 8; i++) for (let j = 0; j < 8; j++) if ((i === 0 || i === 7 || j === 0 || j === 7) && (i + j) % 2 === 0) buf.blend(x + i, y + j, [255, 85, 255, 255], opacity);
        return;
      }
      const h = g.height || 8, ascent = g.ascent == null ? 7 : g.ascent, sc = h / g.img.h, w = Math.round(g.img.w * sc);
      const top = y + (7 - ascent);
      for (let j = 0; j < h; j++) for (let i = 0; i < w; i++) {
        const px = g.img.get(Math.floor(i / sc), Math.floor(j / sc));
        if (px[3] === 0) continue;
        const col = shadow ? [px[0] / 4, px[1] / 4, px[2] / 4, px[3]] : px;
        buf.blend(x + i, top + j, col, opacity);
      }
      return;
    }
    let ch = c.ch;
    if (c.obfuscated) ch = OBF[Math.floor(Math.random() * OBF.length)];
    const tmp = new PX.Buffer(10, 8), e = extraOf(ch);
    if (e) {
      const col = PX.rgba(color);
      e.rows.forEach((row, j) => { for (let i = 0; i < e.w; i++) if (row & (1 << (e.w - 1 - i))) tmp.set(i, j, col); });
    } else PX.drawText(tmp, ch, 0, 0, { font: "standard", spacing: 0, fill: { type: "solid", colors: [color] } });
    for (let j = 0; j < (e ? e.rows.length : 7); j++) for (let i = 0; i < 10; i++) {
      if (!tmp.alpha(i, j)) continue;
      const shear = c.italic ? Math.round((6 - j) / 3) : 0;
      const col = tmp.get(i, j);
      buf.blend(x + i + shear, y + FONT.top + j, col, opacity);
      if (c.bold) buf.blend(x + i + shear + 1, y + FONT.top + j, col, opacity);
    }
  }

  function render(text, opts) {
    opts = opts || {};
    let src = String(text == null ? "" : text);
    const ph = opts.placeholders || {};
    src = src.replace(/%([a-zA-Z0-9_:\-]+)%/g, (m, k) => (ph[k.toLowerCase()] != null ? ph[k.toLowerCase()] : m));
    const chars = parse(src, opts.glyphs);
    const lines = layout(chars, Math.max(1, opts.lineWidth || 200));
    const contentW = Math.max(0, ...lines.map((l) => l.w));
    const W = contentW + 2, H = lines.length * FONT.lineHeight;
    const buf = new PX.Buffer(Math.max(1, W), Math.max(1, H));
    // background
    let bg = [0, 0, 0, 64];
    const b = String(opts.background || "default").toLowerCase().trim();
    if (b === "none" || b === "transparent") bg = null;
    else if (/^#?[0-9a-f]{8}$/.test(b)) { const h = b.replace("#", ""); bg = [parseInt(h.slice(2, 4), 16), parseInt(h.slice(4, 6), 16), parseInt(h.slice(6, 8), 16), parseInt(h.slice(0, 2), 16)]; }
    else if (/^#?[0-9a-f]{6}$/.test(b)) { const c = rgb("#" + b.replace("#", "")); bg = [c[0], c[1], c[2], 64]; }
    if (bg && contentW > 0) for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) buf.set(x, y, bg);
    const opacity = Math.max(0, Math.min(255, opts.opacity == null ? 255 : opts.opacity)) / 255;
    lines.forEach((line, li) => {
      const align = opts.alignment || "center";
      let x = 1 + (align === "left" ? 0 : align === "right" ? contentW - line.w : Math.floor((contentW - line.w) / 2));
      const y = li * FONT.lineHeight;
      for (const c of line.chars) {
        const a = advance(c);
        if (c.ch !== " ") {
          if (opts.shadow) { const s = rgb(c.color).map((v) => v / 4); drawChar(buf, c, x + 1, y + 1, toHex(s), opacity, true); }
          drawChar(buf, c, x, y, c.color, opacity, false);
        }
        const col = rgb(c.color).concat(255);
        if (c.underlined) for (let i = -1; i < a; i++) buf.blend(x + i, y + 9, col, opacity);
        if (c.strikethrough) for (let i = -1; i < a; i++) buf.blend(x + i, y + 4, col, opacity);
        x += a;
      }
    });
    return { canvas: buf.toCanvas(), w: buf.w, h: buf.h, empty: contentW === 0, obfuscated: chars.some((c) => c.obfuscated) };
  }

  /** Plain text without tags (for labels). */
  function plain(text, glyphs) {
    return parse(text, glyphs).map((c) => (c.glyph ? "▣" : c.ch === "\n" ? " " : c.ch)).join("");
  }

  window.MCText = { render, parse, plain, NAMED, colorOf };
})();
