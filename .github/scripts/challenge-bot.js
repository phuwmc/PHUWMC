// Chat challenges. A Guest sees a question, answers wrongly, answers while muted (which can't
// win), then, in creative mode, answers correctly in odd capitals and spacing and wins once. Then a question
// starts on its own and times out, and a made-up sum is answered for a command reward.
// Movement packets are not sent: a client that walks is kicked ("invalid player movement").
const mineflayer = require("mineflayer");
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
  result.won = result.messages.some((m) => m.includes("answered first"));
  const winner = result.messages.filter((m) => m.includes("answered first")).join("\n");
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


bot.once("spawn", async () => {
  try {
    await sleep(2500);
    // A Guest. The console (rcon) is the one allowed to start a challenge.
    for (const command of ["/phuwmc challenge start whale", "/phuwmc challenge stop", "/phuwmc challenge reload"]) {
      bot.chat(command);
      await sleep(700);
    }
    result.denied = count("don't have permission") >= 3;
    result.coinsBefore = await rcon("coins Jumper");
    result.bossBars = 0;
    bot._client.on("boss_bar", (p) => { if (JSON.stringify(p).toLowerCase().includes("largest animal")) result.bossBars++; });
    const seen = count("Chat challenge:");
    result.started = await rcon("phuwmc challenge start whale");
    result.saw = count("Chat challenge:") > seen || await waitFor("Chat challenge:", 1, 5000);
    result.status = await rcon("phuwmc challenge status");
    // A wrong answer, and the right words inside a longer sentence: neither wins.
    bot.chat("red whale"); await sleep(2600);
    bot.chat("is it the blue whale"); await sleep(2600);
    result.wrongIgnored = count("answered first") === 0;
    // A muted player's message never reaches chat, so it can't win.
    result.muted = await rcon("mute Jumper 1m testing");
    await sleep(600);
    bot.chat("whale"); await sleep(2600);
    result.mutedIgnored = count("answered first") === 0;
    await rcon("unmute Jumper"); await sleep(800);
    // Any game mode can answer: the owner testing in creative wins like anyone else.
    await rcon("gamemode creative Jumper"); await sleep(1200);
    // Capitals, doubled spaces and a full stop don't matter.
    bot.chat("BLUE   Whale.");
    result.wonIt = await waitFor("answered first", 1, 8000);
    await sleep(1200);
    // Answering again after it is won pays nothing more. (Different words each time: the spam filter stops repeats.)
    await sleep(1500);
    bot.chat("a blue whale"); await sleep(1500);
    bot.chat("Whale!"); await sleep(1500);
    result.winsAfterRepeat = count("answered first");
    result.coinsAfter = await rcon("coins Jumper");
    result.level = await rcon("phuwmc level Jumper");

    // A short clock: a question is asked by itself, nobody answers, the answer is shown; then a sum for a command reward.
    if (SERVER) {
      fs.writeFileSync(SERVER + "/plugins/PHUWMC/challenges.yml", `
enabled: true
start-delay: 5s
min-interval: 10s
max-interval: 10s
cooldown: 10s
time-limit: 15s
min-players: 1
guaranteed-xp: 15
reward-pool:
  cheer:
    type: command
    weight: 1
    min: 1
    max: 1
    text: "%xp% XP and :coin_gold: a cheer"
    command: "say %player% won the command reward"
math:
  enabled: false
  weight: 0
questions:
  whale:
    question: "What is the largest animal on Earth?"
    answers: ["Blue Whale", "whale"]
`);
      await rcon("phuwmc challenge reload");
      result.autoStarted = await waitFor("Chat challenge:", 1, 20000);
      result.timedOut = await waitFor("Nobody answered in time. The answer was Blue Whale", 1, 30000);
      const before = result.messages.length;
      result.mathStart = await rcon("phuwmc challenge start math");
      await waitFor("What is", 1, 5000);
      const asked = result.messages.slice(before).find((m) => /What is \d+ [+x-] \d+\?/.test(m)) || "";
      const m = asked.match(/What is (\d+) ([+x-]) (\d+)\?/);
      result.mathAsked = asked;
      if (m) {
        const a = Number(m[1]), b = Number(m[3]);
        bot.chat(String(m[2] === "+" ? a + b : m[2] === "-" ? a - b : a * b));
      }
      result.commandRan = await waitFor("won the command reward", 1, 20000);
    }
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  finish(bot);
});
setTimeout(() => { result.errors.push("timed out"); finish(bot); }, 140000);
