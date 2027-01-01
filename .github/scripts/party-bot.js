// A whole Nano Games session, played by bots on the CI server (after the other game bots made an arena for each game).
//   node party-bot.js <out.json> <server dir>
// Two players queue (one through the old /join <game>), bet in the BET menu, and play all five games back to back:
// no hub and no podium in between, coins for each place, bets paid, a star bought, one player disconnecting and
// coming back with their score, then one final leaderboard, podium and payout. A third player waits for the next
// session, which an admin then skips a game of and stops.
const mineflayer = require("mineflayer");
const fs = require("fs");
const net = require("net");

const OUT = process.argv[2];
const SERVER = process.argv[3];
const result = { errors: [], chat: {}, steps: {} };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function rcon(command) {
  return new Promise((resolve) => {
    const sock = net.connect(25576, "127.0.0.1");
    const packet = (id, type, body) => {
      const b = Buffer.from(body, "utf8");
      const buf = Buffer.alloc(14 + b.length);
      buf.writeInt32LE(10 + b.length, 0);
      buf.writeInt32LE(id, 4);
      buf.writeInt32LE(type, 8);
      b.copy(buf, 12);
      return buf;
    };
    let got = Buffer.alloc(0), authed = false;
    const done = (v) => {
      try { sock.destroy(); } catch (e) { /* already closed */ }
      resolve(v == null ? "" : String(v).replace(/§./g, ""));
    };
    setTimeout(() => done(""), 8000);
    sock.on("connect", () => sock.write(packet(1, 3, "bottest")));
    sock.on("data", (d) => {
      got = Buffer.concat([got, d]);
      while (got.length >= 4 && got.length >= got.readInt32LE(0) + 4) {
        const len = got.readInt32LE(0), id = got.readInt32LE(4);
        const body = got.slice(12, 4 + len - 2).toString("utf8");
        got = got.slice(4 + len);
        if (!authed) {
          if (id === -1) return done("");
          authed = true;
          sock.write(packet(2, 2, command));
        } else return done(body);
      }
    });
    sock.on("error", (e) => { result.errors.push("rcon: " + e.message); done(""); });
  });
}

function count(part) {
  return result.messages.filter((m) => m.includes(part)).length;
}

async function waitFor(part, extra, ms) {
  const before = count(part);
  const deadline = Date.now() + ms;
  while (Date.now() < deadline && count(part) < before + extra) await sleep(200);
  return count(part) >= before + extra;
}



function finish(bots) {
  try { fs.writeFileSync(OUT, JSON.stringify(result, null, 2)); } catch (e) { /* the shell reports a missing file */ }
  for (const b of bots) { try { b.quit(); } catch (e) { /* already gone */ } }
  setTimeout(() => process.exit(0), 300);
}

function join(name) {
  result.chat[name] = result.chat[name] || [];
  return new Promise((resolve) => {
    const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: name, auth: "offline",
      version: process.env.BOT_VERSION || "1.21.4", hideErrors: false });
    bot.on("messagestr", (m) => result.chat[name].push(m));
    bot.on("error", (e) => result.errors.push(name + ": " + e.message));
    bot.on("kicked", (r) => result.errors.push(name + " kicked " + (typeof r === "string" ? r : JSON.stringify(r))));
    bot.once("login", () => { bot.physicsEnabled = false; });
    // A real client tells the server when a world has finished loading; until then the player
    // can't be hurt. The bot says so after every world change.
    const loaded = () => setTimeout(() => { try { bot._client.write("player_loaded", {}); } catch (e) { result.loadedErrors = (result.loadedErrors || 0) + 1; } }, 400);
    bot.on("respawn", loaded);
    bot.on("spawn", loaded);
    // The bot never walks, so its own movement packets are dropped, except the one a client
    // must send right after the server places it (that is what completes a teleport).
    let placedAt = 0;
    bot._client.on("position", () => { placedAt = Date.now(); });
    const write = bot._client.write.bind(bot._client);
    bot._client.write = (n, data) => {
      if (n === "position" || n === "look" || n === "flying") return;
      if (n === "position_look" && Date.now() - placedAt > 250) return;
      write(n, data);
    };
    // The sidebar as sent: objective titles, scores and the teams that carry the lines.
    bot.boardSeen = [];
    bot._client.on("packet", (data, meta) => {
      if (meta.name.startsWith("scoreboard") || meta.name === "teams") {
        try { bot.boardSeen.push(JSON.stringify(data).slice(0, 3000)); } catch (e) { /* not text */ }
      }
    });
    bot.once("spawn", () => resolve(bot));
    setTimeout(() => resolve(bot), 20000);
  });
}

