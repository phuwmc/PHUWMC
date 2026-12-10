/* PHUWMC Creator Studio - shared shell: navigation, autosave storage, files and messages.
   Every tool loads tools.js and this file, then calls STUDIO.shell({tool: "id"}). */
(function () {
  "use strict";
  const S = (window.STUDIO = {});
  const here = document.currentScript && document.currentScript.src;
  /** Path from the current page to the studio root (works from file://). */
  S.root = here ? here.replace(/shared\/studio\.js.*$/, "") : "./";

  S.esc = (s) => String(s == null ? "" : s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
  S.uid = () => Math.random().toString(36).slice(2, 10);

  /* ---------- Autosave storage (IndexedDB, falling back to memory) ---------- */
  let dbPromise = null;
  const memory = new Map();
  function db() {
    if (!dbPromise) {
      dbPromise = new Promise((resolve) => {
        try {
          const req = indexedDB.open("phuwmc-creator-studio", 1);
          req.onupgradeneeded = () => req.result.createObjectStore("kv");
          req.onsuccess = () => resolve(req.result);
          req.onerror = () => resolve(null);
        } catch (e) { resolve(null); }
      });
    }
    return dbPromise;
  }
  S.store = {
    async get(key) {
      const d = await db();
      if (!d) return memory.get(key);
      return new Promise((res) => { try { const r = d.transaction("kv").objectStore("kv").get(key); r.onsuccess = () => res(r.result); r.onerror = () => res(memory.get(key)); } catch (e) { res(memory.get(key)); } });
    },
    async set(key, value) {
      memory.set(key, value);
      const d = await db();
      if (!d) return false;
      return new Promise((res) => { try { const t = d.transaction("kv", "readwrite"); t.objectStore("kv").put(value, key); t.oncomplete = () => res(true); t.onerror = () => res(false); } catch (e) { res(false); } });
    },
    async del(key) {
      memory.delete(key);
      const d = await db();
      if (d) try { d.transaction("kv", "readwrite").objectStore("kv").delete(key); } catch (e) { /* ignore */ }
    },
  };

  /** Debounced autosave. The status shows whether the browser copy is current. */
  S.autosaver = function (key, getState, delay) {
    let timer = null;
    const fn = () => {
      S.setSaveState("saving");
      clearTimeout(timer);
      timer = setTimeout(async () => {
        const ok = await S.store.set(key, getState());
        S.setSaveState(ok ? "saved" : "memory");
      }, delay || 600);
    };
    fn.flush = async () => { clearTimeout(timer); const ok = await S.store.set(key, getState()); S.setSaveState(ok ? "saved" : "memory"); };
    return fn;
  };
  let saveState = "saved";
  S.setSaveState = function (state) {
    saveState = state;
    const el = document.getElementById("studio-save");
    if (!el) return;
    el.dataset.state = state;
    el.textContent = { saving: "Saving…", saved: "Autosaved in this browser", memory: "Not saved: browser storage unavailable" }[state] || "";
  };
  // Only warn when leaving if the browser could not keep the work.
  window.addEventListener("beforeunload", (e) => { if (saveState === "memory" || saveState === "saving") { e.preventDefault(); e.returnValue = ""; } });

  /* ---------- Files ---------- */
  S.download = async function (filename, data) {
    const blob = data instanceof Blob ? data : new Blob([data], { type: "application/octet-stream" });
    try {
      const d = window.claude && window.claude.use ? await window.claude.use("downloads") : null;
      if (d) { await d.save({ filename, data: blob }); return true; }
    } catch (e) { if (e && e.code === "declined") return false; }
    const a = document.createElement("a");
    a.href = URL.createObjectURL(blob); a.download = filename;
    document.body.appendChild(a); a.click();
    setTimeout(() => { URL.revokeObjectURL(a.href); a.remove(); }, 3000);
    return true;
  };
  S.readText = (file) => file.text();
  S.readBuffer = (file) => file.arrayBuffer();
  S.readDataURL = (file) => new Promise((res, rej) => { const r = new FileReader(); r.onload = () => res(r.result); r.onerror = rej; r.readAsDataURL(file); });
  S.blobToDataURL = (blob) => S.readDataURL(blob);
  /** Opens a file picker and resolves with the chosen files. */
  S.pickFiles = (accept, multiple) => new Promise((res) => {
    const i = document.createElement("input"); i.type = "file"; i.accept = accept || ""; i.multiple = !!multiple;
    i.onchange = () => res([...i.files]); i.click();
  });

  /* ---------- Messages ---------- */
  S.toast = function (message, kind) {
    let host = document.getElementById("studio-toasts");
    if (!host) { host = document.createElement("div"); host.id = "studio-toasts"; host.setAttribute("role", "status"); host.setAttribute("aria-live", "polite"); document.body.appendChild(host); }
    const t = document.createElement("div");
    t.className = "toast " + (kind || "");
    t.textContent = message;
    host.appendChild(t);
    setTimeout(() => t.classList.add("out"), kind === "bad" ? 6000 : 3200);
    setTimeout(() => t.remove(), kind === "bad" ? 6600 : 3800);
  };


  /* ---------- Shell: sidebar navigation shared by every page ---------- */
  S.icon = function (name) {
    const p = {
      home: '<path d="M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z"/>',
      pack: '<rect x="3" y="7" width="18" height="10" rx="2"/><path d="M7 11h6M7 14h3"/><rect x="15" y="10" width="3" height="4"/>',
      holo: '<path d="M12 3l8 4.5v9L12 21l-8-4.5v-9z"/><path d="M12 12l8-4.5M12 12v9M12 12L4 7.5"/>',
      plus: '<path d="M12 5v14M5 12h14"/>',
      classic: '<rect x="4" y="4" width="16" height="16" rx="2"/><path d="M8 9h8M8 13h5"/>',
      glyph: '<rect x="3.5" y="3.5" width="17" height="17" rx="3"/><path d="M12 7l1.5 3.2 3.5.4-2.6 2.4.7 3.5L12 14.8 8.9 16.5l.7-3.5L7 10.6l3.5-.4z"/>',
      book: '<path d="M5 4h11a3 3 0 0 1 3 3v13H8a3 3 0 0 1-3-3z"/><path d="M5 17a3 3 0 0 1 3-3h11"/>',
      megaphone: '<path d="M4 10v4a1 1 0 0 0 1 1h3l7 4V5L8 9H5a1 1 0 0 0-1 1z"/><path d="M8 15l1.5 4.5"/><path d="M18.5 9.5a3.5 3.5 0 0 1 0 5"/>',
      npc: '<circle cx="12" cy="6.5" r="3"/><path d="M7 21v-6.5A2.5 2.5 0 0 1 9.5 12h5a2.5 2.5 0 0 1 2.5 2.5V21"/><path d="M10 21v-4h4v4"/>',
      hud: '<rect x="3" y="4" width="18" height="16" rx="2"/><path d="M7 8h10"/><rect x="6" y="14" width="12" height="3" rx="1"/>',
      spark: '<path d="M12 3v4M12 17v4M3 12h4M17 12h4M6 6l2.5 2.5M15.5 15.5L18 18M6 18l2.5-2.5M15.5 8.5L18 6"/>',
    }[name] || '<circle cx="12" cy="12" r="8"/>';
    return '<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + p + "</svg>";
  };

  S.shell = function (opts) {
    const tools = window.PHUWMC_TOOLS || [];
    const cats = window.PHUWMC_CATEGORIES || [];
    const nav = document.getElementById("studio-nav");
    if (!nav) return;
    const link = (href, icon, label, active, extra) =>
      `<a class="nav-link${active ? " active" : ""}" href="${S.root + href}"${active ? ' aria-current="page"' : ""}>${S.icon(icon)}<span>${S.esc(label)}</span>${extra || ""}</a>`;
    // Ready tools under their category's name (tools without a known category go last, under "Tools").
    const ready = tools.filter((t) => t.status === "ready");
    const groups = cats.map((c) => ({ name: c.name, tools: ready.filter((t) => t.category === c.id) }));
    groups.push({ name: groups.some((g) => g.tools.length) ? "More tools" : "Tools", tools: ready.filter((t) => !cats.some((c) => c.id === t.category)) });
    nav.innerHTML =
      `<a class="brand" href="${S.root}index.html"><img src="${S.root}assets/logo.png" alt="" width="34" height="34"><span><b>PHUWMC</b><small>Creator Studio</small></span></a>` +
      `<nav aria-label="Studio">` +
      link("index.html", "home", "Home", opts.tool === "home") +
      groups.filter((g) => g.tools.length).map((g) => `<div class="nav-label">${S.esc(g.name)}</div>` + g.tools.map((t) => link(t.href, t.icon, t.name, opts.tool === t.id)).join("")).join("") +
      (tools.some((t) => t.status !== "ready") ? `<div class="nav-label">Coming soon</div>` + tools.filter((t) => t.status !== "ready").map((t) => `<span class="nav-link soon">${S.icon(t.icon)}<span>${S.esc(t.name)}</span></span>`).join("") : "") +
      `</nav><div class="nav-foot"><span id="studio-save" data-state="saved"></span></div>`;
    if (opts.tool !== "home") S.setSaveState("saved"); else document.getElementById("studio-save").textContent = "Work in every tool is autosaved in this browser.";
  };
})();
