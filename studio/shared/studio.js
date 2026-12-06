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


  /* ---------- Studio Link: send files straight to the server ----------
     The plugin's Studio Link (studio-link.yml, /studio) takes files from here. Pairing uses a
     one-time code from /studio link; the token it gives is kept in this browser only. Nothing
     changes on the server until an admin runs /studio apply. */
  const LINK_KEY = "phuwmc-studio-link";
  let linkMemory = null;
  function readLink() {
    try { const v = JSON.parse(localStorage.getItem(LINK_KEY) || "null"); if (v && v.base && v.token) return v; } catch (e) { /* storage blocked */ }
    return linkMemory;
  }
  function writeLink(v) {
    linkMemory = v;
    try { v ? localStorage.setItem(LINK_KEY, JSON.stringify(v)) : localStorage.removeItem(LINK_KEY); } catch (e) { /* memory only */ }
    S.link.render();
  }
  /** "play.example.net" -> "http://play.example.net:8164"; keeps a scheme or port that was typed. */
  function baseUrl(address, port) {
    let a = String(address || "").trim().replace(/\/+$/, "");
    if (!a) return null;
    if (!/^https?:\/\//i.test(a)) a = "http://" + a;
    try {
      const u = new URL(a);
      if (!u.port && port) u.port = String(port);
      return u.origin;
    } catch (e) { return null; }
  }
  async function call(base, path, opts) {
    let res;
    try { res = await fetch(base + path, opts); } catch (e) {
      throw new Error("Couldn't reach " + base + ". Check the address and port, that the server is running, and that the port (studio-link.yml) is open on your host.");
    }
    let body = {};
    try { body = await res.json(); } catch (e) { /* not JSON */ }
    if (!res.ok || body.ok === false) { const err = new Error(body.error || ("The server answered " + res.status + ".")); err.status = res.status; throw err; }
    return body;
  }

  S.link = {
    /** {base, token, server} or null. */
    state: readLink,
    /** Opens the "Link to server" dialog; resolves true once linked. */
    open() {
      return new Promise((resolve) => {
        const cur = readLink();
        let host = "", port = 8164;
        if (cur) { try { const u = new URL(cur.base); host = u.hostname; port = u.port || 8164; } catch (e) { /* ignore */ } }
        const back = document.createElement("div");
        back.className = "modal-back";
        back.innerHTML = `<div class="modal link-modal" role="dialog" aria-modal="true" aria-labelledby="linkTitle">
          <div class="panel-head"><h3 id="linkTitle">Link to your server</h3><button type="button" class="btn icon-btn ghost sm" data-x aria-label="Close">✕</button></div>
          <form class="panel-body link-form">
            <p class="hint">Send files from the Studio straight to the server. Nothing changes there until an admin runs <code>/studio apply</code> in game.</p>
            ${cur ? `<div class="link-now">Linked to <b>${S.esc(cur.server || cur.base)}</b> <span class="hint">(${S.esc(cur.base)})</span> <button type="button" class="btn sm danger" data-unlink>Unlink</button></div>` : ""}
            <ol class="link-steps">
              <li>In game (or the console), run <code>/studio link</code>. It gives a code like <code>K7Q-2MX</code>, valid 10 minutes.</li>
              <li>Enter your server's address, the Studio Link port and the code.</li>
            </ol>
            <div class="link-row">
              <label class="field">Server address<input name="host" required placeholder="play.yourserver.net" value="${S.esc(host)}" autocomplete="off" spellcheck="false"></label>
              <label class="field">Port<input name="port" type="number" min="1" max="65535" value="${S.esc(port)}"></label>
            </div>
            <label class="field">Code from /studio link<input name="code" required placeholder="ABC-123" autocomplete="off" spellcheck="false" maxlength="9" style="text-transform:uppercase;font-family:var(--mono);letter-spacing:.08em"></label>
            <p class="link-error" role="alert" hidden></p>
            <div class="link-actions"><button type="button" class="btn ghost" data-x>Cancel</button><button type="submit" class="btn primary">Link</button></div>
            <p class="hint">The port is <code>port</code> in <code>studio-link.yml</code> (8164 unless you changed it) and must be open on your host, like the resource pack's. The link is kept in this browser only.</p>
          </form></div>`;
        document.body.appendChild(back);
        const form = back.querySelector("form"), err = back.querySelector(".link-error");
        const close = (ok) => { back.remove(); document.removeEventListener("keydown", esc); resolve(ok); };
        const esc = (e) => { if (e.key === "Escape") close(!!readLink()); };
        document.addEventListener("keydown", esc);
        back.addEventListener("click", (e) => { if (e.target === back || e.target.closest("[data-x]")) close(!!readLink()); });
        const unlink = back.querySelector("[data-unlink]");
        if (unlink) unlink.onclick = () => { writeLink(null); S.toast("Unlinked. Run /studio unlink in game to forget this Studio on the server too."); close(false); };
        form.querySelector(cur ? "[name=code]" : "[name=host]").focus();
        form.addEventListener("submit", async (e) => {
          e.preventDefault();
          err.hidden = true;
          const base = baseUrl(form.host.value, form.port.value);
          if (!base) { err.textContent = "That address doesn't look right. Use something like play.yourserver.net or 123.45.67.89."; err.hidden = false; return; }
          const btn = form.querySelector("[type=submit]"); btn.disabled = true; btn.textContent = "Linking…";
          try {
            const r = await call(base, "/studio/pair", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ code: form.code.value.trim().toUpperCase() }) });
            writeLink({ base, token: r.token, server: r.server || base, files: r.files || [] });
            S.toast("Linked to " + (r.server || base) + ".");
            close(true);
          } catch (ex) {
            err.textContent = ex.message; err.hidden = false;
            btn.disabled = false; btn.textContent = "Link";
          }
        });
      });
    },
    /** Sends one file (e.g. "hud.yml", "holograms/spawn.json", "resourcepack/phuwmcpack.zip"). Links first if needed. */
    async send(file, data) {
      let cur = readLink();
      if (!cur) { if (!(await S.link.open())) return false; cur = readLink(); }
      const body = data instanceof Blob ? data : new Blob([data]);
      try {
        await call(cur.base, "/studio/upload?file=" + encodeURIComponent(file), { method: "POST", headers: { Authorization: "Bearer " + cur.token }, body });
        S.toast(`Sent ${file} to ${cur.server || cur.base}. In game, run /studio apply to use it (/studio status lists what's waiting).`);
        return true;
      } catch (ex) {
        if (ex.status === 401) {
          writeLink(null);
          S.toast("The server doesn't know this Studio any more (it was unlinked). Link again with a new code.", "bad");
          if (await S.link.open()) return S.link.send(file, data);
          return false;
        }
        S.toast("Not sent: " + ex.message, "bad");
        return false;
      }
    },
    /** A "Send to server" button for a tool's toolbar. getFile() returns {file, data} or null (then nothing is sent). */
    button(getFile, label) {
      const b = document.createElement("button");
      b.type = "button"; b.className = "btn"; b.dataset.studioSend = "";
      b.title = "Send this file straight to your server (Studio Link). An admin applies it with /studio apply.";
      b.innerHTML = '<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 12l16-8-6 16-2-6z"/><path d="M12 14l8-10"/></svg><span>' + S.esc(label || "Send to server") + "</span>";
      b.onclick = async () => {
        const f = await getFile();
        if (!f) return;
        b.disabled = true;
        try { await S.link.send(f.file, f.data); } finally { b.disabled = false; }
      };
      return b;
    },
    /** Shows the link state at the bottom of the sidebar. */
    render() {
      const el = document.getElementById("studio-link");
      if (!el) return;
      const cur = readLink();
      el.innerHTML = cur
        ? `<span class="dot on" aria-hidden="true"></span><span class="link-label">Linked to <b>${S.esc(cur.server || cur.base)}</b></span>`
        : `<span class="dot" aria-hidden="true"></span><span class="link-label">Not linked to a server</span>`;
      el.title = cur ? "Studio Link: " + cur.base + ". Click to change or unlink." : "Link the Studio to your server to send files straight to it.";
    },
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
      `</nav><div class="nav-foot"><button type="button" id="studio-link" class="link-chip"></button><span id="studio-save" data-state="saved"></span></div>`;
    if (opts.tool !== "home") S.setSaveState("saved"); else document.getElementById("studio-save").textContent = "Work in every tool is autosaved in this browser.";
    S.link.render();
    document.getElementById("studio-link").onclick = () => S.link.open();
  };
})();
