/* Rank Studio editor: tools, layers panel, properties, libraries, preview and files. */
(async function () {
  "use strict";
  const E = window.RankEngine, PX = window.PX, S = window.STUDIO;
  const $ = (id) => document.getElementById(id), esc = S.esc;
  S.shell({ tool: "rank-studio" });

  const KEY = "rank-studio:project";
  let project, externalSeen = 0;
  try {
    const saved = await S.store.get(KEY);
    externalSeen = (saved && saved.externalEdit) || 0;
    project = saved ? await E.deserialize(saved) : E.sampleProject();
  } catch (e) {
    project = E.sampleProject();
    S.toast("Couldn't restore the autosaved project, so a sample project was opened.", "bad");
  }
  E.useProject(project);
  const autosave = S.autosaver(KEY, () => {
    S.store.set("rank-studio:summary", { name: project.name, detail: project.textures.length + " textures", time: Date.now() });
    return E.serialize(project);
  }, 700);

  const st = { tool: "pencil", color: "#ffffff", alpha: 255, filled: false, zoom: 10, grid: true, layerId: null, sel: null, floating: null, clipboard: null, recent: ["#ffffff", "#000000", "#e5483a", "#f5c542", "#4cc46a", "#3d7be0", "#ed1c43"], drag: null, hover: null };
  const hist = { undo: [], redo: [] };

  const tex = () => project.textures.find((t) => t.id === project.selected) || project.textures[0];
  const layer = () => { const t = tex(); return t && t.layers.find((l) => l.id === st.layerId); };
  if (!project.selected && project.textures[0]) project.selected = project.textures[0].id;
  if (tex() && tex().layers.length) st.layerId = tex().layers[tex().layers.length - 1].id;

  /* ================= History ================= */
  const strip = (o) => JSON.parse(JSON.stringify(o, (k, v) => (v instanceof PX.Buffer ? undefined : v)));
  function cloneTex(t) { const c = strip(Object.assign({}, t, { layers: [] })); c.layers = t.layers.map((l) => { const x = strip(l); if (l.buf) x.buf = l.buf.clone(); return x; }); return c; }
  function snapshot() { return { textures: project.textures.map(cloneTex), selected: project.selected, layerId: st.layerId }; }
  function pushHistory() { commitFloating(true); hist.undo.push(snapshot()); if (hist.undo.length > 100) hist.undo.shift(); hist.redo.length = 0; updateUndo(); }
  function restore(s) { project.textures = s.textures.map(cloneTex); project.selected = s.selected; st.layerId = s.layerId; st.sel = null; st.floating = null; rebuild(); autosave(); }
  function undo() { if (!hist.undo.length) return; hist.redo.push(snapshot()); restore(hist.undo.pop()); updateUndo(); }
  function redo() { if (!hist.redo.length) return; hist.undo.push(snapshot()); restore(hist.redo.pop()); updateUndo(); }
  function updateUndo() { $("undoBtn").disabled = !hist.undo.length; $("redoBtn").disabled = !hist.redo.length; }

  /* ================= Rendering ================= */
  let frame = 0;
  function refresh() { if (!frame) frame = requestAnimationFrame(() => { frame = 0; drawView(); drawThumbs(); drawPreview(); }); }
  function changed() { autosave(); refresh(); }
  function rebuild() { renderTexList(); renderTexSettings(); renderLayers(); renderProps(); refresh(); updateUndo(); }

  const view = $("view"), vctx = view.getContext("2d");
  let lastRender = null;
  function drawView() {
    const t = tex();
    if (!t || t.kind === "space") { view.width = 160; view.height = 60; vctx.fillStyle = "#1a1d24"; vctx.fillRect(0, 0, 160, 60); vctx.fillStyle = "#8e96a4"; vctx.font = "12px sans-serif"; vctx.fillText(t ? `Gap of ${t.advance}px` : "No texture", 16, 34); $("sizeLabel").textContent = ""; return; }
    const r = (lastRender = E.render(t)), z = st.zoom;
    view.width = r.w * z; view.height = r.h * z;
    vctx.imageSmoothingEnabled = false;
    vctx.clearRect(0, 0, view.width, view.height);
    vctx.drawImage(r.buf.toCanvas(), 0, 0, view.width, view.height);
    if (st.floating) vctx.drawImage(st.floating.buf.toCanvas(), st.floating.x * z, st.floating.y * z, st.floating.buf.w * z, st.floating.buf.h * z);
    if (st.drag && st.drag.preview) { vctx.fillStyle = st.color + hex2(st.alpha); for (const [x, y] of st.drag.preview) vctx.fillRect(x * z, y * z, z, z); }
    if (st.grid && z >= 6) {
      vctx.strokeStyle = "rgba(255,255,255,.08)"; vctx.lineWidth = 1; vctx.beginPath();
      for (let x = 1; x < r.w; x++) { vctx.moveTo(x * z + 0.5, 0); vctx.lineTo(x * z + 0.5, view.height); }
      for (let y = 1; y < r.h; y++) { vctx.moveTo(0, y * z + 0.5); vctx.lineTo(view.width, y * z + 0.5); }
      vctx.stroke();
    }
    const l = layer();
    if (l && (l.type === "text" || l.type === "icon") && l.visible) {
      const p = r.parts.find((q) => q.layer === l);
      if (p && p.buf) { vctx.setLineDash([4, 3]); vctx.strokeStyle = "rgba(85,230,255,.8)"; vctx.strokeRect(p.x * z + 0.5, p.y * z + 0.5, p.buf.w * z - 1, p.buf.h * z - 1); vctx.setLineDash([]); }
    }
    const sel = st.floating ? { x: st.floating.x, y: st.floating.y, w: st.floating.buf.w, h: st.floating.buf.h } : st.sel;
    if (sel) { vctx.setLineDash([5, 4]); vctx.strokeStyle = "#fff"; vctx.strokeRect(sel.x * z + 0.5, sel.y * z + 0.5, sel.w * z - 1, sel.h * z - 1); vctx.strokeStyle = "#000"; vctx.lineDashOffset = 4; vctx.strokeRect(sel.x * z + 0.5, sel.y * z + 0.5, sel.w * z - 1, sel.h * z - 1); vctx.setLineDash([]); vctx.lineDashOffset = 0; }
    if (st.hover && ["pencil", "eraser", "fill", "picker", "line", "rect", "ellipse"].includes(st.tool)) { vctx.strokeStyle = "rgba(255,255,255,.7)"; vctx.strokeRect(st.hover.x * z + 0.5, st.hover.y * z + 0.5, z - 1, z - 1); }
    $("sizeLabel").textContent = `${r.w}×${r.h}px` + (t.size.fit ? " (fits content)" : "");
    $("zoomLabel").textContent = z + "×";
  }
  const hex2 = (a) => a.toString(16).padStart(2, "0");

  function thumb(canvas, buf, w, h) {
    canvas.width = w * 2; canvas.height = h * 2;
    const x = canvas.getContext("2d"); x.imageSmoothingEnabled = false; x.clearRect(0, 0, w * 2, h * 2);
    if (!buf) return;
    const sc = Math.max(0.25, Math.min((w * 2 - 4) / buf.w, (h * 2 - 4) / buf.h, 6));
    const dw = Math.max(1, Math.round(buf.w * sc)), dh = Math.max(1, Math.round(buf.h * sc));
    x.drawImage(buf.toCanvas(), Math.round((w * 2 - dw) / 2), Math.round((h * 2 - dh) / 2), dw, dh);
  }
  function drawThumbs() {
    document.querySelectorAll("#texList .tex").forEach((el) => {
      const t = project.textures.find((q) => q.id === el.dataset.id);
      if (t && t.kind === "art") thumb(el.querySelector("canvas"), E.render(t).buf, 64, 32);
    });
    if (lastRender) document.querySelectorAll("#layers .layer").forEach((el) => {
      const p = lastRender.parts.find((q) => q.layer.id === el.dataset.id);
      thumb(el.querySelector("canvas"), p && p.buf, 40, 20);
    });
  }

  /* ================= Textures list ================= */
  function renderTexList() {
    E.assignChars(project);
    $("texCount").textContent = project.textures.length;
    $("texList").innerHTML = project.textures.map((t) => `<button class="tex" role="option" data-id="${t.id}" aria-selected="${t.id === project.selected}">
      <canvas aria-hidden="true"></canvas><span><b>${esc(t.name)}</b><small>${t.kind === "space" ? "gap " + t.advance + "px" : ":" + esc(t.name) + ":"} · U+${E.hex4(t.char)}</small></span></button>`).join("") || `<p class="hint" style="padding:8px">No textures yet. Start from a template.</p>`;
    $("texList").querySelectorAll(".tex").forEach((el) => {
      el.onclick = () => selectTexture(el.dataset.id);
      const t = project.textures.find((q) => q.id === el.dataset.id);
      if (t.kind === "space") { const c = el.querySelector("canvas"), x = c.getContext("2d"); c.width = 128; c.height = 64; x.fillStyle = "#8e96a4"; x.fillRect(16, 31, 96, 2); }
    });
  }
  function selectTexture(id) {
    commitFloating();
    project.selected = id; st.sel = null;
    const t = tex(); st.layerId = t && t.layers.length ? t.layers[t.layers.length - 1].id : null;
    rebuild(); fitZoom(); autosave();
  }
  function freeName(base) { base = String(base).toLowerCase().replace(/[^a-z0-9_-]/g, "") || "rank"; let n = base, i = 2; while (project.textures.some((t) => t.name === n)) n = base + i++; return n; }
  function addTexture(t) { pushHistory(); project.textures.push(t); E.assignChars(project); selectTexture(t.id); }

  $("addTemplate").onclick = () => templatesModal();
  $("addSet").onclick = () => rankSetModal();
  $("addBlank").onclick = () => addTexture(E.texture(freeName("blank"), [E.layer("pixel", { name: "Pixels" })], { size: { fit: false, w: 24, h: 9 } }));
  $("addGap").onclick = () => addTexture(E.space(freeName("gap"), 1));
  $("addPng").onclick = async () => {
    const files = await S.pickFiles("image/png", true);
    for (const f of files) {
      try {
        const buf = await PX.bufferFromDataURL(await S.readDataURL(f));
        if (buf.w > 256 || buf.h > 256) { S.toast(f.name + " is larger than 256×256; use a smaller image.", "bad"); continue; }
        addTexture(E.texture(freeName(f.name.replace(/\.png$/i, "")), [E.layer("pixel", { name: "Image", buf })], { size: { fit: false, w: buf.w, h: buf.h }, display: { auto: buf.h > 12 ? false : true, height: buf.h > 12 ? 9 : buf.h, ascent: 8 } }));
      } catch (e) { S.toast("Couldn't read " + f.name, "bad"); }
    }
  };

  /* ================= Texture settings ================= */
  /* ================= Colours: swap, recolour, variants ================= */
  const HEXRE = /^#([0-9a-f]{6})([0-9a-f]{2})?$/i;
  const toHex = (r, g, b) => "#" + [r, g, b].map((v) => Math.round(Math.max(0, Math.min(255, v))).toString(16).padStart(2, "0")).join("");
  function rgbToHsv(r, g, b) { r /= 255; g /= 255; b /= 255; const mx = Math.max(r, g, b), d = mx - Math.min(r, g, b); let h = 0; if (d) h = mx === r ? ((g - b) / d) % 6 : mx === g ? (b - r) / d + 2 : (r - g) / d + 4; return [(h * 60 + 360) % 360, mx ? d / mx : 0, mx]; }
  function hsvToRgb(h, s, v) { const f = (n) => { const k = (n + h / 60) % 6; return (v - v * s * Math.max(0, Math.min(k, 4 - k, 1))) * 255; }; return [f(5), f(3), f(1)]; }
  /** Calls fn(hex) for every colour in a texture's layers (fills, borders, effects, icon colours) and replaces it with the result. */
  function mapColorStrings(obj, fn) {
    for (const k in obj) {
      if (k === "buf" || k === "id") continue;
      const v = obj[k];
      if (typeof v === "string" && HEXRE.test(v)) { const a = v.length === 9 ? v.slice(7) : ""; obj[k] = fn(v.slice(0, 7).toLowerCase()) + a; }
      else if (v && typeof v === "object" && !(v instanceof PX.Buffer)) mapColorStrings(v, fn);
    }
  }
  /** Calls fn(r, g, b) for every visible pixel of the texture's pixel layers. */
  function mapPixels(t, fn) {
    t.layers.forEach((l) => {
      if (!l.buf) return;
      const d = l.buf.data;
      for (let i = 0; i < d.length; i += 4) if (d[i + 3]) { const c = fn(d[i], d[i + 1], d[i + 2]); d[i] = c[0]; d[i + 1] = c[1]; d[i + 2] = c[2]; }
    });
  }
  function usedColors(t) {
    const seen = new Map();
    const add = (h) => seen.set(h, (seen.get(h) || 0) + 1);
    const probe = cloneTex(t);
    mapColorStrings(probe.layers, (h) => { add(h); return h; });
    mapPixels(t, (r, g, b) => { if (seen.size < 48) add(toHex(r, g, b)); return [r, g, b]; });
    return [...seen.keys()].slice(0, 32);
  }
  function swapColor(t, from, to) {
    mapColorStrings(t.layers, (h) => (h === from ? to : h));
    const f = PX.rgba(from), c = PX.rgba(to);
    mapPixels(t, (r, g, b) => (r === f[0] && g === f[1] && b === f[2] ? c.slice(0, 3) : [r, g, b]));
  }
  /** Hue turn (degrees), saturation and brightness change (-100..100) on every colour of a texture. */
  function adjustTexture(t, hue, sat, bri) {
    const adj = (r, g, b) => {
      let [h, s, v] = rgbToHsv(r, g, b);
      h = (h + hue + 360) % 360;
      s = Math.max(0, Math.min(1, sat >= 0 ? s + (1 - s) * sat / 100 : s * (1 + sat / 100)));
      v = Math.max(0, Math.min(1, bri >= 0 ? v + (1 - v) * bri / 100 : v * (1 + bri / 100)));
      return hsvToRgb(h, s, v).map(Math.round);
    };
    mapColorStrings(t.layers, (h) => { const c = PX.rgba(h); return toHex(...adj(c[0], c[1], c[2])); });
    mapPixels(t, adj);
  }
  function previewInto(canvas, t, scale) {
    const r = E.render(t), sc = scale || 4;
    canvas.width = r.w * sc; canvas.height = r.h * sc;
    const x = canvas.getContext("2d"); x.imageSmoothingEnabled = false; x.drawImage(r.buf.toCanvas(), 0, 0, canvas.width, canvas.height);
  }
  const ICON_NOTE = `<p class="hint">Icons that use their built-in colours keep them: give the icon a colour (or rasterize it) to recolour it too.</p>`;

  function recolourModal() {
    const t = tex(); if (!t || t.kind !== "art") return;
    const arts = project.textures.filter((x) => x.kind === "art");
    modal("Recolour", `<div class="rc-grid">
        <div class="rc-previews"><figure><canvas class="pixel" id="rcBefore"></canvas><figcaption>Before</figcaption></figure><figure><canvas class="pixel" id="rcAfter"></canvas><figcaption>After</figcaption></figure></div>
        <div class="props-grid">
          <label class="field full">Hue <span class="hint" id="rcHv">0°</span><input type="range" id="rcHue" min="-180" max="180" value="0" class="rc-hue"></label>
          <label class="field full">Saturation <span class="hint" id="rcSv">0</span><input type="range" id="rcSat" min="-100" max="100" value="0"></label>
          <label class="field full">Brightness <span class="hint" id="rcBv">0</span><input type="range" id="rcBri" min="-100" max="100" value="0"></label>
          <div class="field full">Apply to<div class="seg" id="rcScope"><button type="button" class="on" data-s="one">“${esc(t.name)}”</button><button type="button" data-s="all">All ${arts.length} textures</button></div></div>
        </div></div>${ICON_NOTE}`,
      `<button class="btn" data-close>Cancel</button><button class="btn primary" id="rcGo">Apply</button>`, (m, close) => {
        let scope = "one";
        const val = () => [+m.querySelector("#rcHue").value, +m.querySelector("#rcSat").value, +m.querySelector("#rcBri").value];
        const draw = () => {
          const [h, sa, b] = val();
          m.querySelector("#rcHv").textContent = h + "°"; m.querySelector("#rcSv").textContent = sa; m.querySelector("#rcBv").textContent = b;
          const c = cloneTex(t); adjustTexture(c, h, sa, b); previewInto(m.querySelector("#rcAfter"), c);
        };
        previewInto(m.querySelector("#rcBefore"), t);
        m.querySelectorAll("input[type=range]").forEach((r) => r.addEventListener("input", draw));
        m.querySelector("#rcScope").addEventListener("click", (e) => { const b = e.target.closest("button"); if (!b) return; scope = b.dataset.s; m.querySelectorAll("#rcScope button").forEach((x) => x.classList.toggle("on", x === b)); });
        m.querySelector("#rcGo").onclick = () => {
          const [h, sa, b] = val(); if (!h && !sa && !b) return close();
          pushHistory();
          (scope === "all" ? arts : [t]).forEach((x) => adjustTexture(x, h, sa, b));
          close(); rebuild(); changed(); S.toast(scope === "all" ? `Recoloured ${arts.length} textures. Undo with Ctrl+Z.` : `Recoloured ${t.name}.`);
        };
        draw();
      });
  }

  function variantModal() {
    const t = tex(); if (!t || t.kind !== "art") return;
    const text = (t.layers.find((l) => l.type === "text") || {}).text || t.name.toUpperCase();
    modal("Make a variant", `<p class="hint" style="margin-bottom:12px">A copy with new text and colours, for ranks that come in steps (VIP → VIP+ → MVP).</p>
      <div class="rc-grid">
        <div class="rc-previews"><figure><canvas class="pixel" id="vaBefore"></canvas><figcaption>${esc(t.name)}</figcaption></figure><figure><canvas class="pixel" id="vaAfter"></canvas><figcaption id="vaCap"></figcaption></figure></div>
        <div class="props-grid">
          <label class="field">Text<input id="vaText" value="${esc(text)}+" maxlength="40"></label>
          <label class="field">Name<input id="vaName" value="${esc(freeName(t.name + "_plus"))}" maxlength="32"></label>
          <label class="field full">Hue <span class="hint" id="vaHv">40°</span><input type="range" id="vaHue" min="-180" max="180" value="40" class="rc-hue"></label>
          <label class="field full">Brightness <span class="hint" id="vaBv">0</span><input type="range" id="vaBri" min="-100" max="100" value="0"></label>
        </div></div>${ICON_NOTE}`,
      `<button class="btn" data-close>Cancel</button><button class="btn primary" id="vaGo">Create variant</button>`, (m, close) => {
        const make = () => {
          const c = cloneTex(t); c.id = E.uid(); c.char = 0; c.layers.forEach((l) => (l.id = E.uid()));
          const tl = c.layers.find((l) => l.type === "text"); if (tl) tl.text = m.querySelector("#vaText").value;
          adjustTexture(c, +m.querySelector("#vaHue").value, 0, +m.querySelector("#vaBri").value);
          c.name = freeName(m.querySelector("#vaName").value || t.name + "_plus");
          return c;
        };
        const draw = () => { m.querySelector("#vaHv").textContent = m.querySelector("#vaHue").value + "°"; m.querySelector("#vaBv").textContent = m.querySelector("#vaBri").value; m.querySelector("#vaCap").textContent = m.querySelector("#vaName").value; previewInto(m.querySelector("#vaAfter"), make()); };
        previewInto(m.querySelector("#vaBefore"), t);
        m.querySelectorAll("input").forEach((i) => i.addEventListener("input", draw));
        m.querySelector("#vaGo").onclick = () => { const c = make(); close(); addTexture(c); S.toast(`Created ${c.name}.`); };
        draw();
      });
  }

  /** PNG downloads at a bigger size, for Discord role icons, the website or a forum. */
  function pngModal() {
    const t = tex(), arts = project.textures.filter((x) => x.kind === "art");
    modal("Download PNG", `<div class="props-grid">
        <div class="field full">Size<div class="seg" id="pnScale">${[1, 2, 4, 8, 16].map((n) => `<button type="button" data-n="${n}" class="${n === 4 ? "on" : ""}">${n}×</button>`).join("")}</div>
        <span class="hint">1× is the real pixel size used in the pack. Bigger sizes keep the pixels sharp (no blur).</span></div>
        <figure class="full rc-one"><canvas class="pixel" id="pnPrev"></canvas><figcaption id="pnCap"></figcaption></figure></div>`,
      `<button class="btn" id="pnAll">All ${arts.length} textures (.zip)</button>${t && t.kind === "art" ? `<button class="btn primary" id="pnOne">Download ${esc(t.name)}.png</button>` : ""}`, (m, close) => {
        let n = 4;
        const big = (x) => { const r = E.render(x), c = document.createElement("canvas"); c.width = r.w * n; c.height = r.h * n; const g = c.getContext("2d"); g.imageSmoothingEnabled = false; g.drawImage(r.buf.toCanvas(), 0, 0, c.width, c.height); return c; };
        const blob = (c) => new Promise((res) => c.toBlob(res, "image/png"));
        const show = () => { if (!t || t.kind !== "art") return; const c = big(t), p = m.querySelector("#pnPrev"); p.width = c.width; p.height = c.height; p.getContext("2d").drawImage(c, 0, 0); m.querySelector("#pnCap").textContent = `${c.width} × ${c.height} px`; };
        m.querySelector("#pnScale").addEventListener("click", (e) => { const b = e.target.closest("button"); if (!b) return; n = +b.dataset.n; m.querySelectorAll("#pnScale button").forEach((x) => x.classList.toggle("on", x === b)); show(); });
        const one = m.querySelector("#pnOne");
        if (one) one.onclick = async () => { await S.download(`${t.name}${n > 1 ? "@" + n + "x" : ""}.png`, await blob(big(t))); close(); };
        m.querySelector("#pnAll").onclick = async () => {
          const files = [];
          for (const x of arts) files.push({ name: `${x.name}${n > 1 ? "@" + n + "x" : ""}.png`, data: new Uint8Array(await (await blob(big(x))).arrayBuffer()) });
          await S.download(`${(project.name || "ranks").toLowerCase().replace(/[^a-z0-9]+/g, "-")}-png-${n}x.zip`, window.ZIP.zip(files));
          close(); S.toast(`Downloaded ${files.length} PNGs.`);
        };
        show();
      });
  }

  /** Swatches of every colour in the texture; click one to swap it everywhere in the texture. */
  function colorsRow(t) {
    const list = usedColors(t);
    if (!list.length) return "";
    return `<div class="field full">Colours in this texture <span class="hint">click one to change it everywhere</span><div class="tex-colors" id="texColors">${list.map((h) => `<button type="button" class="tex-color" data-hex="${h}" style="background:${h}" title="${h}" aria-label="Change ${h}"></button>`).join("")}</div></div>`;
  }

  function renderTexSettings() {
    const t = tex(), box = $("texSettings");
    if (!t) { box.innerHTML = ""; return; }
    if (t.kind === "space") {
      box.innerHTML = `<div class="block-head"><h3>Gap</h3><button class="btn sm danger" id="texDel">Delete</button></div>
        <div class="props-grid"><label class="field">Name<input data-t="name" value="${esc(t.name)}"></label><label class="field">Character<input data-t="char" value="${E.hex4(t.char)}" maxlength="4"></label>
        <label class="field full">Width in pixels (negative pulls things closer)<input data-t="advance" type="number" min="-64" max="128" value="${t.advance}"></label></div>
        <p class="hint">Use it between textures, e.g. <code>:admin::${esc(t.name)}::heart:</code>.</p>`;
    } else {
      const r = E.render(t), d = E.displayOf(t, r.h);
      box.innerHTML = `<div class="block-head"><h3>Texture</h3><div class="layer-add"><button class="btn sm" id="texTpl">Template</button><button class="btn sm" id="texRecolour" title="Hue, saturation and brightness for this texture or all of them">Recolour</button><button class="btn sm" id="texVariant" title="A copy with new text and colours, e.g. VIP+ from VIP">Variant</button><button class="btn sm" id="texPng" title="Download PNGs at any size">PNG</button><button class="btn sm" id="texDup">Duplicate</button><button class="btn sm danger" id="texDel">Delete</button></div></div>
        <div class="props-grid">
          <label class="field">Name<input data-t="name" value="${esc(t.name)}" maxlength="32"></label>
          <label class="field">Character<input data-t="char" value="${E.hex4(t.char)}" maxlength="4"></label>
          <label class="check full"><input type="checkbox" data-t="size.fit" ${t.size.fit ? "checked" : ""}> Resize to fit text and icons</label>
          ${t.size.fit ? `<label class="field">Padding X<input type="number" data-t="layout.padX" min="0" max="16" value="${t.layout.padX | 0}"></label><label class="field">Padding Y<input type="number" data-t="layout.padY" min="0" max="8" value="${t.layout.padY | 0}"></label>`
          : `<label class="field">Width<input type="number" data-t="size.w" min="1" max="256" value="${t.size.w}"></label><label class="field">Height<input type="number" data-t="size.h" min="1" max="256" value="${t.size.h}"></label>`}
          <label class="field">Gap between items<input type="number" data-t="layout.gap" min="0" max="16" value="${t.layout.gap | 0}"></label>
          <span></span>
          <label class="check full"><input type="checkbox" data-t="display.auto" ${t.display.auto !== false ? "checked" : ""}> In-game size: 1:1 pixels, centred on the text line</label>
          ${t.display.auto !== false ? `<p class="hint full">Shows ${d.height}px tall, ascent ${d.ascent}. A text line is about 9px.</p>`
          : `<label class="field">Height in game<input type="number" data-t="display.height" min="1" max="256" value="${d.height}"></label><label class="field">Ascent<input type="number" data-t="display.ascent" min="-64" max="256" value="${d.ascent}"></label>`}
          ${colorsRow(t)}
        </div>${r.h > 12 ? `<p class="hint" style="color:var(--warn)">Textures over 12px tall push chat and tab lines apart.</p>` : ""}`;
      $("texTpl").onclick = () => templatesModal(true);
      $("texPng").onclick = pngModal;
      $("texRecolour").onclick = recolourModal;
      $("texVariant").onclick = variantModal;
      const tc = $("texColors");
      if (tc) tc.addEventListener("click", (e) => {
        const b = e.target.closest(".tex-color"); if (!b) return;
        const from = b.dataset.hex;
        S.ColorWheel.open({ anchor: b, value: from, title: "Replace " + from, button: "Replace",
          onPick(to) { if (to === from) return; pushHistory(); swapColor(t, from, to); renderTexSettings(); renderProps(); changed(); S.toast(`Changed ${from} to ${to}.`); } });
      });
      $("texDup").onclick = () => { const c = cloneTex(t); c.id = E.uid(); c.name = freeName(t.name); c.char = 0; c.layers.forEach((l) => (l.id = E.uid())); addTexture(c); };
    }
    $("texDel").onclick = () => { pushHistory(); const i = project.textures.indexOf(t); project.textures.splice(i, 1); const n = project.textures[Math.min(i, project.textures.length - 1)]; project.selected = n ? n.id : null; selectTexture(project.selected); S.toast(`Deleted ${t.name}. Undo with Ctrl+Z.`); };
    box.querySelectorAll("[data-t]").forEach((el) => {
      el.addEventListener("focus", pushHistory);
      el.addEventListener(el.type === "checkbox" ? "change" : "input", () => {
        const path = el.dataset.t;
        if (el.type === "checkbox") { if (el.type === "checkbox") pushHistory(); setPath(t, path, el.checked); if (path === "size.fit" && !el.checked) { const r = E.render(t); t.size.w = r.w; t.size.h = r.h; } if (path === "display.auto" && !el.checked) { const r = E.render(t); t.display = Object.assign(t.display, E.displayOf(Object.assign({}, t, { display: { auto: true } }), r.h), { auto: false }); } renderTexSettings(); changed(); renderTexList(); return; }
        if (path === "name") { t.name = el.value.toLowerCase().replace(/[^a-z0-9_-]/g, ""); renderTexListSoon(); }
        else if (path === "char") { const v = parseInt(el.value, 16); if (v >= 0xe000 && v <= 0xf8ff) t.char = v; renderTexListSoon(); }
        else setPath(t, path, el.type === "number" ? clampNum(el) : el.value);
        changed();
      });
    });
  }
  let tlTimer = null;
  function renderTexListSoon() { clearTimeout(tlTimer); tlTimer = setTimeout(() => { renderTexList(); refresh(); }, 300); }
  function clampNum(el) { let v = parseInt(el.value, 10); if (isNaN(v)) v = 0; if (el.min !== "") v = Math.max(+el.min, v); if (el.max !== "") v = Math.min(+el.max, v); return v; }
  function getPath(o, p) { return p.split(".").reduce((a, k) => (a == null ? a : a[k]), o); }
  function setPath(o, p, v) { const ks = p.split("."), last = ks.pop(); const tgt = ks.reduce((a, k) => (a[k] == null ? (a[k] = {}) : a[k]), o); tgt[last] = v; }

  /* ================= Layers ================= */
  const KIND = { pixel: "Pixels", text: "Text", icon: "Icon", frame: "Background" };
  function renderLayers() {
    const t = tex(), box = $("layers");
    const can = t && t.kind === "art";
    document.querySelectorAll("[data-add-layer], #layerUp, #layerDown, #layerDup, #layerRaster, #layerDel").forEach((b) => (b.disabled = !can));
    if (!can) { box.innerHTML = `<p class="hint">Gaps have no layers.</p>`; return; }
    box.innerHTML = [...t.layers].reverse().map((l) => `<div class="layer" role="option" draggable="true" data-id="${l.id}" aria-selected="${l.id === st.layerId}">
      <button class="mini ${l.visible ? "" : "off"}" data-act="vis" title="${l.visible ? "Hide" : "Show"}" aria-label="Toggle visibility">${l.visible ? "◉" : "○"}</button>
      <button class="mini ${l.locked ? "" : "off"}" data-act="lock" title="${l.locked ? "Unlock" : "Lock"}" aria-label="Toggle lock">${l.locked ? "🔒︎" : "🔓︎"}</button>
      <canvas aria-hidden="true"></canvas>
      <span><span class="name">${esc(l.name)}</span><span class="kind">${KIND[l.type]}${l.opacity < 100 ? " · " + l.opacity + "%" : ""}</span></span>
      <button class="mini" data-act="rename" title="Rename" aria-label="Rename layer">✎</button></div>`).join("") || `<p class="hint">No layers. Add one above.</p>`;
    box.querySelectorAll(".layer").forEach((el) => {
      const l = t.layers.find((q) => q.id === el.dataset.id);
      el.addEventListener("click", (e) => {
        const act = e.target.closest("[data-act]");
        if (act && act.dataset.act === "vis") { pushHistory(); l.visible = !l.visible; renderLayers(); changed(); return; }
        if (act && act.dataset.act === "lock") { l.locked = !l.locked; renderLayers(); autosave(); return; }
        if (act && act.dataset.act === "rename") { renameLayer(el, l); return; }
        selectLayer(l.id);
      });
      el.addEventListener("dblclick", () => renameLayer(el, l));
      el.addEventListener("dragstart", (e) => { el.classList.add("dragging"); e.dataTransfer.setData("text/plain", l.id); e.dataTransfer.effectAllowed = "move"; });
      el.addEventListener("dragend", () => el.classList.remove("dragging"));
      el.addEventListener("dragover", (e) => e.preventDefault());
      el.addEventListener("drop", (e) => {
        e.preventDefault();
        const from = t.layers.findIndex((q) => q.id === e.dataTransfer.getData("text/plain")), to = t.layers.findIndex((q) => q.id === l.id);
        if (from < 0 || from === to) return;
        pushHistory(); const [m] = t.layers.splice(from, 1); t.layers.splice(to, 0, m); renderLayers(); changed();
      });
    });
    refresh();
  }
  function renameLayer(el, l) {
    const name = el.querySelector(".name"), input = document.createElement("input");
    input.value = l.name; input.style.minHeight = "24px"; input.style.padding = "2px 5px";
    name.replaceWith(input); input.focus(); input.select();
    const done = () => { const v = input.value.trim(); if (v && v !== l.name) { pushHistory(); l.name = v.slice(0, 40); autosave(); } renderLayers(); renderProps(); };
    input.addEventListener("blur", done); input.addEventListener("keydown", (e) => { if (e.key === "Enter") input.blur(); if (e.key === "Escape") { input.value = l.name; input.blur(); } e.stopPropagation(); });
  }
  function selectLayer(id) { commitFloating(); st.layerId = id; st.sel = null; renderLayers(); renderProps(); }
  function addLayer(type, props) {
    const t = tex(); if (!t || t.kind !== "art") return null;
    pushHistory();
    const l = E.layer(type, props);
    if (type === "text") l.text = t.name.toUpperCase();
    const i = Math.max(0, t.layers.findIndex((q) => q.id === st.layerId));
    if (type === "frame") t.layers.unshift(l); else t.layers.splice(t.layers.length ? i + 1 : 0, 0, l);
    st.layerId = l.id; renderLayers(); renderProps(); changed();
    return l;
  }
  document.querySelectorAll("[data-add-layer]").forEach((b) => b.onclick = () => {
    if (b.dataset.addLayer === "icon") iconModal((key) => addLayer("icon", { icon: key, name: key.startsWith("my:") ? "My icon" : PX.ICONS[key].name }));
    else addLayer(b.dataset.addLayer);
  });
  function moveLayer(d) { const t = tex(), i = t.layers.findIndex((q) => q.id === st.layerId), j = i + d; if (i < 0 || j < 0 || j >= t.layers.length) return; pushHistory(); [t.layers[i], t.layers[j]] = [t.layers[j], t.layers[i]]; renderLayers(); changed(); }
  $("layerUp").onclick = () => moveLayer(1);
  $("layerDown").onclick = () => moveLayer(-1);
  $("layerDup").onclick = () => { const t = tex(), l = layer(); if (!l) return; pushHistory(); const c = strip(l); if (l.buf) c.buf = l.buf.clone(); c.id = E.uid(); c.name = l.name + " copy"; t.layers.splice(t.layers.indexOf(l) + 1, 0, c); st.layerId = c.id; renderLayers(); renderProps(); changed(); };
  $("layerDel").onclick = () => { const t = tex(), l = layer(); if (!l) return; pushHistory(); const i = t.layers.indexOf(l); t.layers.splice(i, 1); const n = t.layers[Math.min(i, t.layers.length - 1)]; st.layerId = n ? n.id : null; renderLayers(); renderProps(); changed(); };
  $("layerRaster").onclick = () => rasterize(layer());
  function rasterize(l) {
    const t = tex(); if (!l || l.type === "pixel") return;
    const r = E.render(t), p = r.parts.find((q) => q.layer === l);
    pushHistory();
    const buf = new PX.Buffer(r.w, r.h); if (p && p.buf) buf.draw(p.buf, p.x || 0, p.y || 0);
    if (t.size.fit) { t.size.fit = false; t.size.w = r.w; t.size.h = r.h; }
    const px = E.layer("pixel", { name: l.name, buf, opacity: l.opacity, visible: l.visible });
    t.layers.splice(t.layers.indexOf(l), 1, px); st.layerId = px.id;
    rebuild(); autosave(); S.toast("Turned into pixels. The texture no longer resizes to its content.");
  }

  /* ================= Properties ================= */
  function fillEditor(path, fill) {
    const cols = fill.colors.map((c, i) => `<input type="color" data-color="${i}" value="${c.slice(0, 7)}" aria-label="Colour ${i + 1}">`).join("");
    return `<div class="fill-editor" data-fill="${path}"><div class="seg"><button data-ftype="solid" class="${fill.type !== "gradient" ? "on" : ""}">Solid</button><button data-ftype="gradient" class="${fill.type === "gradient" ? "on" : ""}">Gradient</button></div>
      ${fill.type === "gradient" ? `<div class="seg"><button data-fdir="h" class="${fill.dir === "h" ? "on" : ""}">→</button><button data-fdir="v" class="${fill.dir === "v" ? "on" : ""}">↓</button><button data-fdir="d" class="${fill.dir === "d" ? "on" : ""}">↘</button></div>` : ""}
      <div class="fill-colors">${cols}${fill.type === "gradient" ? `<button class="btn sm icon-btn" data-fadd title="Add colour" ${fill.colors.length >= 4 ? "disabled" : ""}>+</button><button class="btn sm icon-btn" data-fdel title="Remove colour" ${fill.colors.length <= 2 ? "disabled" : ""}>−</button>` : ""}</div></div>`;
  }
  function fxEditor(fx) {
    return `<div class="fx"><h4>Effects</h4>
      <div class="fx-row"><label class="check"><input type="checkbox" data-l="effects.outline.on" ${fx.outline.on ? "checked" : ""}> Outline</label><input type="color" data-l="effects.outline.color" value="${fx.outline.color.slice(0, 7)}"><label class="check"><input type="checkbox" data-l="effects.outline.diagonal" ${fx.outline.diagonal ? "checked" : ""}> Corners</label></div>
      <div class="fx-row"><label class="check"><input type="checkbox" data-l="effects.shadow.on" ${fx.shadow.on ? "checked" : ""}> Shadow</label><input type="color" data-l="effects.shadow.color" value="${fx.shadow.color.slice(0, 7)}"><span class="props-grid"><input type="number" data-l="effects.shadow.dx" min="-3" max="3" value="${fx.shadow.dx}" title="Shadow x"><input type="number" data-l="effects.shadow.dy" min="-3" max="3" value="${fx.shadow.dy}" title="Shadow y"></span></div>
      <div class="fx-row"><label class="check"><input type="checkbox" data-l="effects.highlight.on" ${fx.highlight.on ? "checked" : ""}> Highlight</label><span></span><input type="range" data-l="effects.highlight.strength" min="5" max="90" value="${fx.highlight.strength}" title="Highlight strength"></div></div>`;
  }
  function renderProps() {
    const l = layer(), box = $("props"), t = tex();
    if (!t || t.kind !== "art" || !l) { box.innerHTML = `<h3>Properties</h3><p class="hint">${t && t.kind === "art" ? "Select a layer to edit it." : ""}</p>`; return; }
    const common = `<div class="block-head"><h3>${esc(l.name)}</h3><span class="chip">${KIND[l.type]}</span></div>
      <label class="field">Opacity · ${l.opacity}%<input type="range" data-l="opacity" min="0" max="100" value="${l.opacity}"></label>
      ${l.type === "text" || l.type === "icon" ? `<label class="check"><input type="checkbox" data-l="flow" ${l.flow ? "checked" : ""}> Line up with the other items (auto layout)</label>
      <div class="props-grid"><label class="field">${l.flow ? "Nudge X" : "X"}<input type="number" data-l="x" min="-128" max="256" value="${l.x}"></label><label class="field">${l.flow ? "Nudge Y" : "Y"}<input type="number" data-l="y" min="-64" max="256" value="${l.y}"></label></div>` : ""}`;
    let body = "";
    if (l.type === "text") {
      body = `<label class="field">Text <span class="hint">Insert icons as <code>:name:</code></span><textarea data-l="text" rows="2" maxlength="60">${esc(l.text)}</textarea></label>
        <div class="props-grid"><label class="field">Font<select data-l="font">${PX.FONTS.map((f) => `<option value="${f.id}" ${f.id === l.font ? "selected" : ""}>${f.name}</option>`).join("")}</select></label>
        <label class="field">Size<select data-l="scale" data-num><option value="1" ${l.scale === 1 ? "selected" : ""}>1×</option><option value="2" ${l.scale === 2 ? "selected" : ""}>2×</option></select></label>
        <label class="field">Letter spacing<input type="number" data-l="spacing" min="0" max="6" value="${l.spacing}"></label>
        <div class="layer-actions" style="align-self:end"><button class="btn sm" id="insertIcon">Insert icon</button><button class="btn sm" id="insertGlyph" title="Insert a glyph texture of this project as :name:">Glyph…</button></div></div>
        <label class="field">Colour</label>${fillEditor("fill", l.fill)}`;
    } else if (l.type === "icon") {
      const lib = !String(l.icon).startsWith("my:");
      body = `<div class="props-grid"><button class="btn sm full" id="pickIcon">Change icon (${esc(lib ? (PX.ICONS[l.icon] || {}).name || l.icon : "my icon")})</button>
        ${lib ? `<label class="field">Main colour<input type="color" data-l="color" value="${(l.color || PX.ICONS[l.icon].primary).slice(0, 7)}"></label>
        <label class="field">Outline colour<input type="color" data-l="outlineColor" value="${l.outlineColor.slice(0, 7)}"></label>
        <label class="check"><input type="checkbox" data-l="outline" ${l.outline ? "checked" : ""}> Outline</label><label class="check"><input type="checkbox" data-l="shade" ${l.shade ? "checked" : ""}> Shading</label>` : ""}
        <label class="field">Size<select data-l="scale" data-num><option value="1" ${l.scale === 1 ? "selected" : ""}>1×</option><option value="2" ${l.scale === 2 ? "selected" : ""}>2×</option></select></label></div>`;
    } else if (l.type === "frame") {
      body = `<div class="props-grid"><label class="field">Shape<select data-l="style">${E.FRAME_STYLES.map(([v, n]) => `<option value="${v}" ${v === l.style ? "selected" : ""}>${n}</option>`).join("")}</select></label>
        <label class="check" style="align-self:end"><input type="checkbox" data-l="bevel" ${l.bevel ? "checked" : ""}> Bevel</label></div>
        <label class="field">Fill</label>${fillEditor("fill", l.fill)}
        <div class="fx"><div class="fx-row"><label class="check"><input type="checkbox" data-l="border.on" ${l.border.on ? "checked" : ""}> Border</label><input type="color" data-l="border.color" value="${l.border.color.slice(0, 7)}"><label class="field">Width<input type="number" data-l="border.width" min="1" max="3" value="${l.border.width}"></label></div></div>
        <div class="props-grid"><label class="field">Pattern<select data-l="pattern.type">${E.PATTERNS.map(([v, n]) => `<option value="${v}" ${v === l.pattern.type ? "selected" : ""}>${n}</option>`).join("")}</select></label>
        <label class="field">Pattern colour<input type="color" data-l="pattern.color" value="${l.pattern.color.slice(0, 7)}"></label>
        <label class="field full">Pattern strength · ${l.pattern.opacity}%<input type="range" data-l="pattern.opacity" min="0" max="100" value="${l.pattern.opacity}"></label></div>`;
    } else {
      body = `<p class="hint">Draw with the tools above the canvas. Right-click erases.</p><div class="layer-actions"><button class="btn sm" id="pxImport">Import PNG here</button><button class="btn sm" id="pxClear">Clear layer</button></div>`;
    }
    box.innerHTML = common + body + (l.type !== "frame" ? fxEditor(l.effects) : "");
    box.querySelectorAll("[data-l]").forEach((el) => {
      el.addEventListener("focus", pushHistory);
      el.addEventListener(el.type === "checkbox" || el.tagName === "SELECT" ? "change" : "input", () => {
        if (el.type === "checkbox" || el.tagName === "SELECT") pushHistory();
        const v = el.type === "checkbox" ? el.checked : el.type === "number" || el.type === "range" || el.dataset.num !== undefined ? clampNum(el) : el.value;
        setPath(l, el.dataset.l, v);
        if (el.dataset.l === "opacity") el.parentElement.firstChild.textContent = "Opacity · " + v + "%";
        if (el.type === "checkbox" || el.tagName === "SELECT") renderProps();
        if (el.dataset.l === "opacity" || el.dataset.l === "flow") renderLayers();
        changed();
        if (el.type === "color") remember(el.value);
      });
    });
    box.querySelectorAll("[data-fill]").forEach((fe) => {
      const f = getPath(l, fe.dataset.fill);
      fe.querySelectorAll("[data-ftype]").forEach((b) => b.onclick = () => { pushHistory(); f.type = b.dataset.ftype; if (f.type === "gradient" && f.colors.length < 2) f.colors.push(PX.hex(PX.darken(PX.rgba(f.colors[0]), 0.35))); if (f.type === "solid") f.colors = f.colors.slice(0, 1); f.dir = f.dir || "h"; renderProps(); changed(); });
      fe.querySelectorAll("[data-fdir]").forEach((b) => b.onclick = () => { pushHistory(); f.dir = b.dataset.fdir; renderProps(); changed(); });
      fe.querySelectorAll("[data-color]").forEach((c) => { c.addEventListener("focus", pushHistory); c.addEventListener("input", () => { f.colors[+c.dataset.color] = c.value; changed(); }); c.addEventListener("change", () => remember(c.value)); });
      const add = fe.querySelector("[data-fadd]"); if (add) add.onclick = () => { pushHistory(); f.colors.push(f.colors[f.colors.length - 1]); renderProps(); changed(); };
      const del = fe.querySelector("[data-fdel]"); if (del) del.onclick = () => { pushHistory(); f.colors.pop(); renderProps(); changed(); };
    });
    const ins = $("insertIcon"); if (ins) ins.onclick = () => iconModal((key) => { pushHistory(); l.text += ":" + key + ":"; renderProps(); changed(); });
    const ig = $("insertGlyph"); if (ig) ig.onclick = () => openGlyphLibrary({ tab: "fav" });
    const pick = $("pickIcon"); if (pick) pick.onclick = () => iconModal((key) => { pushHistory(); l.icon = key; l.color = ""; if (!key.startsWith("my:")) l.name = PX.ICONS[key].name; renderProps(); renderLayers(); changed(); });
    const pxi = $("pxImport"); if (pxi) pxi.onclick = async () => { const [f] = await S.pickFiles("image/png"); if (!f) return; const b = await PX.bufferFromDataURL(await S.readDataURL(f)); pushHistory(); l.buf.draw(b, 0, 0); changed(); };
    const pxc = $("pxClear"); if (pxc) pxc.onclick = () => { pushHistory(); l.buf = new PX.Buffer(l.buf.w, l.buf.h); changed(); };
  }

  /* ================= Colours ================= */
  function remember(c) { st.recent = [c, ...st.recent.filter((x) => x !== c)].slice(0, 10); renderSwatches(); }
  function renderSwatches() {
    $("swatches").innerHTML = st.recent.map((c) => `<button style="background:${c}" title="${c}" data-c="${c}" aria-label="Use colour ${c}"></button>`).join("");
    $("swatches").querySelectorAll("button").forEach((b) => b.onclick = () => { st.color = b.dataset.c; $("color").value = st.color; st.alpha = 255; $("alpha").value = 255; });
  }
  $("color").addEventListener("input", (e) => { st.color = e.target.value; });
  $("color").addEventListener("change", (e) => remember(e.target.value));
  $("alpha").addEventListener("input", (e) => { st.alpha = +e.target.value; });
  $("fillShapes").onclick = () => { st.filled = !st.filled; $("fillShapes").classList.toggle("on", st.filled); $("fillShapes").setAttribute("aria-pressed", st.filled); };
  const drawColor = () => PX.rgba(st.color, st.alpha);

  /* ================= Tools ================= */
  const TOOLS = [
    ["pencil", "Pencil (B)", "b", '<path d="M4 20l4-1 11-11-3-3L5 16z"/><path d="M14 6l3 3"/>'],
    ["eraser", "Eraser (E)", "e", '<path d="M8 20h12"/><path d="M4 15l9-9 6 6-7 7H8z"/>'],
    ["fill", "Fill bucket (G)", "g", '<path d="M5 12l7-7 7 7-7 7z"/><path d="M19 15c1 1.5 2 3 0 4"/>'],
    ["picker", "Colour picker (I)", "i", '<path d="M14 4l6 6-9 9H5v-6z"/><path d="M12 6l6 6"/>'],
    ["line", "Line (L)", "l", '<path d="M5 19L19 5"/>'],
    ["rect", "Rectangle (U)", "u", '<rect x="4" y="6" width="16" height="12"/>'],
    ["ellipse", "Ellipse (O)", "o", '<ellipse cx="12" cy="12" rx="8" ry="6"/>'],
    ["select", "Select (M): drag to select, drag inside to move, Del clears, Ctrl+C/V copies", "m", '<rect x="4" y="5" width="16" height="14" stroke-dasharray="3 2"/>'],
    ["move", "Move (V): moves text, icons or the pixels of a layer", "v", '<path d="M12 3v18M3 12h18M12 3l-3 3M12 3l3 3M12 21l-3-3M12 21l3-3M3 12l3-3M3 12l3 3M21 12l-3-3M21 12l-3 3"/>'],
  ];
  $("tools").innerHTML = TOOLS.map(([id, label, , path]) => `<button class="btn icon-btn" data-tool="${id}" title="${label}" aria-label="${label}"><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">${path}</svg></button>`).join("");
  $("tools").querySelectorAll("button").forEach((b) => b.onclick = () => setTool(b.dataset.tool));
  function setTool(id) {
    if (id !== "select") commitFloating();
    st.tool = id;
    $("tools").querySelectorAll("button").forEach((b) => b.classList.toggle("on", b.dataset.tool === id));
    $("toolHint").textContent = { pencil: "Left click draws, right click erases.", eraser: "Click or drag to erase.", fill: "Fills connected pixels of the same colour.", picker: "Picks a colour from the texture.", line: "Drag to draw a line.", rect: "Drag a rectangle. ◼ fills it.", ellipse: "Drag an ellipse. ◼ fills it.", select: "Drag to select. Drag inside to move. Del, Ctrl+C, Ctrl+V, Enter to place.", move: "Drag to move the selected layer." }[id];
    view.style.cursor = id === "move" ? "move" : "crosshair";
    refresh();
  }

  function cellAt(e) { const r = view.getBoundingClientRect(); return { x: Math.floor((e.clientX - r.left) / (r.width / view.width) / st.zoom), y: Math.floor((e.clientY - r.top) / (r.height / view.height) / st.zoom) }; }
  /** The pixel layer to draw on, creating one above the current layer if needed. */
  function drawLayer() {
    const t = tex(); if (!t || t.kind !== "art") return null;
    let l = layer();
    if (l && l.locked) { S.toast("This layer is locked. Unlock it in the layers list.", "bad"); return null; }
    if (!l || l.type !== "pixel") {
      l = addLayer("pixel", { name: "Pixels" });
      E.render(t);
      S.toast("Added a pixel layer to draw on.");
    }
    return l;
  }
  function plotTo(l, pts, erase) { const c = erase ? [0, 0, 0, 0] : drawColor(); for (const [x, y] of pts) { if (erase || st.alpha === 255) l.buf.set(x, y, c); else l.buf.blend(x, y, c); } }
  function inRect(p, r) { return r && p.x >= r.x && p.y >= r.y && p.x < r.x + r.w && p.y < r.y + r.h; }

  view.addEventListener("contextmenu", (e) => e.preventDefault());
  view.addEventListener("pointerdown", (e) => {
    const t = tex(); if (!t || t.kind !== "art") return;
    view.focus(); view.setPointerCapture(e.pointerId);
    const p = cellAt(e), erase = st.tool === "eraser" || e.button === 2;
    if (st.tool === "picker") { const c = (lastRender || E.render(t)).buf.get(p.x, p.y); if (c[3]) { st.color = PX.hex(c); st.alpha = c[3]; $("color").value = st.color; $("alpha").value = c[3]; remember(st.color); setTool("pencil"); } return; }
    if (st.tool === "move") {
      const l = layer(); if (!l || l.locked || l.type === "frame") return;
      pushHistory(); st.drag = { kind: "move", start: p, x: l.x, y: l.y, orig: l.buf ? l.buf.clone() : null }; return;
    }
    if (st.tool === "select") {
      const l = layer();
      if (st.floating && inRect(p, { x: st.floating.x, y: st.floating.y, w: st.floating.buf.w, h: st.floating.buf.h })) { st.drag = { kind: "float", start: p, x: st.floating.x, y: st.floating.y }; return; }
      if (st.sel && inRect(p, st.sel) && l && l.type === "pixel" && !l.locked) {
        pushHistory();
        const buf = l.buf.crop(st.sel);
        for (let y = 0; y < st.sel.h; y++) for (let x = 0; x < st.sel.w; x++) l.buf.set(st.sel.x + x, st.sel.y + y, [0, 0, 0, 0]);
        st.floating = { buf, x: st.sel.x, y: st.sel.y, layerId: l.id }; st.sel = null;
        st.drag = { kind: "float", start: p, x: st.floating.x, y: st.floating.y }; refresh(); return;
      }
      commitFloating(); st.sel = null; st.drag = { kind: "select", start: p }; refresh(); return;
    }
    const l = drawLayer(); if (!l) return;
    if (st.tool === "fill") { pushHistory(); PX.floodFill(l.buf, p.x, p.y, erase ? [0, 0, 0, 0] : drawColor()); changed(); return; }
    pushHistory();
    if (st.tool === "pencil" || st.tool === "eraser") { plotTo(l, [[p.x, p.y]], erase); st.drag = { kind: "paint", last: p, erase }; changed(); return; }
    st.drag = { kind: "shape", start: p, end: p, erase, preview: [] };
    shapePreview();
  });
  view.addEventListener("pointermove", (e) => {
    const p = cellAt(e);
    if (!st.hover || st.hover.x !== p.x || st.hover.y !== p.y) { st.hover = p; $("cursorPos").textContent = `x ${p.x}  y ${p.y}`; if (!st.drag) refresh(); }
    const d = st.drag; if (!d) return;
    const l = layer();
    if (d.kind === "paint" && l) { const pts = []; PX.line(d.last.x, d.last.y, p.x, p.y, (x, y) => pts.push([x, y])); plotTo(l, pts, d.erase); d.last = p; changed(); }
    else if (d.kind === "shape") { d.end = p; shapePreview(); }
    else if (d.kind === "select") { st.sel = { x: Math.min(d.start.x, p.x), y: Math.min(d.start.y, p.y), w: Math.abs(p.x - d.start.x) + 1, h: Math.abs(p.y - d.start.y) + 1 }; refresh(); }
    else if (d.kind === "float") { st.floating.x = d.x + p.x - d.start.x; st.floating.y = d.y + p.y - d.start.y; refresh(); }
    else if (d.kind === "move" && l) {
      const dx = p.x - d.start.x, dy = p.y - d.start.y;
      if (l.type === "pixel") { l.buf = d.orig.resized(d.orig.w, d.orig.h, dx, dy); } else { l.x = d.x + dx; l.y = d.y + dy; }
      changed();
    }
  });
  function shapePreview() {
    const d = st.drag, pts = [];
    const plot = (x, y) => pts.push([x, y]);
    if (st.tool === "line") PX.line(d.start.x, d.start.y, d.end.x, d.end.y, plot);
    else if (st.tool === "rect") PX.rectPoints(d.start.x, d.start.y, d.end.x, d.end.y, st.filled, plot);
    else PX.ellipsePoints(d.start.x, d.start.y, d.end.x, d.end.y, st.filled, plot);
    d.preview = pts; refresh();
  }
  view.addEventListener("pointerup", () => {
    const d = st.drag; st.drag = null;
    if (!d) return;
    if (d.kind === "shape") { const l = layer(); if (l && l.type === "pixel") plotTo(l, d.preview, d.erase); changed(); }
    if (d.kind === "move") { renderProps(); autosave(); }
    if (d.kind === "select" && st.sel && st.sel.w * st.sel.h <= 1) st.sel = null;
    refresh();
  });
  view.addEventListener("pointerleave", () => { st.hover = null; $("cursorPos").textContent = "–"; refresh(); });

  function commitFloating(silent) {
    if (!st.floating) return;
    const t = tex(), l = t && t.layers.find((q) => q.id === st.floating.layerId);
    if (l && l.buf) l.buf.draw(st.floating.buf, st.floating.x, st.floating.y);
    st.sel = { x: st.floating.x, y: st.floating.y, w: st.floating.buf.w, h: st.floating.buf.h };
    st.floating = null;
    if (!silent) changed();
  }
  function copySel() { const l = layer(); if (st.floating) st.clipboard = st.floating.buf.clone(); else if (st.sel && l && l.buf) st.clipboard = l.buf.crop(st.sel); else return; S.toast("Copied."); }
  function pasteSel() {
    if (!st.clipboard) return;
    const l = drawLayer(); if (!l) return;
    pushHistory(); setTool("select");
    st.floating = { buf: st.clipboard.clone(), x: st.sel ? st.sel.x : 0, y: st.sel ? st.sel.y : 0, layerId: l.id }; st.sel = null; refresh();
  }
  function deleteSel() {
    if (st.floating) { st.floating = null; refresh(); autosave(); return; }
    const l = layer(); if (!st.sel || !l || l.type !== "pixel" || l.locked) return;
    pushHistory(); for (let y = 0; y < st.sel.h; y++) for (let x = 0; x < st.sel.w; x++) l.buf.set(st.sel.x + x, st.sel.y + y, [0, 0, 0, 0]); changed();
  }

  /* ================= Zoom ================= */
  function setZoom(z) { st.zoom = Math.max(1, Math.min(48, z)); refresh(); }
  function fitZoom() { const t = tex(); if (!t || t.kind !== "art") return; const r = E.render(t), box = $("scroll"); setZoom(Math.max(1, Math.floor(Math.min((box.clientWidth - 80) / r.w, (box.clientHeight - 80) / r.h)))); }
  $("zoomIn").onclick = () => setZoom(st.zoom + (st.zoom >= 8 ? 4 : 1));
  $("zoomOut").onclick = () => setZoom(st.zoom - (st.zoom > 8 ? 4 : 1));
  $("zoomFit").onclick = fitZoom;
  $("gridBtn").onclick = () => { st.grid = !st.grid; $("gridBtn").classList.toggle("on", st.grid); refresh(); };
  $("scroll").addEventListener("wheel", (e) => { if (!e.ctrlKey && !e.metaKey) return; e.preventDefault(); setZoom(st.zoom + (e.deltaY < 0 ? 1 : -1) * (st.zoom >= 8 ? 2 : 1)); }, { passive: false });
  $("undoBtn").onclick = undo; $("redoBtn").onclick = redo;

  document.addEventListener("keydown", (e) => {
    if (e.target.closest("input, textarea, select, [contenteditable]") || document.querySelector(".modal-back")) return;
    const k = e.key.toLowerCase(), mod = e.ctrlKey || e.metaKey;
    if (mod && k === "z") { e.preventDefault(); e.shiftKey ? redo() : undo(); return; }
    if (mod && k === "y") { e.preventDefault(); redo(); return; }
    if (mod && k === "c") { e.preventDefault(); copySel(); return; }
    if (mod && k === "v") { e.preventDefault(); pasteSel(); return; }
    if (mod && k === "s") { e.preventDefault(); saveProject(); return; }
    if (mod) return;
    const tool = TOOLS.find((t) => t[2] === k); if (tool) { setTool(tool[0]); return; }
    if (k === "delete" || k === "backspace") { deleteSel(); return; }
    if (k === "escape") { st.floating = null; st.sel = null; refresh(); return; }
    if (k === "enter") { commitFloating(); return; }
    if (k === "+" || k === "=") setZoom(st.zoom + 2);
    if (k === "-") setZoom(st.zoom - 2);
    if (k === "0") fitZoom();
    if (k === "#") $("gridBtn").click();
  });

  /* ================= Modals ================= */
  function modal(title, body, foot, mount) {
    const back = document.createElement("div");
    back.className = "modal-back";
    back.innerHTML = `<div class="modal" role="dialog" aria-modal="true" aria-label="${esc(title)}"><div class="panel-head"><h3>${esc(title)}</h3><button class="btn sm ghost" data-close>Close</button></div><div class="panel-body">${body}</div>${foot ? `<div class="modal-foot">${foot}</div>` : ""}</div>`;
    document.body.appendChild(back);
    const close = () => { back.remove(); document.removeEventListener("keydown", esc_); };
    const esc_ = (e) => { if (e.key === "Escape") close(); };
    document.addEventListener("keydown", esc_);
    back.addEventListener("click", (e) => { if (e.target === back || e.target.closest("[data-close]")) close(); });
    if (mount) mount(back.querySelector(".modal"), close);
    const first = back.querySelector("input, button:not([data-close])"); if (first) first.focus();
    return close;
  }
  function confirmModal(title, text, okLabel, onOk) {
    modal(title, `<p>${esc(text)}</p>`, `<button class="btn" data-close>Cancel</button><button class="btn primary" id="okBtn">${esc(okLabel)}</button>`, (m, close) => { m.querySelector("#okBtn").onclick = () => { close(); onOk(); }; });
  }

  function templatesModal(applyToCurrent) {
    const t = tex();
    const mainText = (t && t.layers && (t.layers.find((l) => l.type === "text") || {}).text) || (t ? t.name.toUpperCase() : "RANK");
    let chosen = (t && t.template) || "classic";
    modal("Templates", `<label class="field" style="max-width:320px;margin-bottom:14px">Rank text<input id="tplText" value="${esc(mainText)}" maxlength="40"></label><div class="tpl-grid" id="tplGrid"></div>`,
      `<span class="hint" style="margin-right:auto">Everything stays editable afterwards: text, colours, icons and layers.</span>${t && t.kind === "art" ? `<button class="btn" id="tplApply">Apply to “${esc(t.name)}”</button>` : ""}<button class="btn primary" id="tplNew">Add as new texture</button>`,
      (m, close) => {
        const draw = () => {
          const text = m.querySelector("#tplText").value || "RANK";
          m.querySelector("#tplGrid").innerHTML = E.TEMPLATES.map((x) => `<button class="tpl ${x.id === chosen ? "on" : ""}" data-id="${x.id}"><div class="art"><canvas></canvas></div><b>${esc(x.name)}</b><span>${esc(x.desc)}</span></button>`).join("");
          m.querySelectorAll(".tpl").forEach((b) => {
            const r = E.render(E.fromTemplate(b.dataset.id, "p", text));
            const c = b.querySelector("canvas"), sc = Math.max(1, Math.min(4, Math.floor(170 / r.w), Math.floor(56 / r.h)));
            c.width = r.w * sc; c.height = r.h * sc; const x = c.getContext("2d"); x.imageSmoothingEnabled = false; x.drawImage(r.buf.toCanvas(), 0, 0, c.width, c.height);
            b.onclick = () => { chosen = b.dataset.id; m.querySelectorAll(".tpl").forEach((q) => q.classList.toggle("on", q === b)); };
            b.ondblclick = () => m.querySelector(applyToCurrent && t ? "#tplApply" : "#tplNew").click();
          });
        };
        m.querySelector("#tplText").addEventListener("input", draw);
        draw();
        const apply = m.querySelector("#tplApply");
        if (apply) apply.onclick = () => { pushHistory(); const n = E.fromTemplate(chosen, t.name, m.querySelector("#tplText").value || "RANK"); t.layers = n.layers; t.layout = n.layout; t.size = n.size; t.template = chosen; t.display = { auto: true, height: 9, ascent: 8 }; close(); selectTexture(t.id); };
        m.querySelector("#tplNew").onclick = () => { const text = m.querySelector("#tplText").value || "RANK"; close(); addTexture(E.fromTemplate(chosen, freeName(text), text)); };
      });
  }

  function rankSetModal() {
    modal("Rank set", `<p class="hint" style="margin-bottom:12px">Make a matching texture for each rank in one go. One rank per line.</p>
      <div class="props-grid"><label class="field">Ranks<textarea id="rsNames" rows="6" spellcheck="false">ADMIN\nMOD\nPATRON\nHELPER</textarea><span class="hint">Add a colour after a rank to use it, e.g. <code>VIP #55FF55</code>.</span><button type="button" class="btn sm" id="rsYml" style="justify-self:start">Load from ranks.yml</button></label>
      <div class="field">Template<select id="rsTpl">${E.TEMPLATES.map((x) => `<option value="${x.id}">${esc(x.name)}</option>`).join("")}</select>
      <label class="check" style="margin-top:8px"><input type="checkbox" id="rsTint" checked> Give each rank its own colour (where the template allows)</label></div></div>`,
      `<button class="btn" data-close>Cancel</button><button class="btn primary" id="rsGo">Create textures</button>`, (m, close) => {
        m.querySelector("#rsYml").onclick = async () => {
          const [f] = await S.pickFiles(".yml,.yaml"); if (!f) return;
          try {
            const doc = window.jsyaml.load(await f.text()) || {}, ranks = doc.ranks || {};
            const rows = Object.entries(ranks).filter(([, r]) => r && r["show-prefix"] !== false && r.prefix)
              .sort((a, b) => (b[1].weight || 0) - (a[1].weight || 0))
              .map(([k, r]) => `${String(r.prefix).replace(/<[^>]*>|&[0-9a-fk-or]/gi, "").trim()}${/^#[0-9a-f]{6}$/i.test(r["prefix-color"] || "") ? " " + r["prefix-color"].toUpperCase() : ""} ${k}`);
            if (!rows.length) return S.toast("No ranks with a prefix in that file.", "bad");
            m.querySelector("#rsNames").value = rows.join("\n");
            S.toast(`Loaded ${rows.length} ranks from ${f.name}.`);
          } catch (e) { S.toast("Couldn't read that file: " + e.message, "bad"); }
        };
        m.querySelector("#rsGo").onclick = () => {
          // "TEXT", "TEXT #RRGGBB" or "TEXT #RRGGBB name" (ranks.yml lines keep the rank's own key as the name).
          const lines = m.querySelector("#rsNames").value.split("\n").map((s) => s.trim()).filter(Boolean).slice(0, 30).map((l) => {
            const mm = l.match(/^(.*?)\s+(#[0-9a-f]{6})(?:\s+([a-z0-9_-]+))?$/i);
            return mm ? { text: mm[1], color: mm[2], key: mm[3] } : { text: l };
          });
          const names = lines.map((x) => x.text);
          const tpl = m.querySelector("#rsTpl").value, tint = m.querySelector("#rsTint").checked;
          const hues = ["#e5483a", "#18b5d6", "#f39c12", "#3d7be0", "#8e4bff", "#2dd4a3", "#ff5fb7", "#7f8c8d"];
          pushHistory();
          let last = null;
          lines.forEach((x, i) => { last = E.fromTemplate(tpl, freeName(x.key || x.text), x.text, x.color || (tint ? hues[i % hues.length] : undefined)); project.textures.push(last); });
          E.assignChars(project); close(); if (last) selectTexture(last.id); S.toast(`Created ${names.length} textures.`);
        };
      });
  }

  function iconModal(onPick) {
    let cat = "Weapons";
    modal("Icon library", `<div class="lib-tabs" id="libTabs"></div><div class="lib-grid" id="libGrid"></div>`,
      `<span class="hint" style="margin-right:auto">Upload PNG icons to reuse them in every texture of this project.</span><button class="btn" id="libUpload">Upload PNG icons</button>`, (m, close) => {
        const draw = () => {
          m.querySelector("#libTabs").innerHTML = [...PX.ICON_CATEGORIES, "My icons"].map((c) => `<button class="btn sm ${c === cat ? "on" : ""}" data-cat="${c}">${c}</button>`).join("");
          m.querySelectorAll("[data-cat]").forEach((b) => b.onclick = () => { cat = b.dataset.cat; draw(); });
          let items;
          if (cat === "My icons") items = project.myIcons.map((ic) => ({ key: "my:" + ic.id, name: ic.name, mine: true }));
          else items = Object.entries(PX.ICONS).filter(([, v]) => v.cat === cat).map(([k, v]) => ({ key: k, name: v.name }));
          m.querySelector("#libGrid").innerHTML = items.map((it) => `<div class="lib-item" role="button" tabindex="0" data-key="${it.key}"><canvas></canvas><span>${esc(it.name)}</span>${it.mine ? `<button class="btn sm ghost danger" data-del="${it.key}">Remove</button>` : ""}</div>`).join("") || `<p class="hint">No icons uploaded yet.</p>`;
          m.querySelectorAll(".lib-item").forEach((el) => {
            const b = E.iconSource({ icon: el.dataset.key, outline: true, shade: true, color: "", outlineColor: "#1b1b1f" }), c = el.querySelector("canvas");
            const sc = Math.max(1, Math.min(6, Math.floor(48 / Math.max(b.w, b.h)))); c.width = b.w * sc; c.height = b.h * sc;
            const x = c.getContext("2d"); x.imageSmoothingEnabled = false; x.drawImage(b.toCanvas(), 0, 0, c.width, c.height);
            const pickIt = (e) => { if (e.target.closest("[data-del]")) return; close(); onPick(el.dataset.key); };
            el.addEventListener("click", pickIt); el.addEventListener("keydown", (e) => { if (e.key === "Enter") pickIt(e); });
          });
          m.querySelectorAll("[data-del]").forEach((b) => b.onclick = () => { project.myIcons = project.myIcons.filter((i) => "my:" + i.id !== b.dataset.del); autosave(); draw(); });
        };
        m.querySelector("#libUpload").onclick = async () => {
          const files = await S.pickFiles("image/png", true);
          for (const f of files) {
            try {
              const png = await S.readDataURL(f), buf = await PX.bufferFromDataURL(png);
              if (buf.w > 64 || buf.h > 64) { S.toast(f.name + " is over 64×64; icons should be small.", "bad"); continue; }
              const ic = { id: E.uid(), name: f.name.replace(/\.png$/i, "").slice(0, 24), png };
              project.myIcons.push(ic); E.registerMyIcon(ic, buf);
            } catch (e) { S.toast("Couldn't read " + f.name, "bad"); }
          }
          cat = "My icons"; autosave(); draw();
        };
        draw();
      });
  }

  function packModal() {
    const p = project.pack;
    modal("Pack settings", `<div class="props-grid">
      <label class="field">Pack description<input id="pDesc" value="${esc(p.description)}" maxlength="80"></label>
      <label class="field">Font id<input id="pFont" value="${esc(p.font)}"></label>
      <label class="field">Min pack format<input id="pMin" type="number" min="1" value="${p.min}"></label>
      <label class="field">Max pack format<input id="pMax" type="number" min="1" value="${p.max}"></label>
      <div class="field full">Server logo (shown by %logo% in the tab list and as the sidebar title)<div class="layer-actions"><label class="check"><input type="checkbox" id="pLogoOn" ${(p.logo || {}).on !== false ? "checked" : ""}> Add it to the pack</label><img id="pLogoImg" alt="" style="width:32px;height:32px;image-rendering:pixelated;border-radius:4px"><button class="btn sm" id="pLogo">Choose PNG (e.g. server-icon.png)</button><button class="btn sm" id="pLogoReset">Use the PHUWMC logo</button></div><span class="hint">Added as the glyphs logo and logo_hud, so the plugin shows it whoever sends the pack (e.g. Minehut's Resource Packs page).</span></div>
      <div class="field full">Pack icon (shown in the resource pack list)<div class="layer-actions"><button class="btn sm" id="pIcon">Choose PNG</button><button class="btn sm" id="pIconClear" ${p.icon ? "" : "disabled"}>Use the first texture</button><span class="hint">${p.icon ? "Custom icon set." : "Using the first texture."}</span></div></div></div>
      <div class="divider"></div><p class="hint">Minecraft 26.3 uses pack format 97. Keep the font id phuwmc:ranks unless you need another; the plugin reads it from the pack. Textures get the private-use characters U+E000 onwards, shown next to each texture.</p>`,
      `<button class="btn" data-close>Cancel</button><button class="btn primary" id="pSave">Save</button>`, (m, close) => {
        let icon = p.icon, logoPng = (p.logo || {}).png || null;
        const logoImg = m.querySelector("#pLogoImg"), showLogo = () => { logoImg.src = logoPng || window.PHUWMC_LOGO_PNG; };
        showLogo();
        m.querySelector("#pLogo").onclick = async () => { const [f] = await S.pickFiles("image/png"); if (f) { logoPng = await S.readDataURL(f); showLogo(); S.toast("Server logo chosen."); } };
        m.querySelector("#pLogoReset").onclick = () => { logoPng = null; showLogo(); S.toast("Using the PHUWMC logo."); };
        m.querySelector("#pIcon").onclick = async () => { const [f] = await S.pickFiles("image/png"); if (f) { icon = await S.readDataURL(f); S.toast("Pack icon chosen."); } };
        m.querySelector("#pIconClear").onclick = () => { icon = null; S.toast("Using the first texture as the icon."); };
        m.querySelector("#pSave").onclick = () => {
          p.description = m.querySelector("#pDesc").value; p.font = m.querySelector("#pFont").value.trim().toLowerCase();
          p.min = Math.max(1, parseInt(m.querySelector("#pMin").value, 10) || 97); p.max = Math.max(p.min, parseInt(m.querySelector("#pMax").value, 10) || p.min); p.icon = icon;
          p.logo = { on: m.querySelector("#pLogoOn").checked, png: logoPng };
          autosave(); close(); S.toast("Pack settings saved.");
        };
      });
  }

  /* ================= Files ================= */
  $("projectName").value = project.name;
  $("projectName").addEventListener("input", (e) => { project.name = e.target.value || "Untitled"; autosave(); });
  $("packBtn").onclick = packModal;
  async function saveProject() {
    commitFloating();
    const name = (project.name || "rank-studio").replace(/[^A-Za-z0-9 _.-]/g, "").trim() || "rank-studio";
    await S.download(name + ".phuwmcpack", new Blob([JSON.stringify(E.serialize(project))], { type: "application/json" }));
    S.toast("Project saved as " + name + ".phuwmcpack. Open it again with Open.");
  }
  $("saveBtn").onclick = saveProject;
  $("exportBtn").onclick = async () => {
    commitFloating();
    const problems = E.problems(project);
    if (problems.length) { modal("Fix these before exporting", `<ul>${problems.map((p) => `<li>${esc(p)}</li>`).join("")}</ul>`, `<button class="btn primary" data-close>OK</button>`); return; }
    try {
      const blob = await E.buildPack(project);
      window.__lastPack = blob;
      if (await S.download("phuwmcpack.zip", blob)) S.toast(`Exported phuwmcpack.zip (${Math.ceil(blob.size / 1024)} KB, ${project.textures.length} textures). Upload it on your host's Resource Packs page (e.g. Minehut) and restart, or put it in plugins/PHUWMC/resourcepack/ and run /resourcepack reload.`);
    } catch (e) { S.toast("Export failed: " + e.message, "bad"); }
  };
  async function loadProject(p, label) {
    project = p; hist.undo.length = 0; hist.redo.length = 0; E.useProject(project);
    if (!project.selected && project.textures[0]) project.selected = project.textures[0].id;
    $("projectName").value = project.name; selectTexture(project.selected); autosave.flush(); S.toast(label);
  }
  $("openBtn").onclick = () => modal("Open", `<div class="tpl-grid">
      <button class="tpl" id="oFile"><b>Open a file</b><span>A Rank Studio project (.phuwmcpack) or any pack ZIP made by PHUWMC tools, including the classic generator.</span></button>
      <button class="tpl" id="oNew"><b>New empty project</b><span>Start from nothing. The current project is replaced (save it first if you want to keep it).</span></button>
      <button class="tpl" id="oSample"><b>Sample project</b><span>ADMIN, MOD, PATRON and Helper ranks, a heart and a gap.</span></button></div>`, "", (m, close) => {
      m.querySelector("#oFile").onclick = async () => {
        const [f] = await S.pickFiles(".phuwmcpack,.json,.zip");
        if (!f) return;
        close();
        try {
          const p = /\.zip$/i.test(f.name) ? await E.importPack(await S.readBuffer(f)) : await E.deserialize(JSON.parse(await S.readText(f)));
          loadProject(p, `Opened ${f.name}: ${p.textures.length} textures.`);
        } catch (e) { S.toast("Couldn't open " + f.name + ": " + e.message, "bad"); }
      };
      m.querySelector("#oNew").onclick = () => { close(); confirmModal("Start a new project?", "The current project will be replaced. Save it first if you want to keep it.", "Start new", () => { const p = E.newProject(); loadProject(p, "Started a new project."); templatesModal(); }); };
      m.querySelector("#oSample").onclick = () => { close(); confirmModal("Open the sample project?", "The current project will be replaced. Save it first if you want to keep it.", "Open sample", () => loadProject(E.sampleProject(), "Opened the sample project.")); };
    });

  /* ================= Glyph Library ================= */
  // Glyphs are added as textures with one pixel layer; RankEngine picks a free name and character.
  function addGlyphs(items) {
    const GL = window.GlyphPicker;
    if (!items.length || !GL) return [];
    pushHistory();
    let added;
    try { added = items.map((it) => E.addGlyphTexture(project, GL.glyphSpec(it))); } catch (e) { S.toast(e.message, "bad"); return []; }
    selectTexture(added[added.length - 1].id);
    S.toast(added.length === 1 ? `Added ${added[0].name} as U+${E.hex4(added[0].char)}. Use it as :${added[0].name}:.` : `Added ${added.length} glyphs to the project.`);
    return added;
  }
  function openGlyphLibrary(o) {
    const GL = window.GlyphPicker;
    if (!GL) return;
    commitFloating();
    const editing = layer() && layer().type === "text" ? { layer: layer(), tex: tex() } : null;
    GL.open(Object.assign({
      mode: "pack", title: editing ? `Glyph Library · inserting into “${editing.layer.name}”` : "Glyph Library",
      getProject: () => project,
      onAddToPack: (items) => addGlyphs(items),
      onPick: (it, info) => {
        if (it.kind === "unicode") { GL.copy(it.char, it.char); S.toast("Unicode symbols need no texture: paste " + it.char + " straight into chat or a config."); return false; }
        if (info.inPack) {
          if (editing && info.texture.id !== editing.tex.id) { insertToken(editing, info.name); return; }
          selectTexture(info.texture.id); return;
        }
        addGlyphs([it]);
      },
      // While a text layer is selected, glyphs already in the project can go into its text.
      actions: (it, info) => !editing || !info.inPack || info.texture.id === editing.tex.id ? [] :
        [{ label: `Insert :${info.name}:`, primary: true, run: (i, inf, api) => { insertToken(editing, inf.name); if (api.close) api.close(); } }],
    }, o || {}));
  }
  function insertToken(editing, name) {
    if (!project.textures.includes(editing.tex)) return;
    pushHistory();
    editing.layer.text += `:${name}:`;
    if (project.selected !== editing.tex.id) selectTexture(editing.tex.id);
    st.layerId = editing.layer.id; rebuild(); changed();
    S.toast(`Inserted :${name}: into “${editing.layer.name}”.`);
  }
  $("glyphLibBtn").onclick = () => openGlyphLibrary();

  // The Glyph Library can add textures to the saved project from another tab: load them when we come back.
  async function checkExternal() {
    const saved = await S.store.get(KEY);
    if (!saved || !saved.externalEdit || saved.externalEdit <= externalSeen) return;
    externalSeen = saved.externalEdit;
    try { loadProject(await E.deserialize(saved), "Loaded the glyphs added in the Glyph Library."); } catch (e) { /* keep the open project */ }
  }
  window.addEventListener("focus", checkExternal);
  document.addEventListener("visibilitychange", () => { if (!document.hidden) checkExternal(); });

  /* ================= Preview ================= */
  const scene = $("scene");
  const glyphs = () => { const m = new Map(); for (const t of project.textures) { if (t.kind === "space") m.set(t.name, { space: t.advance }); else { const r = E.render(t); m.set(t.name, { buf: r.buf, d: E.displayOf(t, r.h) }); } } return m; };
  function tokens(str, G) { const out = [], re = /:([a-z0-9_-]{1,32}):/g; let last = 0, m; while ((m = re.exec(str))) { if (m.index > last) out.push({ t: str.slice(last, m.index) }); const g = G.get(m[1]); out.push(g ? { g } : { t: m[0] }); last = re.lastIndex; } if (last < str.length) out.push({ t: str.slice(last) }); return out; }
  function runW(toks) { let w = 0; for (const k of toks) { if (k.g) w += k.g.space != null ? k.g.space : Math.round(k.g.buf.w * k.g.d.height / k.g.buf.h) + 1; else w += PX.measureText(k.t, { font: "standard" }).w + 1; } return Math.max(0, w - 1); }
  function drawRun(ctx, toks, x, base, color) {
    for (const k of toks) {
      if (k.g) { if (k.g.space != null) { x += k.g.space; continue; } const h = k.g.d.height, w = Math.round(k.g.buf.w * h / k.g.buf.h); ctx.drawImage(k.g.buf.toCanvas(), x, base - k.g.d.ascent, w, h); x += w + 1; continue; }
      const m = PX.measureText(k.t, { font: "standard" }); if (!m.w) { x += 4; continue; }
      const b = new PX.Buffer(m.w + 1, 8); PX.drawText(b, k.t, 1, 1, { font: "standard", fill: { type: "solid", colors: ["#3f3f3f"] } }); PX.drawText(b, k.t, 0, 0, { font: "standard", fill: { type: "solid", colors: [color] } });
      ctx.drawImage(b.toCanvas(), x, base - 7); x += m.w + 1;
    }
  }
  function drawPreview() {
    const box = scene.parentElement; if (!box.clientWidth) return;
    const s = box.clientWidth >= 700 && box.clientHeight >= 300 ? 3 : 2, w = Math.ceil(box.clientWidth / s), h = Math.ceil(box.clientHeight / s);
    scene.width = w; scene.height = h; const x = scene.getContext("2d"); x.imageSmoothingEnabled = false;
    const BG = { day: ["#7f9cff", "#cbdcff"], sunset: ["#3b2a6b", "#ff9a5a"], night: ["#05060f", "#1b2350"], nether: ["#2a0505", "#6b1a10"], end: ["#120d1c", "#2d2340"], dark: ["#15171d", "#15171d"], light: ["#e9ebf0", "#ffffff"] }[$("pvBg").value] || ["#7f9cff", "#cbdcff"];
    const sky = x.createLinearGradient(0, 0, 0, h); sky.addColorStop(0, BG[0]); sky.addColorStop(1, BG[1]); x.fillStyle = sky; x.fillRect(0, 0, w, h);
    const gy = h - 12; x.fillStyle = "#3a3c42"; x.fillRect(0, gy, w, 12); x.fillStyle = "#5b5e66"; x.fillRect(0, gy, w, 1);
    const G = glyphs(), name = $("pvName").value || "Player", col = $("pvColor").value, tag = tokens($("pvTag").value, G);
    const arts = project.textures.filter((t) => t.kind === "art").slice(0, h > 120 ? 5 : 4), names = ["Phuw", "Player2", "Player3", "Steve_01", "Alex"];
    const rows = arts.map((t, i) => [{ g: G.get(t.name) }, { t: " " + names[i] }]);
    const tw = Math.max(70, ...rows.map((r) => runW(r) + 6)), tx = 6, ty = 6;
    x.fillStyle = "rgba(0,0,0,.45)"; x.fillRect(tx - 2, ty - 2, tw + 4, rows.length * 11 + 3);
    rows.forEach((r, i) => { x.fillStyle = "rgba(255,255,255,.12)"; x.fillRect(tx, ty + i * 11, tw, 10); drawRun(x, r, tx + 2, ty + i * 11 + 8, "#ffffff"); });
    const px = Math.round(w * 0.72), P = (c, a, b, ww, hh) => { x.fillStyle = c; x.fillRect(px + a, gy - b, ww, hh); };
    P("#2f4a9a", -4, 12, 4, 12); P("#263c80", 0, 12, 4, 12); P("#2aa198", -4, 24, 8, 12); P("#c69c78", -8, 24, 4, 12); P("#c69c78", 4, 24, 4, 12); P("#c69c78", -4, 32, 8, 8); P("#5a3a22", -4, 32, 8, 3); P("#fff", -2, 28, 2, 1); P("#fff", 1, 28, 2, 1);
    const label = (toks, top, color) => { const lw = runW(toks) + 2, lx = px - Math.round(lw / 2); x.fillStyle = "rgba(0,0,0,.28)"; x.fillRect(lx, top - 1, lw, 10); drawRun(x, toks, lx + 1, top + 7, color || "#ffffff"); };
    label([{ t: name }], gy - 46, "#ffffff");
    if (tag.length) label(tag, gy - 58);
    const lines = [[...tag, { t: " " }, { t: name, c: col }, { t: ": " + $("pvMsg").value }]];
    arts.slice(1, 3).forEach((t, i) => lines.push([{ g: G.get(t.name) }, { t: " " + names[i + 1] + ": " + ["nice build!", "gg"][i] }]));
    const cy = gy - 4 - lines.length * 11;
    lines.forEach((l, i) => {
      x.fillStyle = "rgba(0,0,0,.5)"; x.fillRect(2, cy + i * 11 - 1, Math.max(150, runW(l) + 6), 11);
      let xx = 4; for (const k of l) { drawRun(x, [k], xx, cy + i * 11 + 8, k.c || "#ffffff"); xx += runW([k]) + 1; }
    });
    // Gallery of every texture, actual pixels at 3x.
    const gal = $("gallery");
    if (gal.childElementCount !== project.textures.length) gal.innerHTML = project.textures.map(() => `<figure><canvas class="pixel"></canvas><figcaption></figcaption></figure>`).join("");
    project.textures.forEach((t, i) => {
      const fig = gal.children[i], c = fig.querySelector("canvas"), cap = fig.querySelector("figcaption");
      cap.textContent = t.kind === "space" ? `:${t.name}: gap ${t.advance}px` : `:${t.name}:`;
      if (t.kind === "space") { c.width = 1; c.height = 1; return; }
      const g = G.get(t.name), sc = 3; c.width = g.buf.w * sc; c.height = g.buf.h * sc;
      const cx = c.getContext("2d"); cx.imageSmoothingEnabled = false; cx.drawImage(g.buf.toCanvas(), 0, 0, c.width, c.height);
    });
  }
  ["pvTag", "pvName", "pvColor", "pvMsg", "pvBg"].forEach((id) => $(id).addEventListener("input", refresh));
  $("pvToggle").onclick = () => { const b = $("pvBody"), hide = !b.hidden; b.hidden = hide; $("pvToggle").textContent = hide ? "Show" : "Hide"; $("pvToggle").setAttribute("aria-expanded", !hide); refresh(); };
  new ResizeObserver(refresh).observe(scene.parentElement);

  /* ================= Start ================= */
  renderSwatches(); setTool("pencil"); rebuild();
  requestAnimationFrame(fitZoom);
  window.__rankStudio = { get project() { return project; }, E, undo, redo, setTool, selectLayer, addLayer, rasterize, fitZoom, st, openGlyphLibrary, addGlyphs, checkExternal };
})();
