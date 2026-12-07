// A player breaks one oak log and wins that challenge.
// Movement packets are not sent: a client that walks is kicked ("invalid player movement")
// through ViaVersion, which is what happened when this bot tried to jump.
const mineflayer = require("mineflayer");
const { Vec3 } = require("vec3");
const fs = require("fs");
const net = require("net");

const OUT = process.argv[2];
const result = { errors: [], messages: [], coinsBefore: "", coinsAfter: "", level: "", started: "", summon: "" };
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

function finish(bot) {
  result.won = result.messages.some((m) => m.includes("won the challenge"));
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

// Tell the server the position it already has, so it accepts the block break.
function nudge() {
  const p = bot.entity.position;
  bot.rawWrite("position_look", {
    x: p.x, y: p.y, z: p.z, yaw: bot.entity.yaw, pitch: bot.entity.pitch, onGround: true,
    flags: { onGround: true, hasHorizontalCollision: false }
  });
}

bot.once("spawn", async () => {
  try {
    await sleep(3000);
    // Far from 0,0 so spawn protection (48 blocks) does not cancel the break.
    await rcon("forceload add 200 0");
    await rcon("tp Jumper 200.5 -60 0.5");
    await rcon("setblock 202 -60 0 oak_log");
    await rcon("gamemode survival Jumper");
    await sleep(1000);
    result.coinsBefore = await rcon("coins Jumper");
    result.started = await rcon("challenge start oak-logs");
    await sleep(800);
    nudge();
    await sleep(300);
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
    const deadline = Date.now() + 8000;
    while (Date.now() < deadline && !result.messages.some((m) => m.includes("won the challenge"))) {
      await sleep(200);
    }
    await sleep(1500);
    result.coinsAfter = await rcon("coins Jumper");
    result.level = await rcon("level Jumper");
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  finish(bot);
});
setTimeout(() => { result.errors.push("timed out before spawn"); finish(bot); }, 50000);
