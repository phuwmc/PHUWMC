// Searching in someone's own words finds the setting. Run: npm test
import assert from "node:assert/strict"; import fs from "node:fs";
const { index, search, goals } = await import("../src/lib/finder.ts");
const R = new URL("../../src/main/resources/", import.meta.url).pathname;
const files = [...fs.readdirSync(R).filter((f) => f.endsWith(".yml") && !["plugin.yml", "config.yml"].includes(f)), ...fs.readdirSync(R + "games").map((f) => "games/" + f)].map((path) => ({ path, text: fs.readFileSync(R + path, "utf8"), name: path.replace(/^games\/|\.yml$/g, "") }));
const all = index(files);
const finds = (q, re) => { const r = search(all, q); assert.ok(r.slice(0, 6).some((x) => re.test(decodeURIComponent(x.to))), q + "\n" + r.map((x) => x.to).join("\n")); };
finds("coins for winning", /minigames\/sumo/); finds("sumo knockback", /sumo\.yml\?knockback/); finds("how long do matches last in tag", /tag\.yml\?.*seconds/); finds("max homes", /homes\.yml/); finds("money for afk", /afk\.yml/); finds("primary colour", /branding\.yml\?colors\.primary/);
assert.equal(goals("make a new tag")[0].to, "tags"); assert.equal(goals("christmas theme")[0].to, "appearance/themes"); assert.ok(goals("coins for winning").some((g) => g.to === "minigames")); assert.equal(goals("undo")[0].to, "audit");
const t = performance.now(); search(all, "coins for winning"); console.log("finder: right", all.length, Math.round(performance.now() - t) + "ms");
