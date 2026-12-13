// Two players near one animated NPC. "Looker" looks at it (so it greets Looker only); "Watcher" stands
// by. For each phase, what each client received for the model's display entities.
const mineflayer = require("mineflayer");
const fs = require("fs");
const net = require("net");
const crypto = require("crypto");
const OUT = process.argv[2];
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const result = { errors: [], notes: [], summary: [], phases: [], rcon: {} };
const NPC = { x: 0.5, y: -60, z: 0.5 };

function rcon(command) {
  return new Promise((resolve) => {
    const sock = net.connect(25576, "127.0.0.1");
    const packet = (id, type, body) => { const b = Buffer.from(body, "utf8"); const buf = Buffer.alloc(14 + b.length); buf.writeInt32LE(10 + b.length, 0); buf.writeInt32LE(id, 4); buf.writeInt32LE(type, 8); b.copy(buf, 12); return buf; };
    let got = Buffer.alloc(0), authed = false;
    const done = (v) => { try { sock.destroy(); } catch (e) { /* closed */ } resolve(v == null ? "" : String(v).replace(/§./g, "")); };
    sock.on("connect", () => sock.write(packet(1, 3, "bottest")));
    sock.on("data", (d) => {
      got = Buffer.concat([got, d]);
      while (got.length >= 4 && got.length >= got.readInt32LE(0) + 4) {
        const len = got.readInt32LE(0), body = got.slice(12, 4 + len - 2).toString("utf8");
        got = got.slice(4 + len);
        if (!authed) { authed = true; sock.write(packet(2, 2, command)); } else { done(body); }
      }
    });
    sock.on("error", () => done(""));
    setTimeout(() => done(""), 4000);
  });
}

function join(name) {
  const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: name, auth: "offline", version: process.env.BOT_VERSION || "1.21.4", hideErrors: false });
  const rec = { name, tracked: new Map(), types: {}, counts: {}, meta: [], particles: 0, messages: [], scales: {} };
  bot.once("login", () => { bot.physicsEnabled = false; });
  bot.on("error", (e) => result.errors.push(name + ": " + e.message));
  bot.on("kicked", (r) => result.errors.push(name + " kicked: " + JSON.stringify(r).slice(0, 300)));
  bot.on("messagestr", (m) => rec.messages.push(m));
  bot._client.on("packet", (data, meta) => {
    const n = meta.name;
    if (n === "spawn_entity") {
      const d = Math.hypot(data.x - NPC.x, data.y - NPC.y, data.z - NPC.z);
      const typeName = (bot.registry.entities[data.type] || {}).name || String(data.type);
      if (d < 4) { rec.tracked.set(data.entityId, typeName); rec.types[typeName] = (rec.types[typeName] || 0) + 1; }
      return;
    }
    if (n === "world_particles") { rec.particles++; return; }
    if (n === "entity_destroy") {
      for (const id of data.entityIds || []) if (rec.tracked.has(id)) { rec.counts.entity_destroy = (rec.counts.entity_destroy || 0) + 1; rec.tracked.delete(id); }
      return;
    }
    const id = data && data.entityId;
    if (id === undefined || !rec.tracked.has(id)) return;
    rec.counts[n] = (rec.counts[n] || 0) + 1;
    if (n === "entity_metadata") {
      const keys = (data.metadata || []).map((m) => m.key).sort((a, b) => a - b).join(",");
      if (rec.detail) {
        const v = {}; for (const m of data.metadata || []) v[m.key] = m.value;
        const r = (x) => (typeof x === "number" ? Math.round(x * 1000) / 1000 : x && typeof x === "object" ? Object.fromEntries(Object.entries(x).map(([k, y]) => [k, r(y)])) : x);
        rec.detail.push([Date.now() - rec.detailStart, id, r(v)]);
      }
      for (const m of data.metadata || []) if (m.key === 12 && m.value && typeof m.value === "object") rec.scales[[m.value.x, m.value.y, m.value.z].map((v) => Math.round(v * 100) / 100).join(",")] = 1;
      rec.meta.push({ keys, hash: crypto.createHash("md5").update(JSON.stringify(data.metadata, (k, v) => (typeof v === "bigint" ? String(v) : v))).digest("hex").slice(0, 8), type: rec.tracked.get(id) });
    }
  });
  return new Promise((resolve) => bot.once("spawn", () => resolve({ bot, rec })));
}

function snapshot(label, players) {
  const phase = { label };
  for (const { rec } of players) {
    const keyCounts = {};
    for (const m of rec.meta) keyCounts[m.keys] = (keyCounts[m.keys] || 0) + 1;
    phase[rec.name] = { packets: rec.counts, metadataPackets: rec.meta.length, distinctPayloads: new Set(rec.meta.map((m) => m.hash)).size, metadataKeys: keyCounts, particles: rec.particles, tracked: rec.tracked.size, types: { ...rec.types } };
    rec.counts = {}; rec.meta = []; rec.particles = 0;
  }
  result.phases.push(phase);
  const L = phase.Looker, W = phase.Watcher;
  result.summary.push(label.padEnd(46) + " Looker " + String(L.metadataPackets).padStart(5) + " (particles " + L.particles + ")  Watcher " + String(W.metadataPackets).padStart(5) + "  Looker keys " + JSON.stringify(L.metadataKeys));
  fs.writeFileSync(OUT, JSON.stringify(result, null, 1));
}

