// The games added with Nano Games, each played on its own by bots on the CI server (the tests' own switch for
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
  s.speedIt = plain(await rcon("data get entity " + first + ' active_effects[{id:"minecraft:speed"}].amplifier'));
  // Speed I is amplifier 0, which the saved data leaves out: ask whether the effect is there, and not at level II.
  s.speedOther = (await rcon("execute if data entity " + other + ' active_effects[{id:"minecraft:speed"}]')) + " / "
    + (await rcon("execute unless data entity " + other + ' active_effects[{id:"minecraft:speed",amplifier:1b}]'));
  s.snowIt = await rcon("clear " + first + " minecraft:snowball 0");
  s.snowOther = (await rcon("clear " + other + " minecraft:snowball 0")) + " / " + (await rcon("clear " + other + " minecraft:bow 0"));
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
  s.snowAfter = (await rcon("clear " + first + " minecraft:snowball 0")) + " / " + (await rcon("clear " + other + " minecraft:snowball 0"));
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
  s.out = await waitNew(a, /(Bly|Bex) (fell|is out|was knocked out by \w+)\. \(1 left\)/, 120000);
  s.winner = await waitNew(a, /★ (Bly|Bex) wins Block Party!/, 5000);
  s.rounds = heard(a, /Round \d+: stand on/).length;
  s.faster = heard(a, /Round 3: stand on .*\(2s\)/).length > 0 || s.rounds < 3;
  await sleep(12000);
  s.arena = plain(await rcon("minigames arenas"));
  s.floorBack = (await rcon(IF + "800 64 -6 minecraft:stone")) + " / " + (await rcon(IF + "811 64 5 minecraft:stone"));
}

// An arrow from this player, fired by the server (so the test doesn't depend on a bot's aim): a real arrow
// with the player as its owner, flying along x (dx > 0 east) from x y z.
function offlineIds(name) {
  const h = require("crypto").createHash("md5").update("OfflinePlayer:" + name).digest();
  h[6] = (h[6] & 0x0f) | 0x30; h[8] = (h[8] & 0x3f) | 0x80;
  return [0, 4, 8, 12].map((i) => h.readInt32BE(i)).join(",");
}
const shoot = (owner, x, y, z, dx) => rcon(W + `summon minecraft:arrow ${x} ${y} ${z} {Owner:[I;${offlineIds(owner)}],Motion:[${dx}d,0.0d,0.0d],pickup:0b}`);
// Who was told which role, from each player's own chat.
function roleOf(names, re) {
  return names.find((n) => heard(n, re).length > 0) || null;
}
// Right-click a block as a real client does.
function useOn(bot, x, y, z) {
  bot._client.write("block_place", { hand: 0, location: { x, y, z }, direction: 2, cursorX: 0.5, cursorY: 0.5, cursorZ: 0.0,
    insideBlock: false, worldBorderHit: false, sequence: Math.floor(Math.random() * 1000) + 500 });
}
function punchAt(bot, x, y, z) {
  bot._client.write("block_dig", { status: 0, location: { x, y, z }, face: 1, sequence: Math.floor(Math.random() * 1000) + 500 });
  setTimeout(() => { try { bot._client.write("block_dig", { status: 1, location: { x, y, z }, face: 1, sequence: Math.floor(Math.random() * 1000) + 500 }); } catch (e) { /* gone */ } }, 300);
}

// ---- King of the Ladder: a pad, a pillar with the bell on top, three players ----
async function ladder(s, bots) {
  const names = ["Lea", "Lou", "Lin"];
  await rcon(W + "forceload add 864 -16 911 15");
  await sleep(1500);
  await rcon(W + "fill 880 64 -3 890 64 3 minecraft:stone");
  await rcon(W + "fill 885 65 0 885 74 0 minecraft:stone");
  await rcon(W + "fill 884 65 1 884 74 1 minecraft:ladder[facing=south]");
  await rcon(W + "setblock 885 75 0 minecraft:bell[attachment=floor,facing=south]");
  arenaFile("Climb", "ladder", [876.0, 58.0, -8.0], [894.0, 90.0, 8.0], { spawn: [[882.5, 65.0, 2.5], [886.5, 65.0, 2.5], [888.5, 65.0, 2.5]], bell: [[885.5, 75.0, 1.5]] });
  fs.writeFileSync(dir + "ladder.yml", "start-countdown-seconds: 3\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Climb"));
  for (const n of names) { mark(n); }
  for (const bot of bots) { bot.chat("/join ladder"); await sleep(500); }
  s.go = await waitNew("Lea", /GO! Climb the ladder and ring the bell/, 30000);
  await sleep(800);
  s.snowballs = await rcon("clear Lea minecraft:snowball 0");
  s.board = board(bots[0]).slice(-600);
  // From the bottom the bell can't be rung.
  useOn(bots[0], 885, 75, 0);
  await sleep(1200);
  s.farRing = heard("Lea", /rang the bell/).length;
  // A snowball pushes and never hurts; a deadly fall is out.
  await rcon("damage Lou 4 minecraft:thrown by Lin");
  await sleep(400);
  s.healthSnow = await rcon("data get entity Lou Health");
  await rcon("damage Lin 1000 minecraft:fall");
  s.fell = await waitNew("Lea", /Lin is out|Lin fell/, 4000);
  // Up at the bell: ringing it wins.
  await rcon(W + "tp Lea 885.5 75 1.5 facing 885.5 75.5 0.5");
  await sleep(1200);
  useOn(bots[0], 885, 75, 0);
  s.rang = await waitNew("Lea", /Lea rang the bell!/, 4000);
  s.winner = await waitNew("Lea", /★ Lea wins King of the Ladder!/, 4000);
  s.second = heard("Lou", /King of the Ladder/).slice(-3);
  await sleep(12000);
  s.arena = plain(await rcon("minigames arenas"));
}

// ---- Colour Run: a 6 x 6 platform over the void that slides, speeds up and turns ----
async function colourrun(s, bots) {
  const [a, b] = ["Cor", "Cyx"];
  await rcon(W + "forceload add 1424 -16 1471 15");
  await sleep(1500);
  arenaFile("Runway", "colourrun", [1430.0, 58.0, -14.0], [1466.0, 90.0, 14.0], { platform: [[1448.5, 66.0, 0.5]] });
  fs.writeFileSync(dir + "colourrun.yml", "start-countdown-seconds: 3\nstill-seconds: 1\nwarning-seconds: 1\nmax-seconds: 120\n"
    + "speed:\n  start: 3.0\n  top: 6.0\n  ramp-seconds: 4\nturns:\n  shortest-seconds: 1.0\n  longest-seconds: 2.0\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Runway"));
  for (const n of [a, b]) { mark(n); }
  for (const bot of bots) { bot.chat("/join colourrun"); await sleep(500); }
  s.starting = await waitNew(a, /Colour Run: 2 players\. Stay on the platform/, 25000);
  await sleep(500);
  // The platform is built under the "platform" point (its middle), 6 x 6, before anyone lands.
  const corners = [[1445, -3], [1450, -3], [1445, 2], [1450, 2]];
  s.built = 0;
  for (const [x, z] of corners) { if ((await rcon(IF + `${x} 65 ${z} minecraft:lime_concrete`)).includes("passed")) s.built++; }
  s.outside = (await rcon(IF + "1444 65 0 minecraft:lime_concrete")).includes("passed") || (await rcon(IF + "1451 65 0 minecraft:lime_concrete")).includes("passed");
  s.onIt = (await rcon("execute as " + a + " at @s if block ~ ~-1 ~ minecraft:lime_concrete")).includes("passed");
  s.go = await waitNew(a, /GO! Stay on the platform/, 15000);
  await sleep(2000);
  // It has moved: some of the blocks it started on are gone. Looked at more than once, as it can wander back over its start.
  let gone = 0;
  for (let i = 0; i < 8 && !gone; i++) {
    for (const [x, z] of corners) { if ((await rcon(IF + `${x} 65 ${z} minecraft:air`)).includes("passed")) gone++; }
    if (!gone) await sleep(400);
  }
  s.moved = gone;
  // The bots stand still, so the platform leaves them behind: one falls, the other wins.
  s.fell = await waitNew(a, /(Cor|Cyx) (fell|is out)\. \(1 left\)/, 60000);
  s.winner = await waitNew(a, /★ (Cor|Cyx) wins Colour Run!/, 10000);
  await sleep(12000);
  s.arena = plain(await rcon("minigames arenas"));
}

// ---- Territory: paint the white floor; a ring round someone's territory locks them in ----
async function territory(s, bots) {
  const [a, b] = ["Tav", "Tox"];
  await rcon(W + "forceload add 1488 -16 1535 15");
  await sleep(1500);
  await rcon(W + "fill 1496 64 -12 1530 64 12 minecraft:white_concrete");
  arenaFile("Paint", "territory", [1494.0, 58.0, -14.0], [1532.0, 80.0, 14.0], { spawn: [[1502.5, 65.0, -8.5], [1518.5, 65.0, 8.5]] });
  fs.writeFileSync(dir + "territory.yml", "start-countdown-seconds: 3\nmax-seconds: 90\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Paint"));
  for (const n of [a, b]) { mark(n); }
  for (const bot of bots) { bot.chat("/join territory"); await sleep(500); }
  s.go = await waitNew(a, /GO!/, 30000);
  await sleep(1500);
  // Each paints the white block they stand on: Tav (first in) red, Tox blue.
  s.paintedA = (await rcon(IF + "1502 64 -9 minecraft:red_concrete")).includes("passed");
  s.paintedB = (await rcon(IF + "1518 64 8 minecraft:blue_concrete")).includes("passed");
  // Tav walks a ring round Tox's block: x 1516..1520, z 6..10.
  const ring = [];
  for (let x = 1516; x <= 1520; x++) ring.push([x, 6]);
  for (let z = 7; z <= 10; z++) ring.push([1520, z]);
  for (let x = 1519; x >= 1516; x--) ring.push([x, 10]);
  for (let z = 9; z >= 7; z--) ring.push([1516, z]);
  for (const [x, z] of ring) { await rcon(`execute in minecraft:pofarena run tp ${a} ${x}.5 65 ${z}.5`); await sleep(160); }
  s.locked = await waitNew(a, /Tox was locked in by Tav and is out/, 8000);
  s.winner = await waitNew(a, /Tav wins Territory/, 8000);
  s.standings = await waitNew(a, /Top Territories 1\. Tav \d+/, 5000);
  // The pocket is Tav's now, the block Tox stood on included.
  s.captured = (await rcon(IF + "1518 64 8 minecraft:red_concrete")).includes("passed");
  await sleep(12000);
  // Put back to white.
  s.restored = (await rcon(IF + "1518 64 8 minecraft:white_concrete")).includes("passed");
  s.arena = plain(await rcon("minigames arenas"));
}

// ---- Trivia: five blocks, place the one that answers the question ----
async function trivia(s, bots) {
  const Vec3 = require("vec3");
  const [a, b] = ["Qua", "Qix"];
  const [ba, bb] = bots;
  await rcon(W + "forceload add 1552 -16 1599 15");
  await sleep(1500);
  await rcon(W + "fill 1566 64 -8 1586 64 8 minecraft:stone");
  arenaFile("Quiz", "trivia", [1562.0, 58.0, -12.0], [1590.0, 80.0, 12.0], { spawn: [[1572.5, 65.0, 0.5], [1580.5, 65.0, 0.5]] });
  fs.writeFileSync(dir + "trivia.yml", "start-countdown-seconds: 3\nspin-seconds: 0.5\nanswer-seconds: 20\nfastest-answer-seconds: 20\ngap-seconds: 1\n"
    + "questions:\n  - question: \"Which block is crafted from nine diamonds?\"\n    answer: DIAMOND_BLOCK\n    wrong: [STONE, DIRT, SAND, GLASS]\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Quiz"));
  for (const n of [a, b]) { mark(n); }
  for (const bot of bots) { bot.chat("/join trivia"); await sleep(500); }
  s.asked = await waitNew(a, /Round 1: Which block is crafted from nine diamonds\?/, 40000);
  await sleep(1000);
  // Both face the floor in front of them (the server turns a bot's head).
  await rcon(`execute in minecraft:pofarena run tp ${a} 1572.5 65 0.5 0 45`);
  await rcon(`execute in minecraft:pofarena run tp ${b} 1580.5 65 0.5 0 45`);
  await sleep(800);
  const hotbar = (bot) => [2, 3, 4, 5, 6].map((i) => { const it = bot.inventory.slots[36 + i]; return it ? it.name : null; });
  s.handA = hotbar(ba);
  s.handB = hotbar(bb);
  const answer = async (bot, want, at) => {
    const names = hotbar(bot);
    const i = want ? names.indexOf("diamond_block") : names.findIndex((n) => n && n !== "diamond_block");
    if (i < 0) return "no block";
    bot.setQuickBarSlot(2 + i);
    await sleep(400);
    try { await bot.activateBlock(bot.blockAt(at), new Vec3(0, 1, 0)); return "ok"; } catch (e) { return String(e); }
  };
  s.clickA = await answer(ba, true, new Vec3(1572, 64, 1));
  await sleep(600);
  s.clickB = await answer(bb, false, new Vec3(1580, 64, 1));
  s.wrongOut = await waitNew(a, /Qix placed the wrong block and is out/, 8000);
  s.winner = await waitNew(a, /Qua wins Trivia/, 10000);
  // The placed block was only shown to the one who placed it: the world itself never changed.
  s.worldAir = (await rcon(IF + "1572 65 1 minecraft:air")).includes("passed");
  await sleep(12000);
  s.arena = plain(await rcon("minigames arenas"));
}

// ---- TryToDeath: do what the title says (here: stand on magma) or you're out ----
async function trytodeath(s, bots) {
  const [a, b] = ["Dax", "Dun"];
  await rcon(W + "forceload add 1616 -16 1663 15");
  await sleep(1500);
  await rcon(W + "fill 1624 64 -8 1652 64 8 minecraft:stone");
  await rcon(W + "setblock 1645 64 0 minecraft:magma_block");
  arenaFile("Doom", "trytodeath", [1620.0, 58.0, -12.0], [1656.0, 80.0, 12.0], { spawn: [[1630.5, 65.0, 0.5], [1634.5, 65.0, 0.5]] });
  fs.writeFileSync(dir + "trytodeath.yml", "start-countdown-seconds: 3\ngap-seconds: 1\nchallenges:\n  magma:\n    title: MAGMA\n"
    + "    subtitle: Stand on a magma block!\n    seconds: 10\n    touch: [MAGMA_BLOCK]\n    damage: [hot_floor]\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Doom"));
  for (const n of [a, b]) { mark(n); }
  for (const bot of bots) { bot.chat("/join trytodeath"); await sleep(500); }
  s.round = await waitNew(a, /Round 1: MAGMA/, 40000);
  await sleep(1000);
  await rcon(`execute in minecraft:pofarena run tp ${a} 1645.5 65 0.5`);
  s.done = await waitNew(a, /Dax did it/, 6000);
  await sleep(1500);
  // Done players go back to the start.
  const at = plain(await rcon(`execute in minecraft:pofarena run data get entity ${a} Pos`));
  s.back = /1630\.5d?, 65/.test(at);
  s.out = await waitNew(a, /Dun didn't do it in time and is out/, 15000);
  s.winner = await waitNew(a, /Dax wins TryToDeath/, 8000);
  await sleep(12000);
  s.arena = plain(await rcon("minigames arenas"));
}

