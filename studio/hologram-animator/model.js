/* Hologram Animator - the hologram document: defaults, templates, checks, import and export.
   The file format is studio/spec/hologram-format.md ("phuwmc-hologram" version 1). */
(function () {
  "use strict";
  const M = (window.HoloModel = {});
  const uid = () => Math.random().toString(36).slice(2, 8);
  const clone = (o) => JSON.parse(JSON.stringify(o));
  const num = (v, d) => (typeof v === "number" && isFinite(v) ? v : d);
  const vec = (v, d) => (Array.isArray(v) && v.length >= d.length ? d.map((x, i) => num(+v[i], x)) : d.slice());

  M.NAME = /^[a-z0-9_-]{1,32}$/;
  M.TEXT_ONLY = ["typewriter", "rainbow", "colorcycle", "fade"];
  M.CLIP_TYPES = [
    { id: "float", name: "Float", hint: "Bobs up and down", types: ["text", "item", "block"] },
    { id: "spin", name: "Spin", hint: "Turns around an axis", types: ["text", "item", "block"] },
    { id: "bounce", name: "Bounce", hint: "Jumps up once per cycle", types: ["text", "item", "block"] },
    { id: "pulse", name: "Pulse", hint: "Grows and shrinks", types: ["text", "item", "block"] },
    { id: "grow", name: "Grow", hint: "Scales from one size to another", types: ["text", "item", "block"] },
    { id: "move", name: "Move path", hint: "Follows points", types: ["text", "item", "block"] },
    { id: "keyframes", name: "Keyframes", hint: "Position, rotation, scale and opacity keys", types: ["text", "item", "block"] },
    { id: "fade", name: "Fade", hint: "Text opacity", types: ["text"] },
    { id: "typewriter", name: "Typewriter", hint: "Letters appear one by one", types: ["text"] },
    { id: "rainbow", name: "Rainbow", hint: "Moving rainbow colours", types: ["text"] },
    { id: "colorcycle", name: "Colour cycle", hint: "Cycles through colours", types: ["text"] },
  ];
  M.EASINGS = ["linear", "sine", "ease-in", "ease-out", "ease-in-out", "back", "bounce", "elastic"];
  M.BILLBOARDS = [["center", "Faces players"], ["vertical", "Turns left/right"], ["horizontal", "Tilts up/down"], ["fixed", "Fixed"]];
  M.ITEM_DISPLAYS = ["fixed", "ground", "gui", "head", "none", "thirdperson_righthand", "thirdperson_lefthand", "firstperson_righthand", "firstperson_lefthand"];
  M.ACTIONS = [["message", "Send message"], ["player_command", "Player runs command"], ["console_command", "Console runs command"], ["sound", "Play sound"], ["play", "Replay click animations"]];

  const CLIP_DEFAULTS = {
    float: { axis: "y", amplitude: 0.1, duration: 40 },
    spin: { axis: "y", degrees: 360, duration: 60 },
    bounce: { height: 0.25, duration: 20 },
    pulse: { from: 1, to: 1.2, duration: 40 },
    grow: { from: 0, to: 1, duration: 20, loop: "once", easing: "ease-out" },
    fade: { from: 0, to: 255, duration: 20, loop: "once" },
    move: { points: [[0, 0, 0], [0, 0.5, 0]], duration: 40, loop: "pingpong", easing: "sine" },
    keyframes: { keys: [{ t: 0, position: [0, 0, 0] }, { t: 1, position: [0, 0.5, 0] }], duration: 40, loop: "pingpong", easing: "sine" },
    typewriter: { duration: 40, gap: 40 },
    rainbow: { duration: 60 },
    colorcycle: { colors: ["#55e6ff", "#aa55ff"], duration: 60 },
  };
  const COMMON = { start: 0, duration: 20, speed: 1, loop: "loop", gap: 0, easing: "linear", trigger: "always", radius: 6, enabled: true };

  M.newClip = function (type) {
    return Object.assign({ id: uid(), type }, COMMON, clone(CLIP_DEFAULTS[type] || {}));
  };

  M.newElement = function (type, doc) {
    const n = doc ? doc.elements.filter((e) => e.type === type).length + 1 : 1;
    const name = { text: "Text", item: "Item", block: "Block" }[type] + (n > 1 ? " " + n : "");
    return {
      id: uniqueId(doc, type), type, name,
      position: [0, type === "text" ? 0.5 : 0.25, 0], rotation: [0, 0, 0], scale: type === "block" ? [0.5, 0.5, 0.5] : [1, 1, 1],
      billboard: type === "text" ? "center" : "fixed",
      text: { text: "<white>New text", lineWidth: 200, background: "default", shadow: false, seeThrough: false, alignment: "center", opacity: 255, perPlayer: false },
      item: { id: "minecraft:diamond", display: "fixed" },
      block: { id: "minecraft:amethyst_block" },
      glow: "", brightness: -1,
      proximity: { within: 0, beyond: 0 },
      animations: [],
      click: { actions: [], button: "any", cooldown: 10, hitbox: [0, 0] },
    };
  };

  function uniqueId(doc, base) {
    const used = new Set(doc ? doc.elements.map((e) => e.id) : []);
    let i = 1, id = base;
    while (used.has(id)) id = base + ++i;
    return id;
  }
  M.uniqueId = uniqueId;

  M.newDoc = function (name) {
    return {
      format: "phuwmc-hologram", version: 1, name: name || "my_hologram", enabled: true,
      location: null,
      orientation: { mode: "elements", yaw: 0, pitch: 0 },
      settings: { updateTicks: 2, viewRange: 1.0 },
      visibility: { showWithin: 0, permission: "", players: [] },
      elements: [],
    };
  };

  /** Fills in every field the editor needs, from any (possibly partial or older) file. */
  M.normalize = function (raw) {
    if (!raw || typeof raw !== "object") throw new Error("This file is empty or not JSON.");
    if (raw.format !== "phuwmc-hologram") throw new Error('This is not a PHUWMC hologram file (it needs "format": "phuwmc-hologram").');
    const d = M.newDoc(String(raw.name || "hologram").toLowerCase().replace(/[^a-z0-9_-]/g, "_").slice(0, 32) || "hologram");
    d.enabled = raw.enabled !== false;
    if (raw.location && typeof raw.location === "object") d.location = { world: String(raw.location.world || "world"), x: num(raw.location.x, 0), y: num(raw.location.y, 0), z: num(raw.location.z, 0) };
    const s = raw.settings || {}, v = raw.visibility || {}, o = raw.orientation || {};
    d.orientation = { mode: ["elements", "static", "player"].includes(o.mode) ? o.mode : "elements", yaw: num(+o.yaw, 0), pitch: Math.max(-90, Math.min(90, num(+o.pitch, 0))) };
    d.settings = { updateTicks: Math.max(1, Math.min(20, Math.round(num(s.updateTicks, 2)))), viewRange: Math.max(0.1, Math.min(10, num(s.viewRange, 1))) };
    d.visibility = { showWithin: Math.max(0, num(v.showWithin, 0)), permission: String(v.permission || ""), players: Array.isArray(v.players) ? v.players.map(String) : [] };
    for (const e of raw.elements || []) {
      if (!e || typeof e !== "object") continue;
      const type = ["text", "item", "block"].includes(e.type) ? e.type : "text";
      const el = M.newElement(type, d);
      el.id = e.id && !d.elements.some((x) => x.id === e.id) ? String(e.id) : uniqueId(d, type);
      el.name = String(e.name || el.id);
      el.position = vec(e.position, [0, 0, 0]); el.rotation = vec(e.rotation, [0, 0, 0]); el.scale = vec(e.scale, [1, 1, 1]);
      el.billboard = String(e.billboard || el.billboard).toLowerCase();
      Object.assign(el.text, e.text || {});
      Object.assign(el.item, e.item || {});
      Object.assign(el.block, e.block || {});
      el.glow = String(e.glow || "");
      el.brightness = Math.max(-1, Math.min(15, Math.round(num(e.brightness, -1))));
      el.proximity = { within: num(e.proximity && e.proximity.within, 0), beyond: num(e.proximity && e.proximity.beyond, 0) };
      el.animations = (e.animations || []).filter((c) => c && typeof c === "object").map((c) => {
        const clip = Object.assign(M.newClip(CLIP_DEFAULTS[c.type] ? c.type : "float"), clone(c));
        clip.id = uid();
        return clip;
      });
      const c = e.click || {};
      el.click = { actions: (c.actions || []).map((a) => ({ type: String(a.type || "message"), value: String(a.value || "") })), button: c.button || "any", cooldown: Math.round(num(c.cooldown, 10)), hitbox: vec(c.hitbox, [0, 0]) };
      if (e.hidden) el.hidden = true;
      d.elements.push(el);
    }
    return d;
  };

  /** The file the plugin reads: only the fields that matter for each element type. */
  M.exportDoc = function (doc) {
    const out = { format: "phuwmc-hologram", version: 1, name: doc.name, enabled: doc.enabled !== false };
    if (doc.location) out.location = clone(doc.location);
    const o = doc.orientation || { mode: "elements", yaw: 0, pitch: 0 };
    out.orientation = { mode: o.mode, yaw: round(o.yaw || 0), pitch: round(o.pitch || 0) };
    out.settings = clone(doc.settings);
    out.visibility = clone(doc.visibility);
    out.elements = doc.elements.map((e) => {
      const o = { id: e.id, type: e.type, name: e.name, position: e.position.map(round), rotation: e.rotation.map(round), scale: e.scale.map(round), billboard: e.billboard };
      if (e.type === "text") o.text = clone(e.text);
      if (e.type === "item") o.item = clone(e.item);
      if (e.type === "block") o.block = clone(e.block);
      if (e.type !== "text" && e.glow) o.glow = e.glow;
      if (e.brightness >= 0) o.brightness = e.brightness;
      if (e.proximity.within > 0 || e.proximity.beyond > 0) o.proximity = clone(e.proximity);
      o.animations = e.animations.map((c) => {
        const x = clone(c);
        delete x.id;
        // Leave out fields that don't apply to the clip type, so the file stays readable.
        const keep = new Set(Object.keys(COMMON).concat(["type"], Object.keys(CLIP_DEFAULTS[c.type] || {})));
        Object.keys(x).forEach((k) => { if (!keep.has(k)) delete x[k]; });
        if (x.trigger !== "approach") delete x.radius;
        return x;
      });
      if (e.click.actions.length) o.click = clone(e.click);
      return o;
    });
    return out;
  };
  const round = (v) => Math.round(v * 1000) / 1000;

  /** Pretty JSON with short number lists kept on one line, e.g. "position": [0, 1.5, 0]. */
  M.stringify = function (obj) {
    return JSON.stringify(obj, null, 2).replace(/\[\s+(-?[\d.e+-]+(?:,\s+-?[\d.e+-]+)*)\s+\]/g, (m, inner) => "[" + inner.split(/,\s+/).join(", ") + "]") + "\n";
  };

  /** Click area size, matching the plugin (AnimatedHolograms.hitboxSize). */
  M.hitbox = function (el, plainText) {
    const sx = Math.abs(el.scale[0]), sy = Math.abs(el.scale[1]);
    if (el.click.hitbox[0] > 0 && el.click.hitbox[1] > 0) return el.click.hitbox.slice();
    if (el.type === "text") {
      const lines = String(plainText || "").split("\n"), longest = Math.max(...lines.map((l) => l.length));
      return [Math.max(0.5, Math.min(6, longest * 0.15) * sx), Math.max(0.3, 0.25 * lines.length * sy)];
    }
    if (el.type === "item") return [0.6 * sx, 0.6 * sy];
    return [Math.max(sx, Math.abs(el.scale[2])), sy];
  };

  /** Problems that would stop the hologram working as expected. [{level: "bad"|"warn", text, el?}] */
  M.check = function (doc) {
    const out = [];
    if (!M.NAME.test(doc.name)) out.push({ level: "bad", text: "The file name must use a-z, 0-9, - and _ (up to 32)." });
    if (!doc.elements.length) out.push({ level: "warn", text: "The hologram has no elements yet." });
    const ids = new Set();
    for (const e of doc.elements) {
      if (ids.has(e.id)) out.push({ level: "bad", text: `Two elements are called "${e.id}".`, el: e.id });
      ids.add(e.id);
      for (const c of e.animations) {
        if (M.TEXT_ONLY.includes(c.type) && e.type !== "text") out.push({ level: "warn", text: `${e.name}: ${c.type} only works on text, so it does nothing here.`, el: e.id });
        if (c.type === "keyframes" && (!c.keys || !c.keys.length)) out.push({ level: "warn", text: `${e.name}: a keyframes clip has no keys.`, el: e.id });
      }
      if (e.type === "text" && e.text.perPlayer && !/%[a-z0-9_:-]+%/i.test(e.text.text)) out.push({ level: "warn", text: `${e.name}: "Each player sees their own copy" is on but the text has no %placeholders%. Turn it off to save entities.`, el: e.id });
      if (e.type === "text" && !e.text.perPlayer && /%player_[a-z_]+%|%rank[a-z_]*%|%afk%/i.test(e.text.text)) out.push({ level: "warn", text: `${e.name}: player placeholders need "Each player sees their own copy", otherwise they show as written.`, el: e.id });
      if (e.animations.some((c) => c.trigger === "click") && !e.click.actions.length) out.push({ level: "warn", text: `${e.name}: has click animations but no click actions, so it can't be clicked. Add an action (e.g. "Replay click animations").`, el: e.id });
      if (e.type === "item" && !/^[a-z0-9_.-]+(:[a-z0-9_./-]+)?$/.test(e.item.id)) out.push({ level: "bad", text: `${e.name}: "${e.item.id}" is not an item id.`, el: e.id });
      if (e.type === "block" && !/^[a-z0-9_.-]+(:[a-z0-9_./-]+)?(\[.*\])?$/.test(e.block.id)) out.push({ level: "bad", text: `${e.name}: "${e.block.id}" is not a block id.`, el: e.id });
      for (const a of e.click.actions) if (a.type !== "play" && !a.value.trim()) out.push({ level: "warn", text: `${e.name}: a click action is empty.`, el: e.id });
    }
    return out;
  };

  /* ---------- Templates ---------- */
  const T = (fn) => () => { const d = M.newDoc(); fn(d); return d; };
  const add = (d, type, props) => { const e = M.newElement(type, d); Object.assign(e, props); if (props.text) e.text = Object.assign(M.newElement("text").text, props.text); if (props.click) e.click = Object.assign(M.newElement("text").click, props.click); e.animations = (props.animations || []).map((c) => Object.assign(M.newClip(c.type), c)); d.elements.push(e); return e; };

  M.TEMPLATES = [
    { id: "blank", name: "Blank", description: "Start from nothing.", make: T((d) => { d.name = "my_hologram"; }) },
    {
      id: "welcome", name: "Spawn welcome", description: "Floating title, a personal greeting that types itself, and the online count.",
      make: T((d) => {
        d.name = "spawn_welcome";
        add(d, "text", { name: "Title", position: [0, 2.3, 0], scale: [2, 2, 2], text: { text: "<gradient:#55e6ff:#aa55ff><bold>PHUWMC</bold></gradient>", background: "none", shadow: true }, animations: [{ type: "float", duration: 60, amplitude: 0.06 }] });
        add(d, "text", { name: "Greeting", position: [0, 1.9, 0], text: { text: "<gray>Welcome, <white>%player_name%</white>!", perPlayer: true }, animations: [{ type: "typewriter", duration: 30, gap: 80 }] });
        add(d, "text", { name: "Online", position: [0, 1.6, 0], text: { text: "<aqua>%online_players%</aqua> <gray>players online" } });
      }),
    },
    {
      id: "showcase", name: "Item showcase", description: "A spinning item on a pedestal that bounces when clicked.",
      make: T((d) => {
        d.name = "showcase";
        add(d, "block", { name: "Pedestal", position: [0, 0.25, 0], scale: [0.6, 0.5, 0.6], block: { id: "minecraft:polished_blackstone" } });
        add(d, "item", { name: "Item", position: [0, 1, 0], scale: [0.8, 0.8, 0.8], item: { id: "minecraft:diamond_sword", display: "fixed" }, glow: "#55e6ff", animations: [{ type: "spin", duration: 80 }, { type: "float", duration: 60, amplitude: 0.05 }, { type: "bounce", trigger: "click", loop: "once", duration: 16, height: 0.3, easing: "ease-out" }], click: { actions: [{ type: "message", value: "<aqua>Legendary sword</aqua> <gray>- coming soon to the shop!" }, { type: "sound", value: "minecraft:entity.experience_orb.pickup" }] } });
        add(d, "text", { name: "Label", position: [0, 1.5, 0], text: { text: "<aqua>Legendary Sword\n<gray>Click me" } });
      }),
    },
    {
      id: "portal", name: "Teleport sign", description: "A clickable sign that grows in when you approach and runs a command.",
      make: T((d) => {
        d.name = "teleport_sign";
        // A sign: fixed, readable from the south (where you stand when placing it facing north).
        d.orientation = { mode: "static", yaw: 0, pitch: 0 };
        add(d, "text", { name: "Sign", position: [0, 1.6, 0], scale: [1.4, 1.4, 1.4], text: { text: "<green><bold>» Survival «</bold>\n<gray>Click to play", background: "#40000000" }, animations: [{ type: "grow", trigger: "approach", radius: 6, duration: 12, easing: "back" }], click: { actions: [{ type: "player_command", value: "server survival" }, { type: "sound", value: "minecraft:block.note_block.pling" }], cooldown: 40 } });
        add(d, "block", { name: "Crystal", position: [0, 0.6, 0], scale: [0.35, 0.35, 0.35], rotation: [45, 0, 35], block: { id: "minecraft:emerald_block" }, glow: "#55ff55", brightness: 15, animations: [{ type: "spin", duration: 100 }, { type: "pulse", duration: 40, from: 1, to: 1.15, easing: "sine" }] });
      }),
    },
    {
      id: "orbit", name: "Orbiting gems", description: "Three items moving around a circle with keyframes.",
      make: T((d) => {
        d.name = "orbit";
        const ring = (phase) => [0, 1, 2, 3, 4].map((i) => { const a = (i / 4) * Math.PI * 2 + phase; return [Math.round(Math.cos(a) * 700) / 1000, 0, Math.round(Math.sin(a) * 700) / 1000]; });
        ["minecraft:diamond", "minecraft:emerald", "minecraft:amethyst_shard"].forEach((id, i) => {
          const pts = ring((i * Math.PI * 2) / 3);
          add(d, "item", { name: "Gem " + (i + 1), position: [0, 1, 0], scale: [0.5, 0.5, 0.5], billboard: "center", item: { id, display: "fixed" }, animations: [{ type: "move", duration: 80, loop: "loop", easing: "linear", points: pts }] });
        });
        add(d, "text", { name: "Title", position: [0, 1.6, 0], text: { text: "<rainbow>Treasure</rainbow>", background: "none", shadow: true }, animations: [{ type: "rainbow", duration: 60 }] });
      }),
    },
  ];

  M.sample = () => M.TEMPLATES[1].make();
})();
