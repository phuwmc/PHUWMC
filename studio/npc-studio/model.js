/* PHUWMC Creator Studio - NPC Studio model: reads, checks and writes the plugin's npcs.yml.
   No DOM here, so Node can load it too (the round-trip test does):
     const NM = require("./model.js"); const doc = NM.parse(text).doc; NM.dump(doc);
   The rules follow src/main/java/com/phuwmc/core/npcs/NpcModule.java (load and save) and NpcCommand.java.

   The server reads this file with SnakeYAML, which is YAML 1.1 (yes/on are true, 012 is octal...), while js-yaml
   is YAML 1.2. So the file is read with a schema that keeps every unquoted value as its text, and this file
   decides what it means the way SnakeYAML would. Blocks the Studio doesn't edit (equipment items, unknown keys)
   keep that text and are written back as they were read, so an item saved by /npc equip comes back the same. */
(function (root, factory) {
  if (typeof module === "object" && module.exports) module.exports = factory(require("../vendor/js-yaml-4.2.0/js-yaml.min.js"));
  else root.NpcModel = factory(root.jsyaml);
})(typeof self !== "undefined" ? self : this, function (jsyaml) {
  "use strict";

  const POSES = ["standing", "crouching", "swimming", "sleeping", "sitting", "spin"];
  /** The slots /npc equip uses (EquipmentSlot names, lower case). */
  const SLOTS = ["hand", "off_hand", "head", "chest", "legs", "feet"];
  /** Every EquipmentSlot the server knows; the plugin skips other names. */
  const ALL_SLOTS = SLOTS.concat(["body", "saddle"]);
  const ID_RE = /^[a-z0-9_-]{1,32}$/;
  const SKIN_RE = /^[A-Za-z0-9_]{1,16}$/;
  const SOUND_RE = /^([a-z0-9_.-]+:)?[a-z0-9_.\/-]+$/;
  const DEFAULTS = { name: "", skin: "", pose: "standing", lookAtPlayers: true, lookRange: 8, showName: true, hologramHeight: 0.5, greet: false, clickSound: "", cooldown: 1 };
  const RANGES = { lookRange: [1, 64, "look-range"], hologramHeight: [-2, 5, "hologram-height"], cooldown: [0, 3600, "cooldown"] };
  const NPC_KEYS = ["location", "name", "skin", "pose", "look-at-players", "look-range", "show-name", "equipment", "commands", "messages", "hologram", "hologram-height", "greet", "greeting", "click-sound", "cooldown"];
  const LOC_KEYS = ["==", "world", "x", "y", "z", "pitch", "yaw"];
  const LOCATION_TYPE = "org.bukkit.Location";
  const ITEM_TYPE = "org.bukkit.inventory.ItemStack";
  /** Placeholders that need a player. Holograms are drawn once for everyone, so these stay as written there. */
  const PLAYER_PLACEHOLDERS = ["player_name", "player_displayname", "player_name_colored", "player_ping", "player_world", "rank", "rank_name", "rank_id", "rank_prefix", "rank_tag", "rank_tags", "rank_prefix_only", "rank_color", "afk"];
  const COMMON_SOUNDS = ["minecraft:entity.villager.yes", "minecraft:entity.villager.trade", "minecraft:entity.villager.ambient", "minecraft:block.note_block.pling", "minecraft:block.note_block.chime", "minecraft:entity.experience_orb.pickup", "minecraft:entity.player.levelup", "minecraft:ui.button.click", "minecraft:block.amethyst_block.chime", "minecraft:entity.item.pickup"];

  /* ================= Reading YAML the way SnakeYAML does ================= */
  /** Marks a value that was written without quotes; its text is kept exactly. */
  const PLAIN = "\u0000plain";
  const plainOf = (text) => ({ [PLAIN]: String(text) });
  const isPlain = (v) => v != null && typeof v === "object" && !Array.isArray(v) && Object.prototype.hasOwnProperty.call(v, PLAIN) && Object.keys(v).length === 1;
  const isMap = (v) => v != null && typeof v === "object" && !Array.isArray(v) && !(v instanceof Date) && !isPlain(v) && !(v instanceof String);

  let SCHEMA = null;
  function schema() {
    if (SCHEMA) return SCHEMA;
    const T = jsyaml.types;
    // Every unquoted scalar becomes a String object holding its text (merge keys "<<" still merge).
    const plain = new jsyaml.Type("tag:yaml.org,2002:phuwmc-plain", { kind: "scalar", resolve: () => true, construct: (d) => new String(d) }); // eslint-disable-line no-new-wrappers
    SCHEMA = jsyaml.FAILSAFE_SCHEMA.extend({ implicit: [T.merge, plain], explicit: [T.null, T.bool, T.int, T.float, T.timestamp, T.binary, T.omap, T.pairs, T.set] });
    return SCHEMA;
  }

  /* YAML 1.1 resolver (SnakeYAML's Resolver patterns). */
  const R11 = {
    bool: /^(?:yes|Yes|YES|no|No|NO|true|True|TRUE|false|False|FALSE|on|On|ON|off|Off|OFF)$/,
    int: /^(?:[-+]?0b_*[0-1]+[0-1_]*|[-+]?0_*[0-7]+[0-7_]*|[-+]?(?:0|[1-9][0-9_]*)|[-+]?0x_*[0-9a-fA-F]+[0-9a-fA-F_]*|[-+]?[1-9][0-9_]*(?::[0-5]?[0-9])+)$/,
    float: /^(?:[-+]?(?:\.[0-9]+|[0-9_]+(?:\.[0-9_]*)?)(?:[eE][-+]?[0-9]+)?|[-+]?[0-9][0-9_]*(?::[0-5]?[0-9])+\.[0-9_]*|[-+]?\.(?:inf|Inf|INF)|\.(?:nan|NaN|NAN))$/,
    null: /^(?:~|null|Null|NULL|)$/,
    timestamp: /^(?:[0-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]|[0-9][0-9][0-9][0-9]-[0-9][0-9]?-[0-9][0-9]?(?:[Tt]|[ \t]+)[0-9][0-9]?:[0-9][0-9]:[0-9][0-9](?:\.[0-9]*)?(?:[ \t]*(?:Z|[-+][0-9][0-9]?(?::[0-9][0-9])?))?)$/,
  };
  function sexagesimal(t) { return t.split(":").reduce((acc, p) => acc * 60 + Number(p), 0); }
  /** What SnakeYAML makes of an unquoted scalar: {type: null|bool|int|float|timestamp|str, value}. */
  function resolve11(text) {
    const t = String(text);
    if (R11.null.test(t)) return { type: "null", value: null };
    if (R11.bool.test(t)) return { type: "bool", value: /^(yes|true|on)$/i.test(t) };
    if (R11.int.test(t)) {
      let s = t.replace(/_/g, ""), sign = 1;
      if (s[0] === "-" || s[0] === "+") { if (s[0] === "-") sign = -1; s = s.slice(1); }
      let v;
      if (s.includes(":")) v = sexagesimal(s);
      else if (/^0b/.test(s)) v = parseInt(s.slice(2), 2);
      else if (/^0x/i.test(s)) v = parseInt(s.slice(2), 16);
      else if (s.length > 1 && s[0] === "0") v = parseInt(s, 8);
      else v = Number(s);
      return { type: "int", value: sign * v };
    }
    if (R11.float.test(t)) {
      let s = t.replace(/_/g, ""), sign = 1;
      if (/\.(inf|nan)$/i.test(s)) return { type: "float", value: /nan/i.test(s) ? NaN : s[0] === "-" ? -Infinity : Infinity };
      if (s[0] === "-" || s[0] === "+") { if (s[0] === "-") sign = -1; s = s.slice(1); }
      return { type: "float", value: sign * (s.includes(":") ? sexagesimal(s.split(".")[0]) + Number("0." + (s.split(".")[1] || "0")) : Number(s)) };
    }
    if (R11.timestamp.test(t)) return { type: "timestamp", value: t };
    return { type: "str", value: t };
  }
  /** A value from the plain-keeping reader, as {type, value} (quoted text is always a string). */
  function typed(v) {
    if (v instanceof String) return resolve11(String(v));
    if (v === null || v === undefined) return { type: "null", value: null };
    if (typeof v === "string") return { type: "str", value: v };
    if (typeof v === "boolean") return { type: "bool", value: v };
    if (typeof v === "number") return { type: Number.isInteger(v) ? "int" : "float", value: v };
    if (v instanceof Date) return { type: "timestamp", value: v.toISOString() };
    if (Array.isArray(v)) return { type: "list", value: v };
    return { type: "map", value: v };
  }
  /** Java's Double.toString, near enough for notes and getString(). */
  function javaDouble(n) {
    if (Number.isNaN(n)) return "NaN";
    if (!Number.isFinite(n)) return n > 0 ? "Infinity" : "-Infinity";
    if (Number.isInteger(n) && Math.abs(n) < 1e7) return n.toFixed(1);
    const a = Math.abs(n);
    if (a >= 1e-3 && a < 1e7) return String(n);
    const [m, e] = n.toExponential().split("e");
    return (m.includes(".") ? m : m + ".0") + "E" + Number(e);
  }
  /** What Bukkit's getString() gives for a value (null when it isn't a scalar). */
  function javaString(t) {
    switch (t.type) {
      case "str": case "timestamp": return t.value;
      case "bool": return t.value ? "true" : "false";
      case "int": return String(t.value);
      case "float": return javaDouble(t.value);
      default: return null;
    }
  }
  /** A JSON-safe copy of a block the Studio doesn't edit, keeping unquoted values as their text. */
  function toTree(v) {
    if (v instanceof String) return plainOf(String(v));
    if (v === null || v === undefined) return null;
    if (typeof v === "string") return v;
    if (typeof v === "boolean") return plainOf(v ? "true" : "false");
    if (typeof v === "number") return plainOf(Number.isInteger(v) ? String(v) : javaDouble(v));
    if (v instanceof Date) return plainOf(v.toISOString());
    if (Array.isArray(v)) return v.map(toTree);
    if (typeof v === "object" && typeof v.length === "number" && typeof v.byteLength === "number") return Array.from(v).map((b) => plainOf(String(b))); // !!binary
    const out = {};
    for (const k of Object.keys(v)) out[k] = toTree(v[k]);
    return out;
  }
  /** Readable text of a kept value (for the equipment list). */
  function treeText(v) {
    if (isPlain(v)) return v[PLAIN];
    if (v == null) return "";
    return typeof v === "object" ? JSON.stringify(v) : String(v);
  }

  /* ================= Model ================= */
  function blankLocation() { return { world: "world", x: 0.5, y: 64, z: 0.5, yaw: 0, pitch: 0, extra: {} }; }
  function blankNpc(id) {
    return {
      id: id || "npc", location: blankLocation(), name: "<white>" + (id || "npc"), skin: "", pose: "standing", lookAtPlayers: true, lookRange: 8, showName: true,
      equipment: {}, commands: [], messages: [], hologram: [], hologramHeight: 0.5, greet: false, greeting: [], clickSound: "", cooldown: 1, extra: {},
    };
  }
  function blankDoc() { return { npcs: [], extra: {} }; }

  /**
   * Reads npcs.yml text. Returns {doc, notes}; notes are things changed or worth knowing from reading (strings).
   * Throws an Error with a line number if the YAML itself can't be read.
   */
  function parse(text) {
    if (!jsyaml) throw new Error("The YAML reader (vendor/js-yaml) didn't load.");
    text = String(text).replace(/^﻿/, "");
    let data;
    try {
      data = jsyaml.load(text, { schema: schema() });
    } catch (e) {
      const where = e.mark ? ` (line ${e.mark.line + 1}, column ${e.mark.column + 1})` : "";
      throw new Error("This isn't valid YAML" + where + ": " + (e.reason || e.message));
    }
    const notes = [];
    const doc = blankDoc();
    if (data == null || (data instanceof String && R11.null.test(String(data)))) return { doc, notes: ["The file is empty."] };
    if (!isMap(data)) throw new Error("npcs.yml should be a set of settings (key: value) with an npcs: section, not a single value or list.");
    for (const k of Object.keys(data)) if (k !== "npcs") doc.extra[k] = toTree(data[k]);
    const all = data.npcs;
    if (all == null || all instanceof String) {
      if (all instanceof String && !R11.null.test(String(all))) notes.push("npcs should be a section of named NPCs, so none were read.");
      else if (!("npcs" in data)) notes.push("There's no npcs: section, so there are no NPCs yet.");
      return { doc, notes };
    }
    if (!isMap(all)) { notes.push("npcs should be a section of named NPCs, so none were read."); return { doc, notes }; }
    const scan = scanIds(text);
    let ids = Object.keys(all);
    // JavaScript lists number-like keys ("123") first; put them back in the file's order.
    if (ids.some((id) => /^(0|[1-9]\d*)$/.test(id))) ids = ids.slice().sort((a, b) => (scan.pos.has(a) ? scan.pos.get(a) : Infinity) - (scan.pos.has(b) ? scan.pos.get(b) : Infinity));
    for (const id of ids) {
      const s = all[id], where = "npcs." + id;
      if (scan.plainKeys.has(id)) {
        const r = resolve11(id);
        if (r.type !== "str") notes.push(`${where}: the id ${id} has no quotes, so the server reads it as '${r.type === "null" ? "null" : javaString(r)}'. The export puts it in quotes.`);
      }
      if (!isMap(s)) { notes.push(`${where} isn't a section with a location, so it wasn't imported (the plugin skips it too).`); continue; }
      doc.npcs.push(readNpc(id, s, where, notes));
    }
    return { doc, notes };
  }

  /** Where each NPC id appears under "npcs:" and which ids were written without quotes. */
  function scanIds(text) {
    const lines = text.split(/\r?\n/), pos = new Map(), plainKeys = new Set();
    const start = lines.findIndex((l) => /^npcs\s*:\s*(#.*)?$/.test(l));
    if (start < 0) return { pos, plainKeys };
    let indent = -1;
    for (let i = start + 1; i < lines.length; i++) {
      const l = lines[i];
      if (!l.trim() || /^\s*#/.test(l)) continue;
      const ind = l.match(/^ */)[0].length;
      if (ind === 0) break;
      if (indent < 0) indent = ind;
      if (ind !== indent) continue;
      const m = l.slice(ind).match(/^(?:"((?:[^"\\]|\\.)*)"|'((?:[^']|'')*)'|([^\s#'"?][^#]*?))\s*:(\s|$)/);
      if (!m) continue;
      let k;
      if (m[1] != null) { try { k = JSON.parse('"' + m[1] + '"'); } catch (e) { k = m[1]; } } else if (m[2] != null) k = m[2].replace(/''/g, "'");
      else { k = m[3]; plainKeys.add(k); }
      if (!pos.has(k)) pos.set(k, i);
    }
    return { pos, plainKeys };
  }

  function readNpc(id, s, where, notes) {
    const n = blankNpc(id);
    n.name = "";
    const get = (k) => typed(s[k]);
    /** getString(key, def): any scalar as text; lists and sections give the default. */
    const str = (k, def) => {
      if (!(k in s)) return def;
      const t = get(k);
      if (t.type === "null") return def;
      const v = javaString(t);
      if (v == null) { notes.push(`${where}.${k} should be text, so the plugin uses '${def}'.`); return def; }
      if (t.type !== "str") notes.push(`${where}.${k} ${treeText(toTree(s[k]))} has no quotes, so the server reads it as the text '${v}'. The export writes it in quotes.`);
      return v;
    };
    /** getBoolean: only true/false (yes/on/no/off too, unquoted) count. */
    const bool = (k, def) => {
      if (!(k in s)) return def;
      const t = get(k);
      if (t.type === "bool") return t.value;
      if (t.type === "null") return def;
      if (t.type === "str" && R11.bool.test(t.value.trim())) {
        const b = /^(yes|true|on)$/i.test(t.value.trim());
        notes.push(`${where}.${k} "${t.value}" is in quotes, so the server ignores it and uses ${def}. It's now ${b}, written without quotes.`);
        return b;
      }
      notes.push(`${where}.${k} '${treeText(toTree(s[k]))}' should be true or false, so the plugin uses ${def}. It's now ${def}.`);
      return def;
    };
    /** getDouble: only numbers count. A number in quotes is ignored by the server. */
    const num = (k, def) => {
      if (!(k in s)) return def;
      const t = get(k);
      if (t.type === "int" || t.type === "float") return t.value;
      if (t.type === "null") return def;
      if (t.type === "str" && t.value.trim() !== "" && Number.isFinite(Number(t.value))) {
        notes.push(`${where}.${k} "${t.value}" is in quotes, so the server ignores it and uses ${def}. It's now the number ${Number(t.value)}.`);
        return Number(t.value);
      }
      const text = javaString(t);
      if (text == null) { notes.push(`${where}.${k} should be a number, so the plugin uses ${def}. It's now ${def}.`); return def; }
      notes.push(`${where}.${k} '${text}' isn't a number, so the plugin uses ${def}. It's marked to fix.`);
      return text;
    };
    /** getStringList: the scalar items of a list as text (sections and lists inside are skipped). */
    const list = (k) => {
      if (!(k in s) || s[k] == null) return [];
      const t = get(k);
      if (t.type === "null") return [];
      if (t.type !== "list") {
        const v = javaString(t);
        if (v == null) { notes.push(`${where}.${k} should be a list of lines, so it was left out (the plugin ignores it too).`); return []; }
        notes.push(`${where}.${k} was one text, not a list. The plugin ignores that, so it's now a list with that one line.`);
        return [v];
      }
      const out = [];
      t.value.forEach((item, i) => {
        const ti = typed(item);
        if (ti.type === "null") { notes.push(`${where}.${k} line ${i + 1} is empty (null), so it was left out (the plugin skips it too).`); return; }
        const v = javaString(ti);
        if (v == null) { notes.push(`${where}.${k} line ${i + 1} is a section or list, not text, so it was left out (the plugin skips it too).`); return; }
        out.push(v);
      });
      return out;
    };

    // Location: Bukkit's serialized Location (a section with ==: org.bukkit.Location).
    const loc = s.location;
    if (!isMap(loc)) {
      notes.push(`${where} has no location, so the plugin would skip it. Set one under Location.`);
      n.location = { world: "", x: null, y: null, z: null, yaw: 0, pitch: 0, extra: {} };
    } else {
      const L = n.location = { world: "", x: null, y: null, z: null, yaw: null, pitch: null, extra: {} };
      const type = typed(loc["=="]);
      if (!("==" in loc)) notes.push(`${where}.location had no '==: ${LOCATION_TYPE}' line, so the server couldn't read it as a location. The export adds it.`);
      else if (javaString(type) !== LOCATION_TYPE) notes.push(`${where}.location '==' was '${javaString(type)}'. It's now ${LOCATION_TYPE}, which the server needs.`);
      const w = typed(loc.world);
      if (w.type === "str") L.world = w.value;
      else if (w.type !== "null") { L.world = javaString(w) || ""; notes.push(`${where}.location.world ${L.world} has no quotes, so the server doesn't read it as a world name. The export writes it in quotes.`); }
      for (const k of ["x", "y", "z", "yaw", "pitch"]) {
        const t = typed(loc[k]);
        if (t.type === "int" || t.type === "float") L[k] = t.value;
        else if (t.type === "null") L[k] = k === "yaw" || k === "pitch" ? 0 : null;
        else if (t.type === "str" && t.value.trim() !== "" && Number.isFinite(Number(t.value))) L[k] = Number(t.value);
        else { L[k] = javaString(t) == null ? "" : javaString(t); }
      }
      for (const k of Object.keys(loc)) if (!LOC_KEYS.includes(k)) L.extra[k] = toTree(loc[k]);
    }
    n.name = str("name", "");
    n.skin = str("skin", "");
    n.pose = str("pose", "standing").toLowerCase();
    n.lookAtPlayers = bool("look-at-players", true);
    n.lookRange = num("look-range", 8);
    n.showName = bool("show-name", true);
    // Equipment: items kept exactly as read; only the slots are looked at.
    if ("equipment" in s && s.equipment != null && !(s.equipment instanceof String && R11.null.test(String(s.equipment)))) {
      if (isMap(s.equipment)) for (const slot of Object.keys(s.equipment)) n.equipment[slot] = toTree(s.equipment[slot]);
      else notes.push(`${where}.equipment should be a section of items by slot, so it was left out (the plugin ignores it too).`);
    }
    // Commands: a list of {as, command}; items without a command are skipped by the plugin.
    if ("commands" in s && s.commands != null) {
      const t = get("commands");
      if (t.type === "list") {
        t.value.forEach((m, i) => {
          if (!isMap(m)) { notes.push(`${where}.commands item ${i + 1} isn't an {as, command} pair, so it was left out (the plugin skips it too).`); return; }
          const c = typed(m.command);
          if (c.type === "null" || javaString(c) == null) { notes.push(`${where}.commands item ${i + 1} has no command, so it was left out (the plugin skips it too).`); return; }
          const a = typed(m.as);
          const as = a.type === "null" ? "player" : (javaString(a) || "player").toLowerCase();
          const others = Object.keys(m).filter((k) => k !== "as" && k !== "command");
          if (others.length) notes.push(`${where}.commands item ${i + 1}: ${others.join(", ")} isn't used by the plugin, so it was left out.`);
          n.commands.push({ as, command: javaString(c) });
        });
      } else if (t.type !== "null") notes.push(`${where}.commands should be a list of {as, command}, so it was left out (the plugin ignores it too).`);
    }
    n.messages = list("messages");
    n.hologram = list("hologram");
    n.hologramHeight = num("hologram-height", 0.5);
    n.greet = bool("greet", false);
    n.greeting = list("greeting");
    n.clickSound = str("click-sound", "");
    n.cooldown = num("cooldown", 1);
    for (const k of Object.keys(s)) if (!NPC_KEYS.includes(k)) n.extra[k] = toTree(s[k]);
    return n;
  }

  /* ================= Checks ================= */
  const isNum = (v) => typeof v === "number" && Number.isFinite(v);
  const fmt = (v) => (isNum(v) ? String(v) : v == null || v === "" ? "(empty)" : String(v));
  /** Placeholders used in a text, lower case. */
  const placeholders = (t) => [...String(t).matchAll(/%([a-zA-Z0-9_:\-]+)%/g)].map((m) => m[1].toLowerCase());

  /**
   * Returns a list of {level: "error"|"warn", scope: index, field, message}.
   * Errors are things the plugin skips, refuses or changes; warnings are worth a look.
   */
  function validate(doc) {
    const out = [];
    const add = (level, scope, field, message) => out.push({ level, scope, field, message });
    const seen = new Map();
    for (const n of doc.npcs) { const low = String(n.id).toLowerCase(); seen.set(low, (seen.get(low) || 0) + 1); }
    doc.npcs.forEach((n, i) => {
      if (!n.id) add("error", i, "id", "Give this NPC an id.");
      else if (n.id !== n.id.toLowerCase() && ID_RE.test(n.id.toLowerCase())) add("error", i, "id", `Ids are lower case. The plugin reads '${n.id}' as '${n.id.toLowerCase()}'.`);
      else if (!ID_RE.test(n.id)) add("error", i, "id", n.id.length > 32 ? "Ids are up to 32 characters." : "Ids use a-z, 0-9, - and _ only (no spaces). /npc create would refuse it.");
      const low = String(n.id).toLowerCase();
      if (n.id && seen.get(low) > 1) add("error", i, "id", `Another NPC is also called '${low}'. Ids must be different (the plugin keeps only the last).`);

      const L = n.location || {};
      if (!L.world || !String(L.world).trim()) add("error", i, "loc-world", "Set the world. Without one the plugin skips this NPC.");
      else if (/\s/.test(L.world)) add("warn", i, "loc-world", "World names don't usually have spaces.");
      for (const k of ["x", "y", "z"]) {
        if (!isNum(L[k])) add("error", i, "loc-" + k, `${k.toUpperCase()} should be a number${L[k] === null || L[k] === "" ? "" : ` ('${fmt(L[k])}' isn't one)`}. The plugin would use 0.`);
      }
      if (isNum(L.x) && Math.abs(L.x) > 29999984) add("warn", i, "loc-x", "That's past the edge of the world (±29,999,984).");
      if (isNum(L.z) && Math.abs(L.z) > 29999984) add("warn", i, "loc-z", "That's past the edge of the world (±29,999,984).");
      if (isNum(L.y) && (L.y < -2048 || L.y > 2048)) add("warn", i, "loc-y", "That's far outside the usual build height (-64 to 320).");
      for (const k of ["yaw", "pitch"]) if (!isNum(L[k])) add("error", i, "loc-" + k, `${k === "yaw" ? "Yaw" : "Pitch"} should be a number. The plugin would use 0.`);
      if (isNum(L.pitch) && (L.pitch < -90 || L.pitch > 90)) add("warn", i, "loc-pitch", "Pitch goes from -90 (looking up) to 90 (looking down).");

      if (n.skin && !SKIN_RE.test(n.skin)) add("error", i, "skin", "A skin is a player name: 1-16 letters, numbers and _. Leave it empty for the default skin.");
      if (!POSES.includes(n.pose)) add("error", i, "pose", `Pose '${n.pose}' should be one of ${POSES.join(", ")}. The plugin would use standing.`);
      if (n.showName && !String(n.name).trim()) add("warn", i, "name", "Show name is on, but there's no name, so nothing shows.");
      for (const [f, [lo, hi, label]] of Object.entries(RANGES)) {
        const v = n[f];
        if (!isNum(v)) add("error", i, f, `${label} should be a number from ${lo} to ${hi}. The plugin would use ${DEFAULTS[f]}.`);
        else if (v < lo || v > hi) add("error", i, f, `${label} goes from ${lo} to ${hi}. The plugin would use ${v < lo ? lo : hi}.`);
      }
      if (isNum(n.cooldown) && n.cooldown >= 0 && n.cooldown < 0.25) add("warn", i, "cooldown", "The plugin waits at least 0.25 seconds between one player's clicks anyway.");
      if (n.clickSound && !SOUND_RE.test(n.clickSound.trim().toLowerCase())) add("error", i, "clickSound", `'${n.clickSound}' isn't a sound name like minecraft:entity.villager.yes. The plugin plays nothing.`);

      n.commands.forEach((c, k) => {
        if (c.as !== "player" && c.as !== "console") add("error", i, "cmd:" + k, `Run as '${c.as}' should be player or console. The plugin runs it as the player.`);
        if (!String(c.command).trim() || String(c.command).trim() === "/") add("error", i, "cmd:" + k, "Write the command to run.");
        else if (/[\r\n]/.test(c.command)) add("error", i, "cmd:" + k, "A command is one line.");
        else {
          const other = placeholders(c.command).filter((p) => p !== "player");
          if (other.length) add("warn", i, "cmd:" + k, `Commands only fill in %player% (who clicked); %${other[0]}% is run as written.`);
        }
      });
      const lineChecks = (field, label, lines, ctx) => lines.forEach((t, k) => {
        if (ctx !== "hologram" && !String(t).trim()) add("warn", i, field + ":" + k, `This ${label} is empty, so it sends a blank line.`);
        const ph = placeholders(t);
        if (ctx !== "hologram" && ph.includes("player")) add("warn", i, field + ":" + k, "%player% only works in commands. Use %player_name% here.");
        if (ctx === "hologram") {
          const p = ph.find((x) => PLAYER_PLACEHOLDERS.includes(x) || x === "player");
          if (p) add("warn", i, field + ":" + k, `Holograms are the same for everyone, so %${p}% isn't filled in (it shows as written).`);
        }
      });
      lineChecks("msg", "message", n.messages, "message");
      lineChecks("holo", "line", n.hologram, "hologram");
      lineChecks("greeting", "greeting", n.greeting, "message");
      if (n.greet && !n.greeting.length) add("warn", i, "greeting", "Greet is on but there's no greeting, so it only waves.");
      if (!n.greet && n.greeting.length) add("warn", i, "greeting", "There's a greeting, but greet is off, so it isn't sent.");

      for (const slot of Object.keys(n.equipment || {})) {
        if (!ALL_SLOTS.includes(slot.toLowerCase())) add("error", i, "equip:" + slot, `'${slot}' isn't an equipment slot (${SLOTS.join(", ")}). The plugin skips it.`);
        else {
          const item = n.equipment[slot];
          if (!isMap(item) || treeText(item["=="]) !== ITEM_TYPE) add("warn", i, "equip:" + slot, `This doesn't look like an item saved by the server (no '==: ${ITEM_TYPE}'). The plugin skips it.`);
        }
      }
    });
    return out;
  }

  /* ================= Writing YAML ================= */
  const RESERVED = /^(true|false|yes|no|on|off|y|n|null|~)$/i;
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
  const SAFE_PLAIN = /^[A-Za-z_][A-Za-z0-9_.\/-]*(:[A-Za-z0-9_.\/-]+)*$/;
  /** A map key: plain when YAML 1.1 can only read it as this text, otherwise quoted. "==" stays plain like Bukkit writes it. */
  function key(k) {
    k = String(k);
    if (k === "==") return k;
    return SAFE_PLAIN.test(k) && !RESERVED.test(k) ? k : dq(k);
  }
  /** Text: plain for simple names (world, sound, pose), quoted otherwise. */
  function scalar(v) {
    if (v === null || v === undefined) return "null";
    if (typeof v === "boolean") return v ? "true" : "false";
    if (typeof v === "number") return float(v);
    const s = String(v);
    return SAFE_PLAIN.test(s) && !RESERVED.test(s) ? s : dq(s);
  }
  /** Numbers like Bukkit writes doubles (64.0, 0.5), in a form YAML 1.1 reads as a float. */
  function float(n) {
    if (Number.isNaN(n)) return ".nan";
    if (!Number.isFinite(n)) return n > 0 ? ".inf" : "-.inf";
    if (Object.is(n, -0)) return "-0.0";
    if (Number.isInteger(n) && Math.abs(n) < 1e15) return n.toFixed(1);
    let s = String(n);
    if (/e/.test(s) && !/\./.test(s.split("e")[0])) s = s.replace("e", ".0e");
    return s;
  }
  /** A number field: a number, null, or text that isn't a number (kept so the check can point at it). */
  const numText = (v) => (typeof v === "number" ? float(v) : v === null || v === undefined ? "null" : dq(v));

  /** Writes a kept value after `head` ("    key:" or "    -", starting at column `indent`), on as many lines as it needs. */
  function emit(v, indent, out, head) {
    const pad = " ".repeat(indent + 2);
    const compact = /-$/.test(head);
    const nested = (lines) => { out.push(head + " " + lines[0].slice(indent + 2)); out.push(...lines.slice(1)); };
    if (v === null || v === undefined) out.push(head); // an empty value, read back as null
    else if (isPlain(v)) {
      const t = v[PLAIN];
      out.push(head + " " + (/[\r\n]/.test(t) || t === "" ? dq(t) : t));
    } else if (Array.isArray(v)) {
      if (!v.length) { out.push(head + " []"); return; }
      const lines = [];
      v.forEach((item) => emit(item, indent + 2, lines, pad + "-"));
      if (compact) nested(lines); else { out.push(head); out.push(...lines); }
    } else if (isMap(v)) {
      const keys = Object.keys(v);
      if (!keys.length) { out.push(head + " {}"); return; }
      const lines = [];
      keys.forEach((k) => emit(v[k], indent + 2, lines, pad + key(k) + ":"));
      if (compact) nested(lines); else { out.push(head); out.push(...lines); }
    } else if (typeof v === "string") out.push(head + " " + dq(v));
    else out.push(head + " " + scalar(v));
  }
  const textList = (k, list, out) => {
    if (!list.length) { out.push(`    ${k}: []`); return; }
    out.push(`    ${k}:`);
    for (const t of list) out.push("      - " + dq(t));
  };

  const HEADER = [
    "# PHUWMC NPCs. Made with the PHUWMC Creator Studio NPC Studio (studio/npc-studio).",
    "# Put it in plugins/PHUWMC/ and run /npc reload. /npc commands in game change this file too.",
    "# Each NPC: location, name (MiniMessage), skin (a player name), pose (" + POSES.join(", ") + "),",
    "# look-at-players, look-range, show-name, equipment, commands (as: player|console, %player% = who clicked), messages,",
    "# hologram (lines above it), hologram-height, greet + greeting (wave and say hello when someone walks up),",
    "# click-sound, cooldown (seconds between one player's clicks).",
  ];

  /** Writes the whole file. Comments from an imported file are not kept; a short guide is written at the top. */
  function dump(doc) {
    const out = HEADER.slice();
    const extraKeys = Object.keys(doc.extra || {});
    for (const k of extraKeys) emit(doc.extra[k], 0, out, key(k) + ":");
    if (!doc.npcs.length) { out.push("npcs: {}"); return out.join("\n") + "\n"; }
    out.push("npcs:");
    for (const n of doc.npcs) {
      const L = n.location || blankLocation();
      out.push("  " + key(n.id) + ":");
      out.push("    location:");
      out.push("      ==: " + LOCATION_TYPE);
      out.push("      world: " + scalar(L.world == null ? "" : String(L.world)));
      for (const k of ["x", "y", "z", "pitch", "yaw"]) out.push(`      ${k}: ${numText(L[k])}`);
      for (const k of Object.keys(L.extra || {})) emit(L.extra[k], 6, out, "      " + key(k) + ":");
      out.push("    name: " + dq(n.name || ""));
      out.push("    skin: " + scalar(n.skin || ""));
      out.push("    pose: " + scalar(n.pose == null ? "standing" : String(n.pose)));
      out.push("    look-at-players: " + (n.lookAtPlayers !== false));
      out.push("    look-range: " + numText(n.lookRange));
      out.push("    show-name: " + (n.showName !== false));
      const slots = Object.keys(n.equipment || {});
      if (slots.length) {
        out.push("    equipment:");
        for (const slot of slots) emit(n.equipment[slot], 6, out, "      " + key(slot) + ":");
      }
      if (!n.commands.length) out.push("    commands: []");
      else {
        out.push("    commands:");
        for (const c of n.commands) { out.push("      - as: " + scalar(c.as == null ? "player" : String(c.as))); out.push("        command: " + dq(c.command == null ? "" : c.command)); }
      }
      textList("messages", n.messages, out);
      textList("hologram", n.hologram, out);
      out.push("    hologram-height: " + numText(n.hologramHeight));
      out.push("    greet: " + (n.greet === true));
      textList("greeting", n.greeting, out);
      out.push("    click-sound: " + scalar(n.clickSound || ""));
      out.push("    cooldown: " + numText(n.cooldown));
      for (const k of Object.keys(n.extra || {})) emit(n.extra[k], 4, out, "    " + key(k) + ":");
    }
    return out.join("\n") + "\n";
  }

  /** A plain, comparable copy (for tests and change detection). */
  function snapshot(doc) { return JSON.parse(JSON.stringify(doc)); }

  /* ================= In-game commands ================= */
  const numArg = (v) => (isNum(v) ? String(v) : "0");
  /**
   * The /npc commands that make this NPC in game, as [{kind: "cmd"|"note", text, long?}].
   * exists: the NPC is already on the server, so lists are cleared first and it's moved instead of created.
   */
  function commandsFor(n, opts) {
    const exists = !!(opts && opts.exists);
    const id = String(n.id || "npc").toLowerCase();
    const out = [];
    const cmd = (text) => out.push({ kind: "cmd", text, long: text.length > 256 });
    const note = (text) => out.push({ kind: "note", text });
    const one = (t) => !/[\r\n]/.test(t);
    // A line break can't be typed in chat; MiniMessage's <newline> does the same thing.
    const mm = (t) => String(t).replace(/\r?\n/g, "<newline>");
    const L = n.location || {};
    // /npc create and /npc movehere use where you stand and the way you face, so go there first.
    const world = String(L.world || ""), tp = `tp @s ${numArg(L.x)} ${numArg(L.y)} ${numArg(L.z)} ${numArg(L.yaw)} ${numArg(L.pitch)}`;
    const dim = world === "world" ? "" : /_nether$/.test(world) ? "minecraft:the_nether" : /_the_end$/.test(world) ? "minecraft:the_end" : null;
    if (dim === null) note(`It stands in the world '${world || "?"}'. Go to that world first (for example with your world plugin), then this puts you on the spot, facing its way:`);
    else note("Go to its spot, facing its way (this command takes you there):");
    cmd(dim ? `/execute in ${dim} run ${tp}` : "/" + tp);
    if (exists) cmd(`/npc movehere ${id}`);
    else cmd(`/npc create ${id}${n.skin && SKIN_RE.test(n.skin) ? " " + n.skin : ""}`);
    if (exists) cmd(`/npc skin ${id} ${n.skin || "none"}`);
    const name = String(n.name || "");
    if (n.showName && name.trim()) cmd(`/npc name ${id} ${mm(name)}`);
    else {
      cmd(`/npc name ${id} none`);
      if (name.trim()) note("No command hides the name but keeps it (show-name: false). Edit npcs.yml for that.");
    }
    if (exists || n.pose !== "standing") cmd(`/npc pose ${id} ${n.pose}`);
    if (exists || !n.lookAtPlayers || n.lookRange !== 8) cmd(`/npc look ${id} ${n.lookAtPlayers ? "on" : "off"} ${numArg(n.lookRange)}`);
    const equip = Object.keys(n.equipment || {}).filter((s) => SLOTS.includes(s.toLowerCase()));
    if (exists && equip.length) cmd(`/npc equip ${id} clear`);
    equip.forEach((slot) => { note(`Hold its ${slot.replace("_", " ")} item (${itemName(n.equipment[slot]) || "item"}) in your main hand, then:`); cmd(`/npc equip ${id} ${slot.toLowerCase()}`); });
    if (exists) cmd(`/npc holo ${id} clear`);
    let skipped = 0;
    n.hologram.forEach((t) => { if (String(t).trim()) cmd(`/npc holo ${id} add ${mm(t)}`); else skipped++; });
    if (skipped) note(`${skipped} empty hologram line${skipped === 1 ? "" : "s"} can't be added with /npc holo add, so ${skipped === 1 ? "it's" : "they're"} left out.`);
    if (exists || (n.hologram.length && n.hologramHeight !== 0.5)) cmd(`/npc holo ${id} height ${numArg(n.hologramHeight)}`);
    if (n.greet || n.greeting.length || exists) {
      const first = n.greeting.find((t) => String(t).trim());
      cmd(`/npc greet ${id} ${n.greet ? "on" : "off"}${first ? " " + mm(first) : ""}`);
      if (n.greeting.length > 1) note("/npc greet sets one greeting line. The other lines need npcs.yml.");
    }
    if (exists || n.clickSound) cmd(`/npc sound ${id} ${n.clickSound || "none"}`);
    if (exists || n.cooldown !== 1) cmd(`/npc cooldown ${id} ${numArg(n.cooldown)}`);
    if (exists) cmd(`/npc cmd ${id} clear`);
    n.commands.forEach((c) => {
      if (!String(c.command).trim()) return;
      if (!one(c.command)) { note("A command with a line break can't be typed, so it's left out."); return; }
      if (c.as !== "player" && c.as !== "console") note(`/npc cmd only takes player or console, so this one runs as the player:`);
      cmd(`/npc cmd ${id} add ${c.as === "console" ? "console" : "player"} ${c.command}`);
    });
    if (exists) cmd(`/npc msg ${id} clear`);
    let blank = 0;
    n.messages.forEach((t) => { if (String(t).trim()) cmd(`/npc msg ${id} add ${mm(t)}`); else blank++; });
    if (blank) note(`${blank} empty message${blank === 1 ? "" : "s"} can't be added with /npc msg add, so ${blank === 1 ? "it's" : "they're"} left out.`);
    if (out.some((x) => x.long)) note("Lines marked too long are over chat's 256 characters. Run them from a command block, or from the console without the / (except tp, create, movehere and equip, which need a player).");
    return out;
  }
  /** "diamond_sword" from a saved item (new or old format), or "". */
  function itemName(item) {
    if (!isMap(item)) return "";
    const id = item.id != null ? treeText(item.id) : item.type != null ? treeText(item.type) : "";
    return id.replace(/^minecraft:/, "").toLowerCase();
  }
  function itemCount(item) {
    if (!isMap(item)) return 1;
    const c = item.count != null ? item.count : item.amount;
    const n = c == null ? 1 : Number(treeText(c));
    return Number.isFinite(n) ? n : 1;
  }

  /** A sample file for "New" and the first visit. */
  const STARTER = [
    "npcs:",
    "  shop:",
    "    location:",
    "      ==: org.bukkit.Location",
    "      world: world",
    "      x: 0.5",
    "      y: 64.0",
    "      z: 6.5",
    "      pitch: 0.0",
    "      yaw: 180.0",
    '    name: "<accent><bold>Shop</bold>"',
    "    skin: Notch",
    "    pose: standing",
    "    look-at-players: true",
    "    look-range: 8.0",
    "    show-name: true",
    "    commands:",
    "      - as: player",
    '        command: "shop"',
    "    messages:",
    '      - "<gray>Opening the shop, %player_name%..."',
    "    hologram:",
    '      - "<gray>%online_players% players online"',
    '      - "<highlight>Right-click to trade"',
    "    hologram-height: 0.5",
    "    greet: true",
    "    greeting:",
    '      - "<gray>Welcome, <white>%player_name%</white>! Have a look around."',
    "    click-sound: minecraft:entity.villager.yes",
    "    cooldown: 1.0",
    "  guide:",
    "    location:",
    "      ==: org.bukkit.Location",
    "      world: world",
    "      x: -4.5",
    "      y: 64.0",
    "      z: 6.5",
    "      pitch: 0.0",
    "      yaw: -150.0",
    '    name: "<highlight>Guide"',
    '    skin: ""',
    "    pose: sitting",
    "    look-at-players: true",
    "    look-range: 6.0",
    "    show-name: true",
    "    commands:",
    "      - as: console",
    '        command: "tellraw %player% {\\"text\\":\\"Read the rules with /rules\\",\\"color\\":\\"gray\\"}"',
    "    messages:",
    '      - "<gray>New here? Type <highlight>/rules</highlight> and <highlight>/help</highlight>."',
    "    hologram: []",
    "    hologram-height: 0.5",
    "    greet: false",
    "    greeting: []",
    '    click-sound: ""',
    "    cooldown: 3.0",
  ].join("\n") + "\n";

  return {
    POSES, SLOTS, ALL_SLOTS, ID_RE, SKIN_RE, SOUND_RE, DEFAULTS, RANGES, PLAYER_PLACEHOLDERS, COMMON_SOUNDS, STARTER, PLAIN, LOCATION_TYPE, ITEM_TYPE,
    parse, dump, validate, snapshot, blankNpc, blankDoc, blankLocation, commandsFor, itemName, itemCount, treeText, isPlain, float,
    _internal: { resolve11, dq, key, scalar, emit, toTree, javaDouble, scanIds },
  };
});
