// Custom death messages (death-messages.yml), played by bots on the CI server.
//   node death-bot.js <out.json> <server dir>
// Diver dies in several ways (fall, lava, /kill, a named zombie, a creeper, another player with a
// diamond sword); every death must give exactly one message, from death-messages.yml, never Minecraft's.
// Each respawn lands on a random block of the 3x3 spawn pad (spawn.yml teleport.spread-radius: 1).
const mineflayer = require("mineflayer");
const fs = require("fs");
const net = require("net");

const OUT = process.argv[2];
const SERVER = process.argv[3];
const result = { errors: [], messages: [], deaths: {}, respawns: [] };
let diverBot = null;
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

function join(name, onMessage) {
  return new Promise((resolve) => {
    const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: name, auth: "offline",
      version: process.env.BOT_VERSION || "1.21.4", hideErrors: false });
    if (onMessage) bot.on("messagestr", onMessage);
    bot.on("error", (e) => result.errors.push(name + ": " + e.message));
    bot.on("kicked", (r) => result.errors.push(name + " kicked " + (typeof r === "string" ? r : JSON.stringify(r))));
    bot.once("login", () => { bot.physicsEnabled = false; });
    // Movement packets from a bot with physics off get it kicked for invalid movement, so they are dropped.
    const write = bot._client.write.bind(bot._client);
    bot._client.write = (n, data) => {
      if (n === "position" || n === "position_look" || n === "look" || n === "flying") return;
      write(n, data);
    };
    bot.once("spawn", () => resolve(bot));
    setTimeout(() => resolve(bot), 20000);
  });
}

// Every chat line Diver gets after a death that mentions Diver.
async function die(key, commands, wait = 3000) {
  // Away from spawn (spawn protection would stop the damage); a respawn puts Diver back at spawn.
  await rcon("tp Diver 300.5 -60 300.5");
  await sleep(700);
  const before = result.messages.length;
  for (const c of commands) result.deaths[key + ":rcon"] = (result.deaths[key + ":rcon"] || "") + await rcon(c);
  await sleep(wait);
  result.deaths[key] = result.messages.slice(before).filter((m) => m.includes("Diver") && !m.includes("Announcement"));
  await sleep(1500); // respawned
  // Where Diver respawned: spawn.yml teleport.spread-radius 1 = a random block of the 3x3 pad.
  if (diverBot && diverBot.entity) {
    const p = diverBot.entity.position;
    result.respawns.push({ x: p.x, y: p.y, z: p.z });
  }
}