// ---- Slime Walls: slime walls with holes slide across the platform; touched = pushed off ----
async function slimewalls(s, bots) {
  const [a, b] = ["Sla", "Slo"];
  await rcon(W + "forceload add 1696 -16 1727 15");
  await sleep(1500);
  await rcon(W + "fill 1700 64 -5 1715 64 5 minecraft:stone");
  await rcon(W + "fill 1700 65 -5 1715 70 5 minecraft:air");
  arenaFile("Slimy", "slimewalls", [1700.0, 64.0, -5.0], [1715.0, 70.0, 5.0], { floor: [[1707.5, 65.0, 0.5]] });
  fs.writeFileSync(dir + "slimewalls.yml", "start-countdown-seconds: 3\nmax-seconds: 120\nspeed:\n  start: 2.0\n  growth: 1.5\n  top: 8.0\n"
    + "walls:\n  pause-seconds: 0.5\nholes:\n  start: 1\n  width-start: 1\nevents:\n  every: 0\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Slimy"));
  for (const n of [a, b]) { mark(n); }
  for (const bot of bots) { bot.chat("/join slimewalls"); await sleep(500); }
  s.starting = await waitNew(a, /Slime Walls: 2 players\. Dodge the walls/, 25000);
  s.go = await waitNew(a, /GO!/, 15000);
  // The first wall starts 3 seconds after GO from the west, at 2 blocks a second.
  await sleep(4200);
  s.slime = 0;
  for (let x = 1700; x <= 1706; x++) {
    for (let z = -5; z <= 5; z += 2) {
      if ((await rcon(IF + `${x} 66 ${z} minecraft:slime_block`)).includes("passed")) s.slime++;
    }
  }
  // The bots stand still: sooner or later a wall without a hole where they stand pushes one off.
  s.winner = await waitNew(a, /★ (Sla|Slo) wins Slime Walls!/, 90000);
  await sleep(12000);
  s.wallsGone = (await rcon(`execute in minecraft:pofarena if blocks 1700 65 -5 1715 68 5 1700 75 -5 all`)).includes("passed")
    || !(await rcon(IF + "1707 66 0 minecraft:slime_block")).includes("passed");
  s.arena = plain(await rcon("minigames arenas"));
}

// ---- Snowdown: snowballs only, every hit a point, most hits wins ----
async function snowdown(s, bots) {
  const [a, b] = ["Sno", "Sny"];
  await rcon(W + "forceload add 1760 -16 1807 15");
  await sleep(1500);
  await rcon(W + "fill 1765 64 -6 1800 64 6 minecraft:snow_block");
  arenaFile("Snowy", "snowdown", [1762.0, 58.0, -10.0], [1803.0, 80.0, 10.0], { spawn: [[1770.5, 65.0, 0.5], [1790.5, 65.0, 0.5]] });
  fs.writeFileSync(dir + "snowdown.yml", "start-countdown-seconds: 3\nmax-seconds: 25\nsnowballs:\n  most: 16\n  per-second: 2\ncoins-per-hit: 2\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Snowy"));
  for (const n of [a, b]) { mark(n); }
  for (const bot of bots) { bot.chat("/join snowdown"); await sleep(500); }
  s.starting = await waitNew(a, /Snowdown: 2 players\. Snowballs only/, 25000);
  s.go = await waitNew(a, /GO!/, 15000);
  await sleep(800);
  s.snowballs = plain(await rcon("clear " + a + " minecraft:snowball 0"));
  // Throw three: unlimited snowballs, so the stack is full again straight away.
  for (let i = 0; i < 3; i++) { try { bots[0].activateItem(); } catch (e) { /* gone */ } await sleep(150); }
  await sleep(400);
  s.afterThrows = plain(await rcon("clear " + a + " minecraft:snowball 0"));
  // A punch does nothing.
  await rcon("damage " + b + " 6 minecraft:player_attack by " + a);
  await sleep(400);
  s.punch = plain(await rcon("data get entity " + b + " Health"));
  // Three snowballs from Sno hit Sny: three points (the same player as often as you like).
  for (let i = 0; i < 3; i++) {
    await rcon(W + "tp " + b + " 1780.5 65 0.5");
    await sleep(300);
    await rcon(W + `summon minecraft:snowball 1777.5 66.2 0.5 {Owner:[I;${offlineIds(a)}],Motion:[1.2d,0.0d,0.0d]}`);
    await sleep(900);
  }
  s.health = plain(await rcon("data get entity " + b + " Health"));
  // Sny falls into the void (a teleport out of a match's arena is refused, so the void's own damage): back on the pad, not out.
  await rcon("damage " + b + " 1000 minecraft:out_of_world");
  await sleep(2500);
  s.backOnPad = plain(await rcon(W + "data get entity " + b + " Pos"));
  s.mostHits = await waitNew(a, /Sno hit the most players: 3 hits!/, 35000);
  s.winner = heard(a, /★ Sno wins Snowdown!/).length > 0 || await waitNew(a, /★ Sno wins Snowdown!/, 3000);
  s.board = board(bots[0]).slice(-600);
  await sleep(12000);
  s.arena = plain(await rcon("minigames arenas"));
}

