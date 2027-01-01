// A bot player for the CI server: joins for the first time, reads and accepts the rules,
// chats, triggers anti-spam, earns a community reward, checks the command list, leaves
// and rejoins. Everything the server sends it is written to bot-log.json for the checks.
// Run: node bot-test.js <output.json>
const mineflayer = require("mineflayer");
const fs = require("fs");

const OUT = process.argv[2] || "bot-log.json";
const result = { sessions: [], commands: [], errors: [] };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// All the text in an item or title, whatever form the client library gives it in
// (plain strings, chat JSON, or NBT with {type, value} wrappers).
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
  if (typeof o === "object") {
    for (const [k, v] of Object.entries(o)) {
      if (["color", "font", "type", "insertion"].includes(k)) continue;
      deepText(v, out);
    }
  }
  return out;
}
function itemName(item) {
  if (!item) return "";
  return deepText([item.customName, item.components, item.nbt]).join("");
}
function snapshot(window) {
  const items = {};
  window.slots.forEach((it, i) => { if (it && i < window.inventoryStart) items[i] = itemName(it); });
  return { title: deepText(window.title).join(""), items };
}
// Clicks the first item in the open menu whose text starts with `text`, and waits for the next menu.
async function clickText(bot, text, log) {
  const win = bot.currentWindow;
  if (!win) { log.push({ missing: text, reason: "no menu open" }); return null; }
  const snap = snapshot(win);
  const slot = Object.keys(snap.items).find((k) => snap.items[k].startsWith(text));
  if (slot === undefined) { log.push({ missing: text, menu: snap }); return null; }
  const w = nextWindow(bot);
  try { await bot.clickWindow(Number(slot), 0, 0); } catch (e) { log.push({ error: text + ": " + e.message }); }
  const next = await w;
  if (next) log.push(snapshot(next));
  return next;
}
function nextWindow(bot, ms = 5000) {
  return new Promise((resolve) => {
    const t = setTimeout(() => resolve(null), ms);
    bot.once("windowOpen", (w) => { clearTimeout(t); setTimeout(() => resolve(w), 600); });
  });
}

