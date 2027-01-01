// Gameplay features played by bots on the CI server, in two phases around a server restart.
//   node gameplay-bot.js A <out-a.json> <console.log>   sleep, homes, /back, /tpa, staff /tp, a grave is made
//   node gameplay-bot.js B <out-b.json> <console.log> <out-a.json>   after the restart: homes and the grave
//                                                                     are still there, the grave is collected; portals
const mineflayer = require("mineflayer");
const { Vec3 } = require("vec3");
const fs = require("fs");
const net = require("net");

const PHASE = process.argv[2];
const OUT = process.argv[3];
const CONSOLE = process.argv[4];
const result = { errors: [], players: {}, rcon: {} };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const NOT_TEXT = new Set(["string", "compound", "list", "byte", "int", "short", "long", "float", "double", "end"]);
function deepText(o, out = []) {
  if (o === null || o === undefined) return out;
  if (typeof o === "string") {
    if (!NOT_TEXT.has(o) && !/^#[0-9a-fA-F]{6}$/.test(o) && !/^[a-z_]+$/.test(o)) {
      // "[1]" is a level, not a list.
      if (!/^\[\d+\]$/.test(o)) try { const j = JSON.parse(o); if (typeof j === "object") return deepText(j, out); } catch (e) { /* plain */ }
      out.push(o);
    }
    return out;
  }
  if (Array.isArray(o)) { o.forEach((x) => deepText(x, out)); return out; }
  if (typeof o === "object") for (const [k, v] of Object.entries(o)) { if (!["color", "font", "type", "insertion"].includes(k)) deepText(v, out); }
  return out;
}
function snapshot(window) {
  const items = {};
  window.slots.forEach((it, i) => { if (it && i < window.inventoryStart) items[i] = deepText([it.customName, it.components, it.nbt]).join(""); });
  return { title: deepText(window.title).join(""), items };
}
function nextWindow(bot, ms = 5000) {
  return new Promise((resolve) => {
    const t = setTimeout(() => resolve(null), ms);
    bot.once("windowOpen", (w) => { clearTimeout(t); setTimeout(() => resolve(w), 600); });
  });
}

function rcon(command) {
  return new Promise((resolve) => {
    const sock = net.connect(25576, "127.0.0.1");
    const packet = (id, type, body) => {
      const b = Buffer.from(body, "utf8");
      const buf = Buffer.alloc(14 + b.length);
      buf.writeInt32LE(10 + b.length, 0); buf.writeInt32LE(id, 4); buf.writeInt32LE(type, 8);
      b.copy(buf, 12); return buf;
    };
    let got = Buffer.alloc(0), authed = false;
    const done = (v) => { try { sock.destroy(); } catch (e) { } resolve(v === null ? null : String(v).replace(/§./g, "")); };
    setTimeout(() => done(null), 8000);
    sock.on("connect", () => sock.write(packet(1, 3, "bottest")));
    sock.on("data", (d) => {
      got = Buffer.concat([got, d]);
      while (got.length >= 4 && got.length >= got.readInt32LE(0) + 4) {
        const len = got.readInt32LE(0), id = got.readInt32LE(4);
        const body = got.slice(12, 4 + len - 2).toString("utf8");
        got = got.slice(4 + len);
        if (!authed) {
          if (id === -1) return done(null);
          authed = true; sock.write(packet(2, 2, command));
        } else return done(body);
      }
    });
    sock.on("error", (e) => { result.errors.push("rcon: " + e.message); done(null); });
  });
}
async function rc(key, command) {
  const r = await rcon(command);
  (result.rcon[key] = result.rcon[key] || []).push(r);
  return r || "";
}

