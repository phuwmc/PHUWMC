// A whole Pillars of Fortune match, played by three bots on the CI server.
//   node pillars-bot.js <out.json> <server dir>
// Builds a small arena, then: join and leave the lobby, the countdown, cages, the start, random
// items, a kill, a fall, the winner, rewards and statistics, everyone back with what they had
// before, and the arena put back block for block.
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
    bot.rawWrite = write;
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

(async () => {
  const bots = [];
  try {
    const s = result.steps;
    // ---- An arena: three stone pillars in an empty world ----
    s.world = await rcon("minigames world create pofarena");
    await rcon(W + "forceload add -32 -32 31 31");
    await sleep(1500);
    const pillars = [[8, 0], [-8, 0], [0, 8]];
    for (const [x, z] of pillars) await rcon(W + `fill ${x} 60 ${z} ${x} 69 ${z} minecraft:stone`);
    const P = (x, y, z) => `    world: pofarena\n    x: ${x}\n    y: ${y}\n    z: ${z}\n    yaw: 0.0\n    pitch: 0.0\n`;
    let yml = "game: pillars\nenabled: false\ncorner1:\n" + P(-20.0, 40.0, -20.0).replace(/    /g, "  ") + "corner2:\n" + P(20.0, 100.0, 20.0).replace(/    /g, "  ") + "points:\n  pillar:\n";
    pillars.forEach(([x, z], i) => { yml += `    '${i + 1}':\n` + P(x + 0.5, 70.0, z + 0.5).replace(/    /g, "      "); });
    fs.mkdirSync(SERVER + "/plugins/PHUWMC/minigames/arenas", { recursive: true });
    fs.writeFileSync(SERVER + "/plugins/PHUWMC/minigames/arenas/Trio.yml", yml);
    const edit = (file, pairs) => {
      // Game files live in games/ since 3.24.
      const g = SERVER + "/plugins/PHUWMC/games/" + file;
      const f = fs.existsSync(g) ? g : SERVER + "/plugins/PHUWMC/" + file;
      let t = fs.readFileSync(f, "utf8");
      for (const [a, b] of pairs) t = t.replace(a, b);
      fs.writeFileSync(f, t);
    };
    // A results area in the main world: players arrive at 30.5 -60 30.5, with three pedestals beside it.
    const R = (x, z) => `      world: ${MAIN}\n      x: ${x}\n      y: -60.0\n      z: ${z}\n      yaw: 180.0\n      pitch: 0.0\n`;
    fs.writeFileSync(SERVER + "/plugins/PHUWMC/minigames/locations.yml",
      "results:\n  pillars:\n    arrive:\n" + R(30.5, 30.5) + "    first:\n" + R(30.5, 34.5) + "    second:\n" + R(28.5, 34.5) + "    third:\n" + R(32.5, 34.5)
      + "  sumo:\n    arrive:\n" + R(2001.5, 30.5) + "    first:\n" + R(2001.5, 34.5) + "    second:\n" + R(1998.5, 34.5) + "    third:\n" + R(2004.5, 34.5));
    edit("minigames.yml", [["countdown-seconds: 30", "countdown-seconds: 6"], ["min-seconds: 30", "min-seconds: 3"]]);
    edit("pillars.yml", [["start-countdown-seconds: 10", "start-countdown-seconds: 5"], ["interval-seconds: 5", "interval-seconds: 2"]]);
    s.reload = await rcon("minigames reload");
    s.enable = await rcon("minigames enable Trio");
    s.list = await rcon("minigames");

    // ---- Players, each holding something of their own ----
    for (const n of ["Ace", "Bea", "Cy", "Dee"]) bots.push(await join(n));
    const [ace, bea, cy, dee] = bots;
    let opened = null;
    ace.on("windowOpen", (w) => { opened = { title: JSON.stringify(w.title).slice(0, 300), slots: w.slots.filter((x) => x).length }; });
    // Only the words of the sidebar packets, in the order sent.
    const board = (b) => { const t = b.boardSeen.join(" ").replace(/\u00a7./g, ""); b.boardSeen = [];
      return (t.match(/"(?:text|value)":"[^"]{2,}"/g) || []).map((x) => x.replace(/^"(?:text|value)":"|"$/g, "")).filter((x) => !/^(string|compound|list|byte|white|gray|dark_gray|#[0-9A-Fa-f]{6}|phuwmc_\w+|line\d+)$/.test(x)).join(" ¦ ").slice(-3000); };
    await sleep(2500);
    for (const n of ["Ace", "Bea", "Cy"]) { await rcon("gamemode survival " + n); await rcon("clear " + n); }
    await rcon("give Ace minecraft:stick 3");
    await rcon("give Bea minecraft:paper 2");
    await sleep(1000);
    s.ownBefore = [items(ace), items(bea), items(cy)];
    // A launch pad in the arenas' world throws who isn't in a match.
    const deeAt = await where("Dee");
    await rcon(W + "fill 24 60 24 28 60 28 minecraft:stone"); await rcon(W + "setblock 26 61 26 minecraft:light_weighted_pressure_plate");
    await rcon("gamemode survival Dee");
    // (The bots' own physics is off: it stands beside the plate, steps onto it, and the server says how it is thrown.)
    await rcon(W + "tp Dee 25.3 61 26.5"); await sleep(2000);
    s.padHigh = 0;
    dee._client.on("entity_velocity", (d) => {
      if (!dee.entity || d.entityId !== dee.entity.id) return;
      const y = d.velocity ? d.velocity.y : d.velocityY;
      s.padHigh = Math.max(s.padHigh, Math.abs(y) > 50 ? y / 8000 : y);
    });
    for (const x of [25.6, 25.9, 26.2, 26.5]) {
      dee.rawWrite("position_look", { x, y: 61, z: 26.5, yaw: 0, pitch: 0, onGround: true, flags: { onGround: true, hasHorizontalCollision: false } });
      await sleep(50);
    }
    await sleep(1000);
    await rcon(`execute in minecraft:overworld run tp Dee ${deeAt.x} ${deeAt.y} ${deeAt.z}`);
    await sleep(1000);
    s.startTitles = 0;
    ace._client.on("set_title_subtitle", (d) => { if (/starts soon/.test(JSON.stringify(d))) s.startTitles++; });
    const hub = await where("Ace");

    // ---- The games menu ----
    ace.chat("/minigames");
    await sleep(1500);
    s.menu = opened;
    if (ace.currentWindow) ace.closeWindow(ace.currentWindow);
    await sleep(500);

    // ---- Join alone, then leave: nothing starts, and the stick is back ----
    ace.chat("/join pillars");
    ace.boardSeen = [];
    s.joinedAlone = await waitChat("Ace", /Ace joined .*1\/3/, 5000);
    await sleep(2500);
    s.itemsInLobby = items(ace);
    s.lobbyBoard = board(ace);
    ace.chat("/join pillars");
    s.doubleJoin = await waitChat("Ace", /already in a game/, 4000);
    ace.chat("/spawn");
    s.commandBlocked = await waitChat("Ace", /doesn't work while you are in a game/, 4000);
    ace.chat("/leave");
    s.leftLobby = await waitChat("Ace", /You left the game/, 5000);
    await sleep(1200);
    s.itemsAfterLeave = items(ace);
    ace.chat("/leave");
    s.leaveNothing = await waitChat("Ace", /You are not in a game/, 4000);

    // ---- Three join: countdown, then the match ----
    ace.chat("/join pillars");
    await sleep(600);
    bea.chat("/join pillars");
    s.countdown = await waitChat("Bea", /starts in 6 seconds/, 6000);
    await sleep(600);
    cy.chat("/join pillars");
    s.status = await rcon("minigames status");
    s.cagesMessage = await waitChat("Cy", /The cages open in 5 seconds/, 12000);
    await sleep(1200);
    s.placeInCage = [await where("Ace"), await where("Bea"), await where("Cy")];
    s.cageBlock = await rcon(IF + "9 70 0 minecraft:glass");
    s.itemsInCage = [items(ace), items(bea), items(cy)];
    // Nobody can be hurt before the start.
    s.damageBeforeStart = await rcon("damage Cy 5 minecraft:generic");
    s.go = await waitChat("Ace", /GO!/, 12000);
    await sleep(800);
    s.cageGone = await rcon(IF + "9 70 0 minecraft:air");
    await sleep(6500); // three item rounds at 2 seconds
    s.loot = [items(ace), items(bea), items(cy)];
    s.statusRunning = await rcon("minigames status");
    s.matchBoard = board(ace);
    // Chat: the match talks among itself; the server outside doesn't reach it.
    const mark = { ace: result.chat.Ace.length, bea: result.chat.Bea.length, dee: result.chat.Dee.length };
    dee.chat("hello-from-outside");
    ace.chat("gg-inside");
    await sleep(1500);
    s.chat = {
      beaHeardAce: result.chat.Bea.slice(mark.bea).some((m) => m.includes("gg-inside")),
      deeHeardAce: result.chat.Dee.slice(mark.dee).some((m) => m.includes("gg-inside")),
      aceHeardDee: result.chat.Ace.slice(mark.ace).some((m) => m.includes("hello-from-outside")),
    };
    // Staff watch unseen: Dee (a Mod here) is vanished and flying, and is not a player of the match.
    await rcon("rank set Dee mod");
    await sleep(500);
    // /spectate is the list of live games as a menu; its entry (or /spectate <arena>) starts watching.
    let spectateWindow = null;
    dee.once("windowOpen", (w) => { spectateWindow = w; });
    dee.chat("/spectate");
    await sleep(2000);
    s.spectateMenu = spectateWindow ? { title: JSON.stringify(spectateWindow.title).slice(0, 200),
      listsTrio: spectateWindow.slots.filter((x) => x).some((x) => JSON.stringify(x).includes("Trio")) } : null;
    if (dee.currentWindow) dee.closeWindow(dee.currentWindow);
    await sleep(400);
    const oldBefore = result.chat.Dee.length;
    dee.chat("/minigames watch Trio");
    await sleep(900);
    s.oldWatch = result.chat.Dee.slice(oldBefore);
    dee.chat("/spectate Trio");
    s.watching = await waitChat("Dee", /You are watching Trio unseen/, 5000);
    await sleep(1500);
    s.watchMode = dee.game.gameMode;
    s.watchWhere = await where("Dee");
    s.watchStatus = await rcon("minigames status");
    s.aceSeesDee = Object.keys(ace.players).includes("Dee") && !!ace.players.Dee.entity;
    dee.chat("/minigames stop Trio");
    s.modCannotStop = await waitChat("Dee", /don't have permission/, 4000);
    dee.chat("/leave");
    s.stoppedWatching = await waitChat("Dee", /You stopped watching/, 5000);
    await sleep(1200);
    s.deeAfter = { mode: dee.game.gameMode, where: await where("Dee") };
    // A Mod can't switch to creative in the lobby (or in a minigame): that is for Admins.
    dee.chat("/gmc");
    s.modNoCreative = await waitChat("Dee", /can't use creative mode in the lobby/, 4000);
    await sleep(600);
    s.deeModeAfterGmc = dee.game.gameMode;
    // Something to restore: blocks added and removed while the match runs.
    await rcon(W + "setblock 0 75 0 minecraft:gold_block");
    await rcon(W + "setblock 8 69 0 minecraft:air");
    await rcon(W + "summon minecraft:item 0 76 0 {Item:{id:\"minecraft:diamond\",count:1}}");

    // ---- Cy is killed by Ace, Bea falls: Ace wins ----
    s.kill = await rcon("damage Cy 1000 minecraft:player_attack by Ace");
    s.cyOut = await waitChat("Ace", /Cy was eliminated by Ace.*2 left/, 5000);
    await sleep(1000);
    s.cySpectator = cy.game.gameMode;
    s.cyItems = items(cy);
    s.fall = await rcon("damage Bea 1000 minecraft:out_of_world");
    s.beaOut = await waitChat("Ace", /Bea fell/, 5000);
    s.winner = await waitChat("Cy", /Ace wins Pillars of Fortune/, 5000);
    s.reward = await waitChat("Ace", /Match rewards: \+\d+ coins, \+\d+ XP/, 6000);
    s.rewardLine = result.chat.Ace.find((m) => /Match rewards/.test(m)) || null;
    s.loserReward = result.chat.Bea.find((m) => /Match rewards/.test(m)) || null;
    s.thirdReward = (result.chat.Cy || []).find((m) => /Match rewards/.test(m)) || null;
    await sleep(11000); // the end screen, then home, then the arena is restored
    const resultsAt = Date.now() - 3000;
    s.ownAfter = [items(ace), items(bea), items(cy)];
    s.modesAfter = [ace.game.gameMode, bea.game.gameMode, cy.game.gameMode];
    s.homeAgain = await where("Ace");
    s.hub = hub;
    // The podium: three figures, the winner in the middle, named and wearing the players' skins.
    s.figures = await rcon("execute if entity @e[type=minecraft:mannequin,tag=phuwmc_podium]");
    const figure = (x, z, what) => rcon(`data get entity @e[type=minecraft:mannequin,tag=phuwmc_podium,x=${x},y=-60,z=${z},distance=..1,limit=1] ${what}`);
    s.firstName = await figure(30.5, 34.5, "CustomName");
    s.secondName = await figure(28.5, 34.5, "CustomName");
    s.thirdName = await figure(32.5, 34.5, "CustomName");
    s.firstProfile = (await figure(30.5, 34.5, "profile")).slice(0, 300);
    // The name and description are on a text display above each figure, so both show from afar.
    s.firstLabel = await rcon("data get entity @e[type=minecraft:text_display,tag=phuwmc_podium,x=30.5,y=-58,z=34.5,distance=..1,limit=1] text");
    // (Minecraft shortens a long text when printing it, so the description, the last part, is read on its own.)
    s.firstLabelEnd = await rcon("data get entity @e[type=minecraft:text_display,tag=phuwmc_podium,x=30.5,y=-58,z=34.5,distance=..1,limit=1] text.extra[-1]");
    s.labels = await rcon("execute if entity @e[type=minecraft:text_display,tag=phuwmc_podium]");
    s.figureHit = await rcon("damage @e[type=minecraft:mannequin,tag=phuwmc_podium,limit=1] 50 minecraft:generic");
    s.figuresAfterHit = await rcon("execute if entity @e[type=minecraft:mannequin,tag=phuwmc_podium]");
    s.goldGone = await rcon(IF + "0 75 0 minecraft:air");
    s.pillarBack = await rcon(IF + "8 69 0 minecraft:stone");
    s.itemsGone = await rcon(W + "execute unless entity @e[type=minecraft:item,x=0,y=70,z=0,distance=..40]");
    s.statsAce = (await rcon("minigames top played pillars")) + " | " + (await rcon("minigames top kills pillars"));
    s.statsBea = await rcon("minigames top wins pillars");
    s.top = await rcon("minigames top wins");
    s.arenas = await rcon("minigames arenas");
    s.sessions = fs.readdirSync(SERVER + "/plugins/PHUWMC/data/minigames/sessions").filter((f) => f.endsWith(".yml")).length;
    // A second match straight away in the same (restored) arena, stopped by an admin.
    ace.chat("/join pillars");
    await sleep(500);
    bea.chat("/join pillars");
    s.secondStart = false;
    for (let i = 0; i < 80 && !s.secondStart; i++) {
      s.secondStart = result.chat.Bea.filter((m) => /The cages open/.test(m)).length >= 2;
      if (!s.secondStart) await sleep(250);
    }
    s.statusSecond = await rcon("minigames status");
    s.stop = await rcon("minigames stop Trio");
    await sleep(12000);
    s.afterStop = [items(ace), items(bea)];
    s.homeAfterStop = await where("Ace");
    // Cy stayed at the results area: 30 seconds after arriving there they are sent on to the hub.
    while (Date.now() - resultsAt < 36000) await sleep(500);
    s.cyAfterResults = await where("Cy");
    s.cyToldBack = result.chat.Cy.some((m) => /Back to the lobby/.test(m));
    s.aceToldBack = result.chat.Ace.some((m) => /Back to the lobby/.test(m));
    s.figuresAfterStop = await rcon("execute if entity @e[type=minecraft:mannequin,tag=phuwmc_podium]");
    s.labelsAfterStop = await rcon("execute if entity @e[type=minecraft:text_display,tag=phuwmc_podium]");
    s.arenasEnd = await rcon("minigames arenas");

    // ---- A second arena: the NPC command now opens the arena menu; choose, quick join, spectate ----
    await rcon(W + "forceload add 80 -32 127 31");
    await sleep(1500);
    for (const [x, z] of [[108, 0], [92, 0]]) await rcon(W + `fill ${x} 60 ${z} ${x} 69 ${z} minecraft:stone`);
    let duo = "game: pillars\nenabled: false\ncorner1:\n" + P(80.0, 40.0, -20.0).replace(/    /g, "  ") + "corner2:\n" + P(120.0, 100.0, 20.0).replace(/    /g, "  ") + "points:\n  pillar:\n";
    [[108, 0], [92, 0]].forEach(([x, z], i) => { duo += `    '${i + 1}':\n` + P(x + 0.5, 70.0, z + 0.5).replace(/    /g, "      "); });
    fs.writeFileSync(SERVER + "/plugins/PHUWMC/minigames/arenas/Duo.yml", duo);
    await rcon("minigames reload");
    s.enableDuo = await rcon("minigames enable Duo");
    for (const b of [ace, bea, cy]) { b.chat("/leave"); }
    await sleep(1500);
    const plain = (t) => (t || "").replace(/§./g, "");
    // Players join a game, not a map: naming an arena is refused.
    ace.chat("/join pillars Duo");
    s.selRefused = await waitChat("Ace", /You don.t pick a map/, 4000);
    s.selStatusRefused = plain(await rcon("minigames status"));
    // With two arenas /join pillars puts the player straight into one (no arena menu).
    let arenaMenu = null;
    ace.once("windowOpen", (w) => { arenaMenu = w; });
    ace.chat("/join pillars");
    s.selQuickFirst = await waitChat("Ace", /Ace joined/, 5000);
    s.selMenuOpened = arenaMenu !== null;
    ace.chat("/leave");
    await sleep(1500);
    // The console (NPCs, admins) can still choose: two lobbies, one per arena.
    await rcon("join pillars Duo Ace");
    s.selAceJoined = await waitChat("Ace", /Ace joined .*1\/2/, 5000);
    await rcon("join pillars Trio Bea");
    await sleep(1500);
    s.selStatusTwo = plain(await rcon("minigames status"));
    // Quick join goes to the fullest lobby with a free place (Duo), and its countdown starts the match there.
    bea.chat("/leave");
    await sleep(1500);
    // /minigames quickjoin, queue and top are for admins only now: a player is refused, the console puts her in.
    const deniedBefore = result.chat.Bea.filter((m) => /don't have permission/.test(m)).length;
    bea.chat("/minigames quickjoin pillars");
    await sleep(1200);
    bea.chat("/minigames top");
    await sleep(1200);
    s.selDenied = result.chat.Bea.filter((m) => /don't have permission/.test(m)).length - deniedBefore;
    await rcon("minigames quickjoin pillars Bea");
    s.selQuick = await waitChat("Bea", /Bea joined .*2\/2/, 5000);
    const before = result.chat.Bea.filter((m) => /The cages open/.test(m)).length;
    s.selStarted = false;
    for (let i = 0; i < 80 && !s.selStarted; i++) {
      s.selStarted = result.chat.Bea.filter((m) => /The cages open/.test(m)).length > before;
      if (!s.selStarted) await sleep(250);
    }
    s.selStatusMatch = plain(await rcon("minigames status"));
    // Choosing an arena with a game in progress watches it; /leave gives everything back.
    await rcon("give Cy minecraft:emerald 1");
    await sleep(800);
    await rcon("join pillars Duo Cy");
    s.selSpectating = await waitChat("Cy", /You are watching the game in Duo/, 5000);
    await sleep(1500);
    s.selCyMode = cy.game && cy.game.gameMode;
    s.selStatusWatched = plain(await rcon("minigames status"));
    cy.chat("/leave");
    await sleep(1500);
    s.selCyItems = items(cy);
    s.selCyModeAfter = cy.game && cy.game.gameMode;
    // An arena that isn't one of the game's is refused.
    cy.chat("/join pillars Nowhere");
    s.selUnknown = await waitChat("Cy", /no arena called Nowhere/, 4000);
    s.selStop = await rcon("minigames stop Duo");
    await sleep(12000);
    s.selArenasEnd = plain(await rcon("minigames arenas"));

    // ---- Sumo: one platform, punches push but never hurt, falling out of the box is out ----
    await rcon(W + "forceload add 184 -16 215 15");
    await sleep(1500);
    await rcon(W + "fill 195 64 -5 205 64 5 minecraft:stone");
    let ring = "game: sumo\nenabled: false\ncorner1:\n" + P(190.0, 60.0, -10.0).replace(/    /g, "  ") + "corner2:\n" + P(210.0, 80.0, 10.0).replace(/    /g, "  ") + "points:\n  spawn:\n";
    [[198, 0], [202, 0]].forEach(([x, z], i) => { ring += `    '${i + 1}':\n` + P(x + 0.5, 65.0, z + 0.5).replace(/    /g, "      "); });
    fs.writeFileSync(SERVER + "/plugins/PHUWMC/minigames/arenas/Ring.yml", ring);
    await rcon("minigames reload");
    await rcon(W + "fill 192 64 -7 192 68 -7 minecraft:stone"); // the wall of the signs, saved with the arena
    s.sumoEnable = await rcon("minigames enable Ring");
    s.sumoList = plain(await rcon("minigames"));
    // Hung up by an admin: stays when the arena is put back. Placed in a match (marked) and a dropped item: gone.
    await rcon(W + 'summon minecraft:item_frame 192 66 -6 {Facing:3b,Invisible:1b,Tags:["ci_sign"],Item:{id:"minecraft:stick",count:1}}');
    await rcon(W + 'summon minecraft:item_frame 192 67 -6 {Facing:3b,Tags:["ci_sign","phuwmc_match_placed"]}');
    await rcon(W + 'summon minecraft:armor_stand 194 64 -7 {NoGravity:1b,Tags:["ci_sign"]}');
    await rcon(W + 'summon minecraft:text_display 194 70 -7 {text:"hello",Tags:["ci_sign"]}');
    await rcon(W + 'summon minecraft:item 194 64 -6 {NoGravity:1b,Tags:["ci_sign"],Item:{id:"minecraft:stone",count:1}}');
    const signs = async (type) => plain(await rcon(W + "execute if entity @e[tag=ci_sign,type=minecraft:" + type + "]"));
    s.signsBefore = [await signs("item_frame"), await signs("armor_stand"), await signs("text_display"), await signs("item")];
    board(bea);
    ace.chat("/join sumo");
    await sleep(600);
    bea.chat("/join sumo");
    s.sumoStarting = await waitChat("Bea", /The fight starts in/, 20000);
    s.sumoFight = await waitChat("Bea", /Bare hands only/, 12000);
    await sleep(800);
    s.sumoStatus = plain(await rcon("minigames status"));
    s.sumoWhere = await where("Bea");
    s.sumoBoardText = board(bea);
    await rcon(W + 'damage @e[tag=ci_sign,type=minecraft:item_frame,limit=1,nbt={Invisible:1b}] 1 minecraft:player_attack by Ace');
    s.signHit = await rcon(W + "data get entity @e[tag=ci_sign,type=minecraft:item_frame,limit=1,nbt={Invisible:1b}] Item.id");
    await rcon("damage Bea 5 minecraft:generic");
    await rcon("damage Bea 4 minecraft:player_attack by Ace");
    await sleep(600);
    s.sumoHealth = await rcon("data get entity Bea Health");
    s.sumoFall = await rcon("damage Bea 1000 minecraft:out_of_world");
    s.sumoOut = await waitChat("Ace", /Bea was knocked off by Ace/, 5000);
    s.sumoWin = await waitChat("Ace", /Ace wins Sumo/, 5000);
    await sleep(12000);
    // The podium is far from spawn, and the second pedestal is across a chunk border from where players arrive.
    s.sumoFigures = await rcon("execute if entity @e[type=minecraft:mannequin,tag=phuwmc_podium,x=2000,y=-60,z=34,distance=..10]");
    s.sumoSecond = await rcon("data get entity @e[type=minecraft:mannequin,tag=phuwmc_podium,x=1998.5,y=-60,z=34.5,distance=..1,limit=1] CustomName");
    s.signsAfter = [await signs("item_frame"), await signs("armor_stand"), await signs("text_display"), await signs("item")];
    s.sumoStats = plain(await rcon("minigames top wins sumo"));
    s.sumoArenasEnd = plain(await rcon("minigames arenas"));

    // ---- Build Battle: theme vote, build in Creative on your own plot, rate each build, best score wins ----
    fs.writeFileSync(SERVER + "/plugins/PHUWMC/buildbattle.yml", "start-countdown-seconds: 3\nplot:\n  size: 9\n  height: 10\n"
      + "modes:\n  classic:\n    theme-vote-seconds: 6\n    theme-choices: 3\n    build-seconds: 14\n    vote-seconds-per-plot: 6\n");
    await rcon(W + "forceload add 296 -24 344 23");
    await sleep(1500);
    await rcon(W + "fill 300 63 -20 340 63 20 minecraft:stone");
    let plots = "game: buildbattle\nenabled: false\ncorner1:\n" + P(300.0, 60.0, -20.0).replace(/    /g, "  ") + "corner2:\n" + P(340.0, 90.0, 20.0).replace(/    /g, "  ") + "points:\n  plot:\n";
    [[310, 0], [330, 0]].forEach(([x, z], i) => { plots += `    '${i + 1}':\n` + P(x + 0.5, 64.0, z + 0.5).replace(/    /g, "      "); });
    fs.writeFileSync(SERVER + "/plugins/PHUWMC/minigames/arenas/Plots.yml", plots);
    s.bbReload = plain(await rcon("minigames reload"));
    s.bbEnable = await rcon("minigames enable Plots");
    s.bbList = plain(await rcon("minigames"));
    await rcon("give Ace minecraft:diamond 3");
    ace.chat("/join buildbattle");
    await sleep(600);
    bea.chat("/join buildbattle");
    s.bbStarting = await waitChat("Bea", /The theme vote starts in/, 25000);
    s.bbThemeVote = await waitChat("Bea", /Vote for a theme!/, 10000);
    await sleep(500);
    ace.chat("/minigames pick 1");
    s.bbThemeVoted = await waitChat("Ace", /You voted for /, 4000);
    s.bbBuild = await waitChat("Ace", /The theme is /, 12000);
    await sleep(1200);
    s.bbMode = await rcon("data get entity Ace playerGameType");
    // Something on both plots for the showcase, which stands in the main world: with lava, which must not come along.
    await rcon("forceload add 480 480 520 520");
    await rcon("setblock 502 -59 502 minecraft:stone_bricks"); // something in the area: never in the way, and back afterwards
    s.showSet = plain(await rcon("showcase set world 480 -61 480 520 -61 520"));
    for (const x of [310, 330]) { await rcon(W + `fill ${x - 1} 65 -1 ${x + 1} 68 1 minecraft:gold_block`); await rcon(W + `setblock ${x} 69 0 minecraft:lava`); }
    s.bbBoardText = board(ace);
    s.bbWhere1 = await where("Ace");
    // Into the other builder's plot: put back on their own within a second or so.
    await rcon(W + "tp Ace 330.5 65 0.5");
    await sleep(2500);
    s.bbWhere2 = await where("Ace");
    // Only your own plot can be changed; water does not leave a plot. (Placed by the server here: what is checked is the game's own rule.)
    ace.chat("/minigames pick 0");
    s.bbNoVote = await waitChat("Ace", /nothing to vote on/, 3000);
    s.bbTimeUp = await waitChat("Bea", /Now everyone rates each build/, 20000);
    await sleep(800);
    s.bbModeTour = await rcon("data get entity Ace playerGameType");
    ace.chat("/minigames pick 5");
    s.bbOwn = await waitChat("Ace", /can't rate your own build/, 3000);
    bea.chat("/minigames pick 5");
    s.bbRated = await waitChat("Bea", /You rated this build Legendary/, 3000);
    s.bbWasBy = await waitChat("Bea", /That build was by Ace/, 9000);
    await sleep(800);
    ace.chat("/minigames pick 1");
    s.bbRated2 = await waitChat("Ace", /You rated this build Poop/, 3000);
    s.bbPlace = await waitChat("Bea", /#1 Ace · 5\.0\/5/, 9000);
    s.bbWin = await waitChat("Bea", /Ace wins Build Battle/, 5000);
    await sleep(14000);
    s.bbModeAfter = await rcon("data get entity Ace playerGameType");
    s.bbItemsAfter = (await rcon("clear Ace minecraft:diamond 0")) + " / " + (await rcon("clear Ace #minecraft:terracotta 0"));
    s.bbStats = plain(await rcon("minigames top wins buildbattle"));
    s.bbArenasEnd = plain(await rcon("minigames arenas"));
    const isBlock = async (at, what) => /passed/i.test(plain(await rcon(`execute in minecraft:overworld if block ${at} minecraft:${what}`)));
    s.showUp = [await isBlock("500 -59 500", "gold_block"), await isBlock("501 -56 501", "gold_block"), await isBlock("496 -61 496", "stone"), await isBlock("500 -55 500", "air"), await isBlock("502 -59 502", "air")];
    await rcon("tp Ace 500 -60 510"); await sleep(6500);
    s.showSign = plain(await rcon("data get entity @e[type=minecraft:text_display,tag=phuwmc-showcase,limit=1] text"));
    s.showNow = plain(await rcon("showcase"));
    s.showGone = plain(await rcon("showcase remove")); await sleep(2500);
    s.showBack = [await isBlock("500 -59 500", "air"), await isBlock("496 -61 496", "grass_block"), await isBlock("502 -59 502", "stone_bricks")];
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  finish(bots);
})();
setTimeout(() => { result.errors.push("timed out"); finish([]); }, 440000);
