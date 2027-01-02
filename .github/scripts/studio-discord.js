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
  await control("emit", { t: "INTERACTION_CREATE", d: { id: "9" + n, token, type: 2, guild_id: GUILD, member: { nick: null, user: { id: who, username: "nora_d", global_name: "Nora on Discord" } }, data: code ? { name, options: [{ name: "code", value: code }] } : { name } } });
  return waitFor(async () => (await state()).replies.find((r) => r.to === token && r.type !== 5), 15000);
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
      let opened = null;
      bot.on("windowOpen", (w) => { opened = w; });
      bot.on("messagestr", (m) => lines.push((m || "").replace(/§./g, "")));
      bot.on("error", () => {});
      bot.once("login", () => { bot.physicsEnabled = false; });
      await new Promise((r) => { bot.once("spawn", r); setTimeout(r, 25000); });
      await sleep(5000);
      game = { name: "Dina", window: () => opened, say: (t) => bot.chat(t), unlink: () => bot.chat("/discord unlink"), sees: (re) => waitFor(() => lines.some((l) => re.test(l)), 10000), end: () => bot.end(),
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
    c.commands = !!(await waitFor(async () => (await state()).commands.join() === "link,unlink,online,apply,top,stats", 8000));
    await sleep(5000);

    // From the game to Discord: grey, and shown as it was written.
    await game.say("hello *all* @everyone https://nano.example/a_b");
    s.said = await inChat(/hello/);
    c.chatToDiscord = !!s.said && s.said.content.startsWith("**" + game.name + "**: hello \\*all\\*") && s.said.content.includes("https://nano.example/a_b") && /grey\.png$/.test(s.said.avatar_url)
      && s.said.username === "Nano Games" && s.said.allowed_mentions.parse.length === 0 && !/[^\\]@everyone/.test(s.said.content);

    // Who won a session: a line a server sends by itself, under the green cube.
    sql("INSERT INTO network_events (time, origin, target, kind, uuid, data) VALUES (UNIX_TIMESTAMP()*1000, 'nano2', 'studio', 'server-said', NULL, 'good|Nano Games|T **A** won the session with 10 coins!')");
    s.won = await inChat(/won the session/);
    c.sessionWinner = !!s.won && s.won.content === "**Nano Games** T **A** won the session with 10 coins!" && /green\.png$/.test(s.won.avatar_url);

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
    // The game modes: one message that follows the maps by itself.
    const about = (await api("discord")).config;
    about.about = { ...about.about, on: true, channel: "400000000000000001", ip: "play.nano.example", games: { sumo: { text: "Own *words* for Sumo" } } };
    s.aboutSaved = await api("discord", about);
    s.aboutBad = (await api("discord", { ...about, about: { ...about.about, ip: "a b" } })).status;
    const list = async () => (await state()).posts.filter((p) => p.channel === "400000000000000001" && /LIST OF GAMEMODES/.test(JSON.stringify(p)));
    const says = async () => ((await list())[0]?.embeds || []).map((e) => e.title + "\n" + e.description).join("\n");
    const posted = await waitFor(async () => /Status: 🟢 Online/.test(await says()), 40000);
    s.about = await says();
    c.aboutPosted = !!posted && s.aboutSaved.status === 200 && s.aboutBad === 400 && /play\.nano\.example/.test(s.about) && /Last One Standing/.test(s.about);
    // The last ready map of a game goes off: that game turns red in the same message, and green again with it.
    let turn, line;
    if (LOCAL) {
      line = "Sumo";
      turn = async (on) => sql(`UPDATE server_status SET data = REPLACE(data, 'sumo:${on ? "no-arena" : "ready"},murder', 'sumo:${on ? "ready" : "no-arena"},murder')`);
      c.aboutOwnWords = /Own \\\*words\\\* for Sumo/.test(s.about) && !/Hide and Seek/.test(s.about);
    } else {
      const maps = (await api("maps")).maps, ready = maps.filter((m) => m.state === "ready"), map = ready.find((m) => ready.filter((x) => x.game === m.game).length === 1);
      line = (await api("discord")).games.find((g) => g.id === map?.game)?.name;
      turn = async (on) => api("maps/switch", { arena: map.arena, on: String(on), ask: Date.now() });
      c.aboutOwnWords = true;
    }
    const isNow = (word) => waitFor(async () => new RegExp("\\*\\*" + line + "\\*\\*\\n(> [^\\n]*\\n)?> Status: " + word).test(await says()), 60000);
    s.aboutLine = [line, await isNow("🟢 Online")];
    await turn(false);
    s.aboutLine.push(await isNow("🔴 Offline"));
    await turn(true);
    s.aboutLine.push(await isNow("🟢 Online"));
    c.aboutFollows = s.aboutLine.every(Boolean) && (await list()).length === 1 && (await list())[0].edits >= 2;
    s.online = await command(STRANGER, "online");
    s.topReply = await command(STRANGER, "top");
    c.publicCommands = /402 wins/.test(JSON.stringify(s.topReply)) && !!s.online?.content;

    // Player cards: by name, by linked account, and a name nobody has.
    s.cards = [await command(STRANGER, "stats", game.name), await command(NORA, "stats"), await command(STRANGER, "stats"), await command(STRANGER, "stats", "Nobody_Here")];
    const says1 = (r) => r?.attachments?.[0]?.description || "", picture = Buffer.from(s.cards[0]?.file || "", "base64");
    fs.writeFileSync(OUT + ".png", picture);
    s.cards.forEach((r) => { if (r?.file) r.file = r.file.length; });
    c.playerCard = picture.subarray(1, 4).toString() === "PNG" && picture.readUInt32BE(16) === 1000 && s.cards[0].content.startsWith("**" + game.name + "**") && says1(s.cards[0]).startsWith(game.name + ", Patron, level ") && /402 wins/.test(says1(s.cards[0])) && /#1 by wins/.test(says1(s.cards[0]));
    c.cardLevel = LOCAL || /% to level /.test(says1(s.cards[0]));
    c.ownCard = says1(s.cards[1]).startsWith(game.name + ",") && /not linked/.test(s.cards[2]?.content) && /Nobody called/.test(s.cards[3]?.content);

    // Tickets: the button, the form, a private thread, claimed and closed by staff only.
    const HELP = "400000000000000001";
    const withTickets = (await api("discord")).config;
    Object.assign(withTickets.tickets, { on: true, channel: HELP });
    withTickets.nights.channel = HELP;
    s.ticketsOn = await api("discord", withTickets);
    const panel = await waitFor(async () => (await state()).posts.find((p) => p.channel === HELP && /ticket-open/.test(JSON.stringify(p.components || ""))), 10000);
    c.ticketPanel = !!panel;
    const press = async (who, custom_id, roles = [], value) => {
      const token = "reply" + ++n;
      await control("emit", { t: "INTERACTION_CREATE", d: { id: "9" + n, token, type: value ? 5 : 3, guild_id: GUILD, member: { nick: null, roles, permissions: "0", user: { id: who, username: who === NORA ? "nora_d" : "stranger" } },
        data: { custom_id, components: value ? [{ type: 1, components: [{ custom_id: "about", value }] }] : [] } } });
      return waitFor(async () => { const r = (await state()).replies.filter((o) => o.to === token); return r.length && (r[0].type !== 5 || r.length > 1) && r; }, 10000);
    };
    s.form = await press(STRANGER, "ticket-open");
    s.sent = await press(STRANGER, "ticket-new", [], "I lost my *sword* @everyone");
    const thread = (await state()).threads[0];
    const log = async () => (await state()).posts.find((p) => p.channel === STAFF && /Ticket 1 from/.test(JSON.stringify(p.embeds || "")));
    s.ticket = [thread, await log()];
    c.ticketOpens = s.form?.[0].type === 9 && /<#/.test(s.sent?.[1]?.content) && thread.type === 12 && thread.members.join() === STRANGER && !!s.ticket[1]
      && (await state()).posts.some((p) => p.channel === thread.id && p.content.includes("<@&" + PING + ">") && p.allowed_mentions.roles.join() === PING);
    s.second = await press(STRANGER, "ticket-open");
    s.nosy = await press(STRANGER, "ticket-claim:1");
    c.ticketRules = /have a ticket already/.test(s.second?.[0].content) && /Only staff/.test(s.nosy?.[0].content);
    s.claim = await press(NORA, "ticket-claim:1", [PING]);
    c.ticketClaimed = !!(await waitFor(async () => /With nora_d/.test(JSON.stringify(await log())), 8000)) && (await state()).threads[0].members.includes(NORA);
    s.close = await press(NORA, "ticket-close:1", [PING]);
    c.ticketClosed = !!(await waitFor(async () => /Closed by nora_d/.test(JSON.stringify(await log())), 8000)) && (await state()).threads[0].locked === true;
    await press(STRANGER, "ticket-new", [], "a second question");
    s.studioClose = await api("discord/ticket/close", { id: 2 });
    c.ticketFromStudio = s.studioClose.status === 200 && (await api("discord")).tickets.filter((t) => t.closed).length === 2;

    // Applications: what is missing, the form, staff scores, and an admin who ends it. Below 5 nobody is accepted.
    const ADA = "700000000000000006", BEN = "700000000000000007";
    const tap = async (who, custom_id, { roles = [], admin, values } = {}) => {
      const token = "reply" + ++n;
      await control("emit", { t: "INTERACTION_CREATE", d: { id: "9" + n, token, type: 3, guild_id: GUILD, member: { nick: null, roles, permissions: admin ? "8" : "0", user: { id: who, username: { [NORA]: "nora_d", [ADA]: "ada", [BEN]: "ben" }[who] || "stranger" } },
        data: { custom_id, values } } });
      return waitFor(async () => (await state()).replies.find((r) => r.to === token), 10000);
    };
    // The public site with the form, a program of its own.
    const KEY = (await api("board/key", {})).key, SITE = "http://127.0.0.1:8098";
    const noSite = await api("discord", { ...(await api("discord")).config, apply: { ...(await api("discord")).config.apply, on: true, channel: STAFF } });
    const site = require("child_process").spawn("java", ["-cp", process.env.SITE_CP, "Leaderboard"], { env: { ...process.env, BOARD_KEY: KEY, PORT: "8098" }, stdio: "inherit" });
    await waitFor(async () => { try { return (await fetch(SITE + "/health")).ok; } catch { return false; } }, 20000);
    s.siteOn = await api("board", { url: SITE, on: "true" });
    const get = async (url) => { const r = await fetch(url); return { status: r.status, text: await r.text(), cache: r.headers.get("cache-control") }; };
    const fill = async (url, typed) => { const r = await fetch(url, { method: "POST", redirect: "manual", body: new URLSearchParams(typed.map((t, i) => ["q" + i, t])) }); return { status: r.status, text: await r.text() }; };
    const linkOf = (r) => r?.components?.[0]?.components?.[0]?.url;
    const open = async (kind) => { const token = "reply" + (n + 1); await tap(NORA, "apply-form:" + kind); return waitFor(async () => (await state()).replies.find((r) => r.to === token && r.late), 20000); };
    const appCfg = (await api("discord")).config, withApply = (more) => ({ ...appCfg, apply: { ...appCfg.apply, on: true, channel: STAFF, ...more } });
    s.applyOff = (await command(NORA, "apply"))?.content;
    s.applyBad = [];
    for (const more of [{ channel: "" }, { channel: CHAT }, { decide: GUILD }, { votes: 0 }, { staff: { ...appCfg.apply.staff, questions: [["x".repeat(101), ""]] } }, { staff: { ...appCfg.apply.staff, questions: [] } }]) s.applyBad.push((await api("discord", withApply(more))).status);
    s.applyOn = await api("discord", withApply({}));
    c.applySettings = s.applyOn.status === 200 && s.applyBad.every((x) => x === 400) && noSite.status === 400 && /public site/.test(noSite.error) && /closed/.test(s.applyOff);
    s.applyLink = await command(STRANGER, "apply");
    s.applyNot = await command(NORA, "apply");
    const buttons = (r) => (r?.components?.[0]?.components || []).map((b) => b.custom_id + (b.disabled ? " off" : "")).join();
    s.applyForced = (await tap(NORA, "apply-form:staff"))?.content;
    c.applyNeeds = /\/discord link/.test(s.applyLink?.content) && s.applyNot?.flags === 64 && /❌ 10 hours played/.test(JSON.stringify(s.applyNot)) && /❌ No mute, kick or ban/.test(JSON.stringify(s.applyNot)) && buttons(s.applyNot) === "apply-form:staff off,apply-form:build off" && /can't apply yet/.test(s.applyForced);
    sql(`INSERT INTO playtime (uuid, total_ms) VALUES ('${game.uuid}', 40000000) ON DUPLICATE KEY UPDATE total_ms = 40000000, afk_ms = 0`);
    sql(`UPDATE punishments SET created = 1 WHERE uuid = '${game.uuid}'`);
    sql(`REPLACE INTO reward_flags (uuid, reward, time) VALUES ('${game.uuid}', 'test:first', 1700000000000)`);
    s.applyMay = await command(NORA, "apply");
    s.applyForm = await open("staff");
    const link1 = linkOf(s.applyForm), page1 = await get(link1);
    s.page1 = page1.text.length;
    fs.writeFileSync(OUT + ".html", page1.text);
    c.applyForm = buttons(s.applyMay) === "apply-form:staff,apply-form:build" && !/❌/.test(JSON.stringify(s.applyMay)) && link1?.startsWith(SITE + "/apply/") && page1.status === 200 && page1.cache === "no-store" && (page1.text.match(/<textarea/g) || []).length === 5 && page1.text.includes("applying as <b>" + game.name) && !page1.text.includes(game.uuid)
      && (await get(SITE + "/apply/" + "x".repeat(43))).status === 404 && !(await state()).replies.some((r) => r.type === 5 && r.to === s.applyForm.to && r.flags !== 64);
    const answers = ["18, *Brisbane*", "Evenings @everyone", "I like it here", "x".repeat(900), "Report them"];
    const half = await fill(link1, answers.slice(0, 4));
    s.applySent = [half.status, half.text.includes("I like it here") && /answer every question/.test(half.text), (await fill(link1, answers)).status, !!(await waitFor(async () => /Thank you!/.test((await get(link1)).text), 20000)), (await fill(link1, answers)).text.includes("Thank you!")];
    const app1 = (await state()).posts.find((p) => p.channel === STAFF && JSON.stringify(p.components || "").includes("apply-end:1"));
    const card1 = async () => (await state()).posts.find((p) => p.id === app1?.id);
    s.app1 = app1;
    c.applySent = s.applySent.join() === "422,true,303,true,true" && !!app1 && app1.content.includes("<@&" + PING + ">") && app1.allowed_mentions.roles.join() === PING && app1.embeds[0].fields.length === 5 && /Played 11/.test(app1.embeds[0].description) && app1.components[0].components[0].options.length === 10;
    s.applyAgain = [(await tap(NORA, "apply-form:staff"))?.content, (await tap(NORA, "apply-form:build"))?.content, buttons(await command(NORA, "apply"))];
    c.applyWaits = /still being looked at/.test(s.applyAgain[0]) && /another <t:/.test(s.applyAgain[1]) && s.applyAgain[2] === "apply-form:staff off,apply-form:build off";
    const vote = (who, score, roles = [PING]) => tap(who, "apply-vote:1", { roles, values: [String(score)] });
    s.votes = [(await vote(STRANGER, 10, []))?.content, (await vote(NORA, 10))?.content, (await vote(ADA, 4))?.content, (await tap(ADA, "apply-end:1", { roles: [PING] }))?.content, (await tap(BEN, "apply-yes:1", { admin: true }))?.content, (await vote(BEN, 5))?.content];
    s.verdict = await tap(BEN, "apply-end:1", { admin: true });
    s.votes.push((await tap(BEN, "apply-yes:1", { admin: true }))?.content);
    c.applyVotes = /Only staff/.test(s.votes[0]) && /own application/.test(s.votes[1]) && /average is now \*\*4\.0/.test(s.votes[2]) && /Only an admin/.test(s.votes[3]) && /needs 2 votes/.test(s.votes[4]) && /4\.5\*\* from 2/.test(s.votes[5]) && /2 votes so far/.test(JSON.stringify(await card1())) && !/4\.5/.test(JSON.stringify(await card1()));
    c.applyBelowFive = buttons(s.verdict) === "apply-yes:1 off,apply-no:1" && /below 5/.test(s.votes[6]) && s.verdict.flags === 64 && sql("SELECT state FROM studio_applications WHERE id = 1").split("\n").pop() === "open";
    await vote(ADA, 9);
    s.accepted = await tap(BEN, "apply-yes:1", { admin: true });
    const told = async (re) => (await state()).posts.some((p) => p.channel === "9" + NORA && re.test(p.content));
    c.applyAccepted = s.accepted?.type === 7 && /Accepted: /.test(s.accepted.content) && /rank yourself/.test(s.accepted.content) && await told(/Staff.*was accepted/) && /Accepted by ben, 7\.0 \/ 10/.test(JSON.stringify(await card1())) && (await card1()).components.length === 0 && /finished already/.test((await vote(ADA, 1))?.content)
      && !/mod|admin/.test(sql(`SELECT COALESCE(MAX(rank_id), 'none') FROM player_ranks WHERE uuid = '${game.uuid}'`));
    // The next day, for the Build Team, turned down in the Studio; they take no private messages.
    sql("UPDATE studio_applications SET time = time - 90000000");
    await control("set", { shy: [NORA] });
    const link2 = linkOf(await open("build")), link3 = linkOf(await open("build"));
    s.replaced = !!(await waitFor(async () => (await get(link2)).status === 404, 10000));
    await fill(link3, ["a1 <b>", "b2", "c3", "d4", "e5"]);
    s.build = [!!(await waitFor(async () => /Thank you!/.test((await get(link3)).text), 20000)), await api("discord/apply/decide", { id: 2, accept: "true" }), await api("discord/apply/decide", { id: 2, accept: "false" }), await api("discord/apply/decide", { id: 2, accept: "false" })];
    const listed = (await api("discord")).applications;
    s.applyList = [listed, JSON.stringify(await command(NORA, "apply"))];
    c.applyStudio = s.replaced && s.build[0] && s.build[1].status === 409 && s.build[2].status === 200 && /tell them yourself/.test(s.build[2].what) && s.build[3].status === 409 && listed.length === 2 && listed.find((a) => a.id === 1).average === "7.0" && listed.find((a) => a.id === 2).state === "declined" && /accepted\*\*/.test(s.applyList[1]) && /not accepted/.test(s.applyList[1]) && listed.find((a) => a.id === 2).answers[0][1] === "a1 <b>";
    // Without the site nobody gets a dead link.
    sql("UPDATE studio_applications SET time = time - 90000000");
    site.kill(); await sleep(1500);
    s.siteGone = await open("build");
    c.applySiteGone = !linkOf(s.siteGone) && /can't be reached/.test(s.siteGone?.content) && /can't be reached/.test((await api("discord")).problems.forms);
    sql("DELETE FROM studio_application_links");
    const last = (await api("discord")).config; last.apply.on = false; await api("discord", last); await api("board", { url: "", on: "false" });

    // A game night: a Discord event with a post, its start, its end, and one that is called off.
    const at = Date.now();
    s.night = [await api("nights/add", { title: "Friday <Games>", body: "Bring a friend", starts: at + 20 * 60000, ends: at + 80 * 60000, tell: "true" }), await api("nights/add", { title: "Late", body: "", starts: at - 1000, ends: at + 1000, tell: "false" })];
    c.nightPlanned = s.night[0].status === 200 && s.night[1].status === 400 && (await state()).events[0]?.name === "Friday <Games>" && (await state()).posts.some((p) => p.channel === HELP && /Press Interested/.test(p.content || "") && !/@everyone|@here/.test(p.content));
    c.nightReminds = !!(await waitFor(async () => (await state()).posts.some((p) => p.channel === HELP && /starts <t:/.test(p.content || "")), 25000)) && (await api("nights")).nights[0].people === 3;
    c.nightInGame = /Friday Games<\/bold><\/gold> <gray>starts now/.test(sql("SELECT body FROM studio_broadcasts WHERE next_at IS NOT NULL"));
    sql(`UPDATE studio_nights SET starts = ${at - 1000}`);
    c.nightStarts = !!(await waitFor(async () => (await state()).events[0].status === 2 && (await api("nights")).nights[0].state === "on", 25000));
    sql(`UPDATE studio_nights SET ends = ${at}`);
    c.nightEnds = !!(await waitFor(async () => (await state()).events[0].status === 3 && (await api("nights")).nights[0].state === "over", 25000));
    await api("nights/add", { title: "Called off", body: "", starts: at + 3 * 3600000, ends: at + 4 * 3600000, tell: "true" });
    const off = (await api("nights")).nights.find((x) => x.title === "Called off");
    s.off = await api("nights/cancel", { id: off?.id });
    c.nightCancelled = s.off.status === 200 && (await state()).events[1].status === 4 && !/Called off/.test(sql("SELECT body FROM studio_broadcasts WHERE next_at IS NOT NULL"));

    // The game of the week: chosen by itself, changed by hand, posted without a ping.
    s.week = [await api("week", { on: "true", hour: 12, times: 20, channel: HELP })];
    const chosen = await waitFor(async () => { const w = await api("week"); return w.now && w; }, 15000);
    s.week.push(chosen);
    c.weekChosen = !!chosen && chosen.games.some((g) => g.id === chosen.now.game) && new Date(chosen.now.ends).getUTCDay() === 0 && new Date(chosen.now.ends).getUTCHours() === 2;
    const other = chosen && chosen.games.find((g) => g.id !== chosen.now.game);
    s.week.push(other ? await api("week/pick", { game: other.id }) : "one game only", await api("week/pick", { game: "nonsense" }), await api("week/post", {}));
    c.weekPicked = (!other || (await api("week")).now.game === other.id) && s.week[3].status === 400 && /"times":2/.test(sql("SELECT value FROM network_flags WHERE name = 'game-week'"));
    const post = (await state()).posts.find((p) => /Game of the week/.test(JSON.stringify(p.embeds || "")));
    c.weekPosted = !!post && post.channel === HELP && !post.content && /2 times/.test(JSON.stringify(post.embeds));
    // "Show me in game": only the player asked for sees it, and nothing in it can be clicked.
    const show = async (what) => { const ask = Date.now() * 100 + ++n; const sent = await api("show", { uuid: game.uuid, ask, ...what }); if (sent.status !== 200 || LOCAL) return sent; return waitFor(async () => { const a = await api("answer?ask=" + ask); return a.answered && a; }, 10000); };
    s.shown = [await show({ kind: "chat", text: "<gold>Preview for <player>", style: "plain" }), await show({ kind: "sound", sound: "entity.player.levelup" }), await show({ kind: "menu", menu: "main", yaml: "title: Preview menu\nrows: 1\nitems:\n  one:\n    slot: 0\n    material: STONE\n    name: One\n    click: [\"close\"]\n" }), await show({ kind: "sound", sound: "not a sound!" }), await api("show", { uuid: game.uuid, ask: 1, kind: "command", text: "/stop" })];
    c.shown = LOCAL ? s.shown[0].status === 200 && s.shown[4].status === 400 : s.shown.slice(0, 3).every((x) => x && x.done) && !s.shown[3].done && s.shown[4].status === 400 && !!(await game.sees(new RegExp("^Preview for " + game.name))) && !!game.window();
    // Boosting the Discord server gives the Booster tag, and stopping takes it back.
    const boost = async (since) => { const m = (await state()).members; m[NORA] = { ...m[NORA], premium_since: since }; await control("set", { members: m }); sql("UPDATE studio_discord_boosts SET checked = 0"); };
    const flagged = () => sql("SELECT COUNT(*) FROM reward_flags WHERE reward = 'cosmetic:tag:event-booster'").trim().endsWith("1");
    s.boost = [flagged()];
    await boost("2026-12-01T00:00:00+00:00");
    s.boost.push(!!(await waitFor(async () => flagged() && (await api("discord")).links[0]?.boosts === 1, 30000)), LOCAL || !!(await game.sees(/NEW TAG Booster/)));
    await boost(null);
    s.boost.push(!!(await waitFor(async () => !flagged() && (await api("discord")).links[0]?.boosts === 0, 30000)), LOCAL || !!(await game.sees(/Your Booster tag is gone/)));
    c.booster = s.boost.join() === "false,true,true,true,true";
    // Tags by hand: given, told in the game and shown at once; taken away; staff tags go with the rank.
    if (LOCAL) { sql("DELETE FROM shared_files WHERE path IN ('ranks.yml','cosmetics.yml')"); sql(`INSERT IGNORE INTO shared_files (path,hash,content,origin,updated) VALUES ('ranks.yml','x','default-rank: guest\\nranks:\\n  patron: {}\\n  guest: {}\\ntags:\\n  bt:\\n    name: Build Team','nano1',1),('cosmetics.yml','y','tags:\\n  earned:\\n    easter:\\n      name: Easter\\n    booster:\\n      name: Booster','nano1',1)`); }
    const tagsOf = () => api("player/tags?uuid=" + game.uuid), tag = async (key, have) => (await api("player/tag", { uuid: game.uuid, key, have })).status;
    if (LOCAL) { s.tagOld = (await api("player/tag", { uuid: game.uuid, key: "event-easter", have: "yes" })).status; sql("UPDATE server_status SET data = REPLACE(data, '3.79.0', '3.91.0')"); }
    const wore = (await tagsOf()).shown || [];
    s.tagGiven = [await tag("event-easter", "yes"), await tag("event-easter", "yes"), await tag("event-nothing", "yes"), await tag("mastery-sumo", "yes"), LOCAL || !!(await game.sees(/NEW TAG You were given Easter/))];
    const one = await tagsOf();
    c.tagGiven = s.tagGiven.join() === "200,409,404,400,true" && (!LOCAL || s.tagOld === 409) && one.have.includes("event-easter") && one.given.includes("event-easter") && (wore.length >= one.most || one.shown.includes("event-easter"))
      && (await api("tag?key=event-easter")).players.some((p) => p.uuid === game.uuid);
    // Boosting makes the plugin look at everyone's tags again: Easter is long over, and the tag stays because it was given by hand.
    await boost("2026-12-01T00:00:00+00:00"); await waitFor(async () => flagged(), 30000); await sleep(4000);
    s.tagShow = [(await tagsOf()).have.includes("event-easter"), (await api("player/tags/show", { uuid: game.uuid, keys: ["event-easter"] })).status, (await tagsOf()).shown.join(), (await api("player/tags/show", { uuid: game.uuid, keys: ["event-og2"] })).status, (await api("player/tags/show", { uuid: game.uuid, keys: [] })).status, (await tagsOf()).shown.join()];
    c.tagShown = s.tagShow.join("|") === "true|200|event-easter|409|200|";
    s.tagTaken = [await tag("event-booster", "no"), await tag("event-easter", "no"), await tag("special-bt", "yes")];
    sql("UPDATE studio_discord_boosts SET checked = 0"); await sleep(6000);
    const two = await tagsOf();
    s.tagTaken.push(two.taken.join(), two.special.join(), two.have.filter((k) => /easter|booster/.test(k)).length, await tag("special-bt", "no"), (await tagsOf()).special.length, sql(`SELECT COALESCE(MAX(rank_id), 'none') FROM player_ranks WHERE uuid = '${game.uuid}'`).split("\n").pop());
    // Back as it was for what follows.
    sql(`DELETE FROM reward_flags WHERE uuid = '${game.uuid}' AND (reward LIKE 'cosmetic-taken:%' OR reward LIKE 'cosmetic-given:%')`); await boost(null);
    c.tagTaken = s.tagTaken.slice(0, 8).join("|") === "200|200|200|event-booster,event-easter|bt|0|200|0";
    // Sunday comes: the next one is a different game, and goes on Discord by itself.
    const before = (await api("week")).now?.game;
    sql("UPDATE studio_weeks SET ends = began + 1 WHERE ends > began");
    const after = await waitFor(async () => { const w = await api("week"); return w.now && w; }, 15000);
    c.weekChanges = !!after && (after.games.length < 2 || after.now.game !== before);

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
    // New people get the first role by themselves, once Discord lets the bot see who joins. Staff and bots do not.
    const GUEST = "600000000000000001", MOD = "600000000000000003", ROOKIE = "700000000000000003", WAITS = "700000000000000004", BOSS = "700000000000000005";
    const person = async (who, more = {}) => { const m = (await state()).members; m[who] = { user: { id: who, username: "p" + who.slice(-1) }, roles: [], ...more }; await control("set", { members: m }); return m[who]; };
    const joins = async (who, more) => control("emit", { t: "GUILD_MEMBER_ADD", d: { guild_id: GUILD, ...(await person(who, more)) } });
    const rolesOf = async (who) => (await state()).members[who].roles.join();
    await person(BOSS, { roles: [MOD] });
    const first1 = (await api("discord")).config;
    s.welcome = [await api("discord", { ...first1, welcome: { on: true, role: MOD } }), await api("discord", { ...first1, welcome: { on: true, role: "" } }), await api("discord", { ...first1, welcome: { on: true, role: GUEST } })];
    s.welcome.push((await api("discord")).joins);
    await control("set", { membersAllowed: true });
    await api("discord/do", { what: "reconnect" });
    c.welcomeThere = !!(await waitFor(async () => (await rolesOf(STRANGER)) === GUEST && (await rolesOf(NORA)).includes(GUEST), 40000)) && s.welcome.map((r) => r.status ?? r).join() === "400,400,200,false" && (await api("discord")).joins;
    // One after the other: adding a member here writes the whole list back, which could undo a role the bot gives meanwhile.
    await joins(ROOKIE);
    const rookie = !!(await waitFor(async () => (await rolesOf(ROOKIE)) === GUEST, 5000));
    await joins(WAITS, { pending: true });
    await sleep(1500);
    c.welcomeJoins = rookie && (await rolesOf(WAITS)) === "";
    await control("emit", { t: "GUILD_MEMBER_UPDATE", d: { guild_id: GUILD, ...(await person(WAITS, { pending: false })) } });
    c.welcomeAfterRules = !!(await waitFor(async () => (await rolesOf(WAITS)) === GUEST, 5000));
    s.staff = [await rolesOf(BOSS), await rolesOf("200000000000000001")];
    c.welcomeNotStaff = s.staff.join() === MOD + ",600000000000000004";
    s.byHand = [await api("discord/link", { player: game.name, discord: NORA }), await api("discord/link", { player: game.name, discord: "799999999999999999" }), await api("discord/link", { player: "Nobody_Here", discord: NORA })];
    c.linksByHand = s.byHand[0].status === 200 && s.byHand[1].status === 400 && s.byHand[2].status === 400;
    // Linked again: the role of their rank takes the place of the first one, for good.
    c.welcomeSwaps = !!(await waitFor(async () => (await has("Patron")) && !(await has("Guest")), 25000)) && (await sleep(3000), !(await has("Guest")));
    // A role changed on Discord changes the rank in the game: given, a higher one, all taken away. Never the highest rank.
    const roleId = async (name) => { const m = (await api("discord")).config.roles.map; return m[name]; };
    const roleSet = async (keep) => { const m = (await state()).members; m[NORA] = { ...m[NORA], roles: [PING, ...keep] }; await control("set", { members: m }); await control("emit", { t: "GUILD_MEMBER_UPDATE", d: { guild_id: GUILD, ...m[NORA] } }); };
    const rankNow = () => sql(`SELECT COALESCE(MAX(rank_id), 'none') FROM player_ranks WHERE uuid = '${game.uuid}'`).split("\n").pop();
    const becomes = (r) => waitFor(() => rankNow() === r, 25000);
    s.back = [await roleId("mod"), rankNow()];
    await roleSet([await roleId("patron"), await roleId("mod")]);
    s.back.push(await becomes("mod"));
    c.backUp = s.back[2] && !!(await waitFor(async () => !(await has("Patron")), 15000));
    await roleSet([await roleId("patron")]);
    c.backDown = await becomes("patron");
    await waitFor(() => /patron/.test(rankNow()), 5000); await sleep(4000);
    await roleSet([await roleId("admin")]);
    // Only the highest rank's role is there: it is taken back, and what is left (none) is the usual rank.
    c.backNotHighest = !!(await waitFor(async () => !(await state()).members[NORA].roles.includes(await roleId("admin")), 25000)) && rankNow() === "none" && await has("Guest");
    s.back.push((await api("audit")).entries?.slice(0, 4));
    await sleep(3000);
    await api("player/rank", { uuid: game.uuid, rank: "patron" });
    c.backStillForward = !!(await waitFor(async () => (await has("Patron")) && !(await has("Guest")), 25000)) && (await sleep(5000), rankNow() === "patron" && await has("Patron"));
    const end = await state();
    s.problems = [end.problems, (await api("discord")).problems];
    c.playsByTheRules = end.problems.length === 0 && Object.keys(s.problems[1]).filter((k) => k !== "forms").length === 0;
  } catch (e) { out.error = String(e.stack || e); }
  game?.end();
  fs.writeFileSync(OUT, JSON.stringify(out, null, 1));
  process.exit(0);
})();
