// A real player is on the lobby while the Studio (its API, signed in with the cookie in argv[3]) changes things about them.
// Usage: node studio-players.js <api url> <cookie file> <result file>
const mineflayer = require("mineflayer");
const fs = require("fs");
const { execFileSync } = require("child_process");
const [API, COOKIES, OUT] = process.argv.slice(2);
const cookie = fs.readFileSync(COOKIES, "utf8").split("\n").map((l) => l.split("\t")).filter((l) => l[5] === "studio_session").map((l) => "studio_session=" + l[6]).pop();
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const plain = (t) => (t || "").replace(/§./g, "");
const rcon = (port, cmd) => { try { return plain(execFileSync("python3", [__dirname + "/rcon.py", "ci-test", cmd], { env: { ...process.env, RCON_PORT: String(port) }, timeout: 30000 }).toString()); } catch (e) { return "rcon error: " + e.message; } };
const r1 = (cmd) => rcon(25575, cmd);
const r2 = (cmd) => rcon(25576, cmd);
async function api(path, body) {
  const r = await fetch(API + "/" + path, { method: body ? "POST" : "GET", headers: { Cookie: cookie, "X-Studio": "1" }, body: body && JSON.stringify(body) });
  return { status: r.status, ...(await r.json()) };
}
async function waitFor(fn, ms) { const until = Date.now() + ms; while (Date.now() < until) { if (await fn()) return true; await sleep(500); } return false; }
const out = { checks: {}, seen: {} };
r1("difficulty peaceful"); // slimes of the flat test world have killed the player in the middle of a menu
const join = (name) => new Promise((resolve) => {
  const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: name, auth: "offline", version: "1.21.4" });
  bot.chatLines = [];
  bot.on("messagestr", (m) => bot.chatLines.push(plain(m)));
  bot.titles = [];
  bot.on("login", () => { if (bot.listening) return; bot.listening = true; bot._client.on("packet", (data, meta) => { if (meta.name === "set_title_text") bot.titles.push(JSON.stringify(data)); if (meta.name === "sound_effect" && /pling/.test(JSON.stringify(data))) bot.titles.push("pling " + data.pitch); }); });
  bot.on("error", (e) => { (out.seen.botErrors ||= []).push(name + ": " + e.message); });
  bot.on("end", (why) => { (out.seen.left ||= []).push(name + ": " + why); });
  // Chat lines as they are sent: mineflayer's own text leaves out what the plugin puts round a message.
  bot.raw = [];
  bot.on("login", () => bot._client.on("packet", (data, meta) => { if (/chat/.test(meta.name)) bot.raw.push(JSON.stringify(data, (k, v) => (typeof v === "bigint" ? String(v) : v))); }));
  // The numbers on this player's own scoreboard, as the server sends them.
  bot.board = "";
  bot.on("login", () => bot._client.on("packet", (data, meta) => {
    if (/scoreboard|teams|score/.test(meta.name)) bot.board = (bot.board + JSON.stringify(data, (k, v) => (typeof v === "bigint" ? String(v) : v)).replace(/[,.](?=\d{3})/g, "")).slice(-60000);
  }));
  bot.on("kicked", (r) => { bot.kickedWith = typeof r === "string" ? r : JSON.stringify(r); });
  bot.on("end", () => { bot.ended = true; });
  bot.once("login", () => { bot.physicsEnabled = false; });
  bot.once("spawn", () => resolve(bot));
  setTimeout(() => resolve(bot), 25000);
});
(async () => {
  const c = out.checks, s = out.seen;
  try {
    let bot = await join("Nora");
    await sleep(5000);
    const found = (await api("players?q=nor")).players?.find((p) => p.name === "Nora");
    c.found = !!found && found.server === "nano1";
    const uuid = found?.uuid;
    const balance = async () => (await api("player?uuid=" + uuid)).coins;
    bot.board = "";
    s.big = await api("player/coins", { uuid, amount: 7654321 });
    const want = String(await balance());
    c.coinsOnScreen = await waitFor(() => bot.board.includes(want), 10000);
    if (!c.coinsOnScreen) s.board = [want, bot.board.slice(-1500)];
    await api("player/coins", { uuid, amount: -7654321 });
    s.coins = [await api("player/coins", { uuid, amount: 750, reason: "event prize" }), await api("player/coins", { uuid, amount: -250 })];
    s.tooMany = await api("player/coins", { uuid, amount: -99999999 });
    c.coinsShown = await waitFor(async () => { s.coinsNow = r1("coins Nora"); return s.coinsNow.replace(/,/g, "").includes(String((await api("player?uuid=" + uuid)).coins)); }, 10000);
    const p = await api("player?uuid=" + uuid);
    c.coinsRight = p.coinLog?.[0]?.amount === 250 && p.coinLog?.[1]?.amount === 750 && p.coinLog?.[1]?.note === "event prize";
    c.cannotOverspend = s.tooMany.status === 400;
    s.rank = await api("player/rank", { uuid, rank: "patron" });
    c.rankShown = await waitFor(() => /patron/i.test((s.rankNow = r1("rank view Nora"))), 10000);
    c.unknownRankRefused = (await api("player/rank", { uuid, rank: "emperor" })).status === 400;
    s.mute = await api("player/punish", { uuid, type: "mute", minutes: 30, reason: "Studio test mute" });
    c.muteTold = await waitFor(() => bot.chatLines.some((l) => /Studio test mute/.test(l)), 10000);
    c.reasonNeeded = (await api("player/punish", { uuid, type: "ban", reason: " " })).status === 400;
    s.lift = await api("player/lift", { uuid, type: "mute" });
    c.liftTold = s.lift.status === 200 && (await api("player/lift", { uuid, type: "mute" })).status === 409;
    // Warn, freeze and an announcement while they play; a report by someone else; then a kick.
    s.warn = await api("player/punish", { uuid, type: "warn", reason: "Studio test warning" });
    c.warnTold = await waitFor(() => bot.chatLines.some((l) => /Studio test warning/.test(l)), 10000);
    s.freeze = await api("player/punish", { uuid, type: "freeze", minutes: 5, reason: "Studio test freeze" });
    c.freezeHolds = await waitFor(async () => (await api("moderation")).active?.some((a) => a.name === "Nora" && a.type === "freeze"), 5000);
    c.freezeTold = await waitFor(() => bot.chatLines.some((l) => /You have been frozen.*Studio test freeze/.test(l)), 8000);
    const asksCoins = async () => { const from = bot.chatLines.length; bot.chat("/coins"); return waitFor(() => bot.chatLines.slice(from).some((l) => /balance|Coins/i.test(l)), 4000); };
    c.freezeHolds = c.freezeHolds && !(await asksCoins());
    s.unfreeze = await api("player/lift", { uuid, type: "freeze" });
    c.freezeLifted = !(await api("moderation")).active?.some((a) => a.name === "Nora" && a.type === "freeze") && await (async () => { await sleep(2500); return asksCoins(); })();
    const sent = await api("broadcasts/add", { body: "<gold>Studio says</gold> <white>hello | %player_name%", target: "*", inGames: "true" });
    c.announced = sent.status === 200 && await waitFor(() => bot.chatLines.some((l) => /Studio says hello \| Nora/.test(l)), 10000);
    c.announceCounted = await waitFor(async () => { const b = (await api("broadcasts")).broadcasts?.[0]; s.broadcast = b; return b?.state === "sent" && b.seen.some((x) => x.server === "nano1" && x.players >= 1) && b.seen.some((x) => x.server === "nano2" && x.players === 0); }, 12000);
    // One for in ten seconds arrives by itself, one for nano2 stays there, one that is cancelled never comes.
    await api("broadcasts/add", { body: "Studio timed message", target: "nano1", inGames: "true", at: Date.now() + 10000 });
    await api("broadcasts/add", { body: "Studio elsewhere message", target: "nano2", inGames: "true" });
    await api("broadcasts/add", { body: "Studio cancelled message", target: "*", inGames: "true", at: Date.now() + 9000, everyMinutes: 60 });
    const doomed = (await api("broadcasts")).broadcasts.find((b) => b.body === "Studio cancelled message");
    s.cancel = await api("broadcasts/cancel", { id: doomed.id });
    const early = bot.chatLines.some((l) => /Studio timed message/.test(l));
    c.announceTimed = !early && await waitFor(() => bot.chatLines.some((l) => /Studio timed message/.test(l)), 25000);
    c.announceOnlyThere = !bot.chatLines.some((l) => /Studio elsewhere message|Studio cancelled message/.test(l));
    c.announceChecked = (await api("broadcasts/add", { body: " ", target: "*" })).status === 400 && (await api("broadcasts/add", { body: "x", target: "nano9" })).status === 400
      && (await api("broadcasts/add", { body: "x", target: "*", everyMinutes: 1 })).status === 400;
    // Quests: the same three on both servers, a streak that is told once a day, wherever the player is.
    bot.chat("/rules"); await sleep(1500);
    if (bot.currentWindow) bot.closeWindow(bot.currentWindow);
    bot.chat("/rules accept");
    c.questsGreet = await waitFor(() => bot.chatLines.some((l) => /DAILY REWARD.*quests today/.test(l)), 40000);

    c.streakTitle = await waitFor(() => bot.titles.some((t) => /Day /.test(t) && /streak/.test(t)), 30000);
    s.streakTitles = bot.titles.slice(0, 12);
    s.quests = [bot.chatLines.filter((l) => /QUESTS|DAILY|ACHIEVEMENT/.test(l))];
    // The cosmetic maker: a tag and a trail made in the Studio reach both servers, are given, worn, seen and taken away.
    const dust = { particle: "DUST", motion: "ORBIT", colours: ["#FFAA00", "#FFE14D"], amount: 2, size: 12 };
    const trail = { kind: "trail", name: "Studio storm", icon: "GOLD_INGOT", get: "free", price: 0, about: "From the Studio", live: "true", layers: [dust, { particle: "END_ROD", motion: "HALO", colours: [], amount: 1, size: 11 }] };
    const tag = { kind: "tag", name: "Studio winner", icon: "NAME_TAG", get: "gift", price: 0, about: "", live: "true", text: "WINNER", where: "both", bold: "true", colours: ["#FF3B3B"] }; // one colour: a gradient sends every letter apart
    s.cosmetics = [await api("cosmetics/save", trail), await api("cosmetics/save", tag)];
    const ready = async () => { const r = await api("cosmetics"); s.cosmeticServers = r.servers; return r.servers?.length === 2 && r.servers.every((x) => x.state === "ready"); };
    await sleep(1500);
    c.cosmeticsReach = s.cosmetics.every((r) => r.status === 200) && await waitFor(ready, 30000);
    const bad = await Promise.all([{ ...trail, name: "<red>x" }, { ...trail, layers: [{ ...dust, particle: "ELDER_GUARDIAN" }] }, { ...trail, layers: [] }, { ...tag, text: "a<b" }, { ...trail, layers: [{ ...dust, amount: 500 }] }, { ...trail, get: "buy" }].map((x) => api("cosmetics/save", x)));
    const made = (await api("cosmetics")).list || [];
    c.cosmeticsChecked = bad.every((r) => r.status === 400) && made.length === 2;
    if (!c.cosmeticsChecked) s.cosmeticsBad = bad;
    const tagId = made.find((m) => m.data.kind === "tag")?.id, trailId = made.find((m) => m.data.kind === "trail")?.id;
    const menu = (act) => new Promise((resolve) => { const t = setTimeout(() => resolve(null), 6000); bot.once("windowOpen", (w) => { clearTimeout(t); setTimeout(() => resolve(w), 700); }); act(); });
    const find = (w, name) => w ? w.slots.findIndex((it, i) => it && i < w.inventoryStart && JSON.stringify(it).includes(name)) : -1;
    const open = async (page, name) => { const main = await menu(() => bot.chat("/cosmetics")), at = find(main, page); let w = at < 0 ? null : await menu(() => bot.clickWindow(at, 0, 0).catch(() => {}));
      if (w && find(w, name) < 0 && find(w, "Next page") >= 0) { const there = w; w = await menu(() => bot.clickWindow(find(there, "Next page"), 0, 0).catch(() => {})); } // the made ones come after the 31 that ship
      return [w, find(w, name), at]; };
    let [w1, at1, page1] = await open("Tags", "Studio winner");
    c.cosmeticGiftOnly = page1 >= 0 && !!w1 && at1 < 0; // the page is there, and it does not show one that is only given
    if (w1) bot.closeWindow(w1);
    const giftId = Date.now();
    await api("player/gift", { uuid, what: "cosmetic", value: `tag:made-${tagId}`, ask: giftId });
    await waitFor(async () => (s.tagGift = await api("answer?ask=" + giftId)).answered, 8000);
    [w1, at1] = await open("Tags", "Studio winner");
    if (at1 >= 0) await bot.clickWindow(at1, 0, 0).catch(() => {});
    await sleep(1000);
    bot.chat("wearing my new tag");
    c.cosmeticTag = s.tagGift?.done === true && await waitFor(() => bot.raw.some((l) => /WINNER/.test(l) && /wearing my new tag/.test(l)), 6000);
    if (!c.cosmeticTag) s.cosmeticTag = [page1, at1, bot.chatLines.slice(-6), bot.raw.slice(-2).map((l) => l.slice(0, 900))];
    // Tags for having been there came by themselves; two show at once, and there is no room for a third.
    c.tagsEarned = await waitFor(() => ["OG", "Beta"].every((t) => bot.chatLines.some((l) => l.includes("NEW TAG " + t))), 12000);
    if (bot.currentWindow) bot.closeWindow(bot.currentWindow);
    await sleep(500);
    const press = async (name) => { const at = find(bot.currentWindow, name); if (at >= 0) await bot.clickWindow(at, 0, 0).catch(() => {}); await sleep(1200); return at; };
    // /rewards on the shared database: a gift for coming back waits, both are claimed once, and the collection opens.
    const db = JSON.parse(process.env.DB_CMD || "[]");
    if (db.length) execFileSync(db[0], [...db.slice(1), `INSERT INTO reward_flags (uuid, reward, time) VALUES ('${uuid}', 'welcome-back:30', 1)`]);
    s.rewards = [!!(await menu(() => bot.chat("/rewards"))), await press("Click to open it"), await press("Claim your daily reward"), await press("Click to open it"), await press("Claim your daily reward")];
    c.rewards = s.rewards[0] && s.rewards[1] >= 0 && s.rewards[2] >= 0 && s.rewards[3] < 0 && s.rewards[4] < 0 && bot.chatLines.filter((l) => /WELCOME BACK Good to have you here again! \+150/.test(l)).length === 1
      && bot.chatLines.filter((l) => /DAILY REWARD Claimed! \+/.test(l)).length === 1;
    // Playtime rewards: on the same database, time AFK doesn't count, each is claimed once, and all that wait in one click.
    if (db.length) execFileSync(db[0], [...db.slice(1), `INSERT INTO playtime (uuid, total_ms, afk_ms) VALUES ('${uuid}', 21600000, 9000000) ON DUPLICATE KEY UPDATE total_ms = 21600000, afk_ms = 9000000`]);
    await press("Playtime rewards"); await sleep(1500);
    const locked = JSON.stringify(bot.currentWindow?.slots?.[13] || "");
    s.playtime = [find(bot.currentWindow, "3h 3"), /Keep playing to unlock/.test(locked), await press("Level 2"), await press("Claim all 2"), find(bot.currentWindow, "Click to claim")];
    c.playtimeRewards = s.playtime[0] >= 0 && s.playtime[1] && s.playtime[2] >= 0 && s.playtime[3] >= 0 && s.playtime[4] < 0 && bot.chatLines.filter((l) => /PLAYTIME REWARD Claimed! \+/.test(l)).length === 2;
    if (!c.playtimeRewards) s.playtimeSeen = [locked.slice(0, 600), bot.chatLines.slice(-8)];
    await press("Back");
    await press("Tag collection"); await sleep(800);
    s.collection = [find(bot.currentWindow, "collected"), find(bot.currentWindow, "Be one of the first") , find(bot.currentWindow, "Play from 1 October"), find(bot.currentWindow, "player has it"), find(bot.currentWindow, "Studio winner")];
    c.collection = s.collection[0] >= 0 && s.collection[1] < 0 && s.collection[2] >= 0 && s.collection[3] >= 0;
    if (!c.rewards || !c.collection) s.rewardsSeen = bot.chatLines.slice(-10);
    if (bot.currentWindow) bot.closeWindow(bot.currentWindow);
    await sleep(500);
    s.tagPresses = [!!(await menu(() => bot.chat("/tags"))), await press("before the full release"), await press("first 150 players")];
    c.tagsTwo = await waitFor(() => bot.chatLines.some((l) => /You can show 2 tags at once/.test(l)), 4000);
    bot.chat("two tags now");
    c.tagsRow = await waitFor(() => bot.raw.some((l) => /two tags now/.test(l) && /WINNER/.test(l) && /nano\.tag_beta/.test(l) && !/nano\.tag_og/.test(l)), 6000);
    if (!c.tagsRow || !c.tagsTwo || !c.tagsEarned) s.tagsSeen = [bot.chatLines.slice(-14), bot.raw.slice(-2).map((l) => l.slice(0, 1200))];
    if (bot.currentWindow) bot.closeWindow(bot.currentWindow);
    await sleep(500);
    // The trail is worn, and walking leaves particles.
    let w2, at2 = -1;
    for (let i = 0; i < 3 && at2 < 0; i++) { // a click now and then gets lost between two menus
      if (bot.currentWindow) bot.closeWindow(bot.currentWindow);
      await sleep(500);
      [w2, at2] = await open("\"Trails\"", "Studio storm");
    }
    if (at2 >= 0) await bot.clickWindow(at2, 0, 0).catch(() => {});
    await sleep(1000);
    if (bot.currentWindow) bot.closeWindow(bot.currentWindow);
    let sparks = 0;
    const count = (data, meta) => { if (meta.name === "world_particles") sparks++; };
    bot._client.on("packet", count);
    // The server moves the player, a little at a time.
    for (let i = 0; i < 24; i++) { r1(`execute as Nora at Nora run tp Nora ~${i % 12 < 6 ? 0.3 : -0.3} ~ ~`); await sleep(120); }
    bot._client.removeListener("packet", count);
    s.sparks = [at2, sparks, !!w2];
    c.cosmeticTrail = at2 >= 0 && sparks >= 10;
    c.cosmeticCounted = await waitFor(async () => { const l = (await api("cosmetics")).list; return l.find((m) => m.id === tagId)?.have === 1 && l.every((m) => m.wear === 1); }, 5000);
    s.cosmeticsGone = [await api("cosmetics/delete", { id: tagId }), await api("cosmetics/delete", { id: trailId })];
    await sleep(1500);
    await waitFor(ready, 30000);
    bot.chat("the tag is gone now");
    c.cosmeticGone = await waitFor(() => bot.raw.some((l) => /the tag is gone now/.test(l)), 6000) && !bot.raw.some((l) => /WINNER/.test(l) && /the tag is gone now/.test(l));
    const omar = await join("Omar");
    await sleep(5000);
    omar.chat("/report Nora Studio test report");
    let report;
    c.reportListed = await waitFor(async () => { report = (await api("moderation")).reports?.find((x) => x.targetName === "Nora" && x.reporterName === "Omar" && /Studio test report/.test(x.reason)); return !!report; }, 12000);
    if (!report) s.omar = omar.chatLines.slice(-10);
    c.reportHandled = !!report && (await api("reports/handle", { id: report.id })).status === 200 && (await api("reports/handle", { id: report.id })).status === 409
      && (await api("moderation")).handled.some((x) => x.id === report.id && x.handledBy === "Studio");
    // A Nano Games session from the Studio: both click into it from the lobby, the Studio starts and stops it.
    let ask = Date.now();
    const session = async (action) => {
      const id = ++ask;
      const sent = await api("session", { action, ask: id });
      let a = {};
      if (sent.status === 200) await waitFor(async () => (a = await api("session?ask=" + id)).answered, 8000);
      (s.session ||= []).push([action, sent.status, a.done, a.text || sent.error]);
      return { status: sent.status, ...a, status2: a.status };
    };
    const party = async () => (await api("servers")).servers?.find((x) => x.server === "nano2")?.status?.data || {};
    const nothing = await session("skip");
    c.sessionRefuses = nothing.answered === true && nothing.done === false && (await session("op Omar")).status === 400;
    bot.chat("/game");
    omar.chat("/game");
    c.sessionWaiting = await waitFor(async () => (s.party = await party())["party.waiting"] === "2", 30000);
    c.sessionListsGames = /(^|,)pillars:ready/.test(s.party["party.list"] || "") && s.party["party.runs"] === "true";
    const started = await session("start");
    c.sessionStarts = started.done === true && await waitFor(async () => (s.party = await party())["party.status"] === "Playing" && Number(s.party["party.players"]) >= 2, 20000);
    await sleep(3000);
    await api("broadcasts/add", { body: "Studio calm message", target: "*", inGames: "false" });
    await sleep(1500);
    await api("broadcasts/add", { body: "Studio loud message", target: "*", inGames: "true" });
    c.announceCalm = await waitFor(() => bot.chatLines.some((l) => /Studio loud message/.test(l)), 10000) && !bot.chatLines.some((l) => /Studio calm message/.test(l));
    const stopped = await session("stop");
    c.sessionStops = stopped.done === true && await waitFor(async () => (s.party = await party())["party.status"] !== "Playing", 10000);
    const eco = await api("economy"), games = await api("games");
    s.economy = eco.totals; s.week = eco.week; s.games = games;
    c.economy = eco.totals?.coins > 0 && eco.richest?.length > 0 && eco.latest?.some((x) => x.actor === "Studio" && x.toName === "Nora" && x.amount === 7654321) && eco.week?.some((w) => w.kind === "give" && w.made >= 7654321);
    c.games = games.played?.some((g) => g.game === "pillars" && Number(g.matches) === 1 && Number(g.week) === 1) && games.matches?.[0]?.winnerName === "Cara" && games.matches[0].arena === "Sky";
    // Live chat, both ways, and what never belongs in it.
    bot.chat("hello from the lobby");
    let chat;
    c.chatShown = await waitFor(async () => (chat = (await api("chat?after=0")).lines)?.some((l) => l.name === "Nora" && l.body === "hello from the lobby"), 10000);
    await api("chat/say", { body: "<gold>hello players</gold>" });
    c.chatAnswered = await waitFor(() => bot.chatLines.some((l) => /OWNER.*hello players/.test(l)), 8000)
      && (await api("chat?after=0")).lines.filter((l) => l.body.includes("hello players") && !l.uuid).length === 1;
    // commands.yml, manage: a command off, another name and one of the owner's own; there and gone again without a restart.
    const listed = async () => (await api("servers")).servers?.find((x) => x.server === "nano1")?.status?.data?.["commands.list"] || "";
    const shared = await api("file?path=commands.yml"), asShared = shared.content ?? "";
    const entry = (list, name) => list.split(";").find((x) => x.startsWith(name + "|")) || "";
    c.commandsListed = /^game\|/.test(entry(await listed(), "game")) && /^coins\|/.test(entry(await listed(), "coins"));
    const says = async (command, words, ms = 5000) => { const from = bot.chatLines.length; bot.chat(command); return waitFor(() => bot.chatLines.slice(from).some((l) => words.test(l)), ms); };
    const mine = asShared.replace("  turned-off: []", "  turned-off: [coins]").replace("  other-names: {}", "  other-names: {rules: [thelaw]}")
      .replace("  own: {}", "  own:\n    ciserver:\n      about: Made by the test\n      does: message\n      message: [\"<gold>Own words for <player>\"]\n    cistaff:\n      does: message\n      message: [\"Staff words\"]\n      for: staff");
    s.commands = [await api("publish", { path: "commands.yml", content: mine, baseHash: shared.hash })];
    c.commandOwn = mine !== asShared && await waitFor(() => says("/ciserver", /Own words for Nora/, 1500), 40000);
    c.commandOff = await says("/coins", /switched off/);
    // (More than once: a mob can be the end of Nora just then, and a dead player opens nothing.)
    for (let i = 0; i < 4 && !c.commandName; i++) { bot.chat("/thelaw"); c.commandName = await waitFor(() => !!bot.currentWindow, 4000); }
    if (bot.currentWindow) bot.closeWindow(bot.currentWindow);
    c.commandStaff = !(await says("/cistaff", /Staff words/, 2500));
    s.commands.push(bot.chatLines.slice(-8), await api("publish", { path: "commands.yml", content: asShared, baseHash: s.commands[0].hash }));
    c.commandsBack = await waitFor(() => says("/coins", /balance|Coins/i, 1500), 40000) && !(await says("/ciserver", /Own words/, 2500));
    // moments.yml: a moment as it is being written is shown to the owner alone, and what makes no sense is told.
    const showed = async (body) => { const ask = Date.now(); let a = {}; await api("show", { uuid, ask, kind: "moment", ...body }); await waitFor(async () => (a = await api("answer?ask=" + ask)).answered, 8000); return a; };
    bot.titles.length = 0;
    s.moment = [await showed({ yaml: "title: \"<gold>Studio moment\"\nsmall: \"<gray>below\"\nsound: entity.player.levelup\nparticle: happy_villager\nparticles: 5\n" })];
    c.momentShown = s.moment[0].done === true && await waitFor(() => bot.titles.some((t) => /Studio moment/.test(t)), 5000);
    // An event: starts in a moment, triples what is earned, is told, and ends when it is taken off the plan.
    const planned = await api("events/add", { name: "Studio party", coins: 30, xp: 10, from: Date.now() + 4000, to: Date.now() + 600000, repeatDays: 0 });
    c.eventStarts = planned.status === 200 && await waitFor(() => bot.chatLines.some((l) => /EVENT.*Studio party.*has started/.test(l)), 15000)
      && r1("phuwmc parse Nora <%event%>").includes("Studio party");
    c.eventChecked = (await api("events/add", { name: "x", coins: 500, xp: 10, from: Date.now(), to: Date.now() + 60000, repeatDays: 0 })).status === 400
      && (await api("events/add", { name: "x", coins: 20, xp: 10, from: Date.now(), to: Date.now() + 3 * 86400000, repeatDays: 1 })).status === 400;
    const theEvent = (await api("events")).events?.[0];
    await api("events/cancel", { id: theEvent?.id });
    c.eventEnds = (await api("events")).events?.length === 0 && await waitFor(() => !r1("phuwmc parse Nora <%event%>").includes("Studio party"), 10000);
    // XP and a cosmetic, given by a server; notes and the timeline.
    const gift = async (what, value) => {
      const id = ++ask;
      const sent = await api("player/gift", { uuid, what, value, ask: id });
      let a = {};
      if (sent.status === 200) await waitFor(async () => (a = await api("answer?ask=" + id)).answered, 8000);
      (s.gifts ||= []).push([what, value, sent.status, a.done, a.text || sent.error]);
      return a;
    };
    const xpBefore = Number((await api("player?uuid=" + uuid)).levels?.xp ?? 0);
    const more = await gift("xp", "250");
    c.giftXp = more.done === true && Number((await api("player?uuid=" + uuid)).levels.xp) >= xpBefore + 250;
    const cos = await gift("cosmetic", "win:lightning"), twice = await gift("cosmetic", "win:lightning"), none = await gift("cosmetic", "win:nothing");
    c.giftCosmetic = cos.done === true && twice.done === false && none.done === false && bot.chatLines.some((l) => /GIFT.*Lightning/.test(l));
    await api("player/note", { uuid, note: "A test note" });
    let line;
    c.timeline = await waitFor(async () => { line = await api("player/timeline?uuid=" + uuid); return line.entries?.some((x) => x.kind === "visit"); }, 40000)
      && line.notes?.[0]?.note === "A test note" && ["coins", "punishment", "reported"].every((k) => line.entries.some((x) => x.kind === k));
    if (!c.timeline) s.timeline = [line.error, line.notes, (line.entries || []).map((x) => x.kind).join()];
    await api("player/note/delete", { id: line.notes?.[0]?.id });
    const numbers = await api("analytics?offset=600");
    s.analytics = numbers;
    c.analytics = numbers.days?.length > 0 && numbers.newPlayers?.length > 0 && numbers.hours?.some((h) => Number(h.most) >= 1) && numbers.games?.some((g) => g.game === "pillars");
    // The resource pack: uploaded, switched on, offered to the player, loaded, and switched off.
    const zip = (names) => { execFileSync("python3", ["-c", "import zipfile,sys\nz=zipfile.ZipFile(sys.argv[1],'w')\n[z.writestr(n,'{\"pack\":{\"description\":\"Test\",\"pack_format\":46}}') for n in sys.argv[2:]]\nz.close()", OUT + ".zip", ...names]); return fs.readFileSync(OUT + ".zip"); };
    const upload = async (body) => { const r = await fetch(API + "/pack/upload?name=test.zip", { method: "POST", headers: { Cookie: cookie, "X-Studio": "1" }, body }); return { status: r.status, ...(await r.json()) }; };
    s.packBad = [await upload(zip(["folder/pack.mcmeta"])), await upload(Buffer.from("not a zip"))];
    c.packRefused = s.packBad[0].status === 422 && /inside a folder/.test(s.packBad[0].error) && s.packBad[1].status === 422;
    const packFile = zip(["pack.mcmeta"]), stored = await upload(packFile);
    const packSite = API.replace(/\/api$/, ""), hash = require("crypto").createHash("sha1").update(packFile).digest("hex");
    const unserved = (await fetch(packSite + "/pack/" + hash + ".zip")).status;
    const offers = [], taken = [];
    bot._client.on("packet", (data, meta) => { if (meta.name === "add_resource_pack") offers.push(data); if (meta.name === "remove_resource_pack") taken.push(data); });
    const setPack = (on) => api("pack", { on: String(on), required: "false", sha1: hash, url: "", prompt: "<gold>Load it?", site: packSite });
    s.pack = [stored, await setPack(true), unserved];
    await waitFor(() => offers.length > 0, 12000);
    s.packOffer = offers[0];
    const got = offers[0] ? await fetch(offers[0].url).then(async (r) => Buffer.from(await r.arrayBuffer())) : Buffer.alloc(0);
    c.packOffered = stored.sha1 === hash && unserved === 404 && offers[0]?.hash === hash && got.equals(packFile);
    // Floating texts drawn before the pack was there are sent again once it has loaded; a failed download is offered again.
    const redrawn = [], gone = new Set();
    bot._client.on("packet", (data, meta) => { if (meta.name === "entity_destroy") data.entityIds.forEach((i) => gone.add(i)); if (meta.name === "spawn_entity" && gone.has(data.entityId)) redrawn.push(data.entityId); });
    if (offers[0]) {
      for (const result of [3, 2]) { bot._client.write("resource_pack_receive", { uuid: offers[0].uuid, result }); await sleep(300); }
      c.packAgain = await waitFor(() => offers.length > 1 && offers[1].hash === hash, 12000);
      redrawn.length = 0;
      gone.clear();
      for (const result of [3, 0]) { bot._client.write("resource_pack_receive", { uuid: offers[0].uuid, result }); await sleep(300); }
      c.packRedraws = await waitFor(() => redrawn.length > 0, 5000);
      // The game keeps its pack on the way to another server: nothing may take it away, and nothing may send it again.
      s.packMoves = [];
      s.fades = [];
      taken.length = 0;
      let moves = 0; // the change itself can be over before anyone looks
      bot._client.on("packet", (data, meta) => { if (meta.name === "start_configuration") moves++; });
      for (const to of ["nano1", "nano2"]) {
        offers.length = 0;
        bot.titles.length = 0;
        bot.chat("/server " + to);
        const had = moves, moved = await waitFor(() => moves > had, 20000);
        await waitFor(() => bot._client.state === "play", 15000);
        await sleep(6000);
        s.packMoves.push([moved, offers.length, taken.length].join());
        s.fades.push(bot.titles.filter((t) => /fade/.test(t)).length);
      }
      c.packFollows = s.packMoves.join(" ") === "true,0,0 true,0,0";
      // Dark when they arrive, and told to fade in once the world is there.
      c.fadeArrives = s.fades.every((n) => n >= 2) && bot._client.state === "play";
      taken.length = 0;
    }
    // By now the session above has taken the player to the game server.
    const packPart = async (k) => (await api("servers")).servers?.find((x) => x.server === "nano2")?.status?.data?.["pack." + k];
    c.packCounted = await waitFor(async () => Number(await packPart("loaded")) >= 1 && (await packPart("sha1")) === hash, 15000);
    if (!c.packCounted) s.packPart = [await packPart("loaded"), await packPart("declined"), await packPart("failed"), await packPart("sha1")];
    await setPack(false);
    c.packOff = await waitFor(() => taken.length > 0, 12000) && (await fetch(packSite + "/pack/" + hash + ".zip")).status === 404;
    // The maps: what the game server has, switched off and on again, with a picture only the owner sees.
    let maps = await api("maps");
    const map = maps.maps?.find((m) => m.state === "ready");
    s.maps = [maps.server, maps.known, maps.maps];
    const turn = async (on) => { const id = Date.now(); let a = {}; await api("maps/switch", { arena: map.arena, on: String(on), ask: id }); await waitFor(async () => (a = await api("answer?ask=" + id)).answered, 8000); (s.mapTurns ||= []).push(a); return a; };
    if (map) {
      const isNow = (on) => waitFor(async () => { maps = await api("maps"); return maps.maps?.find((m) => m.arena === map.arena)?.on === on; }, 20000);
      c.mapSwitched = (await turn(false)).done === true && await isNow(false) && (await turn(true)).done === true && await isNow(true)
        && (await api("maps/switch", { arena: "../x", on: "true", ask: 1 })).status === 400;
      c.mapsCounted = maps.server === "nano2" && maps.played.some((x) => x.game === "pillars" && Number(x.matches) > 0);
      const picture = Buffer.concat([Buffer.from([0xff, 0xd8, 0xff, 0xe0]), Buffer.alloc(200, 7)]);
      const send = (body) => fetch(API + "/maps/photo?arena=" + map.arena, { method: "POST", headers: { Cookie: cookie, "X-Studio": "1" }, body }).then((r) => r.status);
      const see = (signedIn) => fetch(packSite + "/map/" + map.arena, signedIn ? { headers: { Cookie: cookie } } : {}).then(async (r) => [r.status, r.headers.get("content-type"), Buffer.from(await r.arrayBuffer())]);
      s.mapPhoto = [await send(Buffer.from("<svg/>")), await send(picture), (await see(false))[0]];
      const seen = await see(true);
      c.mapPhoto = s.mapPhoto.join() === "422,200,404" && seen[0] === 200 && seen[1] === "image/jpeg" && seen[2].equals(picture);
    }
    // Friends across the servers: Nora, on the game server, is told when Omar comes online in the lobby, and sees where he is.
    // Asked and taken back: the old [Yes] asks nothing in return, and there is nothing left on either side.
    const friendSays = async (who, command, words) => { const lines = who.chatLines, from = lines.length; who.chat(command); return waitFor(() => lines.slice(from).some((l) => words.test(l)), 8000); };
    const asked1 = await friendSays(omar, "/friend add Nora", /You asked Nora/) && await waitFor(() => bot.chatLines.some((l) => /Omar wants to be your friend/.test(l)), 8000);
    await sleep(2000);
    const back1 = await friendSays(omar, "/friend remove Nora", /Friend request to Nora cancelled/), gone1 = await friendSays(bot, "/friend accept Omar", /request from Omar is gone/);
    const none1 = !omar.chatLines.some((l) => /Nora wants to be your friend/.test(l)) && await friendSays(omar, "/friend remove Nora", /are not friends/);
    s.friendBack = [asked1, back1, gone1, none1];
    c.friendBack = asked1 && back1 && gone1 && none1;
    await sleep(2000);
    bot.chatLines.length = 0;
    omar.chat("/friend add Nora");
    await waitFor(() => bot.chatLines.some((l) => /Omar wants to be your friend/.test(l)), 8000);
    c.friendButtons = bot.raw.some((l) => l.includes("/friend accept Omar") && l.includes("/friend deny Omar"));
    bot.chat("/friend accept Omar");
    const made2 = await waitFor(() => omar.chatLines.some((l) => /You and Nora are friends now/.test(l)), 8000);
    omar.end();
    await sleep(9000);
    const omarAgain = await join("Omar");
    const told = await waitFor(() => bot.chatLines.some((l) => /Your friend Omar is online/.test(l)), 15000);
    await sleep(6000);
    const list = await menu(() => bot.chat("/friends"));
    const seenThere = !!list && list.slots.some((it, i) => it && i < list.inventoryStart && /Omar/.test(JSON.stringify(it)) && /Online/.test(JSON.stringify(it)) && !/here with you/.test(JSON.stringify(it)));
    if (list) bot.closeWindow(list);
    s.friends = [made2, told, seenThere];
    c.friends = made2 && told && seenThere;
    // A party across the servers: Omar (lobby) invites Nora (game server), she accepts there, and comes along when he plays.
    const heardBy = (who, re, ms) => waitFor(() => who.chatLines.some((l) => re.test(l)), ms || 12000);
    omarAgain.chat("/party create Crew");
    await heardBy(omarAgain, /Crew/);
    omarAgain.chat("/party invite Nora");
    const invited = await heardBy(bot, /Omar.*Crew|Crew.*Omar/);
    bot.chat("/party accept");
    const joinedParty = await heardBy(omarAgain, /Nora.*joined/);
    await sleep(3000);
    bot.chat("/lobby"); // she is out of any queue
    await sleep(2000);
    omarAgain.chat("/game");
    const follows = await heardBy(bot, /Your party leader Omar/, 15000);
    s.partyAcross = [invited, joinedParty, follows, bot.chatLines.slice(-8), omarAgain.chatLines.slice(-8)];
    c.partyAcross = invited && joinedParty && follows;
    await sleep(4000);
    // Leaving the queue on the game server goes back to the lobby server.
    const on = async (server, name) => JSON.stringify((await api("servers")).servers?.find((x) => x.server === server)?.status?.players || []).includes(name);
    const before = await waitFor(() => on("nano2", "Nora"), 12000);
    let moved = 0, switched = false;
    bot._client.on("packet", (data, meta) => {
      if (["start_configuration", "login", "respawn"].includes(meta.name)) switched = true;
      else if (meta.name === "position" && !switched) moved++;
    });
    bot.chat("/leave"); omarAgain.chat("/leave");
    const after = await waitFor(() => on("nano1", "Nora"), 20000);
    s.leaveToLobby = [before, after, JSON.stringify((await api("servers")).servers?.map((x) => [x.server, x.status?.players]))];
    c.leaveToLobby = before && after;
    s.leaveStraight = [switched, moved];
    c.leaveStraight = switched && moved === 0;
    await sleep(3000);
    omarAgain.end();
    s.kick = await api("player/punish", { uuid, type: "kick", reason: "Studio test kick" });
    c.kicked = await waitFor(() => /Studio test kick/.test(bot.kickedWith || ""), 12000);
    await sleep(8000);
    c.offlineKickRefused = (await api("player/punish", { uuid, type: "kick", reason: "again" })).status === 400;
    const chatOfBot = bot.chatLines.slice(-40);
    bot = await join("Nora");
    await sleep(5000);
    s.ban = await api("player/punish", { uuid, type: "ban", minutes: 60, reason: "Studio test ban" });
    c.banRemoves = await waitFor(() => bot.ended || bot.kickedWith, 12000);
    const again = await join("Nora");
    await sleep(3000);
    s.kickedWith = [bot.kickedWith, again.kickedWith].map((k) => (k || "").slice(0, 400));
    c.banHolds = !!again.kickedWith && /Studio test ban/.test(again.kickedWith);
    try { again.end(); } catch (e) { /* gone already */ }
    s.unban = await api("player/lift", { uuid, type: "ban" });
    await sleep(3000);
    const back = await join("Nora");
    await sleep(3000);
    c.unbanLetsIn = !back.kickedWith && !back.ended;
    s.chat = chatOfBot;
    back.end();
  } catch (e) { out.error = String(e.stack || e); }
  fs.writeFileSync(OUT, JSON.stringify(out, null, 2));
  process.exit(0);
})();
