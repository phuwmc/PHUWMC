// The games added with Party Games, each played on its own by bots on the CI server (the tests' own switch for
// that is on here), in a small arena built for it. One scenario per game: it starts, its own rule works, it ends
// with the right winner, and the arena is free again.
//   node games-bot.js <out.json> <server dir>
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
        try { bot.boardSeen.push(JSON.stringify(data).slice(0, 600)); } catch (e) { /* not text */ }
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

const dir = SERVER + "/plugins/PHUWMC/";
const P = (x, y, z, pad) => `${pad}world: pofarena\n${pad}x: ${x}\n${pad}y: ${y}\n${pad}z: ${z}\n${pad}yaw: 0.0\n${pad}pitch: 0.0\n`;
// An arena file: its box, and its groups of points ({spawn: [[x, y, z], ...], ...}).
function arenaFile(name, game, c1, c2, groups) {
  let yml = `game: ${game}\nenabled: false\ncorner1:\n` + P(c1[0], c1[1], c1[2], "  ") + "corner2:\n" + P(c2[0], c2[1], c2[2], "  ") + "points:\n";
  for (const [group, points] of Object.entries(groups)) {
    yml += `  ${group}:\n`;
    points.forEach((pt, i) => { yml += `    '${i + 1}':\n` + P(pt[0], pt[1], pt[2], "      "); });
  }
  fs.writeFileSync(dir + "minigames/arenas/" + name + ".yml", yml);
}
const effects = async (name) => plain(await rcon("data get entity " + name + " active_effects"));
const everyone = (names, re, ms) => Promise.all(names.map((n) => waitNew(n, re, ms)));

// ---- Tag: a stone floor, three players, 6 seconds to tag ----
async function tag(s, bots) {
  const [a, b, c] = ["Tad", "Tov", "Tip"];
  await rcon(W + "forceload add 688 -16 735 15");
  await sleep(1500);
  await rcon(W + "fill 700 64 -8 720 64 8 minecraft:stone");
  arenaFile("Chase", "tag", [698.0, 60.0, -10.0], [722.0, 80.0, 10.0], { spawn: [[704.5, 65.0, 0.5], [710.5, 65.0, 0.5], [716.5, 65.0, 0.5]] });
  fs.writeFileSync(dir + "tag.yml", "start-countdown-seconds: 3\ntag-seconds: 6\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Chase"));
  for (const n of [a, b, c]) { mark(n); }
  for (const bot of bots) { bot.chat("/join tag"); await sleep(500); }
  s.starting = await waitNew(a, /Tag: 3 players\. Whoever is IT glows/, 25000);
  s.go = await waitNew(a, /GO! Whoever is IT glows and has 6 seconds/, 15000);
  s.itLine = await waitNew(a, /(Tad|Tov|Tip) is IT! They have 6 seconds/, 4000);
  const itOf = () => { const m = heard(a, /is IT!/).slice(-1)[0] || ""; const x = /tagged (\w+): /.exec(m) || /⚑ (\w+) is IT!/.exec(m); return x ? x[1] : null; };
  const first = itOf();
  s.first = first;
  const other = [a, b, c].find((n) => n !== first);
  s.glow = await rcon("data get entity " + first + " Glowing");
  s.glowOther = await rcon("data get entity " + other + " Glowing");
  s.speedIt = await effects(first);
  s.speedOther = await effects(other);
  s.bow = await rcon("clear " + other + " minecraft:bow 0");
  s.board = board(bots[0]).slice(-700);
  // Someone who isn't IT hits: nothing happens. The player who is IT hits: the other one is IT, with a fresh 6 seconds.
  await rcon("damage " + first + " 4 minecraft:player_attack by " + other);
  await sleep(700);
  s.stillIt = itOf() === first;
  s.health = await rcon("data get entity " + first + " Health");
  await rcon("damage " + other + " 4 minecraft:player_attack by " + first);
  s.tagged = await waitNew(a, new RegExp(first + " tagged " + other + ": " + other + " is IT!"), 4000);
  await sleep(500);
  s.glowAfter = (await rcon("data get entity " + first + " Glowing")) + " / " + (await rcon("data get entity " + other + " Glowing"));
  // Nobody is tagged again: the player who is IT runs out of time and is out; someone else is IT; and again, until one is left.
  s.out1 = await waitNew(a, new RegExp(other + " is out\\. \\(2 left\\)"), 12000);
  s.mode1 = await rcon("data get entity " + other + " playerGameType");
  s.nextIt = await waitNew(a, /is IT! They have 6 seconds/, 4000);
  s.winner = await waitNew(a, /★ (Tad|Tov|Tip) wins Tag!/, 15000);
  s.winnerLine = heard(a, /wins Tag/).slice(-1)[0] || null;
  await sleep(12000);
  s.arena = plain(await rcon("minigames arenas"));
  s.top = plain(await rcon("minigames top wins tag"));
  s.glowEnd = (await rcon("data get entity Tad Glowing")) + (await rcon("data get entity Tov Glowing")) + (await rcon("data get entity Tip Glowing"));
}