(async () => {
  try {
    const looker = await join("Looker");
    const watcher = await join("Watcher");
    const players = [looker, watcher];
    await sleep(4000);
    for (const n of ["Looker", "Watcher"]) { await rcon("verify " + n); await rcon("rank set " + n + " admin"); await rcon("op " + n); await rcon("gamemode creative " + n); }
    result.rcon.version = await rcon("version BetterModel");
    result.rcon.fancy = await rcon("version FancyNpcs");
    await rcon(`tp Looker ${NPC.x} ${NPC.y} ${NPC.z} 0 0`);
    await rcon(`tp Watcher 4.5 ${NPC.y} 4.5 135 0`);
    await sleep(1500);
    looker.bot.chat("/npc create greeter");
    await sleep(2500);
    if (process.env.LIVE_LIKE) {
      for (const c of ["/npc scale greeter 1.5", "/npc turn_to_player greeter true", "/npc show_in_tab greeter false", "/npc collidable greeter false"]) { looker.bot.chat(c); await sleep(700); }
      result.setupMessages = looker.rec.messages.slice(-8);
    }
    result.rcon.npcList = await rcon("npc list");
    // Away from the NPC (5.5 blocks: outside the 3-block reach), looking away from it.
    await rcon(`tp Looker ${NPC.x} ${NPC.y} 6.0 0 0`);
    for (let i = 0; i < 40; i++) {
      result.rcon.list = await rcon("npcanim list");
      if (/greeter/i.test(result.rcon.list) && !/waiting/i.test(result.rcon.list)) break;
      await sleep(1000);
    }
    await sleep(4000);
    snapshot("0 setup (model appears)", players);
    await sleep(6000);
    snapshot("1 idle, nobody looking (6 s)", players);
    // 2.5 blocks south of the NPC, facing north (towards it), slightly down.
    await rcon(`tp Looker ${NPC.x} ${NPC.y} 3.0 180 5`);
    await sleep(4000);
    snapshot("2 Looker looks: greeting (first 4 s; wave is 2.1 s)", players);
    await sleep(6000);
    snapshot("3 still looking, after the greeting (6 s)", players);
    // How smooth is it? For each display entity: the time until its next update, against the movement
    // duration it was given. Holding still between updates (gap longer than the duration) is the stutter.
    const measure = async (label, anim, ms, debug) => {
      await rcon("npcanim debug " + (debug || "off"));
      await sleep(3000);
      for (const p of players) { p.rec.detail = []; p.rec.detailStart = Date.now(); }
      if (anim) looker.bot.chat("/npcanim play " + anim);
      await sleep(ms);
      const out = { label };
      for (const p of players) {
        const d = p.rec.detail; p.rec.detail = null;
        const byId = {}; for (const x of d) (byId[x[1]] = byId[x[1]] || []).push(x);
        let hold = 0, moving = 0, gaps = {}, durs = {}, first = 1e9, last = 0;
        for (const list of Object.values(byId)) {
          for (let i = 0; i + 1 < list.length; i++) {
            const gap = Math.round((list[i + 1][0] - list[i][0]) / 50), dur = list[i][2][9] === undefined ? 1 : list[i][2][9];
            gaps[gap] = (gaps[gap] || 0) + 1; durs[dur] = (durs[dur] || 0) + 1;
            if (gap <= 12) { hold += Math.max(0, gap - dur); moving += Math.min(gap, dur); }
          }
          if (list.length) { first = Math.min(first, list[0][0]); last = Math.max(last, list[list.length - 1][0]); }
        }
        out[p.rec.name] = { packets: d.length, holdTicks: hold, movingTicks: moving, holdShare: Math.round(100 * hold / Math.max(1, hold + moving)) + "%", gapTicks: gaps, durations: durs };
      }
      result.smooth.push(out);
      fs.writeFileSync(OUT, JSON.stringify(result, null, 1));
    };
    result.smooth = [];
    await measure("idle only", null, 5000, "off");
    await measure("wave, for Looker only (as shipped)", "wave", 4500, "off");
    await measure("wave, for everyone", "wave", 4500, "global");
    await measure("wave, for Looker only, no blend", "wave", 4500, "noblend");
    await measure("celebrate, for Looker only (as shipped)", "celebrate", 5500, "off");
    await measure("celebrate, for everyone", "celebrate", 5500, "global");
    await measure("levitate, for Looker only (as shipped)", "levitate", 6500, "off");
    await measure("levitate, for everyone", "levitate", 6500, "global");
    await rcon("npcanim debug off");
    result.scalesSeen = { Looker: Object.keys(looker.rec.scales), Watcher: Object.keys(watcher.rec.scales) };
    result.lookerMessages = looker.rec.messages.slice(-6);
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  result.phases = undefined;
  fs.writeFileSync(OUT, JSON.stringify(result, null, 1));
  process.exit(0);
})();
