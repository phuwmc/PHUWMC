// A player finishes a jump challenge. The server is seeded with a 3-jump challenge
// (see bot-test.sh) so this does not wait on the normal multi-minute timer.
const mineflayer = require("mineflayer");
const fs = require("fs");
const net = require("net");

const OUT = process.argv[2];
const result = { errors: [], messages: [], coinsBefore: "", coinsAfter: "", level: "", started: "" };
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

const bot = mineflayer.createBot({
  host: "127.0.0.1", port: 25565, username: "Jumper", auth: "offline",
  version: process.env.BOT_VERSION || "1.21.4", hideErrors: false
});
bot.on("messagestr", (msg) => result.messages.push(msg));
bot.on("error", (e) => result.errors.push(e.message));
bot.on("kicked", (r) => result.errors.push("kicked " + (typeof r === "string" ? r : JSON.stringify(r))));

function finish() {
  result.won = result.messages.some((m) => m.includes("won the challenge"));
  try { fs.writeFileSync(OUT, JSON.stringify(result, null, 2)); } catch (e) { /* reported by the shell */ }
  try { bot.quit(); } catch (e) { /* already gone */ }
  setTimeout(() => process.exit(0), 300);
}

bot.once("spawn", async () => {
  try {
    await sleep(4000);
    await rcon("gamemode survival Jumper");
    await rcon("tp Jumper 0.5 -60 0.5");
    await sleep(1000);
    result.coinsBefore = await rcon("coins Jumper");
    result.started = await rcon("challenge start jump");
    const deadline = Date.now() + 20000;
    while (Date.now() < deadline && !result.messages.some((m) => m.includes("won the challenge"))) {
      if (bot.entity && bot.entity.onGround) {
        bot.setControlState("jump", true);
        await sleep(350);
        bot.setControlState("jump", false);
        await sleep(400);
      } else {
        await sleep(200);
      }
    }
    await sleep(2000);
    result.coinsAfter = await rcon("coins Jumper");
    result.level = await rcon("level Jumper");
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  finish();
});
setTimeout(() => { result.errors.push("timed out before spawn"); finish(); }, 40000);
