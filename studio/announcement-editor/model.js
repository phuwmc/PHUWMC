/* PHUWMC Creator Studio - Announcement Editor model: reads, checks and writes the plugin's announcements.yml.
   No DOM here, so Node can load it too (the round-trip test does):
     const AM = require("./model.js"); const doc = AM.parse(text).doc; AM.dump(doc);
   The checks follow src/main/java/com/phuwmc/core/announcements/Announcement.java and AnnouncementsModule.java. */
(function (root, factory) {
  if (typeof module === "object" && module.exports) module.exports = factory(require("../vendor/js-yaml-4.2.0/js-yaml.min.js"));
  else root.AnnouncementModel = factory(root.jsyaml);
})(typeof self !== "undefined" ? self : this, function (jsyaml) {
  "use strict";

  const MODES = ["rotate", "random", "fixed"];
  const MODE_ALIASES = { rotating: "rotate", cycle: "rotate", single: "fixed" };
  /** The styles in the plugin's default messages.yml. A server can add more. */
  const DEFAULT_STYLES = ["announcement", "plain", "default", "info", "success", "error", "denied", "notify", "staff"];
  /** What the plugin uses when a top-level setting is left out (its bundled announcements.yml). */
  const DEFAULTS = { firstDelay: "2m", minGap: "30s", style: "announcement", spacing: true, header: "", footer: "" };
  const ID_RE = /^[A-Za-z0-9_-]{1,32}$/;
  const TOP_KEYS = ["first-delay", "min-gap", "style", "spacing", "header", "footer", "sound", "announcements"];
  const ANN_KEYS = ["enabled", "interval", "mode", "style", "spacing", "permission", "worlds", "messages"];

  /* ---------- Durations (a port of core/Durations.parseInterval) ---------- */
  const SECOND = 1000, MINUTE = 60 * SECOND, HOUR = 60 * MINUTE, DAY = 24 * HOUR, WEEK = 7 * DAY, MONTH = 30 * DAY, YEAR = 365 * DAY;
  const MAX = 100 * YEAR, MIN_INTERVAL = 10 * SECOND;
  /** Milliseconds, or null if the text isn't a time. Like the plugin, "m" means minutes here. */
  function parseInterval(text) {
    if (text == null) return null;
    const t = String(text).trim().toLowerCase().replace(/(\d+)m(?![a-z])/g, "$1min");
    if (!t || t === "perm" || t === "permanent" || t === "forever") return null;
    const re = /(\d{1,9})(min|mins|mo|y|m|w|d|h|s)/g;
    let total = 0, end = 0, m;
    while ((m = re.exec(t))) {
      if (m.index !== end) return null;
      end = re.lastIndex;
      const unit = { y: YEAR, m: MONTH, mo: MONTH, w: WEEK, d: DAY, h: HOUR, min: MINUTE, mins: MINUTE }[m[2]] || SECOND;
      total += Number(m[1]) * unit;
      if (total > MAX) return null;
    }
    if (end !== t.length || total <= 0) return null;
    return total;
  }
  /** 90000 -> "1m 30s" (for hints). */
  function formatMs(ms) {
    if (ms == null) return "";
    const parts = [];
    for (const [u, n] of [["d", DAY], ["h", HOUR], ["m", MINUTE], ["s", SECOND]]) { const k = Math.floor(ms / n); if (k) { parts.push(k + u); ms -= k * n; } }
    return parts.join(" ") || "0s";
  }

  /** Removes empty lines at the start and end (YAML | blocks add them), keeping blank lines inside. Same as Announcement.clean. */
  function clean(message) {
    let lines = String(message).replace(/\r/g, "").split("\n");
    while (lines.length > 1 && !lines[0].trim()) lines.shift();
    while (lines.length > 1 && !lines[lines.length - 1].trim()) lines.pop();
    const m = lines.join("\n");
    return m.trim() ? m : "";
  }

  /* ---------- Model ---------- */
  function blankAnnouncement(id) {
    return { id: id || "new-announcement", enabled: true, interval: "10m", mode: "rotate", style: null, spacing: null, permission: "", worlds: [], messages: [""], extra: {} };
  }
  function blankDoc() {
    return { settings: { firstDelay: null, minGap: null, style: null, spacing: null, header: null, footer: null, sound: null }, extra: {}, announcements: [] };
  }
  const isMap = (v) => v != null && typeof v === "object" && !Array.isArray(v) && !(v instanceof Date);
  const scalarText = (v) => (v == null ? "" : v instanceof Date ? v.toISOString() : String(v));
  function boolOf(v) {
    if (typeof v === "boolean") return v;
    // YAML 1.1 (what the server's SnakeYAML reads) also treats these words as true/false.
    if (typeof v === "string" && /^(yes|on|y|true)$/i.test(v)) return true;
    if (typeof v === "string" && /^(no|off|n|false)$/i.test(v)) return false;
    return undefined;
  }

  /**
   * Reads announcements.yml text. Returns {doc, notes} where notes are things changed or not kept while reading
   * (strings). Throws an Error with a line number if the YAML itself can't be read.
   */
  function parse(text) {
    if (!jsyaml) throw new Error("The YAML reader (vendor/js-yaml) didn't load.");
    let data;
    try {
      data = jsyaml.load(String(text).replace(/^\uFEFF/, ""), { json: false });
    } catch (e) {
      const where = e.mark ? ` (line ${e.mark.line + 1}, column ${e.mark.column + 1})` : "";
      throw new Error("This isn't valid YAML" + where + ": " + (e.reason || e.message));
    }
    const notes = [];
    const doc = blankDoc();
    if (data == null) return { doc, notes: ["The file is empty."] };
    if (!isMap(data)) throw new Error("announcements.yml should be a set of settings (key: value), not a single value or list.");
    const s = doc.settings;
    const str = (key, field) => { if (key in data) s[field] = data[key] == null ? "" : scalarText(data[key]); };
    str("first-delay", "firstDelay"); str("min-gap", "minGap"); str("style", "style"); str("header", "header"); str("footer", "footer");
    if ("spacing" in data) {
      const b = boolOf(data.spacing);
      if (b === undefined) notes.push(`spacing '${scalarText(data.spacing)}' should be true or false, so it was left out (the plugin's default is true).`);
      else s.spacing = b;
    }
    if ("sound" in data) s.sound = readSounds(data.sound, notes);
    for (const k of Object.keys(data)) if (!TOP_KEYS.includes(k)) doc.extra[k] = data[k];

    const all = data.announcements;
    if (all != null && !isMap(all)) notes.push("announcements should be a list of named announcements, so none were read.");
    if (isMap(all)) {
      let ids = Object.keys(all);
      // JavaScript lists number-like keys ("123") first; put them back in the file's order.
      if (ids.some((id) => /^(0|[1-9]\d*)$/.test(id))) ids = fileOrder(String(text), ids);
      for (const id of ids) {
        const a = all[id], where = "announcements." + id;
        if (!isMap(a)) { notes.push(`${where} isn't a section with interval and messages, so it wasn't imported (the plugin skips it too).`); continue; }
        const ann = blankAnnouncement(id);
        ann.messages = [];
        if ("enabled" in a) {
          const b = boolOf(a.enabled);
          if (b === undefined) notes.push(`${where}.enabled '${scalarText(a.enabled)}' should be true or false. Using true, like the plugin.`);
          ann.enabled = b !== false;
        }
        ann.interval = "interval" in a ? scalarText(a.interval) : "";
        if ("mode" in a) {
          const mode = scalarText(a.mode).trim().toLowerCase();
          if (MODE_ALIASES[mode]) { notes.push(`${where}.mode '${mode}' was changed to '${MODE_ALIASES[mode]}' (the same thing).`); ann.mode = MODE_ALIASES[mode]; }
          else ann.mode = mode;
        }
        if ("style" in a && a.style != null && scalarText(a.style) !== "") ann.style = scalarText(a.style);
        if ("spacing" in a) {
          const b = boolOf(a.spacing);
          if (b === undefined) notes.push(`${where}.spacing should be true or false, so it was left out (the file's default is used).`);
          else ann.spacing = b;
        }
        if ("permission" in a) ann.permission = scalarText(a.permission);
        if ("worlds" in a && a.worlds != null) {
          if (Array.isArray(a.worlds)) ann.worlds = a.worlds.map(scalarText);
          else { ann.worlds = [scalarText(a.worlds)]; notes.push(`${where}.worlds should be a list; it was read as [${scalarText(a.worlds)}].`); }
        }
        // Like Cfg.linesFrom: a list (each item one message) or one text (each line becomes a message).
        if (Array.isArray(a.messages)) ann.messages = a.messages.map((m) => clean(m == null ? "" : isMap(m) || Array.isArray(m) ? JSON.stringify(m) : scalarText(m)));
        else if (a.messages != null && !isMap(a.messages)) {
          ann.messages = scalarText(a.messages).split("\n").map(clean).filter((m) => m);
          if (ann.messages.length > 1) notes.push(`${where}.messages was one text, so each line became its own message (that's how the plugin reads it).`);
        }
        if (!ann.messages.length) ann.messages = [""];
        for (const k of Object.keys(a)) if (!ANN_KEYS.includes(k)) ann.extra[k] = a[k];
        doc.announcements.push(ann);
      }
    }
    return { doc, notes };
  }

  /** Sorts announcement ids by where their key first appears under "announcements:" in the text. */
  function fileOrder(text, ids) {
    const lines = text.split(/\r?\n/);
    const start = lines.findIndex((l) => /^announcements\s*:/.test(l));
    const pos = new Map();
    for (let i = start + 1; start >= 0 && i < lines.length; i++) {
      const m = lines[i].match(/^\s+(?:"((?:[^"\\]|\\.)*)"|'((?:[^']|'')*)'|([^\s#'"-][^:#]*?))\s*:(\s|$)/);
      if (!m) continue;
      const k = m[1] != null ? m[1] : m[2] != null ? m[2].replace(/''/g, "'") : m[3];
      if (!pos.has(k)) pos.set(k, i);
    }
    const at = (id) => (pos.has(id) ? pos.get(id) : Infinity);
    return ids.slice().sort((a, b) => at(a) - at(b));
  }

  function readSounds(v, notes) {
    if (v == null) return [];
    if (typeof v === "string") return v.trim() ? [{ sound: v, volume: null, pitch: null, delayTicks: null, extra: {} }] : [];
    if (!Array.isArray(v)) { notes.push("sound should be a list of sounds, so it was left out."); return null; }
    const out = [];
    v.forEach((item, i) => {
      if (typeof item === "string") out.push({ sound: item, volume: null, pitch: null, delayTicks: null, extra: {} });
      else if (isMap(item)) {
        const num = (x) => (x == null || x === "" ? null : typeof x === "number" ? x : Number.isFinite(Number(x)) ? Number(x) : x);
        const extra = {};
        for (const k of Object.keys(item)) if (!["sound", "volume", "pitch", "delay-ticks"].includes(k)) extra[k] = item[k];
        out.push({ sound: scalarText(item.sound), volume: num(item.volume), pitch: num(item.pitch), delayTicks: num(item["delay-ticks"]), extra });
      } else notes.push(`sound ${i + 1} isn't a sound, so it was left out.`);
    });
    return out;
  }

  /* ---------- Checks ---------- */
  /**
   * Returns a list of {level: "error"|"warn", scope: "file"|index, field, message}.
   * Errors are things the plugin skips or replaces; warnings are worth a look.
   */
  function validate(doc, opts) {
    const styles = (opts && opts.styles) || DEFAULT_STYLES;
    const out = [];
    const add = (level, scope, field, message) => out.push({ level, scope, field, message });
    const s = doc.settings;
    const timeCheck = (v, field, label) => {
      if (v == null || v === "") return;
      if (String(v).trim() === "0") return;
      if (parseInterval(v) == null) add("error", "file", field, `${label} '${v}' isn't a time like 30s, 2m or 1h. The plugin would use its default.`);
    };
    timeCheck(s.firstDelay, "firstDelay", "first-delay");
    timeCheck(s.minGap, "minGap", "min-gap");
    if (s.style && !styles.includes(s.style.toLowerCase())) add("warn", "file", "style", `'${s.style}' isn't one of messages.yml's default styles. If you haven't added it there, the plugin uses 'announcement'.`);
    (s.sound || []).forEach((snd, i) => {
      const f = "sound:" + i;
      if (!snd.sound || !/^([a-z0-9_.-]+:)?[a-z0-9_./-]+$/.test(snd.sound.trim().toLowerCase())) add("error", "file", f, `Sound ${i + 1}: '${snd.sound || ""}' isn't a sound name like minecraft:block.note_block.chime. The plugin skips it.`);
      const range = (v, lo, hi, name) => { if (v != null && v !== "" && !(typeof v === "number" && v >= lo && v <= hi)) add("error", "file", f, `Sound ${i + 1}: ${name} should be a number from ${lo} to ${hi}.`); };
      range(snd.volume, 0, 10, "volume"); range(snd.pitch, 0.5, 2, "pitch"); range(snd.delayTicks, 0, 1200, "delay-ticks");
    });
    const seen = new Map();
    doc.announcements.forEach((a, i) => {
      if (!ID_RE.test(a.id)) add("error", i, "id", a.id ? "Names use letters, numbers, - and _ (up to 32). The plugin would skip this announcement." : "Give this announcement a name.");
      const lower = a.id;
      if (seen.has(lower)) add("error", i, "id", `Another announcement is also called '${a.id}'. Names must be different.`);
      else seen.set(lower, i);
      const ms = parseInterval(a.interval);
      if (!a.interval || !String(a.interval).trim()) add("error", i, "interval", "Set how often it's sent, like 30s, 10m or 1h. The plugin would skip it.");
      else if (ms == null) add("error", i, "interval", `'${a.interval}' isn't a time like 30s, 10m or 1h. The plugin would skip it.`);
      else if (ms < MIN_INTERVAL) add("error", i, "interval", "The shortest interval is 10s. The plugin would use 10s.");
      if (!MODES.includes(a.mode)) add("error", i, "mode", `Mode '${a.mode}' should be rotate, random or fixed. The plugin would use rotate.`);
      if (a.style && !styles.includes(String(a.style).toLowerCase())) add("warn", i, "style", `'${a.style}' isn't one of messages.yml's default styles. If you haven't added it there, the file's style is used.`);
      if (a.permission && /\s/.test(a.permission)) add("warn", i, "permission", "Permissions don't contain spaces.");
      if ((a.worlds || []).some((w) => !String(w).trim())) add("warn", i, "worlds", "There's an empty world name.");
      const filled = a.messages.filter((m) => clean(m));
      if (!filled.length) add("error", i, "messages", "Add at least one message. The plugin skips an announcement with none.");
      a.messages.forEach((m, k) => { if (!clean(m) && filled.length) add("warn", i, "message:" + k, "This message is empty, so the plugin leaves it out."); });
      if (a.mode === "fixed" && filled.length > 1) add("warn", i, "mode", "Fixed mode always sends the first message; the others are never sent.");
    });
    return out;
  }

  /* ---------- Writing YAML ---------- */
  const RESERVED = /^(true|false|yes|no|on|off|y|n|null|~)$/i;
  /** Characters YAML can't hold as they are (SnakeYAML's rules), or that would change on reading. */
  // eslint-disable-next-line no-control-regex
  // NEL, LS and PS are line breaks to a YAML 1.1 reader (the server's), so they are escaped too.
  // The u flag makes a surrogate pair (an emoji) one character, so only lone halves match.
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
  /** A map key: plain when it can't be read as anything but this text, otherwise quoted. */
  function key(k) {
    k = String(k);
    return /^[A-Za-z_][A-Za-z0-9_-]*$/.test(k) && !RESERVED.test(k) ? k : dq(k);
  }
  /** A one-line value: plain for simple words and times, quoted otherwise. */
  function scalar(v, opts) {
    if (v === null || v === undefined) return "null";
    if (typeof v === "boolean") return v ? "true" : "false";
    if (typeof v === "number") return Number.isFinite(v) ? String(v) : Number.isNaN(v) ? ".nan" : v > 0 ? ".inf" : "-.inf";
    if (v instanceof Date) return v.toISOString();
    const s = String(v);
    if (opts && opts.quote) return dq(s);
    if (/^[A-Za-z_][A-Za-z0-9_.\/-]*(:[A-Za-z0-9_.\/-]+)*$/.test(s) && !RESERVED.test(s)) return s;
    if (/^\d{1,9}[a-z]+(\d{1,9}[a-z]+)*$/i.test(s) && !/^\d+e\d*$/i.test(s) && !/^0[xob]/i.test(s)) return s; // times like 10m, 1h30m
    return dq(s);
  }
  /**
   * Lines for a string value after "key:" or "- ". Multi-line text becomes a | block so it reads like the
   * message; anything a block can't hold exactly falls back to a quoted string with escapes.
   */
  function textValue(s, indent, chomp) {
    s = String(s);
    if (!s.includes("\n")) return { inline: dq(s), lines: [] };
    const lines = s.split("\n");
    const blockSafe = !UNPRINTABLE.test(s) && !s.includes("\r") && !/^[ \t]/.test(lines[0]) && lines[0] !== "";
    if (!blockSafe) return { inline: dq(s), lines: [] };
    let header = "|";
    let body = lines;
    if (chomp === "keep-clip") {
      header = "|"; // messages: the plugin removes the line break the | adds (Announcement.clean)
    } else {
      const trailing = s.match(/\n*$/)[0].length;
      if (trailing === 0) header = "|-";
      else if (trailing === 1) { header = "|"; body = lines.slice(0, -1); }
      else { header = "|+"; body = lines.slice(0, -1); }
    }
    const pad = " ".repeat(indent);
    return { inline: header, lines: body.map((l) => (l === "" ? "" : pad + l)) };
  }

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
    } else if (typeof v === "string") {
      const t = textValue(v, indent + 2);
      out.push(head + " " + (t.lines.length ? t.inline : scalar(v)));
      out.push(...t.lines);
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
      out.push(pad + "- " + "[" + item.map((x) => (typeof x === "string" ? dq(x) : scalar(x))).join(", ") + "]");
    } else if (typeof item === "string") {
      const t = textValue(item, indent + 2);
      out.push(pad + "- " + (t.lines.length ? t.inline : scalar(item)));
      out.push(...t.lines);
    } else out.push(pad + "- " + (Array.isArray(item) ? "[]" : isMap(item) ? "{}" : scalar(item)));
  }

  /** Writes the whole file. Comments from an imported file are not kept; a short guide is written at the top. */
  function dump(doc) {
    const out = [
      "# ==============================================================",
      "#  PHUWMC Core - announcements",
      "# ==============================================================",
      "# Made with the PHUWMC Creator Studio Announcement Editor (studio/announcement-editor).",
      "# Apply changes with /announcements reload (or /phuwmc reload announcements).",
      "#",
      "# Times: 30s, 10m or 10min (minutes), 2h, 1h30m. The shortest interval is 10s.",
      "# mode: rotate = the messages in order; random = pick one; fixed = always the first.",
      "# Text uses MiniMessage. A message written with | can have several lines.",
      "",
    ];
    const s = doc.settings;
    const top = [];
    if (s.firstDelay != null) top.push("first-delay: " + scalar(s.firstDelay));
    if (s.minGap != null) top.push("min-gap: " + scalar(s.minGap));
    if (s.style != null) top.push("style: " + scalar(s.style));
    if (typeof s.spacing === "boolean") top.push("spacing: " + s.spacing);
    for (const [k, v] of [["header", s.header], ["footer", s.footer]]) {
      if (v == null) continue;
      const t = textValue(v, 2);
      top.push(k + ": " + t.inline, ...t.lines);
    }
    if (top.length) out.push(...top, "");
    const extraKeys = Object.keys(doc.extra || {});
    if (extraKeys.length) { for (const k of extraKeys) node(k, doc.extra[k], 0, out); out.push(""); }
    if (Array.isArray(s.sound)) {
      if (!s.sound.length) out.push("sound: []");
      else {
        out.push("sound:");
        for (const snd of s.sound) {
          out.push("  - sound: " + scalar(snd.sound || ""));
          if (snd.volume != null && snd.volume !== "") out.push("    volume: " + scalar(snd.volume));
          if (snd.pitch != null && snd.pitch !== "") out.push("    pitch: " + scalar(snd.pitch));
          if (snd.delayTicks != null && snd.delayTicks !== "") out.push("    delay-ticks: " + scalar(snd.delayTicks));
          for (const k of Object.keys(snd.extra || {})) node(k, snd.extra[k], 4, out);
        }
      }
      out.push("");
    }
    if (!doc.announcements.length) { out.push("announcements: {}"); return out.join("\n") + "\n"; }
    out.push("announcements:");
    doc.announcements.forEach((a, i) => {
      if (i) out.push("");
      out.push("  " + key(a.id) + ":");
      // enabled is always written: /announcements toggle finds and changes this line.
      out.push("    enabled: " + (a.enabled !== false));
      out.push("    interval: " + scalar(a.interval == null ? "" : String(a.interval)));
      out.push("    mode: " + scalar(a.mode == null ? "rotate" : String(a.mode)));
      if (a.style) out.push("    style: " + scalar(a.style));
      if (typeof a.spacing === "boolean") out.push("    spacing: " + a.spacing);
      if (a.permission) out.push("    permission: " + scalar(a.permission));
      if (a.worlds && a.worlds.length) out.push("    worlds: [" + a.worlds.map((w) => dq(w)).join(", ") + "]");
      for (const k of Object.keys(a.extra || {})) node(k, a.extra[k], 4, out);
      const msgs = a.messages.length ? a.messages : [""];
      out.push("    messages:");
      msgs.forEach((m, k) => {
        const t = textValue(m, 8, "keep-clip");
        if (t.lines.length && k < msgs.length - 1) { out.push("      - " + t.inline, ...t.lines, ""); }
        else out.push("      - " + t.inline, ...t.lines);
      });
    });
    // No blank line at the very end of a | block, so the file ends with one newline.
    while (out[out.length - 1] === "") out.pop();
    return out.join("\n") + "\n";
  }

  /** A plain, comparable copy of what the plugin would read (for tests and change detection). */
  function snapshot(doc) {
    return JSON.parse(JSON.stringify({
      settings: doc.settings, extra: doc.extra,
      announcements: doc.announcements.map((a) => ({ ...a, messages: a.messages.map(clean) })),
    }));
  }

  /** The plugin's own default file, used for "New" and the first visit. */
  const STARTER = [
    "first-delay: 2m",
    "min-gap: 30s",
    "style: announcement",
    "spacing: true",
    'header: ""',
    'footer: ""',
    "sound:",
    "  - sound: minecraft:block.note_block.chime",
    "    volume: 0.4",
    "    pitch: 1.4",
    "announcements:",
    "  discord:",
    "    enabled: true",
    "    interval: 10m",
    "    mode: rotate",
    "    messages:",
    "      - |",
    "        <brand><bold>PHUWMC</bold></brand> <dark_gray>»</dark_gray> <white>Discord",
    "        <gray>Join our Discord to stay up to date with server news!",
    "        <click:open_url:'%discord_link%'><hover:show_text:'<gray>Opens %discord_link%'><highlight><underlined>Click here to join</underlined></highlight></hover></click>",
    "      - |",
    "        <brand><bold>PHUWMC</bold></brand> <dark_gray>»</dark_gray> <white>Events",
    "        <gray>Event announcements and giveaways happen on our Discord first.",
    "        <click:run_command:'/discord'><highlight><underlined>Get the link with /discord</underlined></highlight></click>",
    "  rules:",
    "    enabled: true",
    "    interval: 15m",
    "    mode: fixed",
    "    messages:",
    "      - |",
    "        <brand><bold>PHUWMC</bold></brand> <dark_gray>»</dark_gray> <white>Rules",
    "        <gray>Please be kind, don't grief and don't spam. <click:run_command:'/rules'><hover:show_text:'<gray>Read the rules'><highlight>/rules</highlight></hover></click>",
    "  tips:",
    "    enabled: true",
    "    interval: 20m",
    "    mode: rotate",
    "    spacing: false",
    "    messages:",
    '      - "<prefix:announcement><accent>Tip:</accent> <gray>Earn XP and level up just by playing. Check yours with <highlight>/level</highlight>."',
    '      - "<prefix:announcement><accent>Tip:</accent> <gray>Every 50 chat messages earn a <accent>Community Reward</accent>."',
    '      - "<prefix:announcement><accent>Tip:</accent> <gray>See who has played the most with <highlight>/playtimetop</highlight>."',
  ].join("\n") + "\n";

  return {
    MODES, DEFAULT_STYLES, DEFAULTS, ID_RE, MIN_INTERVAL, STARTER,
    parseInterval, formatMs, clean, parse, validate, dump, snapshot, blankAnnouncement, blankDoc,
    _internal: { dq, key, scalar, textValue },
  };
});