function join(name, acceptPack) {
  return new Promise((resolve) => {
    const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: name, auth: "offline",
      version: process.env.BOT_VERSION || "1.21.4", hideErrors: false });
    const rec = (result.players[name] = { messages: [], actionbars: [], commands: [] });
    bot.once("login", () => { bot.physicsEnabled = false; });
    if (acceptPack) {
      bot._client.on("add_resource_pack", (p) => {
        const status = (code) => bot._client.write("resource_pack_receive", { uuid: p.uuid, result: code });
        status(3); // accepted
        status(4); // downloaded
        status(0); // successfully loaded
      });
    }
    const write = bot._client.write.bind(bot._client);
    bot._client.write = (n, data) => {
      if (n === "position" || n === "position_look" || n === "look" || n === "flying") return;
      write(n, data);
    };
    bot.rawWrite = write;
    for (const packet of ["sound_effect", "entity_sound_effect"]) {
      bot._client.on(packet, (p) => { (rec.sounds = rec.sounds || []).push({ t: Date.now(), category: p.soundCategory, volume: p.volume, pitch: p.pitch }); });
    }
    bot._client.on("packet", (data, meta) => {
      if (meta.name === "action_bar" || meta.name === "set_action_bar_text" || (meta.name === "system_chat" && (data.isActionBar || data.overlay))) {
        rec.actionbars.push(deepText(data).join(""));
      }
      // The HUD sidebar: its title (objective) and lines (scores), as sent.
      if (meta.name === "scoreboard_objective") (rec.sidebarTitles = rec.sidebarTitles || []).push(deepText(data.displayText !== undefined ? data.displayText : data).join(""));
      if (meta.name === "scoreboard_score") (rec.sidebar = rec.sidebar || []).push(deepText(data).join(""));
      if (meta.name === "playerlist_header") rec.tabHeader = deepText(data.header).join("");
      // Tab list names, as sent (player_info "update display name" entries).
      if (meta.name === "player_info") for (const e of (data.data || [])) if (e && e.displayName) (rec.tabNames = rec.tabNames || []).push(deepText(e.displayName).join(""));
      if (meta.name === "acknowledge_player_digging" || meta.name === "block_changed_ack") (rec.acks = rec.acks || []).push(data.sequenceId || data.sequence || 1);
    });
    bot.on("messagestr", (msg, position) => {
      if (position === "game_info") rec.actionbars.push(msg); else rec.messages.push(msg);
    });
    bot._client.on("declare_commands", (packet) => {
      try {
        const root = packet.nodes[packet.rootIndex];
        rec.commands = root.children.map((i) => packet.nodes[i].extraNodeData && packet.nodes[i].extraNodeData.name).filter(Boolean);
      } catch (e) { }
    });
    bot.on("kicked", (r) => { rec.kicked = typeof r === "string" ? r : JSON.stringify(r); });
    bot.on("error", (e) => result.errors.push(name + " error: " + e.message));
    bot.once("spawn", () => resolve(bot));
    setTimeout(() => resolve(bot), 20000);
  });
}
async function say(bot, text, wait = 1800) { bot.chat(text); await sleep(wait); }
// Tell the server exactly where the bot is (the server's own idea of it), so it accepts block clicks.
function nudge(bot) {
  try {
    const p = bot.entity.position;
    bot.rawWrite("position_look", { x: p.x, y: p.y, z: p.z, yaw: bot.entity.yaw, pitch: bot.entity.pitch, onGround: true,
      flags: { onGround: true, hasHorizontalCollision: false } });
  } catch (e) { result.errors.push("nudge: " + e.message); }
}
async function use(bot, block, face) {
  nudge(bot);
  await sleep(300);
  await bot.activateBlock(block, face);
}
const pos = (bot) => bot.entity ? { x: +bot.entity.position.x.toFixed(2), y: +bot.entity.position.y.toFixed(2), z: +bot.entity.position.z.toFixed(2) } : null;

