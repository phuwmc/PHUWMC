/* HUD Studio - edits the plugin's hud.yml: sidebar presets (in order), boss bars and the action bar, with a
   player-screen preview, the plugin's checks, import (file, paste or drop) and export (download or copy).
   The file format lives in model.js; the preview drawing in preview.js. */
(async function () {
  "use strict";
  const S = window.STUDIO, HM = window.HudModel, P = window.HudPreview;
  const $ = (id) => document.getElementById(id), esc = S.esc;
  S.shell({ tool: "hud-studio" });

  /* ================= State, autosave, undo ================= */
  const KEY = "hud-studio:project";
  // sel: "file", "action", "sb:<i>" or "bar:<i>" (the same strings the checks use as scope).
  let doc, sel = "sb:0", issues = [], view = "edit";
  let pv = { samples: {}, world: "world", perms: {}, scale: 4, playing: true, mode: "match", showOff: false };
  try {
    const saved = await S.store.get(KEY);
    if (saved && saved.doc && Array.isArray(saved.doc.sidebars) && Array.isArray(saved.doc.bars)) {
      doc = saved.doc; sel = saved.sel || "sb:0";
      if (saved.pv) pv = Object.assign(pv, saved.pv);
    }
  } catch (e) { /* start fresh */ }
  if (!doc) doc = HM.bundledDoc();
  doc.extra = doc.extra || {}; doc.actionBar = doc.actionBar || HM.blankAction();
  const parseSel = (s) => { const m = /^(sb|bar):(\d+)$/.exec(s || ""); return m ? { kind: m[1], index: Number(m[2]) } : { kind: s }; };
  const listOf = (kind) => (kind === "sb" ? doc.sidebars : doc.bars);
  const validSel = () => {
    const p = parseSel(sel);
    if (p.kind === "file" || p.kind === "action") return;
    if ((p.kind === "sb" || p.kind === "bar") && p.index >= 0 && p.index < listOf(p.kind).length) return;
    sel = doc.sidebars.length ? "sb:0" : "file";
  };
  validSel();

  const autosave = S.autosaver(KEY, () => {
    const n = doc.sidebars.length, b = doc.bars.length;
    S.store.set("hud-studio:summary", { name: "hud.yml", detail: `${n} sidebar${n === 1 ? "" : "s"} · ${b} boss bar${b === 1 ? "" : "s"}`, time: Date.now() });
    return { doc, sel, pv };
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
  /** After any change to doc: checks, list, preview and autosave (inputs are left alone while typing). */
  function changed() { check(); renderList(); renderPreviewAs(false); drawScreen(); if (view === "yaml") renderYaml(); autosave(); }

  /* ================= Checks ================= */
  function check() {
    issues = HM.validate(doc);
    const errors = issues.filter((x) => x.level === "error").length, warns = issues.length - errors;
    const pill = $("problems");
    pill.dataset.state = errors ? "bad" : warns ? "warn" : "good";
    pill.textContent = errors ? `${errors} problem${errors === 1 ? "" : "s"}${warns ? ` · ${warns} note${warns === 1 ? "" : "s"}` : ""}` : warns ? `No problems · ${warns} note${warns === 1 ? "" : "s"}` : "No problems";
    pill.disabled = !issues.length;
    document.querySelectorAll("#main [data-err]").forEach((el) => {
      const scope = el.dataset.scope, field = el.dataset.err;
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
    if (sel !== issue.scope) { sel = issue.scope; renderList(); renderMain(); drawScreen(); }
    const el = document.querySelector(`#main [data-err="${issue.field}"][data-scope="${issue.scope}"]`);
    const target = el && el.dataset.for ? document.getElementById(el.dataset.for) : el;
    if (target) { target.scrollIntoView({ block: "center", behavior: "smooth" }); if (target.focus) target.focus({ preventScroll: true }); }
  }

  /* ================= Sidebar list ================= */
  function badge(scope) {
    const list = issues.filter((x) => x.scope === scope), e = list.filter((x) => x.level === "error").length;
    if (!list.length) return "";
    return `<span class="badge ${e ? "bad" : "warn"}" title="${e ? e + " problem" + (e === 1 ? "" : "s") : list.length + " note" + (list.length === 1 ? "" : "s")}">${e || list.length}</span>`;
  }
  const where = (x) => [x.worlds && x.worlds.length ? x.worlds.join(", ") : "every world", x.permission ? x.permission : "everyone"].join(" · ");
  let lastScene = null;
  function renderList() {
    const s = parseSel(sel);
    $("sbTitle").textContent = `Sidebars (${doc.sidebars.length})`;
    $("barTitle").textContent = `Boss bars (${doc.bars.length})`;
    $("fileSummary").textContent = `redraw every ${doc.updateTicks == null || doc.updateTicks === "" ? HM.TICKS.def : doc.updateTicks} ticks`;
    const shown = lastScene && lastScene.firstMatch;
    $("sbList").innerHTML = doc.sidebars.length ? doc.sidebars.map((x, i) => `<li>
        <button type="button" class="item${s.kind === "sb" && s.index === i ? " on" : ""}${x.enabled === false ? " off" : ""}" data-sel="sb:${i}" aria-current="${s.kind === "sb" && s.index === i}">
          <span class="order" title="Checked ${i + 1}${["st", "nd", "rd"][i] || "th"}">${i + 1}</span>
          <span class="item-text"><b>${esc(x.id || "(no name)")}</b><small>${esc(where(x))} · ${(x.lines || []).length} line${(x.lines || []).length === 1 ? "" : "s"}${x.enabled === false ? " · off" : ""}</small></span>
          ${shown === i ? `<span class="eye" title="The preview player gets this one">shown</span>` : ""}
          ${badge("sb:" + i)}
        </button></li>`).join("") : `<li class="hint empty-list">No sidebar presets. Nobody gets a sidebar.</li>`;
    $("barList").innerHTML = doc.bars.length ? doc.bars.map((x, i) => `<li>
        <button type="button" class="item${s.kind === "bar" && s.index === i ? " on" : ""}${x.enabled === false ? " off" : ""}" data-sel="bar:${i}" aria-current="${s.kind === "bar" && s.index === i}">
          <span class="swatch" style="--c:${P.BAR_COLORS[String(x.color).toLowerCase()] ? P.BAR_COLORS[String(x.color).toLowerCase()][0] : "#888"}" aria-hidden="true"></span>
          <span class="item-text"><b>${esc(x.id || "(no name)")}</b><small>${esc(String(x.color))} · ${esc(String(x.style))}${x.enabled === false ? " · off" : ""}</small></span>
          ${badge("bar:" + i)}
        </button></li>`).join("") : `<li class="hint empty-list">No boss bars.</li>`;
    $("fileItem").classList.toggle("on", sel === "file"); $("fileItem").setAttribute("aria-current", sel === "file");
    $("actionItem").classList.toggle("on", sel === "action"); $("actionItem").setAttribute("aria-current", sel === "action");
    $("actionItem").classList.toggle("off", !doc.actionBar.enabled);
    $("actionSummary").textContent = doc.actionBar.enabled ? "On · " + where(doc.actionBar) : "Off";
    document.querySelector('[data-badge="file"]').innerHTML = badge("file");
    document.querySelector('[data-badge="action"]').innerHTML = badge("action");
  }
  document.querySelector(".hs-side").addEventListener("click", (e) => { const b = e.target.closest("[data-sel]"); if (b) select(b.dataset.sel); });
  function select(s) {
    sel = s; renderList(); renderMain(); drawScreen(); autosave();
    if (window.matchMedia("(max-width: 860px)").matches) $("main").scrollIntoView({ block: "start", behavior: "smooth" });
  }
  function uniqueId(list, base) {
    base = String(base).replace(/[^A-Za-z0-9_-]/g, "-").slice(0, 32) || "item";
    if (!list.some((a) => a.id === base)) return base;
    for (let n = 2; ; n++) { const id = base.slice(0, 32 - String(n).length - 1) + "-" + n; if (!list.some((a) => a.id === id)) return id; }
  }
  $("addSidebar").onclick = () => {
    remember();
    doc.sidebars.push(HM.blankSidebar(uniqueId(doc.sidebars, "sidebar")));
    sel = "sb:" + (doc.sidebars.length - 1);
    everything(); autosave();
    const id = $("f-id"); if (id) { id.focus(); id.select(); }
  };
  $("addBar").onclick = () => {
    remember();
    const b = HM.blankBar(uniqueId(doc.bars, "bar"));
    b.text = "<white>Level progress <gray>(%xp_progress%%)"; b.progress = "%xp_progress%"; b.color = HM.COLORS[(doc.bars.length + 2) % HM.COLORS.length];
    doc.bars.push(b);
    sel = "bar:" + (doc.bars.length - 1);
    everything(); autosave();
    const id = $("f-id"); if (id) { id.focus(); id.select(); }
  };

  /* ================= Main pane ================= */
  const field = (id, label, input, errKey, scope, hint) =>
    `<label class="field" for="${id}"><span>${label}</span>${input}${hint ? `<span class="hint" id="${id}-hint">${hint}</span>` : ""}<span class="field-error" id="${id}-err" data-err="${errKey}" data-scope="${scope}" data-for="${id}" hidden></span></label>`;
  const errSpan = (id, errKey, scope, forId) => `<span class="field-error" id="${id}" data-err="${errKey}" data-scope="${scope}"${forId ? ` data-for="${forId}"` : ""} hidden></span>`;
  const secs = (t) => { const s = t / 20; return (Math.round(s * 100) / 100) + " s"; };
  const ticksHint = (v, what) => (typeof v === "number" && Number.isFinite(v) ? `${v} ticks = ${secs(v)} ${what}` : `20 ticks = 1 s ${what}`);
  /** "40" -> 40; anything else stays as typed, so the checks can explain it. Empty -> null (not written). */
  const numOrText = (v) => { const t = v.trim(); if (!t) return null; return /^-?\d+(\.\d+)?$/.test(t) ? Number(t) : t; };
  const placeFields = (x, scope) =>
    field("f-worlds", "Worlds", `<input id="f-worlds" value="${esc((x.worlds || []).join(", "))}" spellcheck="false" autocomplete="off" placeholder="every world">`, "worlds", scope, "Comma-separated world names. Empty = every world.") +
    field("f-permission", "Permission", `<input id="f-permission" value="${esc(x.permission || "")}" spellcheck="false" autocomplete="off" placeholder="everyone">`, "permission", scope, "Only players with this permission. Empty = everyone.");
  const bindPlace = (x, scope) => {
    bind("f-worlds", "worlds" + scope, (v) => { x.worlds = v.split(",").map((w) => w.trim()).filter(Boolean); });
    bind("f-permission", "perm" + scope, (v) => { x.permission = v.trim(); });
  };
  const bind = (id, key, fn) => $(id).addEventListener("input", (e) => { remember(key); fn(e.target.value, e.target); changed(); });
  const switchHtml = (on) => `<label class="switch"><input type="checkbox" id="f-enabled" ${on ? "checked" : ""}><span class="track" aria-hidden="true"></span><span id="enabledText">${on ? "On" : "Off"}</span></label>`;
  const bindSwitch = (x) => { $("f-enabled").onchange = (e) => { remember(); x.enabled = e.target.checked; $("enabledText").textContent = x.enabled ? "On" : "Off"; changed(); }; };
  const extraNote = (x) => (Object.keys(x.extra || {}).length ? `<p class="hint extra-note">Kept as they are: ${Object.keys(x.extra).map((k) => `<code>${esc(k)}</code>`).join(", ")}</p>` : "");

  /** Insert buttons for MiniMessage text; they insert into the last text box focused in the main pane. */
  const COLORS = ["primary", "primary-light", "highlight", "accent", "success", "info", "error", "white", "gray", "dark_gray", "gold", "yellow", "green", "aqua", "red", "light_purple"];
  const PLACEHOLDERS = ["player_name", "rank", "level", "level_tag", "coins", "playtime", "online_players", "max_players", "team", "xp_progress", "xp_next", "level_bar", "server_name", "player_world"];
  const TOOLS = [["Bold", "<bold>", "</bold>"], ["Brand", "<brand>", "</brand>"], ["Gradient", "<gradient:#ED1C43:#FF5A75>", "</gradient>"]];
  const toolbar = (label) => `<div class="toolbar" role="toolbar" aria-label="${esc(label)}">
      ${TOOLS.map((t, x) => `<button type="button" class="btn sm" data-tool="${x}">${t[0]}</button>`).join("")}
      <select data-insert="color" aria-label="Insert a colour"><option value="">Colour…</option>${COLORS.map((c) => `<option value="${c}">${c}</option>`).join("")}</select>
      <select data-insert="ph" aria-label="Insert a placeholder"><option value="">Placeholder…</option>${PLACEHOLDERS.map((p) => `<option value="${p}">%${p}%</option>`).join("")}</select>
    </div>`;
  let lastText = null;
  $("main").addEventListener("focusin", (e) => { if (e.target.matches("input[data-mm]")) lastText = e.target; });
  function bindToolbars(root) {
    root.querySelectorAll(".toolbar").forEach((bar) => {
      const scopeBox = bar.closest("[data-mm-scope]") || root;
      const target = () => (lastText && scopeBox.contains(lastText) ? lastText : scopeBox.querySelector("input[data-mm]"));
      const insert = (open, close) => {
        const ta = target(); if (!ta) return;
        const s = ta.selectionStart == null ? ta.value.length : ta.selectionStart, e = ta.selectionEnd == null ? s : ta.selectionEnd, v = ta.value;
        ta.value = v.slice(0, s) + open + v.slice(s, e) + (close || "") + v.slice(e);
        ta.focus(); ta.setSelectionRange(s + open.length, e + open.length);
        ta.dispatchEvent(new Event("input", { bubbles: true }));
      };
      bar.querySelectorAll("[data-tool]").forEach((b) => { b.onmousedown = (e) => e.preventDefault(); b.onclick = () => { const t = TOOLS[Number(b.dataset.tool)]; insert(t[1], t[2]); }; });
      bar.querySelector('[data-insert="color"]').onchange = (e) => { if (e.target.value) insert(`<${e.target.value}>`, ""); e.target.value = ""; };
      bar.querySelector('[data-insert="ph"]').onchange = (e) => { if (e.target.value) insert(`%${e.target.value}%`, ""); e.target.value = ""; };
    });
  }

  function renderMain() {
    const main = $("main"), p = parseSel(sel);
    lastText = null;
    if (p.kind === "file") return renderFile(main);
    if (p.kind === "action") return renderAction(main);
    if (p.kind === "sb") return renderSidebar(main, p.index);
    if (p.kind === "bar") return renderBar(main, p.index);
  }

  /** Header buttons shared by presets and bars: move, duplicate, remove. */
  function itemHead(kind, i, n, what) {
    return `<div class="row-actions">
        <button type="button" class="btn sm" data-item="up" ${i === 0 ? "disabled" : ""} aria-label="Move ${what} up">↑ Up</button>
        <button type="button" class="btn sm" data-item="down" ${i === n - 1 ? "disabled" : ""} aria-label="Move ${what} down">↓ Down</button>
        <button type="button" class="btn sm" data-item="dup">Duplicate</button>
        <button type="button" class="btn sm danger" data-item="del">Remove</button>
      </div>`;
  }
  function bindItemHead(kind, i) {
    const list = listOf(kind), x = list[i];
    $("main").querySelector(".item-head").addEventListener("click", (e) => {
      const b = e.target.closest("[data-item]"); if (!b) return;
      const act = b.dataset.item;
      remember();
      if (act === "up" && i > 0) { [list[i - 1], list[i]] = [list[i], list[i - 1]]; sel = kind + ":" + (i - 1); }
      else if (act === "down" && i < list.length - 1) { [list[i + 1], list[i]] = [list[i], list[i + 1]]; sel = kind + ":" + (i + 1); }
      else if (act === "dup") {
        const copy = JSON.parse(JSON.stringify(x));
        copy.id = uniqueId(list, String(x.id).slice(0, 27) + "-copy");
        list.splice(i + 1, 0, copy); sel = kind + ":" + (i + 1);
        S.toast(`Duplicated as “${copy.id}”.`);
      } else if (act === "del") {
        list.splice(i, 1);
        sel = list.length ? kind + ":" + Math.min(i, list.length - 1) : "file";
        S.toast(`Removed “${x.id}”. Undo brings it back.`);
      } else return;
      everything(); autosave();
      const again = $("main").querySelector(`[data-item="${act}"]:not([disabled])`); if (again && (act === "up" || act === "down")) again.focus();
    });
  }

  /* ---------- Sidebar preset ---------- */
  function renderSidebar(main, i) {
    const s = doc.sidebars[i], sc = "sb:" + i, n = doc.sidebars.length;
    const frames = s.title && s.title.length ? s.title : (s.title = [""]);
    main.innerHTML = `
      <section class="panel" aria-labelledby="itemTitle">
        <div class="panel-head item-head">
          <h2 id="itemTitle" class="pane-title">Sidebar preset <span class="hint">${i + 1} of ${n}</span></h2>
          ${switchHtml(s.enabled !== false)}
          ${itemHead("sb", i, n, "preset")}
        </div>
        <div class="panel-body grid-fields">
          ${field("f-id", "Name", `<input id="f-id" value="${esc(s.id)}" maxlength="64" spellcheck="false" autocomplete="off">`, "id", sc, "Its key under sidebars: in hud.yml.")}
          ${placeFields(s, sc)}
          ${errSpan("order-err", "order", sc)}
          ${extraNote(s)}
        </div>
      </section>
      <section class="panel" aria-labelledby="titleHead" data-mm-scope>
        <div class="panel-head"><h3 id="titleHead">Title</h3><span class="hint">One frame = a fixed title. Several frames take turns.</span></div>
        <div class="panel-body stack">
          ${toolbar("Insert into the title")}
          <ol class="rows" id="frames">${frames.map((f, k) => `
            <li class="row" data-k="${k}">
              <span class="num" aria-hidden="true">${k + 1}</span>
              <input id="frame-${k}" data-mm value="${esc(f)}" spellcheck="false" autocomplete="off" aria-label="Title frame ${k + 1} (MiniMessage)">
              <span class="row-btns">
                ${frames.length > 1 ? `<button type="button" class="btn sm ghost" data-act="show" title="Pause on this frame">Show</button>` : ""}
                <button type="button" class="btn sm icon-btn ghost" data-act="up" aria-label="Move frame ${k + 1} up" ${k === 0 ? "disabled" : ""}>↑</button>
                <button type="button" class="btn sm icon-btn ghost" data-act="down" aria-label="Move frame ${k + 1} down" ${k === frames.length - 1 ? "disabled" : ""}>↓</button>
                <button type="button" class="btn sm icon-btn ghost danger" data-act="del" aria-label="Remove frame ${k + 1}" ${frames.length === 1 ? "disabled" : ""}>✕</button>
              </span>
              ${errSpan("frame-" + k + "-err", "frame:" + k, sc, "frame-" + k)}
            </li>`).join("")}</ol>
          ${errSpan("title-err", "title", sc)}
          <div class="row-actions between">
            <button type="button" class="btn sm" id="addFrame">+ Add frame</button>
            <label class="inline-field" for="f-interval"><span>Each frame shows for</span>
              <input id="f-interval" class="ticks" inputmode="numeric" value="${esc(s.titleInterval == null ? "" : s.titleInterval)}" placeholder="${HM.TITLE_TICKS_DEFAULT}" spellcheck="false" autocomplete="off"> <span>ticks</span>
              <span class="hint" id="f-interval-hint">${ticksHint(s.titleInterval == null ? HM.TITLE_TICKS_DEFAULT : s.titleInterval, "")}</span></label>
          </div>
          ${errSpan("f-interval-err", "titleInterval", sc, "f-interval")}
        </div>
      </section>
      <section class="panel" aria-labelledby="linesHead" data-mm-scope>
        <div class="panel-head"><h3 id="linesHead">Lines <span class="hint" id="lineCount"></span></h3><span class="hint">Top to bottom. An empty line is a gap.</span></div>
        <div class="panel-body stack">
          ${toolbar("Insert into a line")}
          <ol class="rows" id="lines"></ol>
          ${errSpan("lines-err", "lines", sc)}
          <div class="row-actions"><button type="button" class="btn sm" id="addLine">+ Add line</button><button type="button" class="btn sm ghost" id="addGap">+ Empty line</button></div>
        </div>
      </section>`;
    bindSwitch(s);
    bindItemHead("sb", i);
    bind("f-id", "id" + sc, (v) => { s.id = v.trim(); });
    bindPlace(s, sc);
    bind("f-interval", "interval" + sc, (v) => { s.titleInterval = numOrText(v); $("f-interval-hint").textContent = ticksHint(s.titleInterval == null ? HM.TITLE_TICKS_DEFAULT : s.titleInterval, ""); });
    const fr = $("frames");
    fr.addEventListener("input", (e) => {
      const row = e.target.closest(".row"); if (!row || !e.target.matches("input")) return;
      const k = Number(row.dataset.k);
      remember("frame" + sc + ":" + k);
      s.title[k] = e.target.value;
      changed();
    });
    fr.addEventListener("click", (e) => {
      const b = e.target.closest("[data-act]"); if (!b) return;
      const k = Number(b.closest(".row").dataset.k), act = b.dataset.act;
      if (act === "show") { showFrame(i, k); return; }
      remember();
      if (act === "up" && k > 0) [s.title[k - 1], s.title[k]] = [s.title[k], s.title[k - 1]];
      if (act === "down" && k < s.title.length - 1) [s.title[k + 1], s.title[k]] = [s.title[k], s.title[k + 1]];
      if (act === "del" && s.title.length > 1) s.title.splice(k, 1);
      renderSidebar(main, i); changed();
    });
    $("addFrame").onclick = () => {
      remember();
      s.title.push(s.title[s.title.length - 1] || "");
      if (s.titleInterval == null) s.titleInterval = 40;
      renderSidebar(main, i); changed();
      const all = fr.ownerDocument.querySelectorAll("#frames input"); all[all.length - 1].focus();
    };
    renderLines(s, i);
    $("addLine").onclick = () => addLine(s, i, "<gray>New line");
    $("addGap").onclick = () => addLine(s, i, "");
    bindToolbars(main);
    check();
  }
  function addLine(s, i, text) {
    remember();
    s.lines.push(text);
    renderLines(s, i); changed();
    const all = document.querySelectorAll("#lines input"); const last = all[all.length - 1]; last.focus(); last.select();
  }
  function renderLines(s, i) {
    const sc = "sb:" + i, list = $("lines"), n = s.lines.length;
    $("lineCount").textContent = `${n} / ${HM.MAX_LINES}`;
    $("lineCount").classList.toggle("over", n > HM.MAX_LINES);
    $("addLine").disabled = $("addGap").disabled = n >= HM.MAX_LINES;
    $("addLine").title = n >= HM.MAX_LINES ? `A sidebar shows at most ${HM.MAX_LINES} lines.` : "";
    list.innerHTML = s.lines.map((l, k) => `
      <li class="row${k >= HM.MAX_LINES ? " cut" : ""}" data-k="${k}">
        <span class="num" aria-hidden="true">${k + 1}</span>
        <input id="line-${k}" data-mm value="${esc(l)}" spellcheck="false" autocomplete="off" aria-label="Line ${k + 1} (MiniMessage)" ${k >= HM.MAX_LINES ? 'aria-invalid="true"' : ""} placeholder="(empty line)">
        <span class="row-btns">
          <button type="button" class="btn sm icon-btn ghost" data-act="up" aria-label="Move line ${k + 1} up" ${k === 0 ? "disabled" : ""}>↑</button>
          <button type="button" class="btn sm icon-btn ghost" data-act="down" aria-label="Move line ${k + 1} down" ${k === n - 1 ? "disabled" : ""}>↓</button>
          <button type="button" class="btn sm icon-btn ghost" data-act="dup" aria-label="Duplicate line ${k + 1}" title="Duplicate">⧉</button>
          <button type="button" class="btn sm icon-btn ghost danger" data-act="del" aria-label="Remove line ${k + 1}">✕</button>
        </span>
        ${k >= HM.MAX_LINES ? `<span class="field-error">Not shown: past line ${HM.MAX_LINES}.</span>` : ""}
        ${errSpan("line-" + k + "-err", "line:" + k, sc, "line-" + k)}
      </li>`).join("");
    if (!list._bound) {
      list._bound = true;
      list.addEventListener("input", (e) => {
        const row = e.target.closest(".row"); if (!row || !e.target.matches("input")) return;
        const cur = doc.sidebars[parseSel(sel).index], k = Number(row.dataset.k);
        remember("line" + sel + ":" + k);
        cur.lines[k] = e.target.value;
        changed();
      });
      list.addEventListener("click", (e) => {
        const b = e.target.closest("[data-act]"); if (!b) return;
        const ii = parseSel(sel).index, cur = doc.sidebars[ii], k = Number(b.closest(".row").dataset.k), act = b.dataset.act;
        remember();
        if (act === "up" && k > 0) [cur.lines[k - 1], cur.lines[k]] = [cur.lines[k], cur.lines[k - 1]];
        if (act === "down" && k < cur.lines.length - 1) [cur.lines[k + 1], cur.lines[k]] = [cur.lines[k], cur.lines[k + 1]];
        if (act === "dup") cur.lines.splice(k + 1, 0, cur.lines[k]);
        if (act === "del") cur.lines.splice(k, 1);
        renderLines(cur, ii); changed();
        const to = act === "up" ? k - 1 : act === "down" ? k + 1 : act === "dup" ? k + 1 : Math.min(k, cur.lines.length - 1);
        const btn = list.querySelector(`.row[data-k="${to}"] [data-act="${act === "del" ? "del" : act}"]:not([disabled])`) || list.querySelector(`.row[data-k="${to}"] input`);
        if (btn) btn.focus();
      });
    }
    check();
  }

  /* ---------- Boss bar ---------- */
  function renderBar(main, i) {
    const b = doc.bars[i], sc = "bar:" + i, n = doc.bars.length;
    const colorOk = HM.COLORS.includes(String(b.color).toLowerCase()), st = HM.styleKey(String(b.style)), styleOk = HM.STYLES.includes(st);
    main.innerHTML = `
      <section class="panel" aria-labelledby="itemTitle" data-mm-scope>
        <div class="panel-head item-head">
          <h2 id="itemTitle" class="pane-title">Boss bar <span class="hint">${i + 1} of ${n}, top to bottom</span></h2>
          ${switchHtml(b.enabled !== false)}
          ${itemHead("bar", i, n, "boss bar")}
        </div>
        <div class="panel-body grid-fields">
          ${field("f-id", "Name", `<input id="f-id" value="${esc(b.id)}" maxlength="64" spellcheck="false" autocomplete="off">`, "id", sc, "Its key under boss-bars: in hud.yml.")}
          <div class="field wide">${toolbar("Insert into the text")}</div>
          ${field("f-text", "Text", `<input id="f-text" data-mm value="${esc(b.text)}" spellcheck="false" autocomplete="off">`, "text", sc, "MiniMessage and placeholders, drawn above the bar.").replace('class="field"', 'class="field wide"')}
          <div class="field wide" role="radiogroup" aria-labelledby="colorLabel">
            <span id="colorLabel">Colour</span>
            <div class="swatches" id="colors">${HM.COLORS.map((c) => `<button type="button" role="radio" class="swatch-btn" data-color="${c}" aria-checked="${String(b.color).toLowerCase() === c}" style="--c:${P.BAR_COLORS[c][0]}"><span aria-hidden="true"></span>${c}</button>`).join("")}${colorOk ? "" : `<span class="chip bad-chip">${esc(b.color || "(empty)")} (not valid)</span>`}</div>
            ${errSpan("color-err", "color", sc)}
          </div>
          <div class="field wide" role="radiogroup" aria-labelledby="styleLabel">
            <span id="styleLabel">Style</span>
            <div class="styles" id="styles">${HM.STYLES.map((s) => `<button type="button" role="radio" class="style-btn" data-style="${s}" aria-checked="${st === s}"><span class="notch-pic" aria-hidden="true">${notchPic(s)}</span>${s === "progress" ? "progress" : s.replace("notched_", "") + " notches"}</button>`).join("")}${styleOk ? "" : `<span class="chip bad-chip">${esc(b.style || "(empty)")} (not valid)</span>`}</div>
            ${errSpan("style-err", "style", sc)}
          </div>
          <div class="field">
            <label for="f-progress">Progress</label>
            <input id="f-progress" value="${esc(b.progress)}" spellcheck="false" autocomplete="off" placeholder="%xp_progress%" aria-describedby="f-progress-hint">
            <span class="chips" role="group" aria-label="Progress values">${["%xp_progress%", "1", "0.75", "0.5", "0.25", "0"].map((v) => `<button type="button" class="btn sm ghost" data-progress="${v}">${v}</button>`).join("")}</span>
            <span class="hint" id="f-progress-hint"></span>
            ${errSpan("f-progress-err", "progress", sc, "f-progress")}
          </div>
          ${placeFields(b, sc)}
          ${extraNote(b)}
        </div>
      </section>`;
    bindSwitch(b);
    bindItemHead("bar", i);
    bind("f-id", "id" + sc, (v) => { b.id = v.trim(); });
    bind("f-text", "text" + sc, (v) => { b.text = v; });
    bind("f-progress", "progress" + sc, (v) => { b.progress = v.trim(); progressHint(b); });
    bindPlace(b, sc);
    $("colors").addEventListener("click", (e) => { const c = e.target.closest("[data-color]"); if (!c) return; remember(); b.color = c.dataset.color; renderBar(main, i); changed(); document.querySelector(`[data-color="${b.color}"]`).focus(); });
    $("styles").addEventListener("click", (e) => { const c = e.target.closest("[data-style]"); if (!c) return; remember(); b.style = c.dataset.style; renderBar(main, i); changed(); document.querySelector(`[data-style="${b.style}"]`).focus(); });
    main.querySelectorAll("[data-progress]").forEach((c) => (c.onclick = () => { remember(); b.progress = c.dataset.progress; $("f-progress").value = b.progress; progressHint(b); changed(); }));
    for (const id of ["colors", "styles"]) radioKeys($(id));
    progressHint(b);
    bindToolbars(main);
    check();
  }
  /** Arrow keys move between radio buttons. */
  function radioKeys(group) {
    group.addEventListener("keydown", (e) => {
      if (!["ArrowRight", "ArrowLeft", "ArrowDown", "ArrowUp"].includes(e.key)) return;
      const all = [...group.querySelectorAll("[role=radio]")], k = all.indexOf(document.activeElement);
      if (k < 0) return;
      e.preventDefault();
      const next = all[(k + (e.key === "ArrowRight" || e.key === "ArrowDown" ? 1 : all.length - 1)) % all.length];
      next.click();
    });
  }
  function notchPic(style) {
    const n = HM.SEGMENTS[style];
    let s = `<svg viewBox="0 0 60 6" width="60" height="6"><rect x="0" y="0" width="60" height="6" fill="#0c0c0e"/><rect x="1" y="1" width="36" height="4" fill="#ee3240"/><rect x="37" y="1" width="22" height="4" fill="#561418"/>`;
    for (let k = 1; k < n; k++) s += `<rect x="${Math.round((k * 60) / n)}" y="1" width="1" height="4" fill="rgba(0,0,0,.65)"/>`;
    return s + "</svg>";
  }
  function progressHint(b) {
    const h = $("f-progress-hint");
    if (!h || !b) return;
    const filled = P.fill(b.progress, P.values(pv.samples, pv.world));
    const f = HM.progressOf(filled.text);
    const pct = Number.isNaN(f) ? 0 : Math.round(f * 1000) / 10;
    h.textContent = `0 to 1, or a placeholder giving 0-100. ${/%[^%\s]+%/.test(b.progress) ? `With the preview values: ${filled.text} → ` : "= "}${pct}% full.`;
  }

  /* ---------- Action bar ---------- */
  function renderAction(main) {
    const a = doc.actionBar;
    main.innerHTML = `
      <section class="panel" aria-labelledby="itemTitle" data-mm-scope>
        <div class="panel-head item-head">
          <h2 id="itemTitle" class="pane-title">Action bar</h2>
          ${switchHtml(!!a.enabled)}
        </div>
        <div class="panel-body grid-fields">
          <p class="hint wide">A line just above the hotbar, sent every 2 seconds. Other action-bar messages (rewards, countdowns) still show; this one comes back after them.</p>
          <div class="field wide">${toolbar("Insert into the text")}</div>
          ${field("f-text", "Text", `<input id="f-text" data-mm value="${esc(a.text)}" spellcheck="false" autocomplete="off">`, "text", "action", "MiniMessage and placeholders.").replace('class="field"', 'class="field wide"')}
          ${placeFields(a, "action")}
          ${extraNote(a)}
        </div>
      </section>`;
    bindSwitch(a);
    bind("f-text", "atext", (v) => { a.text = v; });
    bindPlace(a, "action");
    bindToolbars(main);
    check();
  }

  /* ---------- File settings ---------- */
  function renderFile(main) {
    const extra = Object.keys(doc.extra || {});
    main.innerHTML = `
      <section class="panel" aria-labelledby="itemTitle">
        <div class="panel-head"><h2 id="itemTitle" class="pane-title">File settings</h2></div>
        <div class="panel-body grid-fields">
          ${field("g-ticks", "Update interval (ticks)", `<input id="g-ticks" inputmode="numeric" value="${esc(doc.updateTicks == null ? "" : doc.updateTicks)}" placeholder="${HM.TICKS.def}" spellcheck="false" autocomplete="off">`, "updateTicks", "file",
            ticksHint(doc.updateTicks == null || doc.updateTicks === "" ? HM.TICKS.def : doc.updateTicks, "") + `. How often lines and bars are redrawn (${HM.TICKS.min} to ${HM.TICKS.max}). Title frames keep their own timing.`)}
          ${errSpan("sidebars-err", "sidebars", "file")}
          ${extra.length ? `<p class="hint extra-note">Other settings in the file are kept as they are: ${extra.map((k) => `<code>${esc(k)}</code>`).join(", ")}</p>` : ""}
        </div>
      </section>
      <section class="panel"><div class="panel-head"><h3>How players get their HUD</h3></div>
        <div class="panel-body guide">
          <p><b>Sidebar:</b> the presets are checked from the top. A player gets the <b>first</b> one that is on, lists their world (or no worlds) and needs a permission they have (or none). Put specific presets (a lobby, staff) above a general one.</p>
          <p><b>Boss bars:</b> every bar that is on and matches the player shows, top to bottom. Only what fits in the top third of the screen is drawn.</p>
          <p><b>Players</b> can hide parts for themselves with <code>/hud sidebar|bossbar|actionbar|all off</code>. After changing the file, run <code>/phuwmc reload hud</code>.</p>
        </div>
      </section>`;
    $("g-ticks").addEventListener("input", (e) => {
      remember("gticks");
      doc.updateTicks = numOrText(e.target.value);
      $("g-ticks-hint").textContent = ticksHint(doc.updateTicks == null || doc.updateTicks === "" ? HM.TICKS.def : doc.updateTicks, "") + `. How often lines and bars are redrawn (${HM.TICKS.min} to ${HM.TICKS.max}). Title frames keep their own timing.`;
      changed();
    });
    check();
  }

  /* ================= Preview ================= */
  let tick = 0, timer = null, lastFrameKey = "";
  function sceneNow() {
    return P.scene(doc, { samples: pv.samples, world: pv.world, perms: pv.perms, tick, showOff: pv.showOff, sidebarMode: pv.mode, selected: parseSel(sel) });
  }
  let facts = null;
  // The HUD is drawn at the game's GUI size (one pixel = one GUI pixel), then copied to the visible canvas at a whole
  // multiple of that size with hard pixel edges; the browser scales that down to the box smoothly, so letters stay even.
  const gui = document.createElement("canvas");
  function blit() {
    const out = $("screen"), dpr = window.devicePixelRatio || 1;
    const k = Math.max(1, Math.min(4, Math.ceil(((out.clientWidth || gui.width) * dpr) / gui.width)));
    if (out.width !== gui.width * k || out.height !== gui.height * k) { out.width = gui.width * k; out.height = gui.height * k; }
    const ctx = out.getContext("2d");
    ctx.imageSmoothingEnabled = false;
    ctx.drawImage(gui, 0, 0, out.width, out.height);
  }
  if (window.ResizeObserver) new ResizeObserver(() => blit()).observe($("screen"));
  function drawScreen() {
    const sc = sceneNow();
    const before = lastScene && lastScene.firstMatch;
    lastScene = sc;
    facts = P.draw(gui, sc, { scale: pv.scale, samples: pv.samples, world: pv.world });
    blit();
    lastFrameKey = sc.sidebar ? sc.sidebar.index + ":" + sc.sidebar.frame : "";
    if (before !== sc.firstMatch) renderList();
    describe(sc);
  }
  /** The frame counter, the "who gets what" list and the text version of the screen (for screen readers and tests). */
  function describe(sc) {
    const sb = sc.sidebar;
    $("frameInfo").textContent = sb && sb.frames > 1 ? `Title frame ${sb.frame + 1} of ${sb.frames} · ${secs(sb.per)} each` : sb ? "One title frame" : "";
    $("play").disabled = !(sb && sb.frames > 1);
    const word = { match: "shown", off: "off", world: "not in this world", permission: "needs a permission the player doesn't have", later: "not checked: an earlier preset matched" };
    const rows = sc.why.map((w) => {
      const s = doc.sidebars[w.index];
      return `<li class="why-${w.state}"><span class="order">${w.index + 1}</span><b>${esc(s.id || "(no name)")}</b> <span>${esc(word[w.state])}${w.state === "permission" ? ` (<code>${esc(s.permission)}</code>)` : ""}</span></li>`;
    });
    const notes = [];
    if (pv.mode === "selected" && sb && sb.index !== sc.firstMatch) notes.push(`Showing the open preset “${esc(doc.sidebars[sb.index].id)}”; this player would ${sc.firstMatch >= 0 ? `get “${esc(doc.sidebars[sc.firstMatch].id)}”` : "get no sidebar"}.`);
    if (!sb) notes.push(doc.sidebars.length ? "This player gets no sidebar." : "No sidebar presets.");
    else if (!sb.lines.length) notes.push("The sidebar has no lines, so Minecraft doesn't show it.");
    if (sb && sb.cut) notes.push(`${sb.cut} line${sb.cut === 1 ? " is" : "s are"} past the 15-line limit and not shown.`);
    if (facts.hiddenBars) notes.push(`${facts.hiddenBars} more boss bar${facts.hiddenBars === 1 ? "" : "s"} don't fit in the top third of the screen, so Minecraft doesn't draw ${facts.hiddenBars === 1 ? "it" : "them"}.`);
    const offShown = sc.bars.filter((b) => b.off).map((b) => b.id);
    if (offShown.length) notes.push(`Off, shown anyway: ${offShown.map((x) => "“" + esc(x) + "”").join(", ")}.`);
    if (sc.action != null && sc.actionOff) notes.push("The action bar is off; shown anyway.");
    const missing = [...sc.used].filter(([, v]) => v == null).map(([k]) => k);
    if (missing.length) notes.push(`No sample value for ${missing.map((k) => `<code>%${esc(k)}%</code>`).join(", ")}, so ${missing.length === 1 ? "it shows" : "they show"} as written (the server fills ${missing.length === 1 ? "it" : "them"} in).`);
    $("who").innerHTML = (rows.length ? `<ol class="why" aria-label="Which sidebar this player gets">${rows.join("")}</ol>` : "") + notes.map((n) => `<p class="hint">${n}</p>`).join("");
    const plain = (t) => window.MCText.plain(t);
    const parts = [];
    if (sb && sb.lines.length) parts.push(`Sidebar “${sb.id}”: title ${plain(sb.title)}; lines: ${sb.lines.map((l, k) => `${k + 1}. ${plain(l) || "(empty)"}`).join("; ")}.`);
    sc.bars.slice(0, sc.bars.length - facts.hiddenBars).forEach((b) => parts.push(`Boss bar “${b.id}” (${b.color}, ${b.style}, ${Math.round(b.progress * 100)}% full): ${plain(b.text)}.`));
    if (sc.action) parts.push(`Action bar: ${plain(sc.action)}.`);
    $("screenText").textContent = parts.join(" ") || "Nothing from hud.yml is on screen.";
    $("screen").setAttribute("aria-label", "Preview of the player's screen");
  }
  function setPlaying(on) {
    pv.playing = on;
    $("play").setAttribute("aria-pressed", on);
    $("playText").textContent = on ? "Pause" : "Play";
    $("playIcon").textContent = on ? "❚❚" : "▶";
    clearInterval(timer);
    if (on) timer = setInterval(() => {
      tick++;
      const sc = lastScene;
      const sb = sc && sc.sidebar;
      const key = sb ? sb.index + ":" + Math.floor(tick / sb.per) % sb.frames : "";
      if (key !== lastFrameKey || (facts && facts.obfuscated)) drawScreen();
    }, 50);
  }
  $("play").onclick = () => { setPlaying(!pv.playing); autosave(); };
  const wrap = document.querySelector(".screen-wrap");
  $("fullscreen").hidden = !(wrap.requestFullscreen);
  $("fullscreen").onclick = () => { if (document.fullscreenElement) document.exitFullscreen(); else wrap.requestFullscreen().catch(() => S.toast("Full screen isn't available here.", "bad")); };
  document.addEventListener("fullscreenchange", () => { $("fullscreen").textContent = document.fullscreenElement ? "Exit full screen" : "Full screen"; blit(); });
  /** Pauses on one title frame of preset i. */
  function showFrame(i, k) {
    if (pv.mode !== "selected" && lastScene && lastScene.firstMatch !== i) { pv.mode = "selected"; renderControls(); }
    const s = doc.sidebars[i];
    tick = k * HM.titleTicksOf(s.titleInterval);
    setPlaying(false); drawScreen(); autosave();
  }
  function renderControls() {
    document.querySelectorAll("#modeSeg [data-mode]").forEach((b) => { const on = b.dataset.mode === pv.mode; b.classList.toggle("on", on); b.setAttribute("aria-checked", on); b.tabIndex = on ? 0 : -1; });
    $("scale").value = String(pv.scale);
    $("showOff").checked = !!pv.showOff;
  }
  $("modeSeg").addEventListener("click", (e) => { const b = e.target.closest("[data-mode]"); if (!b) return; pv.mode = b.dataset.mode; renderControls(); drawScreen(); autosave(); });
  radioKeys($("modeSeg"));
  $("scale").onchange = (e) => { pv.scale = Number(e.target.value); drawScreen(); autosave(); };
  $("showOff").onchange = (e) => { pv.showOff = e.target.checked; drawScreen(); autosave(); };

  /* ---------- Preview as ---------- */
  function renderPreviewAs(full) {
    const worlds = new Set(["world", "world_nether", "world_the_end"]);
    const perms = new Set();
    for (const x of [...doc.sidebars, ...doc.bars, doc.actionBar]) {
      (x.worlds || []).forEach((w) => String(w).trim() && worlds.add(String(w).trim()));
      if (x.permission && String(x.permission).trim()) perms.add(String(x.permission));
    }
    $("worldList").innerHTML = [...worlds].map((w) => `<option value="${esc(w)}">`).join("");
    const permHtml = perms.size ? [...perms].map((p, k) => `<label class="check"><input type="checkbox" data-perm="${esc(p)}" id="perm-${k}" ${pv.perms[p] ? "checked" : ""}> <code>${esc(p)}</code></label>`).join("")
      : `<p class="hint">No preset or bar needs a permission.</p>`;
    if ($("permList")._html !== permHtml) { $("permList").innerHTML = permHtml; $("permList")._html = permHtml; }
    if (full) {
      $("asWorld").value = pv.world;
      $("sampleFields").innerHTML = P.EDITABLE.map(([k, label, d]) => k === "xp_progress"
        ? `<label class="field"><span>${esc(label)} <code>%${k}%</code></span><span class="range-row"><input type="range" min="0" max="100" step="1" data-sample="${k}" value="${esc(pv.samples[k] != null ? pv.samples[k] : d)}"><output id="xpOut">${esc(pv.samples[k] != null ? pv.samples[k] : d)}</output></span></label>`
        : `<label class="field"><span>${esc(label)} <code>%${k}%</code></span><input data-sample="${k}" value="${esc(pv.samples[k] != null ? pv.samples[k] : d)}" autocomplete="off" spellcheck="false"${k === "rank" ? ' list="rankList"' : ""}></label>`).join("") +
        `<datalist id="rankList">${Object.keys(P.RANKS).map((r) => `<option value="${r}">`).join("")}</datalist>`;
    }
    const held = Object.keys(pv.perms).filter((p) => pv.perms[p] && perms.has(p)).length;
    $("asSummary").textContent = `${pv.world || "world"}${held ? ` · ${held} permission${held === 1 ? "" : "s"}` : ""}`;
  }
  $("sampleFields").addEventListener("input", (e) => {
    const k = e.target.dataset.sample; if (!k) return;
    pv.samples[k] = e.target.value;
    if (k === "xp_progress") $("xpOut").textContent = e.target.value;
    drawScreen(); if ($("f-progress")) progressHint(doc.bars[parseSel(sel).index]); autosave();
  });
  $("asWorld").addEventListener("input", (e) => { pv.world = e.target.value.trim() || "world"; renderPreviewAs(false); drawScreen(); autosave(); });
  $("permList").addEventListener("change", (e) => { const p = e.target.dataset.perm; if (p == null) return; pv.perms[p] = e.target.checked; renderPreviewAs(false); drawScreen(); autosave(); });
  $("resetSamples").onclick = () => { pv.samples = {}; pv.world = "world"; pv.perms = {}; renderPreviewAs(true); drawScreen(); autosave(); };

  /* ================= YAML view, import, export ================= */
  const scopeName = (scope) => {
    if (scope === "file") return "File settings";
    if (scope === "action") return "Action bar";
    const p = parseSel(scope), x = listOf(p.kind)[p.index] || {};
    return (p.kind === "sb" ? "Sidebar " : "Boss bar ") + (x.id || "(no name)");
  };
  function renderYaml() {
    $("yamlOut").textContent = HM.dump(doc);
    $("problemList").innerHTML = issues.length ? `<ul class="problem-list">${issues.map((x, n) => `<li class="${x.level}"><span class="tag">${x.level === "error" ? "Problem" : "Note"}</span>
        <span><b>${esc(scopeName(x.scope))}</b> ${esc(x.message)}</span>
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
  /** Replaces the document with the YAML text. Returns true, or an error message (and nothing changes). */
  function importText(text, source) {
    let result;
    try { result = HM.parse(text); } catch (e) { return e.message; }
    remember();
    doc = result.doc; sel = doc.sidebars.length ? "sb:0" : "file";
    everything(); autosave();
    const n = doc.sidebars.length, b = doc.bars.length, errors = issues.filter((x) => x.level === "error").length;
    showNotes(`Imported ${n} sidebar preset${n === 1 ? "" : "s"} and ${b} boss bar${b === 1 ? "" : "s"} from ${source}.` + (errors ? ` ${errors} problem${errors === 1 ? "" : "s"} to look at (marked in red).` : "") + " Comments from the file aren't kept; Undo brings back what you had.", result.notes, errors ? "warn" : "");
    S.toast(`Imported ${source}.`);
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
    doc = HM.bundledDoc(); sel = "sb:0";
    everything(); autosave();
    $("notes").hidden = true;
    S.toast("Started from the plugin's default hud.yml. Undo brings back what you had.");
  };
  function exportWarning() {
    const e = issues.filter((x) => x.level === "error").length;
    return e ? ` ${e} problem${e === 1 ? "" : "s"} still marked: the plugin skips or changes those parts.` : "";
  }
  $("download").onclick = async () => {
    check();
    const ok = await S.download("hud.yml", new Blob([HM.dump(doc)], { type: "text/yaml" }));
    if (ok) S.toast("Downloaded hud.yml. Put it in plugins/PHUWMC and run /phuwmc reload hud." + exportWarning(), exportWarning() ? "bad" : "");
  };
  // Studio Link: straight to the server (an admin applies it with /studio apply).
  $("download").before(S.link.button(() => {
    check();
    const w = exportWarning();
    if (w) S.toast("Sending anyway." + w, "bad");
    return { file: "hud.yml", data: new Blob([HM.dump(doc)], { type: "text/yaml" }) };
  }));
  $("copyYaml").onclick = async () => {
    check();
    const text = HM.dump(doc);
    let ok = false;
    try { await navigator.clipboard.writeText(text); ok = true; } catch (e) {
      const t = document.createElement("textarea"); t.value = text; t.style.position = "fixed"; t.style.opacity = "0"; document.body.appendChild(t); t.select();
      try { ok = document.execCommand("copy"); } catch (e2) { ok = false; }
      t.remove();
    }
    S.toast(ok ? "Copied hud.yml to the clipboard." + exportWarning() : "Couldn't copy. Open the YAML tab and copy the text from there.", ok && !exportWarning() ? "" : "bad");
  };

  /* ================= Start ================= */
  function everything() { check(); renderPreviewAs(false); drawScreen(); renderList(); renderMain(); if (view === "yaml") renderYaml(); updateUndo(); }
  renderControls();
  if (window.matchMedia("(max-width: 860px)").matches) $("asPanel").open = false;
  renderPreviewAs(true);
  everything();
  setPlaying(pv.playing !== false);
  // For tests and the console.
  window.HudStudio = {
    dump: () => HM.dump(doc), doc: () => doc, importText, facts: () => facts, scene: () => lastScene, preview: () => pv,
    /** One pixel of the HUD at GUI coordinates, as [r, g, b, a]. */
    pixel: (x, y) => [...gui.getContext("2d").getImageData(x, y, 1, 1).data],
    size: () => [gui.width, gui.height],
  };
})();
