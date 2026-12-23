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
async function api(path, body) {
  const r = await fetch(API + "/" + path, { method: body ? "POST" : "GET", headers: { Cookie: cookie, "X-Studio": "1" }, body: body && JSON.stringify(body) });
  return { status: r.status, ...(await r.json()) };
}
async function waitFor(fn, ms) { const until = Date.now() + ms; while (Date.now() < until) { if (await fn()) return true; await sleep(500); } return false; }
const out = { checks: {}, seen: {} };
const join = (name) => new Promise((resolve) => {
  const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: name, auth: "offline", version: "1.21.4" });
  bot.chatLines = [];
  bot.on("messagestr", (m) => bot.chatLines.push(plain(m)));
  bot.on("error", () => {});
  bot.on("kicked", (r) => { bot.kickedWith = typeof r === "string" ? r : JSON.stringify(r); });
  bot.on("end", () => { bot.ended = true; });
  bot.once("login", () => { bot.physicsEnabled = false; });
  bot.once("spawn", () => resolve(bot));
  setTimeout(() => resolve(bot), 25000);
});
(async () => {
  const c = out.checks, s = out.seen;
  try {
    const bot = await join("Nora");
    await sleep(5000);
    const found = (await api("players?q=nor")).players?.find((p) => p.name === "Nora");
    c.found = !!found && found.server === "nano1";
    const uuid = found?.uuid;
    s.before = r1("phuwmc parse Nora %coins% %rank_name%");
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
    s.chat = bot.chatLines.slice(-15);
    back.end();
  } catch (e) { out.error = String(e.stack || e); }
  fs.writeFileSync(OUT, JSON.stringify(out, null, 2));
  process.exit(0);
})();