const items = (b) => b.inventory.items().map((i) => i.name + "x" + i.count).sort().join(",");
const pos = (b) => (b.entity ? { x: +b.entity.position.x.toFixed(1), y: +b.entity.position.y.toFixed(1), z: +b.entity.position.z.toFixed(1) } : null);
async function waitChat(name, re, ms) {
  const until = Date.now() + ms;
  while (Date.now() < until) {
    if (result.chat[name].some((m) => re.test(m))) return true;
    await sleep(200);
  }
  return false;
}
const MAIN = "world";
const W = "execute in minecraft:pofarena run ";
const IF = "execute in minecraft:pofarena if block ";
// Where the server has a player (a bot with physics off doesn't track its own position across worlds).
async function where(name) {
  const r = await rcon("data get entity " + name + " Pos");
  const m = /\[(-?[\d.]+)d?, (-?[\d.]+)d?, (-?[\d.]+)d?\]/.exec(r);
  return m ? { x: +(+m[1]).toFixed(1), y: +(+m[2]).toFixed(1), z: +(+m[3]).toFixed(1) } : null;
}

const plain = (t) => (t || "").replace(/§./g, "");
function nextWindow(bot, ms = 5000) {
  return new Promise((resolve) => {
    const t = setTimeout(() => resolve(null), ms);
    bot.once("windowOpen", (w) => { clearTimeout(t); setTimeout(() => resolve(w), 700); });
  });
}
const itemText = (it) => { try { const j = JSON.stringify(it.components || it.nbt || ""); const m = /custom_name.*?"text":\{"type":"string","value":"([^"]*)"/.exec(j); return (m ? m[1] : "?") + " (" + it.name + ")"; } catch (e) { return it.name; } };

const board = (b) => { const t = b.boardSeen.join(" ").replace(/§./g, ""); return (t.match(/"(?:text|value)":"[^"]{2,}"/g) || []).join(" ").slice(-2500); };
// Chat heard after a mark, so a line from an earlier game doesn't count for a later one.
const marks = {};
const mark = (name) => { marks[name] = result.chat[name].length; };
async function waitNew(name, re, ms) {
  const until = Date.now() + ms;
  while (Date.now() < until) {
    if (result.chat[name].slice(marks[name] || 0).some((m) => re.test(m))) return true;
    await sleep(200);
  }
  return false;
}
const heard = (name, re) => result.chat[name].filter((m) => re.test(m));

(async () => {
  const bots = [];
  try {
    const s = result.steps;
    const dir = SERVER + "/plugins/PHUWMC/";
    // Short games: Turf Wars with one life (one kill ends it), Capture the Wool for its shortest time (60 s).
    fs.writeFileSync(dir + "turfwars.yml", "start-countdown-seconds: 2\nbuild:\n  first-seconds: 5\n  later-seconds: 5\ncombat-seconds: 60\nlives: 1\n");
    fs.writeFileSync(dir + "ctw.yml", "start-countdown-seconds: 2\nmax-seconds: 60\nrespawn-protection-seconds: 0\ntime-up-tie: draw\n");
    // This whole session is watched as players have it: out of a game, a player is a ghost with real items
    // (the test server has that off, so the older scenes can read spectator mode).
    const ghostSwitch = (on) => {
      const f = dir + "minigames.yml";
      fs.writeFileSync(f, fs.readFileSync(f, "utf8").replace(/\n  ghosts: (true|false)/, "\n  ghosts: " + on));
    };
    ghostSwitch(true);
    fs.writeFileSync(dir + "party.yml", "enabled: true\ngames:\n  order: [sumo, pillars, turfwars, ctw, buildbattle]\n  disabled: []\n  randomise: false\n  per-session: 0\n"
      + "players:\n  min: 2\n  countdown-seconds: 5\n  full-countdown-seconds: 3\nbetween-games:\n  seconds: 12\n"
      + "leaving:\n  wait-seconds: 40\n  end-when-one-left: false\ncoins:\n  starting: 10\nscoring:\n  rank-by: coins\nbetting:\n  enabled: true\n  type: each-game\n  open-menu: true\n  seconds-before-first-game: 16\n  coins: session\nscoreboard:\n  max-lines: 15\n");
    // (scoring: results-shown is left at 3: this session has two players.)
    // The Nano Games lobby and its results area with three pedestals, in the main world.
    const R = (x, z, pad) => `${pad}world: ${MAIN}\n${pad}x: ${x}\n${pad}y: -60.0\n${pad}z: ${z}\n${pad}yaw: 180.0\n${pad}pitch: 0.0\n`;
    const locFile = dir + "minigames/locations.yml";
    let loc = fs.existsSync(locFile) ? fs.readFileSync(locFile, "utf8") : "";
    const partyResults = "  party:\n    arrive:\n" + R(60.5, 60.5, "      ") + "    first:\n" + R(60.5, 64.5, "      ")
      + "    second:\n" + R(58.5, 64.5, "      ") + "    third:\n" + R(62.5, 64.5, "      ");
    loc = /^results:/m.test(loc) ? loc.replace(/^results:\n/m, "results:\n" + partyResults) : loc + "results:\n" + partyResults;
    const partyWaiting = "  party:\n" + R(80.5, 80.5, "    ");
    loc = /^waiting:/m.test(loc) ? loc.replace(/^waiting:\n/m, "waiting:\n" + partyWaiting) : loc + "waiting:\n" + partyWaiting;
    fs.writeFileSync(locFile, loc);
    s.reload = plain(await rcon("minigames reload"));
    s.status = plain(await rcon("game status"));
    s.arenasBefore = plain(await rcon("minigames arenas"));

    for (const n of ["Pia", "Pax", "Pol"]) bots.push(await join(n));
    let [pia, pax, pol] = bots;
    await sleep(2500);
    await rcon("give Pia minecraft:diamond 3");
    s.coinsBefore = plain(await rcon("coins Pia"));

    // ---- One queue: /game, and the old /join <game> leads to the same place ----
    const windows = { Pia: [], Pax: [] };
    const watch = (bot, name) => bot.on("windowOpen", (w) => {
      let title = "";
      try { title = JSON.stringify(w.title); } catch (e) { title = String(w.title); }
      windows[name].push({ title: title.slice(0, 300), slots: w.slots.map((it, i) => (it ? i + ":" + it.name : null)).filter(Boolean).slice(0, 12) });
    });
    watch(pia, "Pia");
    watch(pax, "Pax");
    pia.chat("/game");
    await sleep(700);
    pol.chat("/join");
    s.joinPlain = await waitChat("Pol", /NG › \[[^\]]+\] Pol joined the game\. 2\//, 5000);
    pol.chat("/leave");
    await sleep(1200);
    pax.chat("/join sumo");
    s.funnel = await waitChat("Pax", /NG › \[[^\]]+\] Pax joined the game\. 2\//, 6000);
    s.lobbyWhere = await where("Pax");
    s.lobbyBoard = board(pax).slice(-600);
    // (A line's coloured parts are sent before its first words, so the number comes before "Current Bet: ".)
    const betLine = (b, what) => new RegExp('"' + what + '"[^]{0,60}Current Bet: ').test(b.boardSeen.join(" ").replace(/§./g, ""));
    await sleep(1200);
    s.betLineZero = betLine(pax, "0");
    s.starting = await waitChat("Pia", /Nano Games is starting: 5 games, 2 players/, 15000);
    s.betsOpen = await waitChat("Pia", /Place your bets! Who wins Sumo\? You have 10 coins/, 4000);
    // A third player arrives while the session is on: in the queue for the next one.
    pol.chat("/game");
    s.queued = await waitChat("Pol", /A session is being played \(game \d of 5\)\. You're in the next one/, 4000);

    // ---- The BET menu opens by itself: Pax clicks Pia's head, then "All in". Pia bets with the command. ----
    await sleep(2500);
    s.betWindow = windows.Pax.slice(-1)[0] || null;
    try {
      const w = pax.currentWindow;
      const headSlot = w ? w.slots.findIndex((it, i) => it && it.name === "player_head" && i < w.inventoryStart) : -1;
      s.betHeadSlot = headSlot;
      if (headSlot >= 0) {
        await pax.clickWindow(headSlot, 0, 0);
        await sleep(1500);
        const w2 = pax.currentWindow;
        s.betAmountWindow = windows.Pax.slice(-1)[0] || null;
        const allSlot = w2 ? w2.slots.findIndex((it, i) => it && it.name === "gold_block" && i < w2.inventoryStart) : -1;
        s.betAllSlot = allSlot;
        if (allSlot >= 0) await pax.clickWindow(allSlot, 0, 0);
      }
    } catch (e) { s.betMenuError = String(e && e.message || e); }
    s.betByMenu = await waitChat("Pax", /10 coins on Pia to win Sumo/, 4000);
    if (!s.betByMenu) pax.chat("/game bet Pia all");
    await sleep(1500);
    s.betLineBet = betLine(pax, "10 on Pia");
    s.betLineSeen = pax.boardSeen.filter((l) => /Current Bet/.test(l)).slice(-2).join(" ").slice(0, 900);
    try { if (pia.currentWindow) pia.closeWindow(pia.currentWindow); } catch (e) { /* none open */ }
    // ---- The bet item: a gold ingot in the middle of the hotbar; a right click opens the BET menu ----
    await sleep(600);
    s.betItem = (pia.inventory.slots[36 + 4] || {}).name || null;
    const ingot = JSON.stringify(pia.inventory.slots[36 + 4] || {});
    s.betItemNamed = /Betting Menu/.test(ingot) && /glint/.test(ingot);
    if (!s.betItemNamed) s.betItemRaw = ingot.slice(0, 900);
    try {
      const before = windows.Pia.length;
      pia.setQuickBarSlot(4);
      await sleep(300);
      pia.activateItem();
      await sleep(1500);
      s.betItemOpens = windows.Pia.length > before;
      if (pia.currentWindow) pia.closeWindow(pia.currentWindow);
    } catch (e) { s.betItemError = String(e && e.message || e); }
    pia.chat("/game bet Pia 5");
    s.betSelf = await waitChat("Pia", /You can't bet on yourself/, 3000);
    pia.chat("/bet Pax 5");
    s.betByCommand = await waitChat("Pia", /5 coins on Pax to win Sumo/, 4000);
    s.betPax = await waitChat("Pax", /10 coins on Pia to win Sumo/, 3000);

    // ---- Game 1: Sumo ----
    const boardFrom = pia.boardSeen.length;
    s.game1 = await waitChat("Pia", /Game 1\/5: Sumo/, 20000);
    s.fight = await waitChat("Pia", /Bare hands only/, 15000);
    await sleep(800);
    await sleep(700);
    s.betItemGone = !pia.inventory.slots.some((it) => it && it.name === "gold_ingot");
    s.where1 = await where("Pia");
    s.board1 = (pia.boardSeen.slice(boardFrom).filter((l) => l.includes("itemName")).join(" ").replace(/§./g, "").match(/"(?:text|value)":"[^"]{2,}"/g) || []).join(" ").slice(0, 6000);
    pax.chat("/game bet Pia 1");
    s.betsClosed = await waitChat("Pax", /Bets are closed/, 3000);
    mark("Pia"); mark("Pax");
    await rcon("damage Pax 1000 minecraft:out_of_world");
    s.points1 = await waitNew("Pia", /Sumo: 1st place, \+10 coins/, 6000);
    s.points1Pax = await waitNew("Pax", /Sumo: 2nd place, \+7 coins/, 3000);
    s.betWon = await waitNew("Pax", /Your bet on Pia won: \+20 coins\. You have 27/, 3000);
    s.betLost = await waitNew("Pia", /Your bet of 5 coins on Pax lost/, 3000);
    s.next1 = await waitNew("Pia", /Next game: Pillars of Fortune!/, 3000);
    // The BET menu opens again in the pause, in the arena, for the next game (Pia was alive, Pax was out and watching).
    const before = { Pia: windows.Pia.length, Pax: windows.Pax.length };
    await sleep(4000);
    s.betWindow2 = { Pia: (windows.Pia.slice(before.Pia).slice(-1)[0] || {}).title || null, Pax: (windows.Pax.slice(before.Pax).slice(-1)[0] || {}).title || null };
    s.paxMode = await rcon("data get entity Pax playerGameType");
    // Pax was knocked out: he is a ghost, with the player list, the bet ingot (bets are open) and the bed.
    const slotName = (bot, i) => (bot.inventory.slots[36 + i] || {}).name || null;
    s.paxGhost = { items: [slotName(pax, 0), slotName(pax, 4), slotName(pax, 8)],
      invulnerable: plain(await rcon("data get entity Pax Invulnerable")).trim().slice(-2),
      mayfly: plain(await rcon("data get entity Pax abilities.mayfly")).trim().slice(-2),
      piaSeesPax: !!(pia.players.Pax && pia.players.Pax.entity), inTab: !!pia.players.Pax };
    try {
      const w = pia.currentWindow;
      const headSlot = w ? w.slots.findIndex((it, i) => it && it.name === "player_head" && i < w.inventoryStart) : -1;
      if (headSlot >= 0) {
        await pia.clickWindow(headSlot, 0, 0);
        await sleep(1200);
        const w2 = pia.currentWindow;
        const some = w2 ? w2.slots.findIndex((it, i) => it && it.name === "gold_nugget" && i < w2.inventoryStart) : -1;
        if (some >= 0) await pia.clickWindow(some, 0, 0);
      }
    } catch (e) { s.betMenu2Error = String(e && e.message || e); }
    s.bet2 = await waitNew("Pia", /coins on Pax to win Pillars of Fortune/, 3000);
    s.star = await waitNew("Pia", /★ \+1 star for winning Sumo\. You have ★ 1 this session/, 500);
    s.starPax = heard("Pax", /\+1 star/).length;
    s.scores1 = plain(await rcon("scores"));
    // No podium and no trip to the hub between games.
    s.noPodium1 = await rcon("execute if entity @e[type=minecraft:mannequin,tag=phuwmc_podium]");

    // ---- Game 2: Pillars of Fortune, straight from the Sumo ring. Pax disconnects in it and comes back. ----
    s.game2 = await waitNew("Pia", /Game 2\/5: Pillars of Fortune/, 15000);
    await sleep(2500);
    // In the next game Pax plays again: no longer a ghost.
    s.paxBack = { invulnerable: plain(await rcon("data get entity Pax Invulnerable")).trim().slice(-2),
      ghostItems: pax.inventory.slots.some((it) => it && (it.name === "compass" || it.name === "red_bed")),
      piaSeesPax: !!(pia.players.Pax && pia.players.Pax.entity) };
    await sleep(1500);
    s.where2 = await where("Pia");
    s.neverHome = heard("Pia", /Back to the lobby|You left the game/).length;
    await sleep(5000);
    mark("Pia");
    try { pax.quit(); } catch (e) { /* already gone */ }
    s.points2 = await waitNew("Pia", /Pillars of Fortune: 1st place, \+10 coins/, 10000);
    s.left = await waitNew("Pia", /Pax left the session/, 3000);
    await sleep(1500);
    pax = await join("Pax");
    bots[1] = pax;
    mark("Pax");
    s.back = await waitNew("Pax", /You're back in Nano Games, in position/, 15000);
    s.scores2 = plain(await rcon("scores"));

    // ---- Game 3: Turf Wars (a team game): one kill takes the other team's only life ----
    s.game3 = await waitNew("Pia", /Game 3\/5: Turf Wars/, 60000);
    s.game3Pax = await waitNew("Pax", /Game 3\/5: Turf Wars/, 3000);
    s.combat = await waitNew("Pia", /Combat!/, 30000);
    await sleep(600);
    mark("Pia"); mark("Pax");
    await rcon("damage Pax 1000 minecraft:player_attack by Pia");
    s.points3 = await waitNew("Pia", /Turf Wars: 1st place, \+10 coins/, 8000);
    s.points3Pax = await waitNew("Pax", /Turf Wars: 2nd place, \+7 coins/, 3000);
    s.line3 = heard("Pia", /Turf Wars: /).slice(-1)[0] || null;

    // ---- Game 4: Capture the Wool, to the end of its time: nobody scores, so both share first place ----
    s.game4 = await waitNew("Pia", /Game 4\/5: Capture the Wool/, 20000);
    mark("Pia"); mark("Pax");
    s.points4 = await waitNew("Pia", /Capture the Wool: 1st place, \+10 coins/, 90000);
    s.points4Pax = await waitNew("Pax", /Capture the Wool: 1st place, \+10 coins/, 3000);

    // ---- Game 5: Build Battle, then the one set of results ----
    s.game5 = await waitNew("Pia", /Game 5\/5: Build Battle/, 20000);
    mark("Pia"); mark("Pax");
    s.points5 = await waitNew("Pia", /Build Battle: \d\w\w place, \+\d+ coins/, 90000);
    s.lastGame = await waitNew("Pia", /That was the last game/, 3000);
    s.results = await waitNew("Pia", /Nano Games FINAL RESULTS/, 20000);
    s.resultsYou = await waitNew("Pia", /You finished \d\w\w of 2 with \d+ coins, \d+ stars?/, 3000);
    s.stars = heard("Pia", /\+1 star for winning/);
    s.paid = await waitNew("Pia", /Nano Games: \+\d+ coins paid into your balance/, 8000);
    s.paidPax = await waitNew("Pax", /Nano Games: \+\d+ coins paid into your balance/, 3000);
    s.resultLines = result.chat.Pia.slice(marks.Pia).filter((m) => /^\s*\d\. |FINAL|You finished|paid into/.test(m)).slice(0, 12);
    await sleep(2500);
    s.whereEnd = await where("Pia");
    s.figures = await rcon("execute if entity @e[type=minecraft:mannequin,tag=phuwmc_podium,x=60,y=-60,z=64,distance=..8]");
    s.first = await rcon("data get entity @e[type=minecraft:mannequin,tag=phuwmc_podium,x=60.5,y=-60,z=64.5,distance=..1,limit=1] CustomName");
    s.diamonds = await rcon("clear Pia minecraft:diamond 0");
    s.modeEnd = await rcon("data get entity Pia playerGameType");
    s.coinsAfter = plain(await rcon("coins Pia"));
    s.paidCount = heard("Pia", /paid into your balance/).length;
    s.perGameRewards = heard("Pia", /Match rewards:/).length;
    s.statusEnd = plain(await rcon("game status"));
    await sleep(8000);
    s.arenasEnd = plain(await rcon("minigames arenas"));
    s.topParty = plain(await rcon("minigames top wins party"));
    s.lifetimeStars = plain(await rcon("minigames top captures party"));
    s.matchTops = plain(await rcon("phuwmc parse coins [%top_coins_match_1_name%=%top_coins_match_1_value%] stars [%top_stars_match_1_name%=%top_stars_match_1_value%] kills [%top_kills_match_1_name%] none [%top_coins_match_9_name%]"));

    // ---- The next session: Pol has been waiting. An admin skips its first game, then stops it. ----
    mark("Pia"); mark("Pol");
    pia.chat("/game");
    s.session2 = await waitNew("Pol", /Nano Games is starting/, 20000);
    await sleep(1500);
    s.skip = plain(await rcon("game skip"));
    s.skipped = await waitNew("Pol", /Sumo is skipped: an admin skipped it/, 4000);
    s.game2b = await waitNew("Pol", /Game 2\/5: Pillars of Fortune/, 25000);
    await sleep(2000);
    s.disable = plain(await rcon("game disable ctw"));
    s.disabledLine = (fs.readFileSync(dir + "party.yml", "utf8").match(/^\s*disabled:.*$/m) || [""])[0].trim();
    s.enable = plain(await rcon("game enable ctw"));
    s.stop = plain(await rcon("game stop"));
    s.stopped = await waitNew("Pol", /An admin stopped the Nano Games session/, 5000);
    await sleep(2500);
    s.whereStopped = await where("Pol");
    s.statusStopped = plain(await rcon("game status"));
    await sleep(7000);
    s.arenasFinal = plain(await rcon("minigames arenas"));
    // ---- A third session with leaving.end-when-one-left on: Pol disconnects in the first game, and Pia goes straight to the results ----
    fs.writeFileSync(dir + "party.yml", "enabled: true\ngames:\n  order: [sumo, pillars]\n  disabled: []\n  randomise: false\n  per-session: 0\n"
      + "players:\n  min: 2\n  countdown-seconds: 5\n  full-countdown-seconds: 3\nbetween-games:\n  seconds: 12\n"
      + "leaving:\n  wait-seconds: 40\n  end-when-one-left: true\ncoins:\n  starting: 10\nscoring:\n  rank-by: coins\nbetting:\n  enabled: false\nvoting:\n  enabled: false\n");
    // calm.yml on for this session (as players have it): moments are titles, chat keeps the results.
    const calmFile = dir + "calm.yml";
    fs.writeFileSync(calmFile, fs.readFileSync(calmFile, "utf8").replace("\nenabled: false", "\nenabled: true"));
    s.reloadCalm = plain(await rcon("phuwmc reload")).slice(0, 200);
    s.reload3 = plain(await rcon("minigames reload"));
    const titles = [];
    const noteTitle = (p) => { try { titles.push(JSON.stringify(p).slice(0, 400)); } catch (e) { /* not text */ } };
    pia._client.on("set_title_text", noteTitle);
    pia._client.on("set_title_subtitle", noteTitle);
    mark("Pia"); mark("Pol");
    const calmFrom = result.chat.Pia.length;
    pia.chat("/game");
    await sleep(500);
    pol.chat("/game");
    s.session3 = await waitNew("Pia", /Nano Games is starting/, 25000);
    const until3 = Date.now() + 40000;
    while (Date.now() < until3 && !titles.some((t) => /FIGHT/.test(t))) await sleep(200);
    s.fight3 = titles.some((t) => /FIGHT/.test(t));
    s.calmFight = s.fight3;
    await sleep(800);
    s.calmRule = titles.some((t) => /Bare hands only/.test(t));
    s.calmTitles = titles.slice(-6);
    s.calmChat = result.chat.Pia.slice(calmFrom).filter((m) => m.trim()).slice(0, 14);
    s.calmChatClean = !result.chat.Pia.slice(calmFrom).some((m) => /Starting in \d|The fight starts in|Bare hands only|Game 1\/\d/.test(m));
    await sleep(700);
    mark("Pia");
    try { pol.quit(); } catch (e) { /* already gone */ }
    s.aloneResults = await waitNew("Pia", /Nano Games FINAL RESULTS/, 8000);
    s.aloneWon = await waitNew("Pia", /Sumo: 1st place/, 1000) || heard("Pia", /Sumo: 1st place/).length > 0;
    s.calmResults = s.aloneResults && heard("Pia", /Sumo: 1st place/).length > 0;
    await sleep(2500);
    s.aloneStatus = plain(await rcon("game status"));
    s.playItem = (pia.inventory.slots[36 + 4] || {}).name || null;
    fs.writeFileSync(calmFile, fs.readFileSync(calmFile, "utf8").replace("\nenabled: true", "\nenabled: false"));
    await rcon("phuwmc reload");
    await sleep(8000);
    ghostSwitch(false);
    // Back as it was for the bots that follow (the tests' own switch for playing one game at a time).
    fs.writeFileSync(dir + "party.yml", "enabled: false\ntesting:\n  single-games: true\n");
    s.off = plain(await rcon("minigames reload"));
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  finish(bots);
})();
setTimeout(() => { result.errors.push("timed out"); finish([]); }, 600000);
