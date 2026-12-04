/* PHUWMC hologram animation maths - the reference implementation.
   The Hologram Animator preview uses this file, and the plugin's Java port
   (com.phuwmc.core.holograms.animated.HoloAnimator) must give identical results.
   studio/spec/animation-cases.json holds test cases produced by this file;
   the plugin's unit tests check the Java code against them.
   Spec: studio/spec/hologram-format.md */
(function (root) {
  "use strict";
  const A = {};
  const TAU = Math.PI * 2;
  const clamp01 = (v) => (v < 0 ? 0 : v > 1 ? 1 : v);

  A.EASINGS = {
    linear: (t) => t,
    sine: (t) => 0.5 - 0.5 * Math.cos(Math.PI * t),
    "ease-in": (t) => t * t,
    "ease-out": (t) => 1 - (1 - t) * (1 - t),
    "ease-in-out": (t) => (t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2),
    back: (t) => { const c1 = 1.70158, c3 = c1 + 1; return 1 + c3 * Math.pow(t - 1, 3) + c1 * Math.pow(t - 1, 2); },
    bounce: (t) => {
      const n = 7.5625, d = 2.75;
      if (t < 1 / d) return n * t * t;
      if (t < 2 / d) { t -= 1.5 / d; return n * t * t + 0.75; }
      if (t < 2.5 / d) { t -= 2.25 / d; return n * t * t + 0.9375; }
      t -= 2.625 / d; return n * t * t + 0.984375;
    },
    elastic: (t) => (t === 0 ? 0 : t === 1 ? 1 : Math.pow(2, -10 * t) * Math.sin((t * 10 - 0.75) * (TAU / 3)) + 1),
  };

  /** Clip progress 0..1 at `local` ticks after the clip's start (before easing). */
  A.progress = function (clip, local) {
    const d = Math.max(1, clip.duration || 20) / Math.max(0.01, clip.speed || 1);
    if (local <= 0) return 0;
    const loop = clip.loop || "loop";
    if (loop === "once") return clamp01(local / d);
    const cycle = d + Math.max(0, clip.gap || 0);
    const c = Math.floor(local / cycle), w = local - c * cycle;
    let p = w >= d ? 1 : w / d;
    if (loop === "pingpong" && c % 2 === 1) p = 1 - p;
    return p;
  };

  const AXIS = { x: 0, y: 1, z: 2 };

  /* ---------- MiniMessage-aware text helpers ---------- */
  const TOKEN = /<[^<>]*>|\\.|[\s\S]/g;
  /** Number of visible characters (tags don't count; a <glyph:..> tag counts as one). */
  A.visibleLength = function (text) {
    let n = 0;
    for (const t of String(text).match(TOKEN) || []) if (!(t.length > 1 && t[0] === "<") || /^<glyph:/i.test(t)) n++;
    return n;
  };
  /** The first n visible characters, keeping every tag so the styling stays valid. */
  A.reveal = function (text, n) {
    let out = "", seen = 0;
    for (const t of String(text).match(TOKEN) || []) {
      const isTag = t.length > 1 && t[0] === "<" && !/^<glyph:/i.test(t);
      if (isTag) { out += t; continue; }
      if (seen < n) out += t;
      seen++;
    }
    return out;
  };
  const hex2 = (v) => Math.round(Math.max(0, Math.min(255, v))).toString(16).padStart(2, "0");
  function lerpColor(a, b, t) {
    const pa = parseInt(a.replace("#", ""), 16), pb = parseInt(b.replace("#", ""), 16);
    const ch = (v, s) => (v >> s) & 255;
    return "#" + hex2(ch(pa, 16) + (ch(pb, 16) - ch(pa, 16)) * t) + hex2(ch(pa, 8) + (ch(pb, 8) - ch(pa, 8)) * t) + hex2(ch(pa, 0) + (ch(pb, 0) - ch(pa, 0)) * t);
  }
  A.RAINBOW = ["#ff0000", "#ffff00", "#00ff00", "#00ffff", "#0000ff", "#ff00ff", "#ff0000"];
  /** Rounds to 3 decimals as text, so Java and JavaScript print the same number. */
  const fmt = (v) => { const r = Math.round(v * 1000) / 1000; return (Object.is(r, -0) ? 0 : r).toFixed(3); };

  /**
   * The animated state of one element at `tick` (ticks since the hologram started).
   * triggers: {clipIndex: tickWhenTriggered} for clips with trigger "approach" or "click".
   * Returns offsets in blocks, rotation in degrees, scale multipliers, opacity 0..1 and the text.
   */
  A.evaluate = function (el, tick, triggers) {
    const s = { offset: [0, 0, 0], rotation: [0, 0, 0], scale: [1, 1, 1], opacity: 1, text: el.type === "text" ? String((el.text && el.text.text) || "") : null };
    (el.animations || []).forEach((clip, i) => {
      if (clip.enabled === false) return;
      let base = clip.start || 0;
      if (clip.trigger === "approach" || clip.trigger === "click") {
        const t = triggers && triggers[i];
        if (t == null) base = Infinity; else base += t;
      }
      const local = base === Infinity ? 0 : tick - base;
      const ease = A.EASINGS[clip.easing || "linear"] || A.EASINGS.linear;
      const e = ease(A.progress(clip, local));
      const ax = AXIS[clip.axis || "y"] == null ? 1 : AXIS[clip.axis || "y"];
      switch (clip.type) {
        case "float": s.offset[ax] += (clip.amplitude == null ? 0.1 : clip.amplitude) * Math.sin(TAU * e); break;
        case "spin": s.rotation[ax] += (clip.degrees == null ? 360 : clip.degrees) * e; break;
        case "bounce": s.offset[1] += (clip.height == null ? 0.25 : clip.height) * 4 * e * (1 - e); break;
        case "pulse": {
          const f = (clip.from == null ? 1 : clip.from) + ((clip.to == null ? 1.2 : clip.to) - (clip.from == null ? 1 : clip.from)) * (0.5 - 0.5 * Math.cos(TAU * e));
          s.scale = s.scale.map((v) => v * f); break;
        }
        case "grow": {
          const f = (clip.from == null ? 0 : clip.from) + ((clip.to == null ? 1 : clip.to) - (clip.from == null ? 0 : clip.from)) * e;
          s.scale = s.scale.map((v) => v * f); break;
        }
        case "fade": { const from = clip.from == null ? 0 : clip.from, to = clip.to == null ? 255 : clip.to; s.opacity *= (from + (to - from) * e) / 255; break; }
        case "move": {
          const pts = clip.points && clip.points.length ? clip.points : [[0, 0, 0]];
          if (pts.length === 1) { for (let k = 0; k < 3; k++) s.offset[k] += pts[0][k]; break; }
          const f = e * (pts.length - 1), j = Math.min(pts.length - 2, Math.floor(f)), t = f - j;
          for (let k = 0; k < 3; k++) s.offset[k] += pts[j][k] + (pts[j + 1][k] - pts[j][k]) * t;
          break;
        }
        case "keyframes": {
          const keys = (clip.keys || []).slice().sort((a, b) => a.t - b.t);
          for (const prop of ["position", "rotation", "scale", "opacity"]) {
            const ks = keys.filter((k) => k[prop] != null);
            if (!ks.length) continue;
            let v;
            if (e <= ks[0].t) v = ks[0][prop];
            else if (e >= ks[ks.length - 1].t) v = ks[ks.length - 1][prop];
            else {
              let j = 0; while (ks[j + 1].t < e) j++;
              const a = ks[j], b = ks[j + 1], t = (e - a.t) / Math.max(1e-9, b.t - a.t);
              v = Array.isArray(a[prop]) ? a[prop].map((x, k) => x + (b[prop][k] - x) * t) : a[prop] + (b[prop] - a[prop]) * t;
            }
            if (prop === "position") for (let k = 0; k < 3; k++) s.offset[k] += v[k];
            else if (prop === "rotation") for (let k = 0; k < 3; k++) s.rotation[k] += v[k];
            else if (prop === "scale") for (let k = 0; k < 3; k++) s.scale[k] *= v[k];
            else s.opacity *= v / 255;
          }
          break;
        }
        case "typewriter": if (s.text != null) s.text = A.reveal(s.text, Math.floor(e * A.visibleLength(s.text) + 1e-9)); break;
        case "rainbow": if (s.text != null) s.text = "<gradient:" + A.RAINBOW.join(":") + ":" + fmt(e * 2 - 1) + ">" + s.text + "</gradient>"; break;
        case "colorcycle": {
          if (s.text == null) break;
          const cols = clip.colors && clip.colors.length ? clip.colors : ["#55e6ff", "#aa55ff"];
          const f = e * cols.length, j = Math.floor(f) % cols.length, t = f - Math.floor(f);
          s.text = "<color:" + lerpColor(cols[j], cols[(j + 1) % cols.length], t) + ">" + s.text + "</color>";
          break;
        }
      }
    });
    s.opacity = clamp01(s.opacity);
    return s;
  };

  /** Rounded copy for comparing implementations. */
  A.snapshot = (s) => ({ offset: s.offset.map(fmt), rotation: s.rotation.map(fmt), scale: s.scale.map(fmt), opacity: fmt(s.opacity), text: s.text });
  A.fmt = fmt;

  root.HoloAnim = A;
  if (typeof module !== "undefined") module.exports = A;
})(typeof window !== "undefined" ? window : globalThis);
