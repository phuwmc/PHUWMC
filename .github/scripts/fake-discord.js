// A stand-in for Discord with its rules, for the bot's test: the token, the intents, the role order, webhooks and unknown messages.
// Usage: node fake-discord.js <port>. /control/state shows what the bot did; /control/emit and /control/set play the people in it.
const http = require("http");
const { WebSocketServer } = require("ws");
const PORT = Number(process.argv[2] || 8096);
const TOKEN = "ci-bot-token", GUILD = "100000000000000001", BOT = "200000000000000001", APP = "300000000000000001";
let next = 500000000000000000n;
const id = () => String(next++);
const S = {
  contentAllowed: false, membersAllowed: false, intents: 0, identifies: 0, commands: [], posts: [], replies: [], reactions: [], problems: [],
  channels: [["400000000000000001", "general"], ["400000000000000002", "ingame-chat"], ["400000000000000003", "topwins"], ["400000000000000004", "staff-log"]].map(([cid, name], i) => ({ id: cid, name, type: 0, position: i })),
  roles: [
    { id: GUILD, name: "@everyone", position: 0, permissions: "104324673", managed: false, color: 0 },
    { id: "600000000000000001", name: "Guest", position: 1, permissions: "0", managed: false, color: 0 },
    { id: "600000000000000002", name: "Staff", position: 2, permissions: "0", managed: false, color: 0 },
    { id: "600000000000000003", name: "Mod", position: 3, permissions: String(1 << 13), managed: false, color: 0 },
    { id: "600000000000000004", name: "Nano Bot", position: 4, permissions: "805506112", managed: true, color: 0 },
    { id: "600000000000000005", name: "Admin", position: 5, permissions: "8", managed: false, color: 0 },
  ],
  members: {
    [BOT]: { user: { id: BOT, username: "Nano Bot", bot: true }, roles: ["600000000000000004"] },
    "700000000000000001": { user: { id: "700000000000000001", username: "nora_d", global_name: "Nora on Discord" }, nick: null, roles: ["600000000000000002"] },
    "700000000000000002": { user: { id: "700000000000000002", username: "stranger" }, nick: "Stranger §c<red>", roles: [] },
  },
  private: [], shy: [], webhooks: [], threads: [], events: [],
};
let socket = null, seq = 0;
const emit = (t, d) => socket && socket.send(JSON.stringify({ op: 0, t, s: ++seq, d }));
const rolePos = (rid) => S.roles.find((r) => r.id === rid)?.position ?? 99;
const botTop = () => Math.max(...S.members[BOT].roles.map(rolePos));
const check = (m) => { if (JSON.stringify(m).length > 6000 || (m.content || "").length > 2000) S.problems.push("too long"); if (!m.allowed_mentions) S.problems.push("mentions not limited: " + JSON.stringify(m)); if (!m.content && !m.embeds) S.problems.push("empty message"); };

