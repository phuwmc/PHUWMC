// A Guest breaks one oak log and wins that challenge, then the same player watches a
// challenge start on its own and time out, then wins a command reward.
// Movement packets are not sent: a client that walks is kicked ("invalid player movement").
const mineflayer = require("mineflayer");
const { Vec3 } = require("vec3");
const fs = require("fs");
const net = require("net");

const OUT = process.argv[2];
const SERVER = process.argv[3];
const result = {
  errors: [], messages: [], coinsBefore: "", coinsAfter: "", level: "", started: "",
  denied: false, autoStarted: false, timedOut: false, commandRan: false, coinGlyph: false
};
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

function finish(bot) {
  result.won = result.messages.some((m) => m.includes("won the challenge"));
  const winner = result.messages.filter((m) => m.includes("won the challenge")).join("\n");
  result.coinGlyph = (winner.includes("\u26c3") || winner.includes("\ue009")) && winner.includes("Coins");
  // This bot never accepts the resource pack, so the private-use glyph must not be what it sees.
  result.coinFallback = winner.includes("\u26c3") && winner.includes("Coins") && !winner.includes("\ue009");
  try { fs.writeFileSync(OUT, JSON.stringify(result, null, 2)); } catch (e) { /* the shell reports a missing file */ }
  try { bot.quit(); } catch (e) { /* already gone */ }
  setTimeout(() => process.exit(0), 300);
}

const bot = mineflayer.createBot({
  host: "127.0.0.1", port: 25565, username: "Jumper", auth: "offline",
  version: process.env.BOT_VERSION || "1.21.4", hideErrors: false
});
bot.on("messagestr", (msg) => result.messages.push(msg));
bot.on("error", (e) => result.errors.push(e.message));
bot.on("kicked", (r) => result.errors.push("kicked " + (typeof r === "string" ? r : JSON.stringify(r))));

bot.once("login", () => {
  bot.physicsEnabled = false;
  const write = bot._client.write.bind(bot._client);
  bot._client.write = (name, data) => {
    if (name === "position" || name === "position_look" || name === "flying") return;
    write(name, data);
  };
  bot.rawWrite = write;
});

function nudge() {
  const p = bot.entity.position;
  bot.rawWrite("position_look", {
    x: p.x, y: p.y, z: p.z, yaw: bot.entity.yaw, pitch: bot.entity.pitch, onGround: true,
    flags: { onGround: true, hasHorizontalCollision: false }
  });
}

async function placeOak() {
  await rcon("setblock 203 -60 0 stone");
  await rcon("item replace entity Jumper weapon.mainhand with oak_log");
  await sleep(300);
  const ref = bot.blockAt(new Vec3(203, -60, 0));
  if (!ref || ref.name === "air") {
    result.placeError = "stone was not loaded";
    return false;
  }
  try {
    await bot.placeBlock(ref, new Vec3(1, 0, 0));
  } catch (e) {
    result.placeError = String(e && e.message || e);
    return false;
  }
  await sleep(400);
  const placed = bot.blockAt(new Vec3(204, -60, 0));
  result.placedBlock = placed ? placed.name : "missing";
  if (!placed || placed.name !== "oak_log") return false;
  try { await bot.dig(placed); } catch (e) { result.placeError = "dig " + (e && e.message || e); return false; }
  return true;
}

async function partialCobble() {
  await rcon("challenge start cobblestone");
  await sleep(500);
  for (let i = 0; i < 36; i++) await rcon("item replace entity Jumper container." + i + " with dirt 64");
  await rcon("item replace entity Jumper weapon.mainhand with wooden_pickaxe");
  for (let i = 0; i < 16; i++) {
    await rcon("setblock 201 -60 0 cobblestone");
    await sleep(200);
    const block = bot.blockAt(new Vec3(201, -60, 0));
    if (block && block.name !== "air") {
      try { await bot.dig(block); } catch (e) { result.partialError = String(e && e.message || e); }
    }
  }
  await sleep(800);
  await rcon("item replace entity Jumper container.0 with cobblestone 63");
  await sleep(800);
  bot.chat("/challenge");
  const first = await waitFor("1/20", 1, 4000);
  await rcon("item replace entity Jumper container.0 with cobblestone 63");
  await sleep(800);
  bot.chat("/challenge");
  const second = await waitFor("2/20", 1, 4000);
  const jumped = count("16/20") > 0 || count("15/20") > 0;
  result.partial = first && second && !jumped ? 2 : 0;
  result.partialDetail = { first, second, jumped };
  await rcon("challenge stop");
}

