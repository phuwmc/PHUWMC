// A bot player for the CI server: joins for the first time, reads and accepts the rules,
// chats, triggers anti-spam, earns a community reward, checks the command list, leaves
// and rejoins. Everything the server sends it is written to bot-log.json for the checks.
// Run: node bot-test.js <output.json>
const mineflayer = require("mineflayer");
const fs = require("fs");

const OUT = process.argv[2] || "bot-log.json";
const result = { sessions: [], commands: [], errors: [] };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// Text of an item's name, whatever form the client library gives it in.
function itemName(item) {
  if (!item) return "";
  let n = item.customName || item.displayName || item.name || "";
  if (typeof n !== "string") n = JSON.stringify(n);
  try { const j = JSON.parse(n); n = flatten(j); } catch (e) { /* plain text */ }
  return n;
}
function flatten(j) {
  if (typeof j === "string") return j;
  if (Array.isArray(j)) return j.map(flatten).join("");
  if (j && typeof j === "object") {
    let t = (j.text !== undefined ? (typeof j.text === "object" ? j.text.value : j.text) : "") || "";
    let extra = j.extra; if (extra && extra.value) extra = extra.value.value || extra.value;
    if (Array.isArray(extra)) t += extra.map(flatten).join("");
    return t;
  }
  return String(j);
}
function snapshot(window) {
  const items = {};
  window.slots.forEach((it, i) => { if (it && i < window.inventoryStart) items[i] = itemName(it); });
  let title = window.title;
  if (typeof title !== "string") title = JSON.stringify(title);
  try { title = flatten(JSON.parse(title)); } catch (e) { /* plain */ }
  return { title, items };
}
function nextWindow(bot, ms = 5000) {
  return new Promise((resolve) => {
    const t = setTimeout(() => resolve(null), ms);
    bot.once("windowOpen", (w) => { clearTimeout(t); setTimeout(() => resolve(w), 600); });
  });
}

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
    bot.once("kicked", (reason) => { result.errors.push("kicked: " + JSON.stringify(reason)); reject(new Error("kicked")); });
    bot.once("error", (e) => { result.errors.push("error: " + e.message); reject(e); });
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
    await say(bot, "/pay Tester 1");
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
    await say(bot, "/level");
    bot.quit();
    await sleep(3000);

    // ---- Coming back ----
    ({ bot, session } = await join("Newbie"));
    session.label = "rejoin";
    await sleep(6000);
    await say(bot, "back again everyone");
    await say(bot, "/coins");
    await say(bot, "/moderation"); // a Guest: hidden command

    // ---- A Mod uses the moderation menus (Newbie stays online to be managed) ----
    const staff = await join("Staffer");
    staff.session.label = "staff";
    const menus = (result.menus = []);
    await sleep(4000);
    let w = nextWindow(staff.bot);
    staff.bot.chat("/moderation");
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
    await sleep(500);
    staff.bot.quit();
    bot.quit();
    await sleep(1000);
  } catch (e) {
    result.errors.push("run: " + (e && e.stack || e));
  }
  fs.writeFileSync(OUT, JSON.stringify(result, null, 2));
  process.exit(0);
})();