const server = http.createServer((q, r) => {
  const chunks = [];
  q.on("data", (x) => chunks.push(x)).on("end", () => {
    // A message with a file comes in parts: the message first, then the file.
    const parts = /^multipart\/form-data; boundary=(\S+)$/.exec(q.headers["content-type"] || ""), bytes = Buffer.concat(chunks);
    let body, file;
    if (parts) {
      const [, message, picture] = bytes.toString("latin1").split("--" + parts[1]), cut = (p) => p.slice(p.indexOf("\r\n\r\n") + 4, -2);
      body = JSON.parse(Buffer.from(cut(message), "latin1").toString("utf8"));
      file = Buffer.from(cut(picture), "latin1").toString("base64");
      if (!/name="payload_json"/.test(message) || !/name="files\[0\]"; filename="[\w.]+"/.test(picture) || !bytes.toString("latin1").endsWith("--" + parts[1] + "--\r\n")) S.problems.push("a wrong form");
    } else body = bytes.length ? JSON.parse(bytes.toString("utf8")) : undefined;
    const url = decodeURIComponent(q.url), m = q.method;
    const send = (status, x) => { r.writeHead(status, { "Content-Type": "application/json" }); r.end(x === undefined ? "" : JSON.stringify(x)); };
    if (url === "/control/state") return send(200, { ...S, connected: !!socket });
    if (url === "/control/emit") { emit(body.t, body.d); return send(200, {}); }
    if (url === "/control/set") { Object.assign(S, body); return send(200, {}); }
    if (url === "/control/drop") { socket?.close(4000); return send(200, {}); }
    const p = url.replace(/^\/api/, "");
    let x;
    if ((x = /^\/webhooks\/(\d+)\/(\w+)$/.exec(p)) && m === "POST") {
      const h = S.webhooks.find((w) => w.id === x[1] && w.token === x[2]);
      if (!h) return send(404, { message: "Unknown Webhook" });
      if (/discord|clyde/i.test(body.username)) return send(400, { message: "Username cannot contain that" });
      check(body);
      S.posts.push({ id: id(), channel: h.channel_id, webhook: true, at: Date.now(), ...body });
      return send(204);
    }
    if ((x = /^\/interactions\/(\d+)\/(\w+)\/callback$/.exec(p))) {
      if (body.type === 4) check(body.data);
      if (body.type === 9 && (body.data.title.length > 45 || body.data.components.length > 5 || body.data.components.some((o) => (o.type === 18 ? o.label.length > 45 || (o.description || "").length > 100 || o.component.type !== 4 : o.components[0].label.length > 45)))) S.problems.push("a wrong form in Discord"); S.replies.push({ to: x[2], type: body.type, ...body.data }); return send(204); }
    if ((x = /^\/webhooks\/(\d+)\/(\w+)\/messages\/@original$/.exec(p)) && m === "PATCH") { S.replies.push({ to: x[2], late: true, ...body, file }); return send(204); }
    if (q.headers.authorization !== "Bot " + TOKEN) return send(401, { message: "401: Unauthorized" });
    if (p === "/applications/@me") return send(200, { id: APP, flags: (S.contentAllowed ? 1 << 19 : 0) | (S.membersAllowed ? 1 << 15 : 0) });
    if (p === "/users/@me/channels") {
      if (S.shy.includes(body.recipient_id)) return send(403, { message: "Cannot send messages to this user" });
      if (!S.channels.some((o) => o.id === "9" + body.recipient_id)) S.private.push("9" + body.recipient_id);
      return send(200, { id: "9" + body.recipient_id });
    }
    if (p === "/gateway/bot") return send(200, { url: "ws://127.0.0.1:" + PORT });
    if (p === "/users/@me/guilds") return send(200, [{ id: GUILD, name: "Nano Games" }]);
    if (p === `/guilds/${GUILD}/channels`) return send(200, [...S.channels, { id: "499", name: "Voice", type: 2, position: 9 }]);
    if (p === `/guilds/${GUILD}/roles` && m === "GET") return send(200, S.roles);
    if (p === `/guilds/${GUILD}/roles`) {
      // A new role comes in just above @everyone.
      S.roles.forEach((o) => { if (o.position > 0) o.position++; });
      const role = { id: id(), managed: false, position: 1, ...body };
      S.roles.push(role);
      return send(200, role);
    }
    if ((x = new RegExp(`^/guilds/${GUILD}/members\\?limit=1000&after=(\\d+)$`).exec(p))) return S.membersAllowed ? send(200, Object.values(S.members).filter((o) => BigInt(o.user.id) > BigInt(x[1]))) : send(403, { message: "Missing Access" });
    if ((x = new RegExp(`^/guilds/${GUILD}/members/(\\d+)$`).exec(p))) return S.members[x[1]] ? send(200, S.members[x[1]]) : send(404, { message: "Unknown Member" });
    if ((x = new RegExp(`^/guilds/${GUILD}/members/(\\d+)/roles/(\\d+)$`).exec(p))) {
      const who = S.members[x[1]];
      if (!who) return send(404, { message: "Unknown Member" });
      if (rolePos(x[2]) >= botTop()) return send(403, { message: "Missing Permissions" });
      who.roles = who.roles.filter((o) => o !== x[2]);
      if (m === "PUT") who.roles.push(x[2]);
      if (S.intents & 2) emit("GUILD_MEMBER_UPDATE", { guild_id: GUILD, ...who });
      return send(204);
    }
    if (p === `/applications/${APP}/guilds/${GUILD}/commands` && m === "PUT") { S.commands = body.map((o) => o.name); return send(200, body); }
    if ((x = /^\/channels\/(\d+)\/webhooks$/.exec(p))) {
      if (m === "GET") return send(200, S.webhooks.filter((w) => w.channel_id === x[1]));
      const h = { id: id(), token: "hook" + id(), channel_id: x[1], application_id: APP, name: body.name };
      S.webhooks.push(h);
      return send(200, h);
    }
    if ((x = /^\/channels\/(\d+)\/threads$/.exec(p)) && m === "POST") {
      if (body.type !== 12 || body.name.length > 100) S.problems.push("not a private thread");
      const t = { id: id(), parent: x[1], members: [], ...body };
      S.threads.push(t);
      return send(201, t);
    }
    if ((x = /^\/channels\/(\d+)\/thread-members\/(\d+)$/.exec(p)) && m === "PUT") { S.threads.find((t) => t.id === x[1]).members.push(x[2]); return send(204); }
    if ((x = /^\/channels\/(\d+)$/.exec(p)) && m === "PATCH") { const t = S.threads.find((o) => o.id === x[1]); if (!t) return send(404, { message: "Unknown Channel" }); Object.assign(t, body); return send(200, t); }
    if (p === `/guilds/${GUILD}/scheduled-events` && m === "POST") {
      const need = ["name", "privacy_level", "scheduled_start_time", "scheduled_end_time", "entity_type", "entity_metadata"].filter((k) => !body[k]);
      if (need.length || Date.parse(body.scheduled_start_time) < Date.now()) return send(400, { message: "Invalid Form Body " + need });
      const e = { id: id(), status: 1, user_count: 3, ...body };
      S.events.push(e);
      return send(200, e);
    }
    if ((x = new RegExp(`^/guilds/${GUILD}/scheduled-events/(\\d+)(\\?.*)?$`).exec(p))) {
      const e = S.events.find((o) => o.id === x[1]);
      if (!e) return send(404, { message: "Unknown Guild Scheduled Event" });
      if (m === "PATCH") {
        // Planned becomes on or cancelled; on becomes over. Nothing else.
        if (!({ 1: [2, 4], 2: [3] }[e.status] || []).includes(body.status)) return send(400, { message: "Invalid status" });
        e.status = body.status;
      }
      return send(200, e);
    }
    if ((x = /^\/channels\/(\d+)\/messages$/.exec(p)) && m === "POST") {
      if (!S.channels.some((c) => c.id === x[1]) && !S.private.includes(x[1]) && !S.threads.some((t) => t.id === x[1] && !t.locked)) return send(404, { message: "Unknown Channel" });
      check(body);
      const msg = { id: id(), channel: x[1], edits: 0, at: Date.now(), ...body };
      S.posts.push(msg);
      return send(200, { id: msg.id });
    }
    if ((x = /^\/channels\/(\d+)\/messages\/(\d+)$/.exec(p)) && (m === "PATCH" || m === "GET")) {
      const msg = S.posts.find((o) => o.id === x[2] && o.channel === x[1]);
      if (!msg) return send(404, { message: "Unknown Message" });
      if (m === "GET") return send(200, msg);
      Object.assign(msg, body, { edits: msg.edits + 1 });
      return send(200, { id: msg.id });
    }
    if ((x = /^\/channels\/(\d+)\/messages\/(\d+)\/reactions\/(.+)\/@me$/.exec(p)) && m === "PUT") { S.reactions.push({ message: x[2], emoji: x[3] }); return send(204); }
    S.problems.push("unknown request " + m + " " + p);
    send(404, { message: "404: Not Found" });
  });
});
new WebSocketServer({ server }).on("connection", (w) => {
  w.send(JSON.stringify({ op: 10, d: { heartbeat_interval: 3000 } }));
  let beat = Date.now();
  const late = setInterval(() => { if (Date.now() - beat > 9000) { S.problems.push("no heartbeat"); w.close(4009); } }, 1000);
  w.on("message", (raw) => {
    const m = JSON.parse(raw);
    if (m.op === 1) { beat = Date.now(); w.send(JSON.stringify({ op: 11 })); }
    if (m.op === 2) {
      S.identifies++;
      if (m.d.token !== TOKEN) return w.close(4004);
      if ((m.d.intents & (1 << 15) && !S.contentAllowed) || (m.d.intents & 2 && !S.membersAllowed)) return w.close(4014);
      S.intents = m.d.intents;
      socket = w;
      seq = 0;
      emit("READY", { user: { id: BOT, username: "Nano Bot" }, application: { id: APP }, guilds: [{ id: GUILD, unavailable: true }] });
    }
  });
  w.on("close", () => { clearInterval(late); if (socket === w) socket = null; });
});
server.listen(PORT, "127.0.0.1", () => console.log("Pretend Discord on " + PORT));
