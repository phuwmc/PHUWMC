/* PHUWMC Creator Studio - shared text formatting: the colour wheel and the formatting bar.
   Load after studio.js (and small-text.js for the small caps button).

   STUDIO.ColorWheel.open({anchor, value, onInput(hex), onPick(hex, name)})
     A colour wheel popover: hue and saturation on the wheel, brightness on a slider, a hex box,
     Minecraft's 16 colours, PHUWMC's colours and recent picks. Every <input type="color"> in the
     Studio opens it too, instead of the browser's own picker.

   STUDIO.Format.html({placeholders, extras, newline, glyph, symbols, label})
   STUDIO.Format.bind(barElement, getTarget, {onGlyph, onSymbols})
     The bar for MiniMessage text: bold, italic, underline, strikethrough, obfuscated, colour wheel,
     gradient, rainbow, brand, small caps, reset, the tool's own extras and placeholders.
     getTarget() returns the input or textarea the bar writes into. */
(function () {
  "use strict";
  const S = window.STUDIO;
  if (!S) return;
  const esc = S.esc;

  /* ---------- Colours ---------- */
  const MC = [
    ["black", "#000000"], ["dark_blue", "#0000aa"], ["dark_green", "#00aa00"], ["dark_aqua", "#00aaaa"],
    ["dark_red", "#aa0000"], ["dark_purple", "#aa00aa"], ["gold", "#ffaa00"], ["gray", "#aaaaaa"],
    ["dark_gray", "#555555"], ["blue", "#5555ff"], ["green", "#55ff55"], ["aqua", "#55ffff"],
    ["red", "#ff5555"], ["light_purple", "#ff55ff"], ["yellow", "#ffff55"], ["white", "#ffffff"],
  ];
  // branding.yml tags, as the plugin ships them.
  const BRAND = [["primary", "#ed1c43"], ["primary-light", "#ff5a75"], ["primary-dark", "#b3122f"], ["highlight", "#ffb3c1"],
    ["accent", "#f5b841"], ["success", "#3ddc84"], ["info", "#4fc3f7"], ["error", "#ff5555"]];
  const RECENT_KEY = "phuwmc-studio-recent-colours";
  const recent = {
    list() { try { const v = JSON.parse(localStorage.getItem(RECENT_KEY) || "[]"); return Array.isArray(v) ? v.slice(0, 8) : []; } catch (e) { return []; } },
    add(hex) { const l = recent.list().filter((x) => x !== hex); l.unshift(hex); try { localStorage.setItem(RECENT_KEY, JSON.stringify(l.slice(0, 8))); } catch (e) { /* not kept */ } },
  };

  const clamp = (v, a, b) => Math.max(a, Math.min(b, v));
  function normHex(v) {
    let h = String(v || "").trim().replace(/^#/, "").toLowerCase();
    if (/^[0-9a-f]{3}$/.test(h)) h = h.split("").map((c) => c + c).join("");
    return /^[0-9a-f]{6}$/.test(h) ? "#" + h : null;
  }
  function hsvToHex(h, s, v) {
    const f = (n) => { const k = (n + h / 60) % 6; return v - v * s * Math.max(0, Math.min(k, 4 - k, 1)); };
    return "#" + [f(5), f(3), f(1)].map((x) => Math.round(x * 255).toString(16).padStart(2, "0")).join("");
  }
  function hexToHsv(hex) {
    const n = parseInt(hex.slice(1), 16), r = (n >> 16 & 255) / 255, g = (n >> 8 & 255) / 255, b = (n & 255) / 255;
    const max = Math.max(r, g, b), d = max - Math.min(r, g, b);
    let h = 0;
    if (d) h = max === r ? ((g - b) / d) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
    return { h: (h * 60 + 360) % 360, s: max ? d / max : 0, v: max };
  }

  /* ---------- Popover ---------- */
  let openPop = null;
  function closePop() { if (openPop) { openPop.close(); openPop = null; } }
  function popover(anchor, html, cls) {
    closePop();
    const el = document.createElement("div");
    el.className = "fmt-pop " + (cls || "");
    el.setAttribute("role", "dialog");
    el.innerHTML = html;
    document.body.appendChild(el);
    const place = () => {
      const r = anchor.getBoundingClientRect(), w = el.offsetWidth, h = el.offsetHeight;
      let x = clamp(r.left, 8, innerWidth - w - 8), y = r.bottom + 6;
      if (y + h > innerHeight - 8) y = Math.max(8, r.top - h - 6);
      el.style.left = x + "px"; el.style.top = y + "px";
    };
    place();
    const away = (e) => { if (!el.contains(e.target) && e.target !== anchor && !anchor.contains(e.target)) closePop(); };
    const key = (e) => { if (e.key === "Escape") { closePop(); anchor.focus && anchor.focus(); } };
    setTimeout(() => document.addEventListener("pointerdown", away, true), 0);
    document.addEventListener("keydown", key);
    window.addEventListener("resize", place);
    const pop = { el, close() { document.removeEventListener("pointerdown", away, true); document.removeEventListener("keydown", key); window.removeEventListener("resize", place); el.remove(); if (pop.onClose) pop.onClose(); } };
    openPop = pop;
    return pop;
  }

  /* ---------- Colour wheel ---------- */
  const SIZE = 176;
  let wheelImage = null;
  function drawWheel(ctx) {
    if (!wheelImage) {
      wheelImage = ctx.createImageData(SIZE, SIZE);
      const r = SIZE / 2, d = wheelImage.data;
      for (let y = 0; y < SIZE; y++) for (let x = 0; x < SIZE; x++) {
        const dx = x - r + 0.5, dy = y - r + 0.5, dist = Math.sqrt(dx * dx + dy * dy), i = (y * SIZE + x) * 4;
        if (dist > r) { d[i + 3] = 0; continue; }
        const hex = hsvToHex((Math.atan2(dy, dx) * 180 / Math.PI + 360) % 360, dist / r, 1), n = parseInt(hex.slice(1), 16);
        d[i] = n >> 16 & 255; d[i + 1] = n >> 8 & 255; d[i + 2] = n & 255; d[i + 3] = dist > r - 1 ? Math.round((r - dist) * 255) : 255;
      }
    }
    ctx.putImageData(wheelImage, 0, 0);
  }
  const swatches = (list, named) => list.map(([n, h]) =>
    `<button type="button" class="fmt-sw" style="background:${h}" data-hex="${h}"${named ? ` data-name="${esc(n)}"` : ""} title="${esc(named ? n + " " + h : h)}" aria-label="${esc(named ? n : h)}"></button>`).join("");

  const ColorWheel = {
    /** opts: anchor, value, title, named (offer named colours), onInput(hex), onPick(hex, name), button (label of the confirm button) */
    open(opts) {
      const start = normHex(opts.value) || "#ed1c43";
      let hsv = hexToHsv(start);
      const rec = recent.list();
      const pop = popover(opts.anchor, `
        <div class="fmt-pop-head"><b>${esc(opts.title || "Colour")}</b><span class="fmt-now" aria-hidden="true"></span></div>
        <div class="wheel-wrap"><canvas width="${SIZE}" height="${SIZE}" class="wheel" aria-label="Colour wheel: hue around, strength from the middle out" role="slider" tabindex="0"></canvas><span class="wheel-dot" aria-hidden="true"></span></div>
        <label class="fmt-row"><span>Brightness</span><input type="range" min="0" max="100" class="fmt-bright" aria-label="Brightness"></label>
        <div class="fmt-row"><input type="text" class="fmt-hex" maxlength="7" spellcheck="false" aria-label="Hex colour"><button type="button" class="btn primary sm fmt-ok">${esc(opts.button || "Use colour")}</button></div>
        <div class="fmt-label">Minecraft</div><div class="fmt-sws">${swatches(MC, opts.named)}</div>
        <div class="fmt-label">PHUWMC</div><div class="fmt-sws">${swatches(BRAND, opts.named)}</div>
        ${rec.length ? `<div class="fmt-label">Recent</div><div class="fmt-sws">${swatches(rec.map((h) => [h, h]), false)}</div>` : ""}`, "fmt-wheel");
      const el = pop.el, cv = el.querySelector(".wheel"), ctx = cv.getContext("2d"), dot = el.querySelector(".wheel-dot");
      const bright = el.querySelector(".fmt-bright"), hexIn = el.querySelector(".fmt-hex"), now = el.querySelector(".fmt-now");
      drawWheel(ctx);
      const hex = () => hsvToHex(hsv.h, hsv.s, hsv.v);
      const show = (fromHexBox) => {
        const r = SIZE / 2, a = hsv.h * Math.PI / 180;
        dot.style.left = r + Math.cos(a) * hsv.s * r + "px"; dot.style.top = r + Math.sin(a) * hsv.s * r + "px";
        dot.style.background = hsvToHex(hsv.h, hsv.s, 1);
        cv.style.filter = `brightness(${Math.max(0.12, hsv.v)})`;
        bright.value = Math.round(hsv.v * 100);
        bright.style.background = `linear-gradient(90deg, #000, ${hsvToHex(hsv.h, hsv.s, 1)})`;
        now.style.background = hex();
        if (!fromHexBox) hexIn.value = hex();
        cv.setAttribute("aria-valuetext", hex());
        if (opts.onInput) opts.onInput(hex());
      };
      const fromPoint = (e) => {
        const b = cv.getBoundingClientRect(), r = SIZE / 2;
        const dx = (e.clientX - b.left) * SIZE / b.width - r, dy = (e.clientY - b.top) * SIZE / b.height - r;
        hsv.h = (Math.atan2(dy, dx) * 180 / Math.PI + 360) % 360; hsv.s = clamp(Math.sqrt(dx * dx + dy * dy) / r, 0, 1);
        if (hsv.v < 0.05) hsv.v = 1;
        show();
      };
      cv.addEventListener("pointerdown", (e) => { cv.setPointerCapture(e.pointerId); fromPoint(e); });
      cv.addEventListener("pointermove", (e) => { if (cv.hasPointerCapture(e.pointerId)) fromPoint(e); });
      cv.addEventListener("keydown", (e) => {
        const step = e.shiftKey ? 15 : 5;
        if (e.key === "ArrowLeft") hsv.h = (hsv.h - step + 360) % 360; else if (e.key === "ArrowRight") hsv.h = (hsv.h + step) % 360;
        else if (e.key === "ArrowUp") hsv.s = clamp(hsv.s + step / 100, 0, 1); else if (e.key === "ArrowDown") hsv.s = clamp(hsv.s - step / 100, 0, 1);
        else if (e.key === "Enter") return pick(hex());
        else return;
        e.preventDefault(); show();
      });
      bright.addEventListener("input", () => { hsv.v = bright.value / 100; show(); });
      hexIn.addEventListener("input", () => { const h = normHex(hexIn.value); if (h) { hsv = hexToHsv(h); show(true); } });
      hexIn.addEventListener("keydown", (e) => { if (e.key === "Enter") { const h = normHex(hexIn.value); if (h) pick(h); } });
      const pick = (h, name) => { recent.add(h); closePop(); if (opts.onPick) opts.onPick(h, name || null); };
      el.querySelector(".fmt-ok").addEventListener("click", () => pick(hex()));
      el.addEventListener("click", (e) => { const b = e.target.closest(".fmt-sw"); if (b) pick(b.dataset.hex, b.dataset.name); });
      show();
      setTimeout(() => cv.focus(), 0);
      return pop;
    },
  };
  S.ColorWheel = ColorWheel;

  // Every colour box in the Studio opens the wheel instead of the browser's picker.
  document.addEventListener("click", (e) => {
    const input = e.target.closest && e.target.closest('input[type="color"]');
    if (!input || input.disabled || input.dataset.nativePicker != null) return;
    e.preventDefault();
    const before = input.value;
    ColorWheel.open({
      anchor: input, value: input.value, title: input.getAttribute("aria-label") || input.title || "Colour",
      onInput(h) { if (input.value !== h) { input.value = h; input.dispatchEvent(new Event("input", { bubbles: true })); } },
      onPick(h) { input.value = h; input.dispatchEvent(new Event("input", { bubbles: true })); input.dispatchEvent(new Event("change", { bubbles: true })); },
    }).onClose = () => { if (input.value !== before) input.dispatchEvent(new Event("change", { bubbles: true })); };
  }, true);

  /* ---------- Formatting bar ---------- */
  const ICON = {
    wheel: '<svg viewBox="0 0 20 20" width="16" height="16" aria-hidden="true"><defs><linearGradient id="fmtw" x1="0" x2="1" y1="0" y2="1"><stop offset="0" stop-color="#ff5555"/><stop offset=".33" stop-color="#ffff55"/><stop offset=".66" stop-color="#55ffff"/><stop offset="1" stop-color="#ff55ff"/></linearGradient></defs><circle cx="10" cy="10" r="8" fill="url(#fmtw)"/><circle cx="10" cy="10" r="3" fill="#fff"/></svg>',
  };
  const STYLES = [
    ["bold", "<bold>", "</bold>", "<b>B</b>", "Bold"],
    ["italic", "<italic>", "</italic>", "<i>I</i>", "Italic"],
    ["underlined", "<underlined>", "</underlined>", "<u>U</u>", "Underline"],
    ["strikethrough", "<strikethrough>", "</strikethrough>", "<s>S</s>", "Strikethrough"],
    ["obfuscated", "<obfuscated>", "</obfuscated>", "▒", "Obfuscated (scrambled letters)"],
  ];
  const GRADIENTS = [
    ["PHUWMC", "#ED1C43", "#FF6F8A"], ["Gold", "#F5B841", "#FFE08A"], ["Ocean", "#4FC3F7", "#5555FF"],
    ["Fire", "#FF5555", "#FFAA00"], ["Mint", "#3DDC84", "#55FFFF"], ["Royal", "#AA00AA", "#FF55FF"],
  ];

  const Format = {
    /** opts: placeholders [names without %], extras [[label, open, close, title]], newline, glyph, symbols, label */
    html(opts) {
      const o = opts || {};
      const b = (act, label, title, extra) => `<button type="button" class="btn sm fmt-btn" data-fmt="${act}" title="${esc(title)}" aria-label="${esc(title)}"${extra || ""}>${label}</button>`;
      return `<div class="fmt-bar" role="toolbar" aria-label="${esc(o.label || "Format the text")}">
        <span class="fmt-group">${STYLES.map((s) => b("style:" + s[0], s[3], s[4])).join("")}</span>
        <span class="fmt-group">${b("color", ICON.wheel + "<span>Colour</span>", "Colour wheel")}${b("gradient", '<span class="fmt-grad">Gradient</span>', "Gradient")}${b("rainbow", '<span class="fmt-rainbow">Rainbow</span>', "Rainbow")}${b("brand", '<span class="fmt-brand">Brand</span>', "PHUWMC brand shimmer")}</span>
        <span class="fmt-group">${b("small", "ꜱᴍᴀʟʟ", "Small caps: converts the selected text (or all of it)")}${b("reset", "Reset", "Reset: ends every colour and style")}${o.newline ? b("newline", "↵ Line", "New line") : ""}</span>
        ${(o.extras || []).length ? `<span class="fmt-group">${o.extras.map((x, i) => b("extra:" + i, esc(x[0]), x[3] || x[0])).join("")}</span>` : ""}
        <span class="fmt-group">${(o.placeholders || []).length ? `<select class="fmt-ph" aria-label="Insert a placeholder"><option value="">%Placeholder%</option>${o.placeholders.map((p) => `<option value="${esc(p)}">%${esc(p)}%</option>`).join("")}</select>` : ""}${o.glyph ? b("glyph", "Glyph", "Insert a pixel glyph or symbol from the Glyph Library") : ""}${o.symbols ? b("symbols", "Symbols", "Insert a Unicode symbol (works without the resource pack)") : ""}</span>
      </div>`;
    },
    /** Wires a bar. getTarget() returns the input or textarea it writes into. */
    bind(bar, getTarget, opts) {
      const o = opts || {};
      const extras = o.extras || [];
      let saved = null; // the selection when the bar was pressed (popovers move the focus)
      const target = () => getTarget && getTarget();
      const remember = () => { const t = target(); if (t) saved = { t, s: t.selectionStart == null ? t.value.length : t.selectionStart, e: t.selectionEnd == null ? t.value.length : t.selectionEnd }; };
      const edit = (fn) => {
        const t = (saved && saved.t) || target(); if (!t) return;
        const s = saved && saved.t === t ? saved.s : t.selectionStart, e = saved && saved.t === t ? saved.e : t.selectionEnd, v = t.value;
        const r = fn(v.slice(0, s), v.slice(s, e), v.slice(e));
        t.value = r.before + r.middle + r.after;
        t.focus();
        t.setSelectionRange(r.before.length + (r.selStart || 0), r.before.length + (r.selEnd == null ? r.middle.length : r.selEnd));
        t.dispatchEvent(new Event("input", { bubbles: true }));
        saved = null;
      };
      const wrap = (open, close) => edit((a, m, z) => ({ before: a, middle: open + m + (close || ""), after: z, selStart: open.length, selEnd: open.length + m.length }));
      bar.addEventListener("mousedown", (e) => { if (e.target.closest(".fmt-btn")) { e.preventDefault(); remember(); } });
      bar.addEventListener("focusin", (e) => { if (e.target.matches(".fmt-ph") && !saved) remember(); });
      bar.addEventListener("click", (e) => {
        const btn = e.target.closest(".fmt-btn"); if (!btn) return;
        if (!saved) remember();
        const act = btn.dataset.fmt;
        if (act.startsWith("style:")) { const s = STYLES.find((x) => x[0] === act.slice(6)); return wrap(s[1], s[2]); }
        if (act.startsWith("extra:")) { const x = extras[Number(act.slice(6))]; return x && wrap(x[1], x[2] || ""); }
        if (act === "rainbow") return wrap("<rainbow>", "</rainbow>");
        if (act === "brand") return wrap("<brand>", "</brand>");
        if (act === "reset") return wrap("<reset>", "");
        if (act === "newline") return wrap(o.newlineText || "\n", "");
        if (act === "glyph") return o.onGlyph && o.onGlyph((text) => wrap(text, ""));
        if (act === "symbols") return o.onSymbols && o.onSymbols((text) => wrap(text, ""));
        if (act === "small") {
          const T = window.SmallText; if (!T) return;
          return edit((a, m, z) => (m ? { before: a, middle: T.toSmall(m), after: z } : { before: "", middle: T.toSmall(a + z), after: "", selStart: 0 }));
        }
        if (act === "color") {
          const keep = saved;
          return ColorWheel.open({ anchor: btn, named: true, title: "Text colour", button: "Colour the text",
            onPick(hex, name) { saved = keep; wrap(name ? `<${name}>` : `<${hex}>`, name ? `</${name}>` : `</${hex}>`); } });
        }
        if (act === "gradient") return gradientPop(btn, (from, to) => wrap(`<gradient:${from}:${to}>`, "</gradient>"));
      });
      const ph = bar.querySelector(".fmt-ph");
      if (ph) ph.addEventListener("change", () => { if (ph.value) wrap("%" + ph.value + "%", ""); ph.value = ""; });
    },
  };

  function gradientPop(anchor, done) {
    const stops = ["#ED1C43", "#FF6F8A"];
    const pop = popover(anchor, `
      <div class="fmt-pop-head"><b>Gradient</b></div>
      <div class="fmt-grad-bar" aria-hidden="true"></div>
      <div class="fmt-row fmt-stops">
        <button type="button" class="btn sm fmt-stop" data-i="0"><span class="fmt-dot"></span><span class="fmt-stop-hex"></span></button>
        <span class="hint">to</span>
        <button type="button" class="btn sm fmt-stop" data-i="1"><span class="fmt-dot"></span><span class="fmt-stop-hex"></span></button>
      </div>
      <div class="fmt-label">Presets</div>
      <div class="fmt-presets">${GRADIENTS.map((g, i) => `<button type="button" class="fmt-preset" data-g="${i}" style="background:linear-gradient(90deg,${g[1]},${g[2]})" title="${esc(g[0])}">${esc(g[0])}</button>`).join("")}</div>
      <div class="fmt-row"><span></span><button type="button" class="btn primary sm fmt-ok">Add gradient</button></div>`, "fmt-gradient");
    const el = pop.el;
    const show = () => {
      el.querySelector(".fmt-grad-bar").style.background = `linear-gradient(90deg, ${stops[0]}, ${stops[1]})`;
      el.querySelectorAll(".fmt-stop").forEach((b, i) => { b.querySelector(".fmt-dot").style.background = stops[i]; b.querySelector(".fmt-stop-hex").textContent = stops[i]; });
    };
    el.addEventListener("click", (e) => {
      const p = e.target.closest(".fmt-preset");
      if (p) { const g = GRADIENTS[Number(p.dataset.g)]; stops[0] = g[1]; stops[1] = g[2]; show(); return; }
      const s = e.target.closest(".fmt-stop");
      if (s) {
        // Pick one end on the wheel, then come back here.
        const i = Number(s.dataset.i);
        ColorWheel.open({ anchor, value: stops[i], title: i ? "Gradient end" : "Gradient start", button: "Use",
          onPick(h) { stops[i] = h.toUpperCase(); gradientPopAgain(); } });
        return;
      }
      if (e.target.closest(".fmt-ok")) { closePop(); done(stops[0], stops[1]); }
    });
    // The wheel replaces this popover; reopen it with the stops kept.
    function gradientPopAgain() {
      const keep = stops.slice();
      const again = gradientPop(anchor, done);
      again.set(keep);
    }
    show();
    return { set(v) { stops[0] = v[0]; stops[1] = v[1]; show(); } };
  }

  S.Format = Format;
})();
