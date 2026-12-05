/* NPC Studio - edits the plugin's npcs.yml: the list of NPCs, every field with the plugin's checks, a preview card
   for each NPC, the equivalent /npc commands, import (file, paste or drop) and export (download or copy).
   The file format lives in model.js, the cards in preview.js. */
(async function () {
  "use strict";
  const S = window.STUDIO, NM = window.NpcModel, P = window.NpcPreview;
  const $ = (id) => document.getElementById(id), esc = S.esc;
  S.shell({ tool: "npc-studio" });

  /* ================= State, autosave, undo ================= */
  const KEY = "npc-studio:project";
  let doc, sel = 0, samples = {}, issues = [], view = "edit", exists = false;
  try {
    const saved = await S.store.get(KEY);
    if (saved && saved.doc && Array.isArray(saved.doc.npcs)) { doc = saved.doc; sel = saved.sel == null ? 0 : saved.sel; samples = saved.samples || {}; exists = !!saved.exists; }
  } catch (e) { /* start fresh */ }
  if (!doc) doc = NM.parse(NM.STARTER).doc;
  doc.extra = doc.extra || {};
  const validSel = () => { if (!(sel >= 0 && sel < doc.npcs.length)) sel = doc.npcs.length ? 0 : -1; };
  validSel();

  const autosave = S.autosaver(KEY, () => {
    S.store.set("npc-studio:summary", { name: "npcs.yml", detail: doc.npcs.length + " NPC" + (doc.npcs.length === 1 ? "" : "s"), time: Date.now() });
    return { doc, sel, samples, exists };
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
  /** After any change to doc: checks, list, preview, commands and autosave (inputs are left alone while typing). */
  function changed() { check(); renderList(); refreshPreview(); renderCommands(); if (view === "yaml") renderYaml(); if (view === "gallery") renderGallery(); autosave(); }

  /* ================= Checks ================= */
  function check() {
    issues = NM.validate(doc);
    const errors = issues.filter((x) => x.level === "error").length, warns = issues.length - errors;
    const pill = $("problems");
    pill.dataset.state = errors ? "bad" : warns ? "warn" : "good";
    pill.textContent = errors ? `${errors} problem${errors === 1 ? "" : "s"}${warns ? ` · ${warns} note${warns === 1 ? "" : "s"}` : ""}` : warns ? `No problems · ${warns} note${warns === 1 ? "" : "s"}` : "No problems";
    pill.disabled = !issues.length;
    document.querySelectorAll("#main [data-err]").forEach((el) => {
      const scope = Number(el.dataset.scope), field = el.dataset.err;
      const list = issues.filter((x) => x.scope === scope && x.field === field);
      el.hidden = !list.length;
      el.className = "field-error" + (list.length && list.every((x) => x.level === "warn") ? " warn" : "");
      el.innerHTML = list.map((x) => esc(x.message)).join("<br>");
      const input = el.dataset.for && document.getElementById(el.dataset.for);
      if (input) { input.setAttribute("aria-invalid", list.some((x) => x.level === "error")); if (list.length) input.setAttribute("aria-describedby", el.id); else input.removeAttribute("aria-describedby"); }
    });
  }
  $("problems").onclick = () => { const first = issues.find((x) => x.level === "error") || issues[0]; if (first) goTo(first); };
  function goTo(issue) {
    setView("edit");
    if (sel !== issue.scope) { sel = issue.scope; renderList(); renderMain(); }
    const el = document.querySelector(`#main [data-err="${CSS.escape(issue.field)}"]`);
    const target = el && el.dataset.for ? document.getElementById(el.dataset.for) : el;
    if (target) { target.scrollIntoView({ block: "center", behavior: "smooth" }); if (target.focus) target.focus({ preventScroll: true }); }
  }

  /* ================= Sidebar list ================= */
  function badge(scope) {
    const list = issues.filter((x) => x.scope === scope), e = list.filter((x) => x.level === "error").length;
    if (!list.length) return "";
    return `<span class="badge ${e ? "bad" : "warn"}" title="${e ? e + " problem" + (e === 1 ? "" : "s") : list.length + " note" + (list.length === 1 ? "" : "s")}">${e || list.length}</span>`;
  }
  function renderList() {
    $("listTitle").textContent = `NPCs (${doc.npcs.length})`;
    $("npcList").innerHTML = doc.npcs.length ? doc.npcs.map((n, i) => `<li>
        <button type="button" class="npc-item${sel === i ? " on" : ""}" data-sel="${i}" aria-current="${sel === i}">
          <span class="npc-text"><b>${esc(n.id || "(no id)")}</b><small>${esc(window.MCText.plain(n.name || "") || "no name")} · ${esc(P.POSE_LABELS[n.pose] || n.pose)}${n.skin ? " · " + esc(n.skin) : ""}</small></span>
          ${badge(i)}
        </button></li>`).join("") : `<li class="hint empty-list">No NPCs yet. Add one, or import a file.</li>`;
  }
  $("npcList").addEventListener("click", (e) => { const b = e.target.closest("[data-sel]"); if (b) select(Number(b.dataset.sel)); });
  function select(i) {
    sel = i; renderList(); renderMain(); autosave();
    if (window.matchMedia("(max-width: 860px)").matches) $("main").scrollIntoView({ block: "start", behavior: "smooth" });
  }
  function uniqueId(base) {
    base = String(base).toLowerCase().replace(/[^a-z0-9_-]/g, "-").slice(0, 32) || "npc";
    if (!doc.npcs.some((n) => n.id === base)) return base;
    for (let k = 2; ; k++) { const id = base.slice(0, 32 - String(k).length - 1) + "-" + k; if (!doc.npcs.some((n) => n.id === id)) return id; }
  }
  $("addNpc").onclick = () => {
    remember();
    const n = NM.blankNpc(uniqueId("npc"));
    const here = doc.npcs[sel];
    if (here && here.location) { n.location = JSON.parse(JSON.stringify(here.location)); n.location.extra = {}; if (typeof n.location.x === "number") n.location.x += 2; }
    doc.npcs.push(n);
    sel = doc.npcs.length - 1;
    setView("edit");
    everything(); autosave();
    const id = $("f-id"); if (id) { id.focus(); id.select(); }
  };

  /* ================= Main pane ================= */
  const field = (id, label, input, errKey, scope, hint, cls) =>
    `<label class="field${cls ? " " + cls : ""}" for="${id}"><span>${label}</span>${input}${hint ? `<span class="hint" id="${id}-hint">${hint}</span>` : ""}<span class="field-error" id="${id}-err" data-err="${errKey}" data-scope="${scope}" data-for="${id}" hidden></span></label>`;
  const numVal = (v) => (v === null || v === undefined ? "" : String(v));
  /** Text from a number box: a number, null when empty, or the text itself (the check marks it). */
  const toNum = (t) => { t = t.trim(); return t === "" ? null : Number.isFinite(Number(t)) ? Number(t) : t; };
  const sw = (id, on, label) => `<label class="switch"><input type="checkbox" id="${id}" ${on ? "checked" : ""}><span class="track" aria-hidden="true"></span><span>${label}</span></label>`;
  const COLORS = ["primary", "primary-light", "highlight", "accent", "success", "info", "error", "white", "gray", "dark_gray", "gold", "yellow", "green", "aqua", "red", "light_purple"];
  const PH = { hologram: ["online_players", "max_players", "server_name", "tps"], player: ["player_name", "player_displayname", "rank", "rank_name", "online_players", "level", "coins", "player_world"], command: ["player"] };
  const inserter = (kind) => `<div class="toolbar" data-toolbar="${kind}" aria-label="Insert into the last text box">
      <select data-insert="color" aria-label="Insert a colour"><option value="">Colour…</option>${COLORS.map((c) => `<option value="${c}">${c}</option>`).join("")}<option value="bold">bold</option><option value="brand">brand gradient</option></select>
      <select data-insert="ph" aria-label="Insert a placeholder"><option value="">Placeholder…</option>${PH[kind].map((p) => `<option value="${p}">%${p}%</option>`).join("")}</select>
    </div>`;

  function renderMain() {
    const main = $("main");
    const n = doc.npcs[sel];
    if (!n) { main.innerHTML = `<div class="empty-main"><p>No NPC is selected.</p><button type="button" class="btn primary" id="emptyAdd">+ Add NPC</button></div>`; $("emptyAdd").onclick = () => $("addNpc").click(); return; }
    const i = sel, L = n.location;
    const extra = Object.keys(n.extra || {}), locExtra = Object.keys(L.extra || {});
    main.innerHTML = `
      <div class="npc-layout">
        <div class="npc-form">
          <section class="panel" aria-labelledby="idTitle">
            <div class="panel-head wrap-head">
              <h2 id="idTitle" class="pane-title">NPC <code>${esc(n.id)}</code></h2>
              <div class="row-actions">
                <button type="button" class="btn sm" id="dupNpc">Duplicate</button>
                <button type="button" class="btn sm danger" id="delNpc">Remove</button>
              </div>
            </div>
            <div class="panel-body grid-fields">
              ${field("f-id", "Id", `<input id="f-id" value="${esc(n.id)}" maxlength="64" spellcheck="false" autocomplete="off" autocapitalize="off">`, "id", i, "a-z, 0-9, - and _ (up to 32). Used in /npc commands.")}
              ${field("f-skin", "Skin", `<input id="f-skin" value="${esc(n.skin)}" maxlength="40" spellcheck="false" autocomplete="off" autocapitalize="off" placeholder="default skin">`, "skin", i, "A player name, like Notch. Empty = the default skin.")}
              ${field("f-name", "Name", `<input id="f-name" value="${esc(n.name)}" spellcheck="false" autocomplete="off" placeholder="no name">`, "name", i, "MiniMessage, shown above its head.", "wide")}
              <div class="field switch-field">${sw("f-show", n.showName, "Show the name")}<span class="field-error" id="f-show-err" data-err="showName" data-scope="${i}" hidden></span></div>
              ${field("f-pose", "Pose", `<select id="f-pose">${NM.POSES.map((p) => `<option value="${p}" ${n.pose === p ? "selected" : ""}>${esc(P.POSE_LABELS[p])}</option>`).join("")}${NM.POSES.includes(n.pose) ? "" : `<option value="${esc(n.pose)}" selected>${esc(n.pose || "(empty)")} (not a pose)</option>`}</select>`, "pose", i)}
            </div>
          </section>

          <section class="panel" aria-labelledby="locTitle">
            <div class="panel-head wrap-head"><h3 id="locTitle">Location</h3><span class="hint">Where it stands and the way it faces. In game, <code>/npc movehere ${esc(n.id)}</code> sets this from where you stand.</span></div>
            <div class="panel-body loc-grid">
              ${field("f-world", "World", `<input id="f-world" value="${esc(L.world)}" spellcheck="false" autocomplete="off" autocapitalize="off" list="worldList"><datalist id="worldList"><option value="world"><option value="world_nether"><option value="world_the_end"></datalist>`, "loc-world", i, "", "wide")}
              ${["x", "y", "z", "yaw", "pitch"].map((k) => field("f-" + k, { x: "X", y: "Y", z: "Z", yaw: "Yaw", pitch: "Pitch" }[k], `<input id="f-${k}" data-loc="${k}" inputmode="decimal" value="${esc(numVal(L[k]))}" spellcheck="false" autocomplete="off">`, "loc-" + k, i, "")).join("")}
              <p class="hint extra-note">Yaw is the way it faces: 0 = south, 90 = west, 180 = north, -90 = east. Pitch tilts its head: -90 up, 0 level, 90 down.</p>
              ${locExtra.length ? `<p class="hint extra-note">Also kept: ${locExtra.map((k) => `<code>${esc(k)}</code>`).join(", ")}</p>` : ""}
            </div>
          </section>

          <section class="panel" aria-labelledby="lookTitle">
            <div class="panel-head"><h3 id="lookTitle">Looking and greeting</h3></div>
            <div class="panel-body grid-fields">
              <div class="field switch-field">${sw("f-look", n.lookAtPlayers, "Turn to look at the nearest player")}</div>
              ${field("f-range", "Range (blocks)", `<input id="f-range" inputmode="decimal" value="${esc(numVal(n.lookRange))}" autocomplete="off">`, "lookRange", i, "1 to 64. Also how near a player must come to be greeted.")}
              <div class="field switch-field">${sw("f-greet", n.greet, "Wave and greet players who walk up (once per visit)")}</div>
            </div>
            <div class="panel-body lines-block">
              <div class="lines-head"><h4>Greeting</h4>${inserter("player")}</div>
              <span class="field-error" id="greeting-err" data-err="greeting" data-scope="${i}" hidden></span>
              <div id="greetingList" data-lines="greeting"></div>
            </div>
          </section>

          <section class="panel" aria-labelledby="holoTitle">
            <div class="panel-head wrap-head"><h3 id="holoTitle">Hologram</h3><span class="hint">Lines floating above it, the same for everyone. Placeholders update every second.</span></div>
            <div class="panel-body lines-block">
              <div class="lines-head"><span></span>${inserter("hologram")}</div>
              <div id="hologramList" data-lines="hologram"></div>
              <div class="grid-fields">${field("f-height", "Height (blocks)", `<input id="f-height" inputmode="decimal" value="${esc(numVal(n.hologramHeight))}" autocomplete="off">`, "hologramHeight", i, "-2 to 5. How far above the name it floats.")}</div>
            </div>
          </section>

          <section class="panel" aria-labelledby="clickTitle">
            <div class="panel-head wrap-head"><h3 id="clickTitle">When a player right-clicks it</h3></div>
            <div class="panel-body lines-block">
              <div class="lines-head"><h4>Commands</h4><span class="hint"><code>%player%</code> = who clicked</span></div>
              <div id="cmdList"></div>
              <div class="lines-head"><h4>Messages</h4>${inserter("player")}</div>
              <div id="messagesList" data-lines="messages"></div>
              <div class="grid-fields">
                ${field("f-sound", "Click sound", `<input id="f-sound" value="${esc(n.clickSound)}" list="soundList" spellcheck="false" autocomplete="off" autocapitalize="off" placeholder="none"><datalist id="soundList">${NM.COMMON_SOUNDS.map((s) => `<option value="${s}">`).join("")}</datalist>`, "clickSound", i, "Played to the player who clicked. Empty = none.")}
                ${field("f-cooldown", "Cooldown (seconds)", `<input id="f-cooldown" inputmode="decimal" value="${esc(numVal(n.cooldown))}" autocomplete="off">`, "cooldown", i, "0 to 3600, between one player's clicks.")}
              </div>
            </div>
          </section>

          <section class="panel" aria-labelledby="eqTitle">
            <div class="panel-head wrap-head"><h3 id="eqTitle">Equipment</h3><span class="hint">Items are made in game: hold one and run <code>/npc equip ${esc(n.id)} &lt;slot&gt;</code>. Imported items are kept exactly as they are.</span></div>
            <div class="panel-body" id="equipList"></div>
          </section>
          ${extra.length ? `<p class="hint extra-note">Other settings for this NPC are kept as they are: ${extra.map((k) => `<code>${esc(k)}</code>`).join(", ")}</p>` : ""}
        </div>

        <aside class="npc-aside">
          <section class="panel preview-panel" aria-labelledby="pvTitle">
            <div class="panel-head"><h3 id="pvTitle">Preview</h3><span class="hint">How players meet it</span></div>
            <div class="panel-body" id="npcPreview">${P.card(n, samples)}</div>
          </section>
          <section class="panel cmds-panel" aria-labelledby="cmdTitle">
            <div class="panel-head wrap-head">
              <h3 id="cmdTitle">In-game commands</h3>
              <button type="button" class="btn sm" id="copyCmds">Copy all</button>
            </div>
            <div class="panel-body">
              <p class="hint">The same NPC made with <code>/npc</code>, if you'd rather type it in game.</p>
              <label class="check"><input type="checkbox" id="cmdExists" ${exists ? "checked" : ""}> It's already on the server (move it and replace its lists)</label>
              <ol class="cmd-lines" id="cmdLines"></ol>
            </div>
          </section>
        </aside>
      </div>`;

    const bind = (id, key, fn) => $(id).addEventListener("input", (e) => { remember(key + i); fn(e.target.value); changed(); });
    bind("f-id", "id", (v) => { n.id = v.trim(); main.querySelector("#idTitle code").textContent = n.id; });
    bind("f-skin", "skin", (v) => { n.skin = v.trim(); skinSoon(); });
    bind("f-name", "name", (v) => { n.name = v; });
    bind("f-world", "world", (v) => { L.world = v.trim(); });
    main.querySelectorAll("[data-loc]").forEach((inp) => inp.addEventListener("input", () => { remember("loc" + inp.dataset.loc + i); L[inp.dataset.loc] = toNum(inp.value); changed(); }));
    bind("f-range", "range", (v) => { n.lookRange = toNum(v); });
    bind("f-height", "height", (v) => { n.hologramHeight = toNum(v); });
    bind("f-cooldown", "cooldown", (v) => { n.cooldown = toNum(v); });
    bind("f-sound", "sound", (v) => { n.clickSound = v.trim(); });
    $("f-pose").onchange = (e) => { remember(); n.pose = e.target.value; changed(); };
    $("f-show").onchange = (e) => { remember(); n.showName = e.target.checked; changed(); };
    $("f-look").onchange = (e) => { remember(); n.lookAtPlayers = e.target.checked; changed(); };
    $("f-greet").onchange = (e) => { remember(); n.greet = e.target.checked; changed(); };
    $("dupNpc").onclick = () => {
      remember();
      const copy = JSON.parse(JSON.stringify(n));
      copy.id = uniqueId(n.id.slice(0, 27) + "-copy");
      if (typeof copy.location.x === "number") copy.location.x += 1;
      doc.npcs.splice(i + 1, 0, copy);
      sel = i + 1; everything(); autosave();
      S.toast(`Duplicated as “${copy.id}”, one block over.`);
    };
    $("delNpc").onclick = () => {
      remember();
      doc.npcs.splice(i, 1);
      sel = doc.npcs.length ? Math.min(i, doc.npcs.length - 1) : -1;
      everything(); autosave();
      S.toast(`Removed “${n.id}”. Undo brings it back.`);
    };
    $("cmdExists").onchange = (e) => { exists = e.target.checked; renderCommands(); autosave(); };
    $("copyCmds").onclick = () => copyText(NM.commandsFor(n, { exists }).filter((x) => x.kind === "cmd").map((x) => x.text).join("\n"), "Copied the commands.");
    $("cmdLines").addEventListener("click", (e) => { const b = e.target.closest("[data-copy]"); if (b) copyText(b.dataset.copy, "Copied."); });

    ["greeting", "hologram", "messages"].forEach((f) => renderLines(n, i, f));
    renderCmds(n, i);
    renderEquip(n, i);
    // Insert colours and placeholders into the text box last used in that section.
    main.querySelectorAll("[data-toolbar]").forEach((tb) => tb.addEventListener("change", (e) => {
      const sec = tb.closest(".lines-block"), what = e.target.dataset.insert, v = e.target.value;
      e.target.value = "";
      if (!v) return;
      const boxes = sec.querySelectorAll("input[data-line], input[data-cmd]");
      const box = (lastText && sec.contains(lastText) ? lastText : null) || boxes[boxes.length - 1];
      if (!box) { S.toast("Add a line first."); return; }
      const open = what === "ph" ? `%${v}%` : v === "brand" ? "<brand>" : `<${v}>`, close = what === "ph" ? "" : v === "brand" ? "</brand>" : `</${v}>`;
      const s = box.selectionStart != null ? box.selectionStart : box.value.length, en = box.selectionEnd != null ? box.selectionEnd : s;
      box.value = box.value.slice(0, s) + open + box.value.slice(s, en) + close + box.value.slice(en);
      box.focus(); box.setSelectionRange(s + open.length, en + open.length);
      box.dispatchEvent(new Event("input", { bubbles: true }));
    }));
    P.setSkin(main.querySelector("#npcPreview .figure"), n.skin);
    renderCommands();
    check();
  }
  let lastText = null;
  document.addEventListener("focusin", (e) => { if (e.target.matches && e.target.matches("#main input[data-line], #main input[data-cmd]")) lastText = e.target; });

  /* ---------- Lists of lines (hologram, messages, greeting) ---------- */
  const LINE_FIELD = { hologram: ["holo", "line", "Hologram line"], messages: ["msg", "message", "Message"], greeting: ["greeting", "greeting line", "Greeting line"] };
  function renderLines(n, i, f) {
    // A line break inside a line shows as <newline> (the same thing in MiniMessage), so a one-line box can hold it.
    const host = $(f + "List"), arr = n[f], [ek, word, label] = LINE_FIELD[f], len = arr.length;
    host.innerHTML = arr.map((t, k) => `
      <div class="line-row" data-k="${k}">
        <input id="${f}-${k}" data-line value="${esc(String(t).replace(/\r?\n/g, "<newline>"))}" spellcheck="false" autocomplete="off" aria-label="${label} ${k + 1}">
        <div class="row-actions">
          <button type="button" class="btn sm icon-btn ghost" data-act="up" aria-label="Move ${word} ${k + 1} up" title="Move up" ${k === 0 ? "disabled" : ""}>↑</button>
          <button type="button" class="btn sm icon-btn ghost" data-act="down" aria-label="Move ${word} ${k + 1} down" title="Move down" ${k === len - 1 ? "disabled" : ""}>↓</button>
          <button type="button" class="btn sm icon-btn ghost danger" data-act="del" aria-label="Remove ${word} ${k + 1}" title="Remove">✕</button>
        </div>
        <span class="field-error" id="${f}-${k}-err" data-err="${ek}:${k}" data-scope="${i}" data-for="${f}-${k}" hidden></span>
      </div>`).join("") + `<button type="button" class="btn sm add-line" data-act="add">+ Add ${word}</button>`;
    if (!host._bound) {
      host._bound = true;
      host.addEventListener("input", (e) => {
        const row = e.target.closest(".line-row"); if (!row || !e.target.matches("[data-line]")) return;
        const cur = doc.npcs[sel], k = Number(row.dataset.k);
        remember(f + k + ":" + sel);
        cur[f][k] = e.target.value;
        changed();
      });
      host.addEventListener("click", (e) => {
        const b = e.target.closest("[data-act]"); if (!b) return;
        const cur = doc.npcs[sel], a = cur[f], row = b.closest(".line-row"), k = row ? Number(row.dataset.k) : -1;
        remember();
        const act = b.dataset.act;
        if (act === "add") a.push("");
        if (act === "up" && k > 0) [a[k - 1], a[k]] = [a[k], a[k - 1]];
        if (act === "down" && k < a.length - 1) [a[k + 1], a[k]] = [a[k], a[k + 1]];
        if (act === "del") a.splice(k, 1);
        renderLines(cur, sel, f); changed();
        if (act === "add") { const all = host.querySelectorAll("[data-line]"); all[all.length - 1].focus(); }
      });
    }
  }

  /* ---------- Click commands ---------- */
  function renderCmds(n, i) {
    const host = $("cmdList");
    host.innerHTML = n.commands.map((c, k) => `
      <div class="cmd-row" data-k="${k}">
        <select data-as aria-label="Command ${k + 1} runs as">
          <option value="player" ${c.as === "player" ? "selected" : ""}>Player</option>
          <option value="console" ${c.as === "console" ? "selected" : ""}>Console</option>
          ${c.as === "player" || c.as === "console" ? "" : `<option value="${esc(c.as)}" selected>${esc(c.as || "(empty)")} (not valid)</option>`}
        </select>
        <input id="cmd-${k}" data-cmd value="${esc(c.command)}" spellcheck="false" autocomplete="off" autocapitalize="off" placeholder="say Hello %player%" aria-label="Command ${k + 1}">
        <div class="row-actions">
          <button type="button" class="btn sm icon-btn ghost" data-act="up" aria-label="Move command ${k + 1} up" title="Move up" ${k === 0 ? "disabled" : ""}>↑</button>
          <button type="button" class="btn sm icon-btn ghost" data-act="down" aria-label="Move command ${k + 1} down" title="Move down" ${k === n.commands.length - 1 ? "disabled" : ""}>↓</button>
          <button type="button" class="btn sm icon-btn ghost danger" data-act="del" aria-label="Remove command ${k + 1}" title="Remove">✕</button>
        </div>
        <span class="field-error" id="cmd-${k}-err" data-err="cmd:${k}" data-scope="${i}" data-for="cmd-${k}" hidden></span>
      </div>`).join("") + `<button type="button" class="btn sm add-line" data-act="add">+ Add command</button>`;
    if (host._bound) return;
    host._bound = true;
    host.addEventListener("input", (e) => {
      const row = e.target.closest(".cmd-row"); if (!row || !e.target.matches("[data-cmd]")) return;
      const k = Number(row.dataset.k); remember("cmd" + k + ":" + sel);
      doc.npcs[sel].commands[k].command = e.target.value; changed();
    });
    host.addEventListener("change", (e) => {
      const row = e.target.closest(".cmd-row"); if (!row || !e.target.matches("[data-as]")) return;
      remember(); doc.npcs[sel].commands[Number(row.dataset.k)].as = e.target.value; changed();
    });
    host.addEventListener("click", (e) => {
      const b = e.target.closest("[data-act]"); if (!b) return;
      const a = doc.npcs[sel].commands, row = b.closest(".cmd-row"), k = row ? Number(row.dataset.k) : -1, act = b.dataset.act;
      remember();
      if (act === "add") a.push({ as: "player", command: "" });
      if (act === "up" && k > 0) [a[k - 1], a[k]] = [a[k], a[k - 1]];
      if (act === "down" && k < a.length - 1) [a[k + 1], a[k]] = [a[k], a[k + 1]];
      if (act === "del") a.splice(k, 1);
      renderCmds(doc.npcs[sel], sel); changed();
      if (act === "add") { const all = host.querySelectorAll("[data-cmd]"); all[all.length - 1].focus(); }
    });
  }

  /* ---------- Equipment (kept, never made here) ---------- */
  function renderEquip(n, i) {
    const host = $("equipList"), slots = Object.keys(n.equipment || {});
    host.innerHTML = slots.length ? `<ul class="equip-list">${slots.map((slot) => {
      const item = n.equipment[slot], name = NM.itemName(item), count = NM.itemCount(item);
      return `<li class="equip-row"><span class="slot">${esc(slot.replace("_", " "))}</span><span class="item"><b>${esc(name || "unknown item")}</b>${count !== 1 ? ` <span class="hint">×${count}</span>` : ""}</span>
        <button type="button" class="btn sm ghost danger" data-slot="${esc(slot)}" aria-label="Remove the ${esc(slot)} item">Remove</button>
        <span class="field-error" id="equip-${esc(slot)}-err" data-err="equip:${esc(slot)}" data-scope="${i}" hidden></span></li>`;
    }).join("")}</ul>` : `<p class="hint">Nothing equipped.</p>`;
    host.onclick = (e) => {
      const b = e.target.closest("[data-slot]"); if (!b) return;
      remember(); delete doc.npcs[sel].equipment[b.dataset.slot]; renderEquip(doc.npcs[sel], sel); changed();
    };
  }

  /* ---------- Preview and commands ---------- */
  let skinTimer = null;
  /** The skin picture follows typing after a pause, so each letter doesn't ask the internet for a picture. */
  function skinSoon() {
    clearTimeout(skinTimer);
    skinTimer = setTimeout(() => { const n = doc.npcs[sel], fig = document.querySelector("#npcPreview .figure"); if (n && fig) P.setSkin(fig, n.skin); }, 600);
  }
  function refreshPreview() {
    const el = $("npcPreview"), n = doc.npcs[sel];
    if (el && n) P.update(el, n, samples);
  }
  function renderCommands() {
    const host = $("cmdLines"), n = doc.npcs[sel];
    if (!host || !n) return;
    host.innerHTML = NM.commandsFor(n, { exists }).map((x) => x.kind === "note"
      ? `<li class="cmd-note">${esc(x.text)}</li>`
      : `<li class="cmd-line${x.long ? " long" : ""}"><code>${esc(x.text)}</code><button type="button" class="btn sm icon-btn ghost" data-copy="${esc(x.text)}" title="Copy" aria-label="Copy ${esc(x.text.slice(0, 40))}"><svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="9" y="9" width="11" height="11" rx="2"/><path d="M5 15V5a1 1 0 0 1 1-1h10"/></svg></button>${x.long ? `<span class="long-tag">too long for chat</span>` : ""}</li>`).join("");
  }
  async function copyText(text, msg) {
    let ok = false;
    try { await navigator.clipboard.writeText(text); ok = true; } catch (e) {
      const t = document.createElement("textarea"); t.value = text; t.style.position = "fixed"; t.style.opacity = "0"; document.body.appendChild(t); t.select();
      try { ok = document.execCommand("copy"); } catch (e2) { ok = false; }
      t.remove();
    }
    S.toast(ok ? msg : "Couldn't copy. Select the text and copy it yourself.", ok ? "" : "bad");
    return ok;
  }

  /* ---------- Gallery ---------- */
  function renderGallery() {
    const host = $("gallery");
    if (!doc.npcs.length) { host.innerHTML = `<p class="hint">No NPCs yet.</p>`; return; }
    // Keep each card's figure (and its skin picture) when only the text changed.
    const cards = host.querySelectorAll(".gallery-card");
    if (cards.length === doc.npcs.length) {
      doc.npcs.forEach((n, i) => {
        const c = cards[i];
        c.querySelector(".g-id").textContent = n.id || "(no id)";
        c.querySelector(".g-badge").innerHTML = badge(i);
        P.update(c, n, samples);
        P.setSkin(c.querySelector(".figure"), n.skin);
      });
      return;
    }
    host.innerHTML = doc.npcs.map((n, i) => `<button type="button" class="gallery-card panel" data-sel="${i}" aria-label="Edit ${esc(n.id)}">
        <span class="g-top"><b class="g-id">${esc(n.id || "(no id)")}</b><span class="g-badge">${badge(i)}</span></span>
        ${P.card(n, samples, { compact: true })}
      </button>`).join("");
    host.querySelectorAll(".gallery-card").forEach((c, i) => P.setSkin(c.querySelector(".figure"), doc.npcs[i].skin));
  }
  $("gallery").addEventListener("click", (e) => { const b = e.target.closest("[data-sel]"); if (!b) return; sel = Number(b.dataset.sel); setView("edit"); renderList(); renderMain(); autosave(); });

  /* ---------- Preview values ---------- */
  function renderSamples() {
    $("sampleFields").innerHTML = `<p class="hint">Used for %placeholders% in the previews. The server fills in the real values.</p>` + P.EDITABLE.map(([k, label]) =>
      `<label class="field"><span>${esc(label)} <code>%${k}%</code></span><input data-sample="${k}" value="${esc(samples[k] != null ? samples[k] : P.SAMPLES[k])}" autocomplete="off"></label>`).join("");
    $("sampleFields").addEventListener("input", (e) => { const k = e.target.dataset.sample; if (!k) return; samples[k] = e.target.value; refreshPreview(); if (view === "gallery") renderGallery(); autosave(); });
  }

  /* ================= YAML view, import, export ================= */
  function renderYaml() {
    $("yamlOut").textContent = NM.dump(doc);
    $("problemList").innerHTML = issues.length ? `<ul class="problem-list">${issues.map((x, k) => `<li class="${x.level}"><span class="tag">${x.level === "error" ? "Problem" : "Note"}</span>
        <span><b>${esc((doc.npcs[x.scope] || {}).id || "(no id)")}</b> ${esc(x.message)}</span>
        <button type="button" class="btn sm ghost" data-go="${k}">Show</button></li>`).join("")}</ul>`
      : `<p class="ok-msg">Everything passes the plugin's checks.</p>`;
  }
  $("problemList").addEventListener("click", (e) => { const b = e.target.closest("[data-go]"); if (b) goTo(issues[Number(b.dataset.go)]); });
  const VIEWS = ["edit", "gallery", "yaml"];
  function setView(v) {
    view = v;
    document.querySelectorAll(".view-tabs [role=tab]").forEach((b) => { const on = b.dataset.view === v; b.setAttribute("aria-selected", on); b.tabIndex = on ? 0 : -1; });
    $("viewEdit").hidden = v !== "edit";
    $("viewGallery").hidden = v !== "gallery";
    $("viewYaml").hidden = v !== "yaml";
    if (v === "yaml") renderYaml();
    if (v === "gallery") renderGallery();
  }
  document.querySelectorAll(".view-tabs [role=tab]").forEach((b) => {
    b.addEventListener("click", () => setView(b.dataset.view));
    b.addEventListener("keydown", (e) => {
      if (e.key !== "ArrowRight" && e.key !== "ArrowLeft") return;
      const o = VIEWS[(VIEWS.indexOf(b.dataset.view) + (e.key === "ArrowRight" ? 1 : VIEWS.length - 1)) % VIEWS.length];
      setView(o); document.querySelector(`[data-view="${o}"]`).focus();
    });
  });

  function showNotes(title, notes, kind) {
    const box = $("notes");
    box.hidden = false;
    box.className = "notes " + (kind || "");
    box.innerHTML = `<div><b>${esc(title)}</b>${notes.length ? `<ul>${notes.map((x) => `<li>${esc(x)}</li>`).join("")}</ul>` : ""}</div><button type="button" class="btn sm ghost" id="notesClose" aria-label="Dismiss">Dismiss</button>`;
    $("notesClose").onclick = () => { box.hidden = true; };
  }
  /** Replaces the document with the YAML text. Returns true, or the error message (nothing changes then). */
  function importText(text, source) {
    let result;
    try { result = NM.parse(text); } catch (e) { return e.message; }
    remember();
    doc = result.doc; sel = doc.npcs.length ? 0 : -1;
    everything(); autosave();
    const n = doc.npcs.length, errors = issues.filter((x) => x.level === "error").length;
    showNotes(`Imported ${n} NPC${n === 1 ? "" : "s"} from ${source}.` + (errors ? ` ${errors} problem${errors === 1 ? "" : "s"} to look at (marked in red).` : "") + " Comments from the file aren't kept; Undo brings back what you had.", result.notes, errors || result.notes.length ? "warn" : "");
    S.toast(`Imported ${n} NPC${n === 1 ? "" : "s"}.`);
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
    doc = NM.parse(NM.STARTER).doc; sel = 0;
    everything(); autosave();
    $("notes").hidden = true;
    S.toast("Started from two example NPCs. Undo brings back what you had.");
  };
  function exportWarning() {
    const e = issues.filter((x) => x.level === "error").length;
    return e ? ` ${e} problem${e === 1 ? "" : "s"} still marked: the plugin skips or changes those parts.` : "";
  }
  $("download").onclick = async () => {
    check();
    const ok = await S.download("npcs.yml", new Blob([NM.dump(doc)], { type: "text/yaml" }));
    if (ok) S.toast("Downloaded npcs.yml. Put it in plugins/PHUWMC and run /npc reload." + exportWarning(), exportWarning() ? "bad" : "");
  };
  $("copyYaml").onclick = async () => {
    check();
    await copyText(NM.dump(doc), "Copied npcs.yml to the clipboard." + exportWarning());
  };

  /* ================= Start ================= */
  function everything() { check(); renderList(); renderMain(); if (view === "yaml") renderYaml(); if (view === "gallery") renderGallery(); updateUndo(); }
  renderSamples();
  everything();
  // For tests and the console: the current file as text.
  window.NpcStudio = { dump: () => NM.dump(doc), doc: () => doc, importText, flush: () => autosave.flush() };
})();
