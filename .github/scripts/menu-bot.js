// The server menus (menus.yml) played by bots on the CI server.
//   node menu-bot.js <out.json>
// Plain never answers the resource pack request, so it gets the fallback look: Minecraft items, the
// glass frame. Artist loads the pack, so it gets PHUWMC's window (drawn through the
// title), and the icon items.
const mineflayer = require("mineflayer");
const fs = require("fs");
const net = require("net");

const OUT = process.argv[2];
const SERVER = require("path").dirname(OUT);
const result = { errors: [], plain: {}, artist: {}, players: {} };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const NBT_TYPES = new Set(["string", "compound", "list", "byte", "int", "short", "long", "float", "double", "end", "byteArray", "intArray", "longArray"]);
// The words of a text component as the client would show them: its own text, then its children, in order.
// (Components arrive as NBT: {type, value} wrappers around {text, extra, color, font...}.)
function textOf(o) {
  if (o === null || o === undefined) return "";
  if (typeof o === "string") {
    if (o.startsWith("{") || o.startsWith("[")) { try { return textOf(JSON.parse(o)); } catch (e) { /* plain text */ } }
    return o;
  }
  if (typeof o !== "object") return "";
  if (Array.isArray(o)) return o.map(textOf).join("");
  if (typeof o.type === "string" && NBT_TYPES.has(o.type) && "value" in o) return textOf(o.value);
  return textOf(o.text) + textOf(o[""]) + textOf(o.extra);
}
// An item's name and lore lines.
function itemText(it) {
  const parts = [];
  for (const c of it.components || []) {
    if (c.type === "custom_name" || c.type === "item_name") parts.push(textOf(c.data));
    if (c.type === "lore") for (const line of (Array.isArray(c.data) ? c.data : [c.data])) parts.push(textOf(line));
  }
  return parts.join(" | ");
}
// A menu as the client got it: title text, the raw title (fonts included), every item's text, and the raw data of the two slots the checks look at.
function snapshot(window) {
  const items = {}, raw = {};
  window.slots.forEach((it, i) => {
    if (it && i < window.inventoryStart) {
      items[i] = itemText(it);
      if (i === 0 || i === 19) raw[i] = it.name + " " + JSON.stringify(it.components || it.nbt || "");
    }
  });
  return { title: textOf(window.title), rawTitle: JSON.stringify(window.title), items, raw };
}
function nextWindow(bot, ms = 5000) {
  return new Promise((resolve) => {
    const t = setTimeout(() => resolve(null), ms);
    bot.once("windowOpen", (w) => { clearTimeout(t); setTimeout(() => resolve(w), 700); });
  });
}
function rcon(command) {
  return new Promise((resolve) => {
    const sock = net.connect(25576, "127.0.0.1");
    const packet = (id, type, body) => { const b = Buffer.from(body, "utf8"); const buf = Buffer.alloc(14 + b.length); buf.writeInt32LE(10 + b.length, 0); buf.writeInt32LE(id, 4); buf.writeInt32LE(type, 8); b.copy(buf, 12); return buf; };
    let got = Buffer.alloc(0), authed = false;
    const done = (v) => { try { sock.destroy(); } catch (e) { /* closed */ } resolve(v == null ? "" : String(v).replace(/§./g, "")); };
    setTimeout(() => done(""), 8000);
    sock.on("connect", () => sock.write(packet(1, 3, "bottest")));
    sock.on("data", (d) => {
      got = Buffer.concat([got, d]);
      while (got.length >= 4 && got.length >= got.readInt32LE(0) + 4) {
        const len = got.readInt32LE(0), id = got.readInt32LE(4), body = got.slice(12, 4 + len - 2).toString("utf8");
        got = got.slice(4 + len);
        if (!authed) { if (id === -1) return done(""); authed = true; sock.write(packet(2, 2, command)); } else return done(body);
      }
    });
    sock.on("error", (e) => { result.errors.push("rcon: " + e.message); done(""); });
  });
}
function join(name, acceptPack) {
  return new Promise((resolve) => {
    const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: name, auth: "offline", version: process.env.BOT_VERSION || "1.21.4", hideErrors: false });
    const rec = (result.players[name] = { messages: [], actionbars: [], rawBars: [] });
    bot.once("login", () => { bot.physicsEnabled = false; });
    if (acceptPack) {
      bot._client.on("add_resource_pack", (p) => {
        const status = (code) => bot._client.write("resource_pack_receive", { uuid: p.uuid, result: code });
        status(3); status(4); status(0);
      });
    }
    const write = bot._client.write.bind(bot._client);
    bot._client.write = (n, data) => { if (n === "position" || n === "position_look" || n === "look" || n === "flying") return; write(n, data); };
    bot._client.on("packet", (data, meta) => {
      if (meta.name === "action_bar" || meta.name === "set_action_bar_text" || (meta.name === "system_chat" && (data.isActionBar || data.overlay))) {
        rec.actionbars.push(textOf(data.text !== undefined ? data.text : data.content !== undefined ? data.content : data));
        rec.rawBars.push(JSON.stringify(data));
      }
    });
    bot.on("messagestr", (msg, position) => { if (position !== "game_info") rec.messages.push(msg); });
    bot.on("kicked", (r) => { rec.kicked = typeof r === "string" ? r : JSON.stringify(r); });
    bot.on("error", (e) => result.errors.push(name + " error: " + e.message));
    bot.once("spawn", () => resolve(bot));
    setTimeout(() => resolve(bot), 20000);
  });
}
// Runs a command that should open a menu; returns its snapshot (or null).
async function openWith(bot, command) {
  const w = nextWindow(bot);
  bot.chat(command);
  const win = await w;
  return win ? snapshot(win) : null;
}
// Clicks the first item whose text contains `text`; returns the menu that opens (or the same menu redrawn).
async function click(bot, text, expectNew = true, button = 0) {
  const win = bot.currentWindow;
  if (!win) return { missing: text, reason: "no menu open" };
  const snap = snapshot(win);
  const slot = Object.keys(snap.items).find((k) => snap.items[k].includes(text));
  if (slot === undefined) return { missing: text, menu: snap.items };
  const w = expectNew ? nextWindow(bot) : null;
  try { await bot.clickWindow(Number(slot), button, 0); } catch (e) { return { error: text + ": " + e.message }; }
  if (expectNew) { const next = await w; return next ? snapshot(next) : { closed: true }; }
  await sleep(900);
  return bot.currentWindow ? snapshot(bot.currentWindow) : { closed: true };
}
function close(bot) { try { if (bot.currentWindow) bot.closeWindow(bot.currentWindow); } catch (e) { /* gone */ } }