// The test portal: a staircase-shaped inside (not a rectangle), in the plane z = Z0.
const PX = 10, PY = -59, PZ = 10;
const INSIDE = [[0, 0], [1, 0], [2, 0], [0, 1], [1, 1], [0, 2]];
function frameOf(inside) {
  const key = (c) => c[0] + "," + c[1];
  const set = new Set(inside.map(key)), frame = new Map();
  for (const [x, y] of inside) for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) {
    const n = [x + dx, y + dy];
    if (!set.has(key(n))) frame.set(key(n), n);
  }
  return [...frame.values()];
}

async function phaseA() {
  const sleeper = await join("Sleeper");
  const walker = await join("Walker");
  const staff = await join("Staffer", true);
  await sleep(5000);
  await rc("setup", "tp Sleeper 0.5 -60 -1.5");
  await rc("setup", "tp Walker 3.5 -60 -0.5");
  await rc("setup", "tp Staffer -4.5 -60 -0.5");
  await sleep(1500);

  // ---- Multiplayer sleep: 1 of 3 players (25% rounds up to 1) skips the night and the rain ----
  await rc("sleep", "setblock 0 -60 0 minecraft:red_bed[facing=south,part=foot]");
  await rc("sleep", "setblock 0 -60 1 minecraft:red_bed[facing=south,part=head]");
  // PHUWMC keeps the weather and time as an admin set them: give Minecraft its own back for this test.
  await rc("weathertime", "setweather cycle");
  await rc("weathertime", "settime cycle");
  await rc("sleep", "weather rain");
  await rc("sleep", "time set 13000");
  await sleep(1500);
  try {
    nudge(sleeper);
    await sleep(300);
    await sleeper.sleep(sleeper.blockAt(new Vec3(0, -60, 0)));
    result.slept = true;
  } catch (e) { result.errors.push("sleep: " + e.message); }
  await sleep(9000);
  result.sleepLog = (fs.readFileSync(CONSOLE, "utf8").match(/\[Sleep\].*/g) || []).slice(-5);

  // ---- Homes ----
  await say(walker, "/home set base");
  await say(walker, "/home set second");      // a Guest may have 1
  await say(walker, "/home set list");        // a command word
  await say(walker, "/home list");
  await rc("homes", "rank set Walker patron");
  await sleep(1000);
  await say(walker, "/home set two");
  await say(walker, "/home set three");
  await say(walker, "/home set four");        // Patron: 3
  await rc("homes", "tp Walker 40.5 -60 40.5");
  await sleep(1500);
  await say(walker, "/home base", 2500);
  result.afterHome = pos(walker);

  // ---- /back: back to 40.5 -60 40.5, after confirming, for 5 coins ----
  result.coinsBefore = await rc("back", "coins Walker");
  await say(walker, "/back");
  await say(walker, "/back confirm", 300);
  await say(walker, "/back confirm", 300);    // again: already teleporting
  await sleep(5000);
  result.afterBack = pos(walker);
  result.coinsAfter = await rc("back", "coins Walker");
  // Moving during the countdown cancels it, and no coins are taken.
  await say(walker, "/back");
  await say(walker, "/back confirm", 1000);
  await rc("back", "tp Walker 41.5 -60 40.5");
  await sleep(4000);
  result.coinsAfterCancel = await rc("back", "coins Walker");

  // ---- /tpa ----
  // PHUWMC's own sounds use the "master" category (0); ambient sounds (ambient-sounds.yml) are not counted.
  const soundsSince = (name, t) => ((result.players[name] || {}).sounds || [])
    .filter((x) => x.t >= t && (x.category === undefined || x.category === 0 || x.category === "master"))
    // Not the announcements' chime (announcements.yml: volume 0.4, pitch 1.4), which comes every 20 seconds here.
    .filter((x) => !(Math.abs((x.volume ?? 0) - 0.4) < 0.01 && Math.abs((x.pitch ?? 0) - 1.4) < 0.01)).length;
  const tpaAt = Date.now();
  await say(walker, "/tpa Sleeper", 1500);
  result.tpaRequestSounds = soundsSince("Sleeper", tpaAt);
  await say(sleeper, "/tpaccept", 5000);
  result.afterTpa = pos(walker);
  result.sleeperPos = pos(sleeper);
  await say(sleeper, "/tpa Walker", 1500);
  await say(walker, "/tpdeny", 1500);
  await say(sleeper, "/tptoggle", 1000);
  await sleep(10500); // past the request cooldown
  const blockedAt = Date.now();
  await say(walker, "/tpa Sleeper", 1500);
  result.tpaBlockedSounds = soundsSince("Sleeper", blockedAt);

  // ---- Staff-only /tp ----
  await say(walker, "/tp Staffer", 1500);     // a Guest (now Patron): unknown command
  await rc("tp", "tp Walker 20.5 -60 -20.5");
  await sleep(1500);
  await say(staff, "/tp Walker", 2500);
  result.staffAfterTp = pos(staff);
  await rc("tp", "tp Staffer -30.5 -60 -30.5");
  await sleep(1500);
  const w = nextWindow(staff);
  staff.chat("/mod Walker");
  const win = await w;
  result.modMenu = win ? snapshot(win) : null;
  if (win) {
    const slot = Object.keys(result.modMenu.items).find((k) => result.modMenu.items[k].startsWith("Teleport to Walker"));
    result.tpButton = slot !== undefined;
    if (slot !== undefined) {
      try { await staff.clickWindow(Number(slot), 0, 0); } catch (e) { result.errors.push("click tp: " + e.message); }
    }
  }
  await sleep(3000);
  result.staffAfterGui = pos(staff);
  result.walkerPos = pos(walker);

  // ---- A grave: Walker dies with named, enchanted items ----
  await rc("grave", "clear Walker");
  await rc("grave", 'give Walker minecraft:diamond_sword[minecraft:custom_name={text:"Grave Test Blade",italic:false},minecraft:lore=[{text:"line one"}],minecraft:enchantments={"minecraft:sharpness":5}] 1');
  await rc("grave", "give Walker minecraft:cobblestone 64");
  await rc("grave", "tp Walker 2.5 -60 -6.5");
  await sleep(1500);
  await rc("grave", "kill Walker");
  await sleep(4000);
  const log = fs.readFileSync(CONSOLE, "utf8");
  const m = [...log.matchAll(/\[Graves\] Walker's grave #(\d+) at (\S+) (-?\d+) (-?\d+) (-?\d+) holds (\d+) item/g)].pop();
  if (m) {
    result.grave = { id: +m[1], world: m[2], x: +m[3], y: +m[4], z: +m[5], items: +m[6] };
    const g = result.grave;
    result.graveBlock = await rc("grave", `execute if block ${g.x} ${g.y} ${g.z} minecraft:player_head`);
    await rc("grave", `tp Sleeper ${g.x + 0.5} ${g.y} ${g.z + 2.5}`);
    await sleep(2000);
    try { await use(sleeper, sleeper.blockAt(new Vec3(g.x, g.y, g.z))); } catch (e) { result.errors.push("sleeper click grave: " + e.message); }
    await sleep(2000);
    result.graveBlockAfterOther = await rc("grave", `execute if block ${g.x} ${g.y} ${g.z} minecraft:player_head`);
  }
  for (const b of [sleeper, walker, staff]) b.quit();
  await sleep(1500);
}

async function phaseB(prev) {
  const g = prev.grave;
  const walker = await join("Walker");
  await sleep(5000);
  await say(walker, "/home list");
  await say(walker, "/back");
  if (g) {
    result.graveBlockAfterRestart = await rc("grave", `execute if block ${g.x} ${g.y} ${g.z} minecraft:player_head`);
    await rc("grave", `tp Walker ${g.x + 0.5} ${g.y} ${g.z + 2.5}`);
    await sleep(2500);
    result.nameAbove = Object.values(walker.entities).filter((e) => e.name === "text_display").map((e) => deepText(e.metadata).join("")).filter((t) => t.includes("grave"));
    try { await use(walker, walker.blockAt(new Vec3(g.x, g.y, g.z))); } catch (e) { result.errors.push("walker click grave: " + e.message); }
    await sleep(2500);
    // One part at a time: the whole item is printed shortened ("...") when it is long.
    result.sword = [];
    for (const part of ['"minecraft:custom_name"', '"minecraft:lore"', '"minecraft:enchantments"']) {
      result.sword.push(await rc("grave", `data get entity Walker Inventory[{id:"minecraft:diamond_sword"}].components.${part}`));
    }
    result.sword = result.sword.join(" | ");
    result.cobble = await rc("grave", 'data get entity Walker Inventory[{id:"minecraft:cobblestone"}].count');
    result.graveBlockAfterCollect = await rc("grave", `execute if block ${g.x} ${g.y} ${g.z} minecraft:player_head`);
    result.graveList = await rc("grave", "graves list Walker");
  }

  // ---- A custom-shaped Nether portal ----
  const frame = frameOf(INSIDE);
  for (const [x, y] of frame) {
    const block = x === 1 && y === -1 ? "minecraft:crying_obsidian" : "minecraft:obsidian";
    await rc("portal", `setblock ${PX + x} ${PY + y} ${PZ} ${block}`);
  }
  // A second frame with one block missing (a gap): must not light.
  const LX = 30;
  for (const [x, y] of frame.filter(([x, y]) => !(x === 0 && y === 3))) await rc("portal", `setblock ${LX + x} ${PY + y} ${PZ} minecraft:obsidian`);
  await rc("portal", "give Walker minecraft:flint_and_steel 2");
  await sleep(1000);
  const flint = () => walker.inventory.items().find((i) => i.name === "flint_and_steel");
  for (const [X, key] of [[PX, "lit"], [LX, "leaky"]]) {
    await rc("portal", `tp Walker ${X + 0.5} -60 ${PZ - 1.5}`);
    await sleep(2000);
    try {
      if (flint()) await walker.equip(flint(), "hand");
      await use(walker, walker.blockAt(new Vec3(X, PY - 1, PZ)), new Vec3(0, 1, 0));
    } catch (e) { result.errors.push("light " + key + ": " + e.message); }
    await sleep(2000);
    result[key] = [];
    for (const [x, y] of INSIDE) result[key].push(await rcon(`execute if block ${X + x} ${PY + y} ${PZ} minecraft:nether_portal`));
  }
  // Travel stays vanilla: a pig walks through to the Nether.
  await rc("portal", `summon minecraft:pig ${PX + 0.5} ${PY} ${PZ + 0.5} {Tags:["portaltest"],NoAI:1b}`);
  // Look every second: the Nether chunk it arrives in only stays loaded for 15 seconds (no player there).
  for (let i = 0; i < 20; i++) {
    await sleep(1000);
    result.pigInNether = await rcon('execute in minecraft:the_nether positioned 0 64 0 if entity @e[tag=portaltest,distance=0..100000]');
    result.pigInOverworld = await rcon('execute in minecraft:overworld positioned 0 -60 0 if entity @e[tag=portaltest,distance=0..100000]');
    if ((result.pigInNether || "").includes("Test passed")) { result.pigSeconds = i + 1; break; }
  }
  result.pigNetherPortal = await rcon('execute in minecraft:the_nether positioned 1 64 1 if block ~ ~ ~ minecraft:nether_portal');
  result.portalStill = await rcon(`execute if block ${PX} ${PY} ${PZ} minecraft:nether_portal`);
  walker.quit();
  await sleep(1000);
}

(async () => {
  try {
    if (PHASE === "A") await phaseA();
    else await phaseB(JSON.parse(fs.readFileSync(process.argv[5], "utf8")));
  } catch (e) {
    result.errors.push("run: " + (e && e.stack || e));
  }
  fs.writeFileSync(OUT, JSON.stringify(result, null, 2));
  process.exit(0);
})();
