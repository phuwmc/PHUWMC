// The arena guide (/minigames setup). An operator sets up a Sumo arena from nothing: two corners, two spawn
// points (one with the setup stick, one with the command), an undo, and the finish that saves the blocks and
// opens the arena. Movement packets are not sent; the console moves the bot.
const mineflayer = require("mineflayer");
const fs = require("fs");
const net = require("net");

const OUT = process.argv[2];
const result = { errors: [], messages: [] };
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


async function heard(re, ms) {
  const from = result.mark || 0;
  const until = Date.now() + ms;
  while (Date.now() < until) {
    if (result.messages.slice(from).some((m) => re.test(m))) return true;
    await sleep(200);
  }
  return false;
}
const mark = () => { result.mark = result.messages.length; };

function finish(bot) {
  try { fs.writeFileSync(OUT, JSON.stringify(result, null, 2)); } catch (e) { /* the shell reports a missing file */ }
  try { bot.quit(); } catch (e) { /* already gone */ }
  setTimeout(() => process.exit(0), 300);
}
const bot = mineflayer.createBot({
  host: "127.0.0.1", port: 25565, username: "Sue", auth: "offline",
  version: process.env.BOT_VERSION || "1.21.4", hideErrors: false
});
bot.on("messagestr", (msg) => result.messages.push(msg));
bot.on("error", (e) => result.errors.push(e.message));
bot.on("kicked", (r) => result.errors.push("kicked " + (typeof r === "string" ? r : JSON.stringify(r))));
bot.once("login", () => {
  bot.physicsEnabled = false;
  const write = bot._client.write.bind(bot._client);
  bot._client.write = (name, data) => {
    // The answer to a teleport (position_look) is let through, as a real client sends it: without it the
    // server keeps waiting for it and ignores clicks on blocks.
    if (name === "position" || name === "look" || name === "flying") return;
    write(name, data);
  };
});
const hasStick = () => bot.inventory.slots.some((it) => it && it.name === "blaze_rod");

