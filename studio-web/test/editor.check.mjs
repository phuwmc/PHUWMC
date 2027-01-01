// The moments, commands, menus, colours and text pages: what they read from the shipped files and what they write back.
import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { parse } from "yaml";
import { uses } from "../src/lib/colours.ts";
import { alike, ranksWith, readList, readManage, writeOwn, wrongName } from "../src/lib/commands.ts";
import { ACTIONS, freePlace, moveItem, places, readAction, slotsOf, writeAction } from "../src/lib/menus.ts";
import { changedFrom, now, put, putBack, putSounds, readMoments } from "../src/lib/moments.ts";
import { putValue } from "../src/lib/settings.ts";
import { comment, found, indent, lineOf, moveLines, outdent, partsOf, tidy } from "../src/lib/yaml-look.ts";

const R = new URL("../../src/main/resources/", import.meta.url), file = (f) => readFileSync(new URL(f, R), "utf8");
const comments = (t) => t.split("\n").filter((l) => /^\s*#/.test(l)).join("\n");

// ---- Moments ----
const ship = file("moments.yml"), all = readMoments(ship, ship), one = (t, k) => readMoments(t, ship).find((m) => m.key === k);
assert.ok(all.length > 190, `${all.length} moments`);
for (const m of all) { assert.ok(m.label && m.label !== m.id && m.areaName, `${m.key} says what it is`); assert.equal(changedFrom(m), false); }
let t = put(ship, one(ship, "sumo.win"), "stay", 6);
t = putSounds(t, one(t, "sumo.win"), [{ sound: "a.b", volume: 1, pitch: 1, delay: 0 }, { sound: "c.d", volume: 0.5, pitch: 2, delay: 10 }]);
let win = parse(t).sumo.win;
assert.deepEqual([win.stay, win.volume, win.sound[1]], [6, undefined, { sound: "c.d", volume: 0.5, pitch: 2, "delay-ticks": 10 }]);
assert.equal(comments(t), comments(ship), "no comment is lost");
t = putSounds(t, one(t, "sumo.win"), [{ sound: "e.f", volume: 2, pitch: 0.5, delay: 0 }]);
assert.deepEqual([parse(t).sumo.win.sound, parse(t).sumo.win.volume, parse(t).sumo.win.pitch], ["e.f", 2, 0.5]);
t = put(t, one(t, "sumo.win"), "particle", "heart");
assert.deepEqual(parse(putBack(t, one(t, "sumo.win"))), parse(ship), "back to usual is as shipped");
// A file that only has what the owner wrote: the rest comes from the shipped one, but not the pitch of another sound.
const few = "sumo:\n  win:\n    sound: x.y\n";
assert.equal(now(one(few, "sumo.win")).pitch, undefined); assert.equal(now(one(few, "sumo.win")).title, parse(ship).sumo.win.title);
assert.equal(parse(put(few, one(few, "ctw.kill"), "pitch", 0.7)).ctw.kill.pitch, 0.7);

// ---- Commands ----
const list = readList("casino||a.b|casino|Slots;game|games,mg|c.d+|minigames|Play|now;lobby||||Back");
assert.deepEqual(list[1], { name: "game", aliases: ["games", "mg"], permission: "c.d", open: true, module: "minigames", about: "Play|now" });
const m = readManage(parse("manage: {turned-off: [/Casino], other-names: {game: play}, own: {store: {does: message, message: hi}, odd: {does: console}}}"));
assert.deepEqual([m.off, m.names, m.own[0].message, m.own[1].does], [["casino"], { game: ["play"] }, ["hi"], "message"]);
assert.ok(wrongName("/GAME", list, m) && wrongName("mg", list, m) && wrongName("play", list, m) && wrongName("store", list, m) && wrongName("a b", list, m)); assert.equal(wrongName("/fun", list, m), "");
assert.deepEqual(Object.keys(writeOwn({ ...m.own[0], does: "menu", menu: "main" })), ["about", "does", "menu", "for", "enabled"]);
assert.deepEqual(alike("game", list), []); assert.deepEqual(readManage(parse(file("commands.yml"))), { off: [], names: {}, own: [] });
const ranks = parse(file("ranks.yml"));
assert.equal(ranksWith(ranks, ""), null); assert.equal(ranksWith(ranks, "some.thing", true), null); assert.ok(ranksWith(ranks, "phuwmc.moderation.gui").length > 0);

// ---- Menus ----
const menus = file("menus.yml"), main = parse(menus).menus.main;
let moved = moveItem(menus, "main", main, "play", 13, 31);
assert.equal(parse(moved).menus.main.items.play.slot, 31); assert.equal(moved.split("\n").filter((l, i) => l !== menus.split("\n")[i]).length, 1, "one line is another");
moved = parse(moveItem(menus, "main", main, "games", 19, 25)).menus.main;
assert.deepEqual([moved.items.games.slot, moved.items.settings.slot], [25, 19], "two change places");
const switches = parse(moveItem(menus, "settings", parse(menus).menus.settings, "sidebar-on", 19, 20)).menus.settings.items;
assert.deepEqual(["sidebar-on", "sidebar-off", "bossbar-on", "bossbar-off"].map((k) => switches[k].slot), [20, 20, 19, 19], "ON and OFF move together");
const wide = { items: { glass: { slots: ["0-2", 5] }, a: { slot: 8 } } };
assert.deepEqual(slotsOf(wide.items.glass), [0, 1, 2, 5]);
assert.deepEqual(parse(moveItem("menus:\n  x:\n    items:\n      glass:\n        slots: [0-2, 5]\n      a:\n        slot: 8\n", "x", wide, "glass", 1, 8)).menus.x.items, { glass: { slots: [0, 2, 5, 8] }, a: { slot: 1 } });
assert.ok(!places(main).has(freePlace(main, 5)));
for (const menu of Object.values(parse(menus).menus)) for (const i of Object.values(menu.items ?? {})) for (const c of [i.click ?? []].flat()) { assert.ok(ACTIONS.some((a) => a[0] === readAction(c)[0]), c); assert.equal(writeAction(readAction(c)), c); }

// ---- Colours ----
const files = readdirSync(R).filter((f) => f.endsWith(".yml") && f !== "plugin.yml").map((f) => ({ path: f, text: file(f), name: f }));
const used = uses(files, ["primary", "accent", "brand", "primary-dark"]);
assert.ok(used.get("primary").length > 50 && used.get("brand").length > 3);
assert.ok(uses([{ path: "messages.yml", name: "M", text: "a: {text: '<gradient:primary:#ab12cd>x'}\n" }], ["primary"]).get("#AB12CD")[0].to === "communication/messages/a");
assert.equal(uses([{ path: "x.yml", name: "X", text: "a: '<primary_dark>x</primary_dark>'\n" }], ["primary-dark"]).get("primary-dark").length, 1);

// ---- Files as text ----
for (const f of files) for (const l of f.text.split("\n")) assert.equal(partsOf(l).map((p) => p[1]).join(""), l, "every letter is still there");
assert.deepEqual(partsOf("  on: true # yes").map((p) => p[0]), ["mark", "key", "mark", "", "value", "comment"]);
assert.deepEqual(found("aAa b", "aa"), [0]); assert.equal(lineOf("a\nb\nc", 4), 2);
const does = (how, text, a, b = a) => { const e = how(text, a, b); return e ? [text.slice(0, e.from) + e.text + text.slice(e.to), e.select] : null; };
assert.deepEqual(does(indent, "a\nb\nc", 0, 3), ["  a\n  b\nc", [0, 7]]); assert.deepEqual(does(outdent, "  a\n b", 0, 6), ["a\nb", [0, 3]]); assert.equal(does(outdent, "a", 0), null);
assert.deepEqual(does(comment, "  a: 1\n    b: 2", 0, 15), ["  # a: 1\n  #   b: 2", [0, 19]]); assert.equal(does(comment, "  # a: 1\n  #   b: 2", 0, 19)[0], "  a: 1\n    b: 2");
assert.deepEqual(does((t, a, b) => moveLines(t, a, b, -1), "a\nb\nc", 2), ["b\na\nc", [0, 0]]); assert.deepEqual(does((t, a, b) => moveLines(t, a, b, 1), "a\nb\nc", 2), ["a\nc\nb", [4, 4]]); assert.deepEqual(does((t, a, b) => moveLines(t, a, b, 0), "a\nb", 0), ["a\na\nb", [2, 2]]);
assert.equal(tidy("a:  \n\tb: 1\t\n\n\n"), "a:\n  b: 1\n"); assert.equal(tidy('a: |\n  x  \n  y\n'), 'a: |\n  x  \n  y\n', "spaces that mean something stay");
for (const f of files) assert.deepEqual(parse(tidy(f.text)), parse(f.text));
assert.equal(putValue("a:\n  b: 1\n", ["a", "c"], 2), "a:\n  b: 1\n  c: 2\n"); assert.equal(putValue("a:\n  b: 1\n  c: 2\n", ["a", "b"], undefined), "a:\n  c: 2\n");
console.log(`editor: ${all.length} moments, ${used.get("primary").length} uses of primary`);