function finish(bots) {
  try { fs.writeFileSync(OUT, JSON.stringify(result, null, 2)); } catch (e) { /* the shell reports a missing file */ }
  for (const b of bots) { try { b.quit(); } catch (e) { /* gone */ } }
  setTimeout(() => process.exit(0), 300);
}

(async () => {
  const bots = [];
  try {
    const plain = await join("Plain", false);
    bots.push(plain);
    const artist = await join("Artist", true);
    bots.push(artist);
    await sleep(2500);
    const started = Date.now();
    result.give = await rcon("givecoins Artist 1250");
    result.give2 = await rcon("givecoins Plain 40");
    const P = result.plain, A = result.artist;

    // ---- Plain: the fallback look, navigation, lists, toggles ----
    await rcon("give Plain minecraft:stone 3"); await sleep(800);
    const shown = (bot) => { const w = bot.currentWindow; return w ? w.slots.slice(w.inventoryStart, w.inventoryEnd).filter(Boolean).length : -1; };
    P.itemsBefore = plain.inventory.items().length;
    P.main = await openWith(plain, "/menu");
    await sleep(600);
    P.hiddenOpen = shown(plain);
    P.travel = await click(plain, "Settings");
    await sleep(600);
    P.hiddenAfterClick = shown(plain);
    P.itemsServer = await rcon("data get entity Plain Inventory");
    P.backToMain = await click(plain, "Return to the last menu");
    close(plain); await sleep(900);
    P.itemsBack = plain.inventory.items().length;
    P.settings = await openWith(plain, "/menu settings");
    const chatBefore = result.players.Plain.messages.length;
    P.sidebarOff = await click(plain, "Sidebar", false);
    P.sidebarOn = await click(plain, "Click to switch on", false);
    P.settingsChat = result.players.Plain.messages.slice(chatBefore);
    close(plain); await sleep(500);
    P.profileOther = await openWith(plain, "/menu profile Artist");
    close(plain); await sleep(500);
    P.profileSelf = await openWith(plain, "/menu profile");
    P.stats = await click(plain, "Playtime");
    close(plain); await sleep(500);
    P.rules = await openWith(plain, "/menu rules");
    close(plain); await sleep(500);
    // /rules is the same menu; its button accepts the rules (opening the menu does not).
    P.rulesCommand = await openWith(plain, "/rules");
    await sleep(2600);
    P.rulesStillOpen = plain.currentWindow ? snapshot(plain.currentWindow) : { closed: true };
    const beforeAccept = result.players.Plain.messages.length;
    await click(plain, "Read and accept", false);
    await sleep(2500);
    P.rulesClosed = !plain.currentWindow;       // accepting closes the menu
    close(plain); await sleep(400);
    P.rulesAfter = await openWith(plain, "/rules");
    P.acceptChat = result.players.Plain.messages.slice(beforeAccept);
    close(plain); await sleep(500);
    // The leaderboard commands open their menus.
    // /stats: every minigame, then one game's page, back to the list; the same from the profile.
    P.statsList = await openWith(plain, "/menu minigame-stats");
    P.statsPillars = await click(plain, "Pillars of Fortune");
    P.statsBack = await click(plain, "Back");
    P.statsSumo = await click(plain, "Sumo");
    close(plain); await sleep(500);
    P.profileForStats = await openWith(plain, "/menu profile");
    P.profileStats = await click(plain, "Minigame stats");
    close(plain); await sleep(500);
    P.cmdTopTime = await openWith(plain, "/topplaytime");
    close(plain); await sleep(500);
    P.cmdTopTeams = await openWith(plain, "/topparties");
    close(plain); await sleep(500);
    P.cmdOptions = await openWith(plain, "/options");
    close(plain); await sleep(500);
    // /team and /teams are the teams menu: before a team, as its leader, and after disbanding.
    P.teamNone = await openWith(plain, "/party");
    close(plain); await sleep(500);
    plain.chat("/party create Menuers"); await sleep(1500);
    P.teamMine = await openWith(plain, "/team");
    close(plain); await sleep(500);
    plain.chat("/party disband now"); await sleep(1500);
    P.teamGone = await openWith(plain, "/team");
    close(plain); await sleep(500);
    // ---- Right-clicking a player opens their profile; a left click is still just a hit ----
    await rcon("verify Artist");
    await rcon("tp Artist Plain"); await sleep(1500);
    const clickPlayer = async (right) => {
      const target = plain.players.Artist && plain.players.Artist.entity;
      if (!target) return { missing: "Artist is not in view" };
      const w = nextWindow(plain, 3000);
      if (right) {
        // A right click as a 1.21 client sends it: "interact at" the entity, then "interact", with the main hand.
        try {
          plain._client.write("use_entity", { target: target.id, mouse: 2, x: 0, y: 1, z: 0, hand: 0, sneaking: false });
          plain._client.write("use_entity", { target: target.id, mouse: 0, hand: 0, sneaking: false });
        } catch (e) { return { error: e.message }; }
      } else plain.attack(target);
      const win = await w;
      return win ? snapshot(win) : { closed: true };
    };
    P.clickProfile = await clickPlayer(true);
    close(plain); await sleep(900);
    // Also in a world with an arena in it, as long as they are not in a game there.
    P.clickArena = [String(await rcon("minigames createarena pillars Clickworld"))];
    await sleep(1000);
    P.clickArena.push(await clickPlayer(true), String(await rcon("minigames validate Clickworld")));
    close(plain); await sleep(900);
    await rcon("minigames deletearena Clickworld confirm");
    P.clickHit = await clickPlayer(false);
    close(plain); await sleep(900);
    // The invite button follows how things stand: no team, leader, invite sent, same team.
    plain.chat("/party create Clickers"); await sleep(1500);
    P.inviteCan = await openWith(plain, "/menu profile Artist");
    const beforeInvite = result.players.Plain.messages.length;
    await click(plain, "Invite to your party", false);
    await sleep(2600);
    P.inviteSent = plain.currentWindow ? snapshot(plain.currentWindow) : { closed: true };
    close(plain); await sleep(500);
    plain.chat("/party invite Artist"); await sleep(1200);
    P.inviteChat = result.players.Plain.messages.slice(beforeInvite);
    artist.chat("/party accept"); await sleep(1500);
    P.inviteSame = await openWith(plain, "/menu profile Artist");
    close(plain); await sleep(500);
    // Friends: asked from the menu a right click opens, answered in chat, and then on the list; ended again by the other one.
    const beforeFriends = { plain: result.players.Plain.messages.length, artist: result.players.Artist.messages.length };
    P.friendAdd = await openWith(plain, "/menu profile Artist");
    await click(plain, "Add as a friend", false);
    await sleep(2000);
    P.friendSent = plain.currentWindow ? snapshot(plain.currentWindow) : { closed: true };
    close(plain); await sleep(500);
    P.friendRequests = await openWith(artist, "/friends");
    close(artist); await sleep(500);
    artist.chat("/friend accept Plain"); await sleep(1800);
    P.friendYes = await openWith(plain, "/menu profile Artist");
    close(plain); await sleep(500);
    P.friendList = await openWith(plain, "/friends");
    P.friendOne = await click(plain, "Artist");
    close(plain); await sleep(500);
    artist.chat("/friend remove Plain"); await sleep(1800);
    P.friendGone = await openWith(plain, "/friends");
    close(plain); await sleep(500);
    P.friendChat = { plain: result.players.Plain.messages.slice(beforeFriends.plain), artist: result.players.Artist.messages.slice(beforeFriends.artist) };
    plain.chat("/party disband now"); await sleep(1200);
    close(plain); await sleep(500);
    // /report: the list of other players, a report with the text typed (the pop-up can't be answered by a bot),
    // staff are told, and it waits in /mod until it is marked handled.
    P.rankUp = await rcon("rank set Artist admin"); await sleep(800); // staff for the report and the admin menu
    P.reportList = await openWith(plain, "/report");
    close(plain); await sleep(400);
    const beforeReport = { plain: result.players.Plain.messages.length, artist: result.players.Artist.messages.length };
    plain.chat("/report Artist he broke my house and took the door"); await sleep(1500);
    plain.chat("/report Artist again straight away"); await sleep(800);
    plain.chat("/report Plain myself"); await sleep(600);
    P.reportChat = result.players.Plain.messages.slice(beforeReport.plain);
    P.reportStaff = result.players.Artist.messages.slice(beforeReport.artist);
    P.modMain = await openWith(artist, "/mod");
    await sleep(700);
    P.modMain = artist.currentWindow ? snapshot(artist.currentWindow) : P.modMain;
    P.modReports = await click(artist, "Player Reports");
    P.modReportsHandled = await click(artist, "Artist", true, 1);
    close(artist); await sleep(500);
    // /phuwmc: the server menu for a player, the admin menu (every module, on/off and reload) for an admin.
    P.phuwmcPlain = await openWith(plain, "/phuwmc");
    close(plain); await sleep(500);
    P.admin = await openWith(artist, "/phuwmc");
    P.adminOff = await click(artist, "graves", false);
    P.gravesOffFile = /^\s*graves:\s*false/m.test(fs.readFileSync(SERVER + "/plugins/PHUWMC/config.yml", "utf8"));
    P.adminOn = await click(artist, "graves", false);
    P.gravesOnFile = /^\s*graves:\s*true/m.test(fs.readFileSync(SERVER + "/plugins/PHUWMC/config.yml", "utf8"));
    P.adminReload = await click(artist, "graves", false, 1);
    close(artist); await sleep(500);
    await rcon("rank set Artist guest"); await sleep(600);
    P.players = await openWith(plain, "/menu players");
    P.playerProfile = await click(plain, "Artist");
    close(plain); await sleep(500);
    plain.chat("/home set base"); await sleep(1500);
    P.homes = await openWith(plain, "/menu homes");
    close(plain); await sleep(500);
    const before = result.players.Plain.messages.length;
    plain.chat("/menu nosuchmenu"); await sleep(1200);
    P.unknown = result.players.Plain.messages.slice(before);
    // A click on Spawn closes the menu and runs /spawn.
    P.travel2 = await openWith(plain, "/menu travel");
    const b2 = result.players.Plain.messages.length;
    P.spawnClick = await click(plain, "Spawn", false);
    await sleep(1500);
    P.afterSpawn = result.players.Plain.messages.slice(b2);
    P.hud = { bars: result.players.Plain.rawBars.filter((b) => b.includes("phuwmc:hud")).length };

    // ---- Artist: PHUWMC's window, icon items ----
    A.main = await openWith(artist, "/menu");
    A.travel = await click(artist, "Settings");
    close(artist); await sleep(500);
    await sleep(2500);
    const bars = result.players.Artist.rawBars;
    A.hudBars = bars.filter((b) => b.includes("phuwmc:hud")).length;
    result.console = await rcon("menu");
    // The leaderboards are read from the database once a minute: wait until the new balances are in.
    while (Date.now() - started < 75000) await sleep(1000);
    P.leaderboardsMain = await openWith(plain, "/menu");
    P.leaderboards = await click(plain, "Leaderboards");
    P.richest = await click(plain, "Richest");
  } catch (e) {
    result.errors.push("run: " + (e && e.stack || e));
  }
  finish(bots);
})();