bot.once("spawn", async () => {
  try {
    await sleep(2500);
    // Not for players: a Guest is refused.
    mark();
    bot.chat("/minigames setup sumo guide1");
    result.guestRefused = await heard(/don't have permission/, 4000);
    await rcon("op Sue");
    await rcon("gamemode creative Sue");
    await rcon("tp Sue 300 -60 300");
    await sleep(1500);

    mark();
    bot.chat("/minigames setup sumo guide1");
    result.started = await heard(/Setting up guide1 for Sumo/, 5000);
    result.step1 = await heard(/Step 1 of 4: left-click the block at one bottom corner/, 3000);
    await sleep(600);
    result.stickGiven = hasStick();
    result.heldStick = !!bot.heldItem && bot.heldItem.name === "blaze_rod";
    // "next" is refused until the box is there.
    mark();
    bot.chat("/minigames setup next");
    result.nextNeedsCorners = await heard(/needs both corners first/, 4000);
    mark();
    bot.chat("/minigames setup here");
    result.corner1 = await heard(/Corner 1 set/, 4000);
    result.step2 = await heard(/Step 2 of 4/, 3000);
    await rcon("tp Sue 310 -54 310");
    await sleep(1200);
    mark();
    bot.chat("/minigames setup here");
    result.box = await heard(/Box set: 11 x 7 x 11 blocks/, 4000);
    result.step3 = await heard(/Step 3 of 4: stand where player 1 starts/, 3000);
    // Sumo needs two spawn points: going on with none is refused.
    mark();
    bot.chat("/minigames setup next");
    result.nextNeedsPoints = await heard(/needs 2 spawn point/, 4000);
    // Point 1 with the stick itself (a right click), point 2 with the command.
    await rcon("tp Sue 303 -59 303");
    await sleep(1200);
    mark();
    bot.activateItem();
    result.stickSetsPoint = await heard(/spawn 1 set/, 5000);
    try { bot.deactivateItem(); } catch (e) { /* nothing held */ }
    await rcon("tp Sue 307 -59 307");
    await sleep(1200);
    mark();
    bot.chat("/minigames setup here");
    result.point2 = await heard(/spawn 2 set/, 4000);
    result.offersNext = await heard(/Step 3 of 4: stand where player 3 starts.*\[Next step\]/, 3000);
    // Undo, and set it again.
    mark();
    bot.chat("/minigames setup back");
    result.undone = await heard(/Undone: spawn 2/, 4000);
    result.afterUndo = (await rcon("minigames info guide1")).slice(0, 600);
    mark();
    bot.chat("/minigames setup here");
    result.point2Again = await heard(/spawn 2 set/, 4000);
    // The finish: blocks saved, arena open, the stick gone.
    mark();
    bot.chat("/minigames setup next");
    result.saved = await heard(/Saved the blocks of guide1/, 8000);
    result.ready = await heard(/guide1 is ready to play.*\[Test it\]/, 5000);
    await sleep(800);
    result.stickGone = !hasStick();
    result.info = (await rcon("minigames info guide1")).slice(0, 900);
    // ---- An unfinished arena is carried on with where it was left, and any step can be gone to ----
    bot.chat("/minigames setup sabotage guide3"); await sleep(800);
    bot.chat("/minigames setup here"); await sleep(600);
    await rcon("tp Sue 290 -58 290"); await sleep(1000);
    await rcon("clear Sue minecraft:blaze_rod"); await sleep(500);
    const lost = !hasStick();
    bot.chat("/minigames setup stick"); await sleep(800);
    result.stickAgain = lost && hasStick();
    for (const c of ["here", "here", "next", "here", "cancel"]) { bot.chat("/minigames setup " + c); await sleep(700); }
    mark();
    bot.chat("/minigames setup guide3");
    result.resumed = await heard(/Step 4 of 19: Restore Power: right-click generator 2/, 5000);
    bot.chat("/minigames setup cancel"); await sleep(600);
    mark();
    bot.chat("/minigames setup guide3 vent");
    result.jumped = await heard(/Step 17 of 19: Vents/, 5000);
    bot.chat("/minigames setup cancel"); await sleep(600);
    await rcon("minigames deletearena guide3 confirm");
    await rcon("tp Sue 307 -59 307"); await sleep(1000);
    // ---- A point on a clicked block, a ring, and its undo ----
    let seq = 500;
    const rightClick = (x, y, z) => bot._client.write("block_place", { hand: 0, location: { x, y, z }, direction: 1,
      cursorX: 0.5, cursorY: 1.0, cursorZ: 0.5, insideBlock: false, worldBorderHit: false, sequence: ++seq });
    const leftClick = (x, y, z) => bot._client.write("block_dig", { status: 0, location: { x, y, z }, face: 1, sequence: ++seq });
    mark();
    bot.chat("/minigames setup sumo ring1");
    await heard(/Step 1 of 4/, 4000);
    await rcon("tp Sue 300 -60 320");
    await sleep(1200);
    bot.chat("/minigames setup here");
    await heard(/Corner 1 set/, 4000);
    await rcon("tp Sue 312 -52 332");
    await sleep(1200);
    mark();
    bot.chat("/minigames setup here");
    result.ringBox = await heard(/Box set: 13 x 9 x 13 blocks/, 4000);
    await rcon("tp Sue 306 -60 326");
    await sleep(1500);
    mark();
    rightClick(307, -61, 327);
    result.clickPoint = await heard(/spawn 1 set on that block, facing the way you look/, 5000);
    result.clickInfo = (await rcon("minigames info ring1")).slice(0, 500);
    mark();
    bot.chat("/minigames setup ring 4 4");
    result.ring = await heard(/4 spawn points placed in a ring of radius 4, facing you/, 5000);
    result.ringInfo = (await rcon("minigames info ring1")).slice(0, 500);
    mark();
    bot.chat("/minigames setup ring 4 0.5");
    result.ringTooTight = await heard(/The radius is 1 to 96 blocks/, 4000);
    mark();
    bot.chat("/minigames setup back");
    result.ringUndone = await heard(/Undone: the ring of spawn points/, 4000);
    result.ringUndoInfo = (await rcon("minigames info ring1")).slice(0, 500);
    bot.chat("/minigames setup ring 4 4");
    await heard(/4 spawn points placed/, 4000);
    // A block inside the box, so the saved copy has something that can be broken and put back.
    await rcon("setblock 307 -60 324 minecraft:stone");
    mark();
    bot.chat("/minigames setup next");
    result.ringReady = await heard(/ring1 is ready to play/, 9000);

    // ---- Changed and not saved: out of the games, with a way back; edit mode; undoing a save ----
    await sleep(800);
    mark();
    leftClick(307, -60, 324);
    result.changedTold = await heard(/You changed ring1/, 5000);
    result.arenasUnsaved = await rcon("minigames arenas");
    result.blockGone = await rcon("execute if block 307 -60 324 minecraft:air");
    mark();
    bot.chat("/minigames reset ring1");
    result.putBack = await heard(/ring1 is back to its saved blocks/, 9000);
    await sleep(800);
    result.blockBack = await rcon("execute unless block 307 -60 324 minecraft:air");
    result.arenasSavedAgain = await rcon("minigames arenas");
    mark();
    bot.chat("/minigames edit ring1");
    result.editing = await heard(/Editing ring1/, 5000);
    result.arenasEditing = await rcon("minigames arenas");
    await rcon("setblock 306 -60 326 minecraft:gold_block");
    mark();
    bot.chat("/minigames done");
    result.done = await heard(/ring1 is saved and back in the games/, 9000);
    await rcon("setblock 306 -60 326 minecraft:air");
    mark();
    bot.chat("/minigames undo ring1");
    result.undo = await heard(/ring1 is back to that save/, 9000);
    await sleep(800);
    // The save before "done" had no gold block there; the one made by "done" did.
    result.undoBlock = await rcon("execute if block 306 -60 326 minecraft:air");
    await rcon("minigames disable ring1");
    await rcon("minigames deletearena ring1 confirm");
    await rcon("setblock 307 -60 324 minecraft:air");

    // Cancel in the middle of another one keeps what was set.
    mark();
    bot.chat("/minigames setup sumo guide2");
    await heard(/Step 1 of 4/, 4000);
    bot.chat("/minigames setup here");
    await heard(/Corner 1 set/, 4000);
    mark();
    bot.chat("/minigames setup cancel");
    result.cancelled = await heard(/Stopped\. What you set for guide2 is kept/, 4000);
    await sleep(600);
    result.stickGoneAfterCancel = !hasStick();
    result.info2 = (await rcon("minigames info guide2")).slice(0, 400);
    // As it was for the bots that follow.
    await rcon("minigames disable guide1");
    await rcon("minigames deletearena guide1 confirm");
    await rcon("minigames deletearena guide2 confirm");
    // ---- The placement wand: a leaderboard and a launch pad placed by clicking blocks, and the board moved ----
    await rcon("tp Sue 303 -60 303");
    await sleep(1500);
    mark();
    bot.chat("/wand");
    result.wandGiven = await heard(/You have the placement wand/, 4000);
    await sleep(600);
    const wandSlot = bot.inventory.slots.findIndex((it) => it && it.name === "breeze_rod");
    result.wandSlot = wandSlot;
    if (wandSlot >= 36) bot.setQuickBarSlot(wandSlot - 36);
    await sleep(500);
    let opened = 0;
    bot.on("windowOpen", () => { opened++; });
    try {
      rightClick(304, -61, 304);
      await sleep(1500);
      result.wandMenu = opened > 0 && !!bot.currentWindow;
      if (bot.currentWindow) await Promise.race([bot.clickWindow(3, 0, 0), sleep(4000)]);
      result.boardPlaced = await heard(/Holding the board board1/, 5000);
      result.boards1 = await rcon("board list");
      await sleep(600);
      mark();
      leftClick(302, -61, 303);
      await sleep(1500);
      result.boards2 = await rcon("board list");
      const before = opened;
      rightClick(303, -61, 301);
      await sleep(1500);
      if (opened > before && bot.currentWindow) await Promise.race([bot.clickWindow(5, 0, 0), sleep(4000)]);
      result.padPlaced = await heard(/Launch pad placed/, 5000);
      result.padBlock = await rcon("execute if block 303 -60 301 minecraft:light_weighted_pressure_plate");
    } catch (e) { result.errors.push("wand: " + (e && e.message || e)); }
    mark();
    bot.chat("/wand");
    result.wandAway = await heard(/placement wand is put away/, 4000);
    await sleep(500);
    result.wandGone = !bot.inventory.slots.some((it) => it && it.name === "breeze_rod");
    await rcon("board remove board1");
    await rcon("setblock 303 -60 301 minecraft:air");
    await rcon("deop Sue");
  } catch (e) {
    result.errors.push(String(e && e.stack || e));
  }
  finish(bot);
});
setTimeout(() => { result.errors.push("timed out"); finish(bot); }, 245000);
