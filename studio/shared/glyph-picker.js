/* PHUWMC Creator Studio - Glyph Library browser, shared by every tool.

   GlyphPicker.open({mode, title, onPick, onAddToPack, getProject, actions, kind, onPackChanged}) -> {close}
     mode "browse": look, copy, favourite and add pixel glyphs to the Rank Studio project.
     mode "pack":   Rank Studio. Picking adds the glyph to the open project (onAddToPack does the adding).
     mode "insert": an editor with text. Picking calls onPick(item, info) so the tool inserts it.
   GlyphPicker.mount(element, opts) puts the same browser into a page (the Glyph Library tool).
   GlyphPicker.createGlyph({initial}) opens the pixel editor for "My glyphs".

   Data: presets from shared/glyph-presets.js, favourites in IndexedDB "glyph-library:favourites",
   custom glyphs in "glyph-library:custom". Pixel glyphs go into the Rank Studio project
   ("rank-studio:project") through RankEngine.addGlyphTexture, so character allocation stays in one place.
   Needs: studio.js, pixel.js, glyph-presets.js; rank-studio/engine.js for anything to do with the pack. */
(function () {
  "use strict";
  const S = window.STUDIO, PX = window.PX;
  const esc = (s) => S.esc(s);
  const GP = (window.GlyphPicker = {});
  const FAV_KEY = "glyph-library:favourites", CUSTOM_KEY = "glyph-library:custom", RS_KEY = "rank-studio:project";
  const hex4 = (n) => (n || 0).toString(16).toUpperCase().padStart(4, "0");
  const ICON = {
    search: '<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="11" cy="11" r="6.5"/><path d="M16 16l4.5 4.5"/></svg>',
    star: '<svg viewBox="0 0 24 24" width="15" height="15" aria-hidden="true"><path d="M12 3.2l2.7 5.6 6.1.8-4.5 4.2 1.1 6.1L12 17l-5.4 2.9 1.1-6.1-4.5-4.2 6.1-.8z" fill="currentColor"/></svg>',
    starOff: '<svg viewBox="0 0 24 24" width="15" height="15" aria-hidden="true"><path d="M12 3.2l2.7 5.6 6.1.8-4.5 4.2 1.1 6.1L12 17l-5.4 2.9 1.1-6.1-4.5-4.2 6.1-.8z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"/></svg>',
    copy: '<svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true"><rect x="8" y="8" width="12" height="12" rx="2"/><path d="M16 8V5a1 1 0 0 0-1-1H5a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1h3"/></svg>',
    plus: '<svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M12 5v14M5 12h14"/></svg>',
    check: '<svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg>',
  };

  /* ================= Data ================= */
  const P = () => window.GLYPH_PRESETS || { pixel: [], unicode: [], categories: [] };
  let favs = null, customs = null, itemCache = null;

  function presetItem(p) {
    return { key: "p:" + p.id, kind: "pixel", id: p.id, name: p.name, category: p.category, sub: p.sub, tags: p.tags, w: p.w, h: p.h, height: p.height, ascent: p.ascent, glyphName: p.id, preset: p.id, src: p };
  }
  function unicodeItem(u) {
    return { key: "u:" + u.code.toString(16), kind: "unicode", id: u.id, name: u.name, category: u.category, sub: u.sub, tags: u.tags, char: u.char, code: u.code };
  }
  function customItem(c) {
    return { key: "c:" + c.id, kind: "custom", id: c.id, name: c.label || c.name, category: c.category || "Miscellaneous", sub: "My glyphs", tags: c.tags || [], w: c.w, h: c.h, height: c.height, ascent: c.ascent, glyphName: c.name, preset: "custom:" + c.id, src: c, buf: c.buf };
  }
  GP.items = function () {
    if (!itemCache) itemCache = [...P().pixel.map(presetItem), ...P().unicode.map(unicodeItem)];
    return itemCache.concat((customs || []).map(customItem));
  };
  GP.isPixel = (it) => it && (it.kind === "pixel" || it.kind === "custom");
  /** Preview backgrounds: where a glyph ends up in game. */
  const BGS = [["checker", "Grid"], ["chat", "Chat"], ["menu", "Menu"], ["tooltip", "Tooltip"], ["light", "Light"]];
  const stage = { bg: "checker" };
  try { const b = localStorage.getItem("glyph-library:preview-bg"); if (BGS.some(([i]) => i === b)) stage.bg = b; } catch (e) { /* private mode */ }

  async function loadFavs() { const f = await S.store.get(FAV_KEY); favs = new Set(Array.isArray(f) ? f : []); return favs; }
  async function saveFavs() { await S.store.set(FAV_KEY, [...favs]); summary(); }
  /** The Studio home page shows this under the Glyph Library card. */
  function summary() {
    const f = favs ? favs.size : 0, c = customs ? customs.length : 0;
    S.store.set("glyph-library:summary", { name: "Glyph Library", detail: `${f} favourite${f === 1 ? "" : "s"} · ${c} of your own`, time: Date.now() });
  }
  async function loadCustoms() {
    const raw = await S.store.get(CUSTOM_KEY), list = [];
    for (const c of Array.isArray(raw) ? raw : []) {
      try { list.push(Object.assign({}, c, { buf: await PX.bufferFromDataURL(c.png) })); } catch (e) { /* skip a broken image */ }
    }
    customs = list;
    return customs;
  }
  async function saveCustoms() { await S.store.set(CUSTOM_KEY, customs.map((c) => { const o = Object.assign({}, c); delete o.buf; return o; })); summary(); }
  GP.reload = async function () { await Promise.all([loadFavs(), loadCustoms()]); };
  GP.favourites = () => favs || new Set();
  GP.customs = () => customs || [];
  GP.toggleFavourite = async function (key) {
    if (!favs) await loadFavs();
    if (favs.has(key)) favs.delete(key); else favs.add(key);
    await saveFavs();
    return favs.has(key);
  };

  const urlCache = new Map();
  /** The glyph's pixels (pixel presets and custom glyphs). */
  GP.bufferOf = function (it) {
    if (it.kind === "custom") return it.buf.clone();
    if (it.kind === "pixel") return P().render(it.src);
    return null;
  };
  GP.dataURL = function (it) {
    const k = it.key + (it.kind === "custom" ? ":" + (it.src.updated || 0) : "");
    if (!urlCache.has(k)) urlCache.set(k, GP.bufferOf(it).toDataURL());
    return urlCache.get(k);
  };

  /** Search: every word must match the name, id, tags, category, sub-category, character or U+ code. */
  GP.search = function (items, query) {
    const q = String(query || "").trim().toLowerCase();
    if (!q) return items;
    if ([...q].length === 1 && !/[a-z0-9]/.test(q)) return items.filter((it) => it.char === query.trim());
    const words = q.split(/\s+/);
    return items.filter((it) => {
      const hay = [it.name, it.id, it.glyphName, it.category, it.sub, ...(it.tags || []), it.char || "", it.code ? "u+" + hex4(it.code).toLowerCase() : "", it.kind === "unicode" ? "unicode vanilla" : "pixel pack"].join(" ").toLowerCase();
      return words.every((w) => hay.includes(w) || (it.char && it.char === w));
    });
  };

  /* ================= Rank Studio project ================= */
  const E = () => window.RankEngine;
  GP.loadStoredProject = async function () {
    if (!E()) return null;
    const saved = await S.store.get(RS_KEY);
    if (!saved) return null;
    try { return await E().deserialize(saved); } catch (e) { return null; }
  };
  GP.saveStoredProject = async function (project) {
    const data = E().serialize(project);
    data.externalEdit = Date.now(); // tells an open Rank Studio tab to reload
    await S.store.set(RS_KEY, data);
    await S.store.set("rank-studio:summary", { name: project.name, detail: project.textures.length + " textures", time: Date.now() });
  };
  /** Map preset reference -> texture for the project's glyph textures. */
  GP.packIndex = function (project) {
    const m = new Map();
    if (project) for (const t of project.textures) if (t.preset && !m.has(t.preset)) m.set(t.preset, t);
    // A texture opened from a pack ZIP has no preset reference; one named exactly like a library
    // glyph is that glyph, so the library shows it as already in the pack.
    if (project) for (const t of project.textures) if (!t.preset && t.kind !== "space" && !m.has(t.name) && P().pixel.some((x) => x.id === t.name)) m.set(t.name, t);
    return m;
  };
  GP.glyphSpec = (it) => ({ name: it.glyphName, buffer: GP.bufferOf(it), height: it.height, ascent: it.ascent, preset: it.preset });
  /** Adds pixel glyphs to the autosaved Rank Studio project. Already added ones are skipped. */
  GP.addToStoredProject = async function (items) {
    if (!E()) throw new Error("Rank Studio's engine isn't loaded on this page.");
    let project = await GP.loadStoredProject();
    if (!project) project = E().newProject();
    const idx = GP.packIndex(project), added = [];
    for (const it of items) {
      if (!GP.isPixel(it) || idx.has(it.preset)) continue;
      const tex = E().addGlyphTexture(project, GP.glyphSpec(it));
      idx.set(it.preset, tex); added.push(tex);
    }
    if (added.length) await GP.saveStoredProject(project);
    return { project, added };
  };
  /** Information about an item against a project: the name to use in text and whether it's in the pack. */
  GP.infoOf = function (it, project, index) {
    if (it.kind === "unicode") return { kind: "unicode", char: it.char, text: it.char, inPack: false, needsPack: false };
    const tex = index ? index.get(it.preset) : null;
    const name = tex ? tex.name : project && E() ? E().uniqueName(project, it.glyphName) : it.glyphName;
    return { kind: "pixel", name, inPack: !!tex, texture: tex || null, char: tex ? String.fromCharCode(tex.char) : null, code: tex ? tex.char : null, token: `<glyph:${name}>`, shortcode: `:${name}:`, needsPack: true };
  };

  /* ================= Clipboard ================= */
  GP.copy = async function (text, label) {
    let ok = false;
    try { await navigator.clipboard.writeText(text); ok = true; } catch (e) {
      const ta = document.createElement("textarea");
      ta.value = text; ta.setAttribute("readonly", ""); ta.style.position = "fixed"; ta.style.opacity = "0";
      document.body.appendChild(ta); ta.select();
      try { ok = document.execCommand("copy"); } catch (e2) { ok = false; }
      ta.remove();
    }
    S.toast(ok ? `Copied ${label || text}` : "Couldn't copy. Select the text and copy it yourself: " + text, ok ? "" : "bad");
    return ok;
  };

  /* ================= Modal helper ================= */
  function modal(opts) {
    const back = document.createElement("div");
    back.className = "modal-back gp-back";
    back.innerHTML = `<div class="modal gp-modal ${opts.cls || ""}" role="dialog" aria-modal="true" aria-label="${esc(opts.title)}">
      <div class="panel-head"><h3>${esc(opts.title)}</h3><div class="gp-head-actions">${opts.head || ""}<button class="btn sm ghost" data-close aria-label="Close">Close</button></div></div>
      <div class="gp-modal-body">${opts.body}</div>${opts.foot ? `<div class="gp-foot">${opts.foot}</div>` : ""}</div>`;
    const prevFocus = document.activeElement;
    document.body.appendChild(back);
    const close = () => { back.remove(); document.removeEventListener("keydown", trap, true); if (opts.onClose) opts.onClose(); if (prevFocus && prevFocus.focus) try { prevFocus.focus(); } catch (e) { /* gone */ } };
    // Escape closes only the top-most dialog.
    const trap = (e) => {
      const tops = document.querySelectorAll(".modal-back");
      if (tops[tops.length - 1] !== back) return;
      if (e.key === "Escape" && !e.defaultPrevented) { e.preventDefault(); e.stopPropagation(); close(); }
    };
    document.addEventListener("keydown", trap, true);
    back.addEventListener("mousedown", (e) => { back._down = e.target === back; });
    back.addEventListener("click", (e) => { if ((e.target === back && back._down) || e.target.closest("[data-close]")) close(); });
    return { back, el: back.querySelector(".modal"), body: back.querySelector(".gp-modal-body"), close };
  }
  GP.modal = modal;

  /* ================= The browser component ================= */
  /**
   * opts: {mode, layout ("modal"|"page"), title, onPick(item, info, api), onAddToPack(items) -> textures,
   *        getProject() -> project | Promise, actions(item, info) -> [{label, primary, run}], kind ("all"|"pixel"|"unicode"),
   *        onPackChanged(project), onClose}
   */
  GP.mount = function (root, opts) {
    opts = Object.assign({ mode: "browse", layout: "page" }, opts || {});
    const cats = P().categories;
    const st = { tab: opts.tab || "all", sub: null, kind: opts.kind || "all", query: "", selKey: null, picked: new Set(), project: null, index: new Map() };
    const id = "gp" + S.uid();
    root.classList.add("gp");
    root.dataset.layout = opts.layout;
    const total = P().pixel.length + P().unicode.length;
    root.innerHTML = `
      <div class="gp-side">
        <div class="gp-tabs" role="tablist" aria-label="Categories" aria-orientation="${opts.layout === "page" ? "vertical" : "horizontal"}"></div>
      </div>
      <div class="gp-main">
        <div class="gp-top">
          <label class="gp-search">${ICON.search}<span class="sr-only">Search glyphs</span><input type="search" id="${id}-q" placeholder="Search ${total} glyphs…" autocomplete="off" spellcheck="false"></label>
          <div class="seg gp-kind" role="group" aria-label="Show">
            <button type="button" data-kind="all" aria-pressed="true">All</button>
            <button type="button" data-kind="pixel" aria-pressed="false" title="Pixel art that goes into the resource pack">Pack glyphs</button>
            <button type="button" data-kind="unicode" aria-pressed="false" title="Characters Minecraft already draws: they work in chat without the pack">Unicode</button>
          </div>
          ${opts.mode !== "insert" ? `<button type="button" class="btn sm gp-all" title="Select every pack glyph shown that isn't in the pack yet">Select shown</button>` : ""}
          <button type="button" class="btn sm gp-create">${ICON.plus}<span>Create glyph</span></button>
        </div>
        <div class="gp-subs" role="group" aria-label="Sub-categories"></div>
        <div class="gp-bulk" hidden></div>
        <div class="gp-grid" role="listbox" aria-label="Glyphs" tabindex="0" aria-multiselectable="${opts.mode !== "insert"}"></div>
      </div>
      <aside class="gp-detail" aria-label="Glyph details" aria-live="polite"></aside>`;
    const $ = (s) => root.querySelector(s);
    const grid = $(".gp-grid"), detail = $(".gp-detail"), q = $(".gp-search input");

    const tabsList = () => [
      { id: "all", label: "All glyphs" },
      { id: "fav", label: "Favourites" },
      ...cats.map((c) => ({ id: c.id, label: c.id })),
      { id: "mine", label: "My glyphs" },
    ];

    async function refreshProject() {
      try { st.project = opts.getProject ? await opts.getProject() : await GP.loadStoredProject(); } catch (e) { st.project = null; }
      st.index = GP.packIndex(st.project);
    }

    function baseItems() {
      let items = GP.items();
      if (st.kind === "pixel") items = items.filter(GP.isPixel);
      if (st.kind === "unicode") items = items.filter((it) => it.kind === "unicode");
      return items;
    }
    function tabItems(tab) {
      const items = baseItems();
      if (tab === "all") return items;
      if (tab === "fav") return items.filter((it) => favs && favs.has(it.key));
      if (tab === "mine") return items.filter((it) => it.kind === "custom");
      return items.filter((it) => it.category === tab && it.kind !== "custom");
    }
    function visible() {
      let items = st.query ? GP.search(baseItems(), st.query) : tabItems(st.tab);
      if (st.query && st.tab !== "all") items = items.filter((it) => (st.tab === "fav" ? favs.has(it.key) : st.tab === "mine" ? it.kind === "custom" : it.category === st.tab));
      if (st.sub) items = items.filter((it) => it.sub === st.sub);
      return items;
    }

    function renderTabs() {
      $(".gp-tabs").innerHTML = tabsList().map((t) => {
        const n = tabItems(t.id).length;
        return `<button type="button" role="tab" class="gp-tab" data-tab="${esc(t.id)}" aria-selected="${st.tab === t.id}" tabindex="${st.tab === t.id ? 0 : -1}"><span>${esc(t.label)}</span><small>${n}</small></button>`;
      }).join("");
    }
    function renderSubs() {
      const box = $(".gp-subs");
      if (st.tab === "mine") {
        box.innerHTML = `<span class="hint">Your own glyphs, saved in this browser.</span><button type="button" class="btn sm" data-mine="create">${ICON.plus}Create</button><button type="button" class="btn sm" data-mine="import">Import JSON</button><button type="button" class="btn sm" data-mine="export" ${GP.customs().length ? "" : "disabled"}>Export JSON</button>`;
        return;
      }
      const cat = cats.find((c) => c.id === st.tab);
      if (!cat) { box.innerHTML = st.tab === "fav" && !(favs && favs.size) ? `<span class="hint">Star glyphs to keep them here. Favourites are shared by every Studio tool.</span>` : ""; return; }
      const pool = st.query ? GP.search(baseItems(), st.query).filter((it) => it.category === cat.id) : tabItems(cat.id);
      box.innerHTML = [`<button type="button" class="chip gp-sub" data-sub="" aria-pressed="${!st.sub}">All</button>`]
        .concat(cat.subs.filter((s) => pool.some((it) => it.sub === s)).map((s) => `<button type="button" class="chip gp-sub" data-sub="${esc(s)}" aria-pressed="${st.sub === s}">${esc(s)} <small>${pool.filter((it) => it.sub === s).length}</small></button>`)).join("");
    }

    function cellHTML(it) {
      const fav = favs && favs.has(it.key), inPack = GP.isPixel(it) && st.index.has(it.preset);
      let art;
      if (it.kind === "unicode") art = `<span class="gp-uc" aria-hidden="true">${esc(it.char)}</span>`;
      else { const sc = it.w * 3 <= 54 && it.h * 3 <= 54 ? 3 : it.w * 2 <= 54 ? 2 : 1; art = `<img src="${GP.dataURL(it)}" alt="" width="${it.w * sc}" height="${it.h * sc}" draggable="false">`; }
      const label = `${it.name}${it.kind === "unicode" ? " (Unicode, no pack needed)" : inPack ? " (in pack)" : ""}`;
      return `<div class="gp-cell${st.picked.has(it.key) ? " picked" : ""}" role="option" id="${id}-${cssId(it.key)}" data-key="${esc(it.key)}" aria-selected="${st.selKey === it.key}" aria-label="${esc(label)}" title="${esc(it.name)}">
        ${art}
        <button type="button" class="gp-fav${fav ? " on" : ""}" tabindex="-1" data-fav="${esc(it.key)}" aria-label="${fav ? "Remove from" : "Add to"} favourites" aria-pressed="${fav}">${fav ? ICON.star : ICON.starOff}</button>
        ${inPack ? `<span class="gp-dot" title="In the Rank Studio pack"></span>` : ""}${it.kind === "unicode" ? `<span class="gp-u" title="Unicode: no pack needed">U</span>` : ""}
      </div>`;
    }
    const cssId = (k) => k.replace(/[^a-zA-Z0-9_-]/g, "_");

    function renderGrid() {
      const items = visible();
      const groups = !st.query && st.tab !== "fav" && st.tab !== "mine" && !st.sub;
      let html = "";
      if (!items.length) {
        html = `<div class="gp-empty">${st.tab === "fav" && !st.query ? "No favourites yet. Use the star on any glyph." : st.tab === "mine" && !st.query ? "No glyphs of your own yet. Draw one or upload a PNG with <b>Create</b>." : "Nothing matches “" + esc(st.query) + "”."}</div>`;
      } else if (groups) {
        const order = [];
        const byGroup = new Map();
        for (const it of items) {
          const g = (st.tab === "all" ? it.category + " · " : "") + (it.kind === "custom" ? "My glyphs" : it.sub) + (it.kind === "unicode" ? " · Unicode" : "");
          if (!byGroup.has(g)) { byGroup.set(g, []); order.push(g); }
          byGroup.get(g).push(it);
        }
        html = order.map((g) => `<div class="gp-group" role="presentation"><span>${esc(g)}</span><small>${byGroup.get(g).length}</small></div>` + byGroup.get(g).map(cellHTML).join("")).join("");
      } else html = items.map(cellHTML).join("");
      grid.innerHTML = html;
      if (!items.some((it) => it.key === st.selKey)) st.selKey = items[0] ? items[0].key : null;
      markSelected(false);
      renderDetail();
    }
    function markSelected(scroll) {
      grid.querySelectorAll(".gp-cell").forEach((c) => c.setAttribute("aria-selected", c.dataset.key === st.selKey));
      const cur = grid.querySelector(`.gp-cell[aria-selected="true"]`);
      if (cur) { grid.setAttribute("aria-activedescendant", cur.id); if (scroll) cur.scrollIntoView({ block: "nearest" }); }
      else grid.removeAttribute("aria-activedescendant");
    }
    const current = () => GP.items().find((it) => it.key === st.selKey) || null;

    function renderBulk() {
      const bar = $(".gp-bulk");
      if (!st.picked.size) { bar.hidden = true; bar.innerHTML = ""; return; }
      const items = GP.items().filter((it) => st.picked.has(it.key)), pix = items.filter(GP.isPixel), fresh = pix.filter((it) => !st.index.has(it.preset));
      bar.hidden = false;
      bar.innerHTML = `<b>${items.length} selected</b>${canPack() ? `<button type="button" class="btn sm primary" data-bulk="pack" ${fresh.length ? "" : "disabled"}>${ICON.plus}Add ${fresh.length} to ${opts.mode === "pack" ? "project" : "pack"}</button>` : ""}
        <button type="button" class="btn sm" data-bulk="fav">${ICON.star}Favourite all</button><button type="button" class="btn sm ghost" data-bulk="clear">Clear selection</button>`;
    }
    const canPack = () => !!(opts.onAddToPack || E());

    /* ---------- Details ---------- */
    function renderDetail() {
      const it = current();
      if (!it) { detail.innerHTML = `<div class="gp-empty">Select a glyph to see it here.</div>`; return; }
      const info = GP.infoOf(it, st.project, st.index), fav = favs && favs.has(it.key);
      let preview;
      if (it.kind === "unicode") preview = `<div class="gp-big gp-big-u" aria-hidden="true">${esc(it.char)}</div>`;
      else {
        const sc = Math.max(2, Math.min(10, Math.floor(150 / it.w), Math.floor(96 / it.h)));
        // In game the glyph is drawn `height` GUI pixels tall whatever its texture size, and one GUI
        // pixel is 1-4 screen pixels (the player's GUI scale). The strip shows exactly that.
        const tall = it.height || it.h, wide = it.w * tall / it.h;
        const sizes = [1, 2, 3, 4].map((g) => `<figure><span class="gp-ingame"><img src="${GP.dataURL(it)}" alt="" width="${Math.round(wide * g)}" height="${Math.round(tall * g)}"><i style="font-size:${7 * g}px;line-height:${9 * g}px">Abc</i></span><figcaption>GUI ${g}</figcaption></figure>`).join("");
        preview = `<div class="gp-big gp-bg-${stage.bg}"><img src="${GP.dataURL(it)}" alt="" width="${it.w * sc}" height="${it.h * sc}"></div>
          <div class="gp-stage">
            <div class="seg gp-bgs" role="group" aria-label="Preview background">${BGS.map(([idb, label]) => `<button type="button" data-bg="${idb}" class="${stage.bg === idb ? "on" : ""}" aria-pressed="${stage.bg === idb}" title="Preview on: ${label}">${label}</button>`).join("")}</div>
            <div class="gp-sizes gp-bg-${stage.bg}" aria-label="Size in game at each GUI scale">${sizes}</div>
            ${it.h !== tall ? `<p class="hint">Drawn ${it.w}×${it.h}, shown ${tall} px tall: sharpest at GUI scale 2 and 4.</p>` : ""}
          </div>`;
      }
      const meta = it.kind === "unicode"
        ? `<div class="gp-badge good">No pack needed</div><p class="hint">Minecraft's own font draws this character, so it works in chat, signs, books and holograms on any server. <span class="mono">U+${hex4(it.code)}</span></p>`
        : `<div class="gp-badge ${info.inPack ? "good" : "warn"}">${info.inPack ? `In the pack · U+${hex4(info.code)}` : "Not in the pack yet"}</div>
           <p class="hint">${it.w}×${it.h} px · shows ${it.height} px tall in game, ascent ${it.ascent}. ${info.inPack ? `Rank Studio texture <code>${esc(info.name)}</code>.` : `Players see it once it's in the resource pack: add it, then generate phuwmcpack.zip.`}</p>`;
      const btn = (act, label, cls, extra) => `<button type="button" class="btn sm ${cls || ""}" data-act="${act}" ${extra || ""}>${label}</button>`;
      const copies = it.kind === "unicode"
        ? btn("copy-char", `${ICON.copy}Copy ${esc(it.char)}`, "", `aria-label="Copy the character ${esc(it.name)}"`) + btn("copy-code", `${ICON.copy}Copy &amp;#x${hex4(it.code)};`, "ghost")
        : btn("copy-token", `${ICON.copy}&lt;glyph:${esc(info.name)}&gt;`, "", `aria-label="Copy &lt;glyph:${esc(info.name)}&gt;"`) + btn("copy-short", `${ICON.copy}:${esc(info.name)}:`, "", `aria-label="Copy :${esc(info.name)}:"`) +
          (info.inPack ? btn("copy-pua", `${ICON.copy}Character U+${hex4(info.code)}`, "", `aria-label="Copy the pack character"`) : "");
      const acts = [];
      if (opts.mode === "insert") acts.push(btn("pick", it.kind === "unicode" ? `Insert ${esc(it.char)}` : `Insert &lt;glyph:${esc(info.name)}&gt;`, "primary"));
      if (GP.isPixel(it) && canPack()) {
        if (info.inPack) acts.push(opts.mode === "pack" ? btn("pick", "Select texture", "primary") : `<span class="gp-inpack">${ICON.check}In the pack as :${esc(info.name)}:</span>`);
        else acts.push(btn("add", `${ICON.plus}${opts.mode === "pack" ? "Add to project" : opts.mode === "insert" ? "Add to Rank Studio project" : "Add to pack"}`, opts.mode === "insert" ? "" : "primary"));
      }
      if (opts.actions) for (const a of opts.actions(it, info) || []) acts.push(`<button type="button" class="btn sm ${a.primary ? "primary" : ""}" data-extra="${esc(a.label)}">${esc(a.label)}</button>`);
      if (it.kind === "custom") acts.push(btn("edit", "Edit", "ghost") + btn("delete", "Delete", "ghost danger"));
      detail.innerHTML = `${preview}
        <div class="gp-d-head"><div><h4>${esc(it.name)}</h4><span class="hint">${esc(it.kind === "custom" ? "My glyphs · " + it.category : it.category + " · " + it.sub)}</span></div>
          <button type="button" class="btn sm icon-btn gp-star${fav ? " on" : ""}" data-act="fav" aria-pressed="${fav}" aria-label="${fav ? "Remove from favourites" : "Add to favourites"}" title="${fav ? "Remove from favourites" : "Add to favourites"}">${fav ? ICON.star : ICON.starOff}</button></div>
        ${meta}
        <div class="gp-copy">${copies}</div>
        ${acts.length ? `<div class="gp-acts">${acts.join("")}</div>` : ""}
        ${(it.tags || []).length ? `<div class="gp-tags">${it.tags.slice(0, 8).map((t) => `<button type="button" class="chip" data-tag="${esc(t)}">${esc(t)}</button>`).join("")}</div>` : ""}`;
    }

    /* ---------- Actions ---------- */
    async function addItems(items) {
      const pix = items.filter((it) => GP.isPixel(it) && !st.index.has(it.preset));
      if (!pix.length) { S.toast("Those glyphs are already in the pack."); return []; }
      let added = [];
      try {
        if (opts.onAddToPack) added = (await opts.onAddToPack(pix)) || [];
        else {
          const r = await GP.addToStoredProject(pix);
          added = r.added;
          S.toast(`Added ${added.length} glyph${added.length === 1 ? "" : "s"} to your pack. Generate phuwmcpack.zip here or in Rank Studio when you're done.`);
        }
      } catch (e) { S.toast("Couldn't add: " + e.message, "bad"); return []; }
      await refreshProject();
      if (opts.onPackChanged) await opts.onPackChanged(st.project, added);
      st.picked.clear();
      renderTabs(); renderGrid(); renderBulk();
      return added;
    }
    async function pick(it) {
      if (!it) return;
      const info = GP.infoOf(it, st.project, st.index);
      if (opts.onPick) { await opts.onPick(it, info, api); return; }
      if (opts.mode === "browse") {
        if (GP.isPixel(it) && !info.inPack && canPack()) await addItems([it]);
        else if (it.kind === "unicode") GP.copy(it.char, it.char);
        else GP.copy(info.token);
      }
    }
    async function favourite(key) {
      await GP.toggleFavourite(key);
      const cell = grid.querySelector(`.gp-cell[data-key="${CSS.escape(key)}"]`);
      if (st.tab === "fav") renderGrid();
      else if (cell) { const on = favs.has(key), b = cell.querySelector(".gp-fav"); b.classList.toggle("on", on); b.setAttribute("aria-pressed", on); b.setAttribute("aria-label", (on ? "Remove from" : "Add to") + " favourites"); b.innerHTML = on ? ICON.star : ICON.starOff; }
      renderTabs();
      if (key === st.selKey) renderDetail();
    }

    root.addEventListener("click", async (e) => {
      const t = e.target;
      const tab = t.closest(".gp-tab");
      if (tab) { setTab(tab.dataset.tab); return; }
      const sub = t.closest(".gp-sub");
      if (sub) { st.sub = sub.dataset.sub || null; renderSubs(); renderGrid(); return; }
      const kind = t.closest("[data-kind]");
      if (kind) { st.kind = kind.dataset.kind; root.querySelectorAll("[data-kind]").forEach((b) => b.setAttribute("aria-pressed", b === kind)); st.sub = null; renderTabs(); renderSubs(); renderGrid(); return; }
      if (t.closest(".gp-create")) { createAndShow(); return; }
      const bg = t.closest("[data-bg]");
      if (bg) { stage.bg = bg.dataset.bg; try { localStorage.setItem("glyph-library:preview-bg", stage.bg); } catch (err) { /* private mode */ } renderDetail(); return; }
      if (t.closest(".gp-all")) {
        // Everything on screen that can go into the pack and isn't there yet.
        const fresh = visible().filter((it) => GP.isPixel(it) && !st.index.has(it.preset));
        if (!fresh.length) { S.toast("Everything shown here is already in the pack."); return; }
        fresh.forEach((it) => st.picked.add(it.key));
        renderGrid(); renderBulk();
        return;
      }
      const mine = t.closest("[data-mine]");
      if (mine) {
        if (mine.dataset.mine === "create") createAndShow();
        if (mine.dataset.mine === "export") GP.exportCustoms();
        if (mine.dataset.mine === "import") { const n = await GP.importCustoms(); if (n) { renderTabs(); renderSubs(); renderGrid(); } }
        return;
      }
      const fb = t.closest("[data-fav]");
      if (fb) { e.stopPropagation(); favourite(fb.dataset.fav); return; }
      const bulk = t.closest("[data-bulk]");
      if (bulk) {
        const items = GP.items().filter((it) => st.picked.has(it.key));
        if (bulk.dataset.bulk === "pack") await addItems(items);
        if (bulk.dataset.bulk === "fav") { for (const it of items) if (!favs.has(it.key)) favs.add(it.key); await saveFavs(); renderTabs(); renderGrid(); S.toast(`${items.length} added to favourites.`); }
        if (bulk.dataset.bulk === "clear") { st.picked.clear(); renderGrid(); renderBulk(); }
        return;
      }
      const tag = t.closest("[data-tag]");
      if (tag) { q.value = tag.dataset.tag; st.query = tag.dataset.tag; st.tab = "all"; st.sub = null; renderTabs(); renderSubs(); renderGrid(); return; }
      const cell = t.closest(".gp-cell");
      if (cell) {
        if ((e.ctrlKey || e.metaKey || e.shiftKey) && opts.mode !== "insert") togglePicked(cell.dataset.key);
        else { st.selKey = cell.dataset.key; markSelected(false); renderDetail(); }
        grid.focus({ preventScroll: true });
        return;
      }
      const act = t.closest("[data-act]");
      if (act) {
        const it = current(); if (!it) return;
        const info = GP.infoOf(it, st.project, st.index);
        switch (act.dataset.act) {
          case "fav": favourite(it.key); break;
          case "copy-char": GP.copy(it.char, it.char); break;
          case "copy-code": GP.copy(`&#x${hex4(it.code)};`); break;
          case "copy-token": GP.copy(info.token); break;
          case "copy-short": GP.copy(info.shortcode); break;
          case "copy-pua": GP.copy(info.char, `U+${hex4(info.code)} (${info.name})`); break;
          case "add": await addItems([it]); break;
          case "pick": await pick(it); break;
          case "edit": { const c = await GP.createGlyph({ initial: it.src }); if (c) { st.selKey = "c:" + c.id; renderTabs(); renderGrid(); } break; }
          case "delete": {
            if (!confirm(`Delete “${it.name}” from My glyphs? Textures already added to the pack stay there.`)) return;
            customs = customs.filter((c) => c.id !== it.id); await saveCustoms();
            if (favs.delete(it.key)) await saveFavs();
            S.toast(`Deleted ${it.name}.`); renderTabs(); renderSubs(); renderGrid(); break;
          }
        }
        return;
      }
      const extra = t.closest("[data-extra]");
      if (extra && opts.actions) {
        const it = current(), info = GP.infoOf(it, st.project, st.index);
        const a = (opts.actions(it, info) || []).find((x) => x.label === extra.dataset.extra);
        if (a) await a.run(it, info, api);
      }
    });
    grid.addEventListener("dblclick", (e) => { const cell = e.target.closest(".gp-cell"); if (cell && !e.target.closest("[data-fav]")) { st.selKey = cell.dataset.key; pick(current()); } });

    function togglePicked(key) {
      if (st.picked.has(key)) st.picked.delete(key); else st.picked.add(key);
      const cell = grid.querySelector(`.gp-cell[data-key="${CSS.escape(key)}"]`);
      if (cell) cell.classList.toggle("picked", st.picked.has(key));
      st.selKey = key; markSelected(false); renderDetail(); renderBulk();
    }
    function setTab(tab) {
      st.tab = tab; st.sub = null;
      if (st.query && tab !== "all") { /* keep the query: it filters inside the tab */ }
      renderTabs(); renderSubs(); renderGrid();
      const b = root.querySelector(`.gp-tab[data-tab="${CSS.escape(tab)}"]`); if (b) b.focus();
    }

    // Tabs: arrow keys move between them.
    $(".gp-tabs").addEventListener("keydown", (e) => {
      const keys = opts.layout === "page" ? ["ArrowUp", "ArrowDown"] : ["ArrowLeft", "ArrowRight"];
      const i = tabsList().findIndex((t) => t.id === st.tab), n = tabsList().length;
      if (e.key === keys[0] || e.key === keys[1] || e.key === "Home" || e.key === "End") {
        e.preventDefault();
        const j = e.key === "Home" ? 0 : e.key === "End" ? n - 1 : (i + (e.key === keys[1] ? 1 : -1) + n) % n;
        setTab(tabsList()[j].id);
      }
    });

    let qTimer = null;
    q.addEventListener("input", () => { clearTimeout(qTimer); qTimer = setTimeout(() => { st.query = q.value; st.sub = null; renderTabs(); renderSubs(); renderGrid(); }, 90); });
    q.addEventListener("keydown", (e) => {
      if (e.key === "ArrowDown" || e.key === "Enter") { e.preventDefault(); clearTimeout(qTimer); st.query = q.value; renderGrid(); grid.focus(); if (e.key === "Enter" && opts.mode === "insert" && current()) pick(current()); }
      if (e.key === "Escape" && q.value) { e.preventDefault(); e.stopPropagation(); q.value = ""; st.query = ""; renderTabs(); renderSubs(); renderGrid(); }
    });

    // Grid keyboard navigation: arrows move by cell and row, Enter picks, Space selects several, F stars.
    grid.addEventListener("keydown", (e) => {
      const cells = [...grid.querySelectorAll(".gp-cell")];
      if (!cells.length) return;
      let i = cells.findIndex((c) => c.dataset.key === st.selKey);
      if (i < 0) i = 0;
      const move = (j) => { j = Math.max(0, Math.min(cells.length - 1, j)); st.selKey = cells[j].dataset.key; markSelected(true); renderDetail(); };
      const row = (dir) => {
        const r = cells[i].getBoundingClientRect(), cx = r.left + r.width / 2;
        let best = -1, bestTop = null, bestDx = Infinity;
        cells.forEach((c, j) => {
          const b = c.getBoundingClientRect();
          if (dir > 0 ? b.top <= r.top + 2 : b.top >= r.top - 2) return;
          if (bestTop !== null && (dir > 0 ? b.top > bestTop + 2 : b.top < bestTop - 2)) return;
          if (bestTop === null || Math.abs(b.top - bestTop) > 2) { bestTop = b.top; bestDx = Infinity; }
          const dx = Math.abs(b.left + b.width / 2 - cx);
          if (dx < bestDx) { bestDx = dx; best = j; }
        });
        if (best >= 0) move(best);
      };
      switch (e.key) {
        case "ArrowRight": e.preventDefault(); move(i + 1); break;
        case "ArrowLeft": e.preventDefault(); move(i - 1); break;
        case "ArrowDown": e.preventDefault(); row(1); break;
        case "ArrowUp": e.preventDefault(); if (i < cells.length && cells[i].getBoundingClientRect().top - grid.getBoundingClientRect().top < 40 && grid.scrollTop === 0) q.focus(); else row(-1); break;
        case "Home": e.preventDefault(); move(0); break;
        case "End": e.preventDefault(); move(cells.length - 1); break;
        case "PageDown": e.preventDefault(); move(i + 24); break;
        case "PageUp": e.preventDefault(); move(i - 24); break;
        case "Enter": e.preventDefault(); pick(current()); break;
        case " ": if (opts.mode !== "insert") { e.preventDefault(); togglePicked(st.selKey); } break;
        case "f": case "F": if (!e.ctrlKey && !e.metaKey) { e.preventDefault(); favourite(st.selKey); } break;
        default:
          if (e.key.length === 1 && !e.ctrlKey && !e.metaKey && !e.altKey) { q.focus(); }
      }
    });

    async function createAndShow() {
      const c = await GP.createGlyph({});
      if (!c) return;
      st.tab = "mine"; st.sub = null; st.query = ""; q.value = ""; st.selKey = "c:" + c.id;
      renderTabs(); renderSubs(); renderGrid();
    }

    const api = {
      root, refresh: async () => { await refreshProject(); renderTabs(); renderSubs(); renderGrid(); renderBulk(); },
      select(key) { st.selKey = key; markSelected(true); renderDetail(); },
      setQuery(v) { q.value = v; st.query = v; st.sub = null; renderTabs(); renderSubs(); renderGrid(); },
      setTab, setKind(k) { const b = root.querySelector(`[data-kind="${k}"]`); if (b) b.click(); },
      visible, current, state: st, pick, addItems, focus() { q.focus(); },
    };

    (async () => {
      await GP.reload();
      await refreshProject();
      root.querySelectorAll("[data-kind]").forEach((b) => b.setAttribute("aria-pressed", b.dataset.kind === st.kind));
      renderTabs(); renderSubs(); renderGrid();
      if (opts.onReady) opts.onReady(api);
    })();
    return api;
  };

  /** Opens the browser in a dialog. */
  GP.open = function (opts) {
    opts = Object.assign({ mode: "browse" }, opts || {});
    const m = modal({ title: opts.title || "Glyph Library", cls: "gp-modal-wide", body: `<div class="gp-host"></div>`,
      head: `<span class="hint gp-legend"><span class="gp-u">U</span> Unicode, no pack needed · <span class="gp-dot"></span> in the pack</span>`, onClose: opts.onClose });
    const user = opts.onPick;
    const api = GP.mount(m.body.querySelector(".gp-host"), Object.assign({}, opts, {
      layout: "modal",
      onPick: user ? async (it, info, a) => { const r = await user(it, info, a); if (r !== false) m.close(); } : undefined,
      onReady: (a) => { a.focus(); if (opts.onReady) opts.onReady(a); },
    }));
    api.close = m.close;
    api.modal = m.el;
    return api;
  };

  /* ================= My glyphs: import / export ================= */
  GP.exportCustoms = async function () {
    if (!customs) await loadCustoms();
    if (!customs.length) { S.toast("No glyphs of your own to export yet."); return; }
    const data = { format: "phuwmc-glyphs", version: 1, exported: new Date().toISOString(), glyphs: customs.map((c) => { const o = Object.assign({}, c); delete o.buf; return o; }) };
    await S.download("my-glyphs.json", new Blob([JSON.stringify(data, null, 2)], { type: "application/json" }));
    S.toast(`Exported ${customs.length} glyph${customs.length === 1 ? "" : "s"} as my-glyphs.json.`);
  };
  /** Reads a my-glyphs.json file (from file or a File object). Returns how many were added. */
  GP.importCustoms = async function (file) {
    if (!file) [file] = await S.pickFiles(".json,application/json");
    if (!file) return 0;
    try {
      const data = JSON.parse(await S.readText(file));
      const list = Array.isArray(data) ? data : data && Array.isArray(data.glyphs) ? data.glyphs : null;
      if (!list) throw new Error("this isn't a My glyphs file");
      if (!customs) await loadCustoms();
      let n = 0;
      for (const g of list) {
        if (!g || typeof g.png !== "string" || !/^data:image\/png/.test(g.png)) continue;
        let buf;
        try { buf = await PX.bufferFromDataURL(g.png); } catch (e) { continue; }
        const c = { id: customs.some((x) => x.id === g.id) || !g.id ? S.uid() : String(g.id).slice(0, 20), name: uniqueCustomName(cleanName(g.name)), label: String(g.label || g.name || "Glyph").slice(0, 40), category: P().categories.some((k) => k.id === g.category) ? g.category : "Miscellaneous", tags: Array.isArray(g.tags) ? g.tags.map(String).slice(0, 12) : [], w: buf.w, h: buf.h, height: clampInt(g.height, 1, 256, buf.h), ascent: clampInt(g.ascent, -64, 256, Math.min(buf.h, 7)), png: g.png, created: g.created || Date.now(), updated: Date.now(), buf };
        customs.push(c); n++;
      }
      await saveCustoms();
      S.toast(n ? `Imported ${n} glyph${n === 1 ? "" : "s"} into My glyphs.` : "No glyphs found in " + file.name, n ? "" : "bad");
      return n;
    } catch (e) { S.toast("Couldn't import " + file.name + ": " + e.message, "bad"); return 0; }
  };
  const clampInt = (v, lo, hi, def) => { const n = parseInt(v, 10); return isNaN(n) ? def : Math.max(lo, Math.min(hi, n)); };
  const cleanName = (s) => String(s || "").toLowerCase().replace(/[^a-z0-9_]/g, "_").replace(/_+/g, "_").replace(/^_|_$/g, "").slice(0, 32) || "my_glyph";
  function uniqueCustomName(base, exceptId) {
    let n = base, i = 2;
    while ((customs || []).some((c) => c.name === n && c.id !== exceptId)) n = base.slice(0, 28) + "_" + i++;
    return n;
  }
  GP.cleanName = cleanName;

  /* ================= Create your own: pixel editor ================= */
  const PALETTE = ["#ffffff", "#d9dee6", "#a3adbb", "#646e7e", "#3a3f4b", "#17181f", "#fff4b8", "#ffd43b", "#f0a020", "#a8600c", "#ffb4a8", "#ff5c4d", "#d42a2f", "#7e1222", "#d0ffbc", "#70e06c", "#2fa64b", "#145c2c", "#d8f7ff", "#5fd4ff", "#1f95e0", "#2d55dd", "#efd6ff", "#b87cff", "#7d3be0", "#ff7fc4", "#e0458f", "#e7b98a", "#b67a43", "#83502a", "#ff5a75", "#ed1c43"];
  const SIZES = [[8, 8], [9, 9], [16, 9], [16, 16]];
  const defaultDisplay = (h) => { const height = h <= 12 ? h : 12; return { height, ascent: h <= 9 ? Math.max(1, h - 1) : Math.round(height / 2 + 3.5) }; };

  /** Opens the editor. Resolves with the saved custom glyph, or null when cancelled. */
  GP.createGlyph = function (o) {
    o = o || {};
    return new Promise(async (resolve) => {
      if (!customs) await loadCustoms();
      const init = o.initial || null;
      let buf = init ? init.buf.clone() : o.buffer ? o.buffer.clone() : new PX.Buffer(8, 8);
      const ed = { tool: "pencil", color: "#ffd43b", mirror: false, undo: [], redo: [], down: false, last: null, touchedDisplay: !!init };
      let done = false;
      const tools = [["pencil", "Pencil", "B", '<path d="M4 20l4-1 11-11-3-3L5 16z"/><path d="M14 6l3 3"/>'], ["eraser", "Eraser", "E", '<path d="M7 20h12"/><path d="M4 15l9-9 6 6-7 7H8z"/>'], ["fill", "Fill", "G", '<path d="M5 12l7-7 7 7-7 7z"/><path d="M19 15c0 2 1 3 1 4a1 1 0 0 1-2 0c0-1 1-2 1-4z"/>'], ["picker", "Colour picker", "I", '<path d="M14 4l6 6-2 2-6-6z"/><path d="M13 9l-8 8v3h3l8-8"/>']];
      const svg = (p) => `<svg viewBox="0 0 24 24" width="17" height="17" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${p}</svg>`;
      const cats = P().categories.map((c) => c.id);
      const m = modal({
        title: init ? "Edit “" + (init.label || init.name) + "”" : "Create a glyph", cls: "ge-modal",
        body: `<div class="ge">
          <div class="ge-left">
            <div class="ge-bar">
              <div class="seg" role="group" aria-label="Canvas size">${SIZES.map(([w, h]) => `<button type="button" data-size="${w}x${h}">${w}×${h}</button>`).join("")}<button type="button" data-size="custom" hidden>Image</button></div>
              <button type="button" class="btn sm" data-ge="upload">Upload PNG</button>
            </div>
            <div class="ge-scale" hidden></div>
            <div class="ge-bar" role="toolbar" aria-label="Drawing tools">
              ${tools.map(([id, label, key, p]) => `<button type="button" class="btn sm icon-btn" data-tool="${id}" aria-label="${label} (${key})" title="${label} (${key})" aria-pressed="false">${svg(p)}</button>`).join("")}
              <button type="button" class="btn sm" data-ge="mirror" aria-pressed="false" title="Mirror left and right (M)">Mirror</button>
              <span class="ge-grow"></span>
              <button type="button" class="btn sm icon-btn" data-ge="undo" aria-label="Undo (Ctrl+Z)" title="Undo (Ctrl+Z)">↶</button>
              <button type="button" class="btn sm icon-btn" data-ge="redo" aria-label="Redo (Ctrl+Shift+Z)" title="Redo (Ctrl+Shift+Z)">↷</button>
              <button type="button" class="btn sm ghost danger" data-ge="clear">Clear</button>
            </div>
            <div class="ge-stage checker"><canvas class="ge-canvas" tabindex="0" aria-label="Glyph canvas. Left click draws, right click erases."></canvas></div>
            <div class="ge-colors">
              <div class="ge-swatches" role="group" aria-label="Palette">${PALETTE.map((c) => `<button type="button" style="background:${c}" data-color="${c}" aria-label="Colour ${c}" title="${c}"></button>`).join("")}</div>
              <label class="ge-custom">Custom <input type="color" data-ge="color" value="#ffd43b" aria-label="Custom colour"></label>
            </div>
          </div>
          <div class="ge-right">
            <div class="ge-prev"><span class="hint">Preview</span><canvas class="ge-chat" aria-label="Preview in chat"></canvas></div>
            <label class="field">Name <span class="hint">(used as :name: and &lt;glyph:name&gt;)</span><input data-f="name" maxlength="32" spellcheck="false" autocomplete="off"></label>
            <label class="field">Category<select data-f="category">${cats.map((c) => `<option>${esc(c)}</option>`).join("")}</select></label>
            <label class="field">Tags <span class="hint">(comma separated, for search)</span><input data-f="tags" maxlength="120" autocomplete="off"></label>
            <div class="field-row"><label class="field">Height in game<input type="number" data-f="height" min="1" max="256"></label><label class="field">Ascent<input type="number" data-f="ascent" min="-64" max="256"></label></div>
            <p class="hint">A chat line is about 9 px tall. Height 8 with ascent 7 sits like a letter.</p>
          </div>
        </div>`,
        foot: `<span class="hint ge-size-label"></span><span class="ge-grow"></span><button type="button" class="btn" data-close>Cancel</button><button type="button" class="btn primary" data-ge="save">${init ? "Save changes" : "Save to My glyphs"}</button>`,
        onClose: () => { if (!done) resolve(null); },
      });
      const root = m.el, $ = (s) => root.querySelector(s), canvas = $(".ge-canvas"), ctx = canvas.getContext("2d");
      const f = (k) => root.querySelector(`[data-f="${k}"]`);
      f("name").value = init ? init.name : "";
      f("category").value = init ? init.category : o.category || "Miscellaneous";
      f("tags").value = init ? (init.tags || []).join(", ") : "";
      const disp = init ? { height: init.height, ascent: init.ascent } : defaultDisplay(buf.h);
      f("height").value = disp.height; f("ascent").value = disp.ascent;
      ["height", "ascent"].forEach((k) => f(k).addEventListener("input", () => { ed.touchedDisplay = true; drawPreview(); }));
      f("name").addEventListener("input", () => { const v = f("name").value, c = v.toLowerCase().replace(/[^a-z0-9_]/g, "_"); if (c !== v) { const p = f("name").selectionStart; f("name").value = c; f("name").setSelectionRange(p, p); } });

      let zoom = 24;
      function fit() {
        const stage = $(".ge-stage"), avail = Math.max(120, Math.min(stage.clientWidth || 360, 400) - 24);
        zoom = Math.max(2, Math.min(40, Math.floor(avail / Math.max(buf.w, buf.h * 1.1))));
        canvas.width = buf.w * zoom; canvas.height = buf.h * zoom;
        draw();
      }
      function draw() {
        ctx.clearRect(0, 0, canvas.width, canvas.height);
        ctx.imageSmoothingEnabled = false;
        ctx.drawImage(buf.toCanvas(), 0, 0, canvas.width, canvas.height);
        ctx.strokeStyle = "rgba(255,255,255,.10)"; ctx.lineWidth = 1; ctx.beginPath();
        for (let x = 1; x < buf.w; x++) { ctx.moveTo(x * zoom + 0.5, 0); ctx.lineTo(x * zoom + 0.5, canvas.height); }
        for (let y = 1; y < buf.h; y++) { ctx.moveTo(0, y * zoom + 0.5); ctx.lineTo(canvas.width, y * zoom + 0.5); }
        ctx.stroke();
        if (ed.mirror) { ctx.strokeStyle = "rgba(85,230,255,.7)"; ctx.setLineDash([4, 4]); ctx.beginPath(); ctx.moveTo(canvas.width / 2 + 0.5, 0); ctx.lineTo(canvas.width / 2 + 0.5, canvas.height); ctx.stroke(); ctx.setLineDash([]); }
        if (ed.hover) { ctx.strokeStyle = "rgba(255,255,255,.75)"; ctx.strokeRect(ed.hover.x * zoom + 0.5, ed.hover.y * zoom + 0.5, zoom - 1, zoom - 1); }
        drawPreview();
        root.querySelectorAll("[data-size]").forEach((b) => b.classList.toggle("on", b.dataset.size === buf.w + "x" + buf.h || (b.dataset.size === "custom" && !b.hidden && !SIZES.some(([w, h]) => w === buf.w && h === buf.h))));
        $(".ge-size-label").textContent = `${buf.w}×${buf.h} px`;
        $('[data-ge="undo"]').disabled = !ed.undo.length; $('[data-ge="redo"]').disabled = !ed.redo.length;
      }
      function drawPreview() {
        const c = $(".ge-chat"), h = clampInt(f("height").value, 1, 64, buf.h), asc = clampInt(f("ascent").value, -64, 64, 7);
        const gw = Math.max(1, Math.round(buf.w * h / buf.h)), text = " Steve: hello!", tw = PX.measureText(text, { font: "standard" }).w;
        const W = gw + tw + 8, H = Math.max(14, h + 6), sc = 3, base = Math.max(9, asc + 3);
        const out = new PX.Buffer(W, Math.max(H, base + Math.max(0, h - asc) + 3));
        for (let y = 0; y < out.h; y++) for (let x = 0; x < out.w; x++) out.set(x, y, [0, 0, 0, 110]);
        // glyph scaled to its in-game height, bottom at baseline + (height - ascent)
        for (let y = 0; y < h; y++) for (let x = 0; x < gw; x++) { const p = buf.get(Math.floor(x * buf.w / gw), Math.floor(y * buf.h / h)); if (p[3]) out.blend(2 + x, base - asc + y, p); }
        PX.drawText(out, text, 2 + gw + 1, base - 7, { font: "standard", fill: { type: "solid", colors: ["#ffffff"] } });
        c.width = out.w * sc; c.height = out.h * sc;
        const x = c.getContext("2d"); x.imageSmoothingEnabled = false; x.drawImage(out.toCanvas(), 0, 0, c.width, c.height);
      }
      const snap = () => ({ w: buf.w, h: buf.h, data: new Uint8ClampedArray(buf.data) });
      const restore = (s) => { buf = new PX.Buffer(s.w, s.h, new Uint8ClampedArray(s.data)); fit(); };
      const push = () => { ed.undo.push(snap()); if (ed.undo.length > 80) ed.undo.shift(); ed.redo.length = 0; };
      const undo = () => { if (!ed.undo.length) return; ed.redo.push(snap()); restore(ed.undo.pop()); };
      const redo = () => { if (!ed.redo.length) return; ed.undo.push(snap()); restore(ed.redo.pop()); };
      function setTool(t) { ed.tool = t; root.querySelectorAll("[data-tool]").forEach((b) => { b.classList.toggle("on", b.dataset.tool === t); b.setAttribute("aria-pressed", b.dataset.tool === t); }); }
      function setColor(c) { ed.color = c; $('[data-ge="color"]').value = c.slice(0, 7); root.querySelectorAll("[data-color]").forEach((b) => b.classList.toggle("on", b.dataset.color === c)); }
      function setSize(w, h) {
        if (w === buf.w && h === buf.h) return;
        push(); buf = buf.resized(w, h, 0, 0);
        if (!ed.touchedDisplay) { const d = defaultDisplay(h); f("height").value = d.height; f("ascent").value = d.ascent; }
        fit();
      }
      const cellAt = (e) => { const r = canvas.getBoundingClientRect(); return { x: Math.floor((e.clientX - r.left) / r.width * buf.w), y: Math.floor((e.clientY - r.top) / r.height * buf.h) }; };
      const plot = (x, y, erase) => {
        const c = erase ? [0, 0, 0, 0] : PX.rgba(ed.color);
        buf.set(x, y, c);
        if (ed.mirror) buf.set(buf.w - 1 - x, y, c);
      };
      canvas.addEventListener("contextmenu", (e) => e.preventDefault());
      canvas.addEventListener("pointerdown", (e) => {
        const p = cellAt(e); if (!buf.inside(p.x, p.y)) return;
        canvas.setPointerCapture(e.pointerId);
        const erase = e.button === 2 || ed.tool === "eraser";
        if (ed.tool === "picker") { const c = buf.get(p.x, p.y); if (c[3]) setColor(PX.hex(c)); setTool("pencil"); return; }
        push();
        if (ed.tool === "fill") { PX.floodFill(buf, p.x, p.y, erase ? [0, 0, 0, 0] : PX.rgba(ed.color)); if (ed.mirror) PX.floodFill(buf, buf.w - 1 - p.x, p.y, erase ? [0, 0, 0, 0] : PX.rgba(ed.color)); draw(); return; }
        ed.down = { erase }; ed.last = p; plot(p.x, p.y, erase); draw();
      });
      canvas.addEventListener("pointermove", (e) => {
        const p = cellAt(e);
        ed.hover = buf.inside(p.x, p.y) ? p : null;
        if (ed.down && ed.last) { PX.line(ed.last.x, ed.last.y, p.x, p.y, (x, y) => plot(x, y, ed.down.erase)); ed.last = p; }
        draw();
      });
      const up = () => { ed.down = false; ed.last = null; };
      canvas.addEventListener("pointerup", up); canvas.addEventListener("pointercancel", up);
      canvas.addEventListener("pointerleave", () => { ed.hover = null; draw(); });
      root.addEventListener("keydown", (e) => {
        if (e.target.closest("input, select, textarea")) return;
        const k = e.key.toLowerCase();
        if ((e.ctrlKey || e.metaKey) && k === "z") { e.preventDefault(); e.shiftKey ? redo() : undo(); return; }
        if ((e.ctrlKey || e.metaKey) && k === "y") { e.preventDefault(); redo(); return; }
        if (e.ctrlKey || e.metaKey || e.altKey) return;
        const t = { b: "pencil", e: "eraser", g: "fill", i: "picker" }[k];
        if (t) { setTool(t); e.preventDefault(); }
        if (k === "m") $('[data-ge="mirror"]').click();
      });
      root.addEventListener("click", async (e) => {
        const t = e.target;
        const tb = t.closest("[data-tool]"); if (tb) { setTool(tb.dataset.tool); return; }
        const cb = t.closest("[data-color]"); if (cb) { setColor(cb.dataset.color); if (ed.tool === "eraser" || ed.tool === "picker") setTool("pencil"); return; }
        const sb = t.closest("[data-size]"); if (sb && sb.dataset.size !== "custom") { const [w, h] = sb.dataset.size.split("x").map(Number); setSize(w, h); return; }
        const g = t.closest("[data-ge]"); if (!g) return;
        switch (g.dataset.ge) {
          case "mirror": ed.mirror = !ed.mirror; g.classList.toggle("on", ed.mirror); g.setAttribute("aria-pressed", ed.mirror); draw(); break;
          case "undo": undo(); break;
          case "redo": redo(); break;
          case "clear": push(); buf = new PX.Buffer(buf.w, buf.h); draw(); break;
          case "upload": upload(); break;
          case "save": save(); break;
        }
      });
      $('[data-ge="color"]').addEventListener("input", (e) => { setColor(e.target.value); if (ed.tool !== "pencil" && ed.tool !== "fill") setTool("pencil"); });

      async function upload() {
        const [file] = await S.pickFiles("image/png");
        if (!file) return;
        let img;
        try { img = await PX.bufferFromDataURL(await S.readDataURL(file)); } catch (e) { S.toast("Couldn't read " + file.name, "bad"); return; }
        const b = img.bounds();
        if (!b) { S.toast(file.name + " is fully transparent.", "bad"); return; }
        if (!f("name").value) f("name").value = cleanName(file.name.replace(/\.png$/i, ""));
        const use = (nb) => {
          push(); buf = nb;
          const cust = root.querySelector('[data-size="custom"]'); cust.hidden = SIZES.some(([w, h]) => w === nb.w && h === nb.h);
          if (!ed.touchedDisplay) { const d = defaultDisplay(nb.h); f("height").value = d.height; f("ascent").value = d.ascent; }
          $(".ge-scale").hidden = true; fit();
        };
        if (img.h > 16) {
          const nh = 16, nw = Math.max(1, Math.round(img.w * nh / img.h)), box = $(".ge-scale");
          box.hidden = false;
          box.innerHTML = `<p>This image is <b>${img.w}×${img.h}</b>. Glyphs look best up to 16 px tall.</p><div class="ge-bar"><button type="button" class="btn sm primary" data-scale="down">Scale down to ${nw}×${nh}</button><button type="button" class="btn sm" data-scale="keep" ${img.w > 256 || img.h > 256 ? "disabled title=\"Too big: over 256 px\"" : ""}>Keep ${img.w}×${img.h}</button></div><p class="hint">Scaling uses nearest-neighbour, so pixels stay sharp and transparency is kept.</p>`;
          box.querySelector('[data-scale="down"]').onclick = () => use(scaleNearest(img, nw, nh));
          box.querySelector('[data-scale="keep"]').onclick = () => use(img);
          box.querySelector("button").focus();
        } else use(img);
      }
      function scaleNearest(src, w, h) {
        const out = new PX.Buffer(w, h);
        for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) out.set(x, y, src.get(Math.min(src.w - 1, Math.floor((x + 0.5) * src.w / w)), Math.min(src.h - 1, Math.floor((y + 0.5) * src.h / h))));
        return out;
      }
      GP._scaleNearest = scaleNearest;

      async function save() {
        if (!buf.bounds()) { S.toast("Draw something first.", "bad"); canvas.focus(); return; }
        const name = uniqueCustomName(cleanName(f("name").value || "my_glyph"), init && init.id);
        const height = clampInt(f("height").value, 1, 256, buf.h), ascent = clampInt(f("ascent").value, -64, 256, 7);
        if (ascent > height) { S.toast("Ascent can't be larger than the height.", "bad"); f("ascent").focus(); return; }
        const tags = f("tags").value.split(",").map((s) => s.trim().toLowerCase()).filter(Boolean).slice(0, 12);
        const label = (f("name").value || name).replace(/_/g, " ").replace(/^./, (c) => c.toUpperCase());
        const rec = { id: init ? init.id : S.uid(), name, label, category: f("category").value, tags, w: buf.w, h: buf.h, height, ascent, png: buf.toDataURL(), created: init ? init.created : Date.now(), updated: Date.now(), buf: buf.clone() };
        if (init) customs = customs.map((c) => (c.id === init.id ? rec : c)); else customs.push(rec);
        await saveCustoms();
        done = true; m.close();
        S.toast(`${init ? "Saved" : "Added"} “${label}” ${init ? "" : "to My glyphs"} (:${name}:).`);
        resolve(rec);
      }
      GP._editor = { get buf() { return buf; }, setTool, setColor, setSize, plot: (x, y) => { push(); plot(x, y); draw(); }, save, undo, redo, root };

      setTool("pencil"); setColor(ed.color);
      if (init && !SIZES.some(([w, h]) => w === buf.w && h === buf.h)) root.querySelector('[data-size="custom"]').hidden = false;
      requestAnimationFrame(fit);
      window.addEventListener("resize", fit, { once: true });
      canvas.focus();
    });
  };
})();
