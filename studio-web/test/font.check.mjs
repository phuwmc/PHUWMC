// The font made of Minecraft's letters: sound as a file, every letter as wide as in the game, and the same shape.
import assert from "node:assert/strict";
import { fromHex, fromPicture, makeFont, outlines } from "../src/lib/pixel-font.ts";

const A = [".###.", "#...#", "#####", "#...#", "#...#", "#...#", "#...#", "....."], a = fromPicture(65, (x, y) => A[y][x] === "#", 5, 8, 8, 7);
assert.equal(a.wide, 6); assert.equal(fromPicture(33, (x, y) => x === 0 && y < 7, 8, 8, 8, 7).wide, 2);
const area = (l) => l.reduce((s, [x, y], i) => { const [u, v] = l[(i + 1) % l.length]; return s + x * v - u * y; }, 0) / 2;
for (const rows of [a.rows, [[true, false], [false, true]], [[true, true, true], [true, false, true], [true, true, true]]]) assert.equal(outlines(rows).reduce((s, l) => s + area(l), 0), rows.flat().filter(Boolean).length);
const star = fromHex("2605:00000100010003800380FFFE7FFC3FF81FF00FE00FE01EF01C7038381010000000".slice(0, 5 + 64)); assert.equal(star.size, 0.5); assert.equal(star.wide, 8); assert.equal(fromHex("2605:zz"), null);
for (const bold of [false, true]) {
  const font = makeFont("Test", [star, a, { code: 32, rows: [], size: 1, top: 0, wide: 4 }], bold), v = new DataView(font), n = v.getUint16(4), at = {};
  for (let i = 0; i < n; i++) { const o = 12 + i * 16, tag = String.fromCharCode(...new Uint8Array(font, o, 4)); at[tag] = [v.getUint32(o + 8), v.getUint32(o + 12)]; assert.ok(at[tag][0] % 4 === 0 && at[tag][0] + at[tag][1] <= font.byteLength, tag); }
  let s = 0; for (let i = 0; i < font.byteLength; i += 4) s = (s + v.getUint32(i)) >>> 0;
  assert.equal(s, 0xb1b0afba); assert.equal(v.getUint16(at.maxp[0] + 4), 4);
  // Letters in the order of their codes: the box, the space, A and the star.
  assert.deepEqual([1, 2, 3].map((i) => v.getUint16(at.hmtx[0] + i * 4) / 128), bold ? [5, 7, 9] : [4, 6, 8]);
}
console.log("font: right");
