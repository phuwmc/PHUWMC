// Resource pack delivery, as a real game client sees it. Usage: node pack-bot.js <out.json> <dir to save the download>
// "Packer" joins, receives the server's resource pack request, downloads exactly that link, and
// reports it loaded. "Failer" joins and reports a failed download, which must get it kicked
// (required: true) with a hint in the console. The shell script then checks the file.
const mineflayer = require("mineflayer");
const fs = require("fs");
const path = require("path");
const crypto = require("crypto");
const net = require("net");

const OUT = process.argv[2];
const DIR = process.argv[3];
const result = { errors: [], packer: {}, failer: {} };
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

function rcon(command) {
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
    setTimeout(() => done(null), 8000);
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

/** Joins and answers the pack request with the given statuses (0 loaded, 2 failed download, 3 accepted, 4 downloaded). */
function join(name, record, answer) {
  return new Promise((resolve) => {
    const bot = mineflayer.createBot({ host: "127.0.0.1", port: 25565, username: name, auth: "offline",
      version: process.env.BOT_VERSION || "1.21.4", hideErrors: false });
    bot.once("login", () => { bot.physicsEnabled = false; });
    const write = bot._client.write.bind(bot._client);
    bot._client.write = (n, data) => {
      if (n === "position" || n === "position_look" || n === "look" || n === "flying") return;
      write(n, data);
    };
    bot._client.on("add_resource_pack", async (p) => {
      record.request = { uuid: p.uuid, url: p.url, hash: p.hash, forced: p.forced };
      try {
        await answer(bot, p);
      } catch (e) {
        result.errors.push(name + ": " + (e && e.stack || e));
      }
    });
    bot.on("kicked", (reason) => { record.kicked = typeof reason === "string" ? reason : JSON.stringify(reason); });
    bot.on("error", (e) => result.errors.push(name + " error: " + e.message));
    bot.once("spawn", () => resolve(bot));
    setTimeout(() => resolve(bot), 20000);
  });
}

const status = (bot, uuid, code) => bot._client.write("resource_pack_receive", { uuid, result: code });

(async () => {
  try {
    // The owner's pack was just put in place: reload so it is served.
    result.reload = await rcon("resourcepack reload");
    await sleep(2000);

    const packer = await join("Packer", result.packer, async (bot, p) => {
      status(bot, p.uuid, 3); // accepted
      const res = await fetch(p.url);
      const body = Buffer.from(await res.arrayBuffer());
      result.packer.http = res.status;
      result.packer.contentType = res.headers.get("content-type");
      result.packer.bytes = body.length;
      result.packer.sha1 = crypto.createHash("sha1").update(body).digest("hex");
      fs.writeFileSync(path.join(DIR, "downloaded-pack.zip"), body);
      status(bot, p.uuid, 4); // downloaded
      status(bot, p.uuid, 0); // successfully loaded
    });
    await sleep(6000);
    result.check = await rcon("resourcepack check Packer");
    await sleep(3000);
    packer.quit();
    await sleep(1500);

    const failer = await join("Failer", result.failer, async (bot, p) => {
      status(bot, p.uuid, 3);
      status(bot, p.uuid, 2); // failed download
    });
    await sleep(6000);
    try { failer.quit(); } catch (e) { }
  } catch (e) {
    result.errors.push("run: " + (e && e.stack || e));
  }
  fs.writeFileSync(OUT, JSON.stringify(result, null, 2));
  process.exit(0);
})();
