// Bots on a Velocity network: nano1 (lobby, RCON 25575) and nano2 (games, RCON 25576).
// Ana and Ben join through Velocity (port 25565). Writes what happened to the file in argv[2].
const mineflayer = require("mineflayer");
const fs = require("fs");
const { execFileSync } = require("child_process");

const OUT = process.argv[2];
const result = { steps: {}, checks: {}, chat: {}, errors: [] };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const plain = (t) => (t || "").replace(/§./g, "");
function rcon(port, ...cmds) {
  try {
    return plain(execFileSync("python3", [__dirname + "/rcon.py", "ci-test", ...cmds], { env: { ...process.env, RCON_PORT: String(port) }, timeout: 30000 }).toString());
  } catch (e) {
    return "rcon error: " + e.message;
  }
}
const r1 = (...c) => rcon(25575, ...c);
const r2 = (...c) => rcon(25576, ...c);

function join(name) {
  result.chat[name] = [];
  return new Promise((resolve) => {
    const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: name, auth: "offline",
      version: process.env.BOT_VERSION || "1.21.4", hideErrors: false });
    bot.on("messagestr", (m) => result.chat[name].push(m));
    bot.on("error", (e) => result.errors.push(name + ": " + e.message));
    bot.on("kicked", (r) => { result.errors.push(name + " kicked " + (typeof r === "string" ? r : JSON.stringify(r))); bot.kickedWith = typeof r === "string" ? r : JSON.stringify(r); });
    bot.on("end", (why) => { bot.ended = why || "ended"; });
    bot.once("login", () => { bot.physicsEnabled = false; });
    const loaded = () => setTimeout(() => { try { bot._client.write("player_loaded", {}); } catch (e) { /* older protocol */ } }, 400);
    bot.on("respawn", loaded);
    bot.on("spawn", loaded);
    bot.once("spawn", () => resolve(bot));
    setTimeout(() => resolve(bot), 25000);
  });
}
async function waitFor(fn, ms) {
  const until = Date.now() + ms;
  while (Date.now() < until) {
    if (await fn()) return true;
    await sleep(500);
  }
  return false;
}
const heard = (name, re) => result.chat[name].some((m) => re.test(m));

