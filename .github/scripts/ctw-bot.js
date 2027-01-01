// A Capture the Wool match, played by two bots on the CI server (after pillars-bot.js made the pofarena world).
//   node ctw-bot.js <out.json> <server dir>
// Builds a small arena (a stone strip with a base at each end), then: teams and kits, a team can't take
// its own wool, the other team takes it by breaking it, dying with it drops it, a dropped wool goes back
// by itself or when its own team touches it, placing it in your monument scores, a monument can't be
// broken, three captures win, the rewards with the capture bonus, and the arena put back.
const mineflayer = require("mineflayer");
const fs = require("fs");
const net = require("net");

const OUT = process.argv[2];
const SERVER = process.argv[3];
const result = { errors: [], chat: {}, steps: {} };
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

function join(name) {
  result.chat[name] = [];
  return new Promise((resolve) => {
    const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: name, auth: "offline",
      version: process.env.BOT_VERSION || "1.21.4", hideErrors: false });
    bot.on("messagestr", (m) => result.chat[name].push(m));
    bot.on("error", (e) => result.errors.push(name + ": " + e.message));
    bot.on("kicked", (r) => result.errors.push(name + " kicked " + (typeof r === "string" ? r : JSON.stringify(r))));
    bot.once("login", () => { bot.physicsEnabled = false; });
    // A real client tells the server when a world has finished loading; until then the player
    // can't be hurt. The bot says so after every world change.
    const loaded = () => setTimeout(() => { try { bot._client.write("player_loaded", {}); } catch (e) { result.loadedErrors = (result.loadedErrors || 0) + 1; } }, 400);
    bot.on("respawn", loaded);
    bot.on("spawn", loaded);
    // The bot never walks, so its own movement packets are dropped, except the one a client
    // must send right after the server places it (that is what completes a teleport).
    let placedAt = 0;
    bot._client.on("position", () => { placedAt = Date.now(); });
    const write = bot._client.write.bind(bot._client);
    bot._client.write = (n, data) => {
      if (n === "position" || n === "look" || n === "flying") return;
      if (n === "position_look" && Date.now() - placedAt > 250) return;
      write(n, data);
    };
    // The sidebar as sent: objective titles, scores and the teams that carry the lines.
    bot.boardSeen = [];
    bot._client.on("packet", (data, meta) => {
      if (meta.name.startsWith("scoreboard") || meta.name === "teams") {
        try { bot.boardSeen.push(JSON.stringify(data).slice(0, 3000)); } catch (e) { /* not text */ }
      }
    });
    bot.once("spawn", () => resolve(bot));
    setTimeout(() => resolve(bot), 20000);
  });
}

const items = (b) => b.inventory.items().map((i) => i.name + "x" + i.count).sort().join(",");
const pos = (b) => (b.entity ? { x: +b.entity.position.x.toFixed(1), y: +b.entity.position.y.toFixed(1), z: +b.entity.position.z.toFixed(1) } : null);
async function waitChat(name, re, ms) {
  const until = Date.now() + ms;
  while (Date.now() < until) {
    if (result.chat[name].some((m) => re.test(m))) return true;
    await sleep(200);
  }
  return false;
}
const MAIN = "world";
const W = "execute in minecraft:pofarena run ";
const IF = "execute in minecraft:pofarena if block ";
// Where the server has a player (a bot with physics off doesn't track its own position across worlds).
async function where(name) {
  const r = await rcon("data get entity " + name + " Pos");
  const m = /\[(-?[\d.]+)d?, (-?[\d.]+)d?, (-?[\d.]+)d?\]/.exec(r);
  return m ? { x: +(+m[1]).toFixed(1), y: +(+m[2]).toFixed(1), z: +(+m[3]).toFixed(1) } : null;
}

