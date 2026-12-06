/* PHUWMC Creator Studio - HUD Studio model: reads, checks and writes the plugin's hud.yml.
   No DOM here, so Node can load it too (the round-trip test does):
     const HM = require("./model.js"); const doc = HM.parse(text).doc; HM.dump(doc);
   The rules follow src/main/java/com/phuwmc/core/hud/HudSettings.java, HudModule.java and core/Cfg.java. */
(function (root, factory) {
  if (typeof module === "object" && module.exports) module.exports = factory(require("../vendor/js-yaml-4.2.0/js-yaml.min.js"));
  else root.HudModel = factory(root.jsyaml);
})(typeof self !== "undefined" ? self : this, function (jsyaml) {
  "use strict";

  const COLORS = ["pink", "blue", "red", "green", "yellow", "purple", "white"];
  const STYLES = ["progress", "notched_6", "notched_10", "notched_12", "notched_20"];
  /** Segments for each style (progress = one). */
  const SEGMENTS = { progress: 1, notched_6: 6, notched_10: 10, notched_12: 12, notched_20: 20 };
  const MAX_LINES = 15;
  const TICKS = { min: 2, max: 200, def: 20 };
  const TITLE_TICKS_DEFAULT = 20;
  const TOP_KEYS = ["update-interval-ticks", "sidebars", "boss-bars", "action-bar"];
  const SIDEBAR_KEYS = ["enabled", "title", "title-interval-ticks", "lines", "worlds", "permission"];
  const BAR_KEYS = ["enabled", "text", "color", "style", "progress", "worlds", "permission"];
  const ACTION_KEYS = ["enabled", "text", "worlds", "permission"];

  /** The plugin's bundled hud.yml (its values; the plugin falls back to these for missing parts). */
  const STARTER = [
    "update-interval-ticks: 20",
    "sidebars:",
    "  main:",
    "    enabled: true",
    "    title:",
    '      - "<brand><bold>PHUWMC</bold></brand>"',
    '      - "<primary-light><bold>PHUWMC</bold></primary-light>"',
    "    title-interval-ticks: 40",
    "    lines:",
    '      - "<dark_gray>%server_name%"',
    '      - ""',
    '      - "<gray>Rank: %rank%"',
    '      - "<gray>Level: %level_tag%"',
    '      - "<gray>Coins: <accent>%coins%"',
    '      - "<gray>Playtime: <white>%playtime%"',
    '      - ""',
    '      - "<gray>Online: <highlight>%online_players%"',
    '      - ""',
    '      - "<primary>play.phuwmc.net"',
    "    worlds: []",
    '    permission: ""',
    "boss-bars:",
    "  level:",
    "    enabled: false",
    '    text: "<gray>Level %level_tag% <dark_gray>- <white>%xp_next% XP to the next"',
    "    color: red",
    "    style: notched_10",
    '    progress: "%xp_progress%"',
    "    worlds: []",
    '    permission: ""',
    "action-bar:",
    "  enabled: false",
    '  text: "<gray>Coins: <accent>%coins%</accent> <dark_gray>|</dark_gray> <gray>Level: %level_tag%"',
    "  worlds: []",
    '  permission: ""',
  ].join("\n") + "\n";

  const isMap = (v) => v != null && typeof v === "object" && !Array.isArray(v) && !(v instanceof Date);
  const scalarText = (v) => (v == null ? "" : v instanceof Date ? v.toISOString() : String(v));
  const isScalar = (v) => v == null || ["string", "number", "boolean"].includes(typeof v) || v instanceof Date;
  function boolOf(v) {
    if (typeof v === "boolean") return v;
    // YAML 1.1 (what the server's SnakeYAML reads) also treats these words as true/false.
    if (typeof v === "string" && /^(yes|on|y|true)$/i.test(v)) return true;
    if (typeof v === "string" && /^(no|off|n|false)$/i.test(v)) return false;
    return undefined;
  }
  const clone = (v) => JSON.parse(JSON.stringify(v));

  /* ---------- Model ---------- */
  function blankSidebar(id) {
    return { id: id || "sidebar", enabled: true, title: ["<brand><bold>PHUWMC</bold></brand>"], titleInterval: 40, lines: ["<gray>Hello, <white>%player_name%"], worlds: [], permission: "", extra: {} };
  }
  function blankBar(id) {
    return { id: id || "bar", enabled: true, text: "<white>%player_name%", color: "red", style: "progress", progress: "1", worlds: [], permission: "", extra: {} };
  }
  function blankAction() { return { enabled: false, text: "", worlds: [], permission: "", extra: {} }; }
  function blankDoc() { return { updateTicks: null, sidebars: [], bars: [], actionBar: blankAction(), extra: {} }; }

  /** "notched-6", "segments-6", "NOTCHED_6" -> "notched_6", like HudSettings. */
  const styleKey = (s) => String(s).toLowerCase().replace(/segments-/g, "notched_").replace(/-/g, "_");

  /** A list of text the way Bukkit's getStringList reads it: text, numbers and true/false are kept, anything else is dropped. */
  function stringList(v, where, notes) {
    const out = [];
    let dropped = 0;
    for (const x of v) {
      if (x != null && isScalar(x)) out.push(scalarText(x));
      else dropped++;
    }
    if (dropped) notes.push(`${where}: ${dropped} item${dropped === 1 ? " that isn't" : "s that aren't"} text ${dropped === 1 ? "was" : "were"} left out (the plugin skips ${dropped === 1 ? "it" : "them"} too).`);
    return out;
  }

  /** Sorts the ids under a top-level section by where they appear in the text (JavaScript lists number-like keys first). */
  function fileOrder(text, section, ids) {
    if (!ids.some((id) => /^(0|[1-9]\d*)$/.test(id))) return ids;
    const lines = text.split(/\r?\n/);
    const start = lines.findIndex((l) => new RegExp("^[\"']?" + section.replace(/-/g, "\\-") + "[\"']?\\s*:").test(l));
    const pos = new Map();
    let indent = null;
    for (let i = start + 1; start >= 0 && i < lines.length; i++) {
      const l = lines[i];
      if (!l.trim() || /^\s*#/.test(l)) continue;
      const ind = l.match(/^ */)[0].length;
      if (ind === 0) break;
      if (indent == null) indent = ind;
      if (ind !== indent) continue;
      const m = l.slice(ind).match(/^(?:"((?:[^"\\]|\\.)*)"|'((?:[^']|'')*)'|([^\s#'"-][^:#]*?))\s*:(\s|$)/);
      if (!m) continue;
      const k = m[1] != null ? m[1] : m[2] != null ? m[2].replace(/''/g, "'") : m[3];
      if (!pos.has(k)) pos.set(k, i);
    }
    const at = (id) => (pos.has(id) ? pos.get(id) : Infinity);
    return ids.slice().sort((a, b) => at(a) - at(b));
  }

  /** Worlds: a list (sidebars and boss bars need one; the action bar also takes one name). */
  function readWorlds(v, where, notes, single) {
    if (v == null) return [];
    if (Array.isArray(v)) return stringList(v, where, notes);
    if (isScalar(v)) {
      const t = scalarText(v);
      if (single) return t.split("\n");
      notes.push(`${where} should be a list. The plugin would ignore '${t}' (and show it in every world); it's now the list [${t}].`);
      return [t];
    }
    notes.push(`${where} should be a list of world names, so it was left empty (every world).`);
    return [];
  }

  /**
   * Reads hud.yml text. Returns {doc, notes}: notes are things changed, filled in or left out while reading.
   * Throws an Error with a line number if the YAML itself can't be read.
   * Like the plugin, a missing or broken sidebars, boss-bars or action-bar section means the bundled one is used,
   * so that one is filled in (and the note says so).
   */
  function parse(text) {
    if (!jsyaml) throw new Error("The YAML reader (vendor/js-yaml) didn't load.");
    text = String(text).replace(/^﻿/, "");
    let data;
    try {
      // json: true lets a repeated key win over the earlier one, like the server's SnakeYAML.
      data = jsyaml.load(text, { json: true });
    } catch (e) {
      const where = e.mark ? ` (line ${e.mark.line + 1}, column ${e.mark.column + 1})` : "";
      throw new Error("This isn't valid YAML" + where + ": " + (e.reason || e.message));
    }
    const notes = [];
    if (data == null) {
      const d = bundledDoc();
      return { doc: d, notes: ["The file is empty, so the plugin uses its built-in HUD. That's what is shown here."] };
    }
    if (!isMap(data)) throw new Error("hud.yml should be a set of settings (key: value), not a single value or list.");
    const B = bundledDoc();
    const doc = blankDoc();

    if (data["update-interval-ticks"] != null) {
      const v = data["update-interval-ticks"];
      doc.updateTicks = typeof v === "number" ? v : scalarText(v);
    }

    // ---- sidebars ----
    if (isMap(data.sidebars)) {
      const ids = fileOrder(text, "sidebars", Object.keys(data.sidebars));
      for (const id of ids) {
        const s = data.sidebars[id], where = "sidebars." + id;
        if (!isMap(s)) { notes.push(`${where} isn't a section with a title and lines, so it was left out (the plugin skips it too).`); continue; }
        const sb = { id, enabled: true, title: [""], titleInterval: null, lines: [], worlds: [], permission: "", extra: {} };
        if (s.enabled != null) {
          const b = boolOf(s.enabled);
          if (b === undefined) notes.push(`${where}.enabled '${scalarText(s.enabled)}' should be true or false. The plugin treats it as on.`);
          sb.enabled = b !== false;
        }
        if (Array.isArray(s.title)) {
          sb.title = stringList(s.title, where + ".title", notes);
          if (!sb.title.length) sb.title = [""];
        } else if (s.title != null) {
          if (isScalar(s.title)) sb.title = [scalarText(s.title)];
          else notes.push(`${where}.title should be text or a list of frames, so it was left empty.`);
        }
        if (s["title-interval-ticks"] != null) {
          const v = s["title-interval-ticks"];
          sb.titleInterval = typeof v === "number" ? v : scalarText(v);
        }
        if (Array.isArray(s.lines)) sb.lines = stringList(s.lines, where + ".lines", notes);
        else if (s.lines != null) {
          if (isScalar(s.lines)) {
            sb.lines = scalarText(s.lines).split("\n");
            notes.push(`${where}.lines should be a list (the plugin would show no lines), so each line of the text became its own line.`);
          } else notes.push(`${where}.lines should be a list of lines, so it was left empty.`);
        }
        sb.worlds = readWorlds(s.worlds, where + ".worlds", notes, false);
        if (s.permission != null) sb.permission = scalarText(s.permission);
        for (const k of Object.keys(s)) if (!SIDEBAR_KEYS.includes(k)) sb.extra[k] = s[k];
        doc.sidebars.push(sb);
      }
    } else {
      doc.sidebars = B.sidebars;
      notes.push(data.sidebars == null
        ? "The file has no sidebars section, so the plugin uses its built-in sidebar. It was added here so you can see and change it."
        : "sidebars should be a set of named presets, so the plugin uses its built-in sidebar instead. That one was added here.");
    }

    // ---- boss bars ----
    if (isMap(data["boss-bars"])) {
      const all = data["boss-bars"];
      for (const id of fileOrder(text, "boss-bars", Object.keys(all))) {
        const b = all[id], where = "boss-bars." + id;
        if (!isMap(b)) { notes.push(`${where} isn't a section with text, color and style, so it was left out (the plugin skips it too).`); continue; }
        const bar = { id, enabled: true, text: "", color: "red", style: "progress", progress: "1", worlds: [], permission: "", extra: {} };
        if (b.enabled != null) {
          const v = boolOf(b.enabled);
          if (v === undefined) notes.push(`${where}.enabled '${scalarText(b.enabled)}' should be true or false. The plugin treats it as on.`);
          bar.enabled = v !== false;
        }
        if (b.text != null) bar.text = isScalar(b.text) ? scalarText(b.text) : "";
        if (b.color != null) {
          const c = scalarText(b.color);
          bar.color = COLORS.includes(c.toLowerCase()) ? c.toLowerCase() : c;
        } else notes.push(`${where} has no color, so the plugin uses red. It was filled in.`);
        if (b.style != null) {
          const raw = scalarText(b.style), k = styleKey(raw);
          if (STYLES.includes(k)) { if (k !== raw) notes.push(`${where}.style '${raw}' was written as '${k}' (the same thing).`); bar.style = k; }
          else bar.style = raw;
        }
        if (b.progress != null) bar.progress = isScalar(b.progress) ? scalarText(b.progress) : "1";
        bar.worlds = readWorlds(b.worlds, where + ".worlds", notes, false);
        if (b.permission != null) bar.permission = scalarText(b.permission);
        for (const k of Object.keys(b)) if (!BAR_KEYS.includes(k)) bar.extra[k] = b[k];
        doc.bars.push(bar);
      }
    } else {
      doc.bars = B.bars;
      notes.push(data["boss-bars"] == null
        ? "The file has no boss-bars section, so the plugin uses its built-in one (switched off). It was added here."
        : "boss-bars should be a set of named bars, so the plugin uses its built-in one instead. It was added here.");
    }

    // ---- action bar (each missing setting comes from the bundled file, like Cfg) ----
    const a = data["action-bar"];
    if (isMap(a)) {
      const ab = doc.actionBar, filled = [];
      if (a.enabled != null) {
        const v = boolOf(a.enabled);
        if (v === undefined) { notes.push(`action-bar.enabled '${scalarText(a.enabled)}' should be true or false. The plugin uses its default (off).`); ab.enabled = B.actionBar.enabled; }
        else ab.enabled = v;
      } else { ab.enabled = B.actionBar.enabled; filled.push("enabled"); }
      if (a.text != null && isScalar(a.text)) ab.text = scalarText(a.text);
      else { ab.text = B.actionBar.text; filled.push("text"); }
      if (a.worlds != null) ab.worlds = readWorlds(a.worlds, "action-bar.worlds", notes, true);
      if (a.permission != null) ab.permission = isScalar(a.permission) ? scalarText(a.permission) : "";
      if (filled.length) notes.push(`action-bar had no ${filled.join(" or ")}, so the plugin's default was filled in.`);
      for (const k of Object.keys(a)) if (!ACTION_KEYS.includes(k)) ab.extra[k] = a[k];
    } else {
      doc.actionBar = B.actionBar;
      notes.push(a == null ? "The file has no action-bar section, so the plugin uses its built-in one (switched off). It was added here."
        : "action-bar should be a section with enabled and text, so the plugin uses its built-in one. It was added here.");
    }

    for (const k of Object.keys(data)) if (!TOP_KEYS.includes(k)) doc.extra[k] = data[k];
    return { doc, notes };
  }

  let bundledCache = null;
  /** A fresh copy of the plugin's own hud.yml as a document. */
  function bundledDoc() {
    if (!bundledCache) {
      const d = blankDoc(), data = jsyaml.load(STARTER);
      d.updateTicks = data["update-interval-ticks"];
      for (const [id, s] of Object.entries(data.sidebars)) d.sidebars.push({ id, enabled: s.enabled, title: s.title.slice(), titleInterval: s["title-interval-ticks"], lines: s.lines.slice(), worlds: [], permission: "", extra: {} });
      for (const [id, b] of Object.entries(data["boss-bars"])) d.bars.push({ id, enabled: b.enabled, text: b.text, color: b.color, style: b.style, progress: b.progress, worlds: [], permission: "", extra: {} });
      const a = data["action-bar"];
      d.actionBar = { enabled: a.enabled, text: a.text, worlds: [], permission: "", extra: {} };
      bundledCache = d;
    }
    return clone(bundledCache);
  }

  /* ---------- What the plugin does with values ---------- */
  /** HudSettings.progress: a number from 0 to 1, or 0-100 (as a percentage); anything else is 1. % signs are removed first. */
  function progressOf(value) {
    const t = String(value == null ? "" : value).trim().replace(/%/g, "");
    // Java's Float.parseFloat: optional sign, digits with an optional point and exponent, optional f/d suffix.
    if (!/^[+-]?(NaN|Infinity|((\d+\.?\d*|\.\d+)([eE][+-]?\d+)?)[fFdD]?)$/.test(t)) return 1;
    let f = Number(t.replace(/[fFdD]$/, ""));
    if (Number.isNaN(f)) return NaN;
    if (f > 1) f = f / 100;
    return Math.max(0, Math.min(1, f));
  }
  /** The title-interval-ticks the plugin uses: getInt (a number, cut to a whole number; otherwise 20), at least 1. */
  function titleTicksOf(v) {
    const n = typeof v === "number" && Number.isFinite(v) ? Math.trunc(v) : TITLE_TICKS_DEFAULT;
    return Math.max(1, n);
  }
  /** update-interval-ticks the plugin uses: a whole number from 2 to 200, otherwise 20. */
  function updateTicksOf(v) {
    return Number.isInteger(v) && v >= TICKS.min && v <= TICKS.max ? v : TICKS.def;
  }
  const lowerWorlds = (ws) => (ws || []).map((w) => String(w).trim().toLowerCase());
  /** HudModule.matches: the world is in the list (or the list is empty) and the player has the permission (or there is none). */
  function matches(item, world, perms) {
    const ws = lowerWorlds(item.worlds);
    const p = String(item.permission || "");
    const worldOk = !ws.length || ws.includes(String(world || "").trim().toLowerCase());
    const permOk = !p.trim() || !!(perms && perms[p]);
    return { ok: worldOk && permOk, worldOk, permOk };
  }
  /** Which sidebar a player gets: the first enabled preset that matches. Returns {index, why: [{index, state}]}. */
  function presetFor(doc, world, perms) {
    let index = -1;
    const why = doc.sidebars.map((s, i) => {
      if (s.enabled === false) return { index: i, state: "off" };
      if (index >= 0) return { index: i, state: "later" };
      const m = matches(s, world, perms);
      if (m.ok) { index = i; return { index: i, state: "match" }; }
      return { index: i, state: !m.worldOk ? "world" : "permission" };
    });
    return { index, why };
  }

  /* ---------- Checks ---------- */
  const ID_BAD = /[.]/;
  /**
   * Returns a list of {level: "error"|"warn", scope, field, message}.
   * scope is "file", "action", "sb:<index>" or "bar:<index>". Errors are things the plugin skips, cuts or replaces.
   */
  function validate(doc) {
    const out = [];
    const add = (level, scope, field, message) => out.push({ level, scope, field, message });
    const t = doc.updateTicks;
    if (t != null && t !== "" && !(Number.isInteger(t) && t >= TICKS.min && t <= TICKS.max))
      add("error", "file", "updateTicks", typeof t === "string" && /^\s*-?\d+\s*$/.test(t)
        ? `'${t}' is written as text (in quotes); the plugin needs a plain number. It would use ${TICKS.def}.`
        : `Update interval should be a whole number of ticks from ${TICKS.min} to ${TICKS.max}. The plugin would use ${TICKS.def}.`);

    const idChecks = (list, scopeOf, what) => {
      const seen = new Map();
      list.forEach((x, i) => {
        const id = String(x.id == null ? "" : x.id);
        if (!id.trim()) add("error", scopeOf(i), "id", `Give this ${what} a name.`);
        else if (ID_BAD.test(id)) add("error", scopeOf(i), "id", "Names can't contain a dot: the plugin would read it as a section inside another.");
        else if (/\s/.test(id)) add("warn", scopeOf(i), "id", "Names with spaces work, but letters, numbers, - and _ are easier to use.");
        if (seen.has(id)) add("error", scopeOf(i), "id", `Another ${what} is also called '${id}'. Names must be different (the file would keep only the last one).`);
        else seen.set(id, i);
      });
    };
    const placeCheck = (x, scope) => {
      if ((x.worlds || []).some((w) => !String(w).trim())) add("warn", scope, "worlds", "There's an empty world name.");
      if (x.permission && /\s/.test(String(x.permission).trim())) add("warn", scope, "permission", "Permissions don't contain spaces.");
    };

    idChecks(doc.sidebars, (i) => "sb:" + i, "sidebar preset");
    const on = doc.sidebars.filter((s) => s.enabled !== false);
    if (!doc.sidebars.length) add("warn", "file", "sidebars", "There are no sidebar presets, so nobody gets a sidebar.");
    else if (!on.length) add("warn", "file", "sidebars", "Every sidebar preset is off, so nobody gets a sidebar.");
    doc.sidebars.forEach((s, i) => {
      const sc = "sb:" + i;
      const frames = s.title || [];
      if (!frames.some((f) => String(f).trim())) add("warn", sc, "title", "The title is empty.");
      else frames.forEach((f, k) => { if (!String(f).trim() && frames.length > 1) add("warn", sc, "frame:" + k, `Frame ${k + 1} is empty, so the title disappears for that frame.`); });
      frames.forEach((f, k) => { if (/\n/.test(f)) add("warn", sc, "frame:" + k, "A title is one line; the line break won't show."); });
      const ti = s.titleInterval;
      if (ti != null && ti !== "") {
        if (typeof ti !== "number" || !Number.isFinite(ti)) add("error", sc, "titleInterval", /^\s*-?\d+(\.\d+)?\s*$/.test(String(ti))
          ? `'${ti}' is written as text (in quotes); the plugin needs a plain number. It would use ${TITLE_TICKS_DEFAULT}.`
          : `Frame interval '${ti}' isn't a number of ticks. The plugin would use ${TITLE_TICKS_DEFAULT}.`);
        else if (!Number.isInteger(ti)) add("error", sc, "titleInterval", `Frame interval should be a whole number of ticks. The plugin would use ${titleTicksOf(ti)}.`);
        else if (ti < 1) add("error", sc, "titleInterval", "Frame interval should be at least 1 tick. The plugin would use 1.");
      }
      const n = (s.lines || []).length;
      if (n > MAX_LINES) add("error", sc, "lines", `${n} lines: a sidebar shows at most ${MAX_LINES}. The plugin uses the first ${MAX_LINES} and drops the rest.`);
      if (!n) add("warn", sc, "lines", "With no lines, Minecraft doesn't show the sidebar at all (not even the title).");
      (s.lines || []).forEach((l, k) => { if (/\n/.test(l)) add("warn", sc, "line:" + k, "A sidebar line is one line; the line break won't show."); });
      placeCheck(s, sc);
      // Order matters: a preset after one that already catches all of its players is never used.
      if (s.enabled !== false) {
        const myWorlds = lowerWorlds(s.worlds);
        for (let j = 0; j < i; j++) {
          const e = doc.sidebars[j];
          if (e.enabled === false) continue;
          const ew = lowerWorlds(e.worlds), ep = String(e.permission || "").trim();
          const permCovers = !ep || ep === String(s.permission || "").trim();
          const worldCovers = !ew.length || (myWorlds.length && myWorlds.every((w) => ew.includes(w)));
          if (permCovers && worldCovers) {
            add("warn", sc, "order", `Never shown: '${e.id}' comes first and already matches every player this preset is for. Move this one above it.`);
            break;
          }
        }
      }
    });

    idChecks(doc.bars, (i) => "bar:" + i, "boss bar");
    doc.bars.forEach((b, i) => {
      const sc = "bar:" + i;
      if (!COLORS.includes(String(b.color).toLowerCase())) add("error", sc, "color", `Colour '${b.color}' should be pink, blue, red, green, yellow, purple or white. The plugin would use red.`);
      if (!STYLES.includes(styleKey(String(b.style)))) add("error", sc, "style", `Style '${b.style}' should be progress, notched_6, notched_10, notched_12 or notched_20. The plugin would use progress.`);
      const p = String(b.progress == null ? "" : b.progress).trim();
      if (!p) add("error", sc, "progress", "Set the progress: a number from 0 to 1, or a placeholder like %xp_progress% (0-100). The plugin would show a full bar.");
      else if (!/%[^%\s]+%/.test(p)) {
        const f = progressOf(p), num = Number(p.replace(/%/g, ""));
        if (!/^[+-]?(\d+\.?\d*|\.\d+)%?$/.test(p)) add("error", sc, "progress", `'${p}' isn't a number or a placeholder. The plugin would show a full bar.`);
        else if (num < 0) add("error", sc, "progress", "Progress can't be below 0. The plugin would show an empty bar.");
        else if (num > 100) add("error", sc, "progress", "Above 100 is more than full. The plugin would show a full bar.");
        else if (num > 1) add("warn", sc, "progress", `Read as a percentage: ${num} = ${Math.round(f * 1000) / 10}% full. Use 0 to 1 (like 0.5), or 0 to 100.`);
      }
      if (!String(b.text || "").trim()) add("warn", sc, "text", "The bar has no text.");
      if (/\n/.test(b.text || "")) add("warn", sc, "text", "Boss bar text is one line; the line break won't show.");
      placeCheck(b, sc);
    });

    const ab = doc.actionBar;
    if (ab.enabled && !String(ab.text || "").trim()) add("warn", "action", "text", "The action bar is on but has no text.");
    if (/\n/.test(ab.text || "")) add("warn", "action", "text", "The action bar is one line; the line break won't show.");
    placeCheck(ab, "action");
    return out;
  }

  /* ---------- Writing YAML ---------- */
  const RESERVED = /^(true|false|yes|no|on|off|y|n|null|~)$/i;
  // Characters YAML can't hold as they are, or that a YAML 1.1 reader (the server's) treats as line breaks.
  // The u flag makes a surrogate pair (an emoji) one character, so only lone halves match.
  // eslint-disable-next-line no-control-regex
  const UNPRINTABLE = /[\u{0}-\u{8}\u{b}\u{c}\u{e}-\u{1f}\u{7f}-\u{9f}\u{2028}\u{2029}\u{d800}-\u{dfff}\u{feff}\u{fffe}\u{ffff}]/u;
  function dq(s) {
    let out = '"';
    for (const ch of String(s)) {
      const c = ch.codePointAt(0);
      if (ch === "\\") out += "\\\\";
      else if (ch === '"') out += '\\"';
      else if (ch === "\n") out += "\\n";
      else if (ch === "\t") out += "\\t";
      else if (ch === "\r") out += "\\r";
      else if (c < 0x20 || c === 0x7f) out += "\\x" + c.toString(16).padStart(2, "0");
      else if (UNPRINTABLE.test(ch)) out += "\\u" + c.toString(16).padStart(4, "0");
      else out += ch;
    }
    return out + '"';
  }
  /** A map key: plain when it can't be read as anything else, otherwise quoted. */
  function key(k) {
    k = String(k);
    return /^[A-Za-z_][A-Za-z0-9_-]*$/.test(k) && !RESERVED.test(k) ? k : dq(k);
  }
  /** A word value (colour, style): plain when safe, otherwise quoted. */
  function word(v) {
    const s = String(v == null ? "" : v);
    return /^[A-Za-z_][A-Za-z0-9_-]*$/.test(s) && !RESERVED.test(s) ? s : dq(s);
  }
  function scalar(v) {
    if (v === null || v === undefined) return "null";
    if (typeof v === "boolean") return v ? "true" : "false";
    if (typeof v === "number") return Number.isFinite(v) ? String(v) : Number.isNaN(v) ? ".nan" : v > 0 ? ".inf" : "-.inf";
    if (v instanceof Date) return v.toISOString();
    return dq(v);
  }
  /** A number of ticks: a plain number when it is one, otherwise quoted text (kept as typed). */
  const ticks = (v) => (typeof v === "number" ? scalar(v) : dq(v));
  /** progress: a plain number when the text is a simple number (so it reads back the same), otherwise quoted. */
  function progressValue(p) {
    const s = String(p == null ? "" : p);
    return /^(0|[1-9]\d{0,8})(\.\d{1,9})?$/.test(s) && String(Number(s)) === s ? s : dq(s);
  }
  const flowList = (list) => "[" + (list || []).map(dq).join(", ") + "]";

  /** Any value (for settings the editor doesn't know about), kept as it was read. */
  function node(k, v, indent, out) {
    const pad = " ".repeat(indent), head = k == null ? pad + "-" : pad + key(k) + ":";
    if (Array.isArray(v)) {
      if (!v.length) { out.push(head + " []"); return; }
      out.push(head);
      for (const item of v) itemNode(item, indent + 2, out);
    } else if (isMap(v)) {
      if (!Object.keys(v).length) { out.push(head + " {}"); return; }
      out.push(head);
      for (const kk of Object.keys(v)) node(kk, v[kk], indent + 2, out);
    } else out.push(head + " " + scalar(v));
  }
  function itemNode(item, indent, out) {
    const pad = " ".repeat(indent);
    if (isMap(item) && Object.keys(item).length) {
      const sub = [];
      for (const kk of Object.keys(item)) node(kk, item[kk], indent + 2, sub);
      out.push(pad + "- " + sub[0].slice(indent + 2));
      out.push(...sub.slice(1));
    } else if (Array.isArray(item) && item.length) {
      const sub = [];
      for (const x of item) itemNode(x, indent + 2, sub);
      out.push(pad + "- " + sub[0].slice(indent + 2));
      out.push(...sub.slice(1));
    } else out.push(pad + "- " + (Array.isArray(item) ? "[]" : isMap(item) ? "{}" : scalar(item)));
  }

  /** Writes the whole file. Comments from an imported file are not kept; a short guide is written instead. */
  function dump(doc) {
    const out = [
      "# ==============================================================",
      "#  PHUWMC Core - HUD (sidebar, boss bars, action bar)",
      "# ==============================================================",
      "# Made with the PHUWMC Creator Studio HUD Studio (studio/hud-studio).",
      "# Apply changes with /phuwmc reload hud",
      "#",
      "# Everything is drawn for each player, so placeholders show their own values",
      "# (%player_name%, %coins%, %level%, %playtime%, %team%, %rank%, %online_players%...).",
      "",
    ];
    if (doc.updateTicks != null && doc.updateTicks !== "") {
      out.push("# How often (ticks) lines and bars are redrawn. 20 = once a second.");
      out.push("update-interval-ticks: " + ticks(doc.updateTicks), "");
    }
    const extraKeys = Object.keys(doc.extra || {});
    if (extraKeys.length) { for (const k of extraKeys) node(k, doc.extra[k], 0, out); out.push(""); }

    out.push("# Sidebar presets. Each player gets the FIRST one whose worlds and permission match them.");
    out.push("#   title: one line, or a list of frames that rotate every title-interval-ticks");
    out.push("#   lines: up to 15, top to bottom. worlds: empty = all. permission: empty = everyone.");
    if (!doc.sidebars.length) out.push("sidebars: {}");
    else {
      out.push("sidebars:");
      doc.sidebars.forEach((s, i) => {
        if (i) out.push("");
        out.push("  " + key(s.id) + ":");
        out.push("    enabled: " + (s.enabled !== false));
        const frames = s.title && s.title.length ? s.title : [""];
        if (frames.length === 1) out.push("    title: " + dq(frames[0]));
        else { out.push("    title:"); frames.forEach((f) => out.push("      - " + dq(f))); }
        if (s.titleInterval != null && s.titleInterval !== "") out.push("    title-interval-ticks: " + ticks(s.titleInterval));
        if (!s.lines || !s.lines.length) out.push("    lines: []");
        else { out.push("    lines:"); s.lines.forEach((l) => out.push("      - " + dq(l))); }
        out.push("    worlds: " + flowList(s.worlds));
        out.push("    permission: " + dq(s.permission || ""));
        for (const k of Object.keys(s.extra || {})) node(k, s.extra[k], 4, out);
      });
    }
    out.push("");
    out.push("# Boss bars at the top of the screen. Several can show at once.");
    out.push("#   color: pink, blue, red, green, yellow, purple, white");
    out.push("#   style: progress, notched_6, notched_10, notched_12, notched_20");
    out.push("#   progress: 0 to 1, or a placeholder giving 0-100 (e.g. %xp_progress%)");
    if (!doc.bars.length) out.push("boss-bars: {}");
    else {
      out.push("boss-bars:");
      doc.bars.forEach((b, i) => {
        if (i) out.push("");
        out.push("  " + key(b.id) + ":");
        out.push("    enabled: " + (b.enabled !== false));
        out.push("    text: " + dq(b.text || ""));
        out.push("    color: " + word(b.color));
        out.push("    style: " + word(b.style));
        out.push("    progress: " + progressValue(b.progress));
        out.push("    worlds: " + flowList(b.worlds));
        out.push("    permission: " + dq(b.permission || ""));
        for (const k of Object.keys(b.extra || {})) node(k, b.extra[k], 4, out);
      });
    }
    out.push("");
    out.push("# A line above the hotbar, sent every 2 seconds. Other action-bar messages still show.");
    const a = doc.actionBar || blankAction();
    out.push("action-bar:");
    out.push("  enabled: " + (a.enabled === true));
    out.push("  text: " + dq(a.text || ""));
    out.push("  worlds: " + flowList(a.worlds));
    out.push("  permission: " + dq(a.permission || ""));
    for (const k of Object.keys(a.extra || {})) node(k, a.extra[k], 2, out);
    return out.join("\n") + "\n";
  }

  /** A plain, comparable copy (for tests and change detection). */
  function snapshot(doc) { return clone({ updateTicks: doc.updateTicks, sidebars: doc.sidebars, bars: doc.bars, actionBar: doc.actionBar, extra: doc.extra }); }

  return {
    COLORS, STYLES, SEGMENTS, MAX_LINES, TICKS, TITLE_TICKS_DEFAULT, STARTER,
    parse, dump, validate, snapshot, bundledDoc, blankDoc, blankSidebar, blankBar, blankAction,
    progressOf, titleTicksOf, updateTicksOf, matches, presetFor, styleKey,
    _internal: { dq, key, word, progressValue, fileOrder },
  };
});
