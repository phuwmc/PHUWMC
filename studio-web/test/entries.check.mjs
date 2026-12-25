// Adding and removing entries, and undoing one change, in every file PHUWMC ships. Run: npm test
import assert from "node:assert/strict"; import fs from "node:fs"; import { createRequire } from "node:module";
const { parse } = createRequire(import.meta.url)("yaml");
const { addEntry, removeEntry, setValue, differences, takeBack, readSettings } = await import("../src/lib/settings.ts");
const R = new URL("../../src/main/resources/", import.meta.url).pathname;
let n = 0, wide = 0;
const lines = (a, b) => { const x = a.split("\n"), y = b.split("\n"); let p = 0; while (p < x.length && x[p] === y[p]) p++; let q = 0; while (q < Math.min(x.length, y.length) - p && x.at(-1 - q) === y.at(-1 - q)) q++; return [x.length - p - q, y.length - p - q]; };
for (const f of fs.readdirSync(R).filter((f) => f.endsWith(".yml"))) {
  const t = fs.readFileSync(R + f, "utf8"), y = parse(t);
  for (const s of readSettings(t).filter((s) => s.kind === "group")) {
    const value = { name: "New: \"one\"", list: ["a", "# b"], on: true }, out = addEntry(t, s.path, "brand-new", value);
    const want = parse(t); want[s.key]["brand-new"] = value;
    assert.deepEqual(parse(out), want, f + " " + s.key); n++;
    if (lines(t, out)[0] > 0) { wide++; console.log("WIDE", f, s.key); }
    assert.deepEqual(parse(removeEntry(out, [s.key, "brand-new"])), y); assert.ok(lines(removeEntry(out, [s.key, "brand-new"]), t)[0] <= 1, f + " " + s.key);
  }
}
const c = fs.readFileSync(R + "cosmetics.yml", "utf8");
const tag = addEntry(c, ["tags", "earned"], "lunar", { group: "Seasonal", name: "Lunar" });
assert.equal(parse(tag).tags.earned.lunar.name, "Lunar"); assert.deepEqual(lines(c, tag), [0, 3]);
assert.equal(removeEntry(tag, ["tags", "earned", "lunar"]), c);
const one = setValue(c, ["tags", "most-at-once"], 3), two = setValue(one, ["tags", "earned", "og", "name"], "Early");
assert.deepEqual(differences(c, one).map((d) => [d.name, d.from, d.to]), [["Tags / Most at once", 2, 3]]);
assert.equal(takeBack(two, c, one), setValue(c, ["tags", "earned", "og", "name"], "Early")); assert.equal(takeBack(one, c, one), c);
assert.equal(takeBack(setValue(one, ["tags", "most-at-once"], 5), c, one), null);
const three = setValue(tag, ["tags", "most-at-once"], 4);
assert.equal(takeBack(three, c, tag), setValue(c, ["tags", "most-at-once"], 4)); assert.equal(parse(takeBack(setValue(c, ["tags", "most-at-once"], 4), tag, c)).tags.earned.lunar.name, "Lunar");
assert.equal(takeBack(setValue(tag, ["tags", "earned", "lunar", "name"], "x"), c, tag), null);
console.log("entries: right", { n, wide }); assert.ok(wide < 4);
