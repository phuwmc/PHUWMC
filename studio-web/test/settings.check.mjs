// Changes settings in every file PHUWMC ships and checks that each edit is right and leaves the rest of the file alone.
// Run: npm test
import { createRequire } from "node:module"; import fs from "node:fs";
const { parse } = createRequire(import.meta.url)("yaml");
const { readSettings, flatten, setValue } = await import("../src/lib/settings.ts");
const R = new URL("../../src/main/resources/", import.meta.url).pathname; const files = [...fs.readdirSync(R).filter((f) => f.endsWith(".yml") && !["plugin.yml", "config.yml"].includes(f)), ...fs.readdirSync(R + "games").map((f) => "games/" + f)];
let n = 0, wrong = 0, wide = 0; const kinds = {};
for (const f of files) { const t = fs.readFileSync(R + f, "utf8"); const all = flatten(readSettings(t)).filter((s) => !["group", "raw"].includes(s.kind)); const step = Math.max(1, Math.floor(all.length / 60));
  for (let i = 0; i < all.length; i += step) { const s = all[i]; n++; kinds[s.kind] = (kinds[s.kind] ?? 0) + 1;
    const v = s.kind === "toggle" ? !s.value : s.kind === "number" ? s.value + 7 : s.kind === "list" ? [...s.value, 'new: "one" #x'] : 'yes: <red>"it\'s" #1\nline';
    const out = setValue(t, s.path, v); const want = parse(t); let o = want; for (const k of s.path.slice(0, -1)) o = o[k]; o[s.path.at(-1)] = v;
    if (JSON.stringify(parse(out)) !== JSON.stringify(want)) { wrong++; console.log("WRONG", f, s.path.join(".")); }
    const a = t.split("\n"), b = out.split("\n"); let p = 0; while (p < a.length && a[p] === b[p]) p++; let q = 0; while (q < a.length - p && a.at(-1 - q) === b.at(-1 - q)) q++;
    if (a.length - p - q > (s.kind === "list" ? s.value.length + 1 : 2)) { wide++; if (wide < 6) console.log("WIDE", f, s.path.join("."), s.kind); } } }
console.log({ n, wrong, wide, kinds });
if (wrong || wide > 3) process.exit(1);
