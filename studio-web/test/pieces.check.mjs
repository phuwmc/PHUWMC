// Changing text by its pieces: only what has to change does, and the rest stays as it was written.
import assert from "node:assert/strict";
import fs from "node:fs";
import { parse } from "yaml";
import { dress, has, insert, move, pieces, plain, quote, remove, setLook, setWords, split, tagOn } from "../src/lib/pieces.ts";

const COLOURS = "black dark_blue dark_green dark_aqua dark_red dark_purple gold gray grey dark_gray dark_grey blue green aqua red light_purple yellow white primary accent highlight success error info muted".split(" ");
const wraps = (n) => (/^#[0-9a-f]{6}$/.test(n) || COLOURS.includes(n) || /^(c|colou?r)$/.test(n) ? "colour" : /^(gradient|brand|prestige|rainbow|transition)$/.test(n) ? "fade" : /^!?(bold|b|italic|i|em|underlined|u|strikethrough|st|obfuscated|obf)$/.test(n) ? "look" : /^(click|hover|insert|insertion|font|shadow|!shadow)$/.test(n) ? "other" : null);
const d = (t, lines) => pieces(t, wraps, lines), at = (t, i, lines) => { const x = d(t, lines); return [x, x.pieces[i]]; };
const said = (t) => d(t).pieces.map((p) => `${p.kind}:${p.text}`);

const LEVEL = "<primary><bold>LEVEL UP!</bold></primary> <gray>Next one in <white><xp></white> XP.";
assert.deepEqual(said(LEVEL), ["text:LEVEL UP!", "text: ", "text:Next one in ", "word:xp", "text: XP."]);
assert.deepEqual(said("You have %coins% <coin>\nnow \\<here>"), ["text:You have ", "value:%coins%", "text: ", "picture:<coin>", "break:\n", "text:now <here>"]);
assert.deepEqual(said("5 < 6 and 100% <3 </player>"), ["text:5 < 6 and 100% <3 </player>"]);

// Colours: the tag that is only for it is swapped; otherwise only these words get one of their own.
assert.equal(dress(...at(LEVEL, 0), "colour", "#4FC3F7").text, "<#4FC3F7><bold>LEVEL UP!</bold></#4FC3F7> <gray>Next one in <white><xp></white> XP.");
assert.equal(dress(...at(LEVEL, 3), "colour", "gold").text, LEVEL.replace("<white><xp></white>", "<gold><xp></gold>"));
assert.equal(dress(...at(LEVEL, 2), "colour", "gold").text, LEVEL.replace("Next one in ", "<gold>Next one in </gold>"));
assert.equal(dress(...at("<gray>Hello", 0), "colour", "gradient:#FFAA00:#FF5555").text, "<gradient:#FFAA00:#FF5555>Hello");
assert.equal(dress(...at("<color:red>Hi</color>", 0), "colour", "gold").text, "<gold>Hi</gold>");
assert.equal(dress(...at("Hello there", 0), "colour", "red", [6, 11]).text, "Hello <red>there</red>");
assert.equal(dress(...at("<white>x</white>", 0), "colour", "").text, "x");
// Bold on and off, also inside something bold.
assert.equal(setLook(...at(LEVEL, 0), "bold", false, wraps).text, "<primary>LEVEL UP!</primary> <gray>Next one in <white><xp></white> XP.");
assert.equal(setLook(...at("<bold>a <red>b</red></bold>", 1), "bold", false, wraps).text, "<bold>a <red><!bold>b</!bold></red></bold>");
assert.equal(setLook(...at("<bold>a <red><!bold>b</!bold></red></bold>", 1), "bold", true, wraps).text, "<bold>a <red>b</red></bold>");
assert.equal(setLook(...at("<b>a</b>", 0), "bold", false, wraps).text, "a");
// Words, order, taking out, adding.
assert.equal(setWords(...at(LEVEL, 0), "a <b> \\").text, LEVEL.replace("LEVEL UP!", "a \\<b> \\\\"));
assert.equal(remove(...at(LEVEL, 0)).text, LEVEL.slice(LEVEL.indexOf(" <gray>")));
assert.equal(move(...at(LEVEL, 3), -1).text, LEVEL.replace("Next one in <white><xp></white>", "<white><xp></white>Next one in "));
assert.equal(move(...at("<red>a<blue>b", 0), 1).text, "<red><blue>b</blue>a");
assert.equal(move(...at("<red>a</red>", 0), 1), null); assert.equal(move(...at("<red>a b</red><blue>c", 1), -1).text, "<blue>c</blue><red>a b</red>");
assert.equal(insert(...at("<red>a", 0), "b").text, "<red>a</red>b"); assert.equal(insert(d(""), undefined, "b").text, "b");
assert.deepEqual(split("click:run_command:'/a \\'b\\''"), ["click", "run_command", "/a 'b'"]); assert.deepEqual(split("hover:show_text:" + quote("it's \\ 'x'")).at(-1), "it's \\ 'x'");
assert.equal(d("<red>a\nb", true).pieces[2].on.length, 0); assert.equal(d("<red>a\nb").pieces[2].on.length, 1);

// Every text the plugin ships: the pieces cover it, and each change does what it says to that piece and to no other.
const R = new URL("../../src/main/resources/", import.meta.url).pathname;
const styled = (x, p) => ({ colour: tagOn(x, p, "colour")?.name, bold: has(x, p, "bold"), italic: has(x, p, "italic"), underlined: has(x, p, "underlined") });
// Two pieces that stand side by side and look the same become one, so each letter is compared.
const letters = (x, over = new Map()) => x.pieces.flatMap((p) => { const s = JSON.stringify({ ...styled(x, p), ...over.get(p) }); return (p.kind === "text" ? [...p.text] : [p.src]).map((c) => c + s); });
const found = (x, c) => x.pieces.find((p) => p.start <= c.at && p.end > c.at);
let texts = 0, n = 0;
const check = (t) => {
  if (typeof t !== "string") { if (t && typeof t === "object") Object.values(t).forEach(check); return; }
  if (!/[<%]/.test(t)) return;
  const x = d(t); texts++;
  const used = [...x.pieces.map((p) => [p.start, p.end]), ...x.tags.flatMap((g) => [[g.start, g.openEnd], ...(g.closed ? [[g.closeStart, g.end]] : [])])].sort((a, b) => a[0] - b[0]);
  let to = 0; for (const [a, b] of used) { assert.ok(a >= to, t); assert.match(t.slice(to, a), /^(<\/?[^<>]+>)*$/, t); to = b; }
  x.pieces.forEach((p) => {
    if (p.kind === "break") return;
    const c = dress(x, p, "colour", "#123456"), y = d(c.text);
    assert.equal(found(y, c).start, c.at, t); assert.deepEqual(letters(y), letters(x, new Map([[p, { colour: "#123456" }]])), t);
    for (const on of [true, false]) { const b = setLook(x, p, "bold", on, wraps), z = d(b.text); assert.equal(has(z, found(z, b), "bold"), on, t); assert.ok(z.text.startsWith(p.src, b.at), t); assert.deepEqual(letters(z), letters(x, new Map([[p, { bold: on }]])), t); }
    if (p.kind === "text") { const w = setWords(x, p, "Hey <you>"); assert.equal(found(d(w.text), w).text, "Hey <you>", t); }
    const m = move(x, p, 1);
    if (m) { const z = d(m.text); assert.deepEqual(letters(z).sort(), letters(x).sort(), t); assert.ok(z.text.startsWith(p.src, m.at), t); }
    n++;
  });
};
for (const f of [...fs.readdirSync(R), ...fs.readdirSync(R + "games").map((g) => "games/" + g)].filter((f) => f.endsWith(".yml"))) check(parse(fs.readFileSync(R + f, "utf8")));
console.log("pieces: right", { texts, n }); assert.ok(texts > 1500);
