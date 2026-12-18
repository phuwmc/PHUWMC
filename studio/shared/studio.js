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
      music: '<path d="M9 18V5l11-2v13"/><circle cx="6" cy="18" r="3"/><circle cx="17" cy="16" r="3"/>',
      crown: '<path d="M3 8l4 4 5-7 5 7 4-4-2 11H5L3 8z"/><path d="M5 19h14"/>',
      npc: '<circle cx="12" cy="6.5" r="3"/><path d="M7 21v-6.5A2.5 2.5 0 0 1 9.5 12h5a2.5 2.5 0 0 1 2.5 2.5V21"/><path d="M10 21v-4h4v4"/>',
      hud: '<rect x="3" y="4" width="18" height="16" rx="2"/><path d="M7 8h10"/><rect x="6" y="14" width="12" height="3" rx="1"/>',
      text: '<path d="M4 7V5h11v2M9.5 5v14M7.5 19h4"/><path d="M14 12v-1.5h7V12M17.5 10.5V19M16 19h3"/>',
      window: '<rect x="3" y="4" width="18" height="16" rx="2"/><path d="M3 8.5h18"/><rect x="6" y="11" width="4" height="4"/><rect x="12" y="11" width="4" height="4"/>',
      spark: '<path d="M12 3v4M12 17v4M3 12h4M17 12h4M6 6l2.5 2.5M15.5 15.5L18 18M6 18l2.5-2.5M15.5 8.5L18 6"/>',
    }[name] || '<circle cx="12" cy="12" r="8"/>';
    return '<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + p + "</svg>";
  };

  /* Favourite tools, pinned to the top of the sidebar. Per browser; the Studio works without it. */
  const FAV_KEY = "phuwmc-studio-favourites";
  S.favourites = {
    list() { try { const v = JSON.parse(localStorage.getItem(FAV_KEY) || "[]"); return Array.isArray(v) ? v : []; } catch (e) { return []; } },
    has(id) { return S.favourites.list().includes(id); },
    toggle(id) {
      const l = S.favourites.list(), i = l.indexOf(id);
      if (i >= 0) l.splice(i, 1); else l.push(id);
      try { localStorage.setItem(FAV_KEY, JSON.stringify(l)); } catch (e) { /* not kept */ }
      return i < 0;
    },
  };

  const HEART = '<svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true"><path d="M12 20.5s-7.5-4.6-9.2-9.3C1.6 7.8 3.8 4.5 7.2 4.5c2 0 3.6 1.1 4.8 2.8 1.2-1.7 2.8-2.8 4.8-2.8 3.4 0 5.6 3.3 4.4 6.7-1.7 4.7-9.2 9.3-9.2 9.3z"/></svg>';
  const SEARCH = '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="11" cy="11" r="6.5"/><path d="M16 16l4.5 4.5"/></svg>';
  const MENU = '<svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M4 7h16M4 12h16M4 17h16"/></svg>';
  const CLOSE = '<svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><path d="M6 6l12 12M18 6L6 18"/></svg>';

  /* One sidebar for every page, in the style of mcutils.com: the logo, a search box, then every
     tool in one list with an icon. Hearted tools are pinned to the top. On phones it is a menu
     behind the button in the top bar. */
  S.shell = function (opts) {
    const tools = window.PHUWMC_TOOLS || [];
    const cats = window.PHUWMC_CATEGORIES || [];
    const nav = document.getElementById("studio-nav");
    if (!nav) return;
    const catName = (t) => (cats.find((c) => c.id === t.category) || {}).name || "";
    const order = (t) => { const i = cats.findIndex((c) => c.id === t.category); return (i < 0 ? 99 : i) * 1000 + (parseInt(t.num, 10) || 0); };
    const ready = tools.filter((t) => t.status === "ready").sort((a, b) => order(a) - order(b));
    const soon = tools.filter((t) => t.status !== "ready");
    const row = (t) => {
      const active = opts.tool === t.id, fav = S.favourites.has(t.id);
      const words = [t.name, catName(t), t.summary || "", (t.tags || []).join(" ")].join(" ").toLowerCase();
      return `<div class="tool-row" data-id="${S.esc(t.id)}" data-words="${S.esc(words)}">` +
        `<a class="nav-link${active ? " active" : ""}" href="${S.root + t.href}"${active ? ' aria-current="page"' : ""} title="${S.esc(t.summary || t.name)}">` +
        `<span class="nav-ico">${S.icon(t.icon)}</span><span class="nav-name">${S.esc(t.name)}</span></a>` +
        `<button type="button" class="fav${fav ? " on" : ""}" aria-pressed="${fav}" aria-label="${fav ? "Remove" : "Add"} ${S.esc(t.name)} ${fav ? "from" : "to"} favourites" title="${fav ? "Unpin" : "Pin to the top"}">${HEART}</button></div>`;
    };
    nav.innerHTML =
      `<div class="side-top">` +
        `<a class="brand" href="${S.root}index.html"><img src="${S.root}assets/logo.png" alt="" width="34" height="34"><span><b>PHUWMC</b><small>Creator Studio</small></span></a>` +
        `<button type="button" class="nav-toggle" aria-expanded="false" aria-controls="studio-menu" aria-label="Open the tool list">${MENU}</button>` +
      `</div>` +
      `<div class="side-menu" id="studio-menu">` +
        `<label class="nav-search">${SEARCH}<input type="search" id="studio-search" placeholder="Search for a tool" autocomplete="off" aria-label="Search for a tool"><kbd aria-hidden="true">/</kbd></label>` +
        `<nav aria-label="Studio tools">` +
          `<div class="tool-row home"><a class="nav-link${opts.tool === "home" ? " active" : ""}" href="${S.root}index.html"${opts.tool === "home" ? ' aria-current="page"' : ""}><span class="nav-ico">${S.icon("home")}</span><span class="nav-name">All tools</span></a></div>` +
          `<div class="nav-group" id="nav-favs"><div class="nav-label">Favourites</div><div class="nav-list"></div></div>` +
          `<div class="nav-group" id="nav-all"><div class="nav-label">Tools</div><div class="nav-list">${ready.map(row).join("")}</div></div>` +
          (soon.length ? `<div class="nav-group" id="nav-soon"><div class="nav-label">Coming soon</div><div class="nav-list">` +
            soon.map((t) => `<div class="tool-row soon" data-words="${S.esc((t.name + " " + catName(t)).toLowerCase())}"><span class="nav-link"><span class="nav-ico">${S.icon(t.icon)}</span><span class="nav-name">${S.esc(t.name)}</span></span></div>`).join("") + `</div></div>` : "") +
          `<p class="nav-empty" hidden>No tools match. Try another word.</p>` +
        `</nav>` +
        `<div class="nav-foot"><span id="studio-save" data-state="saved"></span></div>` +
      `</div>`;

    const favBox = nav.querySelector("#nav-favs .nav-list"), allBox = nav.querySelector("#nav-all .nav-list");
    const search = nav.querySelector("#studio-search"), empty = nav.querySelector(".nav-empty");
    // Hearted tools move into Favourites, in the order they were hearted.
    const place = () => {
      const favs = S.favourites.list();
      ready.forEach((t) => { const r = nav.querySelector(`.tool-row[data-id="${t.id}"]`); if (r && !favs.includes(t.id)) allBox.appendChild(r); });
      favs.forEach((id) => { const r = nav.querySelector(`.tool-row[data-id="${id}"]`); if (r) favBox.appendChild(r); });
      filter();
    };
    const filter = () => {
      const q = search.value.trim().toLowerCase();
      let shown = 0;
      nav.querySelectorAll(".tool-row:not(.home)").forEach((r) => { const ok = !q || q.split(/\s+/).every((w) => r.dataset.words.includes(w)); r.hidden = !ok; if (ok) shown++; });
      nav.querySelectorAll(".nav-group").forEach((g) => { g.hidden = ![...g.querySelectorAll(".tool-row")].some((r) => !r.hidden); });
      // While searching, one plain list: the group names only matter when browsing.
      nav.classList.toggle("searching", !!q);
      empty.hidden = shown > 0;
    };
    nav.addEventListener("click", (e) => {
      const b = e.target.closest(".fav");
      if (!b) return;
      const r = b.closest(".tool-row"), t = tools.find((x) => x.id === r.dataset.id), on = S.favourites.toggle(r.dataset.id);
      b.classList.toggle("on", on); b.setAttribute("aria-pressed", on);
      b.setAttribute("aria-label", `${on ? "Remove" : "Add"} ${t.name} ${on ? "from" : "to"} favourites`); b.title = on ? "Unpin" : "Pin to the top";
      place(); b.focus();
    });
    search.addEventListener("input", filter);
    search.addEventListener("keydown", (e) => {
      if (e.key === "Enter") { const first = nav.querySelector(".tool-row:not([hidden]):not(.soon):not(.home) a"); if (first) first.click(); }
      if (e.key === "Escape") { search.value = ""; filter(); search.blur(); }
    });
    // "/" jumps to the search box, unless you are typing somewhere.
    document.addEventListener("keydown", (e) => {
      if (e.key !== "/" || e.ctrlKey || e.metaKey || e.altKey) return;
      const a = document.activeElement;
      if (a && (a.isContentEditable || /^(input|textarea|select)$/i.test(a.tagName))) return;
      e.preventDefault(); setOpen(true); search.focus();
    });
    // Phones: the list opens over the page and closes after a pick.
    const toggle = nav.querySelector(".nav-toggle");
    const setOpen = (open) => {
      nav.classList.toggle("open", open);
      toggle.setAttribute("aria-expanded", open);
      toggle.setAttribute("aria-label", open ? "Close the tool list" : "Open the tool list");
      toggle.innerHTML = open ? CLOSE : MENU;
    };
    toggle.addEventListener("click", () => setOpen(!nav.classList.contains("open")));
    document.addEventListener("keydown", (e) => { if (e.key === "Escape" && nav.classList.contains("open")) setOpen(false); });
    place();
    if (opts.tool !== "home") S.setSaveState("saved"); else document.getElementById("studio-save").textContent = "Work in every tool is autosaved in this browser.";
  };
})();
