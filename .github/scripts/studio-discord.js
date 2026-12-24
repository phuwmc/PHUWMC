// The Discord bot against a pretend Discord (fake-discord.js): set up on the Studio's API, with a player in the game.
// Usage: node studio-discord.js <api url> <cookie file> <result file> <pretend discord url> <sql command as JSON array>
// Without mineflayer (LOCAL=1) the game's side is written into the database instead.
const fs = require("fs");
const { execFileSync } = require("child_process");
const [API, COOKIES, OUT, FAKE, SQL] = process.argv.slice(2);
const LOCAL = !!process.env.LOCAL;
const cookie = fs.readFileSync(COOKIES, "utf8").split("\n").map((l) => l.split("\t")).filter((l) => l[5] === "studio_session").map((l) => "studio_session=" + l[6]).pop();
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const sql = (q) => { const [cmd, ...args] = JSON.parse(SQL); return execFileSync(cmd, [...args, q]).toString().trim(); };
async function api(path, body) {
  const r = await fetch(API + "/" + path, { method: body ? "POST" : "GET", headers: { Cookie: cookie, "X-Studio": "1" }, body: body && JSON.stringify(body) });
  return { status: r.status, ...(await r.json()) };
}
const state = async () => (await fetch(FAKE + "/control/state")).json();
const control = (what, body) => fetch(FAKE + "/control/" + what, { method: "POST", body: JSON.stringify(body || {}) });
async function waitFor(fn, ms) { const until = Date.now() + ms; while (Date.now() < until) { const x = await fn(); if (x) return x; await sleep(400); } return false; }
const GUILD = "100000000000000001", CHAT = "400000000000000002", TOP = "400000000000000003", STAFF = "400000000000000004";
const NORA = "700000000000000001", STRANGER = "700000000000000002", PING = "600000000000000002";
const out = { checks: {}, seen: {} };
const c = out.checks, s = out.seen;
let n = 0;
const message = (who, content, more = {}) => control("emit", { t: "MESSAGE_CREATE", d: { id: "80000000000000000" + ++n, guild_id: GUILD, channel_id: CHAT, type: 0, content,
  author: who === NORA ? { id: NORA, username: "nora_d", global_name: "Nora on Discord" } : { id: STRANGER, username: "stranger" }, member: { nick: who === NORA ? null : "Stranger §c<red>" }, mentions: [], attachments: [], ...more } });
const command = async (who, name, code) => {
  const token = "reply" + ++n;
  await control("emit", { t: "INTERACTION_CREATE", d: { id: "9" + n, token, type: 2, guild_id: GUILD, member: { nick: null, user: { id: who, username: "nora_d", global_name: "Nora on Discord" } }, data: { name, options: code ? [{ name: "code", value: code }] : [] } } });
  return waitFor(async () => (await state()).replies.find((r) => r.to === token), 8000);
};
const inChat = (re) => waitFor(async () => (await state()).posts.find((p) => p.channel === CHAT && re.test(p.content || "")), 12000);
const toStaff = (re) => waitFor(async () => (await state()).posts.find((p) => p.channel === STAFF && re.test(JSON.stringify(p.embeds || ""))), 15000);