// ---- /star, /mg, and a coin party raining gold ----
async function coinparty(s, bots) {
  const [g] = bots;
  s.starSet = plain(await rcon("star set Gol 7"));
  s.starRemove = plain(await rcon("star remove Gol 2"));
  s.starGive = plain(await rcon("star give Gol 1"));
  s.mg = plain(await rcon("mg arenas"));
  fs.writeFileSync(dir + "coinparty.yml", "seconds: 2\ningots: 6\nradius: 1\nheight: 3\ncoins:\n  min: 40\n  max: 40\n");
  s.reload = plain(await rcon("phuwmc reload coinparty"));
  await rcon("execute in minecraft:overworld run fill 60 119 58 64 119 64 minecraft:stone");
  await rcon("execute in minecraft:overworld run tp Gol 62.5 120 61.5");
  mark("Gol");
  s.give = plain(await rcon("coinparty give Gol 1"));
  s.told = await waitNew("Gol", /Coin parties waiting for you: 1/, 5000);
  const coins = async () => { const m = plain(await rcon("coins Gol")).replace(/,/g, "").match(/(\d+)/); return m ? Number(m[1]) : -1; };
  s.before = await coins();
  mark("Gil");
  g.chat("/coinparty");
  s.started = await waitNew("Gil", /Gol is making it rain gold/, 6000);
  await sleep(7000);
  s.after = await coins();
  s.ingotsLeft = plain(await rcon("execute in minecraft:overworld positioned 62.5 120 61.5 if entity @e[type=item,distance=..12]"));
  mark("Gol");
  g.chat("/coinparty");
  s.noneLeft = await waitNew("Gol", /You don't have a coin party/, 5000);
}

// ---- Sniper Rifles: Red against Blue, one arrow kills, best of three ----
async function sniper(s, bots) {
  const names = ["Sid", "Sam"];
  await rcon(W + "forceload add 944 -16 991 15");
  await sleep(1500);
  await rcon(W + "fill 950 64 -4 980 64 4 minecraft:stone");
  arenaFile("Range", "sniper", [946.0, 58.0, -8.0], [984.0, 80.0, 8.0], { red: [[952.5, 65.0, 0.5]], blue: [[978.5, 65.0, 0.5]] });
  fs.writeFileSync(dir + "sniper.yml", "start-countdown-seconds: 3\nseconds-between-rounds: 2\nshot-cooldown-ticks: 0\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Range"));
  for (const n of names) { mark(n); }
  for (const bot of bots) { bot.chat("/join sniper"); await sleep(500); }
  s.team = await waitNew("Sid", /You're on the (Red|Blue) team/, 30000);
  const red = names.find((n) => heard(n, /You're on the Red team/).length > 0) || "Sid";
  const blue = names.find((n) => n !== red);
  s.red = red;
  s.round1 = await waitNew("Sid", /Round 1!/, 15000);
  await sleep(700);
  s.bow = await rcon("clear " + red + " minecraft:bow 0");
  // A punch does nothing; an arrow from the other team kills.
  await rcon("damage " + blue + " 6 minecraft:player_attack by " + red);
  await sleep(400);
  s.punch = await rcon("data get entity " + blue + " Health");
  await rcon(W + "tp " + blue + " 960.5 65 0.5");
  await sleep(400);
  s.arrow1 = plain(await shoot(red, 956.5, 66.3, 0.5, 3.0));
  s.won1 = await waitNew("Sid", /Red win round 1!/, 5000);
  s.downMode = await rcon("data get entity " + blue + " playerGameType");
  s.round2 = await waitNew("Sid", /Round 2!/, 8000);
  await sleep(1200);
  s.backMode = await rcon("data get entity " + blue + " playerGameType");
  await rcon(W + "tp " + blue + " 960.5 65 0.5");
  await sleep(400);
  await shoot(red, 956.5, 66.3, 0.5, 3.0);
  s.won2 = await waitNew("Sid", /Red win round 2!/, 5000);
  s.matchWon = await waitNew("Sid", /★ Red win Sniper Rifles!/, 5000);
  s.round3 = heard("Sid", /Round 3/).length;
  s.board = board(bots[0]).slice(-600);
  await sleep(12000);
  s.arena = plain(await rcon("minigames arenas"));
}

// ---- Murder Mystery: four players. The Detective shoots an Innocent and dies for it; the other Innocent takes the
// ---- bow; the Murderer kills the first Innocent; the bow's arrow kills the Murderer ----
async function murder(s, bots) {
  const names = ["Mia", "Moe", "Max", "Mel"];
  await rcon(W + "forceload add 1024 -16 1071 15");
  await sleep(1500);
  await rcon(W + "fill 1030 64 -8 1060 64 8 minecraft:stone");
  const spawns = [[1033.5, 65.0, 0.5], [1041.5, 65.0, 0.5], [1049.5, 65.0, 0.5], [1057.5, 65.0, 0.5]];
  arenaFile("Manor", "murder", [1026.0, 58.0, -12.0], [1064.0, 80.0, 12.0], { spawn: spawns, gold: spawns });
  fs.writeFileSync(dir + "murder.yml", "start-countdown-seconds: 3\nmurderer:\n  sword-after-seconds: 2\ndetective:\n  reload-ticks: 0\n"
    + "gold:\n  every-seconds: 1\n  for-a-sword: 2\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Manor"));
  for (const n of names) { mark(n); }
  for (const bot of bots) { bot.chat("/join murder"); await sleep(500); }
  s.go = await waitNew("Mia", /GO! One of you is the Murderer/, 30000);
  const m = roleOf(names, /You are the Murderer/), d = roleOf(names, /You are the Detective/);
  const innocents = names.filter((n) => n !== m && n !== d);
  const [i, j] = innocents;
  s.roles = { m, d, i, j };
  s.onlyOwn = names.every((n) => heard(n, /You are (the Murderer|the Detective|Innocent)/).length === 1);
  s.nameHidden = (await rcon("execute as " + i + " on passengers if entity @s[type=minecraft:text_display]"));
  // The sword comes 2 seconds in; a busy CI server can be a second or two late, so look for up to 8 seconds.
  await sleep(2000);
  for (let t = 0; t < 12; t++) {
    s.sword = await rcon("clear " + m + " minecraft:diamond_sword 0");
    if (/Found 1/.test(s.sword || "")) break;
    await sleep(500);
  }
  s.dbow = await rcon("clear " + d + " minecraft:bow 0");
  // Gold appears at the spawns; an Innocent standing on one picks it up, and 2 buy the Knockback Sword.
  // Gold lands at a random free point each second, so the Innocent's own point can take a while: up to 40 seconds.
  s.knock = await waitNew(i, /You traded 2 gold for a Knockback Sword/, 40000);
  s.murdererGold = await rcon("clear " + m + " minecraft:gold_ingot 0");
  // Nothing but the Murderer's sword hurts: an Innocent punches the Detective.
  await rcon("damage " + d + " 6 minecraft:player_attack by " + j);
  await sleep(300);
  s.punch = await rcon("data get entity " + d + " Health");
  // The Detective shoots an Innocent: the Innocent is unhurt and the Detective dies; the bow drops.
  await rcon(W + `tp ${d} 1036.5 65 4.5`);
  await rcon(W + `tp ${j} 1040.5 65 4.5`);
  await sleep(500);
  await shoot(d, 1037.5, 66.3, 4.5, 3.0);
  s.misfire = await waitNew(i, new RegExp(d + " shot an Innocent and died for it"), 5000);
  s.jHealth = await rcon("data get entity " + j + " Health");
  s.dropped = await waitNew(i, /The Detective's bow has been dropped/, 3000);
  // An Innocent walks onto the bow and picks it up.
  await sleep(1500);
  await rcon(W + `tp ${i} 1045.5 65 -4.5`);
  await rcon(W + `tp @e[type=minecraft:item,nbt={Item:{id:"minecraft:bow"}},limit=1] 1045.5 65.2 -4.5`);
  s.taken = await waitNew(i, /Someone picked up the Detective's bow/, 6000);
  s.ibow = await rcon("clear " + i + " minecraft:bow 0");
  // The Murderer holds the sword and kills the other Innocent in one hit; the message doesn't say who did it.
  const mb = bots[names.indexOf(m)];
  mb.setQuickBarSlot(1);
  await sleep(500);
  await rcon("damage " + j + " 5 minecraft:player_attack by " + m);
  s.killed = await waitNew(i, new RegExp(j + " was killed\\. \\(2 left\\)"), 4000);
  s.secret = heard(i, new RegExp(m)).filter((x) => /killed/.test(x)).length;
  // The bow's arrow kills the Murderer.
  await rcon(W + `tp ${m} 1050.5 65 -4.5`);
  await sleep(400);
  await shoot(i, 1047.5, 66.3, -4.5, 3.0);
  s.murdererDown = await waitNew(i, new RegExp(i + " killed the Murderer, " + m + "!"), 5000);
  s.win = await waitNew(i, /★ The Innocents win! The Murderer was/, 4000);
  await sleep(12000);
  s.arena = plain(await rcon("minigames arenas"));
}

// ---- Hunters vs Runners: one Hunter, one Runner, four possible gold places of which two are used ----
async function hunters(s, bots) {
  const names = ["Hal", "Ray"];
  await rcon(W + "forceload add 1104 -16 1151 15");
  await sleep(1500);
  await rcon(W + "fill 1110 64 -8 1140 64 8 minecraft:stone");
  // Four yellow concrete blocks in the floor mark where gold can be.
  const golds = [[1112.5, 65.0, -6.5], [1138.5, 65.0, -6.5], [1112.5, 65.0, 6.5], [1138.5, 65.0, 6.5]];
  for (const [x, , z] of golds) await rcon(W + `setblock ${Math.floor(x)} 64 ${Math.floor(z)} minecraft:yellow_concrete`);
  // A two-block piece of wall that moves: its two corner blocks are wall points 1 and 2.
  await rcon(W + "fill 1120 65 -5 1120 66 -5 minecraft:stone");
  arenaFile("Maze", "hunters", [1106.0, 58.0, -12.0], [1144.0, 80.0, 12.0], { spawn: [[1125.5, 65.0, 0.5]], wall: [[1120.5, 65.0, -4.5], [1120.5, 66.0, -4.5]] });
  fs.writeFileSync(dir + "hunters.yml", "mode: players\nstart-countdown-seconds: 3\nhead-start-seconds: 3\ngold-blocks: 2\nreveal:\n  every-seconds: 5\n  seconds: 3\n"
    + "moving-walls:\n  open-seconds:\n    min: 3\n    max: 3\n  closed-seconds:\n    min: 2\n    max: 2\n  warning-seconds: 1\ngold-glow:\n  every-seconds: 4\n  seconds: 3\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Maze"));
  for (const n of names) { mark(n); }
  for (const bot of bots) { bot.chat("/join hunters"); await sleep(500); }
  s.go = await waitNew("Hal", /GO! Runners: find the gold blocks/, 30000);
  const h = roleOf(names, /You are the Hunter/), r = names.find((n) => n !== h);
  s.roles = { h, r };
  await sleep(600);
  s.held = plain(await rcon("data get entity " + h + ' active_effects[{id:"minecraft:slowness"}].duration')) + " / "
    + plain(await rcon("data get entity " + h + ' active_effects[{id:"minecraft:blindness"}].duration'));
  s.kit = (await rcon("clear " + h + " minecraft:diamond_sword 0")) + " / " + (await rcon("clear " + h + " minecraft:iron_chestplate 0"));
  const placed = [], covered = [];
  for (const [x, y, z] of golds) {
    if ((await rcon(IF + `${Math.floor(x)} ${y} ${Math.floor(z)} minecraft:gold_block`)).includes("passed")) placed.push([Math.floor(x), y, Math.floor(z)]);
    if ((await rcon(IF + `${Math.floor(x)} ${y} ${Math.floor(z)} minecraft:stone`)).includes("passed")) covered.push([Math.floor(x), y, Math.floor(z)]);
  }
  s.placed = placed;
  s.covered = covered;
  // Every 4 seconds (test setting) the two gold blocks glow: an outline on each.
  s.goldGlow = "";
  s.glowSeen = [];
  for (let i = 0; i < 28 && !/count: 2/i.test(s.goldGlow); i++) {
    s.goldGlow = plain(await rcon("execute in minecraft:pofarena if entity @e[tag=phuwmc_gold_glow]"));
    s.glowSeen.push((s.goldGlow.match(/count: (\d+)/i) || [0, 0])[1]);
    await sleep(250);
  }
  // The moving wall opens (both blocks gone), then shuts again as it was built.
  const wallIs = async (what) => (await rcon(IF + "1120 65 -5 minecraft:" + what)).includes("passed") && (await rcon(IF + "1120 66 -5 minecraft:" + what)).includes("passed");
  const until = async (what, ms) => { const end = Date.now() + ms; while (Date.now() < end) { if (await wallIs(what)) return true; await sleep(250); } return false; };
  s.wallOpen = await until("air", 9000);
  s.wallShut = await until("stone", 9000);
  // The Runner can't hurt the Hunter.
  await rcon("damage " + h + " 6 minecraft:player_attack by " + r);
  await sleep(300);
  s.runnerHit = await rcon("data get entity " + h + " Health");
  // The Runner finds one gold block (walks up and clicks it).
  const rb = bots[names.indexOf(r)];
  if (placed[0]) {
    await rcon(W + `tp ${r} ${placed[0][0] + 0.5} 65 ${placed[0][2] + 1.5}`);
    await sleep(800);
    punchAt(rb, placed[0][0], 65, placed[0][2]);
  }
  s.found = await waitNew(r, /found a gold block! \(1\/2\)/, 4000);
  s.goneBlock = placed[0] ? await rcon(IF + `${placed[0][0]} 65 ${placed[0][2]} minecraft:stone`) : "";
  // The Runners glow every so often.
  mark(r);
  s.glow = await waitNew(r, /The Runners are glowing/, 9000);
  await sleep(300);
  s.glowEffect = await effects(r);
  // The Hunter catches the last Runner: the Hunter wins.
  await rcon("damage " + r + " 2 minecraft:player_attack by " + h);
  s.caught = await waitNew(h, /★ The Hunter wins!/, 5000);
  await sleep(12000);
  s.arena = plain(await rcon("minigames arenas"));
  s.goldBack = placed[0] ? await rcon(IF + `${placed[0][0]} 65 ${placed[0][2]} minecraft:air`) : "";
  s.wallBack = await wallIs("stone");
  s.glowGone = plain(await rcon("execute in minecraft:pofarena if entity @e[tag=phuwmc_gold_glow]"));
}

// ---- Hunters vs Runners with the Stalker: both players run, a mob hunts them ----
async function stalker(s, bots) {
  const names = ["Stk", "Stl"];
  const SEL = "@e[tag=phuwmc_stalker]", ONE = "@e[tag=phuwmc_stalker,limit=1]";
  await rcon(W + "forceload add 1104 -16 1151 15");
  await sleep(1500);
  await rcon(W + "fill 1110 64 -8 1140 64 8 minecraft:stone");
  await rcon(W + "fill 1110 65 -8 1140 68 8 minecraft:air");
  for (const [x, z] of [[1112, -6], [1138, -6], [1112, 6], [1138, 6]]) await rcon(W + `setblock ${x} 64 ${z} minecraft:yellow_concrete`);
  arenaFile("Maze", "hunters", [1106.0, 58.0, -12.0], [1144.0, 80.0, 12.0], { spawn: [[1125.5, 65.0, 0.5]], hunter: [[1138.5, 65.0, 0.5]], view: [[1125.5, 76.0, 0.5]] });
  await rcon(W + "fill 1118 75 -5 1132 75 5 minecraft:tinted_glass"); // the floor of the viewing area
  fs.writeFileSync(dir + "hunters.yml", "mode: stalker\nstart-countdown-seconds: 3\nhead-start-seconds: 3\ngold-blocks: 2\nreveal:\n  every-seconds: 120\n  seconds: 3\n"
    + "stalker:\n  pause-after-hit-seconds: 2\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Maze"));
  for (const n of names) { mark(n); }
  for (const bot of bots) { bot.chat("/join hunters"); await sleep(500); }
  s.told = (await everyone(names, /Everyone is a Runner/, 30000)).every(Boolean);
  s.go = await waitNew(names[0], /GO! Find the gold blocks in the maze together/, 30000);
  s.early = plain(await rcon("execute in minecraft:pofarena if entity " + SEL));
  s.awake = await waitNew(names[0], /The Stalker is awake/, 9000);
  await sleep(400);
  s.count = plain(await rcon("execute in minecraft:pofarena if entity " + SEL));
  s.kit = plain(await rcon(W + "data get entity @e[tag=phuwmc_stalker_body,limit=1] equipment.legs")); // (one piece: the whole suit is too long for an answer)
  const pos = async () => (plain(await rcon(W + "data get entity " + ONE + " Pos")).match(/-?\d+\.\d+/g) || []).map(Number);
  const p1 = await pos(), t1 = Date.now();
  await sleep(1200);
  const p2 = await pos();
  s.speed = p1.length === 3 && p2.length === 3 ? Math.hypot(p2[0] - p1[0], p2[2] - p1[2]) / ((Date.now() - t1) / 1000) : null;
  // It walks up to the two Runners (in plain view) and hits one: a lot of health, but not all of it.
  const health = async (n) => parseFloat((plain(await rcon("data get entity " + n + " Health")).match(/(-?\d+\.?\d*)f/) || [])[1]);
  s.firstHit = null;
  for (let i = 0; i < 80 && !s.firstHit; i++) {
    for (const n of names) {
      const h = await health(n);
      if (h < 20) { s.firstHit = { name: n, health: h }; break; }
    }
    await sleep(150);
  }
  // The second hit soon after puts that Runner out; the other one plays on alone.
  s.out = await waitNew(names[0], /is out\. \(1 left\)/, 25000);
  s.last = (await Promise.all(names.map((n) => waitNew(n, /You are the last Runner/, 3000)))).filter(Boolean).length;
  await sleep(300);
  s.playsOn = plain(await rcon("minigames arenas"));
  // Who is out stands on the glass over the maze, on foot, unseen from below; and is put back when they get down.
  const gone = names.find((n) => heard(names[0], new RegExp(n + " is out")).length > 0) || names[0], left = names.find((n) => n !== gone);
  await rcon("effect give " + left + " minecraft:resistance 20 4 true");
  await sleep(1700);
  const at = async (n) => (plain(await rcon("data get entity " + n + " Pos")).match(/-?\d+\.\d+/g) || []).map(Number);
  const G = bots[names.indexOf(gone)], L = bots[names.indexOf(left)];
  s.nightVision = [plain(await rcon("data get entity " + gone + " active_effects")).includes("night_vision"), plain(await rcon("data get entity " + left + " active_effects")).includes("night_vision")];
  s.view = { at: await at(gone), mayfly: plain(await rcon("data get entity " + gone + " abilities.mayfly")).slice(-3), mode: plain(await rcon("data get entity " + gone + " playerGameType")).slice(-3),
    compass: G.inventory.slots.some((it) => it && it.name === "compass"), bed: G.inventory.slots.some((it) => it && it.name === "red_bed"),
    seen: Object.values(L.entities).some((e) => e.username === gone), sees: Object.values(G.entities).some((e) => e.username === left) };
  await rcon("tp " + gone + " 1125.5 65 3.5");
  await sleep(2600);
  s.view.back = await at(gone);
  await rcon("effect clear " + left + " minecraft:resistance");
  s.countMid = plain(await rcon("execute in minecraft:pofarena if entity " + SEL));
  s.wins = await waitNew(names[0], /★ The Stalker wins!/, 40000);
  await sleep(12000);
  s.gone = plain(await rcon("execute in minecraft:pofarena if entity " + SEL));
  s.bodyGone = plain(await rcon("execute in minecraft:pofarena if entity @e[tag=phuwmc_stalker_body]"));
  s.arena = plain(await rcon("minigames arenas"));
}

// ---- Sabotage: five players, one of them the Saboteur; work, the Shiv, a ghost who keeps working, a win by work ----
async function sabotage(s, bots) {
  const names = ["Sba", "Sbb", "Sbc", "Sbd", "Sbe"];
  await rcon(W + "forceload add 1840 -16 1887 15");
  await sleep(1500);
  await rcon(W + "fill 1846 64 -8 1880 64 8 minecraft:stone");
  // Three generators, two terminals and one wiring panel: each player is given one job of each kind.
  const place = { power: { 1: [1850, 65, -6], 2: [1856, 65, -6], 3: [1862, 65, -6] }, data: { 1: [1850, 65, 6], 2: [1856, 65, 6] }, wiring: { 1: [1870, 65, 6] } };
  for (const kind of Object.values(place)) for (const [x, y, z] of Object.values(kind)) await rcon(W + `setblock ${x} ${y} ${z} minecraft:iron_block`);
  const pts = (k) => Object.values(place[k]).map(([x, y, z]) => [x + 0.5, y, z + 0.5]);
  arenaFile("Lab", "sabotage", [1842.0, 58.0, -12.0], [1884.0, 80.0, 12.0],
    { spawn: [[1863.5, 65.0, 0.5]], "task-power": pts("power"), "task-data": pts("data"), "task-wiring": pts("wiring"),
      // The Electrical panel, two reactor panels, a doorway (two corners of the empty space) and a pair of vents in the floor.
      "fix-power": [[1866.5, 65.0, -5.5]], "fix-reactor": [[1874.5, 65.0, -5.5], [1878.5, 65.0, -5.5]],
      door: [[1868.5, 65.0, -1.5], [1868.5, 66.0, 5.5]], vent: [[1848.5, 64.0, 0.5], [1878.5, 64.0, 0.5], [1854.5, 64.0, 1.5], [1876.5, 65.0, 6.5], [1858.5, 65.0, 1.5], [1872.5, 64.0, -2.5]],
      // The emergency button, and two rooms: the west half and the east half of the floor.
      button: [[1863.5, 65.0, -7.5]], room: [[1846.5, 64.0, -8.5], [1864.5, 70.0, 8.5], [1865.5, 64.0, -8.5], [1880.5, 70.0, 8.5]] });
  await rcon(W + "setblock 1863 65 -8 minecraft:redstone_block");
  // Vent 3, in the floor, has a picture on it. Vent 4 is at the bottom of a wall, with a little duct before it that has a low roof.
  await rcon(W + "fill 1875 65 6 1877 68 6 minecraft:stone");
  await rcon(W + "setblock 1876 66 5 minecraft:iron_trapdoor[half=bottom,open=false]");
  await rcon(W + 'summon minecraft:item_frame 1854 65 1 {Facing:1b,Tags:["ci_vent"],Item:{id:"minecraft:stick",count:1}}');
  // A lamp without power: on in a match, flickering now and then, off in a power failure and after the match.
  await rcon(W + "setblock 1863 69 0 minecraft:redstone_lamp");
  await rcon(W + "setblock 1847 65 -7 minecraft:redstone_torch");
  // Vent 5 is a button that lies on a picture; it leads to vent 6, in the floor.
  await rcon(W + 'summon minecraft:item_frame 1858 65 1 {Facing:1b,Item:{id:"minecraft:stick",count:1}}');
  await rcon(W + "setblock 1858 65 1 minecraft:stone_button[face=floor]");
  for (const [x, y, z] of [[1866, 65, -6], [1874, 65, -6], [1878, 65, -6]]) await rcon(W + `setblock ${x} ${y} ${z} minecraft:gold_block`);
  fs.writeFileSync(dir + "sabotage.yml", "start-countdown-seconds: 4\nmax-seconds: 220\ntasks:\n  shared: false\n  per-player: 3\nshiv:\n  cooldown-seconds: 5\n  first-after-seconds: 4\n"
    + "meeting:\n  intro-seconds: 2\n  discussion-seconds: 3\n  voting-seconds: 14\n  result-seconds: 2\n"
    + "sabotages:\n  first-after-seconds: 0\n  seconds-between: 1\n  power-failure:\n    lasts-seconds: 30\n  reactor-meltdown:\n    seconds-to-fix: 40\n    hold-seconds: 4\n"
    + "  door-lockdown:\n    lasts-seconds: 4\n    within-blocks: 16\nvents:\n  seconds-between-uses: 1\nlights:\n  seconds-between: 2\n  within-blocks: 40\nrooms:\n  names: [West Wing, East Wing]\n  trail-seconds: 1\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Lab"));
  for (const n of names) { mark(n); }
  for (const bot of bots) { bot.chat("/join sabotage"); await sleep(500); }
  const lamp = async () => /passed/.test(plain(await rcon("execute in minecraft:pofarena if block 1863 69 0 minecraft:redstone_lamp[lit=true]")));
  s.lamp = { before: await lamp(), seen: [], torch: [] };
  const lampSeen = (pk) => { if (pk.location.x === 1863 && pk.location.y === 69 && pk.location.z === 0) s.lamp.seen.push(pk.type); if (pk.location.x === 1847 && pk.location.y === 65 && pk.location.z === -7) s.lamp.torch.push(pk.type); };
  bots[0]._client.on("block_change", lampSeen);
  s.go = await waitNew(names[0], /GO! Do your work/, 45000);
  s.lamp.match = await lamp();
  s.saboteurs = names.filter((n) => heard(n, /You are the Saboteur\. You work alone/).length > 0);
  s.personnel = names.filter((n) => heard(n, /You are Personnel\. 1 of the people around you/).length > 0).length;
  const sab = s.saboteurs[0], crew = names.filter((n) => n !== sab);
  const workOf = (n) => { const l = heard(n, /Your work: /)[0] || ""; return (l.match(/Your work: (.*)\. A light marks/) || [, ""])[1].split("; "); };
  s.work = workOf(crew[0]);
  s.sabWork = workOf(sab).length;
  s.unarmed = plain(await rcon("clear " + sab + " minecraft:iron_sword 0"));
  s.armed = await waitNew(sab, /Your Shiv is in slot 1/, 8000);
  s.kit = plain(await rcon("clear " + sab + " minecraft:iron_sword 0")) + " / " + plain(await rcon("clear " + crew[0] + " minecraft:iron_sword 0"));
  // The living talk and everyone in the match hears it.
  bots[names.indexOf(crew[0])].chat("anyone seen the reactor");
  s.heard = (await everyone(names.filter((n) => n !== crew[0]), /anyone seen the reactor/, 4000)).filter(Boolean).length;
  // One of the Personnel can't hurt another. Then the Saboteur's Shiv: that player is out, and nobody is told.
  await rcon("damage " + crew[2] + " 4 minecraft:player_attack by " + crew[3]);
  await sleep(400);
  s.crewHit = plain(await rcon("minigames arenas"));
  for (const n of names) { mark(n); }
  await sleep(1600); // (the Shiv is not ready for the first second of a match)
  s.emptyHands = plain(await rcon("data get entity " + sab + " SelectedItem.id"));
  bots[names.indexOf(sab)].setQuickBarSlot(0); await sleep(400);
  s.held = plain(await rcon("data get entity " + sab + " SelectedItem.id"));
  await rcon("damage " + crew[1] + " 1 minecraft:player_attack by " + sab);
  s.gotYou = await waitNew(crew[1], /A Saboteur got you/, 4000);
  await sleep(800);
  s.arenaMid = plain(await rcon("minigames arenas"));
  const deadLine = bots[names.indexOf(sab)].players[crew[1]];
  s.deadInTab = [!!deadLine, (deadLine || {}).gamemode];
  s.toldOthers = names.filter((n) => n !== crew[1] && result.chat[n].slice(marks[n] || 0).some((m) => /is out|knocked out|A Saboteur got/.test(m))).length;
  // Straight away again: the Shiv is not ready, so nothing happens.
  await rcon("damage " + crew[2] + " 1 minecraft:player_attack by " + sab);
  await sleep(600);
  s.cooldown = plain(await rcon("minigames arenas"));
  for (const n of names) { mark(n); }
  bots[names.indexOf(crew[1])].chat("it was not me");
  await sleep(1500);
  s.livingHeardGhost = names.filter((n) => n !== crew[1] && heard(n, /it was not me/).length > 0).length;
  bots[names.indexOf(crew[2])].chat("who is left");
  s.ghostHears = await waitNew(crew[1], /who is left/, 4000);
  const at0 = async (n) => { useOn(bots[names.indexOf(n)], ...place.wiring[1]); await sleep(300); };
  // A living player finds the body (its head on the floor, where that player fell) and reports it: a meeting.
  const living = names.filter((n) => n !== crew[1]);
  const reporter = bots[names.indexOf(crew[0])];
  s.bodyThere = plain(await rcon("execute in minecraft:pofarena if entity @e[tag=phuwmc_sabotage_body]"));
  const ballots = living.map((n) => nextWindow(bots[names.indexOf(n)], 25000));
  for (const n of names) { mark(n); }
  // (a click on something more than a few blocks away is dropped by the server, so the reporter walks up to it first)
  await rcon("execute in minecraft:pofarena at @e[type=minecraft:interaction,tag=phuwmc_sabotage_body,limit=1] run tp " + crew[0] + " ~ ~ ~1.2 180 20");
  await sleep(1000);
  const touch = Object.values(reporter.entities).find((e) => e.name === "interaction");
  s.sawBody = !!touch;
  try {
    if (touch) {   // (as a real client clicks: at a point on it, then the click itself)
      reporter._client.write("use_entity", { target: touch.id, mouse: 2, x: 0, y: 0.4, z: 0, hand: 0, sneaking: false });
      reporter._client.write("use_entity", { target: touch.id, mouse: 0, hand: 0, sneaking: false });
    }
  } catch (e) { s.reportError = String(e); }
  s.reported = await waitNew(sab, new RegExp("A body\\. " + crew[0] + " found " + crew[1] + ": still warm"), 6000);
  s.reportLine = (heard(sab, /A body\. /).slice(-1)[0] || "").slice(0, 200);
  s.workLine = (heard(crew[0], /Your work: /)[0] || "").slice(0, 300);
  await sleep(600);
  s.bodyGone = plain(await rcon("execute in minecraft:pofarena if entity @e[tag=phuwmc_sabotage_body]"));
  // During the meeting nothing can be worked on, and the Saboteur's things are put away.
  s.meetingTools = plain(await rcon("clear " + sab + " minecraft:iron_sword 0")) + " / " + plain(await rcon("clear " + sab + " minecraft:redstone_torch 0"));
  await at0(crew[2]);
  // The vote: two skip, one names the Saboteur, the Saboteur names someone else. Two skips against one vote each: nobody goes.
  const opened = await Promise.all(ballots);
  s.ballots = opened.filter(Boolean).length;
  const order = living.slice().sort();
  const pick = async (n, slot) => { const w = opened[living.indexOf(n)]; if (w) { try { await bots[names.indexOf(n)].clickWindow(slot, 0, 0); } catch (e) { s.voteError = String(e); } } await sleep(300); };
  await pick(crew[0], 17);
  await pick(crew[2], 17);
  await pick(crew[3], order.indexOf(sab));
  await pick(sab, order.indexOf(crew[0]));
  s.votesIn = await waitNew(sab, /Votes in: 4\/4/, 16000);
  s.nobody = await waitNew(sab, /Nobody was ejected/, 8000);
  await sleep(3500);
  s.toolsBack = plain(await rcon("clear " + sab + " minecraft:iron_sword 0")) + " / " + plain(await rcon("clear " + sab + " minecraft:redstone_torch 0"));
  s.afterMeeting = plain(await rcon("minigames arenas"));
  const at = async (n, [x, y, z]) => { await rcon(W + `tp ${n} ${x + 0.5} ${y} ${z + 1.6} 180 20`); await sleep(800); };
  // The Saboteur's panel (the torch in the last slot): a power failure that one of the Personnel resets, a door
  // lockdown that ends by itself, a vent, and a meltdown that two players stop by holding both panels.
  const sb = bots[names.indexOf(sab)];
  const effects = async (n) => plain(await rcon("data get entity " + n + " active_effects"));
  const panel = async (slot) => {
    sb.setQuickBarSlot(8); await sleep(300);
    const opened = nextWindow(sb, 4000); sb.activateItem();
    const w = await opened;
    if (w) { try { await sb.clickWindow(slot, 0, 0); } catch (e) { s.panelError = String(e); } }
    await sleep(1200);
    return w ? JSON.stringify(w.title).slice(0, 200) : null;
  };
  try {
    s.lamp.torchBefore = s.lamp.torch.length;
    s.panel = await panel(11);
    s.lamp.powerOut = await lamp();
    s.dark = await effects(crew[0]); s.sabDark = await effects(sab);
    await at(crew[0], [1866, 65, -6]); useOn(bots[names.indexOf(crew[0])], 1866, 65, -6);
    s.powerBack = await waitNew(sab, /The power is back/, 5000);
    await sleep(400);
    s.light = await effects(crew[0]);
    s.lamp.powerBack = await lamp();
    s.lamp.torchOut = s.lamp.torch.length; s.lamp.torchKinds = new Set(s.lamp.torch).size; s.lamp.torchLast = s.lamp.torch[s.lamp.torch.length - 1] === Math.max(...s.lamp.torch) ? "max" : "min";
    await sleep(1500);
    await rcon(W + `tp ${sab} 1866.5 65 3.5`); await sleep(600);
    await panel(15);
    s.doorShut = plain(await rcon("execute in minecraft:pofarena if block 1868 65 3 minecraft:iron_bars[north=true,south=true,east=false,west=false]"));
    await sleep(5000);
    s.doorOpen = plain(await rcon("execute in minecraft:pofarena if block 1868 65 3 minecraft:iron_bars"));
    await at(sab, [1848, 64, 0]); useOn(sb, 1848, 64, 0); await sleep(1200);
    s.vented = plain(await rcon("execute in minecraft:pofarena positioned 1878.5 65 0.5 if entity @a[name=" + sab + ",distance=..2]"));
    await at(crew[0], [1848, 64, 0]); useOn(bots[names.indexOf(crew[0])], 1848, 64, 0); await sleep(1000);
    s.crewVented = plain(await rcon("execute in minecraft:pofarena positioned 1878.5 65 0.5 if entity @a[name=" + crew[0] + ",distance=..2]"));
    // Through the picture on vent 3 to vent 4: out on the floor past its duct, not in the wall.
    const clickPicture = async (x) => {
      await rcon(W + `tp ${sab} ${x} 65 2.6 180 40`); await sleep(1500);
      const picture = Object.values(sb.entities).find((e) => e.name === "item_frame" && Math.abs(e.position.x - x) < 1 && Math.abs(e.position.z - 1.5) < 1);
      if (picture) {
        sb._client.write("use_entity", { target: picture.id, mouse: 2, x: 0, y: 0, z: 0, hand: 0, sneaking: false });
        sb._client.write("use_entity", { target: picture.id, mouse: 0, hand: 0, sneaking: false });
      }
      await sleep(1200);
      return picture;
    };
    const under = await clickPicture(1858.5);
    s.buttonPicture = [!!under, plain(await rcon("data get entity " + sab + " Pos"))];
    const picture = await clickPicture(1854.5);
    s.pictureVent = [!!picture, plain(await rcon("data get entity " + sab + " Pos")), plain(await rcon(W + "data get entity @e[tag=ci_vent,limit=1] ItemRotation"))];
    await panel(13);
    await at(crew[2], [1874, 65, -6]); useOn(bots[names.indexOf(crew[2])], 1874, 65, -6);
    await at(crew[2], [1878, 65, -6]); useOn(bots[names.indexOf(crew[2])], 1878, 65, -6);   // (the other panel too, by the same player)
    s.oneHand = await waitNew(sab, /reactor is stable again/, 1200);
    await at(crew[2], [1874, 65, -6]);
    await at(crew[3], [1878, 65, -6]); useOn(bots[names.indexOf(crew[2])], 1874, 65, -6); await sleep(200); useOn(bots[names.indexOf(crew[3])], 1878, 65, -6);
    s.safe = await waitNew(sab, /reactor is stable again/, 5000);
    s.afterSabotage = plain(await rcon("minigames arenas"));
  } catch (e) { s.sabotageError = String(e); }
  // Everyone's work, the ghost's too: generators in the order given, a drive carried between terminals, four wires joined.
  s.jobs = {}; s.drive = ""; s.errors = [];
  for (const n of crew) {
    const bot = bots[names.indexOf(n)]; let did = 0;
    for (const job of workOf(n)) {
      try {
        if (job.startsWith("Restore Power")) {
          for (const g of job.match(/generators ([\d, ]+),/)[1].split(", ")) { await at(n, place.power[g]); useOn(bot, ...place.power[g]); await sleep(350); }
        } else if (job.startsWith("Data Transfer")) {
          const [, from, to] = job.match(/terminal (\d+) to terminal (\d+)/);
          await at(n, place.data[from]); useOn(bot, ...place.data[from]); await sleep(400);
          if (n !== crew[1] && !s.drive) s.drive = plain(await rcon("clear " + n + " minecraft:echo_shard 0"));
          await at(n, place.data[to]); useOn(bot, ...place.data[to]); await sleep(350);
        } else if (job.startsWith("Electrical Repair")) {
          await at(n, place.wiring[1]);
          let win = null;
          for (let tries = 0; tries < 3 && !win; tries++) {   // (a click sent before the server has the bot's new position is out of reach)
            const opened = nextWindow(bot, 3000);
            useOn(bot, ...place.wiring[1]);
            win = await opened;
          }
          if (!win) throw new Error("the wiring menu did not open");
          // (on a slow runner the menu's items can arrive after the window: wait for all eight before pairing them)
          for (let w = 0; w < 30 && ![1, 10, 19, 28, 7, 16, 25, 34].every((x) => win.slots[x]); w++) await sleep(100);
          for (const l of [1, 10, 19, 28]) {
            const r = [7, 16, 25, 34].find((x) => win.slots[x] && win.slots[l] && win.slots[x].name === win.slots[l].name);
            if (r === undefined) throw new Error("no other end for the wire in slot " + l);
            await bot.clickWindow(l, 0, 0); await sleep(150);
            await bot.clickWindow(r, 0, 0); await sleep(250);
          }
        }
        did++;
      } catch (e) { s.errors.push(n + ": " + job + ": " + e); }
    }
    s.jobs[n] = did;
  }
  s.win = await waitNew(sab, /★ The Personnel win/, 12000);
  s.count = heard(crew[0], /The facility's work: 12\/12/).length + heard(crew[2], /The facility's work: 12\/12/).length + heard(crew[3], /The facility's work: 12\/12/).length
    + heard(crew[1], /The facility's work: 12\/12/).length;
  s.ghostDone = heard(crew[1], /Done: /).length;
  s.were = await waitNew(names[0], new RegExp("The Saboteurs were " + sab), 4000);
  await sleep(12000);
  s.lamp.after = await lamp();
  s.lamp.torchAfter = s.lamp.torch.length; delete s.lamp.torch;
  s.lamp.changes = s.lamp.seen.length; s.lamp.kinds = new Set(s.lamp.seen).size; delete s.lamp.seen;
  s.arena = plain(await rcon("minigames arenas"));
}

// ---- Sabotage again: the emergency button, a player voted out, and a meltdown nobody stops ----
async function sabotage2(s, bots) {
  const names = ["Sca", "Scb", "Scc", "Scd", "Sce"];
  fs.writeFileSync(dir + "sabotage.yml", "start-countdown-seconds: 4\nmax-seconds: 150\ntasks:\n  shared: false\n  per-player: 3\nshiv:\n  cooldown-seconds: 5\n  first-after-seconds: 1\n"
    + "meeting:\n  intro-seconds: 1\n  discussion-seconds: 1\n  voting-seconds: 12\n  result-seconds: 2\nbutton:\n  first-after-seconds: 0\n  uses-per-player: 1\n"
    + "sabotages:\n  first-after-seconds: 0\n  seconds-between: 1\n  reactor-meltdown:\n    seconds-to-fix: 7\n    hold-seconds: 3\nrooms:\n  names: [West Wing, East Wing]\n");
  s.reload = plain(await rcon("minigames reload"));
  for (const n of names) { mark(n); }
  for (const bot of bots) { bot.chat("/join sabotage"); await sleep(500); }
  s.go = await waitNew(names[0], /GO! Do your work/, 45000);
  const sab = names.find((n) => heard(n, /You are the Saboteur/).length > 0), crew = names.filter((n) => n !== sab);
  s.sab = sab || null;
  if (!sab) return;
  const at = async (n, [x, y, z]) => { await rcon(W + `tp ${n} ${x + 0.5} ${y} ${z + 1.6} 180 20`); await sleep(800); };
  await sleep(1200);
  // The button calls a meeting; everyone but the one named votes for the same player, who is out.
  const ballots = names.map((n) => nextWindow(bots[names.indexOf(n)], 15000));
  for (const n of names) { mark(n); }
  await at(crew[0], [1863, 65, -8]); useOn(bots[names.indexOf(crew[0])], 1863, 65, -8);
  s.called = await waitNew(sab, new RegExp("Emergency meeting\\. Called by " + crew[0]), 6000);
  const opened = await Promise.all(ballots);
  s.ballots = opened.filter(Boolean).length;
  const order = names.slice().sort();
  for (const n of names) {
    const w = opened[names.indexOf(n)];
    if (w) { try { await bots[names.indexOf(n)].clickWindow(n === crew[1] ? 17 : order.indexOf(crew[1]), 0, 0); } catch (e) { s.voteError = String(e); } }
    await sleep(250);
  }
  s.ejected = await waitNew(sab, new RegExp(crew[1] + " was ejected\\. \\(4 votes\\)"), 16000);
  await sleep(3500);
  s.afterVote = plain(await rcon("minigames arenas"));
  // The same player presses it again: once each.
  for (const n of names) { mark(n); }
  useOn(bots[names.indexOf(crew[0])], 1863, 65, -8);
  s.secondCall = await waitNew(sab, /Emergency meeting/, 1500);
  // A meltdown: the button is refused while it runs, nobody holds the panels, and the Saboteurs win.
  const sb = bots[names.indexOf(sab)];
  sb.setQuickBarSlot(8); await sleep(300);
  const panel = nextWindow(sb, 4000); sb.activateItem();
  const pw = await panel;
  if (pw) { try { await sb.clickWindow(13, 0, 0); } catch (e) { s.panelError = String(e); } }
  await sleep(1000);
  await at(crew[2], [1863, 65, -8]); useOn(bots[names.indexOf(crew[2])], 1863, 65, -8);
  s.callInMeltdown = await waitNew(sab, /Emergency meeting/, 1500);
  s.gone = await waitNew(sab, /The reactor is gone\. The Saboteurs win/, 14000);
  s.were = await waitNew(names[0], new RegExp("The Saboteurs were " + sab), 4000);
  await sleep(12000);
  s.arena = plain(await rcon("minigames arenas"));
  // Someone waiting for a game who goes AFK is taken out of the queue.
  // (/afk itself is refused in a game, so the server's own timer does it: one minute without doing anything.)
  const afkFile = dir + "afk.yml";
  const afkWas = fs.existsSync(afkFile) ? fs.readFileSync(afkFile, "utf8") : null;
  try {
    fs.writeFileSync(afkFile, (afkWas || "").replace(/^auto-afk-minutes:.*$/m, "").trimEnd() + "\nauto-afk-minutes: 1\n");
    s.afkReload = plain(await rcon("phuwmc reload afk"));
    mark(names[0]);
    bots[0].chat("/join sabotage");
    s.afkOut = await waitNew(names[0], /You were away, so you were taken out of the game/, 85000);
  } finally {
    if (afkWas === null) fs.rmSync(afkFile, { force: true }); else fs.writeFileSync(afkFile, afkWas);
    await rcon("phuwmc reload afk");
  }
}

// ---- Sabotage, work done in the world: a keypad of nine real buttons and three valve wheels ----
// ---- Sabotage with the work as the whole team's: one player does all of it, and what the Saboteur does counts for nothing ----
async function sabotageTeam(s, bots) {
  const names = ["Sea", "Seb", "Sec", "Sed", "See"];
  const place = { power: { 1: [1850, 65, -6], 2: [1856, 65, -6], 3: [1862, 65, -6] }, data: { 1: [1850, 65, 6], 2: [1856, 65, 6] }, wiring: { 1: [1870, 65, 6] } };
  fs.writeFileSync(dir + "sabotage.yml", "start-countdown-seconds: 4\nmax-seconds: 200\ntasks:\n  shared: true\n  per-player: 1\nshiv:\n  first-after-seconds: 180\nsabotages:\n  first-after-seconds: 180\nlights:\n  flicker: false\n");
  s.reload = plain(await rcon("minigames reload"));
  for (const n of names) { mark(n); }
  for (const bot of bots) { bot.chat("/join sabotage"); await sleep(500); }
  s.go = await waitNew(names[0], /GO! Do your work/, 45000);
  await sleep(1500);
  const lists = names.map((n) => (heard(n, /The team's work: /)[0] || "").replace(/^.*The team's work: /, "").replace(/\. Anyone can.*$/, ""));
  s.list = lists[0]; s.sameList = lists.every((l) => l && l === lists[0]);
  const sab = names.find((n) => heard(n, /You are the Saboteur/).length > 0), worker = names.find((n) => n !== sab);
  s.errors = [];
  const at = async (n, [x, y, z]) => { await rcon(W + `tp ${n} ${x + 0.5} ${y} ${z + 1.6} 180 20`); await sleep(800); };
  const doJob = async (n, job) => {
    const bot = bots[names.indexOf(n)];
    if (job.startsWith("Restore Power")) {
      for (const g of job.match(/generators ([\d, ]+),/)[1].split(", ")) { await at(n, place.power[g]); useOn(bot, ...place.power[g]); await sleep(400); }
    } else if (job.startsWith("Data Transfer")) {
      const [, from, to] = job.match(/terminal (\d+) to terminal (\d+)/);
      await at(n, place.data[from]); useOn(bot, ...place.data[from]); await sleep(400);
      await at(n, place.data[to]); useOn(bot, ...place.data[to]); await sleep(400);
    } else {
      await at(n, place.wiring[1]);
      let win = null;
      for (let tries = 0; tries < 3 && !win; tries++) { const o = nextWindow(bot, 3000); useOn(bot, ...place.wiring[1]); win = await o; }
      if (!win) throw new Error("the wiring menu did not open");
      for (let w = 0; w < 30 && ![1, 10, 19, 28, 7, 16, 25, 34].every((x) => win.slots[x]); w++) await sleep(100);
      for (const l of [1, 10, 19, 28]) {
        const r = [7, 16, 25, 34].find((x) => win.slots[x] && win.slots[l] && win.slots[x].name === win.slots[l].name);
        await bot.clickWindow(l, 0, 0); await sleep(150); await bot.clickWindow(r, 0, 0); await sleep(250);
      }
    }
    await sleep(500);
  };
  const jobs = lists[0].split("; ");
  s.jobs = jobs.length;
  try {
    const first = jobs.find((j) => !j.startsWith("Electrical"));
    await doJob(sab, first);
    s.sabCounted = heard(worker, /Done: /).length + heard(sab, /Done: /).length;
    s.stillGoing = /Lab \(sabotage, pofarena\) running/.test(plain(await rcon("minigames arenas")));
    for (const j of jobs) await doJob(worker, j);
  } catch (e) { s.errors.push(String(e)); }
  s.win = await waitNew(sab, /★ The Personnel win/, 8000);
  s.count = heard(worker, /The facility's work: \d+\/4/).length;
  await sleep(14000);
}

// ---- Sabotage on your own: /game test goes on, and one player can try the systems ----
async function sabotageSolo(s, bots) {
  await rcon("op Solo"); await sleep(500);
  mark("Solo");
  bots[0].chat("/game test sabotage Lab");
  s.go = await waitNew("Solo", /A test on your own/, 45000);
  await sleep(9000);
  s.still = plain(await rcon("minigames arenas"));
  bots[0].chat("/leave");
  await sleep(6000);
  s.after = plain(await rcon("minigames arenas"));
  await rcon("deop Solo");
  await sleep(6000);
}

async function sabotage3(s, bots) {
  const names = ["Sda", "Sdb", "Sdc", "Sdd", "Sde"];
  await rcon(W + "forceload add 1904 -16 1951 15");
  await sleep(1500);
  await rcon(W + "fill 1910 64 -8 1940 64 8 minecraft:stone");
  // A code console with its nine buttons in a row, and a valve console with its three wheels.
  const key = (d) => [1911 + d, 65, -6], wheel = (i) => [1928 + 2 * i, 65, -6];
  await rcon(W + "setblock 1910 65 -6 minecraft:iron_block");
  await rcon(W + "setblock 1926 65 -6 minecraft:iron_block");
  for (let d = 1; d <= 9; d++) await rcon(W + `setblock ${key(d).join(" ")} minecraft:smooth_stone`);
  for (let i = 0; i < 3; i++) await rcon(W + `setblock ${wheel(i).join(" ")} minecraft:copper_block`);
  const mid = ([x, y, z]) => [x + 0.5, y, z + 0.5];
  arenaFile("Vault", "sabotage", [1906.0, 58.0, -12.0], [1944.0, 80.0, 12.0],
    { spawn: [[1925.5, 65.0, 0.5]], "task-code": [mid([1910, 65, -6])], "task-valve": [mid([1926, 65, -6])],
      "code-key": [1, 2, 3, 4, 5, 6, 7, 8, 9].map((d) => mid(key(d))), "valve-wheel": [0, 1, 2].map((i) => mid(wheel(i))) });
  fs.writeFileSync(dir + "sabotage.yml", "start-countdown-seconds: 4\nmax-seconds: 200\ntasks:\n  shared: false\n  per-player: 2\nshiv:\n  cooldown-seconds: 5\n  first-after-seconds: 60\n"
    + "sabotages:\n  enabled: false\n");
  s.reload = plain(await rcon("minigames reload"));
  await rcon("minigames disable Lab");
  s.enable = plain(await rcon("minigames enable Vault"));
  for (const n of names) { mark(n); }
  for (const bot of bots) { bot.chat("/join sabotage"); await sleep(500); }
  s.go = await waitNew(names[0], /GO! Do your work/, 45000);
  const sab = names.find((n) => heard(n, /You are the Saboteur/).length > 0), crew = names.filter((n) => n !== sab);
  s.sab = sab || null;
  s.work = (heard(crew[0], /Your work: /)[0] || "").slice(0, 200);
  const at = async (n, [x, y, z]) => { await rcon(W + `tp ${n} ${x + 0.5} ${y} ${z + 1.6} 180 20`); await sleep(800); };
  const words = (d) => (JSON.stringify(d).match(/"(?:text|value)":"([^"]*)"/g) || []).map((m) => m.replace(/^"(?:text|value)":"|"$/g, "")).join("");
  s.done = {}; s.errors = [];
  const until = async (fn, ms) => { const end = Date.now() + ms; while (Date.now() < end) { if (fn()) return true; await sleep(100); } return false; };
  for (const n of crew) {
    const bot = bots[names.indexOf(n)];
    let title = "", bar = "";
    const onTitle = (d) => { const t = words(d); if (/\d \d \d \d/.test(t)) title = t; };
    const onBar = (d) => { const t = words(d); if (/Valve 1/.test(t)) bar = t; };
    bot._client.on("set_title_text", onTitle); bot._client.on("action_bar", onBar);
    try {
      // The keypad: the console shows four digits, which are pressed on the real buttons. A wrong one first, to start again.
      await at(n, [1910, 65, -6]); useOn(bot, 1910, 65, -6);
      if (!(await until(() => !!title, 4000))) throw new Error("no code was shown");
      const digits = title.match(/(\d) (\d) (\d) (\d)/).slice(1).map(Number);
      if (n === crew[0]) { const wrong = digits[0] % 9 + 1; await at(n, key(wrong)); useOn(bot, ...key(wrong)); await sleep(400); }
      for (const d of digits) { await at(n, key(d)); useOn(bot, ...key(d)); await sleep(350); }
      // The valves: each wheel is turned until its gauge reads what the console asked for.
      await at(n, [1926, 65, -6]); useOn(bot, 1926, 65, -6);
      if (!(await until(() => !!bar, 4000))) throw new Error("no gauges were shown");
      const want = [...bar.matchAll(/Valve (\d) (■*)□* → (■*)/g)].map((m) => [m[2].length, m[3].length]);
      if (want.length !== 3) throw new Error("gauges not read: " + bar);
      for (let i = 0; i < 3; i++) {
        await at(n, wheel(i));
        for (let turns = (want[i][1] - want[i][0] + 4) % 4; turns > 0; turns--) { useOn(bot, ...wheel(i)); await sleep(300); }
      }
      await sleep(500);
    } catch (e) { s.errors.push(n + ": " + e); }
    bot._client.removeListener("set_title_text", onTitle); bot._client.removeListener("action_bar", onBar);
    s.done[n] = heard(n, /Done: /).length;
  }
  s.win = await waitNew(names[0], /★ The Personnel win/, 12000);
  await sleep(12000);
  s.arena = plain(await rcon("minigames arenas"));
}

// ---- Hide and Seek: one Seeker, one Hider who becomes a crafting table, stands still, and is found ----
async function hide(s, bots) {
  const names = ["Hyd", "Sek"];
  await rcon(W + "forceload add 1184 -16 1231 15");
  await sleep(1500);
  await rcon(W + "fill 1190 64 -8 1220 64 8 minecraft:stone");
  arenaFile("Village", "hide", [1186.0, 58.0, -12.0], [1224.0, 80.0, 12.0], { spawn: [[1200.5, 65.0, 0.5]], seeker: [[1215.5, 65.0, 0.5]] });
  fs.writeFileSync(dir + "hide.yml", "start-countdown-seconds: 3\nhiding-seconds: 6\ndisguise:\n  solid-after-seconds: 2\n  given-away-seconds: 8\n"
    + "  blocks: [OAK_LEAVES, HAY_BLOCK, CRAFTING_TABLE]\n");
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Village"));
  for (const n of names) { mark(n); }
  for (const bot of bots) { bot.chat("/join hide"); await sleep(500); }
  s.go = await waitNew("Hyd", /GO! Hiders: you're a block/, 30000);
  const seeker = roleOf(names, /You are the Seeker/), hider = names.find((n) => n !== seeker);
  s.roles = { seeker, hider };
  const hb = bots[names.indexOf(hider)], sb = bots[names.indexOf(seeker)];
  await sleep(600);
  s.invisible = plain(await rcon("data get entity " + hider + ' active_effects[{id:"minecraft:invisibility"}].duration'));
  s.riding = await rcon("execute as " + hider + " on passengers if entity @s[type=minecraft:block_display]");
  s.seekerHeld = plain(await rcon("data get entity " + seeker + ' active_effects[{id:"minecraft:blindness"}].duration'));
  // The Hider picks the crafting table from their hotbar.
  hb.setQuickBarSlot(2);
  await sleep(300);
  hb.activateItem();
  s.picked = await waitNew(hider, /You're now Crafting Table/, 3000);
  // Standing still: a solid crafting table on the Seeker's screen, where the Hider stands.
  await sleep(3500);
  const hp = await where(hider);
  s.hiderAt = hp;
  let seen = null;
  try {
    const Vec3 = require("vec3");
    const b = sb.blockAt(new Vec3(Math.floor(hp.x), Math.floor(hp.y), Math.floor(hp.z)));
    seen = b ? b.name : null;
  } catch (e) { seen = "error " + e.message; }
  s.seekerSees = seen;
  s.realBlock = await rcon(IF + `${Math.floor(hp.x)} ${Math.floor(hp.y)} ${Math.floor(hp.z)} minecraft:air`);
  s.seek = await waitNew(seeker, /Ready or not, here they come/, 8000);
  // The Seeker swings at the block: the Hider is given away.
  await rcon(W + `tp ${seeker} ${Math.floor(hp.x) + 2.5} ${hp.y} ${Math.floor(hp.z) + 0.5} facing ${Math.floor(hp.x) + 0.5} ${hp.y + 0.5} ${Math.floor(hp.z) + 0.5}`);
  await sleep(800);
  // As a real client does: the swing, and the click on the block it sees.
  sb.swingArm("right");
  punchAt(sb, Math.floor(hp.x), Math.floor(hp.y), Math.floor(hp.z));
  s.found = await waitNew(seeker, new RegExp(hider + " has been found!"), 4000);
  s.glowing = await rcon("data get entity " + hider + " Glowing");
  // Two more hits (10 each) catch them: they join the Seekers, and with no Hiders left the Seekers win.
  // A second apart, past the hurt cooldown a hit leaves even when the game cancels its damage.
  s.hits = [];
  for (let n = 0; n < 3 && !heard(seeker, new RegExp(hider + " was caught by")).length; n++) {
    await sleep(1100);
    await rcon("damage " + hider + " 1 minecraft:player_attack by " + seeker);
    await sleep(200);
    s.hits.push(plain(await rcon("data get entity " + hider + " Health")));
  }
  s.caught = await waitNew(seeker, new RegExp(hider + " was caught by " + seeker), 4000);
  s.win = await waitNew(seeker, /★ The Seekers win!/, 4000);
  await sleep(12000);
  s.arena = plain(await rcon("minigames arenas"));
  s.after = plain(await rcon("data get entity " + hider + ' active_effects[{id:"minecraft:invisibility"}].duration')) + " / " + (await rcon("execute as " + hider + " on passengers if entity @s[type=minecraft:block_display]"));
}

// ---- Casino: the slot machine, settled on the server ----
// ---- Leaving and coming back, and joining a match that has started (Sumo, then Capture the Wool for teams) ----
const state = async (name) => plain(await rcon("minigames player " + name));
const near = (p, x, z) => !!p && Math.abs(p.x - x) < 1.2 && Math.abs(p.z - z) < 1.2;
function lateJoinPlaysNow(on) {
  const f = dir + "minigames.yml";
  let y = fs.existsSync(f) ? fs.readFileSync(f, "utf8") : "";
  y = y.replace(/\n  late-join-plays-now: (true|false)/, "");
  if (/\nrejoin:\n/.test(y)) {
    y = y.replace(/\nrejoin:\n/, "\nrejoin:\n  late-join-plays-now: " + on + "\n");
  } else {
    y += "\nrejoin:\n  late-join-plays-now: " + on + "\n";
  }
  fs.writeFileSync(f, y);
}

async function rejoin(s, bots) {
  const [a, b, c, d] = ["Rua", "Rob", "Rex", "Ryn"];
  const [A, B, C, D] = bots;
  await rcon(W + "forceload add 1264 -16 1311 15");
  await sleep(1500);
  await rcon(W + "fill 1270 64 -8 1290 64 8 minecraft:stone");
  arenaFile("Dojo", "sumo", [1266.0, 58.0, -12.0], [1294.0, 80.0, 12.0],
    { spawn: [[1274.5, 65.0, 0.5], [1280.5, 65.0, 0.5], [1286.5, 65.0, 0.5], [1280.5, 65.0, 6.5]] });
  // These scenes test playing straight away when joining a game that has started (off by default:
  // new players watch until the next game), so it is switched on here.
  lateJoinPlaysNow(true);
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Dojo"));
  for (const n of [a, b, c, d]) { mark(n); }
  // Players join a game, not a map: the console puts the first three in this arena's lobby.
  for (const n of [a, b, c]) { await rcon("join sumo Dojo " + n); await sleep(600); }
  await sleep(1000);
  s.force = plain(await rcon("minigames forcestart sumo"));
  s.go = await waitNew(a, /FIGHT!/, 20000);
  await sleep(1000);

  // 1. Someone new joins half-way: a free spawn, playing, nobody else moved.
  const bBefore = await where(b);
  D.chat("/join sumo");
  s.lateMsg = await waitNew(d, /You joined the game in Dojo/, 6000);
  s.lateTold = await waitNew(a, /Ryn joined the game/, 3000);
  await sleep(1500);
  s.latePos = await where(d);
  s.lateState = await state(d);
  s.lateMode = await rcon("data get entity " + d + " playerGameType");
  s.othersStill = near(await where(b), bBefore.x, bBefore.z);
  // 7. Joining the same match again: refused, still one entry.
  mark(d);
  D.chat("/join sumo");
  s.twice = await waitNew(d, /already in a game/, 4000);
  s.statusList = plain(await rcon("minigames status"));

  // 2. A living player walks to a spot, leaves to the hub, and comes back: same spot, same things.
  await rcon(W + "tp " + a + " 1277.5 65 3.5");
  await rcon("give " + a + " minecraft:diamond 3");
  await sleep(800);
  A.chat("/leave");
  await sleep(2500);
  s.awayState = await state(a);
  s.awayPos = await where(a);
  s.awayItems = await rcon("clear " + a + " minecraft:diamond 0");
  mark(a);
  A.chat("/join sumo");
  s.backMsg = await waitNew(a, /You're back in the game in Dojo/, 6000);
  await sleep(1500);
  s.backPos = await where(a);
  s.backItems = await rcon("clear " + a + " minecraft:diamond 0");
  s.backState = await state(a);

  // 3. A living player disconnects and reconnects: put straight back where they were.
  const bAt = await where(b);
  B.quit();
  await sleep(2500);
  s.offState = await state(b);
  const B2 = await join(b);
  bots.push(B2);
  s.reconMsg = await waitChat(b, /You're back in the game in Dojo/, 10000);
  await sleep(1500);
  s.reconPos = await where(b);
  s.reconSame = near(s.reconPos, bAt.x, bAt.z);
  s.reconState = await state(b);

  // No free life: Rex is hit by Ryn, then leaves. Rex is out for good and Ryn has the knock-out.
  await rcon("damage " + c + " 1 minecraft:player_attack by " + d);
  await sleep(500);
  C.chat("/leave");
  await sleep(2500);
  s.fledState = await state(c);
  s.fledKiller = await state(d);
  // 4. An eliminated player comes back from the hub: watching, not playing.
  mark(c);
  C.chat("/join sumo");
  s.outBack = await waitNew(c, /already out of the game in Dojo/, 6000);
  await sleep(1000);
  s.outMode = await rcon("data get entity " + c + " playerGameType");
  s.outState = await state(c);
  // 5. ...and disconnects and reconnects: not put back in; joining again, still watching.
  C.quit();
  await sleep(2500);
  const C2 = await join(c);
  bots.push(C2);
  await sleep(4000);
  s.outReconState = await state(c);
  mark(c);
  C2.chat("/join sumo");
  s.outReconBack = await waitNew(c, /already out of the game in Dojo/, 6000);
  await sleep(1000);
  s.outReconMode = await rcon("data get entity " + c + " playerGameType");

  // 6. The match ends: nobody can come back to it.
  s.stop = plain(await rcon("minigames stop Dojo"));
  await sleep(12000);
  mark(a);
  A.chat("/join sumo");
  await sleep(3000);
  s.afterEnd = heard(a, /back in the game/).length;
  s.afterEndNew = result.chat[a].slice(marks[a]).some((m) => /back in the game/.test(m));
  s.afterEndState = await state(a);
  A.chat("/leave");
  await sleep(1500);
}

// ---- Ghosts: watching a match as yourself, with real items (minigames.yml rejoin: ghosts) ----
function ghostSwitch(on) {
  const f = dir + "minigames.yml";
  let y = fs.existsSync(f) ? fs.readFileSync(f, "utf8") : "";
  y = y.replace(/\n  ghosts: (true|false)/, "");
  y = /\nrejoin:\n/.test(y) ? y.replace(/\nrejoin:\n/, "\nrejoin:\n  ghosts: " + on + "\n") : y + "\nrejoin:\n  ghosts: " + on + "\n";
  fs.writeFileSync(f, y);
}

async function ghosts(s, bots) {
  const [a, b, c, d] = ["Gha", "Ghb", "Ghc", "Ghd"];
  const [A, B, C, D] = bots;
  const nbt = async (name, path) => plain(await rcon("data get entity " + name + " " + path)).trim().split(" ").pop();
  const hot = (bot, i) => (bot.inventory.slots[36 + i] || {}).name || null;
  const sees = (bot, name) => !!(bot.players[name] && bot.players[name].entity);
  await rcon(W + "forceload add 1264 -16 1311 15");
  await sleep(1000);
  await rcon(W + "fill 1270 64 -8 1290 64 8 minecraft:stone");
  arenaFile("Dojo", "sumo", [1266.0, 58.0, -12.0], [1294.0, 80.0, 12.0],
    { spawn: [[1274.5, 65.0, 0.5], [1280.5, 65.0, 0.5], [1286.5, 65.0, 0.5], [1280.5, 65.0, 6.5]] });
  ghostSwitch(true);
  lateJoinPlaysNow(false);
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Dojo"));
  for (const n of [a, b, c, d]) { mark(n); }
  for (const n of [a, b, c]) { await rcon("join sumo Dojo " + n); await sleep(600); }
  await sleep(1000);
  s.force = plain(await rcon("minigames forcestart sumo"));
  s.go = await waitNew(a, /FIGHT!/, 20000);
  await sleep(1000);
  s.seesBefore = sees(A, c);

  // 1. Ghc falls out of the ring: out, and now a ghost.
  await rcon("damage " + c + " 1000 minecraft:out_of_world");
  await sleep(3500);
  s.outState = await state(c);
  s.out = { mode: await nbt(c, "playerGameType"), mayfly: await nbt(c, "abilities.mayfly"), invulnerable: await nbt(c, "Invulnerable"),
    items: [hot(C, 0), hot(C, 8)], aSees: sees(A, c), bSees: sees(B, c), inTab: !!A.players[c], tabMode: (A.players[c] || {}).gamemode };
  // 2. Nothing touches a ghost: no damage, and an item dropped on them stays on the floor.
  await rcon("damage " + c + " 6");
  await sleep(600);
  s.health = await nbt(c, "Health");
  await rcon("execute at " + c + " run summon minecraft:item ~ ~ ~ {Item:{id:\"minecraft:diamond\",count:1},PickupDelay:0}");
  await sleep(2000);
  s.pickedUp = C.inventory.slots.some((it) => it && it.name === "diamond");
  await rcon("execute at " + c + " run kill @e[type=minecraft:item,distance=..6]");
  // 3. The compass lists the two players still in; a click flies the ghost to that player.
  try {
    C.setQuickBarSlot(0);
    await sleep(400);
    const opening = nextWindow(C, 5000);
    C.activateItem();
    const w = await opening;
    s.menu = w ? { title: JSON.stringify(w.title).slice(0, 160),
      heads: w.slots.filter((it, i) => it && it.name === "player_head" && i < w.inventoryStart).length } : null;
    if (w) {
      const first = w.slots.findIndex((it, i) => it && it.name === "player_head" && i < w.inventoryStart);
      await Promise.race([C.clickWindow(first, 0, 0), sleep(4000)]);
      await sleep(1500);
      s.flewToA = plain(await rcon("execute at " + a + " if entity @a[name=" + c + ",distance=..2]"));
      s.flewToB = plain(await rcon("execute at " + b + " if entity @a[name=" + c + ",distance=..2]"));
    }
    try { C.deactivateItem(); } catch (e) { /* nothing held */ }
  } catch (e) { s.menuError = String(e && e.message || e); }
  // The players are not moved or hurt by any of that.
  s.aState = await state(a);

  // 4. Someone from outside watches with /spectate: a ghost too. The bed takes them out again, as themselves.
  D.chat("/spectate Dojo");
  await sleep(3000);
  s.watch = { state: await state(d), mode: await nbt(d, "playerGameType"), invulnerable: await nbt(d, "Invulnerable"),
    items: [hot(D, 0), hot(D, 8)], aSees: sees(A, d) };
  try {
    D.setQuickBarSlot(8);
    await sleep(400);
    mark(d);
    D.activateItem();
    await sleep(3000);
    try { D.deactivateItem(); } catch (e) { /* nothing held */ }
  } catch (e) { s.bedError = String(e && e.message || e); }
  s.left = { state: await state(d), invulnerable: await nbt(d, "Invulnerable"), mayfly: await nbt(d, "abilities.mayfly"),
    ghostItems: D.inventory.slots.some((it) => it && (it.name === "compass" || it.name === "red_bed")),
    effects: plain(await rcon("data get entity " + d + " active_effects")).slice(-80) };

  // 5. The match ends (Ghb falls too): the ghost is themselves again, seen by the others, with nothing left on them.
  await rcon("damage " + b + " 1000 minecraft:out_of_world");
  s.won = await waitNew(a, /wins Sumo/, 10000);
  await sleep(14000);
  s.after = { tabMode: (A.players[c] || {}).gamemode, state: await state(c), mode: await nbt(c, "playerGameType"), invulnerable: await nbt(c, "Invulnerable"),
    mayfly: await nbt(c, "abilities.mayfly"), ghostItems: C.inventory.slots.some((it) => it && (it.name === "compass" || it.name === "red_bed")),
    effects: plain(await rcon("data get entity " + c + " active_effects")).slice(-80) };
  // Side by side at the same spot, to see who sees whom.
  await rcon("tp " + c + " " + a);
  await sleep(2500);
  s.after.aSees = sees(A, c);
  ghostSwitch(false);
  lateJoinPlaysNow(true);
  s.reloadBack = plain(await rcon("minigames reload"));
}

// 8. Teams: a player who leaves and comes back is on the same team; a late player goes on the smaller side.
async function rejoinTeams(s, bots) {
  const names = ["Cra", "Crb", "Crc", "Crd"];
  const [A, B, C, D] = bots;
  await rcon(W + "forceload add 1344 -16 1391 15");
  await sleep(1500);
  await rcon(W + "fill 1350 64 -5 1378 64 5 minecraft:stone");
  await rcon(W + "fill 1350 65 -5 1378 70 5 minecraft:air");
  arenaFile("Fort", "ctw", [1346.0, 60.0, -10.0], [1382.0, 80.0, 10.0], {
    red: [[1352.5, 65.0, 0.5], [1352.5, 65.0, 2.5]], blue: [[1376.5, 65.0, 0.5], [1376.5, 65.0, 2.5]],
    redwool: [[1356.5, 65.0, 0.5]], bluewool: [[1372.5, 65.0, 0.5]],
    redmonument: [[1351.5, 65.0, -1.5], [1351.5, 65.0, -2.5], [1351.5, 65.0, -3.5]],
    bluemonument: [[1377.5, 65.0, 2.5], [1377.5, 65.0, 3.5], [1377.5, 65.0, 4.5]] });
  s.reload = plain(await rcon("minigames reload"));
  s.enable = plain(await rcon("minigames enable Fort"));
  for (const n of names) { mark(n); }
  for (const n of names.slice(0, 3)) { await rcon("join ctw Fort " + n); await sleep(600); }
  await sleep(1000);
  s.force = plain(await rcon("minigames forcestart ctw"));
  s.go = await waitNew(names[0], /GO! First to/, 20000);
  await sleep(1500);
  const team = (t) => { const m = /team (\w+)/.exec(t); return m ? m[1] : null; };
  const teams = {};
  for (const n of names.slice(0, 3)) { teams[n] = team(await state(n)); }
  s.teams = teams;
  // Someone from the side with two players leaves and comes back.
  const count = (t) => Object.values(teams).filter((x) => x === t).length;
  const big = count("Red") >= 2 ? "Red" : "Blue";
  const leaver = names.slice(0, 3).find((n) => teams[n] === big);
  s.leaver = leaver;
  const L = bots[names.indexOf(leaver)];
  L.chat("/leave");
  await sleep(2500);
  s.awayState = await state(leaver);
  mark(leaver);
  L.chat("/join ctw");
  s.backMsg = await waitNew(leaver, /You're back in the game in Fort/, 6000);
  await sleep(1000);
  s.backState = await state(leaver);
  s.sameTeam = team(s.backState) === teams[leaver];
  // A late player goes on the other side (it has one player, this one has two).
  D.chat("/join ctw");
  s.lateMsg = await waitNew("Crd", /You joined the game in Fort/, 6000);
  await sleep(1000);
  s.lateState = await state("Crd");
  s.lateTeam = team(s.lateState);
  s.smallerSide = s.lateTeam && s.lateTeam !== big;
  s.stop = plain(await rcon("minigames stop Fort"));
  await sleep(10000);
}

// ---- Particle trails: the Trails page of /cosmetics, trying one on, and who sees it ----
async function trails(s, bots) {
  const [tra, trb] = bots;
  const seen = { n: 0 };
  trb._client.on("world_particles", () => { seen.n++; });
  const open = async (b) => { const w = nextWindow(b, 5000); b.chat("/cosmetics"); return w; };
  const name = (w, i) => (w && w.slots[i] ? w.slots[i].name : null);
  // Both stand together in the main world.
  await rcon("execute in minecraft:overworld run tp Tra 40.5 120 40.5");
  await rcon("execute in minecraft:overworld run tp Trb 43.5 120 40.5");
  await rcon("execute in minecraft:overworld run fill 35 119 35 50 119 46 minecraft:stone");
  await sleep(1500);
  const main = await open(tra);
  s.mainTrails = name(main, 15);
  s.mainArrows = name(main, 17);
  const page = nextWindow(tra, 5000);
  try { await tra.clickWindow(15, 0, 0); } catch (e) { s.clickError = String(e); }
  const w = await page;
  s.pageTitle = w ? plain(JSON.stringify(w.title)) : null;
  s.pageItems = w ? [10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32, 33, 34, 37, 38, 39, 40, 41, 42, 43].map((i) => name(w, i)) : null;
  s.next = name(w, 53);
  s.hideButton = name(w, 48);
  // Right-click Flame (the second): tried on for 10 seconds.
  mark("Tra");
  try { await tra.clickWindow(11, 1, 0); } catch (e) { s.clickError2 = String(e); }
  s.preview = await waitNew("Tra", /Trying Flame for 10 seconds/, 4000);
  // Standing still: nothing. Walking: Trb sees particles.
  await sleep(1000);
  const still0 = seen.n;
  await sleep(1500);
  s.still = seen.n - still0;
  const walk = async () => {
    const before = seen.n;
    for (let i = 0; i < 12; i++) { await rcon("execute in minecraft:overworld run tp Tra " + (40.5 + (i % 6) * 0.4) + " 120 " + (40.5 + Math.floor(i / 6) * 0.4)); await sleep(150); }
    return seen.n - before;
  };
  s.walking = await walk();
  // Trb hides other players' trails: Trb sees none of Tra's.
  const tp2 = await open(trb);
  const pg2 = nextWindow(trb, 5000);
  try { await trb.clickWindow(15, 0, 0); } catch (e) { s.clickError3 = String(e); }
  const w2 = await pg2;
  mark("Trb");
  const again = nextWindow(trb, 5000);
  try { await trb.clickWindow(48, 0, 0); } catch (e) { s.clickError4 = String(e); }
  s.hidden = await waitNew("Trb", /trails are now hidden for you/, 4000);
  await again;
  try { trb.closeWindow(trb.currentWindow); } catch (e) { /* closed */ }
  // Tra tries Flame on again (the first try is about over), so there is a trail to hide.
  await open(tra);
  const pg4 = nextWindow(tra, 5000);
  try { await tra.clickWindow(15, 0, 0); } catch (e) { /* ignore */ }
  await pg4;
  mark("Tra");
  try { await tra.clickWindow(11, 1, 0); } catch (e) { /* ignore */ }
  s.preview2 = await waitNew("Tra", /Trying Flame/, 4000);
  await sleep(500);
  s.walkingHidden = await walk();
  s.walkingOwn = s.preview2;
  // Turned back on, for anyone after.
  const w3 = await open(trb);
  const pg3 = nextWindow(trb, 5000);
  try { await trb.clickWindow(15, 0, 0); } catch (e) { /* ignore */ }
  await pg3;
  try { await trb.clickWindow(48, 0, 0); } catch (e) { /* ignore */ }
  await sleep(800);
  try { trb.closeWindow(trb.currentWindow); } catch (e) { /* closed */ }
}

// ---- Hats, pets and the wardrobe ----
async function wardrobe(s, bots) {
  const [wa, wb] = bots;
  const count = async (sel) => { const m = /count: (\d+)/i.exec(await rcon("execute if entity " + sel)); return m ? +m[1] : 0; };
  const has = async (item) => { const m = /Found (\d+)/.exec(plain(await rcon("clear Wda minecraft:" + item + " 0"))); return m ? +m[1] : 0; };
  await rcon("op Wda");
  await acceptRules(wa);
  await acceptRules(wb);
  await rcon("execute in minecraft:overworld run fill 75 119 75 90 119 90 minecraft:stone");
  await rcon("execute in minecraft:overworld run tp Wda 80.5 120 80.5 0 0");
  await rcon("execute in minecraft:overworld run tp Wdb 83.5 120 80.5 90 0");
  await rcon("clear Wda");
  await rcon("give Wda minecraft:diamond 3");
  s.give = plain(await rcon("wardrobe give Wda hat crown"));
  await sleep(1500);
  // A pet tried on from the Pets page follows its owner.
  const mainW = nextWindow(wa, 5000);
  wa.chat("/cosmetics");
  const main = await mainW;
  s.mainHats = main && main.slots[21] ? main.slots[21].name : null;
  s.mainPets = main && main.slots[23] ? main.slots[23].name : null;
  const petsW = nextWindow(wa, 5000);
  try { await wa.clickWindow(23, 0, 0); } catch (e) { s.clickPets = String(e); }
  const pw = await petsW;
  s.petsTitle = pw ? plain(JSON.stringify(pw.title)) : null;
  mark("Wda");
  try { await wa.clickWindow(11, 1, 0); } catch (e) { s.clickSheep = String(e); }
  s.petTry = await waitNew("Wda", /Trying on Woolly/, 4000);
  await sleep(1500);
  s.pet = await count("@e[type=minecraft:sheep,tag=phuwmc_pet]");
  // The stand, then in.
  mark("Wda");
  wa.chat("/wardrobe setstand");
  s.setstand = await waitNew("Wda", /wardrobe stand is set/, 4000);
  s.seenBefore = !!(wb.players.Wda && wb.players.Wda.entity);
  wa.chat("/wardrobe");
  await sleep(2500);
  s.copy = await count("@e[type=minecraft:mannequin,tag=phuwmc_wardrobe,tag=!phuwmc_wardrobe_doll]");
  s.diamondsIn = await has("diamond");
  s.helmetIn = await has("leather_helmet");
  s.doorIn = await has("oak_door");
  s.hiddenFromB = !(wb.players.Wda && wb.players.Wda.entity);
  s.hiddenFromA = !(wa.players.Wdb && wa.players.Wdb.entity);
  s.petIn = await count("@e[type=minecraft:sheep,tag=phuwmc_pet,tag=!phuwmc_wardrobe]");
  s.copyPet = await count("@e[type=minecraft:sheep,tag=phuwmc_wardrobe]");
  mark("Wda");
  wa.chat("/spawn");
  s.blocked = await waitNew("Wda", /can't do that in the wardrobe/, 3000);
  // The hotbar's Hats button opens the Hats page; the crown (given above) is worn from it.
  wa.setQuickBarSlot(0);
  await sleep(300);
  const hatsW = nextWindow(wa, 5000);
  wa.activateItem();
  const hw = await hatsW;
  s.hatsTitle = hw ? plain(JSON.stringify(hw.title)) : null;
  mark("Wda");
  try { await wa.clickWindow(29, 0, 0); } catch (e) { s.clickCrown = String(e); }
  s.crown = await waitNew("Wda", /You picked Crown/, 4000);
  try { wa.closeWindow(wa.currentWindow); } catch (e) { /* closed */ }
  await sleep(1000);
  s.copyHat = await count("@e[type=minecraft:block_display,tag=phuwmc_hat]");
  // The door leaves: items back, the copy gone, both see each other again, and the crown on their head.
  wa.setQuickBarSlot(8);
  await sleep(300);
  wa.activateItem();
  await sleep(2500);
  s.copyAfter = await count("@e[type=minecraft:mannequin,tag=phuwmc_wardrobe,tag=!phuwmc_wardrobe_doll]");
  s.diamondsAfter = await has("diamond");
  s.helmetAfter = await has("leather_helmet");
  s.seenAfter = !!(wb.players.Wda && wb.players.Wda.entity);
  s.hatAfter = await count("@e[type=minecraft:block_display,tag=phuwmc_hat]");
  s.where = await where("Wda");
  s.take = plain(await rcon("wardrobe take Wda hat crown"));
  await sleep(1500);
  s.hatTaken = await count("@e[type=minecraft:block_display,tag=phuwmc_hat]");
  // A hat and a pet of the resource pack: the other player is told of the hat, and the pet is there in its parts.
  const slot = async (page, n, button) => { const w = nextWindow(wa, 5000); wa.chat("/cosmetics " + page); await w; try { await wa.clickWindow(n, button, 0); } catch (e) { s.slotError = String(e); } await sleep(300); try { wa.closeWindow(wa.currentWindow); } catch (e) { /* closed */ } };
  await slot("hats", 30, 0);
  await slot("pets", 30, 1);
  await sleep(3000);
  const seen = wb.players.Wda && wb.players.Wda.entity;
  s.modelHat = seen ? (seen.equipment || []).map((i) => i && i.name) : null;
  s.modelReal = plain(await rcon("data get entity Wda equipment.head"));
  s.petParts = await count("@e[type=minecraft:item_display,tag=phuwmc_hat]");
  s.petMob = await count("@e[type=minecraft:pig,tag=phuwmc_pet]");
  // Walking up to the doll is going in.
  await rcon("execute in minecraft:overworld run tp Wda 80.5 120 88.5 180 0");
  await sleep(1500);
  s.doll = await count("@e[type=minecraft:mannequin,tag=phuwmc_wardrobe_doll]");
  await rcon("execute in minecraft:overworld run tp Wda 80.5 120 84.8 180 0");
  await sleep(2000);
  s.walkedIn = await count("@e[type=minecraft:mannequin,tag=phuwmc_wardrobe,tag=!phuwmc_wardrobe_doll]");
  s.bright = plain(await rcon("data get entity Wda active_effects")).includes("night_vision");
  wa.chat("/wardrobe");
  await sleep(2500);
  s.walkedOut = await count("@e[type=minecraft:mannequin,tag=phuwmc_wardrobe,tag=!phuwmc_wardrobe_doll]");
  s.brightAfter = plain(await rcon("data get entity Wda active_effects")).includes("night_vision");
  await rcon("wardrobe removestand");
  await sleep(1500);
  s.dollGone = await count("@e[type=minecraft:mannequin,tag=phuwmc_wardrobe_doll]");
  await rcon("deop Wda");
}

// ---- /blockcmd: a block that runs a command, like a crate ----
async function blockcmd(s, bots) {
  const Vec3 = require("vec3");
  const [b] = bots;
  await rcon("op Blk");
  await acceptRules(b);
  await rcon("execute in minecraft:overworld run fill 60 119 58 64 119 64 minecraft:stone");
  await rcon("execute in minecraft:overworld run setblock 62 120 62 minecraft:red_shulker_box");
  // Facing the box and looking down at it (a bot doesn't send its own head turns: the server sets them).
  await rcon("execute in minecraft:overworld run tp Blk 62.5 120 59.5 0 30");
  await sleep(1500);
  const block = b.blockAt(new Vec3(62, 120, 62));
  s.block = block ? block.name : null;
  mark("Blk");
  b.chat("/blockcmd set casino");
  s.set = await waitNew("Blk", /now runs \/casino/, 4000);
  s.chat = result.chat["Blk"].slice(-4);
  b.chat("/blockcmd left claw prizes");
  s.left = await waitNew("Blk", /Left-clicking it now runs \/claw prizes/, 4000);
  b.chat("/blockcmd title <red><bold>Casino | <gray>Right-click to play");
  s.title = await waitNew("Blk", /Title set/, 4000);
  b.chat("/blockcmd sparkles on");
  await sleep(2000);
  s.display = await rcon("execute in minecraft:overworld positioned 62.5 121 62.5 if entity @e[type=text_display,distance=..3]");
  // Right-click: the casino opens (not the shulker box).
  const w1 = nextWindow(b, 5000);
  try { await b.activateBlock(b.blockAt(new Vec3(62, 120, 62))); } catch (e) { s.activateError = String(e); }
  const win = await w1;
  s.rightTitle = win ? plain(JSON.stringify(win.title)) : null;
  try { b.closeWindow(b.currentWindow); } catch (e) { /* closed */ }
  await sleep(800);
  // Left-click: the claw's prizes.
  const w2 = nextWindow(b, 5000);
  try { b.dig(b.blockAt(new Vec3(62, 120, 62)), true).catch(() => {}); } catch (e) { s.digError = String(e); }
  const win2 = await w2;
  try { b.stopDigging(); } catch (e) { /* not digging */ }
  s.leftTitle = win2 ? plain(JSON.stringify(win2.title)) : null;
  try { b.closeWindow(b.currentWindow); } catch (e) { /* closed */ }
  await sleep(1500);
  s.stillThere = (b.blockAt(new Vec3(62, 120, 62)) || {}).name;
  // Removed: a normal block again, and the title goes.
  await rcon("execute in minecraft:overworld run tp Blk 62.5 120 59.5 0 30");
  await sleep(800);
  // A title with placeholders: each viewer gets their own copy, with the values filled in.
  b.chat("/blockcmd title <gold>Wallet %coins% | %casino_cooldown%");
  await sleep(2500);
  s.personal = plain(await rcon("execute in minecraft:overworld positioned 62.5 121 62.5 run data get entity @e[type=text_display,distance=..3,limit=1] text"));
  mark("Blk");
  b.chat("/blockcmd remove");
  s.removed = await waitNew("Blk", /normal block again/, 4000);
  await sleep(800);
  s.displayAfter = await rcon("execute in minecraft:overworld positioned 62.5 121 62.5 if entity @e[type=text_display,distance=..3]");
  await rcon("deop Blk");
}

// Accepting the rules (verification.yml): /rules shows them, then /rules accept.
async function acceptRules(b) {
  b.chat("/rules");
  await sleep(1500);
  try { if (b.currentWindow) b.closeWindow(b.currentWindow); } catch (e) { /* no menu */ }
  b.chat("/rules accept");
  await sleep(2000);
}

async function casino(s, bots) {
  const [cas, poor] = bots;
  const name = cas.username;
  const yml = dir + "casino.yml";
  const set = async (chance, cooldown = 0) => {
    let t = fs.readFileSync(yml, "utf8");
    t = t.replace(/^win-chance:.*$/m, "win-chance: " + chance).replace(/first-reel-seconds:.*$/m, "first-reel-seconds: 0.6")
      .replace(/next-reel-seconds:.*$/m, "next-reel-seconds: 0.2").replace(/^cooldown-seconds:.*$/m, "cooldown-seconds: " + cooldown)
      .replace(/spin-seconds:.*$/m, "spin-seconds: 1.5");
    fs.writeFileSync(yml, t);
    return plain(await rcon("phuwmc reload casino"));
  };
  const bal = async (who) => {
    const t = plain(await rcon("coins " + who));
    const m = /([\d,]+) Coins?/.exec(t);
    return m ? Number(m[1].replace(/,/g, "")) : t;
  };
  const open = async (b) => { const w = nextWindow(b, 5000); b.chat("/casino"); return w; };
  const slotName = (w, i) => (w && w.slots[i] ? w.slots[i].name : null);
  s.reload = await set(1.0);
  // Before accepting the rules, /casino and /claw open the rules (verification.yml, blocked-commands).
  mark(name);
  cas.chat("/claw");
  s.rulesFirstClaw = await waitNew(name, /accept the rules first/, 4000);
  mark(name);
  await sleep(1000);
  const asked = nextWindow(cas, 5000);
  cas.chat("/casino");
  s.rulesFirst = await waitNew(name, /accept the rules first/, 4000);
  const inside = (win) => JSON.stringify(win ? win.slots : "");
  const rulesOpen = inside(await asked).includes("Read and accept");
  try { if (cas.currentWindow) cas.closeWindow(cas.currentWindow); } catch (e) { /* closed */ }
  await sleep(500);
  const then = nextWindow(cas, 8000);
  cas.chat("/rules accept");
  const casinoOpen = JSON.stringify((await then || {}).title || "");
  s.rulesThen = [rulesOpen, casinoOpen.slice(0, 200)];
  s.noMenuBeforeRules = rulesOpen && /casino|slot/i.test(casinoOpen);
  await sleep(500);
  try { if (cas.currentWindow) cas.closeWindow(cas.currentWindow); } catch (e) { /* closed */ }
  await sleep(500);
  await acceptRules(poor);
  s.reward = plain(await rcon("phuwmc reward " + name + " 1600 0 Casino test"));
  await sleep(1000);
  s.b0 = await bal(name);

  // A win: the 500 bet, clicked twice at once; only one spin happens.
  let w = await open(cas);
  s.title = w ? JSON.stringify(w.title).slice(0, 200) : null;
  s.buttons = [11, 13, 15].map((i) => slotName(w, i));
  s.closeButton = slotName(w, 22);
  mark(name); mark(poor.username);
  const machine = nextWindow(cas, 5000);
  try { cas.clickWindow(13, 0, 0); cas.clickWindow(13, 0, 0); } catch (e) { s.clickError = String(e); }
  w = await machine;
  s.machineTitle = w ? JSON.stringify(w.title).slice(0, 200) : null;
  s.spinning = w ? [11, 13, 15, 20, 22, 24, 29, 31, 33].map((i) => slotName(w, i)) : null;
  s.won = await waitNew(name, /You won .*1,?000/, 10000);
  s.announced = await waitNew(poor.username, new RegExp(name + " just won .*1,?000.* on the slot machine"), 3000);
  await sleep(500);
  w = cas.currentWindow;
  s.afterButtons = w ? [38, 40, 42].map((i) => slotName(w, i)) : null;
  s.payLine = w ? [20, 22, 24].map((i) => slotName(w, i)) : null;
  s.b1 = await bal(name);

  // A loss, closing the menu while the reels spin: the spin still finishes.
  s.reload0 = await set(0.0);
  mark(name); mark(poor.username);
  const again = nextWindow(cas, 5000);
  try { cas.clickWindow(38, 0, 0); } catch (e) { s.clickError2 = String(e); }
  const w2 = await again;
  s.againOpened = !!w2;
  try { cas.closeWindow(cas.currentWindow); } catch (e) { s.closeError = String(e); }
  s.lost = await waitNew(name, /No luck this time\. You lost .*500/, 10000);
  await sleep(800);
  s.noLossAnnounced = !heard(poor.username, /just won/).slice(marks[poor.username] || 0).length;
  s.b2 = await bal(name);

  // Not enough coins: nothing is taken.
  const pb0 = await bal(poor.username);
  mark(poor.username);
  const pw = await open(poor);
  if (pw) { try { poor.clickWindow(15, 0, 0); } catch (e) { s.clickError3 = String(e); } }
  s.poorRefused = await waitNew(poor.username, /can't afford that bet/, 5000);
  s.poorSame = pb0 === (await bal(poor.username));
  try { poor.closeWindow(poor.currentWindow); } catch (e) { /* closed */ }

  // The claw: a star buys a cosmetic the player doesn't have; without a star it won't open.
  s.starGiven = plain(await rcon("claw give " + name + " 3"));
  await sleep(500);
  mark(name); mark(poor.username);
  const cw = nextWindow(cas, 5000);
  cas.chat("/claw");
  const claw = await cw;
  s.clawSlots = claw ? [4, 13, 22, 31, 40].map((i) => slotName(claw, i)) : null;
  if (claw) { try { cas.clickWindow(40, 0, 0); } catch (e) { s.clawClickError = String(e); } }
  s.clawWon = await waitNew(name, /GOT IT!.*You won /, 10000);
  s.clawAnnounced = await waitNew(poor.username, new RegExp(name + " just won .* on the claw"), 3000);
  await sleep(600);
  s.clawPrize = cas.currentWindow ? slotName(cas.currentWindow, 22) : null;
  try { cas.closeWindow(cas.currentWindow); } catch (e) { /* closed */ }
  mark(name);
  cas.chat("/claw");
  s.clawNoStar = await waitNew(name, /You need 3 more .* to use the claw: it costs 3 .* and you have 0/, 5000);

  // Leaving during a spin: the win is still paid, and announced.
  s.reload1 = await set(1.0);
  mark(poor.username);
  const w3 = await open(cas);
  if (w3) { try { cas.clickWindow(11, 0, 0); } catch (e) { s.clickError4 = String(e); } }
  await sleep(400);
  cas.quit();
  s.leftAnnounced = await waitNew(poor.username, new RegExp(name + " just won .*200.* on the slot machine"), 10000);
  await sleep(1500);
  s.b3 = await bal(name);

  // The wait between gambles: after a spin, the next one is refused until it is over.
  s.reloadWait = await set(0.0, 300);
  s.poorReward = plain(await rcon("phuwmc reward " + poor.username + " 300 0 Casino test"));
  await sleep(800);
  const pw2 = await open(poor);
  if (pw2) { try { poor.clickWindow(11, 0, 0); } catch (e) { s.clickError5 = String(e); } }
  s.poorLost = await waitNew(poor.username, /No luck this time/, 10000);
  await sleep(500);
  mark(poor.username);
  try { poor.closeWindow(poor.currentWindow); } catch (e) { /* closed */ }
  const pw3 = await open(poor);
  if (pw3) { try { poor.clickWindow(11, 0, 0); } catch (e) { s.clickError6 = String(e); } }
  s.waitRefused = await waitNew(poor.username, /You can gamble again in .*m/, 5000);
  try { poor.closeWindow(poor.currentWindow); } catch (e) { /* closed */ }
  await set(0.45, 300);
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
    await run("ladder", ["Lea", "Lou", "Lin"], ladder);
    await run("colourrun", ["Cor", "Cyx"], colourrun);
    await run("territory", ["Tav", "Tox"], territory);
    await run("trivia", ["Qua", "Qix"], trivia);
    await run("trytodeath", ["Dax", "Dun"], trytodeath);
    await run("slimewalls", ["Sla", "Slo"], slimewalls);
    await run("snowdown", ["Sno", "Sny"], snowdown);
    await run("sniper", ["Sid", "Sam"], sniper);
    await run("murder", ["Mia", "Moe", "Max", "Mel"], murder);
    await run("hunters", ["Hal", "Ray"], hunters);
    await run("stalker", ["Stk", "Stl"], stalker);
    await run("sabotage", ["Sba", "Sbb", "Sbc", "Sbd", "Sbe"], sabotage);
    await run("sabotage2", ["Sca", "Scb", "Scc", "Scd", "Sce"], sabotage2);
    await run("sabotageTeam", ["Sea", "Seb", "Sec", "Sed", "See"], sabotageTeam);
    await run("sabotageSolo", ["Solo"], sabotageSolo);
    await run("sabotage3", ["Sda", "Sdb", "Sdc", "Sdd", "Sde"], sabotage3);
    await run("hide", ["Hyd", "Sek"], hide);
    await run("casino", ["Cas", "Cbr"], casino);
    await run("coinparty", ["Gol", "Gil"], coinparty);
    await run("rejoin", ["Rua", "Rob", "Rex", "Ryn"], rejoin);
    await run("ghosts", ["Gha", "Ghb", "Ghc", "Ghd"], ghosts);
    await run("rejoinTeams", ["Cra", "Crb", "Crc", "Crd"], rejoinTeams);
    await run("trails", ["Tra", "Trb"], trails);
    await run("blockcmd", ["Blk"], blockcmd);
    await run("wardrobe", ["Wda", "Wdb"], wardrobe);
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  finish(bots);
})();
setTimeout(() => { result.errors.push("timed out"); finish([]); }, 1350000);
