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
    // Every greeting in turn, through /npcanim play (Looker keeps looking at the NPC), then 4 quiet seconds.
    const LEN = { scout: 5.6, slash: 2.2, salute: 2.3, aha: 1.7, explode: 2.6, rebuild: 3.9, levitate: 4.4, leaves: 4.6, wave: 2.1, nod: 1.7, point: 2.3, celebrate: 3.1, jump: 1.5, flip: 1.9 };
    for (const [name, len] of Object.entries(LEN)) {
      looker.bot.chat("/npcanim play " + name);
      await sleep(len * 1000 + 600);
      snapshot("play " + name + " (" + len + " s)", players);
      await sleep(4000);
      snapshot("after " + name + " (4 s)", players);
    }
    // Exact values for one greeting: every display packet both players get, from 1 s before to 2 s after.
    for (const p of players) { p.rec.detail = []; p.rec.detailStart = Date.now(); }
    await sleep(1000);
    looker.bot.chat("/npcanim play wave");
    await sleep(4200);
    for (const p of players) {
      const d = p.rec.detail; p.rec.detail = null;
      const byId = {}; for (const x of d) (byId[x[1]] = byId[x[1]] || []).push(x);
      const ids = Object.keys(byId).sort((a, b) => byId[b].length - byId[a].length);
      const k8 = {}, k9 = {}; let bad = 0;
      for (const x of d) { if (8 in x[2]) k8[x[2][8]] = (k8[x[2][8]] || 0) + 1; if (9 in x[2]) k9[x[2][9]] = (k9[x[2][9]] || 0) + 1; if (/NaN|Infinity|null/.test(JSON.stringify(x[2]))) bad++; }
      result.detail = result.detail || {};
      result.detail[p.rec.name] = { packets: d.length, entities: ids.length, perEntity: ids.map((i) => i + ":" + byId[i].length).join(" "), interpolationDelay: k8, interpolationDuration: k9, badValues: bad,
        busiest: (byId[ids[0]] || []).slice(0, 400).map((x) => x[0] + " " + JSON.stringify(x[2])) };
    }
    // The same greeting twice in a row, the second while the first is still playing.
    looker.bot.chat("/npcanim play levitate"); await sleep(1500); looker.bot.chat("/npcanim play wave"); await sleep(6000);
    snapshot("levitate then wave 1.5 s later (7.5 s)", players);
    await sleep(4000);
    snapshot("after the overlap (4 s)", players);
    result.scalesSeen = { Looker: Object.keys(looker.rec.scales), Watcher: Object.keys(watcher.rec.scales) };
    result.lookerMessages = looker.rec.messages.slice(-6);
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  result.phases = undefined;
  fs.writeFileSync(OUT, JSON.stringify(result, null, 1));
  process.exit(0);
})();
