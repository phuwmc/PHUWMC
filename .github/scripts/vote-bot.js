// A short Nano Games session with the settings the plugin ships: one bet on who wins it all, a vote for the next game,
// and Game Mastery. Runs after party-bot.js, in the arenas and the lobby that one left.
//   node vote-bot.js <out.json> <server dir>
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
  const dir = SERVER + "/plugins/PHUWMC/", configFile = dir + "config.yml", masteryFile = dir + "mastery.yml";
  const s = result.steps;
  const swap = (file, from, to) => { const t = fs.readFileSync(file, "utf8"); if (!t.includes(from)) result.errors.push(file + " has no " + from.trim()); fs.writeFileSync(file, t.replace(from, to)); };
  try {
    fs.writeFileSync(dir + "party.yml", "enabled: true\ngames:\n  order: [sumo, pillars, turfwars]\n  disabled: []\n  randomise: false\n  per-session: 2\nplayers:\n  min: 2\n  countdown-seconds: 5\n"
      + "  full-countdown-seconds: 3\nbetween-games:\n  seconds: 14\nscoring:\n  rank-by: coins\nbetting:\n  open-menu: true\n  seconds-before-first-game: 16\nscoreboard:\n  max-lines: 15\n");
    fs.writeFileSync(masteryFile, "points:\n  play: 1\n  win: 3\nlevels: [1, 4]\n");
    swap(configFile, "\n  mastery: false", "\n  mastery: true");
    s.masteryOn = plain(await rcon("phuwmc reload mastery"));
    s.reload = plain(await rcon("minigames reload"));
    for (const n of ["Vic", "Val"]) bots.push(await join(n));
    const [vic, val] = bots;
    await sleep(2500);
    for (const n of ["Vic", "Val"]) await rcon("givecoins " + n + " 150");
    await sleep(1000);
    s.before = [plain(await rcon("coins Vic")), plain(await rcon("coins Val"))];
    const windows = { Vic: [], Val: [] };
    for (const [n, b] of [["Vic", vic], ["Val", val]]) b.on("windowOpen", (w) => setTimeout(() => windows[n].push(JSON.stringify(w.title) + " " + w.slots.slice(0, w.inventoryStart).filter(Boolean).map((it) => JSON.stringify(it)).join("\n")), 300));

    // ---- The bet: both may back Val; she backs herself, with no more than the most ----
    vic.chat("/game"); await sleep(600); val.chat("/game");
    s.starting = await waitChat("Vic", /Nano Games is starting: 2 games, 2 players\. After each game you vote/, 25000);
    s.betsOpen = await waitChat("Vic", /Who wins the whole session\? You can bet up to 100 coins/, 6000);
    await sleep(2500);
    s.betMenu = windows.Vic.slice(-1).map((w) => [/BET/.test(w), /x1\.5/.test(w), /New here/.test(w), (w.match(/player_head/g) || []).length])[0] || null;
    s.betMenuSeen = (windows.Vic.slice(-1)[0] || "").slice(0, 1500);
    vic.chat("/bet Val 40");
    s.bet = await waitChat("Vic", /40 coins on Val to win Nano Games/, 5000);
    val.chat("/bet Val 500");
    s.tooMuch = await waitChat("Val", /Bet between 1 and 100 coins/, 4000);
    val.chat("/bet Val 100");
    s.betSelf = await waitChat("Val", /100 coins on Val to win Nano Games/, 5000);
    await sleep(1500);
    s.staked = [plain(await rcon("coins Vic")), plain(await rcon("coins Val"))];
    s.side = /"40 on Val"[^]{0,60}Current Bet: /.test(vic.boardSeen.join(" ").replace(/§./g, ""));
    for (const b of bots) { try { if (b.currentWindow) b.closeWindow(b.currentWindow); } catch (e) { /* none open */ } }

    // ---- Game 1: Sumo. Val wins it: the vote opens, and she has mastered it ----
    s.game1 = await waitChat("Vic", /Game 1\/2: Sumo/, 30000);
    await waitChat("Vic", /Bare hands only/, 15000);
    await sleep(1200);
    vic.chat("/bet Val 5");
    s.closed = await waitChat("Vic", /Bets are placed before the first game/, 4000);
    mark("Vic"); mark("Val");
    await rcon("damage Vic 1000 minecraft:out_of_world");
    s.vote = await waitNew("Val", /Vote for the next game! \[.+\] \[.+\]/, 8000);
    s.voteLine = heard("Val", /Vote for the next game!/).slice(-1)[0] || "";
    s.mastered = await waitNew("Val", /MASTERED Sumo, level 2! Your tag is now Diamond Sumo/, 6000);
    s.masteredTold = await waitNew("Vic", /Val has mastered Sumo: Diamond Sumo/, 3000);
    s.level = await waitNew("Vic", /MASTERY Sumo level 1 of 2\. 3 points to the next/, 3000);
    for (const until = Date.now() + 5000; Date.now() < until && !/VOTE/.test(windows.Val.slice(-1)[0] || "");) await sleep(200); // it opens 2.5 s after the result
    s.voteMenu = windows.Val.slice(-1).map((w) => [/VOTE/.test(w), /0 votes|0.{0,200}votes/.test(w), !/"minecraft:.*sumo/i.test(w)])[0] || null;
    const slotOf = (b, i) => { const w = b.currentWindow; return w ? w.slots.map((it, at) => (it && at < w.inventoryStart ? at : -1)).filter((at) => at >= 0)[i] : undefined; };
    s.voteItem = [vic, val].map((b) => (b.inventory.slots[36 + 4] || {}).name || null);
    vic.chat("/game next 1");
    s.voted1 = await waitNew("Vic", /You voted for /, 4000);
    await sleep(600);
    const second = slotOf(val, 1);
    if (second !== undefined) await val.clickWindow(second, 0, 0);
    s.votedMenu = await waitNew("Val", /You voted for /, 4000);
    vic.chat("/game next 2"); // changes his mind: the last vote counts
    const choices = (s.voteLine.match(/\[([^\]]+)\]/g) || []).slice(-2).map((t) => t.slice(1, -1));
    s.choices = choices;
    s.won = await waitNew("Vic", /wins the vote \(2 votes\)/, 15000);
    s.game2 = await waitNew("Vic", new RegExp("Game 2/2: " + (choices[1] || "?")), 15000);
    await sleep(1500);
    // (Only lines that change are sent again, so what counts is the last one there was.)
    s.sideLater = /"40 on Val"/.test(vic.boardSeen.filter((l) => /Current Bet/.test(l)).slice(-1)[0] || "");

    // ---- The end: an admin passes over the last game, so Val has won the session and both bets pay ----
    mark("Vic"); mark("Val");
    await rcon("game skip");
    s.results = await waitNew("Vic", /Nano Games FINAL RESULTS/, 15000);
    s.paidVic = await waitNew("Vic", /Your bet on Val won: \+60 coins/, 6000);
    s.paidVal = await waitNew("Val", /Your bet on Val won: \+150 coins/, 6000);
    s.money = result.chat.Vic.concat(result.chat.Val).filter((m) => /bet|coins/i.test(m)).slice(-12);

    // ---- /mastery, and the tag among the tags ----
    await sleep(9000);
    const see = async (b, cmd) => { const w = nextWindow(b); b.chat(cmd); const win = await w; const t = win ? win.slots.slice(0, win.inventoryStart).filter(Boolean).map((it) => JSON.stringify(it)).join("\n") : ""; return [win, t]; };
    let [win, text] = await see(val, "/mastery");
    s.menu = [/1 of \d+ mastered/, /Mastered/, /Diamond Sumo/, /Gold Pillars/].map((re) => re.test(text));
    s.menuSeen = text.slice(0, 1500);
    try { if (win) val.closeWindow(win); } catch (e) { /* closed */ }
    await sleep(500);
    [win, text] = await see(val, "/cosmetics");
    const tags = win ? win.slots.findIndex((it) => it && it.name === "name_tag") : -1;
    if (tags >= 0) {
      const next = nextWindow(val);
      await val.clickWindow(tags, 0, 0);
      win = await next;
      text = win ? win.slots.slice(0, win.inventoryStart).filter(Boolean).map((it) => JSON.stringify(it)).join("\n") : "";
      s.tag = /Diamond Sumo/.test(text) && !/Pillars of Fortune/.test(text);
      const at = win ? win.slots.findIndex((it) => it && JSON.stringify(it).includes("Diamond Sumo")) : -1;
      if (at >= 0) await val.clickWindow(at, 0, 0);
      await sleep(1200);
      // The whole line as sent: the bot's own chat reader leaves out what stands around a message.
      const raw = [];
      vic._client.on("packet", (data, meta) => { if (/chat/.test(meta.name)) { try { raw.push(JSON.stringify(data, (k, v) => (typeof v === "bigint" ? String(v) : v))); } catch (e) { /* not text */ } } });
      val.chat("look at my tag");
      for (const until = Date.now() + 5000; Date.now() < until && !raw.some((l) => /look at my tag/.test(l));) await sleep(200);
      s.wornLine = (raw.find((l) => /look at my tag/.test(l)) || "").slice(0, 900);
      s.worn = /mastery_sumo_diamond/.test(raw.join(" ")) && /Diamond Sumo/.test(raw.join(" "));
    } else { s.tagMenuSeen = text.slice(0, 1200); }
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  try {
    swap(configFile, "\n  mastery: true", "\n  mastery: false");
    s.masteryOff = plain(await rcon("phuwmc reload mastery"));
    fs.writeFileSync(dir + "party.yml", "enabled: false\ntesting:\n  single-games: true\n");
    s.off = plain(await rcon("minigames reload"));
    await sleep(5000);
  } catch (e) { result.errors.push("putting back: " + e); }
  finish(bots);
})();
setTimeout(() => { result.errors.push("timed out"); finish([]); }, 230000);
