// The lobby parkour: an admin clicks the plates with the stick, then a new player runs them, falls, misses a plate, finishes,
// is faster the second time, and stands on the leaderboard.
// Usage: node parkour-bot.js <result file>
const mineflayer = require("mineflayer");
const { Vec3 } = require("vec3");
const fs = require("fs");
const { execFileSync } = require("child_process");
const OUT = process.argv[2], RUNNER = process.argv[3] || "Hopper"; // another name when the first was kicked, as rewards are once a player
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const plain = (t) => (t || "").replace(/§./g, "");
const rcon = (cmd) => { try { return plain(execFileSync("python3", [__dirname + "/rcon.py", "bottest", cmd], { env: { ...process.env, RCON_PORT: "25576" }, timeout: 30000 }).toString()); } catch (e) { return "rcon error: " + e.message; } };
const result = { errors: [], chat: {}, seen: {}, checks: {} };
async function waitFor(fn, ms) { const until = Date.now() + ms; while (Date.now() < until) { if (await fn()) return true; await sleep(150); } return false; }
const join = (name) => new Promise((resolve) => {
  const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: name, auth: "offline", version: process.env.BOT_VERSION || "1.21.4" });
  result.chat[name] = [];
  bot.bars = [];
  bot.on("messagestr", (m, where) => (where === "game_info" ? bot.bars : result.chat[name]).push(plain(m)));
  bot._client.on("action_bar", (p) => bot.bars.push(plain((JSON.stringify(p).match(/"(?:text|value|)":"[^"]*"/g) || []).map((t) => t.replace(/^"[^"]*":"|"$/g, "")).join(""))));
  bot.on("error", (e) => result.errors.push(name + ": " + e.message));
  bot.on("kicked", (r) => result.errors.push(name + " kicked: " + (typeof r === "string" ? r : JSON.stringify(r)) + " after " + JSON.stringify(bot.sent)));
  bot.physicsEnabled = false;
  bot.once("login", () => { bot.physicsEnabled = false; });
  // (Set up straight away, not on login: by then mineflayer listens too, and answers a teleport before this has heard of it.)
  // mineflayer's own movement packets lack a field this server wants; the bot sends its own. Only the answer to a teleport is
  // let through: without it the server waits for it, and ignores clicks and steps.
  let placedAt = 0;
  bot._client.on("position", () => { placedAt = Date.now(); });
  const write = bot._client.write.bind(bot._client);
  bot._client.write = (n, data) => { if (/^(position|look|flying)$/.test(n) || n === "position_look" && Date.now() - placedAt > 250) return;
    // mineflayer now and then answers a teleport with "not a number", which a server kicks for.
    if (n === "position_look" && [data.x, data.y, data.z, data.yaw, data.pitch].some((v) => !Number.isFinite(v))) return;
    // What was sent last is in the report when the server kicks for it.
    (bot.sent ||= []).push(n + " " + JSON.stringify(data, (k, v) => (typeof v === "bigint" ? String(v) : typeof v === "number" && !Number.isFinite(v) ? String(v) : v)).slice(0, 160)); bot.sent = bot.sent.slice(-8);
    write(n, data); };
  bot.rawWrite = write;
  bot.once("spawn", () => resolve(bot));
  setTimeout(() => resolve(bot), 25000);
});
const Y = -40, Z = 700, PLATES = [702, 709, 716, 723]; // start, two checkpoints, finish
const spot = (x) => new Vec3(x + 0.5, Y, Z + 0.5);
/** Goes there in small steps, as a client does. Stops when it is put somewhere else on the way. */
async function walk(bot, to, ground = true) {
  let last = null;
  for (let i = 0; i < 200; i++) {
    const p = bot.entity.position, d = to.minus(p), far = d.norm();
    if (!Number.isFinite(far) || last && p.distanceTo(last) > 1.5) return;
    const n = far <= 0.4 ? to : p.plus(d.scaled(0.4 / far));
    (bot.sent ||= []).push([n.x, n.y, n.z].map((v) => +v.toFixed(2)).join(" ")); bot.sent = bot.sent.slice(-8);
    bot.rawWrite("position_look", { x: n.x, y: n.y, z: n.z, yaw: 0, pitch: 0, onGround: ground, flags: { onGround: ground, hasHorizontalCollision: false } });
    // One step a tick: two without the end of a tick between them, and the server kicks for an invalid movement now and then.
    bot.rawWrite("tick_end", {});
    bot.entity.position = n.clone();
    last = n.clone();
    await sleep(50);
    if (far <= 0.4) return;
  }
}
const heard = (bot, re, from = 0) => result.chat[bot.username].slice(from).find((m) => re.test(m)) || "";
(async () => {
  const c = result.checks, s = result.seen;
  let boss, run;
  try {
    rcon(`forceload add 690 ${Z - 8} 735 ${Z + 8}`); await sleep(1500);
    rcon(`fill 698 ${Y - 1} ${Z - 2} 727 ${Y - 1} ${Z + 2} minecraft:stone`);
    PLATES.forEach((x) => rcon(`setblock ${x} ${Y} ${Z} minecraft:stone_pressure_plate`));
    boss = await join("Courser"); await sleep(2500);
    rcon("op Courser"); rcon(`tp Courser 712.5 ${Y} ${Z + 1.5}`); await sleep(2000);
    boss.chat("/parkour setup"); await sleep(1200);
    c.stick = (boss.heldItem || {}).name === "blaze_rod" && !!heard(boss, /PARKOUR SETUP/);
    const click = async (x) => {
      rcon(`tp Courser ${x + 0.5} ${Y} ${Z + 1.5}`); await sleep(500);
      const p = boss.entity.position;
      boss.rawWrite("position_look", { x: p.x, y: p.y, z: p.z, yaw: 180, pitch: 60, onGround: true, flags: { onGround: true, hasHorizontalCollision: false } });
      await sleep(200);
      const block = boss.blockAt(new Vec3(x, Y, Z)); if (!block) { result.errors.push("no block at " + x); return; }
      await boss.activateBlock(block); await sleep(700);
    };
    await click(PLATES[0]);
    await click(PLATES[0]); // twice: refused
    for (const x of PLATES.slice(1)) await click(x);
    c.setup = !!heard(boss, /That is the start/) && !!heard(boss, /That plate is in already/) && /checkpoints: 2/.test(heard(boss, /Plate 4\./));
    boss.chat("/parkour setup done"); await sleep(1500);
    c.done = /Checkpoints: 2/.test(heard(boss, /The parkour is open/)) && !boss.inventory.items().some((i) => i.name === "blaze_rod");
    s.labels = Number((rcon("execute if entity @e[type=minecraft:text_display,tag=phuwmc-parkour]").match(/count: (\d+)/i) || [])[1] || 0);
    c.labels = s.labels === 4;
    boss.chat("/board create pk parkour"); await sleep(1000);

    run = await join(RUNNER); await sleep(3000);
    rcon(`gamemode survival ${RUNNER}`); rcon(`tp ${RUNNER} 699.5 ${Y} ${Z + 0.5}`); await sleep(1500);
    // A checkpoint without a start does nothing but say so.
    rcon(`tp ${RUNNER} 707.5 ${Y} ${Z + 0.5}`); await sleep(800);
    await walk(run, spot(PLATES[1])); await sleep(600);
    c.startFirst = !!heard(run, /begins at its start/);
    const item = (i) => (run.inventory.slots[36 + i] || {}).name || "";
    const lap = async (slow) => {
      const from = result.chat[RUNNER].length;
      run.chat("/parkour start"); await sleep(1200);
      await walk(run, spot(PLATES[0]).offset(0.1, 0, 0)); // the plate reports it
      await waitFor(() => heard(run, /The clock starts/, from), 4000);
      await sleep(1500); // getting ready costs nothing
      s.items = [item(2), item(3), item(8)].join();
      await walk(run, spot(PLATES[1]));
      if (slow) {
        // Over the edge: back at the checkpoint, and the clock goes on.
        await sleep(300);
        await walk(run, new Vec3(PLATES[1] + 0.5, Y, Z + 4.5));
        await walk(run, new Vec3(PLATES[1] + 0.5, Y - 6, Z + 4.5), false); await sleep(900);
        const p = run.entity.position; s.fell = [p.x, p.y, p.z].map((v) => +v.toFixed(1));
        c.fell = Math.abs(p.x - PLATES[1] - 0.5) < 0.6 && Math.abs(p.y - Y) < 0.6 && Math.abs(p.z - Z - 0.5) < 0.6;
        // Round the second checkpoint: the finish doesn't count yet.
        await walk(run, new Vec3(PLATES[1] + 0.5, Y, Z + 2.5));
        await walk(run, new Vec3(PLATES[3] + 0.5, Y, Z + 2.5));
        await walk(run, spot(PLATES[3])); await sleep(500);
        c.missed = /go to Checkpoint 2/.test(heard(run, /You missed a plate/, from));
        await walk(run, new Vec3(PLATES[3] + 0.5, Y, Z + 2.5));
        await walk(run, new Vec3(PLATES[2] + 0.5, Y, Z + 2.5));
      }
      await walk(run, spot(PLATES[2]));
      await walk(run, spot(PLATES[3]));
      await waitFor(() => heard(run, /FINISH|NEW BEST/, from), 6000); await sleep(500);
      return result.chat[RUNNER].slice(from);
    };
    const secs = (line) => { const m = /(\d+):(\d+\.\d+)/.exec(line || ""); return m ? +m[1] * 60 + +m[2] : -1; };
    const one = await lap(true);
    s.one = one.filter((m) => /CHECKPOINT|FINISH|BEST|first finish/.test(m));
    c.items = s.items === "stone_pressure_plate,clock,red_bed";
    c.checkpoints = one.filter((m) => /CHECKPOINT 1\/2 0:0/.test(m)).length === 1 && one.some((m) => /CHECKPOINT 2\/2/.test(m));
    c.finish = one.some((m) => /FINISH .*You are number 1/.test(m)) && one.some((m) => /Your first finish: .*50.*100 XP/.test(m));
    c.bar = run.bars.some((m) => /0:\d\d\.\d\d/.test(m) && /Checkpoint/.test(m) && /1\/2/.test(m)); s.bars = [run.bars.length, run.bars[Math.floor(run.bars.length / 2)]];
    c.itemsGone = ![item(2), item(3)].some((n) => /plate|clock/.test(n)) && item(8) === "red_bed"; // the bed stays to leave with
    c.record = !!heard(boss, /PARKOUR RECORD Hopper/);
    const two = await lap(false);
    s.two = two.filter((m) => /CHECKPOINT|FINISH|BEST|first finish/.test(m));
    s.times = [secs(s.one.find((m) => /FINISH/.test(m))), secs(s.two.find((m) => /NEW BEST/.test(m)))];
    // 21 blocks at 0.4 a step of 50 ms: about 3 s, without the 1.5 s of getting ready.
    c.faster = s.times[1] > 2 && s.times[1] < s.times[0] && s.two.some((m) => /NEW BEST .*\(-/.test(m)) && s.two.some((m) => /CHECKPOINT 2\/2 .*-/.test(m)) && !s.two.some((m) => /first finish/.test(m));
    // Flying off with /spawn or a teleport ends it.
    const from = result.chat[RUNNER].length;
    run.chat("/parkour start"); await sleep(1000);
    await walk(run, spot(PLATES[0]).offset(0.1, 0, 0)); await sleep(500);
    await walk(run, spot(PLATES[0]).offset(3, 0, 0));
    rcon(`tp ${RUNNER} ${PLATES[3]}.5 ${Y} ${Z + 2}.5`); await sleep(700);
    await walk(run, spot(PLATES[3])); await sleep(700);
    c.noCheating = !!heard(run, /Your parkour run ended/, from) && !heard(run, /FINISH|NEW BEST/, from);
    c.bedGone = item(8) !== "red_bed"; // a teleport away took it
    // The bed: back to spawn, and it goes.
    run.chat("/parkour start"); await sleep(1200);
    await walk(run, spot(PLATES[0]).offset(0, 0, 2)); // beside the course
    rcon(`clear ${RUNNER}`); await sleep(2500);          // and it is taken from them
    const had = item(8);
    run.setQuickBarSlot(8); await sleep(300); run.activateItem(); await sleep(1200);
    s.bed = [had, item(8), Math.round(run.entity.position.x), Math.round(run.entity.position.z)];
    c.bed = had === "red_bed" && item(8) !== "red_bed" && !!heard(run, /You left the parkour/, from) && run.entity.position.distanceTo(spot(PLATES[0])) > 20;
    run.chat("/parkour"); await sleep(1500);
    c.top = /Hopper/.test(heard(run, /\b1\. Hopper/)) && !!heard(run, /Your best: .*number 1\. Finished 2 times/) && !!heard(run, /At each checkpoint: 1: /);
    const words = (o) => JSON.stringify(o || "").replace(/"[^"]*":/g, "");
    await sleep(1500);
    s.board = Object.values(boss.entities).filter((e) => e.name === "text_display").map((e) => words(e.metadata)).find((t) => /Fastest runs/.test(t)) || "";
    c.board = /Hopper/.test(s.board) && /\d:\d\d\.\d\d/.test(s.board);
    s.board = s.board.slice(0, 600);
    rcon("board remove pk");
    s.reset = rcon(`parkour reset ${RUNNER}`); s.gone = rcon("parkour top"); s.removed = rcon("parkour remove");
    c.reset = /removed: 1/.test(s.reset) && /Nobody has finished/.test(s.gone);
    s.labelsAfter = rcon("execute if entity @e[type=minecraft:text_display,tag=phuwmc-parkour]");
    c.removed = /failed/i.test(s.labelsAfter);
  } catch (e) { result.errors.push(e.stack || String(e)); }
  rcon("deop Courser"); rcon("forceload remove all");
  result.chat = Object.fromEntries(Object.entries(result.chat).map(([k, v]) => [k, v.slice(-60)]));
  fs.writeFileSync(OUT, JSON.stringify(result, null, 2));
  for (const b of [boss, run]) try { b.quit(); } catch (e) { /* gone */ }
  // 3: the test's own player was kicked for a broken movement packet (the bot library now and then sends one). Nothing was tested then.
  const kicked = result.errors.some((x) => x.startsWith(RUNNER + " kicked") && /invalid_player_movement/.test(x));
  setTimeout(() => process.exit(kicked ? 3 : 0), 500);
})();