(async () => {
  let diver, slayer;
  try {
    diver = await join("Diver", (m) => result.messages.push(m));
    slayer = await join("Slayer");
    diverBot = diver;
    await sleep(2500);
    // A spawn at 500.5 -60 500.5 (on the flat world's grass), set by Slayer as an operator.
    await rcon("forceload add 500 500");
    await rcon("op Slayer");
    await sleep(300);
    // ranks.yml op-rank: /op gives the Admin rank, /deop takes it away again.
    result.opRank = await rcon("rank view Slayer");
    await rcon("tp Slayer 500.5 -60 500.5");
    await sleep(1000);
    slayer.chat("/setspawn");
    await sleep(1500);
    // spawn.yml spawn-effects (off for the other tests): Speed II and Jump Boost II within 200 blocks of spawn.
    const fx = (result.spawnEffects = {});
    try {
      const fs = require("fs");
      const spawnYml = SERVER + "/plugins/PHUWMC/spawn.yml";
      const original = fs.readFileSync(spawnYml, "utf8");
      fs.writeFileSync(spawnYml, original.replace(/(spawn-effects:\n  enabled: )false/, "$1true"));
      fx.reload = await rcon("phuwmc reload spawn");
      await sleep(2500);
      fx.speed = await rcon('data get entity Slayer active_effects[{id:"minecraft:speed"}].amplifier');
      fx.jump = await rcon('data get entity Slayer active_effects[{id:"minecraft:jump_boost"}].amplifier');
      fx.particles = await rcon('data get entity Slayer active_effects[{id:"minecraft:speed"}].show_particles');
      await rcon("tp Slayer 800.5 -60 800.5");
      await sleep(2500);
      fx.afterLeaving = await rcon('execute if data entity Slayer active_effects[{id:"minecraft:speed"}]');
      fs.writeFileSync(spawnYml, original);
      await rcon("phuwmc reload spawn");
      await rcon("tp Slayer 500.5 -60 500.5");
    } catch (e) {
      fx.error = String(e && e.stack || e);
    }
    await rcon("deop Slayer");
    await sleep(300);
    result.deopRank = await rcon("rank view Slayer");
    await rcon("forceload add 300 300");
    await rcon("gamerule show_death_messages true");
    await rcon("gamerule showDeathMessages true");
    for (const p of ["Diver", "Slayer"]) {
      await rcon("gamemode survival " + p);
      await rcon("tp " + p + " 300.5 -60 300.5");
    }
    await sleep(1000);
    await die("fall", ["damage Diver 1000 minecraft:fall"]);
    await die("lava", ["damage Diver 1000 minecraft:lava"]);
    await die("kill", ["kill Diver"]);
    // Peaceful removes hostile mobs at once, so the mob deaths run on easy.
    result.summon = [await rcon("difficulty easy")];
    result.summon.push(await rcon("summon minecraft:zombie 303 -60 300 {NoAI:1b,PersistenceRequired:1b,CustomName:\"Gravekeeper\"}"));
    await sleep(500);
    await die("zombie", ["damage Diver 1000 minecraft:mob_attack by @e[type=minecraft:zombie,limit=1,sort=nearest,x=300,y=-60,z=300]"]);
    result.summon.push(await rcon("summon minecraft:creeper 297 -60 300 {NoAI:1b,PersistenceRequired:1b}"));
    await sleep(500);
    await die("creeper", ["damage Diver 1000 minecraft:explosion by @e[type=minecraft:creeper,limit=1,sort=nearest,x=300,y=-60,z=300]"]);
    await rcon("kill @e[type=minecraft:zombie,x=300,y=-60,z=300,distance=..20]");
    await rcon("kill @e[type=minecraft:creeper,x=300,y=-60,z=300,distance=..20]");
    await rcon("difficulty peaceful");
    await rcon("item replace entity Slayer weapon.mainhand with minecraft:diamond_sword");
    await sleep(500);
    await die("player", ["damage Diver 1000 minecraft:player_attack by Slayer"]);
    // Glyphs, HEX and {death_cause} from an edited file, applied with a reload (no restart).
    if (SERVER) {
      const path = SERVER + "/plugins/PHUWMC/death-messages.yml";
      const original = fs.readFileSync(path, "utf8");
      fs.writeFileSync(path, original.replace(
        /  kill:\n    name: "\/kill"\n    damage-types: \[generic_kill\]\n    messages:\n      - .*\n/,
        '  kill:\n    name: "the kill command"\n    damage-types: [generic_kill]\n    messages:\n      - "<#FF00AA>⚔ {player} was erased by {death_cause}"\n'));
      result.reload = await rcon("deathmessages reload");
      await die("edited", ["kill Diver"]);
      fs.writeFileSync(path, original);
      await rcon("deathmessages reload");
    }
    // ---- Minigames: what a player had is saved before a game and given back, also after leaving mid-game ----
    const items = (b) => b.inventory.items().map((i) => i.name + "x" + i.count).sort().join(",");
    await rcon("give Slayer minecraft:golden_apple 3");
    await rcon("xp set Slayer 7 levels");
    await sleep(1000);
    result.session = { before: items(slayer), levelBefore: slayer.experience.level };
    result.session.saveReply = await rcon("minigames session save Slayer");
    await sleep(1200);
    result.session.during = items(slayer);
    result.session.levelDuring = slayer.experience.level;
    result.session.gamemodeDuring = slayer.game.gameMode;
    if (SERVER) result.session.files = fs.readdirSync(SERVER + "/plugins/PHUWMC/data/minigames/sessions").filter((f) => f.endsWith(".yml")).length;
    slayer.quit();
    await sleep(1500);
    const back = [];
    slayer = await join("Slayer", (m) => back.push(m));
    await sleep(3000);
    result.session.after = items(slayer);
    result.session.levelAfter = slayer.experience.level;
    result.session.gamemodeAfter = slayer.game.gameMode;
    result.session.told = back.some((m) => m.includes("has been given back"));
    if (SERVER) result.session.filesAfter = fs.readdirSync(SERVER + "/plugins/PHUWMC/data/minigames/sessions").filter((f) => f.endsWith(".yml")).length;
    // ---- Inventories per group of worlds: Diver's items stay behind when they go to a world in another group ----
    if (SERVER) {
      const inv = (result.inventories = {});
      inv.create = await rcon("minigames world create invtest");
      const cfg = SERVER + "/plugins/PHUWMC/inventories.yml";
      fs.writeFileSync(cfg, fs.readFileSync(cfg, "utf8").replace("groups:\n", "groups:\n  arena:\n    worlds: [invtest]\n"));
      inv.reload = await rcon("phuwmc reload inventories");
      inv.status = await rcon("inventories");   // the command is gone: unknown
      await rcon("gamemode creative Diver"); // so floating in the empty world isn't treated as flying
      await rcon("clear Diver");
      await rcon("give Diver minecraft:stick 5");
      await rcon("xp set Diver 4 levels");
      await sleep(1000);
      inv.home1 = items(diver) + "|" + diver.experience.level;
      await rcon("execute in minecraft:invtest run tp Diver 0.5 100 0.5");
      await sleep(2500);
      inv.arena1 = items(diver) + "|" + diver.experience.level;
      await rcon("give Diver minecraft:emerald 2");
      await sleep(800);
      await rcon("execute in minecraft:overworld run tp Diver 300.5 -60 300.5");
      await sleep(2500);
      inv.home2 = items(diver) + "|" + diver.experience.level;
      await rcon("execute in minecraft:invtest run tp Diver 0.5 100 0.5");
      await sleep(2500);
      inv.arena2 = items(diver) + "|" + diver.experience.level;
      await rcon("execute in minecraft:overworld run tp Diver 300.5 -60 300.5");
      await sleep(1500);
      await rcon("gamemode survival Diver");
      inv.files = fs.existsSync(SERVER + "/plugins/PHUWMC/data/inventories/arena") && fs.existsSync(SERVER + "/plugins/PHUWMC/data/inventories/default");
    }
    await rcon("delspawn main");
    await rcon("kill @e[type=minecraft:zombie,x=300,y=-60,z=300,distance=..20]");
    await rcon("kill @e[type=minecraft:creeper,x=300,y=-60,z=300,distance=..20]");
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  finish([diver, slayer].filter(Boolean));
})();
setTimeout(() => { result.errors.push("timed out"); finish([]); }, 120000);
