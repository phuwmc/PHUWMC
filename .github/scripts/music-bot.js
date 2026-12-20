// Note Block Studio music (music.yml, plugins/PHUWMC/music/), heard by bots on the CI server.
//   node music-bot.js <out.json> <server dir>
// Two test songs are written as real .nbs files, put in the music folder and loaded with /music reload.
// Alpha and Beta stand in the lobby; Gamma joins later. Checked from the sound packets each bot gets:
// the notes arrive, at the song's tempo, in the "record" category; everyone hears the same notes; a
// late joiner hears the song from where it is; /music off, /music volume; another world with its own
// song (and the lobby's stopping there); the playlist moving on; and putting the folder back as it was.
const mineflayer = require("mineflayer");
const fs = require("fs");
const net = require("net");

const OUT = process.argv[2];
const SERVER = process.argv[3];
const MUSIC = SERVER + "/plugins/PHUWMC/music";
const CONFIG = SERVER + "/plugins/PHUWMC/music.yml";
const result = { errors: [], heard: {} };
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
      try { sock.destroy(); } catch (e) { /* closed */ }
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

// ---- A Note Block Studio file, format version 5 ----
function nbs(title, tempo, notes) {
  const parts = [];
  const u8 = (v) => parts.push(Buffer.from([v & 255]));
  const s16 = (v) => { const b = Buffer.alloc(2); b.writeUInt16LE(v & 0xffff); parts.push(b); };
  const i32 = (v) => { const b = Buffer.alloc(4); b.writeInt32LE(v); parts.push(b); };
  const str = (s) => { const b = Buffer.from(s, "utf8"); i32(b.length); parts.push(b); };
  const last = Math.max(...notes.map((n) => n.tick));
  s16(0); u8(5); u8(16); s16(last + 1); s16(1);
  str(title); str("Bot"); str("Test Composer"); str("");
  s16(Math.round(tempo * 100)); u8(0); u8(10); u8(4);
  for (let i = 0; i < 5; i++) i32(0);
  str(""); u8(0); u8(0); s16(0);
  let tick = -1;
  for (const n of notes) {
    s16(n.tick - tick); tick = n.tick;
    s16(1); u8(n.inst); u8(n.key); u8(100); u8(100); s16(0);
    s16(0);
  }
  s16(0);
  str("Layer"); u8(0); u8(100); u8(100);
  u8(0);
  return Buffer.concat(parts);
}

const RECORD = 2; // Minecraft's sound category "record" (the Jukebox/Note Blocks slider)
const bots = [];
function join(name) {
  return new Promise((resolve) => {
    const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: name, auth: "offline",
      version: process.env.BOT_VERSION || "1.21.4", hideErrors: false });
    const heard = (result.heard[name] = []);
    bot.on("error", (e) => result.errors.push(name + ": " + e.message));
    bot.on("kicked", (r) => result.errors.push(name + " kicked " + (typeof r === "string" ? r : JSON.stringify(r))));
    bot.once("login", () => { bot.physicsEnabled = false; });
    const write = bot._client.write.bind(bot._client);
    bot._client.write = (n, data) => {
      if (n === "position" || n === "position_look" || n === "look" || n === "flying") return;
      write(n, data);
    };
    bot._client.on("sound_effect", (p) => {
      if (p.soundCategory === RECORD || p.soundCategory === "record") heard.push({ t: Date.now(), pitch: Math.round(p.pitch * 1000) / 1000, volume: p.volume });
    });
    bot.messages = [];
    bot.on("messagestr", (m) => bot.messages.push(m));
    bots.push(bot);
    bot.once("spawn", () => resolve(bot));
    setTimeout(() => resolve(bot), 20000);
  });
}

const between = (name, from, to) => result.heard[name].filter((h) => h.t >= from && h.t < to);

function finish() {
  try { fs.writeFileSync(OUT, JSON.stringify(result, null, 2)); } catch (e) { /* reported by the shell */ }
  for (const b of bots) { try { b.quit(); } catch (e) { /* gone */ } }
  setTimeout(() => process.exit(0), 300);
}