(async () => {
  const bots = [];
  const s = result.steps;
  const c = result.checks;
  try {
    const ana = await join("Ana");
    bots.push(ana);
    await sleep(3000);
    s.list1 = r1("list");
    c.lobbyArrive = /Ana/.test(s.list1);
    // Hats are on, and win effects open too.
    let windows = 0;
    ana.on("windowOpen", () => { windows++; });
    ana.chat("/cosmetics hats");
    c.hatsOpen = await waitFor(() => windows > 0, 6000) && !heard("Ana", /Coming soon/);
    try { if (ana.currentWindow) ana.closeWindow(ana.currentWindow); } catch (e) { /* closed */ }
    await sleep(500);
    windows = 0;
    ana.chat("/cosmetics win");
    c.winEffectsOpen = await waitFor(() => windows > 0, 6000);
    try { if (ana.currentWindow) ana.closeWindow(ana.currentWindow); } catch (e) { /* closed */ }
    await sleep(500);
    const before = windows;
    ana.chat("/cosmetics arrows");
    c.arrowTrailsOpen = await waitFor(() => windows > before, 6000);
    try { if (ana.currentWindow) ana.closeWindow(ana.currentWindow); } catch (e) { /* closed */ }
    await sleep(500);
    const before2 = windows;
    ana.chat("/cosmetics trails");
    c.trailsOpen = await waitFor(() => windows > before2, 6000);
    try { if (ana.currentWindow) ana.closeWindow(ana.currentWindow); } catch (e) { /* closed */ }
    await sleep(500);
    // Chat colours: one click on a colour asks how long; every page has the other kinds along the top.
    let page = null;
    const onPage = (w) => { page = w; };
    ana.on("windowOpen", onPage);
    const inside = (re) => page ? page.slots.findIndex((it, i) => it && i < page.inventoryStart && re.test(JSON.stringify(it))) : -1;
    // They are for Patrons: a Guest is told so, and no page opens.
    ana.chat("/cosmetics chat");
    c.chatColoursPatrons = await waitFor(() => heard("Ana", /Chat colours are only for Patrons/), 6000) && page === null;
    r1("rank set Ana patron"); await sleep(1500);
    ana.chat("/cosmetics chat");
    await waitFor(() => inside(/From /) >= 0, 6000);
    const colourAt = inside(/From /), tabAt = inside(/Kill effects/);
    if (colourAt >= 0) await ana.clickWindow(colourAt, 0, 0).catch(() => {});
    const asked = await waitFor(() => inside(/Forever/) >= 0, 5000), forDays = inside(/2 days/) >= 0;
    s.chatColour = [colourAt, tabAt, asked, forDays];
    c.chatColourOneClick = colourAt >= 9 && tabAt >= 0 && tabAt < 9 && asked && forDays;
    ana.removeListener("windowOpen", onPage);
    r1("rank set Ana guest");
    try { if (ana.currentWindow) ana.closeWindow(ana.currentWindow); } catch (e) { /* closed */ }
    await sleep(500);
    // nano2 says how its session is going every 3 s; the lobby shows it.
    await sleep(5000);
    s.statusBefore = r1("phuwmc parse status=%minigame_party_status% waiting=%minigame_party_waiting% online=%network_online% games=%network_nano2_online%");
    c.statusFromGames = /status=Open/.test(s.statusBefore) && /waiting=0/.test(s.statusBefore);

    const ben = await join("Ben");
    bots.push(ben);
    await sleep(2000);
    c.joinLocal = heard("Ana", /\[\+\].*Ben/);
    // Shared chat: Ana goes to nano2 by Velocity's own /server (not into a game), then each says something.
    ana.chat("/server nano2");
    c.anaOnTwo = await waitFor(() => /Ana/.test(r2("list")), 15000);
    await sleep(2000);
    // The Lobby bed (far right of the hotbar) is held on the game server and not on the lobby itself.
    const far = (b) => { const it = b.inventory.slots[44]; return it ? it.name : null; };
    c.bedOnGames = await waitFor(() => far(ana) === "red_bed", 8000);
    s.farRight = { games: far(ana), lobby: far(ben), gamesLeft: (ana.inventory.slots[36] || {}).name || null };
    c.noBedOnLobby = far(ben) !== "red_bed";
    ben.chat("hello-from-lobby");
    c.chatToGames = await waitFor(() => heard("Ana", /hello-from-lobby/), 8000) && !heard("Ana", /\[Lobby\]/);
    ana.chat("hello-from-games");
    c.chatToLobby = await waitFor(() => heard("Ben", /hello-from-games/), 8000) && !heard("Ben", /\[Games\]/);
    // She only changed server (by Velocity's own command, which the plugin isn't told about): no "left" line.
    await sleep(3500);
    c.noLeftOnServerCommand = !result.chat.Ben.some((m) => /\[-\].*Ana/.test(m));
    // /lobby on nano2: back to the lobby.
    ana.chat("/lobby");
    c.backToLobby = await waitFor(() => /Ana/.test(r1("list")), 15000);
    s.listBack = r1("list");
    await sleep(5000);
    // Ana was in Ben's list through the add-on while she was away; back on his server she is still there (the lobby's own line now).
    c.tabOnce = !!ben.players.Ana && !!ana.players.Ben;

    // /game on the lobby: off to nano2 and into the Nano Games queue; no "left the game" on the lobby.
    const benHeardBefore = result.chat.Ben.length;
    ana.chat("/game");
    c.sending = await waitFor(() => heard("Ana", /Sending you to/), 8000);
    const arrived = await waitFor(() => /Ana/.test(r2("list")), 15000);
    await sleep(3000);
    s.list2 = r2("list");
    s.gameStatus = r2("game status");
    c.sentToGames = c.sending && arrived && /1<\/white> waiting|1 waiting/.test(s.gameStatus);
    c.noLeftMessage = !result.chat.Ben.slice(benHeardBefore).some((m) => /Ana left|\[-\].*Ana/.test(m));
    // One tab list (the Velocity add-on): Ben on the lobby has Ana, who is on the game server, in his list, and she has him.
    c.tabAcross = await waitFor(() => !!ben.players.Ana && !!ana.players.Ben, 15000);
    s.tabOfBen = Object.keys(ben.players).join(",");
    s.tabOfAna = Object.keys(ana.players).join(",");
    s.tabLineOfAna = ben.players.Ana && ben.players.Ana.displayName ? ben.players.Ana.displayName.toString() : "";
    await sleep(5000);
    // The lobby's server list count: Ben here + Ana on the game server.
    try {
      s.ping = execFileSync("python3", ["-c", "import sys; sys.path.insert(0, sys.argv[1]); import ping, json; print(json.dumps(ping.ping('127.0.0.1', 30001).get('players', {})))", __dirname], { timeout: 15000 }).toString().trim();
    } catch (e) {
      s.ping = "ping error: " + e.message;
    }
    c.pingCountsNetwork = /"online": 2\b/.test(s.ping);
    c.pingNamesNetwork = /Ben/.test(s.ping) && /Ana/.test(s.ping) && /2 online/.test(s.ping);
    s.waitingOnLobby = r1("phuwmc parse waiting=%minigame_party_waiting% status=%minigame_party_status%");
    c.waitingOnLobby = /waiting=1/.test(s.waitingOnLobby);

    // A rank set on the lobby reaches the game server; coins given on the game server show on the lobby.
    r1("rank set Ana patron");
    await sleep(4000);
    s.rankOn2 = r2("rank view Ana");
    c.rankOn2 = /atron/.test(s.rankOn2);
    r2("givecoins Ana 30");
    await sleep(1500);
    s.coinsOn1 = r1("coins Ana");
    c.coinsOn1 = /\b30\b|\b4[0-9]\b/.test(s.coinsOn1);

    // Join, welcome and leave lines are for the whole network: Dan joins the lobby, Ana on the game server sees it.
    const dan = await join("Dan");
    bots.push(dan);
    c.joinAcross = await waitFor(() => heard("Ana", /\[\+\].*Dan/), 8000);
    c.welcomeAcross = await waitFor(() => heard("Ana", /Dan has joined for the first time/), 8000);
    // /rank is not for players on the default rank; a ranked player (Ana, patron) can use it.
    dan.chat("/rank list");
    c.guestNoRank = await waitFor(() => heard("Dan", /don't have permission/), 6000);
    const anaBefore = result.chat.Ana.length;
    ana.chat("/rank list");
    await sleep(2500);
    const anaNew = result.chat.Ana.slice(anaBefore);
    s.rankList = anaNew.join(" | ").slice(0, 300);
    c.rankedMayRank = anaNew.length > 0 && !anaNew.some((m) => /don't have permission/.test(m));
    // Dan moves to the game server: no second join line, no second welcome. Then he leaves the network from there.
    const danBefore = result.chat.Dan.length;
    dan.chat("/server nano2");
    await waitFor(() => /Dan/.test(r2("list")), 15000);
    await sleep(4000);
    const count = (name, re) => result.chat[name].filter((m) => re.test(m)).length;
    s.danLines = "Ana join " + count("Ana", /\[\+\].*Dan/) + " welcome " + count("Ana", /Dan has joined for the first time/)
      + "; Ben welcome " + count("Ben", /Dan has joined for the first time/) + " left " + count("Ben", /\[-\].*Dan/);
    c.welcomeOnce = count("Ana", /\[\+\].*Dan/) === 1 && count("Ana", /Dan has joined for the first time/) === 1
      && count("Ben", /Dan has joined for the first time/) === 1 && count("Ben", /\[-\].*Dan/) === 0;
    dan.chat("/server nano1");
    await waitFor(() => /Dan/.test(r1("list")), 15000);
    await sleep(4000);
    const danNew = result.chat.Dan.slice(danBefore);
    s.danGreeted = danNew.join(" | ").slice(0, 400);
    c.noGreetingMoving = !danNew.some((m) => /Welcome back|players online/.test(m)) && count("Ana", /\[\+\].*Dan/) === 1 && count("Ben", /\[[+-]\].*Dan/) <= 1;
    dan.quit();
    c.leftAcross = await waitFor(() => heard("Ben", /\[-\].*Dan/) && heard("Ana", /\[-\].*Dan/), 12000);
    await sleep(1500);
    c.leftOnce = count("Ben", /\[-\].*Dan/) === 1 && count("Ana", /\[-\].*Dan/) === 1;

    // /tp to a player on the other server: Ben (an operator on the lobby) ends up next to Ana on the game server.
    r1("op Ben");
    await sleep(1500);
    ben.chat("/tp Ana");
    c.tpGoing = await waitFor(() => heard("Ben", /Teleporting to Ana on/), 6000);
    c.tpArrived = await waitFor(() => /Ben/.test(r2("list")), 15000);
    await sleep(4000);
    s.tpNear = r2("execute at Ana if entity @a[name=Ben,distance=..3]");
    c.tpNear = /Test passed/.test(s.tpNear);
    ben.chat("/lobby");
    await waitFor(() => /Ben/.test(r1("list")), 15000);
    await sleep(4500);

    // Staff chat and reports reach staff on the other server, and only staff.
    ben.chat("/sc not-for-ana");
    await waitFor(() => heard("Ben", /STAFF .*Ben.*not-for-ana/), 6000);
    await sleep(3000);
    r2("op Ana");
    await sleep(1500);
    ben.chat("/sc hello-staff");
    const toAna = await waitFor(() => heard("Ana", /STAFF .*Ben.*hello-staff/), 8000);
    ana.chat("/sc hello-back");
    c.staffChat = toAna && await waitFor(() => heard("Ben", /STAFF .*Ana.*hello-back/), 8000) && !heard("Ana", /not-for-ana/);
    const rex = await join("Rex");
    bots.push(rex);
    await sleep(3000);
    rex.chat("/report Ben cross-server report");
    c.reportAcross = await waitFor(() => heard("Ana", /REPORT.*Rex.*Ben.*cross-server report/), 10000) && !heard("Rex", /REPORT|STAFF/);
    rex.quit();
    r2("deop Ana");
    await sleep(6000);

    // The moderation menu's Online list has the players of the other server too (counted with Ana there, and again after she is gone).
    const heads = async () => {
      try {
        ben.chat("/mod");
        await waitFor(() => !!ben.currentWindow, 10000);
        const main = ben.currentWindow;
        if (!main) return -1;
        await Promise.race([ben.clickWindow(12, 0, 0), sleep(4000)]);
        // The list is another window than the menu it was opened from; count it once its items have stopped arriving.
        await waitFor(() => ben.currentWindow && ben.currentWindow.id !== main.id, 10000);
        const w = ben.currentWindow;
        if (!w || w.id === main.id) return -2;
        const count = () => w.slots.filter((it, i) => it && it.name === "player_head" && i < w.inventoryStart).length;
        let n = -1;
        for (let same = 0, i = 0; same < 3 && i < 20; i++) {
          await sleep(500);
          const now = count();
          same = now === n && now > 0 ? same + 1 : 0;
          n = now;
        }
        ben.closeWindow(w);
        await sleep(500);
        return n;
      } catch (e) {
        result.errors.push("mod menu: " + e.message);
        return -3;
      }
    };
    // A click now and then gets lost between two menus: then once more.
    const headsSurely = async () => { let n = await heads(); for (let i = 0; i < 2 && n < 0; i++) { try { if (ben.currentWindow) ben.closeWindow(ben.currentWindow); } catch (e) { /* closed */ } await sleep(1000); n = await heads(); } return n; };
    s.modHeadsWith = await headsSurely();

    // A kick from the lobby's console reaches Ana, who is on the game server, and takes her off the network (not onto the lobby).
    s.kick = r1("kick Ana network test");
    c.kickAcross = await waitFor(() => !/Ana/.test(r2("list")), 10000);
    s.listAfterKick = r2("list");
    c.kickDisconnects = await waitFor(() => !!ana.ended || !!ana.kickedWith, 8000) && !/Ana/.test(r1("list"));
    s.anaKick = (ana.kickedWith || ana.ended || "").slice(0, 300);
    await sleep(4500);
    s.modHeadsWithout = await headsSurely();
    c.modMenuNetwork = s.modHeadsWithout >= 1 && s.modHeadsWith === s.modHeadsWithout + 1;

    // Cara's rank was put straight into the database after both servers started: her login reads it.
    const cara = await join("Cara");
    bots.push(cara);
    await sleep(3000);
    s.rankAtLogin = r1("rank view Cara");
    c.rankAtLogin = /atron/.test(s.rankAtLogin);

    // Banish from the game server's console: Cara, on the lobby, is removed and back on the lowest rank.
    await sleep(2000);
    s.banish = r2("banish Cara network test");
    s.banishConfirm = r2("banish confirm");
    c.banishAcross = await waitFor(() => !!cara.kickedWith || !!cara.ended, 12000);
    s.caraKick = (cara.kickedWith || cara.ended || "").slice(0, 300);
    await sleep(2000);
    s.rankAfterBanish = r1("rank view Cara");
    c.banishRank = /guest/i.test(s.rankAfterBanish) && !/atron/.test(s.rankAfterBanish);

    // A ban from the game server's console kicks Ben off the lobby.
    s.ban = r2("ban Ben 1d network test");
    c.benKicked = await waitFor(() => !!ben.kickedWith || !!ben.ended, 10000);
    s.benKickReason = ben.kickedWith || ben.ended || "";
    // /game test: one game alone, started after a few seconds, counting for nothing.
    const tess = await join("Tess");
    bots.push(tess);
    await sleep(2000);
    tess.chat("/server nano2");
    await waitFor(() => /Tess/.test(r2("list")), 15000);
    r2("op Tess");
    await sleep(1500);
    tess.physicsEnabled = true; // she has to stand in the arena, or the server kicks her for flying
    tess.chat("/game test pillars");
    c.testLobby = await waitFor(() => heard("Tess", /Test game: it starts in/), 8000);
    await sleep(16000);
    s.testStatus = r2("minigames list");
    r2("kill Tess");
    c.testEnded = await waitFor(() => heard("Tess", /That was a test game: nothing was counted/), 15000);
    r2("deop Tess");
    // Maintenance mode, switched on from the lobby: the game server knows, and a player who joins is told why and sent off.
    r1("maintenance on Back at six");
    await sleep(3500);
    s.maintenanceOnGames = r2("maintenance");
    const mona = await join("Mona");
    bots.push(mona);
    c.maintenanceKicks = await waitFor(() => /Back at six/.test(mona.kickedWith || ""), 12000);
    s.monaKick = mona.kickedWith || mona.ended || "";
    r2("maintenance off");
    await sleep(3500);
    s.maintenanceOffLobby = r1("maintenance");
    c.maintenanceShared = /ON/.test(s.maintenanceOnGames) && /Back at six/.test(s.maintenanceOnGames) && /off/.test(s.maintenanceOffLobby);
  } catch (e) {
    result.errors.push("script: " + (e.stack || e));
  }
  try { fs.writeFileSync(OUT, JSON.stringify(result, null, 2)); } catch (e) { /* the shell reports it */ }
  for (const b of bots) { try { b.quit(); } catch (e) { /* gone */ } }
  setTimeout(() => process.exit(0), 500);
})();
