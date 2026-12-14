/* PHUWMC Creator Studio - Party Games: edits party.yml (the games of a session and their order,
   players and timing, the coins each place pays, betting, stars and the rewards at the end).
   The same keys and limits as the plugin's PartySettings. */
(function () {
  "use strict";
  const S = window.STUDIO;
  S.shell({ tool: "party-games" });

  const GAMES = { turfwars: "Turf Wars", buildbattle: "Build Battle", sumo: "Sumo", ctw: "Capture the Wool", pillars: "Pillars of Fortune" };
  const REWARDS = [["participation", "Taking part"], ["first", "1st place"], ["second", "2nd place"], ["third", "3rd place"]];
  const DEFAULTS = () => ({
    name: "<#ED1C43><bold>Party Games</bold>", enabled: true, single: false,
    order: Object.keys(GAMES), disabled: [], randomise: false,
    min: 2, max: 16, countdown: 30, fullCountdown: 10, between: 12, arenaWait: 30,
    autoRejoin: true, keepGoing: 2, rejoinWait: 30,
    points: [10, 7, 5, 3, 2, 1], other: 0, teamGames: "team", startCoins: 10,
    stars: true, starCost: 10, starStep: 5, bonusWins: 1, bonusBets: 1, bonusLucky: 1,
    betting: true, openMenu: true, betFirst: 15, payout: 2, teamPayout: 1.5, betSelf: false,
    rewards: { participation: { coins: 0, xp: 60 }, first: { coins: 50, xp: 300 }, second: { coins: 30, xp: 180 }, third: { coins: 15, xp: 120 } },
    scoreboard: null,
  });
  let d = DEFAULTS();
  const $ = (id) => document.getElementById(id);
  const esc = (t) => String(t).replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]));
  const int = (v, lo, hi, fallback) => { const n = Math.round(Number(v)); return Number.isFinite(n) ? Math.min(hi, Math.max(lo, n)) : fallback; };
  const num = (v, lo, hi, fallback) => { const n = Number(v); return Number.isFinite(n) ? Math.min(hi, Math.max(lo, n)) : fallback; };

  /* ---------- Reading a party.yml ---------- */
  function read(text) {
    const y = window.jsyaml.load(String(text).replace(/^﻿/, "")) || {};
    if (typeof y !== "object" || Array.isArray(y)) throw new Error("This isn't a party.yml: it has no settings in it.");
    const f = DEFAULTS();
    const get = (path, fallback) => { let o = y; for (const k of path.split(".")) { if (o == null || typeof o !== "object") return fallback; o = o[k]; } return o === undefined || o === null ? fallback : o; };
    const list = (v) => (Array.isArray(v) ? v.map((x) => String(x).toLowerCase().trim()).filter(Boolean) : []);
    f.name = String(get("name", f.name));
    f.enabled = get("enabled", f.enabled) === true;
    f.single = get("single-games-for-players", f.single) === true;
    const order = list(get("games.order", f.order)).filter((g, i, a) => a.indexOf(g) === i);
    f.disabled = list(get("games.disabled", []));
    // Games the file leaves out of its order are shown switched off, so they can be put back.
    f.order = order.concat(Object.keys(GAMES).filter((g) => !order.includes(g)));
    f.disabled = f.disabled.concat(Object.keys(GAMES).filter((g) => !order.includes(g) && !f.disabled.includes(g)));
    f.randomise = get("games.randomise", false) === true;
    f.min = int(get("players.min", f.min), 1, 100, f.min);
    f.max = int(get("players.max", f.max), 1, 100, f.max);
    f.countdown = int(get("players.countdown-seconds", f.countdown), 3, 600, f.countdown);
    f.fullCountdown = int(get("players.full-countdown-seconds", f.fullCountdown), 1, 600, f.fullCountdown);
    f.between = int(get("between-games.seconds", f.between), 2, 60, f.between);
    f.arenaWait = int(get("between-games.arena-wait-seconds", f.arenaWait), 0, 600, f.arenaWait);
    f.autoRejoin = get("leaving.auto-rejoin", f.autoRejoin) === true;
    f.keepGoing = int(get("leaving.keep-going-with", f.keepGoing), 1, 100, f.keepGoing);
    f.rejoinWait = int(get("leaving.wait-seconds", f.rejoinWait), 0, 600, f.rejoinWait);
    const pts = get("scoring.points", f.points);
    f.points = Array.isArray(pts) && pts.length ? pts.map((p) => int(p, 0, 100000, 0)) : f.points;
    f.other = int(get("scoring.other-places", f.other), 0, 1000, f.other);
    f.teamGames = String(get("scoring.team-games", "team")).toLowerCase() === "individual" ? "individual" : "team";
    f.startCoins = int(get("coins.starting", f.startCoins), 0, 100000, f.startCoins);
    f.stars = get("stars.enabled", f.stars) === true;
    f.starCost = int(get("stars.first-star-costs", f.starCost), 1, 100000, f.starCost);
    f.starStep = int(get("stars.each-star-costs-more", f.starStep), 0, 100000, f.starStep);
    f.bonusWins = int(get("stars.bonus.most-wins", f.bonusWins), 0, 100, f.bonusWins);
    f.bonusBets = int(get("stars.bonus.best-bets", f.bonusBets), 0, 100, f.bonusBets);
    f.bonusLucky = int(get("stars.bonus.lucky", f.bonusLucky), 0, 100, f.bonusLucky);
    f.betting = get("betting.enabled", f.betting) === true;
    f.openMenu = get("betting.open-menu", f.openMenu) === true;
    f.betFirst = int(get("betting.seconds-before-first-game", f.betFirst), 0, 120, f.betFirst);
    f.payout = num(get("betting.payout", f.payout), 1, 20, f.payout);
    f.teamPayout = num(get("betting.team-game-payout", f.teamPayout), 1, 20, f.teamPayout);
    f.betSelf = get("betting.bet-on-yourself", f.betSelf) === true;
    for (const [key] of REWARDS) {
      f.rewards[key] = { coins: int(get("rewards." + key + ".coins", f.rewards[key].coins), 0, 1e9, 0), xp: int(get("rewards." + key + ".xp", f.rewards[key].xp), 0, 1e9, 0) };
    }
    f.perGame = get("rewards.per-game", false) === true;
    const board = get("scoreboard", null);
    f.scoreboard = board && typeof board === "object" ? board : null;
    return f;
  }

  /* ---------- Writing party.yml ---------- */
  const q = (t) => JSON.stringify(String(t));
  const dec = (n) => (Number.isInteger(n) ? n + ".0" : String(n));
  function write(f) {
    const on = f.order.filter((g) => !f.disabled.includes(g));
    const L = [
      "# PHUWMC Core - Party Games. Made with the Creator Studio.",
      "# Apply with /minigames reload. Every setting is explained in the party.yml the plugin ships.",
      "name: " + q(f.name),
      "enabled: " + f.enabled,
      "# false: /join <game>, NPCs and the games menu all lead to the Party Games queue.",
      "single-games-for-players: " + f.single,
      "",
      "games:",
      "  # The games of a session, in the order they are played.",
      "  order: [" + on.join(", ") + "]",
      "  disabled: []",
      "  randomise: " + f.randomise,
      "",
      "players:",
      "  min: " + f.min,
      "  max: " + Math.max(f.min, f.max),
      "  countdown-seconds: " + f.countdown,
      "  full-countdown-seconds: " + f.fullCountdown,
      "",
      "between-games:",
      "  seconds: " + f.between,
      "  arena-wait-seconds: " + f.arenaWait,
      "",
      "leaving:",
      "  auto-rejoin: " + f.autoRejoin,
      "  keep-going-with: " + f.keepGoing,
      "  wait-seconds: " + f.rejoinWait,
      "",
      "scoring:",
      "  # Coins for first place, second place and so on, in every game.",
      "  points: [" + f.points.join(", ") + "]",
      "  other-places: " + f.other,
      "  team-games: " + f.teamGames,
      "",
      "coins:",
      "  starting: " + f.startCoins,
      "",
      "stars:",
      "  enabled: " + f.stars,
      "  first-star-costs: " + f.starCost,
      "  each-star-costs-more: " + f.starStep,
      "  bonus:",
      "    most-wins: " + f.bonusWins,
      "    best-bets: " + f.bonusBets,
      "    lucky: " + f.bonusLucky,
      "",
      "betting:",
      "  enabled: " + f.betting,
      "  open-menu: " + f.openMenu,
      "  seconds-before-first-game: " + f.betFirst,
      "  payout: " + dec(f.payout),
      "  team-game-payout: " + dec(f.teamPayout),
      "  bet-on-yourself: " + f.betSelf,
      "",
      "rewards:",
    ];
    for (const [key] of REWARDS) L.push("  " + key + ": {coins: " + f.rewards[key].coins + ", xp: " + f.rewards[key].xp + "}");
    L.push("  per-game: " + !!f.perGame);
    if (f.scoreboard) {
      // The sidebars from the imported file, kept as they were.
      L.push("", window.jsyaml.dump({ scoreboard: f.scoreboard }, { lineWidth: -1, quotingType: '"', forceQuotes: true }).trimEnd());
    }
    return L.join("\n") + "\n";
  }

  /* ---------- The page ---------- */
  function renderGames() {
    $("games").innerHTML = d.order.map((g, i) => {
      const off = d.disabled.includes(g);
      return '<li class="' + (off ? "off" : "") + '"><span class="n">' + (off ? "-" : d.order.slice(0, i + 1).filter((x) => !d.disabled.includes(x)).length) + "</span>"
        + '<span class="name">' + esc(GAMES[g] || g) + ' <span class="id">' + esc(g) + "</span></span>"
        + '<label class="check"><input type="checkbox" data-game="' + esc(g) + '"' + (off ? "" : " checked") + "> In sessions</label>"
        + '<button type="button" class="btn sm" data-up="' + i + '"' + (i === 0 ? " disabled" : "") + ' aria-label="Move ' + esc(GAMES[g] || g) + ' up">↑</button>'
        + '<button type="button" class="btn sm" data-down="' + i + '"' + (i === d.order.length - 1 ? " disabled" : "") + ' aria-label="Move ' + esc(GAMES[g] || g) + ' down">↓</button></li>';
    }).join("");
  }
  function renderPoints() {
    const ord = (n) => n + (n % 10 === 1 && n !== 11 ? "st" : n % 10 === 2 && n !== 12 ? "nd" : n % 10 === 3 && n !== 13 ? "rd" : "th");
    $("points").innerHTML = d.points.map((p, i) => '<label class="field">' + ord(i + 1) + '<input type="number" min="0" max="100000" data-point="' + i + '" value="' + p + '"></label>').join("")
      + '<button type="button" class="btn sm" id="addPoint">+ place</button>' + (d.points.length > 1 ? '<button type="button" class="btn sm" id="delPoint">- place</button>' : "");
  }
  function renderRewards() {
    $("rewards").innerHTML = REWARDS.map(([key, label]) => '<div class="field-row"><label class="field">' + label + ': coins<input type="number" min="0" data-reward="' + key + '.coins" value="' + d.rewards[key].coins + '"></label>'
      + '<label class="field">' + label + ': XP<input type="number" min="0" data-reward="' + key + '.xp" value="' + d.rewards[key].xp + '"></label></div>').join("");
  }
  function renderFields() {
    document.querySelectorAll("[data-k]").forEach((el) => {
      if (el.type === "checkbox") el.checked = !!d[el.dataset.k];
      else el.value = d[el.dataset.k];
    });
  }
  function renderOut() {
    const on = d.order.filter((g) => !d.disabled.includes(g));
    const steps = [];
    steps.push("<b>" + d.min + "</b> players in the lobby start a <b>" + d.countdown + " s</b> countdown (up to " + Math.max(d.min, d.max) + " play).");
    if (d.betting && d.betFirst > 0) steps.push("Everyone starts with <b>" + d.startCoins + " coins</b> and has <b>" + d.betFirst + " s</b> to bet on the first game.");
    else steps.push("Everyone starts with <b>" + d.startCoins + " coins</b>.");
    on.forEach((g, i) => steps.push("Game " + (i + 1) + "/" + on.length + ": <b>" + esc(GAMES[g] || g) + "</b>" + (d.randomise ? " (order shuffled)" : "")
      + (i < on.length - 1 ? ", then a <b>" + d.between + " s</b> pause" + (d.betting ? " to bet on the next" : "") : "") + "."));
    steps.push("Places pay <b>" + d.points.join(" / ") + "</b> coins" + (d.other ? ", then " + d.other : "") + "."
      + (d.betting ? " A right bet pays <b>x" + d.payout + "</b> (x" + d.teamPayout + " in a team game)." : ""));
    if (d.stars) steps.push("Stars cost <b>" + [0, 1, 2].map((n) => d.starCost + d.starStep * n).join(", ") + "...</b> coins. The most stars win; coins break a tie.");
    else steps.push("Whoever ends with the most coins wins.");
    steps.push("One leaderboard and podium. Each player takes home the coins they ended with, plus the rewards.");
    $("steps").innerHTML = steps.map((s) => "<li>" + s + "</li>").join("");
    const warn = [];
    if (!on.length) warn.push("No game is in sessions: Party Games can't start.");
    if (d.max < d.min) warn.push("Most players is below players to start: it will be raised to " + d.min + ".");
    if (d.betting && d.startCoins === 0 && d.betFirst > 0) warn.push("With 0 starting coins nobody can bet on the first game.");
    if (d.betting && d.between < 8) warn.push("A pause under 8 seconds leaves little time to bet.");
    $("warn").textContent = warn.join(" ");
    $("out").textContent = write(d);
  }
  function render() { renderGames(); renderPoints(); renderRewards(); renderFields(); renderOut(); }

  document.addEventListener("input", (e) => {
    const el = e.target;
    if (el.dataset.k) {
      const k = el.dataset.k;
      if (el.type === "checkbox") d[k] = el.checked;
      else if (el.tagName === "SELECT") d[k] = el.value;
      else if (el.step && el.step !== "1" && el.step !== "") d[k] = num(el.value, Number(el.min), Number(el.max), d[k]);
      else d[k] = int(el.value, Number(el.min), Number(el.max), d[k]);
    } else if (el.dataset.point !== undefined) {
      d.points[Number(el.dataset.point)] = int(el.value, 0, 100000, 0);
    } else if (el.dataset.reward) {
      const [key, what] = el.dataset.reward.split(".");
      d.rewards[key][what] = int(el.value, 0, 1e9, 0);
    } else if (el.dataset.game) {
      d.disabled = d.disabled.filter((g) => g !== el.dataset.game);
      if (!el.checked) d.disabled.push(el.dataset.game);
      renderGames();
    } else return;
    renderOut();
  });
  document.addEventListener("click", (e) => {
    const b = e.target.closest("button");
    if (!b) return;
    const swap = (i, j) => { const t = d.order[i]; d.order[i] = d.order[j]; d.order[j] = t; renderGames(); renderOut(); };
    if (b.dataset.up !== undefined) swap(Number(b.dataset.up), Number(b.dataset.up) - 1);
    else if (b.dataset.down !== undefined) swap(Number(b.dataset.down), Number(b.dataset.down) + 1);
    else if (b.id === "addPoint") { d.points.push(Math.max(0, (d.points[d.points.length - 1] || 1) - 1)); renderPoints(); renderOut(); }
    else if (b.id === "delPoint") { d.points.pop(); renderPoints(); renderOut(); }
  });

  function load(text, from) {
    try { d = read(text); render(); S.toast("Loaded " + from + "."); }
    catch (err) { S.toast(err.message || String(err), "bad"); }
  }
  $("reset").onclick = () => { d = DEFAULTS(); render(); S.toast("Back to the plugin's defaults."); };
  $("importFile").onclick = () => $("file").click();
  $("file").onchange = (e) => { const f = e.target.files[0]; if (f) f.text().then((t) => load(t, f.name)); e.target.value = ""; };
  $("pasteYaml").onclick = async () => {
    let text = "";
    try { text = await navigator.clipboard.readText(); } catch (err) { text = window.prompt("Paste your party.yml here:") || ""; }
    if (text.trim()) load(text, "the pasted YAML");
  };
  $("copyYaml").onclick = async () => {
    try { await navigator.clipboard.writeText(write(d)); S.toast("Copied party.yml."); }
    catch (err) { S.toast("Couldn't copy: select the text on the right and copy it.", "bad"); }
  };
  $("download").onclick = () => {
    const a = document.createElement("a");
    a.href = URL.createObjectURL(new Blob([write(d)], { type: "text/yaml" }));
    a.download = "party.yml";
    a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 2000);
  };
  window.addEventListener("dragover", (e) => e.preventDefault());
  window.addEventListener("drop", (e) => { e.preventDefault(); const f = e.dataTransfer && e.dataTransfer.files[0]; if (f) f.text().then((t) => load(t, f.name)); });

  // For the checks: the same reading and writing the page uses.
  window.PartyGamesStudio = { read, write, defaults: DEFAULTS };
  render();
})();