// ---- Block Party: a 12 x 12 floor, two players, four colours ----
async function blockparty(s, bots) {
  const [a, b] = ["Bly", "Bex"];
  await rcon(W + "forceload add 784 -16 831 15");
  await sleep(1500);
  await rcon(W + "fill 800 64 -6 811 64 5 minecraft:stone");
  arenaFile("Disco", "blockparty", [796.0, 58.0, -10.0], [815.0, 80.0, 9.0], { floor: [[800.5, 65.0, -5.5], [811.5, 65.0, 5.5]] });
  fs.writeFileSync(dir + "blockparty.yml", "start-countdown-seconds: 3\nmax-seconds: 150\npatch-size: 2\ngap-seconds: 4\n"
    + "palette: [RED_CONCRETE, BLUE_CONCRETE, LIME_CONCRETE, YELLOW_CONCRETE]\nfind-seconds:\n  first: 4\n  shorter-by: 1\n  every-rounds: 1\n  least: 2\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Disco"));
  for (const n of [a, b]) { mark(n); }
  for (const bot of bots) { bot.chat("/join blockparty"); await sleep(500); }
  s.starting = await waitNew(a, /Block Party: 2 players\. Stand on the block in your hotbar/, 25000);
  s.round1 = await waitNew(a, /Round 1: stand on (Red|Blue|Lime|Yellow) Concrete!/, 15000);
  const line = heard(a, /Round 1: stand on/).slice(-1)[0] || "";
  const m = /stand on (\w+) Concrete/.exec(line);
  const block = m ? m[1].toLowerCase() + "_concrete" : "red_concrete";
  s.block = block;
  await sleep(600);
  s.hotbar = await rcon("clear " + a + " minecraft:" + block + " 0");
  s.slot = await rcon("data get entity " + a + " SelectedItemSlot");
  s.board = board(bots[0]).slice(-700);
  // The floor is painted with the palette's colours, and the round's block is on it.
  const sample = [];
  for (let x = 800; x <= 811; x += 3) for (let z = -6; z <= 5; z += 3) sample.push([x, z]);
  const kinds = new Set();
  for (const [x, z] of sample) {
    for (const k of ["red", "blue", "lime", "yellow"]) {
      if ((await rcon(IF + `${x} 64 ${z} minecraft:${k}_concrete`)).includes("passed")) { kinds.add(k); break; }
    }
  }
  s.colours = [...kinds];
  // When the time is up, everything but the round's block is gone.
  await sleep(4200);
  let wrong = 0, air = 0;
  for (const [x, z] of sample) {
    const isAir = (await rcon(IF + `${x} 64 ${z} minecraft:air`)).includes("passed");
    const isTarget = (await rcon(IF + `${x} 64 ${z} minecraft:${block}`)).includes("passed");
    if (isAir) air++; else if (!isTarget) wrong++;
  }
  s.gone = { air, wrong, of: sample.length };
  // Nothing takes health away; a punch only pushes.
  await rcon("damage " + a + " 4 minecraft:player_attack by " + b);
  await sleep(400);
  s.health = await rcon("data get entity " + a + " Health");
  // The bots never move: each round whoever isn't on the round's block is out, until one is left.
  s.out = await waitNew(a, /(Bly|Bex) fell\. \(1 left\)/, 120000);
  s.winner = await waitNew(a, /★ (Bly|Bex) wins Block Party!/, 5000);
  s.rounds = heard(a, /Round \d+: stand on/).length;
  s.faster = heard(a, /Round 3: stand on .*\(2s\)/).length > 0 || s.rounds < 3;
  await sleep(12000);
  s.arena = plain(await rcon("minigames arenas"));
  s.floorBack = (await rcon(IF + "800 64 -6 minecraft:stone")) + " / " + (await rcon(IF + "811 64 5 minecraft:stone"));
}

(async () => {
  const bots = [];
  try {
    const run = async (name, names, fn) => {
      const s = (result.steps[name] = {});
      const mine = [];
      try {
        for (const n of names) { const b = await join(n); mine.push(b); bots.push(b); }
        await sleep(2500);
        await fn(s, mine);
      } catch (e) {
        s.error = String(e && e.stack || e);
        result.errors.push(name + ": " + s.error);
      }
      for (const b of mine) { try { b.chat("/leave"); } catch (e) { /* gone */ } }
      await sleep(1500);
      for (const b of mine) { try { b.quit(); } catch (e) { /* gone */ } }
      await sleep(1500);
    };
    await run("tag", ["Tad", "Tov", "Tip"], tag);
    await run("blockparty", ["Bly", "Bex"], blockparty);
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  finish(bots);
})();
setTimeout(() => { result.errors.push("timed out"); finish([]); }, 900000);