const plain = (t) => (t || "").replace(/§./g, "");
function nextWindow(bot, ms = 5000) {
  return new Promise((resolve) => {
    const t = setTimeout(() => resolve(null), ms);
    bot.once("windowOpen", (w) => { clearTimeout(t); setTimeout(() => resolve(w), 700); });
  });
}
const itemText = (it) => { try { const j = JSON.stringify(it.components || it.nbt || ""); const m = /custom_name.*?"text":\{"type":"string","value":"([^"]*)"/.exec(j); return (m ? m[1] : "?") + " (" + it.name + ")"; } catch (e) { return it.name; } };


// Teleports are run in the arena's world ("execute in"): from the console a bare /tp goes to the main
// world, which the match refuses for a player who is in it.
// Breaking and placing as a real client does it: the bot's own world model isn't used (it never walks),
// so the packets are written directly. The server checks reach and timing itself.
let seq = 100;
// Digs until the block breaks. The bot never sends movement, so the server has it "in the air", where
// digging is five times slower: dirt takes about 4 seconds, so wait 7.
async function dig(bot, x, y, z) {
  bot._client.write("block_dig", { status: 0, location: { x, y, z }, face: 1, sequence: ++seq });
  await sleep(7000);
  bot._client.write("block_dig", { status: 2, location: { x, y, z }, face: 1, sequence: ++seq });
  await sleep(700);
}
// One punch: the start of digging, called off at once.
async function punch(bot, x, y, z) {
  bot._client.write("block_dig", { status: 0, location: { x, y, z }, face: 1, sequence: ++seq });
  await sleep(400);
  bot._client.write("block_dig", { status: 1, location: { x, y, z }, face: 1, sequence: ++seq });
  await sleep(300);
}
// Right-click the top of the block at x y z with what is in the hand: places a block above it.
async function placeOn(bot, x, y, z) {
  bot._client.write("block_place", { hand: 0, location: { x, y, z }, direction: 1, cursorX: 0.5, cursorY: 1.0, cursorZ: 0.5,
    insideBlock: false, worldBorderHit: false, sequence: ++seq });
  await sleep(700);
}

(async () => {
  const bots = [];
  try {
    const s = result.steps;
    // ---- The arena: a stone strip along X. Red's base at the west end, Blue's at the east. ----
    //   spawns   red 598.5, blue 622.5        wool   red 602, blue 618 (on the floor, y 65)
    //   monument red x 597, z -2 -3 -4 (right by the spawn, inside its build protection); blue x 623, z 2 3 4
    await rcon(W + "forceload add 592 -16 639 15");
    await sleep(1500);
    await rcon(W + "fill 596 64 -5 624 64 5 minecraft:stone");
    await rcon(W + "fill 596 65 -5 624 70 5 minecraft:air");
    // A dirt block in the middle, part of the map: a player digs it up, and it is back after the match.
    await rcon(W + "setblock 610 65 -3 minecraft:dirt");
    // A dirt block in the floor beside Blue's wool (the wool's pad): it can't be dug.
    await rcon(W + "setblock 617 64 1 minecraft:dirt");
    const P = (x, y, z) => `    world: pofarena\n    x: ${x}\n    y: ${y}\n    z: ${z}\n    yaw: 0.0\n    pitch: 0.0\n`;
    const pt = (n, x, y, z) => `    '${n}':\n` + P(x, y, z).replace(/    /g, "      ");
    const yml = "game: ctw\nenabled: false\ncorner1:\n" + P(590.0, 60.0, -10.0).replace(/    /g, "  ") + "corner2:\n" + P(630.0, 80.0, 10.0).replace(/    /g, "  ")
      + "points:\n  red:\n" + pt(1, 598.5, 65.0, 0.5) + "  blue:\n" + pt(1, 622.5, 65.0, 0.5)
      + "  redwool:\n" + pt(1, 602.5, 65.0, 0.5) + "  bluewool:\n" + pt(1, 618.5, 65.0, 0.5)
      + "  redmonument:\n" + pt(1, 597.5, 65.0, -1.5) + pt(2, 597.5, 65.0, -2.5) + pt(3, 597.5, 65.0, -3.5)
      + "  bluemonument:\n" + pt(1, 623.5, 65.0, 2.5) + pt(2, 623.5, 65.0, 3.5) + pt(3, 623.5, 65.0, 4.5);
    fs.writeFileSync(SERVER + "/plugins/PHUWMC/minigames/arenas/Isles.yml", yml);
    // Shorter times than shipped; no respawn protection, so the test can kill a player who has just respawned.
    fs.writeFileSync(SERVER + "/plugins/PHUWMC/ctw.yml", "start-countdown-seconds: 2\nmax-seconds: 1200\ncaptures-to-win: 3\nwool:\n  drop-on-death: true\n  return-seconds: 4\n  pickup-radius: 1.5\n"
      + "respawn-protection-seconds: 0\nkit:\n  items:\n    - IRON_SWORD\n    - BOW\n    - \"ARROW 64\"\n    - \"COOKED_BEEF 32\"\n");
    s.reload = plain(await rcon("minigames reload"));
    s.enable = plain(await rcon("minigames enable Isles"));
    s.list = plain(await rcon("minigames"));

    for (const n of ["Kai", "Lux"]) bots.push(await join(n));
    const [kai, lux] = bots;
    await sleep(2500);
    kai.chat("/join ctw");
    await sleep(700);
    lux.chat("/join ctw");
    s.team = await waitChat("Kai", /You're on the Red team/, 25000);
    s.teamLux = await waitChat("Lux", /You're on the Blue team/, 3000);
    s.go = await waitChat("Kai", /GO! First to 3 captures wins/, 10000);
    const began = Date.now();
    await sleep(600);
    // Both wool at their bases; the kit: iron sword, bow, 64 arrows, 32 steak and red leather.
    s.woolAtBase = [await rcon(IF + "602 65 0 minecraft:red_wool"), await rcon(IF + "618 65 0 minecraft:blue_wool")];
    s.kit = [await rcon("clear Kai minecraft:iron_sword 0"), await rcon("clear Kai minecraft:bow 0"), await rcon("clear Kai minecraft:arrow 0"),
      await rcon("clear Kai minecraft:cooked_beef 0"), await rcon("clear Kai minecraft:leather_chestplate 0")].map(plain).join(" | ");
    s.board = (() => { const t = lux.boardSeen.join(" ").replace(/§./g, ""); return (t.match(/"(?:text|value)":"[^"]{2,}"/g) || []).join(" ").slice(-1500); })();

    // A team can't take its own wool: Kai (Red) tries to break Red's.
    await rcon(W + "tp Kai 603.5 65 0.5");
    await sleep(700);
    await punch(kai, 602, 65, 0);
    s.ownWool = await rcon(IF + "602 65 0 minecraft:red_wool");
    s.ownTaken = result.chat.Kai.some((m) => /has taken the Red wool/.test(m));

    // Kai breaks Blue's wool: he is carrying it now, and the block is gone from Blue's base.
    const takeBlue = async () => {
      const before = result.chat.Kai.filter((m) => /Kai has taken the Blue wool/.test(m)).length;
      await rcon(W + "tp Kai 617.5 65 0.5");
      await sleep(700);
      await punch(kai, 618, 65, 0);
      const until = Date.now() + 4000;
      while (Date.now() < until && result.chat.Kai.filter((m) => /Kai has taken the Blue wool/.test(m)).length <= before) await sleep(200);
      return result.chat.Kai.filter((m) => /Kai has taken the Blue wool/.test(m)).length > before;
    };
    s.taken = await takeBlue();
    s.baseEmpty = await rcon(IF + "618 65 0 minecraft:air");
    s.carrying = plain(await rcon("clear Kai minecraft:blue_wool 0"));
    // The carrier glows in his own team's colour (red): the glowing flag, and a red team on the boards.
    s.glowTaken = plain(await rcon("data get entity Kai Glowing"));
    s.glowTeam = plain(await rcon("minecraft:team list phuwmc_ctw_red"));
    s.glowTeamColour = plain(await rcon("execute if entity @a[name=Kai,team=phuwmc_ctw_red]"));
    s.glowLuxBoard = lux.boardSeen.some((t) => t.includes("phuwmc_ctw_red") && t.includes("Kai"));

    // He dies with it: the wool lies where he died, he is back at his spawn with a fresh kit and no wool.
    await rcon("damage Kai 1000 minecraft:player_attack by Lux");
    s.dropped = await waitChat("Kai", /Kai dropped the Blue wool/, 3000);
    s.killed = await waitChat("Kai", /Lux killed Kai/, 2000);
    await sleep(500);
    s.afterDeath = await where("Kai");
    // Died with it: the glow is gone at once.
    s.glowAfterDeath = plain(await rcon("data get entity Kai Glowing"));
    s.teamAfterDeath = plain(await rcon("execute if entity @a[name=Kai,team=phuwmc_ctw_red]"));
    s.woolAfterDeath = plain(await rcon("clear Kai minecraft:blue_wool 0"));
    s.swordAfterDeath = plain(await rcon("clear Kai minecraft:iron_sword 0"));
    s.lying = plain(await rcon(W + "execute if entity @e[type=minecraft:item,x=616,y=64,z=-1,dx=3,dy=3,dz=3]"));
    // Nobody touches it: after 4 seconds (here) it is back at Blue's base.
    s.returned = await waitChat("Kai", /Nobody picked up the Blue wool: it is back at its base/, 8000);
    await sleep(300);
    s.baseAgain = await rcon(IF + "618 65 0 minecraft:blue_wool");
    s.goneFromGround = plain(await rcon(W + "execute if entity @e[type=minecraft:item,x=616,y=64,z=-1,dx=3,dy=3,dz=3]"));

    // Taken and dropped again; this time Lux (Blue) walks onto her own team's wool and sends it home.
    s.taken2 = await takeBlue();
    await rcon("damage Kai 1000 minecraft:player_attack by Lux");
    await waitChat("Kai", /Lux killed Kai/, 2000);
    await sleep(300);
    await rcon(W + "tp Lux 617.5 65 0.5");
    s.recovered = await waitChat("Kai", /Lux sent the Blue wool back to its base/, 4000);
    await sleep(300);
    s.baseAfterRecover = await rcon(IF + "618 65 0 minecraft:blue_wool");
    await rcon(W + "tp Lux 622.5 65 0.5");

    // The wool can't be put down just anywhere, nor in the other team's monument.
    s.taken3 = await takeBlue();
    await rcon(W + "tp Kai 610.5 65 0.5");
    await sleep(700);
    await placeOn(kai, 610, 64, 2);
    s.strayPlace = await rcon(IF + "610 65 2 minecraft:air");
    await rcon(W + "tp Kai 622.5 65 2.5");
    await sleep(700);
    await placeOn(kai, 623, 64, 2);
    s.wrongMonument = await rcon(IF + "623 65 2 minecraft:air");
    // Three captures: each time the wool goes into the next slot of Red's monument and is back at Blue's base.
    s.captures = [];
    for (let i = 0; i < 3; i++) {
      if (i > 0) s["taken" + (i + 3)] = await takeBlue();
      // A match pays its rewards only after a minute of play: wait for that before the capture that ends it.
      if (i === 2) while (Date.now() - began < 64000) await sleep(500);
      const z = -2 - i;
      await rcon(W + `tp Kai 598.5 65 ${z + 0.5}`);
      await sleep(700);
      await placeOn(kai, 597, 64, z);
      const ok = await waitChat("Kai", new RegExp(`Kai captured the Blue wool! Red ${i + 1}/3`), 4000);
      s.captures.push([ok, await rcon(IF + `597 65 ${z} minecraft:blue_wool`), await rcon(IF + "618 65 0 minecraft:blue_wool"),
        plain(await rcon("clear Kai minecraft:blue_wool 0"))]);
      if (i === 0) {
        // Captured: the glow is gone at once (the match is still on).
        s.glowAfterCapture = plain(await rcon("data get entity Kai Glowing"));
        s.teamAfterCapture = plain(await rcon("execute if entity @a[name=Kai,team=phuwmc_ctw_red]"));
        // A monument can't be broken, by either team.
        await rcon(W + "tp Lux 598.5 65 -1.5");
        await sleep(700);
        await dig(lux, 597, 65, -2);
        s.monumentHolds = await rcon(IF + "597 65 -2 minecraft:blue_wool");
        await rcon(W + "tp Lux 622.5 65 0.5");
        // Digging: Kai digs up the dirt block in the middle of the map (it comes back after the match).
        await rcon(W + "tp Kai 609.5 65 -2.5");
        await sleep(700);
        await dig(kai, 610, 65, -3);
        s.dug = await rcon(IF + "610 65 -3 minecraft:air");
        // The floor under a wool (5x5 by default) can't be dug: the dirt beside Blue's wool stays.
        await rcon(W + "tp Kai 616.5 65 1.5");
        await sleep(700);
        await dig(kai, 617, 64, 1);
        s.padHolds = await rcon(IF + "617 64 1 minecraft:dirt");
      }
    }
    s.bonus = await waitChat("Kai", /Capture bonus: \+3x your match XP and coins/, 2000);
    s.win = await waitChat("Lux", /Red wins Capture the Wool! \(3 to 0/, 5000);
    s.perfect = result.chat.Kai.some((m) => /Perfect Wool Run/.test(m));
    s.rewardKai = (result.chat.Kai.find((m) => /\+\d+ coins, \+\d+ XP/.test(m)) || "");
    if (!s.rewardKai) { await sleep(3000); s.rewardKai = (result.chat.Kai.find((m) => /\+\d+ coins, \+\d+ XP/.test(m)) || ""); }
    s.rewardLux = (result.chat.Lux.find((m) => /\+\d+ coins, \+\d+ XP/.test(m)) || "");
    s.status = plain(await rcon("minigames status"));
    await sleep(13000);
    // Put back: the monument is empty, the dug block is stone again, nothing is left lying around, the arena is free.
    s.back = [await rcon(IF + "597 65 -2 minecraft:air"), await rcon(IF + "597 65 -4 minecraft:air"), await rcon(IF + "610 65 -3 minecraft:dirt")];
    s.itemsLeft = plain(await rcon(W + "execute if entity @e[type=minecraft:item,x=590,y=60,z=-10,dx=40,dy=20,dz=20]"));
    s.stats = plain(await rcon("minigames top wins ctw"));
    s.arenasEnd = plain(await rcon("minigames arenas"));
    s.itemsAfter = [plain(await rcon("clear Kai minecraft:iron_sword 0")), plain(await rcon("clear Kai minecraft:blue_wool 0"))].join(" | ");

    // Hub hotbar items (hub-items.yml, off for the other tests): back in the hub, Kai gets Cosmetics far left
    // and the compass in the middle (the Lobby bed, far right, is only for a server away from the lobby); using the compass opens /menu; they can't be dropped;
    // switched off again, they are taken away.
    const hubFile = SERVER + "/plugins/PHUWMC/hub-items.yml";
    const hubSlots = () => [0, 4, 8].map((i) => { const it = kai.inventory.slots[36 + i]; return it ? it.name : null; });
    fs.writeFileSync(hubFile, fs.readFileSync(hubFile, "utf8").replace(/^enabled: false/m, "enabled: true"));
    s.hubReload = plain(await rcon("phuwmc reload hubitems"));
    await sleep(2500);
    s.hubItems = hubSlots();
    kai.setQuickBarSlot(4);
    await sleep(400);
    const hw = nextWindow(kai);
    kai.activateItem();
    const hwin = await hw;
    s.hubMenu = hwin ? JSON.stringify(hwin.title).slice(0, 300) : null;
    s.hubMenuItems = hwin ? hwin.slots.slice(0, hwin.inventoryStart).filter(Boolean).length : 0;
    if (hwin) { try { kai.closeWindow(hwin); } catch (e) { /* closed */ } }
    await sleep(400);
    kai.setQuickBarSlot(1);
    await sleep(500);
    const headItem = kai.inventory.slots[36 + 1], pw = nextWindow(kai);
    kai.activateItem();
    const pwin = await pw;
    s.hubHead = [headItem && headItem.name, !!pwin && JSON.stringify(pwin.slots.slice(0, pwin.inventoryStart)).includes("Minigame stats")];
    if (pwin) { try { kai.closeWindow(pwin); } catch (e) { /* closed */ } }
    kai.setQuickBarSlot(4);
    await sleep(500);
    kai._client.write("block_dig", { status: 4, location: { x: 0, y: 0, z: 0 }, face: 0, sequence: ++seq });
    await sleep(800);
    s.hubAfterDrop = hubSlots();
    s.hubDropped = plain(await rcon("execute if entity @e[type=minecraft:item,nbt={Item:{id:\"minecraft:compass\"}}]"));
    fs.writeFileSync(hubFile, fs.readFileSync(hubFile, "utf8").replace(/^enabled: true/m, "enabled: false"));
    await rcon("phuwmc reload hubitems");
    await sleep(2500);
    s.hubGone = hubSlots();

    // Daily quests, streaks and achievements (off for the other tests): Kai's win from before counts for achievements at
    // once, and a second match, which Lux walks out of, does two of the day's three quests.
    const questFile = SERVER + "/plugins/PHUWMC/quests.yml", configFile = SERVER + "/plugins/PHUWMC/config.yml";
    fs.writeFileSync(questFile, fs.readFileSync(questFile, "utf8").replace(/^daily:[\s\S]*?^# On top/m, "daily:\n  easy:\n    a: {type: play, amount: 1, coins: 15, xp: 0, text: \"Play one game\"}\n"
      + "  medium:\n    b: {type: win, amount: 1, coins: 25, xp: 0, text: \"Win a game\"}\n  hard:\n    c: {type: different, amount: 5, coins: 40, xp: 80, text: \"Play 5 different games\"}\n# On top"));
    const questsOn = (on) => { fs.writeFileSync(configFile, fs.readFileSync(configFile, "utf8").replace(/^  quests: \w+/m, "  quests: " + on)); return rcon("phuwmc reload quests"); };
    kai.chat("/rules"); await sleep(1500);
    try { if (kai.currentWindow) kai.closeWindow(kai.currentWindow); } catch (e) { /* no menu */ }
    kai.chat("/rules accept"); await sleep(2000);
    const heardBefore = result.chat.Kai.length;
    s.questsOn = plain(await questsOn(true));
    s.questGreet = await waitChat("Kai", /DAILY REWARD Day 1 in a row! \+5.*There are 3 quests today/, 25000);
    await sleep(1500);
    s.questAchieved = result.chat.Kai.slice(heardBefore).filter((m) => /ACHIEVEMENT/.test(m)).join(" / ");
    const questMenu = async (cmd) => { const w = nextWindow(kai); kai.chat(cmd); const win = await w; const t = win ? win.slots.slice(0, win.inventoryStart).filter(Boolean).map((it) => JSON.stringify(it)).join("\n") : ""; if (win) { try { kai.closeWindow(win); } catch (e) { /* closed */ } } await sleep(400); return t; };
    const q1 = await questMenu("/quests");
    s.questMenu = [/Play one game/, /Win a game/, /Play 5 different games/, /1 day/, /Achievements/].map((re) => re.test(q1));
    if (s.questMenu.includes(false)) s.questMenuSeen = q1.slice(0, 2500);
    s.achievementMenu = [/First win/, /Seen it all/, /By game/].map((re) => re.test(q1)).join() + " " + (await questMenu("/achievements").then((t) => [/First win/, /Seen it all/, /By game/].map((re) => re.test(t)).join()));
    // The daily reward is claimed once, in /rewards, and the tag collection is a click away.
    const textOf = (win) => win ? win.slots.slice(0, win.inventoryStart).filter(Boolean).map((it) => JSON.stringify(it)).join("\n") : "";
    const clickOn = async (win, name) => { const at = win ? win.slots.findIndex((it, i) => it && i < win.inventoryStart && JSON.stringify(it).includes(name)) : -1; if (at < 0) return null; const w = nextWindow(kai); await kai.clickWindow(at, 0, 0).catch(() => {}); return w; };
    let wr = nextWindow(kai); kai.chat("/rewards"); let win0 = await wr;
    const before = textOf(win0);
    const claimed = await clickOn(win0, "Claim your daily reward");
    const told = await waitChat("Kai", /DAILY REWARD Claimed! \+5/, 8000);
    const after = textOf(claimed);
    s.rewards = [/Day 7/.test(before), /Welcome back gift/.test(before), told, /Come back tomorrow/.test(after) && !/Claim your daily/.test(after), /✔ Claimed/.test(after), /Tag collection/.test(after)].join();
    if (/false/.test(s.rewards)) s.rewardsSeen = [before.slice(0, 1500), after.slice(0, 1500)];
    const coll = await clickOn(claimed, "Tag collection"), ct = textOf(coll);
    s.collection = [/ of \d+ collected/.test(ct), /Event Winner/.test(ct), /Given by staff/.test(ct), /Not collected yet/.test(ct)].join();
    if (/false/.test(s.collection)) s.collectionSeen = ct;
    try { if (kai.currentWindow) kai.closeWindow(kai.currentWindow); } catch (e) { /* closed */ }
    await sleep(500);
    kai.chat("/join ctw");
    await sleep(700);
    lux.chat("/join ctw");
    const goes = () => result.chat.Kai.filter((m) => /GO! First to 3 captures wins/.test(m)).length;
    const wentBefore = goes();
    for (const until = Date.now() + 35000; Date.now() < until && goes() <= wentBefore;) await sleep(300);
    s.questMatch = goes() > wentBefore;
    await sleep(22000);
    lux.quit();
    s.questWin = await waitChat("Kai", /QUEST DONE.*Win a game.*\+25/, 20000);
    s.questGame = result.chat.Kai.some((m) => /QUEST DONE.*Play one game.*\+15/.test(m));
    await sleep(14000); // the end screen of the match
    s.questLine = String(((await questMenu("/quests")).match(/✔ Done/g) || []).length);
    s.questHeard = result.chat.Kai.slice(heardBefore).filter((m) => /QUEST|ACHIEVEMENT/.test(m)).slice(0, 12);
    s.questsOff = plain(await questsOn(false));
    await sleep(8000);

    // Multiverse (when the test server has it): /mv tp to another world works for a player with a rank tag.
    // The tag rides the player, and Minecraft refuses a teleport to another world while something does.
    s.mvPresent = /Multiverse-Core/.test(plain(await rcon("plugins")));
    if (s.mvPresent) {
      const inWorld = async (w) => plain(await rcon(`execute in minecraft:${w} if entity @a[name=Kai,distance=0..]`));
      await rcon("op Kai");            // an operator gets the Admin rank, and with it a tag above their head
      await sleep(2500);
      s.mvRank = plain(await rcon("rank view Kai"));
      s.mvList = plain(await rcon("mv list")).slice(0, 300);
      // To an exact place on the arena's stone strip (the world's own spawn is in the air, which Multiverse calls unsafe).
      s.mvTp = plain(await rcon("mv tp Kai e:pofarena:610.5,66,0.5")).slice(0, 200);   // from the console, naming the player
      await sleep(3000);
      s.mvThere = await inWorld("pofarena");
      kai.chat("/mv tp e:" + MAIN + ":0.5,-60,0.5");         // by the player, back to the main world
      await sleep(3000);
      s.mvBack = await inWorld("overworld");
      try { s.mvLog = fs.readFileSync(SERVER + "/console.log", "utf8").split("\n").filter((l) => /Failed to async teleport|Multiverse-Core\] .*(unsafe|teleport)/i.test(l)).slice(-4).join(" | ").slice(0, 500); } catch (e) { s.mvLog = "no log: " + e.message; }
      // Multiverse must leave game modes and flight alone (PHUWMC switches its enforcement off).
      s.mvEnforce = plain(await rcon("mv config enforce-flight")).slice(0, 120) + " / " + plain(await rcon("mv config enforce-gamemode")).slice(0, 120);
      await rcon("deop Kai");
      await sleep(500);
    }
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  finish(bots);
})();
setTimeout(() => { result.errors.push("timed out"); finish([]); }, 420000);
