// A Turf Wars match, played by two bots on the CI server (after pillars-bot.js made the pofarena world).
//   node turf-bot.js <out.json> <server dir>
// Builds a small arena with a stone floor, then: teams and the coloured floor, build time with
// wool, buying a kit with coins from the kit menu, the border back to your own side, combat,
// kills moving the line, respawning, the winning team, statistics and the arena put back.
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
  result.chat[name] = [];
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

(async () => {
  const bots = [];
  try {
    const s = result.steps;
    // ---- The arena: an 8-line stone floor along X (x 400-407), Red spawns west, Blue east ----
    await rcon(W + "forceload add 384 -16 431 15");
    await sleep(1500);
    await rcon(W + "fill 396 64 -4 411 64 4 minecraft:stone");
    const P = (x, y, z) => `    world: pofarena\n    x: ${x}\n    y: ${y}\n    z: ${z}\n    yaw: 0.0\n    pitch: 0.0\n`;
    const pt = (n, x, y, z) => `    '${n}':\n` + P(x, y, z).replace(/    /g, "      ");
    const yml = "game: turfwars\nenabled: false\ncorner1:\n" + P(390.0, 60.0, -10.0).replace(/    /g, "  ") + "corner2:\n" + P(418.0, 80.0, 10.0).replace(/    /g, "  ")
      + "points:\n  red:\n" + pt(1, 397.5, 65.0, 0.5) + "  blue:\n" + pt(1, 410.5, 65.0, 0.5) + "  floor:\n" + pt(1, 400.5, 65.0, -3.5) + pt(2, 407.5, 65.0, 3.5);
    fs.writeFileSync(SERVER + "/plugins/PHUWMC/minigames/arenas/Turf.yml", yml);
    fs.writeFileSync(SERVER + "/plugins/PHUWMC/turfwars.yml", "start-countdown-seconds: 2\nbuild:\n  first-seconds: 16\n  later-seconds: 5\ncombat-seconds: 30\n"
      // A killstreak at 3 kills (the match here is over after 4), and a "long shot" from 5 blocks.
      + "killstreak:\n  kills: 3\n  xp-bonus: 0.25\nlong-shot-blocks: 5\n"
      // This first match is about the turf: one line a kill (4 kills take Blue's 4 lines) and lives to spare.
      + "lines-per-kill:\n  first-round: 1\n  more-each-round: 1\nlives: 5\n");
    s.reload = plain(await rcon("minigames reload"));
    s.enable = plain(await rcon("minigames enable Turf"));
    s.list = plain(await rcon("minigames"));

    for (const n of ["Tia", "Tom"]) bots.push(await join(n));
    const [tia, tom] = bots;
    await sleep(2500);
    s.coins = plain(await rcon("givecoins Tia 1000"));
    tia.chat("/join turfwars");
    await sleep(700);
    tom.chat("/join turfwars");
    s.team = await waitChat("Tia", /You're on the Red team/, 20000);
    s.teamTom = await waitChat("Tom", /You're on the Blue team/, 3000);
    // The floor is coloured: lines 400-403 red, 404-407 blue; the stone outside the floor is left alone.
    s.floor = [await rcon(IF + "400 64 0 minecraft:red_terracotta"), await rcon(IF + "403 64 3 minecraft:red_terracotta"),
      await rcon(IF + "404 64 -3 minecraft:blue_terracotta"), await rcon(IF + "407 64 0 minecraft:blue_terracotta"),
      await rcon(IF + "399 64 0 minecraft:stone"), await rcon(IF + "408 64 0 minecraft:stone")];
    s.build = await waitChat("Tia", /Build time!/, 15000);
    await sleep(800);
    s.wool = await rcon("clear Tia minecraft:red_wool 0");
    s.woolTom = await rcon("clear Tom minecraft:blue_wool 0");
    s.items = items(tia);
    s.board = (() => { const t = tom.boardSeen.join(" ").replace(/§./g, ""); return (t.match(/"(?:text|value)":"[^"]{2,}"/g) || []).join(" ").slice(-1500); })();
    // The kit menu (nether star, slot 9): buying the Infiltrator with coins, in build time, makes you one at once.
    tia.setQuickBarSlot(8);
    await sleep(400);
    const w = nextWindow(tia);
    tia.activateItem();
    const win = await w;
    s.menuTitle = win ? JSON.stringify(win.title).slice(0, 200) : null;
    s.menuItems = win ? win.slots.slice(0, win.inventoryStart).filter(Boolean).map(itemText).join(" | ").slice(0, 1500) : null;
    if (win) {
      try { await tia.clickWindow(13, 0, 0); } catch (e) { s.clickError = e.message; }
    }
    s.bought = await waitChat("Tia", /You bought the Infiltrator kit/, 6000);
    s.kitNow = await waitChat("Tia", /You're now a Infiltrator/, 3000);
    await sleep(600);
    s.sword = await rcon("clear Tia minecraft:iron_sword 0");
    s.coinsAfter = plain(await rcon("coins Tia"));
    // The border: put deep into Blue's turf, Red is sent back to its spawn.
    await rcon("tp Tia 407.5 65 0.5");
    await sleep(2500);
    s.afterBorder = await where("Tia");
    s.combat = await waitChat("Tia", /Combat!/, 20000);
    await sleep(800);
    s.arrows = await rcon("clear Tom minecraft:arrow 0");
    // A kill takes a line: Red now has 5, Blue 3, and the line at x 404 turns red. Blue is back at its spawn, healthy.
    await rcon("tp Tom 405.5 65 0.5");
    // The first kill is a real arrow of Tia's (her offline-mode UUID as the arrow's owner), flying east from
    // her spawn at Tom, 8 blocks away. The server fires it, so the test doesn't depend on a bot's aim.
    const h = require("crypto").createHash("md5").update("OfflinePlayer:Tia").digest();
    h[6] = (h[6] & 0x0f) | 0x30; h[8] = (h[8] & 0x3f) | 0x80;
    const owner = [0, 4, 8, 12].map((i) => h.readInt32BE(i)).join(",");
    s.arrow = plain(await rcon(W + `summon minecraft:arrow 398.4 66.3 0.5 {Owner:[I;${owner}],Motion:[3.0d,0.0d,0.0d],pickup:0b}`));
    s.bowKill = await waitChat("Tom", /Tia shot Tom from \d+ blocks/, 4000);
    s.bowLine = (result.chat.Tom.find((m) => /Tia shot Tom from \d+ blocks/.test(m)) || "").slice(0, 120);
    s.longShot = await waitChat("Tom", /Long shot! Tia's arrow flew \d+ blocks/, 1500);
    if (!s.bowKill) await rcon("damage Tom 1000 minecraft:player_attack by Tia");
    s.kill = await waitChat("Tom", /Tia shot Tom/, 4000);
    s.killCoins = await waitChat("Tia", /for the kill/, 3000);
    // The kill cost Tom one of his 5 lives, and his spawn is off the turf, so the clock to get back starts.
    s.lifeLost = await waitChat("Tom", /You lost a life\. Lives left: 4/, 3000);
    s.returnMsg = await waitChat("Tom", /Get back onto your turf within 30 seconds/, 3000);
    await sleep(600);
    s.line = [await rcon(IF + "404 64 0 minecraft:red_terracotta"), await rcon(IF + "405 64 0 minecraft:blue_terracotta")];
    s.respawned = await where("Tom");
    s.health = await rcon("data get entity Tom Health");
    s.woolRespawn = await rcon("clear Tom minecraft:blue_wool 0");
    const shots = () => result.chat.Tom.filter((m) => /Tia shot Tom/.test(m)).length;
    const killedBy = async (before, ms) => { const until = Date.now() + ms; while (Date.now() < until && shots() <= before) await sleep(150); return shots() > before; };
    // An arrow still kills in the half second after another hit (Minecraft's hurt cooldown would ignore a
    // weaker hit then): Tom takes 8 damage, and at once a normal-speed arrow of Tia's hits him.
    await rcon(W + "tp Tom 405.5 65 0.5");
    await sleep(400);
    let before = shots();
    await rcon("damage Tom 8 minecraft:player_attack by Tia");
    await rcon(W + `summon minecraft:arrow 403.4 66.3 0.5 {Owner:[I;${owner}],Motion:[3.0d,0.0d,0.0d],pickup:0b}`);
    s.cooldownKill = await killedBy(before, 3000);
    if (!s.cooldownKill) await rcon("damage Tom 1000 minecraft:player_attack by Tia");
    await sleep(600);
    // A real bow shot: the bot draws Tia's bow (the faster arrows of arrows.yml apply), the server aims it at Tom
    // (feet to feet, so the shot from her eyes is level and hits him at head height).
    await rcon(W + "tp Tom 405.5 65 0.5");
    await rcon(W + "tp Tia 399.5 65 0.5 facing entity Tom feet");
    await sleep(700);
    await rcon("give Tia minecraft:arrow 1");
    const bow = tia.inventory.items().find((i) => i.name === "bow");
    s.hasBow = !!bow;
    before = shots();
    if (bow) {
      try { await tia.equip(bow, "hand"); } catch (e) { s.equipError = e.message; }
      await rcon(W + "tp Tia 399.5 65 0.5 facing entity Tom feet");
      await sleep(400);
      // Using an item tells the server where the client is looking, so the bot must look east (at Tom), level.
      try { await tia.look(-Math.PI / 2, 0, true); } catch (e) { s.lookError = e.message; }
      tia.activateItem();
      await sleep(1300);
      tia.deactivateItem();
    }
    await sleep(150);
    // What the server saw of the shot, for when it fails: her arrows left, where she faced, an arrow in flight.
    s.realBowSeen = [plain(await rcon("clear Tia minecraft:arrow 0")), plain(await rcon("data get entity Tia Rotation")),
      plain(await rcon(W + "execute if entity @e[type=minecraft:arrow]"))].join(" | ").slice(0, 300);
    s.realBowKill = await killedBy(before, 3000);
    s.realBowLine = (result.chat.Tom.filter((m) => /Tia shot Tom/.test(m)).pop() || "").slice(0, 120);
    if (!s.realBowKill) await rcon("damage Tom 1000 minecraft:player_attack by Tia");
    await sleep(500);
    // One more kill takes the last line.
    for (let i = 0; i < 1; i++) {
      await rcon("damage Tom 1000 minecraft:player_attack by Tia");
      await sleep(500);
    }
    s.streak = await waitChat("Tom", /Tia is on a 3x killstreak! \+0\.25x Match XP unlocked!/, 3000);
    s.streakCount = result.chat.Tom.filter((m) => /killstreak!/.test(m)).length;
    s.win = await waitChat("Tom", /Red wins Turf Wars/, 5000);
    s.lastLine = await rcon(IF + "407 64 0 minecraft:red_terracotta");
    s.status = plain(await rcon("minigames status"));
    await sleep(12000);
    s.floorBack = [await rcon(IF + "400 64 0 minecraft:stone"), await rcon(IF + "407 64 0 minecraft:stone")];
    s.stats = plain(await rcon("minigames top wins turfwars"));
    s.kills = plain(await rcon("minigames top kills turfwars"));
    s.topStreak = plain(await rcon("minigames top killstreak turfwars"));
    s.topHit = plain(await rcon("minigames top longest-hit turfwars"));
    s.arenasEnd = plain(await rcon("minigames arenas"));

    // ---- A second match, with the settings as shipped except for shorter times: a kill takes 3 lines,
    // ---- 2 lives, and 4 seconds to get back onto your turf after a respawn. Tom is killed once, stays
    // ---- at his spawn (off the turf), runs out of time, loses his last life, and Red wins because
    // ---- nobody is left on Blue. A third player joins the server meanwhile and watches with /spectate.
    const t = (s.second = {});
    fs.writeFileSync(SERVER + "/plugins/PHUWMC/turfwars.yml", "start-countdown-seconds: 2\nbuild:\n  first-seconds: 8\n  later-seconds: 5\ncombat-seconds: 60\n"
      + "lives: 2\nreturn-to-turf:\n  seconds: 4\n  warn-at-seconds: 2\n");
    t.reload = plain(await rcon("minigames reload"));
    const from = { Tia: result.chat.Tia.length, Tom: result.chat.Tom.length };
    const waitNew = async (name, re, ms) => {
      const until = Date.now() + ms;
      while (Date.now() < until) {
        if (result.chat[name].slice(from[name]).some((m) => re.test(m))) return true;
        await sleep(200);
      }
      return false;
    };
    tia.chat("/join turfwars");
    await sleep(700);
    tom.chat("/join turfwars");
    t.team = await waitNew("Tom", /You're on the Blue team/, 30000);
    const tess = await join("Tess");
    bots.push(tess);
    t.notice = await waitChat("Tess", /Hey Tess! There's a game of Turf Wars happening right now! \[Join Here\] or watch it with \/spectate!/, 12000);
    t.noticeCount = result.chat.Tess.filter((m) => /happening right now/.test(m)).length;
    tess.chat("/spectate");
    t.watching = await waitChat("Tess", /You are watching the game in Turf/, 5000);
    t.tessMode = await rcon("data get entity Tess playerGameType");
    t.board = (() => { const b = tom.boardSeen.join(" ").replace(/§./g, ""); return (b.match(/"(?:text|value)":"[^"]{2,}"/g) || []).join(" ").slice(-1800); })();
    t.combat = await waitNew("Tia", /Combat!/, 25000);
    await sleep(600);
    await rcon("damage Tom 1000 minecraft:player_attack by Tia");
    t.lifeLost = await waitNew("Tom", /You lost a life\. Lives left: 1/, 3000);
    t.returnMsg = await waitNew("Tom", /Get back onto your turf within 4 seconds/, 3000);
    // The kill took 3 of Blue's 4 lines (x 404, 405, 406); only x 407 is still blue.
    t.line = [await rcon(IF + "406 64 0 minecraft:red_terracotta"), await rcon(IF + "407 64 0 minecraft:blue_terracotta")];
    t.away = await waitNew("Tia", /Tom didn't get back to their turf in time/, 9000);
    t.out = await waitNew("Tia", /Tom is out of lives/, 3000);
    t.win = await waitNew("Tia", /Red wins Turf Wars! \(nobody is left on Blue/, 3000);
    t.tomMode = await rcon("data get entity Tom playerGameType");
    t.tessSaw = await waitChat("Tess", /Red wins Turf Wars/, 3000);
    t.lines = result.chat.Tom.slice(from.Tom).filter((m) => /life|turf|lives|wins/i.test(m)).slice(-8);
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  finish(bots);
})();
setTimeout(() => { result.errors.push("timed out"); finish([]); }, 250000);