async function breakLog(options) {
  const nudgeFirst = !options || options.nudge !== false;
  await rcon("setblock 202 -60 0 oak_log");
  await rcon("item replace entity Jumper weapon.mainhand with wooden_axe");
  await sleep(600);
  // A position packet while creative, then two more later, gets the bot kicked.
  // The creative break is in range without one. The two survival breaks still send it.
  if (nudgeFirst) nudge();
  try { await bot.lookAt(new Vec3(202.5, -59.5, 0.5), true); } catch (e) { /* look is optional */ }
  await sleep(200);
  const block = bot.blockAt(new Vec3(202, -60, 0));
  result.block = block ? block.name : "missing";
  if (block && block.name !== "air") {
    try {
      await bot.dig(block);
      result.dug = block.name;
    } catch (e) {
      result.digError = String(e && e.message || e);
    }
  } else {
    result.digError = "oak log was not loaded at 202 -60 0";
  }
}

bot.once("spawn", async () => {
  try {
    await sleep(2500);
    // A Guest. The console (rcon) is the one allowed to start a challenge.
    for (const command of ["/challenge start oak-logs", "/challenge stop", "/challenge reload"]) {
      bot.chat(command);
      await sleep(700);
    }
    result.denied = count("don't have permission") >= 3;
    await rcon("forceload add 200 0");
    await rcon("tp Jumper 200.5 -60 0.5");
    await rcon("gamemode creative Jumper");
    await sleep(800);
    result.coinsBefore = await rcon("coins Jumper");
    const winsBefore = count("won the challenge");
    const seenBefore = count("First to finish");
    result.started = await rcon("challenge start oak-logs");
    result.creativeSaw = count("First to finish") > seenBefore || await waitFor("First to finish", 1, 5000);
    await breakLog({ nudge: false });
    result.creativeDug = result.dug;
    await sleep(1200);
    result.creativeIgnored = result.creativeSaw && result.creativeDug === "oak_log"
        && count("won the challenge") === winsBefore;
    await rcon("gamemode survival Jumper");
    await sleep(400);
    const winsAtPlace = count("won the challenge");
    const placed = await placeOak();
    await sleep(600);
    result.placeIgnored = placed && count("won the challenge") === winsAtPlace;
    await breakLog();
    await waitFor("won the challenge", 1, 8000);
    await sleep(1000);
    result.coinsAfter = await rcon("coins Jumper");
    result.level = await rcon("level Jumper");
    await partialCobble();

    // A short clock: it must open by itself, then end with no winner, then a command reward.
    if (SERVER) {
      fs.writeFileSync(SERVER + "/plugins/PHUWMC/challenges.yml", `
enabled: true
start-delay: 5s
min-interval: 10s
max-interval: 10s
cooldown: 10s
duration: 30s
min-players: 1
boss-bar: false
action-bar: false
guaranteed-xp: 15
reward-pool:
  cheer:
    type: command
    weight: 1
    min: 1
    max: 1
    text: "%xp% XP and :coin_gold: a cheer"
    command: "say %player% won the command reward"
challenges:
  oak-logs:
    enabled: true
    type: break
    blocks: [oak_log]
    count: 1
`);
      await rcon("challenge reload");
      result.autoStarted = await waitFor("First to finish", 1, 20000);
      result.timedOut = await waitFor("no winner", 1, 45000);
      result.secondStart = await rcon("challenge start oak-logs");
      await breakLog();
      result.commandRan = await waitFor("won the command reward", 1, 20000);
    }
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  finish(bot);
});
setTimeout(() => { result.errors.push("timed out"); finish(bot); }, 190000);
