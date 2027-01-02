/* PHUWMC Creator Studio - Sabotage: edits games/sabotage.yml (players and time, the Saboteurs and the
   Shiv, the work, bodies and meetings, the sabotages, the rooms, the coins and the sounds).
   The same keys and limits as the plugin's SabotageGame.Settings. Whatever else a file holds
   (the sidebar, settings from a newer version) is kept as it is. */
(function () {
  "use strict";
  const S = window.STUDIO;
  S.shell({ tool: "sabotage" });

  /* [path in the file, label, kind, lowest, highest]. kind: n = a whole number, b = yes or no, t = text. */
  const PANELS = [
    ["Players and time", "", [
      ["start-countdown-seconds", "Reading your role (s)", "n", 1, 60],
      ["max-seconds", "Longest match (s)", "n", 10, 7200],
      ["max-players", "Most players", "n", 2, 100],
      ["locator-bar", "Players show on the locator bar", "b"],
      ["night-time", "Time of day (-1 = the world's)", "n", -1, 23999]]],
    ["The Saboteurs", "One, two or three, by how many play", [
      ["saboteurs.one-up-to-players", "One Saboteur up to (players)", "n", 1, 100],
      ["saboteurs.two-up-to-players", "Two up to (players)", "n", 1, 100],
      ["shiv.cooldown-seconds", "Shiv ready again after (s)", "n", 0, 600],
      ["shiv.first-after-seconds", "They get the Shiv after (s)", "n", 0, 600],
      ["vents.seconds-between-uses", "Wait between vents (s)", "n", 0, 120],
      ["result.names-the-saboteurs", "The result names the Saboteurs", "b"]]],
    ["The work", "", [
      ["tasks.shared", "The jobs are the whole team's: anyone can do any", "b"],
      ["tasks.per-player", "Jobs for each of the Personnel", "n", 0, 20]]],
    ["The lights", "Lamps and copper bulbs need no redstone", [
      ["lights.on-in-a-match", "All lamps are on during a match", "b"],
      ["lights.flicker", "Lights near players flicker", "b"],
      ["lights.seconds-between", "About every (s)", "n", 1, 600],
      ["lights.within-blocks", "Within (blocks)", "n", 2, 64],
      ["lights.out-in-a-power-failure", "They go out in a Power Failure", "b"],
      ["lights.redstone-torches-flicker-in-a-power-failure", "Redstone torches flicker in a Power Failure", "b"]]],
    ["Bodies and the button", "", [
      ["bodies.fresh-for-seconds", "A body is \"still warm\" for (s)", "n", 0, 600],
      ["bodies.recent-for-seconds", "\"A little while ago\" up to (s)", "n", 0, 3600],
      ["rooms.trail-seconds", "\"Went towards\" is noted after (s)", "n", 1, 60],
      ["rooms.posts", "Each player is given a post: a room most of their work is in", "b"],
      ["button.uses-per-player", "Button presses per player", "n", 0, 20],
      ["button.first-after-seconds", "Button works after (s)", "n", 0, 600],
      ["button.seconds-between-meetings", "Button rests after a meeting (s)", "n", 0, 600]]],
    ["Meetings", "", [
      ["meeting.intro-seconds", "Taking it in (s)", "n", 1, 60],
      ["meeting.discussion-seconds", "Talking (s)", "n", 1, 600],
      ["meeting.voting-seconds", "Voting (s)", "n", 3, 600],
      ["meeting.result-seconds", "The result (s)", "n", 1, 60],
      ["meeting.votes-are-shown", "The result lists who voted for whom", "b"],
      ["meeting.ejection-shows-the-role", "It says which side the ejected player was on", "b"]]],
    ["Sabotages", "Started from the panel a Saboteur carries, one at a time", [
      ["sabotages.enabled", "Saboteurs have the Sabotage panel", "b"],
      ["sabotages.first-after-seconds", "First one after (s)", "n", 0, 3600],
      ["sabotages.seconds-between", "Pause between two (s)", "n", 0, 3600],
      ["sabotages.power-failure.lasts-seconds", "Power failure lasts (s)", "n", 3, 600],
      ["sabotages.reactor-meltdown.seconds-to-fix", "Meltdown countdown (s)", "n", 5, 600],
      ["sabotages.reactor-meltdown.hold-seconds", "Both panels within (s)", "n", 1, 30],
      ["sabotages.door-lockdown.lasts-seconds", "Doors stay shut (s)", "n", 1, 120],
      ["sabotages.door-lockdown.within-blocks", "Doors within (blocks)", "n", 1, 200],
      ["sabotages.door-lockdown.block", "A shut door is made of", "t"]]],
    ["Coins", "On top of the game's own rewards", [
      ["coins.per-task", "Per job finished", "n", 0, 100000],
      ["coins.per-right-vote", "Per vote for a real Saboteur", "n", 0, 100000],
      ["coins.per-elimination", "To a Saboteur per player put out", "n", 0, 100000]]],
    ["Sounds", "A Minecraft sound name, or one from your pack (nanogames:...). Empty = none", [
      ["sounds.eliminated", "You are eliminated", "t"], ["sounds.meeting", "A meeting is called", "t"], ["sounds.task-done", "A job is finished", "t"],
      ["sounds.power-failure", "The power fails", "t"], ["sounds.power-back", "The power is back", "t"], ["sounds.meltdown-alarm", "The meltdown alarm", "t"],
      ["sounds.reactor-safe", "The reactor is safe", "t"], ["sounds.doors-shut", "Doors shut", "t"], ["sounds.doors-open", "Doors open", "t"], ["sounds.vent", "A vent", "t"], ["sounds.light-flicker", "A light flickers", "t"]]],
  ];
  const FIELDS = PANELS.flatMap((p) => p[2]);
  const clone = (o) => JSON.parse(JSON.stringify(o));
  const DEFAULTS = () => clone(window.SABOTAGE_DEFAULTS);
  let d = DEFAULTS();
  const $ = (id) => document.getElementById(id);
  const esc = (t) => String(t).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));
  const get = (o, path) => { for (const k of path.split(".")) { if (o == null || typeof o !== "object") return undefined; o = o[k]; } return o; };
  const set = (o, path, v) => { const ks = path.split("."); for (const k of ks.slice(0, -1)) { if (o[k] == null || typeof o[k] !== "object" || Array.isArray(o[k])) o[k] = {}; o = o[k]; } o[ks[ks.length - 1]] = v; };

  /** One value as the plugin would take it: inside its limits, or the default. */
  function tidy(field, v) {
    const [path, , kind, lo, hi] = field, fallback = get(window.SABOTAGE_DEFAULTS, path);
    if (kind === "b") return v === true || v === "true";
    if (kind === "n") { const n = Math.round(Number(v)); return v !== "" && v !== null && v !== undefined && Number.isFinite(n) ? Math.min(hi, Math.max(lo, n)) : fallback; }
    return v === undefined || v === null ? fallback : String(v).trim();
  }

  /* ---------- Reading a sabotage.yml: its own values, the defaults for whatever it leaves out ---------- */
  function read(text) {
    const y = window.jsyaml.load(String(text).replace(/^\uFEFF/, "")) || {};
    if (typeof y !== "object" || Array.isArray(y)) throw new Error("This isn't a sabotage.yml: it has no settings in it.");
    const f = DEFAULTS();
    // Everything the file has is kept (the sidebar, anything this page has no box for)...
    for (const k of Object.keys(y)) f[k] = y[k] !== null && typeof y[k] === "object" && !Array.isArray(y[k]) && typeof f[k] === "object" && !Array.isArray(f[k]) ? merge(f[k], y[k]) : y[k];
    // ...and the ones with a box are brought inside their limits.
    for (const field of FIELDS) set(f, field[0], tidy(field, get(f, field[0])));
    const names = get(f, "rooms.names");
    set(f, "rooms.names", Array.isArray(names) ? names.map((n) => String(n).trim()).filter(Boolean) : get(window.SABOTAGE_DEFAULTS, "rooms.names"));
    return f;
  }
  function merge(base, over) {
    const out = clone(base);
    for (const k of Object.keys(over)) out[k] = over[k] !== null && typeof over[k] === "object" && !Array.isArray(over[k]) && out[k] && typeof out[k] === "object" && !Array.isArray(out[k]) ? merge(out[k], over[k]) : over[k];
    return out;
  }

  /* ---------- Writing it ---------- */
  function write(f) {
    return "# Nano Games - Sabotage (made with the Creator Studio).\n# Put this file in plugins/PHUWMC/games/ and run /minigames reload.\n"
      + "# What each setting does is written in the file the plugin makes by itself, and in the Studio.\n\n"
      + window.jsyaml.dump(f, { lineWidth: -1, quotingType: '"', forceQuotes: false });
  }

  /* ---------- The page ---------- */
  function renderPanels() {
    $("panels").innerHTML = PANELS.map(([title, hint, fields]) => `<section class="panel"><div class="panel-head"><h3>${esc(title)}</h3>${hint ? `<span class="hint">${esc(hint)}</span>` : ""}</div>
      <div class="panel-body sb-grid"><div class="sb-fields">${fields.filter((x) => x[2] !== "b").map(([path, label, kind, lo, hi]) =>
        `<label class="field">${esc(label)}<input ${kind === "n" ? `type="number" min="${lo}" max="${hi}"` : 'type="text" spellcheck="false"'} data-p="${path}"></label>`).join("")}</div>
      ${fields.filter((x) => x[2] === "b").map(([path, label]) => `<label class="check"><input type="checkbox" data-p="${path}"> ${esc(label)}</label>`).join("")}</div></section>`).join("")
      + `<section class="panel sb-rooms"><div class="panel-head"><h3>Rooms</h3><span class="hint">One name a line, in the order their corners were marked</span></div>
      <div class="panel-body"><textarea id="rooms" spellcheck="false"></textarea></div></section>`;
  }
  function fill() {
    for (const el of document.querySelectorAll("[data-p]")) {
      const v = get(d, el.dataset.p);
      if (el.type === "checkbox") el.checked = v === true; else el.value = v === undefined || v === null ? "" : v;
    }
    $("rooms").value = (get(d, "rooms.names") || []).join("\n");
  }
  function renderOut() {
    const g = (p) => get(d, p);
    const meeting = g("meeting.intro-seconds") + g("meeting.discussion-seconds") + g("meeting.voting-seconds") + g("meeting.result-seconds");
    const steps = [
      `Everyone is held for <b>${g("start-countdown-seconds")}s</b> and told their role alone. One Saboteur up to <b>${g("saboteurs.one-up-to-players")}</b> players, two up to <b>${g("saboteurs.two-up-to-players")}</b>, three above that.`,
      `Each player has <b>${g("tasks.per-player")}</b> jobs. All of the Personnel's done = they win.`,
      `A Saboteur gets the Shiv after <b>${g("shiv.first-after-seconds")}s</b>, then every <b>${g("shiv.cooldown-seconds")}s</b>.`,
      g("sabotages.enabled") ? `Sabotages from <b>${g("sabotages.first-after-seconds")}s</b> in, with <b>${g("sabotages.seconds-between")}s</b> between them. A meltdown gives <b>${g("sabotages.reactor-meltdown.seconds-to-fix")}s</b>.` : "No sabotages: the Saboteurs only have the Shiv and the vents.",
      `A meeting takes up to <b>${meeting}s</b> (${g("meeting.discussion-seconds")}s to talk, ${g("meeting.voting-seconds")}s to vote).`,
      `After <b>${Math.floor(g("max-seconds") / 60)} min${g("max-seconds") % 60 ? " " + (g("max-seconds") % 60) + "s" : ""}</b> the Saboteurs win.`];
    $("steps").innerHTML = steps.map((s) => `<li>${s}</li>`).join("");
    const warn = [];
    if (g("saboteurs.two-up-to-players") < g("saboteurs.one-up-to-players")) warn.push("\"Two up to\" is below \"One up to\": there will never be exactly two Saboteurs.");
    if (g("bodies.recent-for-seconds") < g("bodies.fresh-for-seconds")) warn.push("\"A little while ago\" ends before \"still warm\" does, so it is never said.");
    if (g("shiv.first-after-seconds") >= g("max-seconds")) warn.push("The Shiv is never ready: it waits longer than the match lasts.");
    if (g("tasks.per-player") === 0) warn.push("With no jobs the Personnel can only win by voting every Saboteur out.");
    $("warn").textContent = warn.join(" ");
    $("out").textContent = write(d);
  }
  function render() { fill(); renderOut(); }

  renderPanels();
  $("panels").addEventListener("input", (e) => {
    const el = e.target;
    if (el.id === "rooms") { set(d, "rooms.names", el.value.split("\n").map((n) => n.trim()).filter(Boolean)); renderOut(); return; }
    const field = FIELDS.find((f) => f[0] === el.dataset.p);
    if (!field) return;
    set(d, field[0], tidy(field, el.type === "checkbox" ? el.checked : el.value));
    renderOut();
  });
  // Leaving a box shows what was kept (a number outside its limits is brought back in).
  $("panels").addEventListener("change", (e) => { if (e.target.dataset.p) fill(); });

  function load(text, from) {
    try { d = read(text); render(); S.toast("Loaded " + from + "."); }
    catch (err) { S.toast(err.message || String(err), "bad"); }
  }
  $("reset").onclick = () => { d = DEFAULTS(); render(); S.toast("Back to the plugin's defaults."); };
  $("importFile").onclick = () => $("file").click();
  $("file").onchange = (e) => { const f = e.target.files[0]; if (f) f.text().then((t) => load(t, f.name)); e.target.value = ""; };
  $("pasteYaml").onclick = async () => {
    let text = "";
    try { text = await navigator.clipboard.readText(); } catch (err) { text = window.prompt("Paste your sabotage.yml here:") || ""; }
    if (text.trim()) load(text, "the pasted YAML");
  };
  $("copyYaml").onclick = async () => {
    try { await navigator.clipboard.writeText(write(d)); S.toast("Copied sabotage.yml."); }
    catch (err) { S.toast("Couldn't copy: select the text on the right and copy it.", "bad"); }
  };
  $("download").onclick = () => {
    const a = document.createElement("a");
    a.href = URL.createObjectURL(new Blob([write(d)], { type: "text/yaml" }));
    a.download = "sabotage.yml";
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 2000);
  };
  window.addEventListener("dragover", (e) => e.preventDefault());
  window.addEventListener("drop", (e) => { e.preventDefault(); const f = e.dataTransfer && e.dataTransfer.files[0]; if (f) f.text().then((t) => load(t, f.name)); });

  // For the checks: the same reading and writing the page uses.
  window.SabotageStudio = { read, write, defaults: DEFAULTS, fields: FIELDS };
  render();
})();