(async () => {
  let game;
  try {
    if (LOCAL) {
      const U = "11111111-1111-3111-8111-111111111111", ev = (kind, data) => sql(`INSERT INTO network_events (time, origin, target, kind, uuid, data) VALUES (UNIX_TIMESTAMP()*1000, 'nano1', 'studio', '${kind}', '${U}', '${data}')`);
      let codes = 0;
      game = { uuid: U, name: "Nora", say: (t) => ev("chat-line", JSON.stringify({ name: "Nora", text: t, game: false }).replace(/\\/g, "\\\\")), link: () => { const k = "ABCDEFG" + ++codes; ev("discord-link", k); return k; }, unlink: () => ev("discord-unlink", ""),
        sees: (re) => waitFor(() => re.test(sql("SELECT data FROM network_events WHERE kind IN ('discord-chat','discord-linked')")), 8000), end: () => {} };
    } else {
      const mineflayer = require("mineflayer");
      const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: "Dina", auth: "offline", version: "1.21.4" });
      const lines = [];
      bot.on("messagestr", (m) => lines.push((m || "").replace(/§./g, "")));
      bot.on("error", () => {});
      bot.once("login", () => { bot.physicsEnabled = false; });
      await new Promise((r) => { bot.once("spawn", r); setTimeout(r, 25000); });
      await sleep(5000);
      game = { name: "Dina", say: (t) => bot.chat(t), unlink: () => bot.chat("/discord unlink"), sees: (re) => waitFor(() => lines.some((l) => re.test(l)), 10000), end: () => bot.end(),
        link: async () => { const from = lines.length; bot.chat("/discord link"); const got = await waitFor(() => lines.slice(from).map((l) => /Your code is ([A-Z0-9]{8})/.exec(l)).find(Boolean), 10000); return got && got[1]; } };
      game.uuid = (await api("players?q=dina")).players?.find((p) => p.name === "Dina")?.uuid;
      s.lines = lines;
    }

    // The bot connects although it may not read messages yet, and the page says so.
    const first = await waitFor(async () => { const p = await api("discord"); return p.connected && p; }, 20000) || await api("discord");
    c.connects = first.connected && first.token && first.reads === false && first.guilds?.[0]?.name === "Nano Games" && first.channels.length === 4;
    c.noToken = !JSON.stringify(first).includes("ci-bot-token");
    c.inviteAsksEnough = /permissions=\d+/.test(first.invite) && !(BigInt(/permissions=(\d+)/.exec(first.invite)[1]) & 8n);
    s.ranks = first.ranks;
    c.ranksFromTheGame = first.ranks.some((r) => r.id === "patron") && first.ranks[0].id === "admin";
    await control("set", { contentAllowed: true });
    await api("discord/do", { what: "reconnect" });
    c.readsAfterSwitch = !!(await waitFor(async () => { const p = await api("discord"); return p.connected && p.reads; }, 15000));

    // Settings: a role with staff powers, another server's channel and @everyone are refused.
    const cfg = first.config;
    cfg.guild = GUILD;
    const bad = async (change) => { const x = JSON.parse(JSON.stringify(cfg)); change(x); return api("discord", x); };
    s.bad = [await bad((x) => { x.roles = { on: true, map: { admin: "600000000000000005" } }; }), await bad((x) => { x.chat = { ...x.chat, on: true, channel: "1234" }; }), await bad((x) => { x.staff.role = GUILD; })];
    c.refusesUnsafe = s.bad.every((r) => r.status === 400) && /staff powers/.test(s.bad[0].error);
    Object.assign(cfg.chat, { on: true, channel: CHAT });
    Object.assign(cfg.top, { on: true, channel: TOP });
    Object.assign(cfg.staff, { on: true, channel: STAFF, role: PING });
    s.saved = await api("discord", cfg);
    c.saves = s.saved.status === 200;
    c.commands = !!(await waitFor(async () => (await state()).commands.join() === "link,unlink,online,top", 8000));
    await sleep(5000);

    // From the game to Discord: grey, and shown as it was written.
    await game.say("hello *all* @everyone https://nano.example/a_b");
    s.said = await inChat(/hello/);
    c.chatToDiscord = !!s.said && s.said.content.startsWith("**" + game.name + "**: hello \\*all\\*") && s.said.content.includes("https://nano.example/a_b") && /grey\.png$/.test(s.said.avatar_url)
      && s.said.username === "Nano Games" && s.said.allowed_mentions.parse.length === 0 && !/[^\\]@everyone/.test(s.said.content);

    // From Discord to the game: no colours, names for pings, and only from the chosen channel.
    await message(STRANGER, "hi <@" + NORA + "> <red>look</red> <:cube:123456>", { mentions: [{ id: NORA, username: "nora_d", global_name: "Nora on Discord" }] });
    c.chatToGame = await game.sees(LOCAL ? /Stranger .*hi @Nora on Discord <red>look<\/red> :cube:|hi @Nora on Discord/ : /Discord » Stranger .*: hi @Nora on Discord <red>look<\/red> :cube:/);
    await message(STRANGER, "wrong place", { channel_id: STAFF });
    await message(STRANGER, "I am a bot", { author: { id: STRANGER, username: "x", bot: true } });
    c.onlyThatChannel = !(await waitFor(() => /wrong place|I am a bot/.test(sql("SELECT data FROM network_events WHERE kind = 'discord-chat'")), 3000));
    c.noEcho = !(await state()).posts.some((p) => /hi @Nora|look/.test(p.content || ""));

    // Linking: a wrong code, then the right one, which works once. The role follows the rank.
    s.wrong = await command(NORA, "link", "WRONG123");
    const code = await game.link();
    s.linkReply = await command(NORA, "link", String(code).toLowerCase());
    s.again = await command(STRANGER, "link", String(code));
    c.links = /not right/.test(s.wrong?.content) && s.wrong?.flags === 64 && /Linked/.test(s.linkReply?.content) && /not right/.test(s.again?.content);
    c.linkTold = await game.sees(LOCAL ? /Nora on Discord/ : /Linked to Nora on Discord/);
    s.made = await api("discord/do", { what: "make-roles" });
    const roles = (await state()).roles;
    const byName = (name) => roles.filter((r) => r.name.toLowerCase() === name.toLowerCase());
    // "Guest" was there and harmless, so it is used; "Mod" and "Admin" have powers, so harmless new ones are made.
    c.makesRoles = s.made.status === 200 && byName("Patron").length === 1 && byName("Guest").length === 1 && byName("Admin").length === 2 && roles.filter((r) => r.hoist).every((r) => r.permissions === "0");
    const withRoles = (await api("discord")).config;
    withRoles.roles.on = true;
    s.rolesOn = await api("discord", withRoles);
    const has = async (name) => { const st = await state(); const mine = st.members[NORA].roles; return st.roles.some((r) => r.name === name && mine.includes(r.id)); };
    c.guestRole = !!(await waitFor(() => has("Guest"), 20000));
    s.rank = await api("player/rank", { uuid: game.uuid, rank: "patron" });
    c.rankRole = !!(await waitFor(async () => (await has("Patron")) && !(await has("Guest")), 25000));
    c.otherRolesKept = await has("Staff");
    await sleep(1200);
    await message(NORA, "linked hello");
    c.linkedName = await game.sees(LOCAL ? /"name":"Nora","text":"linked hello"/ : new RegExp("Discord » " + game.name + ": linked hello"));

    // Staff: a warning, a mute (which also keeps them quiet from Discord), its end, a report with a ping.
    await api("player/punish", { uuid: game.uuid, type: "warn", reason: "Studio *test* warning" });
    s.warned = await toStaff(/was warned/);
    await api("player/punish", { uuid: game.uuid, type: "mute", minutes: 10, reason: "too loud" });
    s.muted = await toStaff(/was muted/);
    c.staffPunishments = !!s.warned && !s.warned.content && /red\.png/.test(JSON.stringify(s.warned)) && !!s.muted && /10 minutes/.test(JSON.stringify(s.muted));
    await sleep(1200);
    await message(NORA, "muted words");
    c.mutedStaysQuiet = !!(await waitFor(async () => (await state()).reactions.some((r) => r.emoji === "🔇"), 8000)) && !/muted words/.test(sql("SELECT data FROM network_events WHERE kind = 'discord-chat'"));
    await api("player/lift", { uuid: game.uuid, type: "mute" });
    c.staffLifted = !!(await toStaff(/no longer muted/));
    sql(`INSERT INTO reports (reporter, reporter_name, target, target_name, reason, created) VALUES ('${game.uuid}', 'Ana', '${game.uuid}', 'Zed', 'flying', 1)`);
    s.report = await toStaff(/Zed was reported/);
    c.reportPings = !!s.report && s.report.content === "<@&" + PING + ">" && s.report.allowed_mentions.roles.join() === PING && s.report.allowed_mentions.parse === undefined;

    // Most wins: one message, changed when the list does, and posted again when it was deleted.
    const wins = (w) => sql(`REPLACE INTO minigame_stats (uuid, game, played, wins) VALUES ('${game.uuid}', 'sumo', 500, ${w})`);
    wins(401);
    const board = async () => (await state()).posts.filter((p) => p.channel === TOP);
    c.topPosted = !!(await waitFor(async () => (await board()).some((p) => /401 wins/.test(JSON.stringify(p))), 75000));
    wins(402);
    c.topChanged = !!(await waitFor(async () => (await board()).some((p) => /402 wins/.test(JSON.stringify(p)) && p.edits > 0), 75000)) && (await board()).length === 1;
    s.top = (await board())[0];
    s.online = await command(STRANGER, "online");
    s.topReply = await command(STRANGER, "top");
    c.publicCommands = /402 wins/.test(JSON.stringify(s.topReply)) && !!s.online?.content;

    // The summary, a lost connection, and unlinking from the game takes the role back.
    const weekly = (await api("discord")).config;
    Object.assign(weekly.weekly, { on: true, channel: "400000000000000001" });
    await api("discord", weekly);
    await sleep(5000);
    c.weeklyNotAtOnce = !(await state()).posts.some((p) => /This week/.test(JSON.stringify(p)));
    s.weekly = [await api("discord/do", { what: "weekly" }), (await state()).posts.find((p) => /This week/.test(JSON.stringify(p)))];
    c.weekly = s.weekly[0].status === 200 && s.weekly[1]?.embeds[0].fields.length >= 4;
    const was = (await state()).identifies;
    await control("drop");
    c.comesBack = !!(await waitFor(async () => { const x = await state(); return x.identifies > was && x.connected && (await api("discord")).connected; }, 30000));
    await game.unlink();
    c.unlinks = !!(await waitFor(async () => !(await has("Patron")) && (await api("discord")).links.length === 0, 15000));
    s.byHand = [await api("discord/link", { player: game.name, discord: NORA }), await api("discord/link", { player: game.name, discord: "799999999999999999" }), await api("discord/link", { player: "Nobody_Here", discord: NORA })];
    c.linksByHand = s.byHand[0].status === 200 && s.byHand[1].status === 400 && s.byHand[2].status === 400;
    const end = await state();
    s.problems = [end.problems, (await api("discord")).problems];
    c.playsByTheRules = end.problems.length === 0 && Object.keys(s.problems[1]).length === 0;
  } catch (e) { out.error = String(e.stack || e); }
  game?.end();
  fs.writeFileSync(OUT, JSON.stringify(out, null, 1));
  process.exit(0);
})();