let expectKick = null;
function join(name) {
  return new Promise((resolve, reject) => {
    const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: name, auth: "offline",
      version: process.env.BOT_VERSION || "1.21.4", hideErrors: false });
    const session = { name, messages: [], titles: [], actionbars: [] };
    result.sessions.push(session);
    // The bot stands still: its physics doesn't match a newer server through ViaVersion,
    // and the server kicks for "invalid movement" if it tries to simulate falling.
    bot.once("login", () => { bot.physicsEnabled = false; });
    // Movement packets translated by ViaVersion get the bot kicked ("invalid movement"), and the
    // bot never needs to move: drop them (teleport confirmations still go through).
    const write = bot._client.write.bind(bot._client);
    bot._client.write = (name, data) => {
      if (name === "position" || name === "position_look" || name === "look" || name === "flying") return;
      write(name, data);
    };
    // The chat packets as sent (with hover and click), for lines this test wants to look inside.
    bot._client.on("packet", (data, meta) => {
      if (meta.name !== "player_chat" && meta.name !== "system_chat" && meta.name !== "profileless_chat") return;
      try {
        const raw = JSON.stringify(data);
        if (raw.includes("back again everyone") || raw.includes("team chat check")) (session.rawChat = session.rawChat || []).push(raw);
      } catch (e) { }
    });
    bot.on("messagestr", (msg, position) => {
      if (position === "game_info") session.actionbars.push(msg);
      else session.messages.push(msg);
    });
    bot.on("actionBar", (msg) => session.actionbars.push(msg.toString()));
    // Action bars arrive as their own packet or as system chat marked as overlay, depending on the version.
    bot._client.on("packet", (data, meta) => {
      if (meta.name === "action_bar" || meta.name === "set_action_bar_text" || (meta.name === "system_chat" && (data.isActionBar || data.overlay))) {
        session.actionbars.push(typeof data.text === "string" ? data.text : JSON.stringify(data));
      }
    });
    // The scoreboard team that hides Minecraft's own name (PHUWMC's tag shows it instead).
    bot._client.on("teams", (p) => {
      if (p.team === "phuwmc_names") (session.nameTeam = session.nameTeam || []).push({ mode: p.mode, visibility: p.nameTagVisibility, players: p.players });
    });
    // Whether the server lets this player fly (abilities flag 0x04 "may fly").
    bot._client.on("abilities", (p) => { session.mayFly = !!(p.flags & 4); session.abilityUpdates = (session.abilityUpdates || 0) + 1; });
    // Sounds as sent (category 8 = ambient). Names can be mislabelled after translating versions.
    // The HUD: sidebar objective/score texts and boss bars, as sent.
    bot._client.on("packet", (data, meta) => {
      if (name !== "Newbie") return;
      const hud = (result.hud = result.hud || { sidebar: [], bossbars: [] });
      try {
        if (meta.name === "scoreboard_objective" || meta.name === "scoreboard_score") {
          if (meta.name === "scoreboard_objective" && data.action === 1) hud.removed = (hud.removed || 0) + 1;
          hud.sidebar.push(deepText(data).join(""));
        } else if (meta.name === "boss_bar") {
          hud.bossbars.push(deepText(data).join(""));
        }
      } catch (e) { }
    });
    for (const packet of ["sound_effect", "entity_sound_effect"]) {
      bot._client.on(packet, (p) => {
        if (name === "Newbie") (result.soundPackets = result.soundPackets || []).push({ packet, category: p.soundCategory, volume: p.volume, x: p.x || 0, z: p.z || 0 });
      });
    }
    bot.on("title", (text) => session.titles.push(typeof text === "string" ? text : JSON.stringify(text)));
    bot._client.on("declare_commands", (packet) => {
      try {
        const root = packet.nodes[packet.rootIndex];
        const names = root.children.map((i) => packet.nodes[i].extraNodeData && packet.nodes[i].extraNodeData.name).filter(Boolean);
        session.commands = names;
        if (name === "Newbie") result.commands = names;
      } catch (e) {
        result.errors.push("declare_commands: " + e.message);
      }
    });
    bot.once("spawn", () => resolve({ bot, session }));
    bot.once("kicked", (reason) => {
      if (expectKick === name) { result.expectedKick = JSON.stringify(reason); return; }
      result.errors.push("kicked: " + JSON.stringify(reason)); reject(new Error("kicked"));
    });
    bot.once("error", (e) => { result.errors.push("error: " + e.message); reject(e); });
  });
}

