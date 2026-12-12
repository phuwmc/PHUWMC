/* Small caps conversion, shared by the Small Text tool (and later by other Studio text fields).
   Works in the browser (window.SmallText) and in Node (module.exports) so it can be tested. */
(function (root) {
  "use strict";
  // Small capitals as used on Minecraft servers. q and x have no small capital: ǫ and x are the usual stand-ins.
  const SMALL = { a: "ᴀ", b: "ʙ", c: "ᴄ", d: "ᴅ", e: "ᴇ", f: "ꜰ", g: "ɢ", h: "ʜ", i: "ɪ", j: "ᴊ", k: "ᴋ", l: "ʟ", m: "ᴍ",
    n: "ɴ", o: "ᴏ", p: "ᴘ", q: "ǫ", r: "ʀ", s: "ꜱ", t: "ᴛ", u: "ᴜ", v: "ᴠ", w: "ᴡ", x: "x", y: "ʏ", z: "ᴢ" };
  const NUMS = { 0: "⁰", 1: "¹", 2: "²", 3: "³", 4: "⁴", 5: "⁵", 6: "⁶", 7: "⁷", 8: "⁸", 9: "⁹" };
  const BACK = {};
  Object.entries(SMALL).forEach(([k, v]) => { if (v !== k) BACK[v] = k; });
  Object.entries(NUMS).forEach(([k, v]) => { BACK[v] = k; });
  BACK["ѕ"] = "s"; // the Cyrillic s some converters use

  /* Parts of PHUWMC text that must not change: MiniMessage tags, %placeholders%, {variables},
     :glyph: shortcodes, & and § colour codes, &#RRGGBB and links. */
  const KEEP = /<[^<>\n]*>|%[A-Za-z0-9_:.\-]+%|\{[A-Za-z0-9_.\-]+\}|:[a-z0-9_\-]{1,32}:|&#[0-9a-fA-F]{6}|[&§][0-9a-fk-orA-FK-OR]|https?:\/\/\S+/g;

  function eachPart(text, keep, fn) {
    if (!keep) return fn(text);
    let out = "", last = 0, m;
    KEEP.lastIndex = 0;
    while ((m = KEEP.exec(text))) { out += fn(text.slice(last, m.index)) + m[0]; last = m.index + m[0].length; }
    return out + fn(text.slice(last));
  }

  /** opts: keep (tags untouched, default true), caps (capital letters stay capital), nums (superscript digits). */
  function toSmall(text, opts) {
    const o = Object.assign({ keep: true, caps: false, nums: false }, opts);
    return eachPart(String(text || ""), o.keep, (part) => [...part].map((ch) => {
      if (o.caps && ch >= "A" && ch <= "Z") return ch;
      const low = ch.toLowerCase();
      if (SMALL[low] && low.length === 1 && low >= "a" && low <= "z") return SMALL[low];
      if (o.nums && NUMS[ch]) return NUMS[ch];
      return ch;
    }).join(""));
  }

  function toNormal(text) {
    return [...String(text || "")].map((ch) => BACK[ch] || ch).join("");
  }

  const api = { toSmall, toNormal, SMALL, NUMS };
  if (typeof module !== "undefined" && module.exports) module.exports = api;
  else root.SmallText = api;
})(typeof window !== "undefined" ? window : globalThis);
