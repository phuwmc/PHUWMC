// The AFK Pool, /flyspeed and /hideplayers, played by bots on the CI bot server.
//   node afk-pool-bot.js <out.json> <console.log>
// Test settings (bot-test.sh): idle after 5 s, a reward every 10 s, re-entry cooldown 8 s,
// 2 rewards per visit, 3 per day, checks every 5 ticks, a 1 s teleport countdown.
// The bots never move themselves (their physics is off); the console teleports them.
const mineflayer = require("mineflayer");
const fs = require("fs");
const net = require("net");

const OUT = process.argv[2];
const CONSOLE = process.argv[3];
const result = { errors: [], players: {}, rcon: {}, steps: {} };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const NOT_TEXT = new Set(["string", "compound", "list", "byte", "int", "short", "long", "float", "double", "end"]);
function deepText(o, out = []) {
  if (o === null || o === undefined) return out;
  if (typeof o === "string") {
    if (!NOT_TEXT.has(o) && !/^#[0-9a-fA-F]{6}$/.test(o) && !/^[a-z_]+$/.test(o)) {
      try { const j = JSON.parse(o); if (typeof j === "object") return deepText(j, out); } catch (e) { /* plain */ }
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

function join(name) {
  return new Promise((resolve) => {
    const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: name, auth: "offline",
      version: process.env.BOT_VERSION || "1.21.4", hideErrors: false });
    const rec = (result.players[name] = { messages: [], actionbars: [], commands: [], flySpeeds: [] });
    bot._client.on("abilities", (p) => {
      if (p && typeof p.flyingSpeed === "number") rec.flySpeeds.push(p.flyingSpeed);
    });
    bot.once("login", () => { bot.physicsEnabled = false; });
    const write = bot._client.write.bind(bot._client);
    bot._client.write = (n, data) => {
      if (n === "position" || n === "position_look" || n === "look" || n === "flying") return;
      write(n, data);
    };
    bot.rawWrite = write;
    bot._client.on("packet", (data, meta) => {
      if (meta.name === "action_bar" || meta.name === "set_action_bar_text" || (meta.name === "system_chat" && (data.isActionBar || data.overlay))) {
        rec.actionbars.push(deepText(data).join(""));
      }
      // The HUD sidebar: its title (objective) and lines (scores), as sent.
      if (meta.name === "scoreboard_objective") (rec.sidebarTitles = rec.sidebarTitles || []).push(deepText(data.displayText !== undefined ? data.displayText : data).join(""));
      if (meta.name === "scoreboard_score") (rec.sidebar = rec.sidebar || []).push(deepText(data).join(""));
      if (meta.name === "playerlist_header") rec.tabHeader = deepText(data.header).join("");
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

const pos = (bot) => bot.entity ? { x: +bot.entity.position.x.toFixed(2), y: +bot.entity.position.y.toFixed(2), z: +bot.entity.position.z.toFixed(2) } : null;
const msgs = (name) => (result.players[name] || { messages: [] }).messages;
const bars = (name) => (result.players[name] || { actionbars: [] }).actionbars;
// Marks where each step starts in a player's messages, so the checks can look at one step.
function mark(step, name) { result.steps[step] = { messages: msgs(name).length, actionbars: bars(name).length }; }
async function waitFor(name, re, ms) {
  const end = Date.now() + ms;
  while (Date.now() < end) {
    if (msgs(name).some((m) => re.test(m)) || bars(name).some((m) => re.test(m))) return true;
    await sleep(250);
  }
  return false;
}
const count = (name, re) => msgs(name).filter((m) => re.test(m)).length;
// A point in the chat and action-bar history, so a later wait ignores messages already seen.
const cursor = (name) => ({ messages: msgs(name).length, actionbars: bars(name).length });
async function waitForNew(name, re, ms, from) {
  const end = Date.now() + ms;
  while (Date.now() < end) {
    if (msgs(name).slice(from.messages).some((m) => re.test(m)) || bars(name).slice(from.actionbars).some((m) => re.test(m))) return true;
    await sleep(250);
  }
  return false;
}
const lastSpeed = (name) => {
  const s = ((result.players[name] || {}).flySpeeds || []);
  return s.length ? s[s.length - 1] : null;
};
function playerNames(bot) {
  const out = [];
  for (const e of Object.values((bot && bot.entities) || {})) {
    const n = e && e.username;
    if (n && n !== bot.username) out.push(n);
  }
  return out;
}
async function untilSeen(viewer, name, want, ms) {
  const end = Date.now() + ms;
  let names = [];
  while (Date.now() < end) {
    names = playerNames(viewer);
    if (names.includes(name) === want) return { ok: true, names };
    await sleep(200);
  }
  return { ok: false, names };
}
function prepend(arr, older) {
  const arrived = arr.slice();
  arr.length = 0;
  arr.push(...older, ...arrived);
}
async function rejoin(old, name) {
  const prev = result.players[name] || { messages: [], actionbars: [], flySpeeds: [], commands: [] };
  const oldMessages = prev.messages.slice(), oldBars = prev.actionbars.slice();
  const oldSpeeds = (prev.flySpeeds || []).slice(), oldCommands = (prev.commands || []).slice();
  try { old.quit(); } catch (e) { }
  await sleep(1500);
  const bot = await join(name);
  const neu = result.players[name];
  result.relogSpeeds = (neu.flySpeeds || []).slice();
  // Keep the arrays the packet handlers push to, or a later ability/message is dropped.
  prepend(neu.messages, oldMessages);
  prepend(neu.actionbars, oldBars);
  prepend(neu.flySpeeds, oldSpeeds);
  if (!neu.commands || !neu.commands.length) neu.commands = oldCommands;
  return bot;
}

(async () => {
  try {
    // ---- Who can use what ----
    let boss = await join("Boss");       // Admin
    const pat = await join("Pat");       // Patron
    const staff = await join("Staffer"); // Mod
    await sleep(4000);
    await say(boss, "/flyspeed 5");
    result.fly = { afterSet: lastSpeed("Boss") };
    await say(boss, "/flyspeed 0");
    await say(boss, "/flyspeed -1");
    await say(boss, "/flyspeed 5.5");
    await say(boss, "/flyspeed 25");
    await say(boss, "/flyspeed fast");
    result.fly.afterInvalid = lastSpeed("Boss");
    await rc("death", "gamerule doImmediateRespawn true");
    const speedsBeforeDeath = (result.players.Boss.flySpeeds || []).length;
    await rc("death", "kill Boss");
    await sleep(2500);
    const afterDeath = (result.players.Boss.flySpeeds || []).slice(speedsBeforeDeath);
    result.fly.afterDeath = afterDeath.length ? afterDeath[afterDeath.length - 1] : null;
    result.fly.deathNbt = await rc("flyNbt", "data get entity Boss abilities");
    result.fly.deathAttr = await rc("flyNbt", "attribute Boss minecraft:flying_speed get");
    boss = await rejoin(boss, "Boss");
    result.fly.onRelog = (result.relogSpeeds || []).slice();
    result.fly.relogNbt = await rc("flyNbt", "data get entity Boss abilities");
    await say(boss, "/flyspeed reset");
    result.fly.afterReset = lastSpeed("Boss");
    result.flySpeeds = result.players.Boss.flySpeeds.slice();

    // /hideplayers must actually remove the other player, not only print the message.
    const saw = await untilSeen(boss, "Pat", true, 8000);
    await say(boss, "/hideplayers");
    const hidden = await untilSeen(boss, "Pat", false, 5000);
    const patSees = await untilSeen(pat, "Boss", true, 3000);
    await say(boss, "/hideplayers");
    const shown = await untilSeen(boss, "Pat", true, 5000);
    result.hide = {
      saw: saw.ok, sawNames: saw.names, hidden: hidden.ok, hiddenNames: hidden.names,
      otherStillSees: patSees.ok, otherNames: patSees.names, shown: shown.ok, shownNames: shown.names
    };
    await say(pat, "/hideplayers");
    await say(pat, "/hideplayers");
    await say(pat, "/flyspeed 5");
    await say(pat, "/setafkpool");
    await say(staff, "/hideplayers");
    await say(staff, "/flyspeed 5");

    // /hideplayers is remembered: hide, relog, and the other player is still hidden.
    await say(boss, "/hideplayers");
    const hiddenAgain = await untilSeen(boss, "Pat", false, 5000);
    boss = await rejoin(boss, "Boss");
    await sleep(2000);
    const backAfterRelog = await untilSeen(boss, "Pat", false, 8000);
    const patSeesAfterRelog = await untilSeen(pat, "Boss", true, 3000);
    // And the next /hideplayers shows them again, the one after hides, and it ends on shown.
    await say(boss, "/hideplayers");
    const shownAfterRelog = await untilSeen(boss, "Pat", true, 5000);
    await say(boss, "/hideplayers");
    const hidesAfterRelog = await untilSeen(boss, "Pat", false, 5000);
    await say(boss, "/hideplayers");
    await untilSeen(boss, "Pat", true, 5000);
    result.hide.hiddenBeforeRelog = hiddenAgain.ok;
    result.hide.backAfterRelog = backAfterRelog.ok;
    result.hide.backAfterRelogNames = backAfterRelog.names;
    result.hide.otherSeesAfterRelog = patSeesAfterRelog.ok;
    result.hide.hidesAgainAfterRelog = hidesAfterRelog.ok;
    result.hide.shownAgainAfterRelog = shownAfterRelog.ok;
    staff.quit();
    pat.quit();

    // ---- Boss sets up the pool far from everything else ----
    await rc("tpBoss", "tp Boss 200.5 -60 200.5 90 0");
    await sleep(1500);
    await say(boss, "/setafkpool");
    await say(boss, "/setafkpool info");
    await rc("tpBoss", "tp Boss 0 -60 0");
    await sleep(1000);

    // ---- Idler: /afkpool, idle, reward 1 ----
    let idler = await join("Idler");
    await sleep(3000);
    // Existing /afk, before the pool: it still toggles, and activity (an arm swing, past the
    // 3 s grace) still clears it. The broadcast is what Boss sees.
    // broadcast: true (the default) tells everyone "* Name is now AFK", including the player.
    // The private "You are now AFK" line is only sent when broadcast is off.
    await say(idler, "/afk", 500);
    result.afkOn = await waitFor("Idler", /is now AFK/, 4000);
    await sleep(3200);
    try { idler.swingArm("right"); } catch (e) { }
    result.afkOff = await waitFor("Idler", /is no longer AFK/, 5000);
    result.afkBroadcast = msgs("Boss").some((m) => /Idler is now AFK/.test(m)) && msgs("Boss").some((m) => /Idler is no longer AFK/.test(m));
    mark("teleport", "Idler");
    await say(idler, "/afkpool", 3500);
    result.idlerPos = pos(idler);
    result.reward1 = await waitFor("Idler", /AFK Pool: \+/, 25000);

    // ---- An "autoclicker": swinging the arm every 1.5 s for 20 s never pays ----
    mark("clicker", "Idler");
    const before = count("Idler", /AFK Pool: \+/);
    for (let i = 0; i < 14; i++) { try { idler.swingArm("right"); } catch (e) { } await sleep(1500); }
    result.clickerRewards = count("Idler", /AFK Pool: \+/) - before;

    // ---- A boat, then a minecart, each while a reward is due and the daily cap is not full (1 of 3). ----
    // The first "you're idle" line is already in the history, from before the autoclicker. Wait for a
    // new one, which is when the interval starts, and mount before that interval can pay.
    const boatMark = cursor("Idler");
    result.idleBeforeBoat = await waitForNew("Idler", /you're idle, rewards every/, 20000, boatMark);
    mark("boat", "Idler");
    const beforeBoat = count("Idler", /AFK Pool: \+/);
    const beforeRide = cursor("Idler");
    result.boat = [
      await rc("boat", "summon minecraft:oak_boat 200.5 -60 200.5"),
      await rc("boat", "ride Idler mount @e[type=minecraft:oak_boat,limit=1,sort=nearest,x=200,y=-60,z=200]")
    ];
    result.vehicleMsg = await waitForNew("Idler", /don't count while riding/, 8000, beforeRide);
    await sleep(12000);
    result.boatRewards = count("Idler", /AFK Pool: \+/) - beforeBoat;
    await rc("boat", "ride Idler dismount");
    await rc("boat", "kill @e[type=minecraft:oak_boat]");
    await rc("boat", "tp Idler 200.5 -60 200.5");

    const cartMark = cursor("Idler");
    result.idleBeforeCart = await waitForNew("Idler", /you're idle, rewards every/, 40000, cartMark);
    mark("cart", "Idler");
    const beforeCart = count("Idler", /AFK Pool: \+/);
    const beforeCartRide = cursor("Idler");
    result.minecart = [
      await rc("cart", "setblock 200 -61 200 minecraft:rail"),
      await rc("cart", "summon minecraft:minecart 200.5 -60 200.5"),
      await rc("cart", "ride Idler mount @e[type=minecraft:minecart,limit=1,sort=nearest,x=200,y=-60,z=200]")
    ];
    result.cartMsg = await waitForNew("Idler", /don't count while riding/, 8000, beforeCartRide);
    await sleep(12000);
    result.cartRewards = count("Idler", /AFK Pool: \+/) - beforeCart;
    await rc("cart", "ride Idler dismount");
    await rc("cart", "kill @e[type=minecraft:minecart]");
    await rc("cart", "tp Idler 200.5 -60 200.5");

    // ---- The reward the vehicles held back, then the visit's cap (2) ----
    mark("reward2", "Idler");
    result.reward2 = await waitFor("Idler", /\(2\/2 this visit\)/, 25000);
    result.sessionCap = await waitFor("Idler", /most AFK Pool rewards for this visit/, 5000);

    // ---- Relog inside the pool: the re-entry cooldown still applies; then a new visit pays again (reward 3) ----
    idler.quit();
    await sleep(2000);
    idler = await join("Idler");
    mark("relog", "Idler");
    await rc("move", "tp Idler 200.5 -60 200.5");
    result.relogCooldown = await waitFor("Idler", /left the AFK Pool too recently/, 8000);
    result.reenter = await waitFor("Idler", /You're in the AFK Pool/, 15000);
    result.reward3 = await waitFor("Idler", /\(1\/2 this visit\)/, 25000);
    // The daily cap (3): the next reward is refused.
    mark("daycap", "Idler");
    result.dayCap = await waitFor("Idler", /today's AFK Pool rewards/, 35000);

    // ---- Leaving stops it; walking straight back in is a cooldown ----
    mark("leave", "Idler");
    await rc("move", "tp Idler 0 -60 0");
    result.left = await waitFor("Idler", /You left the AFK Pool/, 5000);
    await rc("move", "tp Idler 200.5 -60 200.5");
    result.cooldown = await waitFor("Idler", /left the AFK Pool too recently/, 5000);
    result.coins = await rc("coins", "coins Idler");

    // ---- Idle players are moved to the pool by themselves (pool.auto-send-after-seconds) ----
    const afkFile = require("path").join(require("path").dirname(OUT), "plugins/PHUWMC/afk.yml");
    const setAutoSend = (n) => fs.writeFileSync(afkFile, fs.readFileSync(afkFile, "utf8").replace(/^  auto-send-after-seconds: .*$/m, "  auto-send-after-seconds: " + n));
    setAutoSend(4);
    await rc("reloadAfkOn", "phuwmc reload afk");
    await rc("move", "tp Idler 0 -60 0");
    result.autoSent = await waitFor("Idler", /moved to the AFK Pool/, 15000);
    await sleep(1500);
    result.autoSentPos = pos(idler);
    setAutoSend(0);
    await rc("reloadAfkOff", "phuwmc reload afk");
    // ---- /back is free from the AFK Pool (back to where they were before being moved) ----
    result.coinsBeforeBack = await rc("coinsBeforeBack", "coins Idler");
    const beforeBack = cursor("Idler");
    await say(idler, "/back", 1500);
    result.backPoolFree = await waitForNew("Idler", /free from the AFK Pool/, 4000, beforeBack);
    await say(idler, "/back confirm", 500);
    result.backDone = await waitForNew("Idler", /Back where you were/, 12000, beforeBack);
    await sleep(1000);
    result.backPos = pos(idler);
    result.coinsAfterBack = await rc("coinsAfterBack", "coins Idler");
    // A paid /back ends with "(-5 coins, balance ...)"; the free one doesn't.
    result.backPaid = msgs("Idler").slice(beforeBack.messages).some((m) => /Back where you were.*balance/.test(m));
    idler.quit();
    boss.quit();
    await sleep(1000);
    if (CONSOLE) {
      const log = fs.readFileSync(CONSOLE, "utf8");
      result.paid = [...log.matchAll(/\[AFK Pool\] Gave Idler (\d+) coins and (\d+) XP\./g)].map((m) => [Number(m[1]), Number(m[2])]);
      result.paidLines = result.paid.length;
      result.errorsInLog = (log.match(/(Exception|Error).*phuwmc/gi) || []).slice(0, 5);
    }
  } catch (e) {
    result.errors.push("run: " + (e && e.stack || e));
  }
  fs.writeFileSync(OUT, JSON.stringify(result, null, 2));
  process.exit(0);
})();
