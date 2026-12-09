/* Glyph Library: browse presets and Unicode symbols, keep favourites, make your own glyphs,
   add pixel glyphs to the Rank Studio project and check a pack for clashing names and characters. */
(function () {
  "use strict";
  const S = window.STUDIO, PX = window.PX, E = window.RankEngine, GP = window.GlyphPicker, G = window.GLYPH_PRESETS;
  const $ = (id) => document.getElementById(id), esc = S.esc;
  const hex4 = (n) => (n || 0).toString(16).toUpperCase().padStart(4, "0");
  S.shell({ tool: "glyph-library" });
  S.setSaveState("saved");

  $("libStats").textContent = `${G.pixel.length} pixel glyphs${G.icons ? ` (${G.icons} PHUWMC Icons)` : ""} · ${G.unicode.length} Unicode symbols`;

  /* ---------- Views ---------- */
  function setView(v) {
    document.querySelectorAll(".view-tabs [role=tab]").forEach((b) => { const on = b.dataset.view === v; b.setAttribute("aria-selected", on); b.tabIndex = on ? 0 : -1; });
    $("viewBrowse").hidden = v !== "browse";
    $("viewPack").hidden = v !== "pack";
    if (v === "pack") renderPack();
    try { localStorage.setItem("glyph-library:view", v); } catch (e) { /* private mode */ }
  }
  document.querySelectorAll(".view-tabs [role=tab]").forEach((b) => {
    b.addEventListener("click", () => setView(b.dataset.view));
    b.addEventListener("keydown", (e) => { if (e.key === "ArrowRight" || e.key === "ArrowLeft") { const o = b.dataset.view === "browse" ? "pack" : "browse"; setView(o); document.querySelector(`[data-view="${o}"]`).focus(); } });
  });

  /* ---------- Browser ---------- */
  const api = GP.mount($("browser"), {
    mode: "browse", layout: "page",
    onPackChanged: async () => { await loadProject(); renderPackCount(); },
  });

  /* ---------- Rank Studio project ---------- */
  let project = null, manifest = null, report = null;
  async function loadProject() { project = await GP.loadStoredProject(); return project; }
  function renderPackCount() { $("packCount").textContent = project ? project.textures.length : ""; }

  function sourceOf(t) {
    if (!t.preset) return t.kind === "space" ? "Gap" : "Rank Studio";
    if (t.preset.startsWith("custom:")) { const c = GP.customs().find((x) => "custom:" + x.id === t.preset); return "My glyphs" + (c ? " · " + c.label : ""); }
    const p = G.pixel.find((x) => x.id === t.preset);
    return p ? "Library · " + p.name : "Library";
  }
  function renderPack() {
    const table = $("pcTable");
    if (!project) {
      $("pcIntro").innerHTML = `There's no Rank Studio project in this browser yet. Add glyphs from <b>Browse</b>, or open <a href="../rank-studio/index.html">Rank Studio</a> to start one.`;
      table.innerHTML = ""; return;
    }
    E.useProject(project);
    const clashChars = new Set(report ? report.charClashes.map((c) => c.code) : []), clashNames = new Set(report ? report.nameClashes.map((c) => c.name) : []);
    $("pcIntro").innerHTML = `“${esc(project.name)}” uses <b>${project.textures.length}</b> characters in font <code>${esc(project.pack.font)}</code>. Rank Studio gives each new texture the lowest free one from U+E000.`;
    const rows = project.textures.slice().sort((a, b) => a.char - b.char);
    table.innerHTML = `<thead><tr><th scope="col">Glyph</th><th scope="col">Name</th><th scope="col">Character</th><th scope="col">From</th><th scope="col"><span class="sr-only">Copy</span></th></tr></thead><tbody>` +
      rows.map((t) => `<tr data-name="${esc(t.name)}" class="${clashChars.has(t.char) || clashNames.has(t.name) ? "clash" : ""}"><td class="art">${t.kind === "space" ? `<span class="hint">gap ${t.advance}px</span>` : "<canvas></canvas>"}</td>
        <td><code>:${esc(t.name)}:</code></td><td><code>U+${hex4(t.char)}</code></td><td class="src">${esc(sourceOf(t))}</td>
        <td><button type="button" class="btn sm ghost" data-copy="${esc(t.name)}" aria-label="Copy the character of ${esc(t.name)}">Copy</button></td></tr>`).join("") + "</tbody>";
    table.querySelectorAll("tr[data-name]").forEach((tr) => {
      const t = project.textures.find((x) => x.name === tr.dataset.name), c = tr.querySelector("canvas");
      if (!c || !t) return;
      const r = E.render(t), sc = Math.max(1, Math.min(3, Math.floor(96 / r.w), Math.floor(30 / r.h)));
      c.width = r.w * sc; c.height = r.h * sc;
      const x = c.getContext("2d"); x.imageSmoothingEnabled = false; x.drawImage(r.buf.toCanvas(), 0, 0, c.width, c.height);
    });
    table.querySelectorAll("[data-copy]").forEach((b) => b.addEventListener("click", () => { const t = project.textures.find((x) => x.name === b.dataset.copy); if (t) GP.copy(String.fromCharCode(t.char), `U+${hex4(t.char)} (${t.name})`); }));
  }
  /* ---------- The pack itself: open the server's current one, generate the new one ---------- */
  /** Builds phuwmcpack.zip from the project: every glyph already in it plus the ones added here. */
  async function generatePack() {
    await loadProject();
    if (!project || !project.textures.length) { S.toast("Your pack has no glyphs yet. Pick some in Browse and use Add to pack, or open your current pack ZIP first.", "bad"); return null; }
    const problems = E.problems(project);
    if (problems.length) { S.toast("Fix this first: " + problems[0], "bad"); setView("pack"); return null; }
    let blob;
    try { blob = await E.buildPack(project); } catch (e) { S.toast("Couldn't build the pack: " + e.message, "bad"); return null; }
    if (await S.download("phuwmcpack.zip", blob)) S.toast(`phuwmcpack.zip is ready: ${project.textures.length} glyphs, ${Math.ceil(blob.size / 1024)} KB. Upload it where your server's pack lives, then /resourcepack check.`);
    return blob;
  }
  /** Replaces the project with the glyphs of an existing PHUWMC pack, so they keep their names and characters. */
  async function openPack(file) {
    if (!file) [file] = await S.pickFiles(".zip,application/zip");
    if (!file) return null;
    await loadProject();
    if (project && project.textures.length && !confirm(`Replace the ${project.textures.length} glyphs in this browser's project with the ones in ${file.name}?\n\nGlyphs you added here and didn't export yet would be lost.`)) return null;
    let opened;
    try { opened = await E.importPack(await S.readBuffer(file)); } catch (e) { S.toast("Couldn't open " + file.name + ": " + e.message, "bad"); return null; }
    await GP.saveStoredProject(opened);
    await loadProject(); renderPack(); renderPackCount(); await api.refresh();
    S.toast(`Opened ${file.name}: ${opened.textures.length} glyphs, each keeping its name and character.`);
    return opened;
  }
  $("genPack").addEventListener("click", generatePack);
  $("genPack2").addEventListener("click", generatePack);
  $("openPack").addEventListener("click", () => openPack());

  $("reloadPack").addEventListener("click", async () => { await loadProject(); if (manifest) report = check(manifest); renderPack(); renderReport(); renderPackCount(); S.toast("Reloaded the Rank Studio project."); });

  /* ---------- Conflict check ---------- */
  const inPUA = (c) => c >= E.PUA_FIRST && c <= E.PUA_LAST;
  /** Compares a phuwmc-glyphs.json manifest with the project. */
  function check(man) {
    const r = { same: [], charClashes: [], nameClashes: [], outside: [], total: 0 };
    if (!project) return r;
    const byName = new Map(project.textures.map((t) => [t.name, t])), byChar = new Map(project.textures.map((t) => [t.char, t]));
    for (const g of man.glyphs || []) {
      if (!g || typeof g.char !== "string" || !g.name) continue;
      r.total++;
      const code = g.char.charCodeAt(0), n = byName.get(g.name), c = byChar.get(code);
      if (!inPUA(code)) r.outside.push({ name: g.name, code });
      if (n && n.char === code) { r.same.push(g.name); continue; }
      if (c) r.charClashes.push({ code, packName: g.name, projectName: c.name });
      if (n) r.nameClashes.push({ name: g.name, packCode: code, projectCode: n.char });
    }
    return r;
  }
  function renderReport() {
    const box = $("ccReport");
    if (!manifest) { box.innerHTML = ""; return; }
    if (!project) { box.innerHTML = `<div class="msg warn">There's no Rank Studio project to compare with yet.</div>`; return; }
    const r = report, clashes = r.charClashes.length + r.nameClashes.length;
    const fontNote = manifest.font && manifest.font !== project.pack.font ? `<div class="msg warn">The pack uses font <code>${esc(manifest.font)}</code> and your project <code>${esc(project.pack.font)}</code>. Characters in different fonts don't collide in game, but the plugin still reads glyph names from both.</div>` : "";
    box.innerHTML = `<div class="cc-summary"><span class="chip">${r.total} glyphs in the pack</span><span class="chip">${r.same.length} identical</span><span class="chip">${r.charClashes.length} character clashes</span><span class="chip">${r.nameClashes.length} name clashes</span></div>
      ${fontNote}
      ${clashes ? `<ul class="cc-list">${r.charClashes.map((c) => `<li><span class="tag char">Character</span><code>U+${hex4(c.code)}</code> is <code>${esc(c.packName)}</code> in the pack but <code>${esc(c.projectName)}</code> in your project</li>`).join("")}
        ${r.nameClashes.map((c) => `<li><span class="tag name">Name</span><code>${esc(c.name)}</code> is U+${hex4(c.packCode)} in the pack but U+${hex4(c.projectCode)} in your project</li>`).join("")}</ul>
        <div class="row-actions">${r.charClashes.length ? `<button type="button" class="btn primary" id="fixChars">Fix characters (move ${r.charClashes.length} to free ones)</button>` : ""}${r.nameClashes.length ? `<button type="button" class="btn" id="fixNames">Rename ${r.nameClashes.length} in my project</button>` : ""}</div>
        <p class="hint">Fixing changes your Rank Studio project only, never the imported pack. Export the pack again in Rank Studio afterwards.</p>`
      : `<div class="msg good">No clashes: every glyph in the pack is either identical to yours or uses a different name and character.</div>`}
      ${r.outside.length ? `<div class="msg warn">${r.outside.length} glyph${r.outside.length === 1 ? " uses a character" : "s use characters"} outside the Private Use Area (${r.outside.slice(0, 4).map((o) => esc(o.name) + " U+" + hex4(o.code)).join(", ")}). Those can replace normal letters.</div>` : ""}`;
    const fc = $("fixChars"); if (fc) fc.addEventListener("click", fixChars);
    const fn = $("fixNames"); if (fn) fn.addEventListener("click", fixNames);
  }
  async function fixChars() {
    if (!report || !report.charClashes.length) return [];
    const avoid = new Set((manifest.glyphs || []).map((g) => String(g.char).charCodeAt(0)));
    let changes;
    try { changes = E.reassignChars(project, report.charClashes.map((c) => c.code), avoid); } catch (e) { S.toast(e.message, "bad"); return []; }
    await GP.saveStoredProject(project);
    report = check(manifest); renderPack(); renderReport(); await api.refresh();
    S.toast(`Moved ${changes.length} texture${changes.length === 1 ? "" : "s"} to free characters: ${changes.map((c) => c.name + " → U+" + hex4(c.to)).join(", ")}.`);
    return changes;
  }
  async function fixNames() {
    if (!report || !report.nameClashes.length) return;
    const taken = new Set([...project.textures.map((t) => t.name), ...(manifest.glyphs || []).map((g) => g.name)]);
    const renamed = [];
    for (const c of report.nameClashes) {
      const t = project.textures.find((x) => x.name === c.name); if (!t) continue;
      let n, i = 2; do { n = (c.name.slice(0, 28) + "_" + i++); } while (taken.has(n));
      taken.add(n); renamed.push(t.name + " → " + n); t.name = n;
    }
    await GP.saveStoredProject(project);
    report = check(manifest); renderPack(); renderReport(); await api.refresh();
    S.toast("Renamed " + renamed.join(", ") + ". Update any config that used the old names.");
  }
  async function importZip(file) {
    if (!file) [file] = await S.pickFiles(".zip,application/zip");
    if (!file) return null;
    try {
      const files = await window.ZIP.unzip(await S.readBuffer(file), (n) => n === "phuwmc-glyphs.json");
      if (!files["phuwmc-glyphs.json"]) throw new Error("it has no phuwmc-glyphs.json, so it wasn't made by a PHUWMC tool");
      manifest = JSON.parse(new TextDecoder().decode(files["phuwmc-glyphs.json"]));
      $("zipName").textContent = `${file.name}: “${manifest.name || "pack"}”, ${(manifest.glyphs || []).length} glyphs`;
      await loadProject();
      report = check(manifest);
      renderPack(); renderReport(); renderPackCount();
      return report;
    } catch (e) { S.toast("Couldn't read " + file.name + ": " + e.message, "bad"); return null; }
  }
  $("importZip").addEventListener("click", () => importZip());

  // Pick up changes made in Rank Studio in another tab.
  window.addEventListener("focus", async () => { await loadProject(); renderPackCount(); if (!$("viewPack").hidden) { if (manifest) report = check(manifest); renderPack(); renderReport(); } api.refresh(); });

  (async () => {
    await loadProject(); renderPackCount();
    let v = "browse"; try { v = localStorage.getItem("glyph-library:view") || "browse"; } catch (e) { /* ignore */ }
    setView(v === "pack" ? "pack" : "browse");
  })();

  // For automated checks.
  window.__glyphLibrary = {
    api, GP,
    get project() { return project; }, get report() { return report; },
    importZip, fixChars, fixNames, generatePack, openPack, check: (m) => { manifest = m; report = check(m); renderPack(); renderReport(); return report; },
    loadProject, setView,
  };
})();