// A tiny RCON client, for what only the console can do (killing a player).
function rcon(command) {
  const net = require("net");
  return new Promise((resolve) => {
    const sock = net.connect(25576, "127.0.0.1");
    const packet = (id, type, body) => {
      const b = Buffer.from(body, "utf8");
      const buf = Buffer.alloc(14 + b.length);
      buf.writeInt32LE(10 + b.length, 0); buf.writeInt32LE(id, 4); buf.writeInt32LE(type, 8);
      b.copy(buf, 12); return buf;
    };
    let got = Buffer.alloc(0), authed = false;
    const done = (v) => { try { sock.destroy(); } catch (e) { } resolve(v); };
    setTimeout(() => done(null), 5000);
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

async function say(bot, text, wait = 2600) {
  bot.chat(text);
  await sleep(wait);
}

(async () => {
  try {
    // ---- First visit ----
    let { bot, session } = await join("Newbie");
    session.label = "first";
    await sleep(6000); // first-join broadcast, welcome, gift, rules reminder
    await say(bot, "/me hello");
    await say(bot, "/minecraft:tell Tester hi");
    await say(bot, "/pay Nobody_At_All 1");
    await say(bot, "/rules accept");
    await say(bot, "hello everyone, nice to meet you");
    await say(bot, "/rules");
    await say(bot, "/rules accept", 3500);
    await say(bot, "this is my second message");
    await say(bot, "this is my second message"); // duplicate
    bot.chat("quick one");
    await sleep(200);
    await say(bot, "quick two"); // cooldown
    for (const m of ["the weather is nice today", "anyone want to build a house", "I found some diamonds",
      "what is everyone up to", "see you all later on"]) {
      await say(bot, m);
    }
    await say(bot, "/coins");
    // /hud: switch the sidebar off, then on again.
    const removedBefore = (result.hud && result.hud.removed) || 0;
    await say(bot, "/phuwmc hud sidebar off", 2500);
    result.hud = result.hud || { sidebar: [], bossbars: [] };
    result.hud.sidebarRemoved = (result.hud.removed || 0) > removedBefore;
    await say(bot, "/phuwmc hud sidebar on", 2500);
    result.hud.messages = session.messages.filter((m) => /sidebar/.test(m));
    bot.quit();
    await sleep(3000);

    // ---- Coming back ----
    ({ bot, session } = await join("Newbie"));
    session.label = "rejoin";
    await sleep(6000);
    await say(bot, "back again everyone");
    await say(bot, "/coins");
    await say(bot, "/mod"); // a Guest: hidden command

    // ---- A Mod uses the moderation menus (Newbie stays online to be managed) ----
    const staff = await join("Staffer");
    staff.session.label = "staff";
    const menus = (result.menus = []);
    await sleep(4000);
    // Its own rank tag ("MOD", a text display) should be sent to it, for third-person view. Newbie is a Guest, so has no tag.
    const ownTag = () => Object.values(staff.bot.entities).find((e) => e.name === "text_display"
      && deepText(e.metadata).join("").includes("MOD"));
    result.ownTag = !!ownTag();
    // It rides on the player (no lag), and is back on after a teleport.
    const riding = () => { const t = ownTag(); return !!(t && t.vehicle && t.vehicle.id === staff.bot.entity.id); };
    result.tagRides = riding();
    staff.bot.chat("/spawn");
    await sleep(3000);
    result.tagRidesAfterTeleport = riding();
    let w = nextWindow(staff.bot);
    staff.bot.chat("/mod");
    let win = await w;
    if (win) {
      menus.push(snapshot(win));
      const before = staff.bot.inventory.items().length;
      // Try to take an item out with a shift-click.
      try { await staff.bot.clickWindow(0, 0, 1); } catch (e) { /* refused is fine */ }
      await sleep(800);
      result.itemsTaken = staff.bot.inventory.items().length - before;
      w = nextWindow(staff.bot);
      try { await staff.bot.clickWindow(12, 0, 0); } catch (e) { result.errors.push("click online: " + e.message); }
      win = await w;
      if (win) {
        const snap = snapshot(win);
        menus.push(snap);
        const slot = Object.keys(snap.items).find((k) => snap.items[k].includes("Newbie"));
        if (slot !== undefined) {
          w = nextWindow(staff.bot);
          try { await staff.bot.clickWindow(Number(slot), 0, 0); } catch (e) { result.errors.push("click head: " + e.message); }
          win = await w;
          if (win) menus.push(snapshot(win));
        }
      }
    }
    // ---- The moderation dashboard: mute Newbie with the duration picker, unmute, warn ----
    const flow = (result.modFlow = []);
    if (staff.bot.currentWindow) {
      await clickText(staff.bot, "Mute", flow);                 // duration picker, starts at 1 hour
      await clickText(staff.bot, "Longer", flow);               // ▶ to 6 hours
      await clickText(staff.bot, "Next: reason", flow);         // reason picker
      await clickText(staff.bot, "Spamming", flow);             // review screen
      await clickText(staff.bot, "Confirm", flow);              // muted; back to the player page
      await sleep(1000);
      await clickText(staff.bot, "Unmute", flow);               // lift review
      await clickText(staff.bot, "Confirm", flow);              // unmuted; back to the player page
      await sleep(1000);
      await clickText(staff.bot, "Warn", flow);                 // straight to the reason picker
      await clickText(staff.bot, "Breaking the rules", flow);   // review
      await clickText(staff.bot, "Confirm", flow);              // warned
      await sleep(1000);
    }
    await sleep(500);
    try { if (staff.bot.currentWindow) staff.bot.closeWindow(staff.bot.currentWindow); } catch (e) { }
    await sleep(800);

    // ---- Teams: Staffer creates one, invites Newbie, Newbie teleports to Staffer for a coin ----
    await say(staff.bot, "/party create Phuwers");
    await say(staff.bot, "/party invite Newbie");
    await say(bot, "/party accept");
    await say(bot, "/party info", 3000);
    // Build Team tag (an extra tag on top of the rank), for a Guest and for a Mod.
    result.tagGive = [await rcon("rank tag add Newbie bt"), await rcon("rank tag add Staffer bt")];
    await sleep(1000);
    await say(staff.bot, "build team hello");
    await say(bot, "team chat check");
    await say(bot, "/party tp Staffer", 5500); // 3-second countdown; the bot stands still
    await say(bot, "/coins");
    // A party goes into Nano Games together: the leader joins, and the member is put in too and told why.
    await say(staff.bot, "/game", 2500);
    await say(staff.bot, "/leave", 1200);
    await say(bot, "/leave", 1200);
    await say(staff.bot, "/topparties 1", 3000); // with a page number it is still the text list; alone it opens the menu
    await say(bot, "/party leave");
    await say(staff.bot, "/party disband");
    await say(staff.bot, "/party disband confirm");
    await say(staff.bot, "/party info");

    // ---- /fly in Survival: on, after a teleport, after dying, after a game mode change, after rejoining ----
    const fly = (result.fly = {});
    fly.before = !!staff.session.mayFly;
    await say(staff.bot, "/fly");
    fly.on = !!staff.session.mayFly;
    await say(staff.bot, "/spawn", 3000);
    fly.afterTeleport = !!staff.session.mayFly;
    fly.kill = await rcon("kill Staffer");
    await sleep(4000); // the bot respawns by itself
    fly.afterDeath = !!staff.session.mayFly;
    await say(staff.bot, "/gmsp"); // (a Mod can't use /gmc in the lobby any more)
    await say(staff.bot, "/gms", 3000);
    fly.afterGamemode = !!staff.session.mayFly;
    // /nametag was removed: it's an unknown command now, and the tag (rank, then the name) stays.
    const tagOf = (b) => Object.values(b.entities).find((e) => e.name === "text_display" && deepText(e.metadata).join("").includes("MOD"));
    const own = (result.ownToggle = {});
    await say(staff.bot, "/nametag off", 2000);
    own.afterOff = !!tagOf(staff.bot);
    own.text = tagOf(staff.bot) ? deepText(tagOf(staff.bot).metadata).join("|") : "";
    staff.bot.quit();
    await sleep(3000);
    const staff2 = await join("Staffer");
    staff2.session.label = "staff-rejoin";
    await sleep(5000);
    fly.afterRejoin = !!staff2.session.mayFly;
    own.afterRejoin = !!tagOf(staff2.bot);
    own.messages = staff.session.messages.concat(staff2.session.messages).filter((m) => /Unknown or incomplete command/i.test(m));
    await say(staff2.bot, "/fly");
    fly.off = !!staff2.session.mayFly;
    fly.messages = staff.session.messages.concat(staff2.session.messages).filter((m) => /Flight|fly/i.test(m));

    // ---- More menu actions: freeze + unfreeze, kick (Newbie online), then ban + unban (offline) ----
    const flow2 = (result.modFlow2 = []);
    let w2 = nextWindow(staff2.bot);
    staff2.bot.chat("/mod Newbie");
    if (await w2) {
      await clickText(staff2.bot, "Freeze", flow2);
      await clickText(staff2.bot, "Next: reason", flow2);
      await clickText(staff2.bot, "Griefing", flow2);
      await clickText(staff2.bot, "Confirm", flow2);
      await sleep(1000);
      await clickText(staff2.bot, "Unfreeze", flow2);
      await clickText(staff2.bot, "Confirm", flow2);
      await sleep(1000);
      expectKick = "Newbie";
      await clickText(staff2.bot, "Kick", flow2);
      await clickText(staff2.bot, "Advertising", flow2);
      await clickText(staff2.bot, "Confirm", flow2);
      await sleep(2000);
      await clickText(staff2.bot, "Ban", flow2);
      await clickText(staff2.bot, "Next: reason", flow2);
      await clickText(staff2.bot, "Cheating", flow2);
      await clickText(staff2.bot, "Confirm", flow2);
      await sleep(1000);
      await clickText(staff2.bot, "Unban", flow2);
      await clickText(staff2.bot, "Confirm", flow2);
      await sleep(1000);
    } else {
      flow2.push({ missing: "/mod Newbie", reason: "no menu" });
    }
    // ---- Interactive leaderboard (/board): this player's own copy, and a click toggles a button ----
    const board = (result.board = {});
    try {
      board.op = await rcon("op Staffer");
      await sleep(800);
      staff2.bot.chat("/board create bottest");
      await sleep(4000);
      const texts = (b) => Object.values(b.entities).filter((e) => e.name === "text_display").map((e) => deepText(e.metadata).join(""));
      board.before = texts(staff2.bot).filter((t) => t.includes("Toggle") || t.includes("Leaderboard"));
      board.othersSee = texts(bot).filter((t) => t.includes("Toggle") || t.includes("Leaderboard")).length;
      const areas = Object.values(staff2.bot.entities).filter((e) => e.name === "interaction");
      board.areas = areas.length;
      for (const a of areas) {
        staff2.bot.attack(a);
        await sleep(1500);
      }
      board.after = texts(staff2.bot).filter((t) => t.includes("Toggle") || t.includes("Leaderboard"));
      board.othersAfter = texts(bot).filter((t) => t.includes("Toggle"));
      board.up = await rcon("board up bottest 1");
      board.nudge = await rcon("board nudge bottest east 2");
      board.rotate = await rcon("board rotate bottest 90");
      await sleep(2000);
      board.afterMove = texts(staff2.bot).filter((t) => t.includes("Leaderboard")).length;
      board.list = await rcon("board list");
      // /particlearea: a 3x3x3 box around Staffer from pos1/pos2, then the particles reach the player.
      const pa = (result.parea = { particles: 0 });
      try {
        const here = staff2.bot.entity.position.floored();
        staff2.bot._client.on("world_particles", () => pa.particles++);
        staff2.bot.chat("/particlearea pos1");
        await sleep(600);
        pa.list0 = await rcon("particlearea list");
        await rcon(`tp Staffer ${here.x + 2} ${here.y} ${here.z + 2}`);
        await sleep(800);
        staff2.bot.chat("/particlearea pos2");
        await sleep(600);
        staff2.bot.chat("/particlearea create bottestarea");
        await sleep(600);
        staff2.bot.chat("/particlearea set bottestarea end_rod 0.5");
        pa.particles = 0;
        await sleep(3000);
        pa.list = await rcon("particlearea list");
        pa.deleted = await rcon("particlearea delete bottestarea");
        await sleep(500);
        pa.listAfter = await rcon("particlearea list");
      } catch (e) {
        pa.error = String(e && e.stack || e);
      }
      board.removed = await rcon("board remove bottest");
      await rcon("deop Staffer");
      // ranks.yml op-rank: /deop took Staffer's rank away as well; the later tests need the Mod back.
      board.rank = await rcon("rank set Staffer mod");
      await sleep(2500);
      board.gone = texts(staff2.bot).filter((t) => t.includes("Leaderboard")).length;
    } catch (e) {
      board.error = String(e && e.stack || e);
    }
    staff2.bot.quit();
    bot.quit();
    await sleep(1000);
  } catch (e) {
    result.errors.push("run: " + (e && e.stack || e));
  }
  fs.writeFileSync(OUT, JSON.stringify(result, null, 2));
  process.exit(0);
})();