(async () => {
  let configBefore = null;
  try {
    // Song one: 30 seconds at 10 ticks a second, a note every tick. The key rises by one each
    // second (F#3 = pitch 0.5 in the first second), so a pitch tells how far into the song it is.
    const one = [];
    for (let t = 0; t < 300; t++) one.push({ tick: t, inst: t % 5, key: 33 + Math.floor(t / 10) % 25 });
    // Song two: 1.5 seconds of the highest note (pitch 2.0), for the other world.
    const two = [];
    for (let t = 0; t < 15; t++) two.push({ tick: t, inst: 0, key: 57 });
    fs.mkdirSync(MUSIC, { recursive: true });
    fs.writeFileSync(MUSIC + "/Bot Song One.nbs", nbs("Bot Song One", 10, one));
    fs.writeFileSync(MUSIC + "/bot-song-two.nbs", nbs("Bot Song Two", 10, two));
    fs.writeFileSync(MUSIC + "/broken.nbs", Buffer.from([1, 2, 3]));
    configBefore = fs.existsSync(CONFIG) ? fs.readFileSync(CONFIG, "utf8") : null;
    fs.writeFileSync(CONFIG, [
      "players-start-with-music-on: true", "volume: 1.0", "stereo: true", "gap-seconds: 1",
      "lobby:", "  songs: [bot_song_one]", "  order: in-order", "  worlds: [world]",
      "waiting:", "  songs: []", "podium:", "  songs: []",
      "games:", "  default:", "    songs: []",
      "worlds:", "  world_nether:", "    songs: [bot_song_two]", "    order: in-order",
      "regions: {}", ""].join("\n"));
    result.reload = await rcon("music reload");
    result.list = await rcon("music list");

    const alpha = await join("Alpha");
    const beta = await join("Beta");
    for (const n of ["Alpha", "Beta"]) {
      await rcon("execute in minecraft:overworld run tp " + n + " 0.5 -60 0.5");
    }
    const start = Date.now();
    await sleep(6000);
    // ---- Gamma joins about 6 seconds into the song ----
    const gammaJoin = Date.now();
    await join("Gamma");
    await rcon("execute in minecraft:overworld run tp Gamma 0.5 -60 0.5");
    await sleep(3000);
    const now = Date.now();
    result.alphaFirst = result.heard.Alpha.slice(0, 5);
    result.gammaFirst = result.heard.Gamma.slice(0, 5);
    result.gammaJoinedAfterMs = gammaJoin - start;
    // Alpha's and Beta's notes in the same 3 seconds: each of Alpha's has a Beta note of the same pitch within 60 ms.
    const aw = between("Alpha", start + 1500, start + 4500);
    result.inStep = aw.filter((a) => result.heard.Beta.some((b) => b.pitch === a.pitch && Math.abs(b.t - a.t) < 60)).length;
    result.inStepOf = aw.length;
    // Gamma's first note matches what Alpha heard at that moment: the song carried on, it didn't start again for Gamma.
    const g0 = result.heard.Gamma[0];
    result.gammaInStep = !!g0 && result.heard.Alpha.some((a) => a.pitch === g0.pitch && Math.abs(a.t - g0.t) < 150);
    // Gaps between notes: one song tick is 100 ms at 10 ticks a second.
    const times = between("Alpha", start + 1000, now).map((h) => h.t);
    const gaps = [];
    for (let i = 1; i < times.length; i++) gaps.push(times[i] - times[i - 1]);
    gaps.sort((a, b) => a - b);
    result.medianGapMs = gaps.length ? gaps[Math.floor(gaps.length / 2)] : null;
    result.alphaCount = result.heard.Alpha.length;

    // ---- Beta switches music off, then on at half volume ----
    beta.chat("/music off");
    await sleep(1500);
    const offFrom = Date.now();
    await sleep(2500);
    result.betaWhileOff = between("Beta", offFrom, Date.now()).length;
    result.alphaWhileBetaOff = between("Alpha", offFrom, Date.now()).length;
    beta.chat("/music volume 50");
    beta.chat("/music on");
    await sleep(1500);
    const halfFrom = Date.now();
    await sleep(2000);
    const vb = between("Beta", halfFrom, Date.now()).map((h) => h.volume);
    const va = between("Alpha", halfFrom, Date.now()).map((h) => h.volume);
    result.betaHalfVolume = vb.length ? Math.max(...vb) : null;
    result.alphaVolume = va.length ? Math.max(...va) : null;
    result.betaMessages = beta.messages.filter((m) => /music|Music/.test(m));

    // ---- Beta goes to the Nether: the lobby's song stops, that world's own song plays, and again after it ends ----
    await rcon("execute in minecraft:the_nether run tp Beta 0.5 130 0.5");
    await sleep(1500);
    const netherFrom = Date.now();
    await sleep(6000);
    const nether = between("Beta", netherFrom, Date.now());
    result.netherPitches = [...new Set(nether.map((h) => h.pitch))];
    // Bursts of song two: 1.5 s of notes, 1 s of quiet, then the playlist starts it again.
    let bursts = 0, lastT = 0;
    for (const h of nether) {
      if (h.t - lastT > 600) bursts++;
      lastT = h.t;
    }
    result.netherBursts = bursts;
    await rcon("execute in minecraft:overworld run tp Beta 0.5 -60 0.5");
    await sleep(1500);
    const backFrom = Date.now();
    await sleep(1500);
    result.backInLobby = between("Beta", backFrom, Date.now()).length;
    result.info = await rcon("music info");
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  // Put the server back as it was: no test songs, the music.yml from before.
  try {
    for (const f of ["Bot Song One.nbs", "bot-song-two.nbs", "broken.nbs"]) {
      try { fs.unlinkSync(MUSIC + "/" + f); } catch (e) { /* gone */ }
    }
    if (configBefore != null) fs.writeFileSync(CONFIG, configBefore);
    result.reloadAfter = await rcon("music reload");
  } catch (e) {
    result.errors.push("cleanup: " + e.message);
  }
  finish();
})();
setTimeout(() => { result.errors.push("timed out"); finish(); }, 110000);
