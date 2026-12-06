/* Announcement Editor - edits the plugin's announcements.yml: list, fields, messages with a live chat preview,
   the plugin's checks, import (file, paste or drop) and export (download or copy). The file format lives in model.js. */
(async function () {
  "use strict";
  const S = window.STUDIO, AM = window.AnnouncementModel, P = window.AnnPreview;
  const $ = (id) => document.getElementById(id), esc = S.esc;
  S.shell({ tool: "announcement-editor" });

  /* ================= State, autosave, undo ================= */
  const KEY = "announcement-editor:project";
  let doc, sel = 0, samples = {}, issues = [], view = "edit";
  try {
    const saved = await S.store.get(KEY);
    if (saved && saved.doc && Array.isArray(saved.doc.announcements)) { doc = saved.doc; sel = saved.sel == null ? 0 : saved.sel; samples = saved.samples || {}; }
  } catch (e) { /* start fresh */ }
  if (!doc) doc = AM.parse(AM.STARTER).doc;
  doc.extra = doc.extra || {};
  const validSel = () => { if (sel !== "file" && !(sel >= 0 && sel < doc.announcements.length)) sel = doc.announcements.length ? 0 : "file"; };
  validSel();

  const autosave = S.autosaver(KEY, () => {
    S.store.set("announcement-editor:summary", { name: "announcements.yml", detail: doc.announcements.length + " announcement" + (doc.announcements.length === 1 ? "" : "s"), time: Date.now() });
    return { doc, sel, samples };
  }, 600);

  const hist = { undo: [], redo: [], lastKey: null, lastTime: 0 };
  const snap = () => JSON.stringify({ doc, sel });
  /** Call before a change. Typing in one field within a second counts as one step. */
  function remember(key) {
    const now = Date.now();
    if (key && key === hist.lastKey && now - hist.lastTime < 1000) { hist.lastTime = now; return; }
    hist.undo.push(snap()); if (hist.undo.length > 100) hist.undo.shift();
    hist.redo.length = 0; hist.lastKey = key || null; hist.lastTime = now; updateUndo();
  }
  function restore(s) { const o = JSON.parse(s); doc = o.doc; sel = o.sel; validSel(); everything(); autosave(); }
  function undo() { if (!hist.undo.length) return; hist.redo.push(snap()); restore(hist.undo.pop()); hist.lastKey = null; updateUndo(); }
  function redo() { if (!hist.redo.length) return; hist.undo.push(snap()); restore(hist.redo.pop()); hist.lastKey = null; updateUndo(); }
  function updateUndo() { $("undo").disabled = !hist.undo.length; $("redo").disabled = !hist.redo.length; }
  $("undo").onclick = undo; $("redo").onclick = redo;
  document.addEventListener("keydown", (e) => {
    if (!(e.ctrlKey || e.metaKey) || e.key.toLowerCase() !== "z") return;
    if (e.target.closest("input, textarea, select")) return; // the field's own undo
    e.preventDefault(); e.shiftKey ? redo() : undo();
  });
  /** After any change to doc: checks, list, previews and autosave (inputs are left alone while typing). */
  function changed() { check(); renderList(); refreshPreviews(); if (view === "yaml") renderYaml(); autosave(); }

  /* ================= Checks ================= */
  function check() {
    issues = AM.validate(doc);
    const errors = issues.filter((x) => x.level === "error").length, warns = issues.length - errors;
    const pill = $("problems");
    pill.dataset.state = errors ? "bad" : warns ? "warn" : "good";
    pill.textContent = errors ? `${errors} problem${errors === 1 ? "" : "s"}${warns ? ` · ${warns} note${warns === 1 ? "" : "s"}` : ""}` : warns ? `No problems · ${warns} note${warns === 1 ? "" : "s"}` : "No problems";
    pill.disabled = !issues.length;
    // Inline messages next to each field of the open pane.
    document.querySelectorAll("#main [data-err]").forEach((el) => {
      const scope = el.dataset.scope === "file" ? "file" : Number(el.dataset.scope), field = el.dataset.err;
      const list = issues.filter((x) => x.scope === scope && (x.field === field || (field === "sound" && String(x.field).startsWith("sound:"))));
      el.hidden = !list.length;
      el.className = "field-error" + (list.length && list.every((x) => x.level === "warn") ? " warn" : "");
      el.innerHTML = list.map((x) => esc(x.message)).join("<br>");
      const input = el.dataset.for && document.getElementById(el.dataset.for);
      if (input) { input.setAttribute("aria-invalid", list.some((x) => x.level === "error")); if (list.length) input.setAttribute("aria-describedby", el.id); else input.removeAttribute("aria-describedby"); }
    });
  }
  $("problems").onclick = () => {
    const first = issues.find((x) => x.level === "error") || issues[0];
    if (first) goTo(first);
  };
  function goTo(issue) {
    setView("edit");
    if (sel !== issue.scope) { sel = issue.scope; renderList(); renderMain(); }
    const el = document.querySelector(`#main [data-err="${issue.field}"][data-scope="${issue.scope}"]`) || document.querySelector(`#main [data-err^="${String(issue.field).split(":")[0]}"]`);
    const target = el && el.dataset.for ? document.getElementById(el.dataset.for) : el;
    if (target) { target.scrollIntoView({ block: "center", behavior: "smooth" }); if (target.focus) target.focus({ preventScroll: true }); }
  }

  /* ================= Sidebar list ================= */
  const msgCount = (a) => a.messages.filter((m) => AM.clean(m)).length;
  function badge(scope) {
    const list = issues.filter((x) => x.scope === scope), e = list.filter((x) => x.level === "error").length;
    if (!list.length) return "";
    return `<span class="badge ${e ? "bad" : "warn"}" title="${e ? e + " problem" + (e === 1 ? "" : "s") : list.length + " note" + (list.length === 1 ? "" : "s")}">${e || list.length}</span>`;
  }
  function renderList() {
    $("listTitle").textContent = `Announcements (${doc.announcements.length})`;
    const s = doc.settings;
    $("fileSummary").textContent = `first ${s.firstDelay != null ? s.firstDelay : AM.DEFAULTS.firstDelay} · gap ${s.minGap != null ? s.minGap : AM.DEFAULTS.minGap}`;
    $("fileItem").classList.toggle("on", sel === "file");
    $("fileItem").setAttribute("aria-current", sel === "file");
    $("fileItem").querySelector("[data-badge]").outerHTML = `<span data-badge="file">${badge("file")}</span>`;
    $("annList").innerHTML = doc.announcements.length ? doc.announcements.map((a, i) => `<li>
        <button type="button" class="ann-item${sel === i ? " on" : ""}${a.enabled === false ? " off" : ""}" data-sel="${i}" aria-current="${sel === i}">
          <span class="dot" title="${a.enabled === false ? "Off" : "On"}"></span>
          <span class="ann-text"><b>${esc(a.id || "(no name)")}</b><small>every ${esc(a.interval || "?")} · ${esc(a.mode)} · ${msgCount(a)} message${msgCount(a) === 1 ? "" : "s"}${a.enabled === false ? " · off" : ""}</small></span>
          ${badge(i)}
        </button></li>`).join("") : `<li class="hint empty-list">No announcements yet. Add one, or import a file.</li>`;
  }
  $("fileItem").onclick = () => select("file");
  $("annList").addEventListener("click", (e) => { const b = e.target.closest("[data-sel]"); if (b) select(Number(b.dataset.sel)); });
  function select(s) {
    sel = s; renderList(); renderMain(); autosave();
    if (window.matchMedia("(max-width: 860px)").matches) $("main").scrollIntoView({ block: "start", behavior: "smooth" });
  }
  function uniqueId(base) {
    base = String(base).replace(/[^A-Za-z0-9_-]/g, "-").slice(0, 32) || "announcement";
    if (!doc.announcements.some((a) => a.id === base)) return base;
    for (let n = 2; ; n++) { const id = base.slice(0, 32 - String(n).length - 1) + "-" + n; if (!doc.announcements.some((a) => a.id === id)) return id; }
  }
  $("addAnn").onclick = () => {
    remember();
    const a = AM.blankAnnouncement(uniqueId("announcement"));
    a.messages = ["<brand><bold>PHUWMC</bold></brand> <dark_gray>»</dark_gray> <white>Title\n<gray>Write your announcement here, %player_name%."];
    doc.announcements.push(a);
    sel = doc.announcements.length - 1;
    everything();
    autosave();
    const id = $("f-id"); if (id) { id.focus(); id.select(); }
  };

  /* ================= Main pane ================= */
  const field = (id, label, input, errKey, scope, hint) =>
    `<label class="field" for="${id}"><span>${label}</span>${input}${hint ? `<span class="hint" id="${id}-hint">${hint}</span>` : ""}<span class="field-error" id="${id}-err" data-err="${errKey}" data-scope="${scope}" data-for="${id}" hidden></span></label>`;
  const intervalHint = (v) => { const ms = AM.parseInterval(v); return ms == null ? "30s, 10m (minutes), 1h, 1h30m" : "= " + AM.formatMs(ms).replace(/(\d+)m\b/, "$1 min"); };

  function renderMain() {
    const main = $("main");
    if (sel === "file") return renderFile(main);
    const a = doc.announcements[sel];
    if (!a) { main.innerHTML = `<div class="empty-main"><p>No announcement is selected.</p><button type="button" class="btn primary" id="emptyAdd">+ Add announcement</button></div>`; $("emptyAdd").onclick = () => $("addAnn").click(); return; }
    const i = sel;
    const styleOpts = AM.DEFAULT_STYLES.map((s) => `<option value="${s}">`).join("");
    main.innerHTML = `
      <section class="panel ann-panel" aria-labelledby="annTitle">
        <div class="panel-head ann-head">
          <h2 id="annTitle" class="sr-only">Announcement ${esc(a.id)}</h2>
          <label class="switch"><input type="checkbox" id="f-enabled" ${a.enabled !== false ? "checked" : ""}><span class="track" aria-hidden="true"></span><span id="enabledText">${a.enabled !== false ? "On" : "Off"}</span></label>
          <div class="row-actions">
            <button type="button" class="btn sm" id="dupAnn">Duplicate</button>
            <button type="button" class="btn sm danger" id="delAnn">Remove</button>
          </div>
        </div>
        <div class="panel-body grid-fields">
          ${field("f-id", "Name (id)", `<input id="f-id" value="${esc(a.id)}" maxlength="64" spellcheck="false" autocomplete="off">`, "id", i, "Letters, numbers, - and _ (up to 32). Used in /announcements commands.")}
          ${field("f-interval", "Interval", `<input id="f-interval" value="${esc(a.interval)}" spellcheck="false" autocomplete="off" placeholder="10m">`, "interval", i, intervalHint(a.interval))}
          ${field("f-mode", "Mode", `<select id="f-mode">${AM.MODES.map((m) => `<option value="${m}" ${a.mode === m ? "selected" : ""}>${{ rotate: "rotate (in order)", random: "random", fixed: "fixed (always the first)" }[m]}</option>`).join("")}${AM.MODES.includes(a.mode) ? "" : `<option value="${esc(a.mode)}" selected>${esc(a.mode || "(empty)")} (not valid)</option>`}</select>`, "mode", i)}
          ${field("f-style", "Style", `<input id="f-style" list="styleList" value="${esc(a.style || "")}" spellcheck="false" autocomplete="off" placeholder="file's style (${esc(doc.settings.style || AM.DEFAULTS.style)})"><datalist id="styleList">${styleOpts}</datalist>`, "style", i, "A style from messages.yml. Empty = the file's style.")}
          ${field("f-spacing", "Spacing", `<select id="f-spacing"><option value="">File's setting (${(typeof doc.settings.spacing === "boolean" ? doc.settings.spacing : AM.DEFAULTS.spacing) ? "on" : "off"})</option><option value="true" ${a.spacing === true ? "selected" : ""}>Empty line above and below</option><option value="false" ${a.spacing === false ? "selected" : ""}>No empty lines</option></select>`, "spacing", i)}
          ${field("f-permission", "Permission", `<input id="f-permission" value="${esc(a.permission || "")}" spellcheck="false" autocomplete="off" placeholder="everyone">`, "permission", i, "Only players with this permission see it. Empty = everyone.")}
          ${field("f-worlds", "Worlds", `<input id="f-worlds" value="${esc((a.worlds || []).join(", "))}" spellcheck="false" autocomplete="off" placeholder="every world">`, "worlds", i, "Comma-separated world names. Empty = every world.")}
          ${Object.keys(a.extra || {}).length ? `<p class="hint extra-note">Kept as they are: ${Object.keys(a.extra).map((k) => `<code>${esc(k)}</code>`).join(", ")}</p>` : ""}
        </div>
      </section>
      <section class="messages" aria-labelledby="msgTitle">
        <div class="section-head"><h2 id="msgTitle">Messages</h2><span class="hint" id="msgHint"></span></div>
        <span class="field-error" id="messages-err" data-err="messages" data-scope="${i}" hidden></span>
        <div id="msgList"></div>
        <button type="button" class="btn" id="addMsg">+ Add message</button>
      </section>`;

    const bind = (id, key, fn) => $(id).addEventListener("input", (e) => { remember(key); fn(e.target.value, e.target); changed(); });
    bind("f-id", "id" + i, (v) => { a.id = v.trim(); });
    bind("f-interval", "interval" + i, (v) => { a.interval = v.trim(); $("f-interval-hint").textContent = intervalHint(a.interval); });
    bind("f-style", "style" + i, (v) => { a.style = v.trim() || null; });
    bind("f-permission", "perm" + i, (v) => { a.permission = v.trim(); });
    bind("f-worlds", "worlds" + i, (v) => { a.worlds = v.split(",").map((w) => w.trim()).filter(Boolean); });
    $("f-mode").onchange = (e) => { remember(); a.mode = e.target.value; changed(); };
    $("f-spacing").onchange = (e) => { remember(); a.spacing = e.target.value === "" ? null : e.target.value === "true"; changed(); };
    $("f-enabled").onchange = (e) => { remember(); a.enabled = e.target.checked; $("enabledText").textContent = a.enabled ? "On" : "Off"; changed(); };
    $("dupAnn").onclick = () => {
      remember();
      const copy = JSON.parse(JSON.stringify(a));
      copy.id = uniqueId(a.id.slice(0, 27) + "-copy");
      doc.announcements.splice(i + 1, 0, copy);
      sel = i + 1; everything(); autosave();
      S.toast(`Duplicated as “${copy.id}”.`);
    };
    $("delAnn").onclick = () => {
      remember();
      doc.announcements.splice(i, 1);
      sel = doc.announcements.length ? Math.min(i, doc.announcements.length - 1) : "file";
      everything(); autosave();
      S.toast(`Removed “${a.id}”. Undo brings it back.`);
    };
    $("addMsg").onclick = () => { remember(); a.messages.push(""); renderMessages(a, i); changed(); const t = document.querySelectorAll("#msgList textarea"); t[t.length - 1].focus(); };
    renderMessages(a, i);
    check();
  }

  /* ---------- Messages ---------- */
  const TOOLS = [
    ["Bold", "<bold>", "</bold>"], ["Italic", "<italic>", "</italic>"], ["Underline", "<underlined>", "</underlined>"],
    ["Brand", "<brand>", "</brand>"], ["Gradient", "<gradient:#ED1C43:#FF5A75>", "</gradient>"],
    ["Link", "<click:open_url:'%discord_link%'><hover:show_text:'<gray>Opens %discord_link%'>", "</hover></click>"],
    ["Command", "<click:run_command:'/help'><hover:show_text:'<gray>Runs /help'>", "</hover></click>"],
    ["Hover", "<hover:show_text:'<gray>More info'>", "</hover>"],
  ];
  const COLORS = ["primary", "primary-light", "highlight", "accent", "success", "info", "error", "white", "gray", "dark_gray", "gold", "yellow", "green", "aqua", "red", "light_purple"];
  const PLACEHOLDERS = ["player_name", "online_players", "max_players", "discord_link", "level", "coins", "server_name", "player_world", "rank_name"];
  function renderMessages(a, i) {
    const list = $("msgList"), n = a.messages.length;
    $("msgHint").textContent = { rotate: "Sent in this order, one each time.", random: "One is picked at random each time.", fixed: "Only the first is sent." }[a.mode] || "";
    list.innerHTML = a.messages.map((m, k) => `
      <article class="panel msg" data-k="${k}">
        <div class="panel-head msg-head">
          <h3>Message ${k + 1}${n > 1 ? ` <span class="hint">of ${n}</span>` : ""}</h3>
          <div class="row-actions">
            <button type="button" class="btn sm icon-btn ghost" data-act="up" title="Move up" aria-label="Move message ${k + 1} up" ${k === 0 ? "disabled" : ""}>↑</button>
            <button type="button" class="btn sm icon-btn ghost" data-act="down" title="Move down" aria-label="Move message ${k + 1} down" ${k === n - 1 ? "disabled" : ""}>↓</button>
            <button type="button" class="btn sm ghost" data-act="dup">Duplicate</button>
            <button type="button" class="btn sm ghost danger" data-act="del" ${n === 1 ? "disabled" : ""}>Remove</button>
          </div>
        </div>
        <div class="msg-grid">
          <div class="msg-edit">
            <div class="toolbar" role="toolbar" aria-label="Insert into message ${k + 1}">
              ${TOOLS.map((t, x) => `<button type="button" class="btn sm" data-tool="${x}">${t[0]}</button>`).join("")}
              <select data-insert="color" aria-label="Colour"><option value="">Colour…</option>${COLORS.map((c) => `<option value="${c}">${c}</option>`).join("")}</select>
              <select data-insert="ph" aria-label="Placeholder"><option value="">Placeholder…</option>${PLACEHOLDERS.map((p) => `<option value="${p}">%${p}%</option>`).join("")}</select>
            </div>
            <textarea id="msg-${k}" rows="${Math.min(12, Math.max(3, m.split("\n").length + 1))}" spellcheck="false" aria-label="Message ${k + 1} (MiniMessage)">${esc(m)}</textarea>
            <span class="field-error" id="msg-${k}-err" data-err="message:${k}" data-scope="${i}" data-for="msg-${k}" hidden></span>
          </div>
          <div class="msg-preview">
            <div class="preview-label"><span>Chat preview</span><span class="hint" data-style-label></span></div>
            <div class="preview" data-preview="${k}"></div>
          </div>
        </div>
      </article>`).join("");
    // Grow each box to fit its text (wrapped lines too), up to a limit; it scrolls after that.
    const fit = (ta) => { ta.style.height = "auto"; ta.style.height = Math.min(420, ta.scrollHeight + 4) + "px"; };
    list.querySelectorAll("textarea").forEach((ta) => {
      const k = Number(ta.closest(".msg").dataset.k);
      fit(ta);
      ta.addEventListener("input", () => {
        remember("msg" + i + ":" + k);
        a.messages[k] = ta.value;
        fit(ta);
        changed();
      });
    });
    if (window.ResizeObserver && !list._ro) {
      // Refit when the width changes (wrapping changes), once per list element.
      let lastW = list.clientWidth;
      list._ro = new ResizeObserver(() => { if (list.clientWidth === lastW) return; lastW = list.clientWidth; requestAnimationFrame(() => list.querySelectorAll("textarea").forEach(fit)); });
      list._ro.observe(list);
    }
    list.querySelectorAll(".msg").forEach((box) => {
      const k = Number(box.dataset.k), ta = box.querySelector("textarea");
      const insert = (open, close) => {
        const s = ta.selectionStart, e = ta.selectionEnd, v = ta.value;
        ta.value = v.slice(0, s) + open + v.slice(s, e) + (close || "") + v.slice(e);
        ta.focus(); ta.setSelectionRange(s + open.length, e + open.length);
        ta.dispatchEvent(new Event("input"));
      };
      box.querySelectorAll("[data-tool]").forEach((b) => (b.onclick = () => { const t = TOOLS[Number(b.dataset.tool)]; insert(t[1], t[2]); }));
      box.querySelector('[data-insert="color"]').onchange = (e) => { if (e.target.value) insert(`<${e.target.value}>`, `</${e.target.value}>`); e.target.value = ""; };
      box.querySelector('[data-insert="ph"]').onchange = (e) => { if (e.target.value) insert(`%${e.target.value}%`, ""); e.target.value = ""; };
      box.querySelector(".msg-head").addEventListener("click", (e) => {
        const b = e.target.closest("[data-act]"); if (!b) return;
        remember();
        const act = b.dataset.act;
        if (act === "up" && k > 0) [a.messages[k - 1], a.messages[k]] = [a.messages[k], a.messages[k - 1]];
        if (act === "down" && k < a.messages.length - 1) [a.messages[k + 1], a.messages[k]] = [a.messages[k], a.messages[k + 1]];
        if (act === "dup") a.messages.splice(k + 1, 0, a.messages[k]);
        if (act === "del" && a.messages.length > 1) a.messages.splice(k, 1);
        renderMessages(a, i); changed();
      });
    });
    refreshPreviews();
  }
  function refreshPreviews() {
    if (sel === "file") { const h = $("filePreview"); if (h) P.render(h, "<gray>Your announcement goes here.", null, doc.settings, samples); return; }
    const a = doc.announcements[sel];
    if (!a) return;
    document.querySelectorAll("#msgList [data-preview]").forEach((el) => {
      const k = Number(el.dataset.preview);
      P.render(el, a.messages[k] || "", a, doc.settings, samples);
      const label = el.parentElement.querySelector("[data-style-label]");
      if (label) label.textContent = "style: " + el.querySelector(".chat").dataset.style;
    });
    const hint = $("msgHint");
    if (hint) hint.textContent = { rotate: "Sent in this order, one each time.", random: "One is picked at random each time.", fixed: "Only the first is sent." }[a.mode] || "";
  }

  /* ---------- File settings ---------- */
  function renderFile(main) {
    const s = doc.settings, D = AM.DEFAULTS;
    const extra = Object.keys(doc.extra || {});
    main.innerHTML = `
      <section class="panel" aria-labelledby="fileTitle">
        <div class="panel-head"><h2 id="fileTitle" class="pane-title">File settings</h2><span class="hint">Apply to every announcement. Empty = the plugin's default.</span></div>
        <div class="panel-body grid-fields">
          ${field("g-first", "First delay", `<input id="g-first" value="${esc(s.firstDelay == null ? "" : s.firstDelay)}" placeholder="${D.firstDelay}" spellcheck="false" autocomplete="off">`, "firstDelay", "file", "Wait this long after a start or reload before the first one (0 = straight away).")}
          ${field("g-gap", "Minimum gap", `<input id="g-gap" value="${esc(s.minGap == null ? "" : s.minGap)}" placeholder="${D.minGap}" spellcheck="false" autocomplete="off">`, "minGap", "file", "At least this long between any two announcements.")}
          ${field("g-style", "Default style", `<input id="g-style" list="gStyleList" value="${esc(s.style == null ? "" : s.style)}" placeholder="${D.style}" spellcheck="false" autocomplete="off"><datalist id="gStyleList">${AM.DEFAULT_STYLES.map((x) => `<option value="${x}">`).join("")}</datalist>`, "style", "file", "A style from messages.yml. announcement = the text as written.")}
          ${field("g-spacing", "Spacing", `<select id="g-spacing"><option value="">Plugin default (on)</option><option value="true" ${s.spacing === true ? "selected" : ""}>Empty line above and below</option><option value="false" ${s.spacing === false ? "selected" : ""}>No empty lines</option></select>`, "spacing", "file")}
          ${field("g-header", "Header", `<textarea id="g-header" rows="2" spellcheck="false" placeholder="Nothing">${esc(s.header || "")}</textarea>`, "header", "file", "A line added before every announcement.")}
          ${field("g-footer", "Footer", `<textarea id="g-footer" rows="2" spellcheck="false" placeholder="Nothing">${esc(s.footer || "")}</textarea>`, "footer", "file", "A line added after every announcement.")}
        </div>
      </section>
      <section class="panel" aria-labelledby="soundTitle">
        <div class="panel-head"><h3 id="soundTitle">Sound</h3><div class="row-actions"><button type="button" class="btn sm" id="addSound">+ Add sound</button>${s.sound != null ? `<button type="button" class="btn sm ghost" id="soundDefault">Use plugin default</button>` : ""}</div></div>
        <div class="panel-body">
          <p class="hint">${s.sound == null ? "Not set, so the plugin plays its default chime." : s.sound.length ? "Played to everyone who receives an announcement." : "No sound."}</p>
          <div class="sounds" id="sounds">${(s.sound || []).map((x, k) => `
            <div class="sound-row" data-k="${k}">
              <label class="field"><span>Sound</span><input data-f="sound" value="${esc(x.sound)}" spellcheck="false" autocomplete="off" placeholder="minecraft:block.note_block.chime"></label>
              <label class="field"><span>Volume</span><input data-f="volume" inputmode="decimal" value="${x.volume == null ? "" : esc(x.volume)}" placeholder="1"></label>
              <label class="field"><span>Pitch</span><input data-f="pitch" inputmode="decimal" value="${x.pitch == null ? "" : esc(x.pitch)}" placeholder="1"></label>
              <label class="field"><span>Delay (ticks)</span><input data-f="delayTicks" inputmode="numeric" value="${x.delayTicks == null ? "" : esc(x.delayTicks)}" placeholder="0"></label>
              <button type="button" class="btn sm ghost danger" data-del aria-label="Remove sound ${k + 1}">Remove</button>
            </div>`).join("")}</div>
          <span class="field-error" id="sound-err" data-err="sound" data-scope="file" hidden></span>
        </div>
      </section>
      <section class="panel" aria-labelledby="fpTitle">
        <div class="panel-head"><h3 id="fpTitle">How the settings look</h3></div>
        <div class="panel-body"><div class="preview" data-preview="file" id="filePreview"></div>
        ${extra.length ? `<p class="hint extra-note">Other settings in the file are kept as they are: ${extra.map((k) => `<code>${esc(k)}</code>`).join(", ")}</p>` : ""}</div>
      </section>`;
    const bind = (id, key, fn) => $(id).addEventListener("input", (e) => { remember(key); fn(e.target.value); changed(); });
    bind("g-first", "gfirst", (v) => { s.firstDelay = v.trim() === "" ? null : v.trim(); });
    bind("g-gap", "ggap", (v) => { s.minGap = v.trim() === "" ? null : v.trim(); });
    bind("g-style", "gstyle", (v) => { s.style = v.trim() === "" ? null : v.trim(); });
    bind("g-header", "gheader", (v) => { s.header = v === "" ? null : v; });
    bind("g-footer", "gfooter", (v) => { s.footer = v === "" ? null : v; });
    $("g-spacing").onchange = (e) => { remember(); s.spacing = e.target.value === "" ? null : e.target.value === "true"; changed(); };
    $("addSound").onclick = () => { remember(); s.sound = (s.sound || []).concat([{ sound: "minecraft:block.note_block.chime", volume: 0.4, pitch: 1.4, delayTicks: null, extra: {} }]); renderMain(); changed(); };
    if ($("soundDefault")) $("soundDefault").onclick = () => { remember(); s.sound = null; renderMain(); changed(); };
    $("sounds").addEventListener("input", (e) => {
      const row = e.target.closest(".sound-row"), k = Number(row.dataset.k), f = e.target.dataset.f, v = e.target.value.trim();
      remember("snd" + k + f);
      s.sound[k][f] = f === "sound" ? v : v === "" ? null : Number.isFinite(Number(v)) ? Number(v) : v;
      changed();
    });
    $("sounds").addEventListener("click", (e) => { if (!e.target.closest("[data-del]")) return; remember(); s.sound.splice(Number(e.target.closest(".sound-row").dataset.k), 1); renderMain(); changed(); });
    refreshPreviews();
    check();
  }

  /* ---------- Preview values ---------- */
  function renderSamples() {
    $("sampleFields").innerHTML = `<p class="hint">Used for %placeholders% in the previews. The server fills in the real values.</p>` + P.EDITABLE.map(([k, label]) =>
      `<label class="field"><span>${esc(label)} <code>%${k}%</code></span><input data-sample="${k}" value="${esc(samples[k] != null ? samples[k] : P.SAMPLES[k])}" autocomplete="off"></label>`).join("");
    $("sampleFields").addEventListener("input", (e) => { const k = e.target.dataset.sample; if (!k) return; samples[k] = e.target.value; refreshPreviews(); autosave(); });
  }

  /* ================= YAML view, import, export ================= */
  function renderYaml() {
    $("yamlOut").textContent = AM.dump(doc);
    $("problemList").innerHTML = issues.length ? `<ul class="problem-list">${issues.map((x, n) => `<li class="${x.level}"><span class="tag">${x.level === "error" ? "Problem" : "Note"}</span>
        <span><b>${x.scope === "file" ? "File settings" : esc((doc.announcements[x.scope] || {}).id || "(no name)")}</b> ${esc(x.message)}</span>
        <button type="button" class="btn sm ghost" data-go="${n}">Show</button></li>`).join("")}</ul>`
      : `<p class="ok-msg">Everything passes the plugin's checks.</p>`;
  }
  $("problemList").addEventListener("click", (e) => { const b = e.target.closest("[data-go]"); if (b) goTo(issues[Number(b.dataset.go)]); });
  function setView(v) {
    view = v;
    document.querySelectorAll(".view-tabs [role=tab]").forEach((b) => { const on = b.dataset.view === v; b.setAttribute("aria-selected", on); b.tabIndex = on ? 0 : -1; });
    $("viewEdit").hidden = v !== "edit";
    $("viewYaml").hidden = v !== "yaml";
    if (v === "yaml") renderYaml();
  }
  document.querySelectorAll(".view-tabs [role=tab]").forEach((b) => {
    b.addEventListener("click", () => setView(b.dataset.view));
    b.addEventListener("keydown", (e) => { if (e.key === "ArrowRight" || e.key === "ArrowLeft") { const o = b.dataset.view === "edit" ? "yaml" : "edit"; setView(o); document.querySelector(`[data-view="${o}"]`).focus(); } });
  });

  function showNotes(title, notes, kind) {
    const box = $("notes");
    box.hidden = false;
    box.className = "notes " + (kind || "");
    box.innerHTML = `<div><b>${esc(title)}</b>${notes.length ? `<ul>${notes.map((n) => `<li>${esc(n)}</li>`).join("")}</ul>` : ""}</div><button type="button" class="btn sm ghost" id="notesClose" aria-label="Dismiss">Dismiss</button>`;
    $("notesClose").onclick = () => { box.hidden = true; };
  }
  /** Replaces the document with the YAML text. Returns true on success; errors are shown and nothing changes. */
  function importText(text, source) {
    let result;
    try { result = AM.parse(text); } catch (e) { return e.message; }
    remember();
    doc = result.doc; sel = doc.announcements.length ? 0 : "file";
    everything(); autosave();
    const n = doc.announcements.length, errors = issues.filter((x) => x.level === "error").length;
    showNotes(`Imported ${n} announcement${n === 1 ? "" : "s"} from ${source}.` + (errors ? ` ${errors} problem${errors === 1 ? "" : "s"} to look at (marked in red).` : "") + " Comments from the file aren't kept; Undo brings back what you had.", result.notes, errors ? "warn" : "");
    S.toast(`Imported ${n} announcement${n === 1 ? "" : "s"}.`);
    return true;
  }
  async function importFiles(files) {
    const f = files && files[0];
    if (!f) return;
    const r = importText(await S.readText(f), f.name);
    if (r !== true) { showNotes(`Couldn't import ${f.name}.`, [r], "bad"); S.toast("Couldn't import " + f.name + ".", "bad"); }
  }
  $("importFile").onclick = async () => importFiles(await S.pickFiles(".yml,.yaml,text/yaml,text/plain"));
  window.addEventListener("dragover", (e) => { if ([...(e.dataTransfer.types || [])].includes("Files")) { e.preventDefault(); document.body.classList.add("dropping"); } });
  window.addEventListener("dragleave", (e) => { if (!e.relatedTarget) document.body.classList.remove("dropping"); });
  window.addEventListener("drop", (e) => { if (!e.dataTransfer.files.length) return; e.preventDefault(); document.body.classList.remove("dropping"); importFiles(e.dataTransfer.files); });

  const modal = $("pasteModal");
  const closePaste = () => { modal.hidden = true; $("pasteYaml").focus(); };
  $("pasteYaml").onclick = () => { modal.hidden = false; $("pasteError").hidden = true; $("pasteText").value = ""; $("pasteText").focus(); };
  $("pasteClose").onclick = closePaste;
  modal.addEventListener("click", (e) => { if (e.target === modal) closePaste(); });
  modal.addEventListener("keydown", (e) => { if (e.key === "Escape") closePaste(); });
  $("pasteGo").onclick = () => {
    const text = $("pasteText").value;
    if (!text.trim()) { $("pasteError").hidden = false; $("pasteError").textContent = "Paste the YAML first."; return; }
    const r = importText(text, "pasted text");
    if (r !== true) { $("pasteError").hidden = false; $("pasteError").textContent = r; return; }
    closePaste();
  };

  $("newFile").onclick = () => {
    remember();
    doc = AM.parse(AM.STARTER).doc; sel = 0;
    everything(); autosave();
    $("notes").hidden = true;
    S.toast("Started from the plugin's default announcements. Undo brings back what you had.");
  };
  function exportWarning() {
    const e = issues.filter((x) => x.level === "error").length;
    return e ? ` ${e} problem${e === 1 ? "" : "s"} still marked: the plugin skips or changes those parts.` : "";
  }
  $("download").onclick = async () => {
    check();
    const ok = await S.download("announcements.yml", new Blob([AM.dump(doc)], { type: "text/yaml" }));
    if (ok) S.toast("Downloaded announcements.yml. Put it in plugins/PHUWMC and run /announcements reload." + exportWarning(), exportWarning() ? "bad" : "");
  };
  // Studio Link: straight to the server (an admin applies it with /studio apply).
  $("download").before(S.link.button(() => {
    check();
    const w = exportWarning();
    if (w) S.toast("Sending anyway." + w, "bad");
    return { file: "announcements.yml", data: new Blob([AM.dump(doc)], { type: "text/yaml" }) };
  }));
  $("copyYaml").onclick = async () => {
    check();
    const text = AM.dump(doc);
    let ok = false;
    try { await navigator.clipboard.writeText(text); ok = true; } catch (e) {
      const t = document.createElement("textarea"); t.value = text; t.style.position = "fixed"; t.style.opacity = "0"; document.body.appendChild(t); t.select();
      try { ok = document.execCommand("copy"); } catch (e2) { ok = false; }
      t.remove();
    }
    S.toast(ok ? "Copied announcements.yml to the clipboard." + exportWarning() : "Couldn't copy. Open the YAML tab and copy the text from there.", ok && !exportWarning() ? "" : "bad");
  };

  /* ================= Start ================= */
  function everything() { check(); renderList(); renderMain(); if (view === "yaml") renderYaml(); updateUndo(); }
  P.bindTooltips(document.body, $("mmTip"));
  renderSamples();
  everything();
  // For tests and the console: the current file as text.
  window.AnnouncementEditor = { dump: () => AM.dump(doc), doc: () => doc, importText };
})();
