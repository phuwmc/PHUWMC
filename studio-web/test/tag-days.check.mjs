// The days of the tags players earn (cosmetics.yml), as the page with the ranks and tags reads them. They must come out
// as in the plugin (EventTag). Run: npm test
import assert from "node:assert/strict";
const { dayIn, onDay, readDay, when } = await import("../src/lib/tag-days.ts");
const easter = { "played-from": "easter-9", "played-until": "easter+1" }, summer = { "played-from": "01-01", "played-until": "02-29" }, beta = { "played-from": "2026-12-11", "played-until": "" };
assert.equal(dayIn(readDay("easter"), 2026), "2026-04-05"); assert.equal(dayIn(readDay("easter"), 2027), "2027-03-28"); assert.equal(dayIn(readDay("easter+1"), 2028), "2028-04-17");
assert.deepEqual(["2027-03-18", "2027-03-19", "2027-03-29", "2027-03-30"].map((d) => onDay(easter, d)), [false, true, true, false]);
assert.deepEqual(["2026-12-31", "2027-01-01", "2027-02-28", "2027-03-01"].map((d) => onDay(summer, d)), [false, true, true, false]);
assert.deepEqual(["2026-12-10", "2026-12-11", "2030-01-01"].map((d) => onDay(beta, d)), [false, true, true]);
assert.deepEqual(["2026-12-20", "2027-01-05", "2027-01-06"].map((d) => onDay({ "played-from": "12-15", "played-until": "01-05" }, d)), [true, true, false]);
assert.equal(onDay({ "streak-days": 30 }, "2026-12-25"), undefined);
assert.equal(when(easter), "9 days before Easter Sunday to Easter Monday, every year"); assert.equal(when(summer), "1 January to the end of February, every year");
assert.equal(when({ "played-from": "2026-01-01", "played-until": "2026-12-31" }), "1 January 2026 to 31 December 2026");
console.log("tag days: right");
