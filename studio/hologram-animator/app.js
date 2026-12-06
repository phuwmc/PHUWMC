/* Hologram Animator - editor: 3D preview, elements, properties, timeline, files.
   The preview uses shared/holo-anim.js, the same maths the plugin runs (checked by its unit tests). */
(async function () {
  "use strict";
  const S = window.STUDIO, M = window.HoloModel, A = window.HoloAnim, TX = window.HoloTextures, MC = window.MCText;
  const $ = (id) => document.getElementById(id), esc = S.esc;
  S.shell({ tool: "hologram-animator" });

  /* ================= Document, history, autosave ================= */
  const KEY = "hologram-animator:project";
  let doc;
  const ui = { sel: null, clip: null, tab: "element", mode: "translate", snap: true, hitboxes: true, interact: false, playerView: false, viewer: { x: 0, z: 4, name: "Phuw" }, zoom: 4 };
  try {
    const saved = await S.store.get(KEY);
    if (saved && saved.doc) { doc = M.normalize(saved.doc); Object.assign(ui, saved.ui || {}); }
    else doc = M.sample();
  } catch (e) {
    doc = M.sample();
    S.toast("Couldn't restore the autosaved hologram, so the sample was opened.", "bad");
  }
  if (!doc.elements.some((e) => e.id === ui.sel)) ui.sel = doc.elements[0] ? doc.elements[0].id : null;
  await TX.init();

  const autosave = S.autosaver(KEY, () => {
    S.store.set("hologram-animator:summary", { name: doc.name + ".json", detail: doc.elements.length + " elements", time: Date.now() });
    return { doc: M.exportDoc(doc), ui: { sel: ui.sel, tab: ui.tab, mode: ui.mode, snap: ui.snap, hitboxes: ui.hitboxes, viewer: ui.viewer, zoom: ui.zoom } };
  }, 700);

  const hist = { undo: [], redo: [], lastKey: null, lastTime: 0 };
  const snap = () => JSON.stringify({ doc, sel: ui.sel, clip: ui.clip });
  /** Call before a change. Typing in one field within a second counts as one step. */
  function remember(key) {
    const now = Date.now();
    if (key && key === hist.lastKey && now - hist.lastTime < 1000) { hist.lastTime = now; return; }
    hist.undo.push(snap()); if (hist.undo.length > 100) hist.undo.shift();
    hist.redo.length = 0; hist.lastKey = key || null; hist.lastTime = now; updateUndo();
  }
  function restore(s) { const o = JSON.parse(s); doc = o.doc; ui.sel = o.sel; ui.clip = o.clip; everything(); }
  function undo() { if (!hist.undo.length) return; hist.redo.push(snap()); restore(hist.undo.pop()); hist.lastKey = null; updateUndo(); }
  function redo() { if (!hist.redo.length) return; hist.undo.push(snap()); restore(hist.redo.pop()); hist.lastKey = null; updateUndo(); }
  function updateUndo() { $("undoBtn").disabled = !hist.undo.length; $("redoBtn").disabled = !hist.redo.length; }

  const sel = () => doc.elements.find((e) => e.id === ui.sel) || null;
  const selClip = () => { const e = sel(); return e && e.animations.find((c) => c.id === ui.clip) || null; };

  /* ================= Playback state ================= */
  const play = { t: 0, playing: true, speed: 1, triggers: {}, near: {}, last: performance.now(), lastClick: {} };
  function resetTriggers() { play.triggers = {}; play.near = {}; play.lastClick = {}; }
  function trigger(el, kind) {
    const tr = (play.triggers[el.id] = play.triggers[el.id] || {});
    el.animations.forEach((c, i) => { if (c.trigger === kind) tr[i] = play.t; });
    timelineHeadOnly = false; drawTimelineSoon();
  }

  /* ================= 3D scene ================= */
  const THREE = window.THREE;
  const canvas = $("three"), vp = $("viewport");
  let renderer = null;
  try { renderer = new THREE.WebGLRenderer({ canvas, antialias: true, preserveDrawingBuffer: true }); } catch (e) { renderer = null; }
  if (!renderer) $("noWebgl").hidden = false;
  const scene = new THREE.Scene();
  scene.background = new THREE.Color(0x151922);
  scene.fog = new THREE.Fog(0x151922, 18, 42);
  const camera = new THREE.PerspectiveCamera(55, 1, 0.05, 200);
  camera.position.set(3.2, 2.4, 4.6);
  let orbit = null, gizmo = null;
  if (renderer) {
    renderer.setPixelRatio(Math.min(2, window.devicePixelRatio || 1));
    orbit = new THREE.OrbitControls(camera, canvas);
    orbit.target.set(0, 1, 0); orbit.enableDamping = true; orbit.dampingFactor = 0.12; orbit.update();
    gizmo = new THREE.TransformControls(camera, canvas);
    gizmo.setSize(0.8);
    scene.add(gizmo);
  }
  scene.add(new THREE.HemisphereLight(0xdfe8ff, 0x3a3326, 0.75));
  const sun = new THREE.DirectionalLight(0xffffff, 0.65); sun.position.set(4, 8, 3); scene.add(sun);

  // Ground: a grid of blocks at the hologram's origin height (where you stand when you run /hologram load here).
  const ground = new THREE.Group(); scene.add(ground);
  {
    const c = document.createElement("canvas"); c.width = c.height = 64;
    const g = c.getContext("2d");
    g.fillStyle = "#2a3a26"; g.fillRect(0, 0, 64, 64);
    for (let i = 0; i < 90; i++) { g.fillStyle = Math.random() < 0.5 ? "#30442b" : "#243321"; g.fillRect((Math.random() * 16 | 0) * 4, (Math.random() * 16 | 0) * 4, 4, 4); }
    g.strokeStyle = "rgba(0,0,0,.35)"; g.strokeRect(0.5, 0.5, 63, 63);
    const tex = new THREE.CanvasTexture(c); tex.magFilter = THREE.NearestFilter; tex.wrapS = tex.wrapT = THREE.RepeatWrapping; tex.repeat.set(40, 40);
    const plane = new THREE.Mesh(new THREE.PlaneGeometry(40, 40), new THREE.MeshLambertMaterial({ map: tex, transparent: true, opacity: 0.92 }));
    plane.rotation.x = -Math.PI / 2; plane.position.y = -0.002; ground.add(plane);
    const grid = new THREE.GridHelper(40, 40, 0x4a5a46, 0x3a4836); grid.material.transparent = true; grid.material.opacity = 0.35; ground.add(grid);
    const axes = new THREE.Group();
    const line = (to, color) => { const g2 = new THREE.BufferGeometry().setFromPoints([new THREE.Vector3(0, 0.01, 0), to]); axes.add(new THREE.Line(g2, new THREE.LineBasicMaterial({ color }))); };
    line(new THREE.Vector3(0.6, 0.01, 0), 0xff6b6b); line(new THREE.Vector3(0, 0.6, 0), 0x6bdc6b); line(new THREE.Vector3(0, 0.01, 0.6), 0x6b9bff);
    const ring = new THREE.Mesh(new THREE.RingGeometry(0.12, 0.16, 32), new THREE.MeshBasicMaterial({ color: 0xff5a75, side: THREE.DoubleSide }));
    ring.rotation.x = -Math.PI / 2; ring.position.y = 0.01; axes.add(ring);
    scene.add(axes);
    // Compass letters on the ground (Minecraft: north is -Z).
    const letter = (txt, x, z, big) => {
      const c = document.createElement("canvas"); c.width = c.height = 64;
      const g = c.getContext("2d"); g.fillStyle = big ? "#ff6b6b" : "rgba(233,235,240,.75)"; g.font = "bold 44px system-ui,sans-serif";
      g.textAlign = "center"; g.textBaseline = "middle"; g.fillText(txt, 32, 34);
      const m = new THREE.Mesh(new THREE.PlaneGeometry(big ? 0.7 : 0.5, big ? 0.7 : 0.5), new THREE.MeshBasicMaterial({ map: new THREE.CanvasTexture(c), transparent: true, depthWrite: false }));
      m.rotation.x = -Math.PI / 2; m.position.set(x, 0.015, z); scene.add(m);
    };
    letter("N", 0, -4.5, true); letter("S", 0, 4.5); letter("E", 4.5, 0); letter("W", -4.5, 0);
  }

  // Preview player: shows scale, and is used for "approach" triggers, proximity and %player_name%.
  const viewerObj = new THREE.Group();
  {
    const mat = (c) => new THREE.MeshLambertMaterial({ color: c });
    const box = (w, h, d, x, y, z, c) => { const m = new THREE.Mesh(new THREE.BoxGeometry(w, h, d), mat(c)); m.position.set(x, y, z); m.userData.viewer = true; viewerObj.add(m); };
    box(0.25, 0.75, 0.25, -0.125, 0.375, 0, 0x2b4a8f); box(0.25, 0.75, 0.25, 0.125, 0.375, 0, 0x2b4a8f);
    box(0.5, 0.75, 0.25, 0, 1.125, 0, 0x2fa6a8);
    box(0.25, 0.75, 0.25, -0.375, 1.125, 0, 0xc99a73); box(0.25, 0.75, 0.25, 0.375, 1.125, 0, 0xc99a73);
    box(0.5, 0.5, 0.5, 0, 1.75, 0, 0xc99a73);
    box(0.5, 0.12, 0.52, 0, 1.94, 0, 0x4a2f1c);
    scene.add(viewerObj);
  }
  const radiusGroup = new THREE.Group(); scene.add(radiusGroup);
  const pathGroup = new THREE.Group();
  // The whole hologram's facing (orientation yaw/pitch) turns everything in holoRoot.
  const holoRoot = new THREE.Group(); scene.add(holoRoot); holoRoot.add(pathGroup);
  const holoQ = new THREE.Quaternion(), holoQInv = new THREE.Quaternion();
  function orientation() { return doc.orientation || { mode: "elements", yaw: 0, pitch: 0 }; }
  function updateHoloRoot() {
    const o = orientation();
    holoRoot.rotation.set(rad(o.pitch || 0), rad(-(o.yaw || 0)), 0, "YXZ");
    holoRoot.updateMatrixWorld(true);
    holoQ.copy(holoRoot.quaternion); holoQInv.copy(holoQ).invert();
  }
  /** The facing an element really uses after the hologram's mode (as the plugin does). */
  function effBillboard(el) { const m = orientation().mode; return m === "static" ? "fixed" : m === "player" ? "center" : el.billboard; }
  /** World position of an element's origin (offset optional). */
  function elWorld(el, offset) {
    const v = new THREE.Vector3(el.position[0] + (offset ? offset[0] : 0), el.position[1] + (offset ? offset[1] : 0), el.position[2] + (offset ? offset[2] : 0));
    return v.applyQuaternion(holoQ);
  }
  const handle = new THREE.Object3D(); holoRoot.add(handle);
  const viewerHandle = new THREE.Object3D(); scene.add(viewerHandle);

  /** Per element: {root (position), spin (rotation+scale), body, kind, ...} */
  const objs = new Map();
  const disposeTree = (o) => o.traverse((x) => { if (x.geometry) x.geometry.dispose(); if (x.material) { (Array.isArray(x.material) ? x.material : [x.material]).forEach((m) => { if (m.map) m.map.dispose(); m.dispose(); }); } });

  const ITEM_SIZE = { fixed: 0.5, ground: 0.25, gui: 0.5, head: 0.625, none: 1, thirdperson_righthand: 0.55, thirdperson_lefthand: 0.55, firstperson_righthand: 0.68, firstperson_lefthand: 0.68 };
  const BLOCKY = /_block$|planks|stone|cobble|_log$|_wood$|wool|glass|_ore$|bricks|dirt|sand$|terracotta|concrete|obsidian|crafting_table|furnace|chest|barrel|bookshelf|tnt|beacon|sea_lantern|glowstone|pumpkin|melon|_leaves$|ice$|slab|stairs/;

  function placeholderValues() {
    return { player_name: ui.viewer.name || "Phuw", player_displayname: ui.viewer.name || "Phuw", player_name_colored: "<white>" + (ui.viewer.name || "Phuw"), online_players: "12", max_players: "100", server_name: "PHUWMC", tps: "20.0", player_ping: "24", player_world: "world", rank: "<gray>Member", rank_name: "Member", rank_id: "member", rank_prefix: "", rank_tag: "", afk: "" };
  }

  function textCanvas(el, text, opacity) {
    return MC.render(text, { lineWidth: el.text.lineWidth, background: el.text.background, shadow: el.text.shadow, alignment: el.text.alignment, opacity, glyphs: TX.glyphs(), placeholders: el.text.perPlayer ? placeholderValues() : serverPlaceholders() });
  }
  function serverPlaceholders() { const p = placeholderValues(); return { online_players: p.online_players, max_players: p.max_players, server_name: p.server_name, tps: p.tps }; }

  function buildObject(el) {
    const old = objs.get(el.id);
    if (old) { holoRoot.remove(old.root); disposeTree(old.root); }
    const root = new THREE.Group(), spin = new THREE.Group();
    root.add(spin);
    root.userData.elId = el.id;
    const o = { root, spin, el, kind: el.type, textKey: null };
    if (el.type === "text") {
      const mat = new THREE.MeshBasicMaterial({ transparent: true, side: THREE.DoubleSide, depthWrite: false });
      if (el.text.seeThrough) mat.depthTest = false;
      const mesh = new THREE.Mesh(new THREE.PlaneGeometry(1, 1), mat);
      mesh.renderOrder = 2;
      spin.add(mesh); o.mesh = mesh;
    } else if (el.type === "block") {
      buildBlock(o, el.block.id, 1, el);
    } else {
      buildItem(o, el);
    }
    root.traverse((x) => { x.userData.elId = el.id; });
    holoRoot.add(root);
    objs.set(el.id, o);
    return o;
  }

  function lit(el) { return el.brightness >= 0 ? (p) => new THREE.MeshBasicMaterial(p) : (p) => new THREE.MeshLambertMaterial(p); }
  function canvasTex(c) { const t = new THREE.CanvasTexture(c); t.magFilter = THREE.NearestFilter; t.minFilter = THREE.NearestFilter; t.generateMipmaps = false; return t; }

  function buildBlock(o, id, size, el) {
    const group = new THREE.Group();
    const gen = TX.generatedBlock(id);
    const mk = lit(el);
    const faces = (f) => {
      const m = (c) => mk({ map: canvasTex(c), transparent: !!f.transparent, alphaTest: f.transparent ? 0 : 0.1, color: el.brightness >= 0 ? new THREE.Color().setScalar(0.35 + 0.65 * (el.brightness / 15)) : 0xffffff });
      return [m(f.side), m(f.side), m(f.top), m(f.bottom), m(f.side), m(f.side)];
    };
    const mesh = new THREE.Mesh(new THREE.BoxGeometry(size, size, size), faces(gen));
    group.add(mesh);
    if (el.glow) {
      const g = new THREE.Mesh(new THREE.BoxGeometry(size * 1.06, size * 1.06, size * 1.06), new THREE.MeshBasicMaterial({ color: el.glow, side: THREE.BackSide }));
      group.add(g);
    }
    o.spin.add(group);
    TX.block(id).then((f) => {
      if (!f || objs.get(o.el.id) !== o) return;
      const mats = faces(f);
      (Array.isArray(mesh.material) ? mesh.material : [mesh.material]).forEach((m) => { if (m.map) m.map.dispose(); m.dispose(); });
      mesh.material = mats;
    });
  }

  function buildItem(o, el) {
    const size = ITEM_SIZE[el.item.display] || 0.5;
    const id = el.item.id;
    const showCube = () => { buildBlock(o, id, size, el); o.root.traverse((x) => { x.userData.elId = el.id; }); };
    const sprite = (c) => {
      const group = new THREE.Group();
      const mat = lit(el)({ map: canvasTex(c), transparent: true, alphaTest: 0.5, side: THREE.DoubleSide });
      group.add(new THREE.Mesh(new THREE.PlaneGeometry(size, size), mat));
      if (el.glow) {
        const g = glowSilhouette(c, el.glow);
        const gm = new THREE.Mesh(new THREE.PlaneGeometry(size * (c.width + 2) / c.width, size * (c.height + 2) / c.height), new THREE.MeshBasicMaterial({ map: canvasTex(g), transparent: true, alphaTest: 0.5, side: THREE.DoubleSide }));
        gm.position.z = -0.004; group.add(gm);
        const gm2 = gm.clone(); gm2.position.z = 0.004; gm2.renderOrder = -1; group.add(gm2);
      }
      o.spin.add(group);
      o.root.traverse((x) => { x.userData.elId = el.id; });
      return group;
    };
    if (TX.hasItem(id)) {
      const temp = sprite(TX.generatedItem(id));
      TX.item(id).then((c) => {
        if (!c || objs.get(o.el.id) !== o) return;
        o.spin.remove(temp); disposeTree(temp); sprite(c);
      });
    } else if (BLOCKY.test(id.replace(/^minecraft:/, "")) || TX.counts().blocks && !TX.counts().items) {
      showCube();
    } else {
      sprite(TX.generatedItem(id));
    }
  }
  function glowSilhouette(c, color) {
    const out = document.createElement("canvas"); out.width = c.width + 2; out.height = c.height + 2;
    const g = out.getContext("2d"), src = c.getContext("2d").getImageData(0, 0, c.width, c.height).data;
    g.fillStyle = color;
    for (let y = 0; y < c.height; y++) for (let x = 0; x < c.width; x++) if (src[(y * c.width + x) * 4 + 3] > 127) g.fillRect(x, y, 3, 3);
    return out;
  }

  function rebuildAll() {
    for (const [id, o] of objs) { holoRoot.remove(o.root); disposeTree(o.root); }
    objs.clear();
    doc.elements.forEach(buildObject);
    attachGizmo();
  }

  /* ---------- Gizmo ---------- */
  function attachGizmo() {
    if (!gizmo) return;
    const el = sel();
    gizmo.detach();
    if (ui.sel === "__viewer") {
      viewerHandle.position.set(ui.viewer.x, 0, ui.viewer.z);
      gizmo.setMode("translate"); gizmo.setSpace("world"); gizmo.showY = false; gizmo.attach(viewerHandle);
      return;
    }
    gizmo.showY = true;
    if (!el) return;
    handle.position.fromArray(el.position);
    handle.rotation.set(rad(el.rotation[0]), rad(el.rotation[1]), rad(el.rotation[2]), "YXZ");
    handle.scale.fromArray(el.scale.map((v) => (Math.abs(v) < 1e-4 ? 1e-4 : v)));
    gizmo.setMode(ui.mode);
    gizmo.setSpace(ui.mode === "translate" ? "world" : "local");
    gizmo.setTranslationSnap(ui.snap ? 1 / 16 : null);
    gizmo.setRotationSnap(ui.snap ? rad(15) : null);
    gizmo.setScaleSnap(ui.snap ? 0.1 : null);
    gizmo.attach(handle);
  }
  const rad = (d) => (d * Math.PI) / 180, deg = (r) => (r * 180) / Math.PI;
  const r3 = (v) => Math.round(v * 1000) / 1000;
  if (gizmo) {
    gizmo.addEventListener("dragging-changed", (e) => {
      orbit.enabled = !e.value;
      if (e.value) remember("gizmo:" + Date.now());
    });
    gizmo.addEventListener("objectChange", () => {
      if (ui.sel === "__viewer") { ui.viewer.x = r3(viewerHandle.position.x); ui.viewer.z = r3(viewerHandle.position.z); viewerHandle.position.y = 0; renderElements(); autosave(); return; }
      const el = sel(); if (!el) return;
      if (ui.mode === "translate") el.position = handle.position.toArray().map(r3);
      if (ui.mode === "rotate") { const e = new THREE.Euler().setFromQuaternion(handle.quaternion, "YXZ"); el.rotation = [deg(e.x), deg(e.y), deg(e.z)].map((v) => Math.round(v * 10) / 10); }
      if (ui.mode === "scale") el.scale = handle.scale.toArray().map(r3);
      syncTransformInputs();
      autosave();
    });
  }

  /* ---------- Picking ---------- */
  const ray = new THREE.Raycaster(), ptr = new THREE.Vector2();
  let down = null;
  canvas.addEventListener("pointerdown", (e) => { down = { x: e.clientX, y: e.clientY, b: e.button }; });
  canvas.addEventListener("contextmenu", (e) => { if (ui.interact) e.preventDefault(); });
  canvas.addEventListener("pointerup", (e) => {
    if (!down || Math.hypot(e.clientX - down.x, e.clientY - down.y) > 4 || (gizmo && gizmo.dragging)) { down = null; return; }
    const r = canvas.getBoundingClientRect();
    ptr.set(((e.clientX - r.left) / r.width) * 2 - 1, -((e.clientY - r.top) / r.height) * 2 + 1);
    ray.setFromCamera(ptr, camera);
    const targets = [];
    objs.forEach((o) => { if (o.root.visible) targets.push(o.root); });
    if (ui.hitboxes || ui.interact) targets.push(radiusGroup);
    if (!ui.interact) targets.push(viewerObj);
    const hit = ray.intersectObjects(targets, true).find((h) => h.object.visible && (h.object.userData.elId || h.object.userData.viewer || h.object.userData.hitbox));
    const button = down.b === 2 ? "right" : "left";
    down = null;
    if (!hit) { if (!ui.interact && e.button === 0) { /* keep selection */ } return; }
    if (hit.object.userData.viewer && !ui.interact) { select("__viewer"); return; }
    const id = hit.object.userData.elId || hit.object.userData.hitbox;
    if (ui.interact) { const el = doc.elements.find((x) => x.id === id); if (el) clickElement(el, button); return; }
    if (id) select(id);
  });

  /* ---------- Clicking elements like a player ---------- */
  function clickElement(el, button) {
    if (!el.click.actions.length) { chatSys(`${el.name} can't be clicked (no click actions).`); return; }
    if (el.click.button !== "any" && el.click.button !== button) { chatSys(`${el.name} only reacts to ${el.click.button} clicks.`); return; }
    const last = play.lastClick[el.id];
    if (last != null && play.t - last < el.click.cooldown) return;
    play.lastClick[el.id] = play.t;
    trigger(el, "click");
    const name = ui.viewer.name || "Phuw";
    for (const a of el.click.actions) {
      const v = a.value.replace(/%player_name%|%player%/g, name);
      if (a.type === "message") chatText(a.value);
      else if (a.type === "player_command") chatSys(`${name} runs /${v.replace(/^\//, "")}`);
      else if (a.type === "console_command") chatSys(`Console runs /${v.replace(/^\//, "")}`);
      else if (a.type === "sound") chatSys(`♪ ${v}`);
      else if (a.type === "play") trigger(el, "click");
    }
  }
  function chatLine(node, cls) {
    const host = $("chat"), line = document.createElement("div");
    line.className = "line " + (cls || ""); line.appendChild(node); host.appendChild(line);
    while (host.children.length > 8) host.firstChild.remove();
    setTimeout(() => line.classList.add("out"), 6000); setTimeout(() => line.remove(), 6700);
  }
  function chatText(mm) {
    const r = MC.render(mm, { lineWidth: 320, background: "none", shadow: true, alignment: "left", glyphs: TX.glyphs(), placeholders: placeholderValues() });
    r.canvas.style.width = r.w * 2 + "px"; r.canvas.style.height = r.h * 2 + "px";
    chatLine(r.canvas);
  }
  function chatSys(text) { const s = document.createElement("span"); s.textContent = text; chatLine(s, "sys"); }

  /* ---------- Click areas, radii and paths ---------- */
  function plainWithLines(text) { return MC.parse(text, TX.glyphs()).map((c) => (c.glyph ? "#" : c.ch)).join(""); }
  function rebuildHelpers() {
    [radiusGroup, pathGroup].forEach((g) => { while (g.children.length) { const c = g.children.pop(); disposeTree(c); } });
    updateHoloRoot();
    if (!ui.hitboxes) return;
    for (const el of doc.elements) {
      if (el.hidden) continue;
      const local = new THREE.Vector3().fromArray(el.position);
      // Click boxes and rings are upright, at the element's place in the world (like the plugin's).
      const base = elWorld(el);
      if (el.click.actions.length) {
        const [w, h] = M.hitbox(el, plainWithLines(el.text.text));
        const box = new THREE.Mesh(new THREE.BoxGeometry(w, h, w), new THREE.MeshBasicMaterial({ color: 0xffc24a, transparent: true, opacity: ui.interact ? 0.12 : 0.05, depthWrite: false }));
        const edges = new THREE.LineSegments(new THREE.EdgesGeometry(box.geometry), new THREE.LineBasicMaterial({ color: 0xffc24a, transparent: true, opacity: el.id === ui.sel ? 0.9 : 0.45 }));
        // Matches the plugin: text boxes start at the element, item and block boxes are centred on it.
        const y = el.type === "text" ? base.y + h / 2 : base.y;
        box.position.set(base.x, y, base.z); edges.position.copy(box.position);
        box.userData.hitbox = el.id; edges.userData.hitbox = el.id;
        radiusGroup.add(box, edges);
      }
      if (el.id !== ui.sel) continue;
      const rings = [];
      el.animations.forEach((c) => { if (c.trigger === "approach" && c.enabled !== false) rings.push([c.radius, 0xffc24a]); });
      if (el.proximity.within > 0) rings.push([el.proximity.within, 0xff5a75]);
      if (el.proximity.beyond > 0) rings.push([el.proximity.beyond, 0xed1c43]);
      for (const [r, color] of rings) {
        const ring = new THREE.Mesh(new THREE.RingGeometry(r - 0.03, r + 0.03, 96), new THREE.MeshBasicMaterial({ color, side: THREE.DoubleSide, transparent: true, opacity: 0.7 }));
        ring.rotation.x = -Math.PI / 2; ring.position.set(base.x, 0.02, base.z); radiusGroup.add(ring);
      }
      const clip = selClip();
      if (clip && clip.type === "move" && clip.points && clip.points.length > 1) {
        const pts = clip.points.map((p) => new THREE.Vector3(local.x + p[0], local.y + p[1], local.z + p[2]));
        pathGroup.add(new THREE.Line(new THREE.BufferGeometry().setFromPoints(pts), new THREE.LineBasicMaterial({ color: 0xff5a75 })));
        pts.forEach((p) => { const d = new THREE.Mesh(new THREE.SphereGeometry(0.035, 10, 8), new THREE.MeshBasicMaterial({ color: 0xff5a75 })); d.position.copy(p); pathGroup.add(d); });
      }
    }
  }

  /* ---------- Per-frame update ---------- */
  const tmpQ = new THREE.Quaternion(), rotQ = new THREE.Quaternion(), eul = new THREE.Euler();
  function distXZ(el) { return Math.hypot(ui.viewer.x - el.position[0], ui.viewer.z - el.position[2]); }
  function viewerDist(el) { return Math.hypot(ui.viewer.x - el.position[0], 1.62 - el.position[1] < 0 ? 0 : 0, ui.viewer.z - el.position[2]); }

  function updateElements() {
    const step = doc.settings.updateTicks;
    const tText = Math.floor(play.t / step) * step;
    const holoVisible = !(doc.visibility.showWithin > 0) || Math.hypot(ui.viewer.x, ui.viewer.z) <= doc.visibility.showWithin;
    updateHoloRoot();
    for (const el of doc.elements) {
      let o = objs.get(el.id);
      if (!o) o = buildObject(el);
      // approach triggers (the plugin measures from the player's feet to the element)
      const w = elWorld(el);
      const near = el.animations.some((c) => c.trigger === "approach" && c.enabled !== false && Math.hypot(ui.viewer.x - w.x, 0 - w.y, ui.viewer.z - w.z) <= c.radius);
      if (near && !play.near[el.id]) trigger(el, "approach");
      play.near[el.id] = near;
      const d = Math.hypot(ui.viewer.x - w.x, -w.y, ui.viewer.z - w.z);
      const proxOk = (!(el.proximity.within > 0) || d <= el.proximity.within) && (!(el.proximity.beyond > 0) || d >= el.proximity.beyond);
      o.root.visible = !el.hidden && holoVisible && proxOk;
      if (!o.root.visible) continue;
      const tr = play.triggers[el.id] || null;
      const s = A.evaluate(el, play.t, tr);
      o.root.position.set(el.position[0] + s.offset[0], el.position[1] + s.offset[1], el.position[2] + s.offset[2]);
      eul.set(rad(el.rotation[0] + s.rotation[0]), rad(el.rotation[1] + s.rotation[1]), rad(el.rotation[2] + s.rotation[2]), "YXZ");
      rotQ.setFromEuler(eul);
      // Billboards turn the display towards the viewer before its own rotation applies.
      // Fixed elements turn with the hologram (holoRoot); billboarded ones ignore its turn.
      const mode = effBillboard(el);
      if (mode === "fixed") {
        o.spin.quaternion.copy(rotQ);
      } else {
        billboard(mode, elWorld(el, s.offset), tmpQ);
        o.spin.quaternion.copy(holoQInv).multiply(tmpQ).multiply(rotQ);
      }
      const sc = el.scale.map((v, k) => (Math.abs(v * s.scale[k]) < 1e-4 ? 1e-4 : v * s.scale[k]));
      o.spin.scale.set(sc[0], sc[1], sc[2]);
      if (el.type === "text") {
        const st = tText === play.t ? s : A.evaluate(el, tText, tr);
        const opacity = Math.round(st.opacity * el.text.opacity);
        const key = st.text + "|" + opacity + "|" + JSON.stringify(el.text) + "|" + ui.viewer.name;
        if (key !== o.textKey || o.obf) {
          o.textKey = key;
          const r = textCanvas(el, st.text, opacity);
          o.obf = r.obfuscated;
          const m = o.mesh.material;
          if (m.map) m.map.dispose();
          m.map = canvasTex(r.canvas); m.needsUpdate = true;
          o.mesh.visible = !r.empty || el.text.background !== "none";
          o.mesh.scale.set(r.w * 0.025, r.h * 0.025, 1);
          o.mesh.position.y = (r.h * 0.025) / 2;
          // Minecraft draws text displays from the bottom edge, so the anchor is the bottom centre.
        }
      }
    }
    if (renderer) viewerObj.position.set(ui.viewer.x, 0, ui.viewer.z), viewerObj.rotation.y = Math.atan2(-ui.viewer.x, -ui.viewer.z) + Math.PI;
  }
  function billboard(mode, pos, out) {
    if (mode === "center") return out.copy(camera.quaternion);
    if (mode === "vertical") { const a = Math.atan2(camera.position.x - pos.x, camera.position.z - pos.z); return out.setFromAxisAngle(new THREE.Vector3(0, 1, 0), a); }
    if (mode === "horizontal") { const e = new THREE.Euler().setFromQuaternion(camera.quaternion, "YXZ"); return out.setFromEuler(new THREE.Euler(e.x, 0, 0, "YXZ")); }
    return out.identity();
  }

  /* ---------- Render loop ---------- */
  function resize() {
    if (!renderer) return;
    const w = vp.clientWidth, h = vp.clientHeight;
    if (!w || !h) return;
    if (canvas.width !== Math.round(w * renderer.getPixelRatio()) || canvas.height !== Math.round(h * renderer.getPixelRatio())) {
      renderer.setSize(w, h, false); camera.aspect = w / h; camera.updateProjectionMatrix();
    }
  }
  function frame(now) {
    const dt = Math.min(0.1, (now - play.last) / 1000);
    play.last = now;
    if (play.playing) { play.t += dt * 20 * play.speed; drawHead(); }
    if (ui.playerView) { camera.position.set(ui.viewer.x, 1.62, ui.viewer.z); }
    if (orbit && !ui.playerView) orbit.update();
    updateElements();
    if (renderer) { resize(); renderer.render(scene, camera); }
    requestAnimationFrame(frame);
  }

  function frameCamera() {
    if (!orbit) return;
    updateElements();
    const box = new THREE.Box3();
    objs.forEach((o) => { if (o.root.visible) box.expandByObject(o.root); });
    if (box.isEmpty()) box.set(new THREE.Vector3(-1, 0, -1), new THREE.Vector3(1, 2, 1));
    const c = box.getCenter(new THREE.Vector3()), size = Math.max(1.5, box.getSize(new THREE.Vector3()).length());
    orbit.target.copy(c);
    const dir = camera.position.clone().sub(orbit.target).normalize();
    if (!isFinite(dir.x) || dir.length() < 0.5) dir.set(0.55, 0.35, 0.75).normalize();
    camera.position.copy(c).add(dir.multiplyScalar(size * 1.5));
    orbit.update();
  }

  /* ================= Elements panel ================= */
  const ICONS = {
    text: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M5 6h14M12 6v13M9 19h6"/></svg>',
    item: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"><path d="M12 3l7 7-7 11-7-11z"/><path d="M5 10h14"/></svg>',
    block: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"><path d="M12 3l8 4.5v9L12 21l-8-4.5v-9z"/><path d="M12 12l8-4.5M12 12v9M12 12L4 7.5"/></svg>',
    player: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"><rect x="8" y="3" width="8" height="7" rx="1"/><path d="M6 21v-8a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v8"/></svg>',
    eye: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8"><path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/></svg>',
    eyeOff: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"><path d="M3 3l18 18M10.6 5.1A10 10 0 0 1 12 5c6 0 10 7 10 7a17 17 0 0 1-3.2 3.9M6.6 6.6A17 17 0 0 0 2 12s4 7 10 7a9.7 9.7 0 0 0 5.4-1.6"/></svg>',
  };
  $("viewerIcon").innerHTML = ICONS.player;

  function renderElements() {
    const list = $("elList");
    $("elCount").textContent = doc.elements.length + (doc.elements.length === 1 ? " element" : " elements");
    if (!doc.elements.length) { list.innerHTML = '<div class="empty">No elements yet.<br>Add text, an item or a block above.</div>'; }
    else list.innerHTML = doc.elements.map((e) => `
      <div class="el-item${e.hidden ? " hidden-el" : ""}" role="option" tabindex="0" data-id="${esc(e.id)}" aria-selected="${e.id === ui.sel}">
        <span class="el-icon">${ICONS[e.type]}</span>
        <span class="el-name" title="${esc(e.name)}">${esc(e.name)}</span>
        <span class="el-meta">${e.animations.length ? `<span class="chip-sm" title="Animations">${e.animations.length}</span>` : ""}${e.click.actions.length ? '<span class="chip-sm" title="Clickable">click</span>' : ""}
          <button class="eye" data-eye="${esc(e.id)}" title="${e.hidden ? "Show in preview" : "Hide in preview (not in the file)"}" aria-label="${e.hidden ? "Show" : "Hide"} ${esc(e.name)}">${e.hidden ? ICONS.eyeOff : ICONS.eye}</button></span>
      </div>`).join("");
    $("viewerItem").setAttribute("aria-selected", ui.sel === "__viewer");
    $("viewerDist").textContent = Math.hypot(ui.viewer.x, ui.viewer.z).toFixed(1) + " m";
    const has = !!sel();
    ["elUp", "elDown", "elDup", "elDel"].forEach((id) => ($(id).disabled = !has));
  }
  $("elList").addEventListener("click", (e) => {
    const eye = e.target.closest("[data-eye]");
    if (eye) { const el = doc.elements.find((x) => x.id === eye.dataset.eye); if (el) { el.hidden = !el.hidden; renderElements(); rebuildHelpers(); autosave(); } return; }
    const item = e.target.closest("[data-id]"); if (item) select(item.dataset.id);
  });
  $("elList").addEventListener("keydown", (e) => {
    if (e.key !== "ArrowDown" && e.key !== "ArrowUp") return;
    e.preventDefault();
    const i = doc.elements.findIndex((x) => x.id === ui.sel), n = doc.elements[Math.max(0, Math.min(doc.elements.length - 1, i + (e.key === "ArrowDown" ? 1 : -1)))];
    if (n) { select(n.id); const node = $("elList").querySelector(`[data-id="${CSS.escape(n.id)}"]`); if (node) node.focus(); }
  });
  $("viewerItem").addEventListener("click", () => select("__viewer"));
  document.querySelectorAll("[data-add]").forEach((b) => b.addEventListener("click", () => addElement(b.dataset.add)));

  function addElement(type) {
    remember();
    const el = M.newElement(type, doc);
    // Stack new elements above the highest one.
    const top = doc.elements.reduce((m, e) => Math.max(m, e.position[1]), -Infinity);
    if (isFinite(top)) el.position[1] = r3(top + 0.35);
    doc.elements.push(el);
    select(el.id); structureChanged();
  }
  $("elDup").addEventListener("click", duplicate);
  function duplicate() {
    const el = sel(); if (!el) return;
    remember();
    const c = JSON.parse(JSON.stringify(el));
    c.id = M.uniqueId(doc, el.id.replace(/\d+$/, "")); c.name = el.name + " copy"; c.position[0] = r3(c.position[0] + 0.5);
    c.animations.forEach((a) => (a.id = Math.random().toString(36).slice(2, 8)));
    doc.elements.splice(doc.elements.indexOf(el) + 1, 0, c);
    select(c.id); structureChanged();
  }
  $("elDel").addEventListener("click", deleteSelected);
  function deleteSelected() {
    const el = sel(); if (!el) return;
    remember();
    const i = doc.elements.indexOf(el);
    doc.elements.splice(i, 1);
    const n = doc.elements[Math.min(i, doc.elements.length - 1)];
    ui.sel = n ? n.id : null; ui.clip = null;
    structureChanged();
  }
  function move(dir) {
    const el = sel(); if (!el) return;
    const i = doc.elements.indexOf(el), j = i + dir;
    if (j < 0 || j >= doc.elements.length) return;
    remember();
    doc.elements.splice(i, 1); doc.elements.splice(j, 0, el);
    structureChanged();
  }
  $("elUp").addEventListener("click", () => move(-1));
  $("elDown").addEventListener("click", () => move(1));

  function select(id) {
    ui.sel = id;
    const el = sel();
    if (!el || !el.animations.some((c) => c.id === ui.clip)) ui.clip = el && el.animations[0] ? el.animations[0].id : null;
    if (id === "__viewer" && ui.tab !== "holo") ui.tab = "holo";
    renderElements(); renderProps(); attachGizmo(); rebuildHelpers(); drawTimeline(); autosave();
  }

  /* ================= Properties ================= */
  const field = (label, html, hint) => `<label class="field">${esc(label)}${html}${hint ? `<span class="hint">${hint}</span>` : ""}</label>`;
  const inp = (scope, path, value, type, attrs) => `<input data-s="${scope}" data-p="${path}" data-t="${type || "str"}" value="${esc(value)}" ${attrs || ""}>`;
  const numIn = (scope, path, value, attrs) => inp(scope, path, value, "num", 'type="number" step="any" ' + (attrs || ""));
  const intIn = (scope, path, value, attrs) => inp(scope, path, value, "int", 'type="number" step="1" ' + (attrs || ""));
  const chk = (scope, path, value, label) => `<label class="check"><input type="checkbox" data-s="${scope}" data-p="${path}" data-t="bool" ${value ? "checked" : ""}> ${esc(label)}</label>`;
  const selIn = (scope, path, value, opts) => `<select data-s="${scope}" data-p="${path}" data-t="str">${opts.map((o) => { const [v, l] = Array.isArray(o) ? o : [o, o]; return `<option value="${esc(v)}"${String(v) === String(value) ? " selected" : ""}>${esc(l)}</option>`; }).join("")}</select>`;
  const xyz = (label, scope, path, v, step) => `<div class="xyz"><span>${esc(label)}</span>${["X", "Y", "Z"].map((a, i) => `<span class="ax" data-ax="${a}"><input type="number" step="${step}" data-s="${scope}" data-p="${path}.${i}" data-t="num" value="${v[i]}" aria-label="${esc(label)} ${a}"></span>`).join("")}</div>`;

  function renderTabs() {
    const el = sel();
    document.querySelectorAll("#tabs [data-tab]").forEach((b) => {
      b.setAttribute("aria-selected", b.dataset.tab === ui.tab);
      const n = b.dataset.tab === "anim" && el ? el.animations.length : b.dataset.tab === "click" && el ? el.click.actions.length : b.dataset.tab === "holo" ? M.check(doc).filter((p) => p.level === "bad").length : 0;
      b.innerHTML = { element: "Element", anim: "Animation", click: "Click", holo: "Hologram" }[b.dataset.tab] + (n ? `<span class="badge">${n}</span>` : "");
    });
  }
  $("tabs").addEventListener("click", (e) => { const b = e.target.closest("[data-tab]"); if (b) { ui.tab = b.dataset.tab; renderProps(); } });

  function renderProps() {
    renderTabs();
    const el = sel(), p = $("props");
    if (ui.tab === "holo") { p.innerHTML = holoTab(); afterHolo(); return; }
    if (!el) { p.innerHTML = `<div class="block"><p class="hint">${ui.sel === "__viewer" ? "The preview player is set up in the Hologram tab." : "Select an element, or add one on the left."}</p></div>`; return; }
    if (ui.tab === "element") p.innerHTML = elementTab(el);
    if (ui.tab === "anim") p.innerHTML = animTab(el);
    if (ui.tab === "click") p.innerHTML = clickTab(el);
    afterRender(el);
  }

  const MM_COLORS = ["#ffffff", "#aaaaaa", "#555555", "#ff5555", "#ffaa00", "#ffff55", "#55ff55", "#55ffff", "#5555ff", "#ff55ff", "#ff5a75", "#ed1c43"];
  function elementTab(el) {
    let h = `<div class="block">${field("Name", inp("el", "name", el.name, "str", 'maxlength="40"'))}</div>`;
    if (el.type === "text") {
      h += `<div class="block"><div class="block-head"><h3>Text</h3><span class="hint">MiniMessage, &amp; codes, glyphs</span></div>
        <div class="mm-tools" id="mmTools">
          ${MM_COLORS.map((c) => `<button class="btn sw" data-mm-color="${c}" title="${c}" style="background:${c}" aria-label="Colour ${c}"></button>`).join("")}
          <button class="btn" data-mm="<bold>|</bold>" title="Bold"><b>B</b></button>
          <button class="btn" data-mm="<italic>|</italic>" title="Italic"><i>I</i></button>
          <button class="btn" data-mm="<underlined>|</underlined>" title="Underline"><u>U</u></button>
          <button class="btn" data-mm="<gradient:#ED1C43:#FF6F8A>|</gradient>" title="Gradient">Gradient</button>
          <button class="btn" data-mm="<rainbow>|</rainbow>" title="Rainbow">Rainbow</button>
          <button class="btn" data-mm="\n|" title="New line">New line</button>
          <button class="btn" id="phBtn" title="Insert a placeholder">%…%</button>
          <button class="btn" id="glyphBtn" title="Insert a pixel glyph or symbol from the Glyph Library">Glyph</button>
          <button class="btn" id="symBtn" title="Insert a Unicode symbol (works without the resource pack)">Symbols</button>
        </div>
        <textarea class="mm" id="mmText" data-s="el" data-p="text.text" data-t="str" spellcheck="false" aria-label="Text">${esc(el.text.text)}</textarea>
        <div class="mm-preview checker" id="mmPreview"></div>
        ${chk("el", "text.perPlayer", el.text.perPlayer, "Each player sees their own copy")}
        <span class="hint">Needed for %player_name% and other player placeholders. Uses one entity per nearby player.</span>
        <div class="row2">
          ${field("Background", selIn("el", "text.background", ["default", "none"].includes(el.text.background) ? el.text.background : "custom", [["default", "Default (dark)"], ["none", "None"], ["custom", "Colour…"]]))}
          ${field("Alignment", selIn("el", "text.alignment", el.text.alignment, ["center", "left", "right"]))}
        </div>
        ${!["default", "none"].includes(el.text.background) ? `<div class="row2">${field("Colour", `<input type="color" id="bgColor" value="${bgHex(el.text.background)}">`)}${field("Opacity", `<input type="range" id="bgAlpha" min="0" max="255" value="${bgAlpha(el.text.background)}">`)}</div>` : ""}
        <div class="row2">
          ${field("Line width", intIn("el", "text.lineWidth", el.text.lineWidth, 'min="10" max="2000"'), "In pixels before wrapping")}
          ${field("Text opacity", intIn("el", "text.opacity", el.text.opacity, 'min="0" max="255"'), "0–255")}
        </div>
        <div class="row2">${chk("el", "text.shadow", el.text.shadow, "Shadow")}${chk("el", "text.seeThrough", el.text.seeThrough, "Visible through blocks")}</div>
      </div>`;
    }
    if (el.type === "item") {
      h += `<div class="block"><div class="block-head"><h3>Item</h3>${TX.hasItem(el.item.id) ? '<span class="hint">Real texture</span>' : '<span class="hint">Generated preview</span>'}</div>
        ${field("Item id", inp("el", "item.id", el.item.id, "str", 'list="itemIds" spellcheck="false"'), "e.g. minecraft:diamond_sword")}
        ${field("Display", selIn("el", "item.display", el.item.display, M.ITEM_DISPLAYS), "How Minecraft holds the item: fixed is like an item frame.")}
      </div>`;
    }
    if (el.type === "block") {
      h += `<div class="block"><h3>Block</h3>${field("Block", inp("el", "block.id", el.block.id, "str", 'list="blockIds" spellcheck="false"'), "Block states work too: minecraft:oak_stairs[facing=east]")}</div>`;
    }
    h += `<div class="block"><div class="block-head"><h3>Transform</h3><button class="btn sm ghost" id="resetTf">Reset</button></div>
      ${xyz("Position", "el", "position", el.position, 0.0625)}
      ${xyz("Rotation", "el", "rotation", el.rotation, 15)}
      ${xyz("Scale", "el", "scale", el.scale, 0.1)}
      ${field("Facing", selIn("el", "billboard", el.billboard, M.BILLBOARDS), orientation().mode !== "elements" ? "The hologram's Facing (Hologram tab) is set to " + (orientation().mode === "static" ? "fixed" : "face players") + " for every element, so this is ignored." : el.billboard === "center" ? "Always turns to face each player." : el.billboard === "fixed" ? "Keeps its rotation and turns with the hologram's direction." : "")}
    </div>`;
    if (el.type !== "text") {
      h += `<div class="block"><h3>Look</h3>
        <div class="inline">${chk("el", "glowOn", !!el.glow, "Glow outline")}${el.glow ? `<input type="color" data-s="el" data-p="glow" data-t="str" value="${esc(el.glow)}" aria-label="Glow colour" style="max-width:60px">` : ""}</div>
        ${field("Light level", `<div class="inline"><input type="range" min="-1" max="15" step="1" data-s="el" data-p="brightness" data-t="int" value="${el.brightness}" aria-label="Light level"><span class="hint mono" style="min-width:56px">${el.brightness < 0 ? "world" : el.brightness}</span></div>`, "Left = lit by the world, right = always bright.")}
      </div>`;
    }
    h += `<div class="block"><h3>Shown to players</h3>
      <div class="row2">${field("Within (blocks)", numIn("el", "proximity.within", el.proximity.within, 'min="0"'), "0 = no limit")}${field("Further than", numIn("el", "proximity.beyond", el.proximity.beyond, 'min="0"'), "0 = no limit")}</div>
      <span class="hint">Use both on two elements to swap what players see up close and far away.</span></div>`;
    const probs = M.check(doc).filter((p) => p.el === el.id);
    if (probs.length) h += `<div class="block">${probs.map((p) => `<div class="msg ${p.level}">${esc(p.text)}</div>`).join("")}</div>`;
    return h;
  }
  const bgHex = (b) => { const h = String(b).replace("#", ""); return "#" + (h.length === 8 ? h.slice(2) : h.length === 6 ? h : "000000"); };
  const bgAlpha = (b) => { const h = String(b).replace("#", ""); return h.length === 8 ? parseInt(h.slice(0, 2), 16) : 64; };

  function clipLabel(c) {
    const t = M.CLIP_TYPES.find((x) => x.id === c.type);
    return (t ? t.name : c.type) + (c.trigger === "approach" ? " · on approach" : c.trigger === "click" ? " · on click" : "");
  }
  const CLIP_COLORS = { float: "#ff5a75", spin: "#ed1c43", bounce: "#ffc24a", pulse: "#ff8fb1", grow: "#4ad08a", move: "#5fa8ff", keyframes: "#f28a4a", fade: "#c3c8d2", typewriter: "#e9ebf0", rainbow: "#ff6b6b", colorcycle: "#d98bff" };

  function animTab(el) {
    const c = selClip();
    let h = `<div class="block"><div class="block-head"><h3>Animations</h3><span class="hint">They combine</span></div>
      <div class="clip-list">${el.animations.map((x) => `<button class="clip-item${x.enabled === false ? " off" : ""}" data-clip="${x.id}" aria-selected="${x.id === ui.clip}"><span class="dot" style="background:${CLIP_COLORS[x.type] || "#888"}"></span><span>${esc(clipLabel(x))}</span><span class="hint mono">${Math.round(x.duration / (x.speed || 1))}t</span><span class="x-btn" data-del-clip="${x.id}" title="Remove" role="button" aria-label="Remove animation">×</span></button>`).join("") || '<p class="hint">No animations yet. Add one:</p>'}</div>
      <div class="clip-add">${M.CLIP_TYPES.filter((t) => t.types.includes(el.type)).map((t) => `<button class="btn" data-add-clip="${t.id}" title="${esc(t.hint)}">+ ${esc(t.name)}</button>`).join("")}</div></div>`;
    if (!c) return h;
    h += `<div class="block"><div class="block-head"><h3>${esc(clipLabel(c))}</h3>${chk("clip", "enabled", c.enabled !== false, "On")}</div>`;
    const axis = field("Axis", selIn("clip", "axis", c.axis || "y", [["x", "X (east-west)"], ["y", "Y (up)"], ["z", "Z (north-south)"]]));
    switch (c.type) {
      case "float": h += `<div class="row2">${axis}${field("Distance (blocks)", numIn("clip", "amplitude", c.amplitude, 'step="0.01"'))}</div>`; break;
      case "spin": h += `<div class="row2">${axis}${field("Degrees per cycle", numIn("clip", "degrees", c.degrees, 'step="15"'))}</div>`; break;
      case "bounce": h += field("Height (blocks)", numIn("clip", "height", c.height, 'step="0.05"')); break;
      case "pulse": case "grow": h += `<div class="row2">${field("From (scale)", numIn("clip", "from", c.from, 'step="0.05"'))}${field("To (scale)", numIn("clip", "to", c.to, 'step="0.05"'))}</div>`; break;
      case "fade": h += `<div class="row2">${field("From opacity", intIn("clip", "from", c.from, 'min="0" max="255"'))}${field("To opacity", intIn("clip", "to", c.to, 'min="0" max="255"'))}</div><span class="hint">0 = invisible, 255 = solid. Only text can fade.</span>`; break;
      case "typewriter": h += `<span class="hint">Letters appear over the duration; the gap holds the full text before it starts again.</span>`; break;
      case "rainbow": h += `<span class="hint">Replaces the text's colours with a moving rainbow.</span>`; break;
      case "colorcycle":
        h += `<div class="field">Colours<div class="inline" style="flex-wrap:wrap">${(c.colors || []).map((col, i) => `<span class="inline"><input type="color" data-s="clip" data-p="colors.${i}" data-t="str" value="${esc(col)}" style="width:44px"><span class="x-btn" data-del-color="${i}" role="button" aria-label="Remove colour">×</span></span>`).join("")}<button class="btn sm" id="addColor">+ Colour</button></div></div>`;
        break;
      case "move":
        h += `<div class="field">Path points <span class="hint">(offsets from the element, in blocks)</span></div><div class="key-table">${(c.points || []).map((p, i) => `<div class="prop-line"><span>Point ${i + 1}</span>${[0, 1, 2].map((k) => `<input type="number" step="0.0625" data-s="clip" data-p="points.${i}.${k}" data-t="num" value="${p[k]}" aria-label="Point ${i + 1} ${"XYZ"[k]}">`).join("")}<span class="x-btn" data-del-point="${i}" role="button" aria-label="Remove point">×</span></div>`).join("")}</div><div class="inline"><button class="btn sm" id="addPoint">+ Point</button><button class="btn sm ghost" id="closePath" title="Add the first point at the end so the path loops smoothly">Close loop</button></div>`;
        break;
      case "keyframes":
        h += `<div class="field">Keys <span class="hint">(t from 0 = start to 1 = end of the cycle; values are added to the element)</span></div><div class="key-table">${(c.keys || []).map((k, i) => `<div class="key-card"><div class="key-head">Key ${i + 1} at t <input type="number" min="0" max="1" step="0.05" data-s="clip" data-p="keys.${i}.t" data-t="num" value="${k.t}"><span class="grow"></span><span class="x-btn" data-del-key="${i}" role="button" aria-label="Remove key">×</span></div>
          ${[["position", "Move", 0.0625, [0, 0, 0]], ["rotation", "Rotate", 15, [0, 0, 0]], ["scale", "Scale", 0.1, [1, 1, 1]]].map(([prop, label, step, def]) => `<div class="prop-line"><label class="check"><input type="checkbox" data-key-prop="${i}:${prop}" ${k[prop] ? "checked" : ""}> ${label}</label>${[0, 1, 2].map((x) => `<input type="number" step="${step}" ${k[prop] ? "" : "disabled"} data-s="clip" data-p="keys.${i}.${prop}.${x}" data-t="num" value="${(k[prop] || def)[x]}" aria-label="${label} ${"XYZ"[x]}">`).join("")}<span></span></div>`).join("")}
          <div class="prop-line"><label class="check"><input type="checkbox" data-key-prop="${i}:opacity" ${k.opacity != null ? "checked" : ""}> Opacity</label><input type="number" min="0" max="255" ${k.opacity != null ? "" : "disabled"} data-s="clip" data-p="keys.${i}.opacity" data-t="num" value="${k.opacity != null ? k.opacity : 255}"><span></span><span></span><span></span></div></div>`).join("")}</div>
          <button class="btn sm" id="addKey">+ Key at the playhead</button>`;
        break;
    }
    h += `</div><div class="block"><h3>Timing</h3>
      <div class="row3">${field("Start (ticks)", intIn("clip", "start", c.start, 'min="0"'))}${field("Length (ticks)", intIn("clip", "duration", c.duration, 'min="1"'))}${field("Speed", numIn("clip", "speed", c.speed, 'min="0.01" step="0.25"'))}</div>
      <div class="row2">${field("Repeat", selIn("clip", "loop", c.loop, [["loop", "Loop"], ["pingpong", "Back and forth"], ["once", "Once"]]))}${field("Pause after (ticks)", intIn("clip", "gap", c.gap, 'min="0"'))}</div>
      <div class="ease-row">${field("Easing", selIn("clip", "easing", c.easing, M.EASINGS))}<canvas id="easeCanvas" width="128" height="80" aria-hidden="true"></canvas></div>
      <span class="hint">20 ticks = 1 second. One cycle takes ${(c.duration / (c.speed || 1) / 20).toFixed(2)} s.</span>
      <div class="row2">${field("Starts", selIn("clip", "trigger", c.trigger, [["always", "Straight away"], ["approach", "When a player comes near"], ["click", "When clicked"]]))}${c.trigger === "approach" ? field("Radius (blocks)", numIn("clip", "radius", c.radius, 'min="0.5" step="0.5"')) : "<span></span>"}</div>
      ${c.trigger === "click" && !el.click.actions.length ? '<div class="msg warn">Add a click action in the Click tab, or the element can\'t be clicked.</div>' : ""}
      ${M.TEXT_ONLY.includes(c.type) && el.type !== "text" ? '<div class="msg warn">This animation only works on text.</div>' : ""}
    </div>`;
    return h;
  }

  function clickTab(el) {
    const c = el.click;
    return `<div class="block"><div class="block-head"><h3>When clicked</h3><button class="btn sm" id="testClick" ${c.actions.length ? "" : "disabled"}>Test click</button></div>
      <div class="key-table">${c.actions.map((a, i) => `<div class="action-row">${selIn("action:" + i, "type", a.type, M.ACTIONS)}${a.type === "play" ? '<span class="hint">Replays this element\'s click animations</span>' : inp("action:" + i, "value", a.value, "str", `placeholder="${{ message: "<green>Hello %player_name%!", player_command: "spawn", console_command: "give %player_name% diamond 1", sound: "minecraft:entity.experience_orb.pickup" }[a.type] || ""}" spellcheck="false" ${a.type === "sound" ? 'list="soundIds"' : ""}`)}<span class="x-btn" data-del-action="${i}" role="button" aria-label="Remove action">×</span></div>`).join("") || '<p class="hint">Nothing happens yet. Add an action to make this element clickable.</p>'}</div>
      <button class="btn sm" id="addAction">+ Action</button>
      <span class="hint">Commands are written without the slash. %player_name% is replaced with the player who clicked.</span>
    </div>
    <div class="block"><h3>Click settings</h3>
      ${field("Button", selIn("el", "click.button", c.button, [["any", "Left or right"], ["right", "Right click"], ["left", "Left click"]]))}
      ${field("Cooldown (ticks)", intIn("el", "click.cooldown", c.cooldown, 'min="0"'), `Per player. ${(c.cooldown / 20).toFixed(2)} s.`)}
      <div class="row2">${field("Click area width", numIn("el", "click.hitbox.0", c.hitbox[0], 'min="0" step="0.1"'))}${field("Height", numIn("el", "click.hitbox.1", c.hitbox[1], 'min="0" step="0.1"'))}</div>
      <span class="hint">0 = sized from the element. The yellow box in the preview shows it.</span>
    </div>`;
  }

  function holoTab() {
    const v = doc.visibility, probs = M.check(doc);
    const loc = doc.location;
    return `<div class="block"><h3>File</h3>
      ${field("Name", inp("doc", "name", doc.name, "str", 'maxlength="32" spellcheck="false"'), "plugins/PHUWMC/holograms/" + esc(doc.name) + ".json")}
      ${chk("doc", "enabled", doc.enabled !== false, "Shown (unticked = kept but hidden, like /hologram unload)")}
    </div>
    <div class="block"><div class="block-head"><h3>Facing</h3><span class="hint">/hologram face in game</span></div>
      ${field("Mode", selIn("orient", "mode", orientation().mode, [["elements", "Each element decides (Element tab)"], ["static", "Fixed, like a sign"], ["player", "Always faces players"]]))}
      <div class="compass-row"><canvas id="compass" width="240" height="240" aria-label="Direction the hologram faces. Click to set; arrow keys turn by 15 degrees." tabindex="0"></canvas>
        <div class="compass-side">
          ${field("Direction (°)", numIn("orient", "yaw", orientation().yaw, 'step="15"'), yawName(orientation().yaw))}
          <div class="dir-btns">${[["N", 180], ["E", -90], ["S", 0], ["W", 90]].map(([n, y]) => `<button class="btn sm" data-yaw="${y}" aria-label="Face ${n}">${n}</button>`).join("")}</div>
          ${field("Tilt (°)", `<input type="range" min="-90" max="90" step="5" data-s="orient" data-p="pitch" data-t="num" value="${orientation().pitch}" aria-label="Tilt">`, (orientation().pitch || 0) + "° " + (orientation().pitch > 0 ? "(top leans towards readers)" : orientation().pitch < 0 ? "(top leans away)" : ""))}
        </div></div>
      <span class="hint">The bar is the hologram seen from above; the arrow points to where readers stand. ${orientation().mode === "static" ? "Everything stays facing this way wherever players stand." : orientation().mode === "player" ? "Every element turns to face each player. The direction still turns the layout." : "The direction turns the layout and any element set to Fixed."}</span>
    </div>
    <div class="block"><h3>Location</h3>
      ${chk("doc", "hasLocation", !!loc, "Fixed location in the file")}
      ${loc ? `<div class="row2">${field("World", inp("doc", "location.world", loc.world, "str", 'spellcheck="false"'))}<span></span></div><div class="row3">${field("X", numIn("doc", "location.x", loc.x))}${field("Y", numIn("doc", "location.y", loc.y))}${field("Z", numIn("doc", "location.z", loc.z))}</div>` : '<span class="hint">No location: place it in game with <code>/hologram load ' + esc(doc.name) + ' here</code>, which saves where you stand into the file.</span>'}
    </div>
    <div class="block"><h3>Performance</h3>
      <div class="row2">${field("Update every (ticks)", intIn("doc", "settings.updateTicks", doc.settings.updateTicks, 'min="1" max="20"'), "Players' games smooth movement in between. 2 is smooth; raise it for many holograms.")}${field("View range", numIn("doc", "settings.viewRange", doc.settings.viewRange, 'min="0.1" max="10" step="0.1"'), "1 = normal entity distance")}</div>
      <span class="hint">About ${entityCount()} entities while a player is nearby.</span>
    </div>
    <div class="block"><h3>Who can see it</h3>
      ${field("Only within (blocks)", numIn("doc", "visibility.showWithin", v.showWithin, 'min="0"'), "0 = everyone in range")}
      ${field("Permission", inp("doc", "visibility.permission", v.permission, "str", 'placeholder="none" spellcheck="false"'))}
      ${field("Only these players", inp("doc", "visibility.players", v.players.join(", "), "list", 'placeholder="everyone" spellcheck="false"'), "Names separated by commas")}
    </div>
    <div class="block"><h3>Preview player</h3>
      <div class="row3">${field("Name", inp("viewer", "name", ui.viewer.name, "str", 'maxlength="16"'))}${field("X", numIn("viewer", "x", ui.viewer.x, 'step="0.5"'))}${field("Z", numIn("viewer", "z", ui.viewer.z, 'step="0.5"'))}</div>
      <span class="hint">Walk the player near the hologram (drag it in the preview) to test approach animations and distance rules. Permission and name rules aren't simulated.</span>
    </div>
    <div class="block"><h3>Checks</h3>${probs.length ? probs.map((p) => `<div class="msg ${p.level}">${esc(p.text)}</div>`).join("") : '<div class="msg good">Ready to export.</div>'}</div>`;
  }
  function entityCount() {
    let n = 0;
    for (const e of doc.elements) { n += e.type === "text" && e.text.perPlayer ? 1 : 1; if (e.click.actions.length) n++; }
    return n + (doc.elements.some((e) => e.type === "text" && e.text.perPlayer) ? " (+1 per extra player for personal text)" : "");
  }
  const YAW_NAMES = ["south", "south-west", "west", "north-west", "north", "north-east", "east", "south-east"];
  function yawName(yaw) { const i = ((Math.round((yaw || 0) / 45) % 8) + 8) % 8; return "Faces " + YAW_NAMES[i] + ": readable from the " + YAW_NAMES[i] + "."; }
  function setYaw(y, key) {
    y = ((Math.round(y) % 360) + 540) % 360 - 180; // -180..180
    if (y === -180) y = 180;
    edit(key || "orient:yaw", () => { doc.orientation = Object.assign({ mode: "elements", yaw: 0, pitch: 0 }, doc.orientation, { yaw: y }); }, false);
    const inp = $("props").querySelector('[data-s="orient"][data-p="yaw"]'); if (inp && document.activeElement !== inp) inp.value = y;
    drawCompass();
  }
  function drawCompass() {
    const cv = $("compass"); if (!cv) return;
    const g = cv.getContext("2d"), W = 240, c = W / 2, r = 96, o = orientation();
    g.clearRect(0, 0, W, W);
    g.strokeStyle = "#363d4a"; g.lineWidth = 2; g.beginPath(); g.arc(c, c, r, 0, Math.PI * 2); g.stroke();
    for (let a = 0; a < 360; a += 15) {
      const t = (a * Math.PI) / 180, l = a % 90 === 0 ? 12 : a % 45 === 0 ? 8 : 4;
      g.strokeStyle = a % 90 === 0 ? "#8b93a3" : "#4a5263"; g.beginPath();
      g.moveTo(c + Math.sin(t) * r, c - Math.cos(t) * r); g.lineTo(c + Math.sin(t) * (r - l), c - Math.cos(t) * (r - l)); g.stroke();
    }
    g.font = "600 15px system-ui,sans-serif"; g.textAlign = "center"; g.textBaseline = "middle";
    [["N", 0, -1, "#ff6b6b"], ["E", 1, 0, "#c3c8d2"], ["S", 0, 1, "#c3c8d2"], ["W", -1, 0, "#c3c8d2"]].forEach(([t, x, y, col]) => { g.fillStyle = col; g.fillText(t, c + x * (r + 14), c + y * (r + 14)); });
    // Facing vector in Minecraft: (-sin yaw, cos yaw) in x/z; on the dial east is right and south is down.
    const yaw = rad(o.yaw || 0), dx = -Math.sin(yaw), dz = Math.cos(yaw);
    // The sign: a bar across, with an arrow showing which way its face points.
    g.strokeStyle = o.mode === "player" ? "#6b7280" : "#ff5a75"; g.lineWidth = 6; g.lineCap = "round";
    g.beginPath(); g.moveTo(c - dz * 34, c + dx * 34); g.lineTo(c + dz * 34, c - dx * 34); g.stroke();
    g.lineWidth = 3; g.beginPath(); g.moveTo(c, c); g.lineTo(c + dx * (r - 22), c + dz * (r - 22)); g.stroke();
    g.fillStyle = g.strokeStyle; g.beginPath();
    const tx = c + dx * (r - 14), ty = c + dz * (r - 14), px = -dz, py = dx;
    g.moveTo(tx, ty); g.lineTo(tx - dx * 12 + px * 7, ty - dz * 12 + py * 7); g.lineTo(tx - dx * 12 - px * 7, ty - dz * 12 - py * 7); g.closePath(); g.fill();
  }
  function afterHolo() {
    drawCompass();
    const cv = $("compass");
    if (cv) {
      const pick = (e) => {
        const r = cv.getBoundingClientRect(), x = (e.clientX - r.left) / r.width * 240 - 120, y = (e.clientY - r.top) / r.height * 240 - 120;
        // dx = -sin(yaw), dz = cos(yaw)  ->  yaw = atan2(-dx, dz)
        let y2 = deg(Math.atan2(-x, y));
        if (!e.shiftKey) y2 = Math.round(y2 / 15) * 15;
        setYaw(y2, "orient:dial");
      };
      cv.addEventListener("pointerdown", (e) => { pick(e); cv.setPointerCapture(e.pointerId); const mv = (ev) => pick(ev); cv.addEventListener("pointermove", mv); cv.addEventListener("pointerup", () => { cv.removeEventListener("pointermove", mv); hist.lastKey = null; renderProps(); }, { once: true }); });
      cv.addEventListener("keydown", (e) => {
        if (e.key === "ArrowLeft" || e.key === "ArrowRight") { e.preventDefault(); setYaw((orientation().yaw || 0) + (e.key === "ArrowRight" ? 15 : -15), "orient:key"); }
      });
    }
    $("props").querySelectorAll("[data-yaw]").forEach((b) => b.addEventListener("click", () => { setYaw(+b.dataset.yaw, null); renderProps(); }));
  }

  function afterRender(el) {
    const p = $("props");
    if (ui.tab === "element" && el.type === "text") drawMMPreview(el);
    if (ui.tab === "anim") drawEase();
    // button handlers
    p.querySelectorAll("[data-mm-color]").forEach((b) => b.addEventListener("click", () => wrapMM(`<color:${b.dataset.mmColor}>`, "</color>")));
    p.querySelectorAll("[data-mm]").forEach((b) => b.addEventListener("click", () => { const [a, z] = b.dataset.mm.split("|"); wrapMM(a.replace("\\n", "\n"), z); }));
    const ph = $("phBtn"); if (ph) ph.addEventListener("click", () => pickList("Placeholder", ["%player_name%", "%player_name_colored%", "%rank%", "%rank_prefix%", "%online_players%", "%max_players%", "%server_name%", "%tps%", "%player_ping%", "%player_world%", "%afk%"], (v) => wrapMM(v, "")));
    const gb = $("glyphBtn"); if (gb) gb.addEventListener("click", () => openGlyphs());
    const sb = $("symBtn"); if (sb) sb.addEventListener("click", () => openGlyphs({ kind: "unicode", title: "Insert a symbol" }));
    const bc = $("bgColor"), ba = $("bgAlpha");
    if (bc) { const upd = () => edit("bg", () => { el.text.background = "#" + (+ba.value).toString(16).padStart(2, "0") + bc.value.slice(1); }); bc.addEventListener("input", upd); ba.addEventListener("input", upd); }
    const rt = $("resetTf"); if (rt) rt.addEventListener("click", () => edit(null, () => { el.rotation = [0, 0, 0]; el.scale = [1, 1, 1]; }, true));
    p.querySelectorAll("[data-clip]").forEach((b) => b.addEventListener("click", (e) => { if (e.target.closest("[data-del-clip]")) return; ui.clip = b.dataset.clip; renderProps(); drawTimeline(); rebuildHelpers(); }));
    p.querySelectorAll("[data-del-clip]").forEach((b) => b.addEventListener("click", () => edit(null, () => { el.animations = el.animations.filter((c) => c.id !== b.dataset.delClip); if (ui.clip === b.dataset.delClip) ui.clip = el.animations[0] ? el.animations[0].id : null; delete play.triggers[el.id]; }, true)));
    p.querySelectorAll("[data-add-clip]").forEach((b) => b.addEventListener("click", () => addClip(el, b.dataset.addClip)));
    const c = selClip();
    const on = (id, fn) => { const x = $(id); if (x) x.addEventListener("click", fn); };
    on("addColor", () => edit(null, () => c.colors.push("#ffffff"), true));
    p.querySelectorAll("[data-del-color]").forEach((b) => b.addEventListener("click", () => edit(null, () => c.colors.splice(+b.dataset.delColor, 1), true)));
    on("addPoint", () => edit(null, () => { const l = c.points[c.points.length - 1] || [0, 0, 0]; c.points.push([l[0], r3(l[1] + 0.25), l[2]]); }, true));
    on("closePath", () => edit(null, () => { if (c.points.length) c.points.push(c.points[0].slice()); }, true));
    p.querySelectorAll("[data-del-point]").forEach((b) => b.addEventListener("click", () => edit(null, () => c.points.splice(+b.dataset.delPoint, 1), true)));
    on("addKey", () => edit(null, () => {
      const local = play.t - c.start - ((play.triggers[el.id] || {})[el.animations.indexOf(c)] || 0);
      const e = Math.round((A.EASINGS[c.easing] || A.EASINGS.linear)(A.progress(c, local)) * 100) / 100;
      c.keys.push({ t: Math.max(0, Math.min(1, e)), position: [0, 0, 0] });
      c.keys.sort((a, b) => a.t - b.t);
    }, true));
    p.querySelectorAll("[data-del-key]").forEach((b) => b.addEventListener("click", () => edit(null, () => c.keys.splice(+b.dataset.delKey, 1), true)));
    p.querySelectorAll("[data-key-prop]").forEach((b) => b.addEventListener("change", () => edit(null, () => {
      const [i, prop] = b.dataset.keyProp.split(":"), k = c.keys[+i];
      if (b.checked) k[prop] = prop === "opacity" ? 255 : prop === "scale" ? [1, 1, 1] : [0, 0, 0]; else delete k[prop];
    }, true)));
    on("addAction", () => edit(null, () => el.click.actions.push({ type: "message", value: "" }), true));
    p.querySelectorAll("[data-del-action]").forEach((b) => b.addEventListener("click", () => edit(null, () => el.click.actions.splice(+b.dataset.delAction, 1), true)));
    on("testClick", () => clickElement(el, el.click.button === "left" ? "left" : "right"));
  }

  function addClip(el, type) {
    remember();
    const c = M.newClip(type);
    el.animations.push(c);
    ui.clip = c.id;
    structureChanged();
  }

  function wrapMM(open, close) {
    const ta = $("mmText"); if (!ta) return;
    const a = ta.selectionStart, b = ta.selectionEnd, v = ta.value;
    ta.value = v.slice(0, a) + open + v.slice(a, b) + close + v.slice(b);
    ta.focus(); ta.selectionStart = a + open.length; ta.selectionEnd = b + open.length;
    ta.dispatchEvent(new Event("input", { bubbles: true }));
  }
  /* Glyph Library: pixel glyphs insert <glyph:name>, Unicode symbols insert the character itself. */
  function openGlyphs(o) {
    const GL = window.GlyphPicker;
    if (!GL) return;
    const ta = $("mmText"), sel = ta ? [ta.selectionStart, ta.selectionEnd] : null;
    const insert = (text) => { const t = $("mmText"); if (!t) return; if (sel) { t.selectionStart = sel[0]; t.selectionEnd = sel[1]; } wrapMM(text, ""); };
    const refresh = async () => { await TX.refreshGlyphs(); rebuildAll(); renderProps(); };
    GL.open(Object.assign({
      mode: "insert", title: "Insert a glyph or symbol",
      onPick: (it, info) => {
        if (it.kind === "unicode") { insert(it.char); return; }
        insert(info.token);
        if (!info.inPack) setTimeout(() => offerAddGlyph(it, info, refresh), 0);
      },
      onPackChanged: refresh,
    }, o || {}));
  }
  function offerAddGlyph(it, info, refresh) {
    const back = modal("Add it to the pack?", `<p>“${esc(it.name)}” isn't in your Rank Studio project yet, so players won't see <code>${esc(info.token)}</code> and the preview shows a dashed box.</p>
      <div class="glyph-offer"><button class="btn" data-close>Not now</button><button class="btn primary" id="addGlyphNow">Add to Rank Studio project</button></div>`);
    back.querySelector("#addGlyphNow").addEventListener("click", async () => {
      try {
        const r = await window.GlyphPicker.addToStoredProject([it]);
        await refresh();
        back.remove();
        S.toast(r.added.length ? `Added ${r.added[0].name} to Rank Studio — export the pack there.` : "It's already in the pack.");
      } catch (e) { S.toast("Couldn't add it: " + e.message, "bad"); }
    });
  }
  function pickList(title, values, cb) {
    const back = modal(title, `<div class="clip-add">${values.map((v) => `<button class="btn" data-v="${esc(v)}">${esc(v)}</button>`).join("")}</div>`);
    back.querySelectorAll("[data-v]").forEach((b) => b.addEventListener("click", () => { back.remove(); cb(b.dataset.v); }));
  }
  function drawMMPreview(el) {
    const host = $("mmPreview"); if (!host) return;
    const r = textCanvas(el, el.text.text, el.text.opacity);
    const sc = Math.max(1, Math.min(3, Math.floor(280 / Math.max(1, r.w))));
    r.canvas.style.width = r.w * sc + "px"; r.canvas.style.height = r.h * sc + "px";
    host.innerHTML = ""; host.appendChild(r.canvas);
  }
  function drawEase() {
    const cv = $("easeCanvas"), c = selClip(); if (!cv || !c) return;
    const g = cv.getContext("2d"), f = A.EASINGS[c.easing] || A.EASINGS.linear;
    g.clearRect(0, 0, 128, 80); g.strokeStyle = "#363d4a"; g.beginPath(); g.moveTo(8, 70); g.lineTo(120, 70); g.moveTo(8, 10); g.lineTo(120, 10); g.stroke();
    g.strokeStyle = "#ff5a75"; g.lineWidth = 2; g.beginPath();
    for (let i = 0; i <= 56; i++) { const t = i / 56, y = 70 - f(t) * 60; i ? g.lineTo(8 + t * 112, y) : g.moveTo(8, y); }
    g.stroke();
  }

  /* ---------- Binding inputs to the document ---------- */
  function target(scope) {
    const el = sel();
    if (scope === "el") return el;
    if (scope === "clip") return selClip();
    if (scope === "doc") return doc;
    if (scope === "viewer") return ui.viewer;
    if (scope === "orient") { doc.orientation = Object.assign({ mode: "elements", yaw: 0, pitch: 0 }, doc.orientation); return doc.orientation; }
    if (scope.startsWith("action:")) return el && el.click.actions[+scope.slice(7)];
    return null;
  }
  function setPath(obj, path, value) {
    const parts = path.split(".");
    let o = obj;
    for (let i = 0; i < parts.length - 1; i++) { if (o[parts[i]] == null) o[parts[i]] = /^\d+$/.test(parts[i + 1]) ? [] : {}; o = o[parts[i]]; }
    o[parts[parts.length - 1]] = value;
  }
  function readInput(x) {
    const t = x.dataset.t;
    if (t === "bool") return x.checked;
    if (t === "num") { const v = parseFloat(x.value); return isFinite(v) ? v : null; }
    if (t === "int") { const v = parseInt(x.value, 10); return isFinite(v) ? v : null; }
    if (t === "list") return x.value.split(",").map((s) => s.trim()).filter(Boolean);
    return x.value;
  }
  function onInput(e) {
    const x = e.target.closest("[data-s]"); if (!x) return;
    const obj = target(x.dataset.s); if (!obj) return;
    let v = readInput(x);
    if (v === null) return;
    const path = x.dataset.p, scope = x.dataset.s;
    let rerender = e.type === "change" && (x.tagName === "SELECT" || x.type === "checkbox");
    // special cases
    if (scope === "el" && path === "glowOn") { edit(null, () => { obj.glow = v ? "#ff5a75" : ""; }, true); return; }
    if (scope === "el" && path === "text.background" && v === "custom") v = "#40000000";
    if (scope === "doc" && path === "hasLocation") { edit(null, () => { doc.location = v ? { world: "world", x: 0.5, y: 64, z: 0.5 } : null; }, true); return; }
    if (scope === "doc" && path === "name") { v = String(v).toLowerCase(); }
    if (scope === "clip" && path === "duration") v = Math.max(1, v);
    if (scope === "clip" && path === "speed") v = Math.max(0.01, v);
    if (scope === "doc" && path === "settings.updateTicks") v = Math.max(1, Math.min(20, v));
    if (scope === "orient" && path === "pitch") v = Math.max(-90, Math.min(90, v));
    if (scope === "orient") { edit("orient:" + path, () => setPath(obj, path, v), x.tagName === "SELECT" || (path === "pitch" && e.type === "change")); attachGizmo(); drawCompass(); return; }
    if (scope === "viewer") { setPath(obj, path, v); renderElements(); attachGizmo(); autosave(); return; }
    edit(scope + ":" + path, () => setPath(obj, path, v), rerender || (scope === "action:" + path) || (scope.startsWith("action:") && path === "type") || (scope === "clip" && ["trigger", "type"].includes(path)) || (scope === "el" && path === "billboard"));
    if (scope === "doc" && path === "name") syncName();
  }
  $("props").addEventListener("input", onInput);
  $("props").addEventListener("change", (e) => { const x = e.target; if (x.tagName === "SELECT" || x.type === "checkbox") onInput(e); else { hist.lastKey = null; renderTabs(); } });

  /** Applies a change: remembered for undo, redraws what depends on it. */
  function edit(key, fn, rerender) {
    remember(key);
    fn();
    const el = sel();
    if (el) { const o = objs.get(el.id); if (o && (key == null || !/^el:(position|rotation|scale)\./.test(key))) buildObject(el); }
    if (key && /^el:(position|rotation|scale)\./.test(key)) attachGizmo();
    if (rerender) renderProps(); else { renderTabs(); if (el && ui.tab === "element" && el.type === "text") drawMMPreview(el); if (ui.tab === "anim") drawEase(); }
    renderElements(); rebuildHelpers(); drawTimeline(); autosave();
    if (rerender) attachGizmo();
  }
  function syncTransformInputs() {
    const el = sel(); if (!el || ui.tab !== "element") return;
    ["position", "rotation", "scale"].forEach((p) => el[p].forEach((v, i) => { const x = $("props").querySelector(`[data-p="${p}.${i}"]`); if (x && document.activeElement !== x) x.value = v; }));
    rebuildHelpers();
  }

  function structureChanged() { rebuildAll(); renderElements(); renderProps(); rebuildHelpers(); drawTimeline(); autosave(); }
  function everything() { syncName(); structureChanged(); updateUndo(); }

  /* ================= Name ================= */
  function syncName() {
    const n = $("docName");
    if (document.activeElement !== n) n.value = doc.name;
    n.setAttribute("aria-invalid", !M.NAME.test(doc.name));
  }
  $("docName").addEventListener("input", (e) => {
    const v = e.target.value.toLowerCase().replace(/[^a-z0-9_-]/g, "_");
    if (v !== e.target.value) { const p = e.target.selectionStart; e.target.value = v; e.target.selectionStart = e.target.selectionEnd = p; }
    remember("name"); doc.name = v; syncName(); if (ui.tab === "holo") renderProps(); autosave();
  });

  /* ================= Timeline ================= */
  let tlQueued = false, timelineHeadOnly = false;
  function drawTimelineSoon() { if (!tlQueued) { tlQueued = true; requestAnimationFrame(() => { tlQueued = false; drawTimeline(); }); } }
  const pxPer = () => ui.zoom;
  function clipLen(c) { return Math.max(1, c.duration) / Math.max(0.01, c.speed || 1); }
  function timelineLength() {
    let end = 200;
    for (const e of doc.elements) for (const c of e.animations) end = Math.max(end, (c.start || 0) + (clipLen(c) + (c.gap || 0)) * 2);
    end = Math.max(end, play.t + 60);
    const vis = $("tlScroll").clientWidth / pxPer();
    return Math.ceil(Math.max(end, vis) / 20) * 20 + 20;
  }
  function drawTimeline() {
    const L = timelineLength(), px = pxPer(), W = L * px;
    $("tlInner").style.width = W + "px";
    // ruler
    let r = "";
    const every = px >= 3 ? 20 : px >= 1.5 ? 40 : 100;
    for (let t = 0; t <= L; t += every) r += `<span class="tick" style="left:${t * px}px">${t / 20}s</span>`;
    if (px >= 4) for (let t = 5; t <= L; t += 5) if (t % every) r += `<span class="tick minor" style="left:${t * px}px"></span>`;
    $("tlRuler").innerHTML = r;
    // rows
    let labels = "", rows = "";
    for (const e of doc.elements) {
      const s = e.id === ui.sel ? " sel" : "";
      labels += `<div class="tl-label el-row${s}" data-el="${esc(e.id)}"><span class="el-icon" style="width:16px">${ICONS[e.type]}</span>${esc(e.name)}</div>`;
      rows += `<div class="tl-row el-row${s}" data-el="${esc(e.id)}"></div>`;
      e.animations.forEach((c, i) => {
        const trig = (play.triggers[e.id] || {})[i];
        const waiting = (c.trigger === "approach" || c.trigger === "click") && trig == null;
        labels += `<div class="tl-label${s}" data-el="${esc(e.id)}" data-clip="${c.id}"><span class="clip-name">${esc(clipLabel(c).split(" · ")[0])}</span>${c.trigger !== "always" ? `<span class="trig">${c.trigger === "click" ? "click" : "near"}</span>` : ""}</div>`;
        const start = (c.start || 0) + (trig || 0), d = clipLen(c), color = CLIP_COLORS[c.type] || "#888";
        let bars = `<div class="clip-bar${c.id === ui.clip ? " sel" : ""}${c.enabled === false ? " off" : ""}" data-bar="${c.id}" data-el="${esc(e.id)}" style="left:${start * px}px;width:${Math.max(6, d * px)}px;background:${color}${waiting ? ";opacity:.55;background-image:repeating-linear-gradient(45deg,transparent 0 6px,rgba(0,0,0,.18) 6px 12px)" : ""}" title="${esc(clipLabel(c))}: starts at ${c.start}t, ${Math.round(d)}t long${waiting ? " (waiting for its trigger)" : ""}">${esc(clipLabel(c).split(" · ")[0])}<span class="grip" data-grip="${c.id}"></span></div>`;
        if (c.loop !== "once") {
          const cycle = d + (c.gap || 0);
          if (c.gap) bars += `<div class="clip-gap" style="left:${(start + d) * px}px;width:${c.gap * px}px;background:${color}"></div>`;
          for (let k = 1, x = start + cycle; x < L && k < 300; k++, x += cycle) {
            bars += `<div class="clip-ghost" style="left:${x * px}px;width:${Math.max(2, d * px - 1)}px;background:${color}${c.loop === "pingpong" && k % 2 ? ";background-image:linear-gradient(270deg,rgba(255,255,255,.35),transparent)" : ""}"></div>`;
            if (c.gap) bars += `<div class="clip-gap" style="left:${(x + d) * px}px;width:${c.gap * px}px;background:${color}"></div>`;
          }
        }
        if (trig != null) bars += `<div class="trig-mark" style="left:${trig * px}px" title="Triggered at ${Math.round(trig)}t"></div>`;
        rows += `<div class="tl-row${s}" data-el="${esc(e.id)}">${bars}</div>`;
      });
    }
    if (!doc.elements.length) labels = '<div class="tl-label hint">Add an element to animate it.</div>';
    $("tlLabels").innerHTML = labels;
    $("tlTracks").innerHTML = rows;
    drawHead();
  }
  function drawHead() {
    const t = play.t;
    $("tlHead").style.left = t * pxPer() + "px";
    $("timeLabel").textContent = `${Math.floor(t)}t · ${(t / 20).toFixed(2)}s`;
    if (play.playing) {
      const sc = $("tlScroll"), x = t * pxPer();
      if (x > sc.scrollLeft + sc.clientWidth - 40) sc.scrollLeft = x - 60;
      if (x * 1 > parseFloat($("tlInner").style.width || "0") - 20) drawTimelineSoon();
    }
  }
  $("tlScroll").addEventListener("scroll", () => { $("tlLabels").scrollTop = $("tlScroll").scrollTop; });
  // scrub on the ruler
  $("tlRuler").addEventListener("pointerdown", (e) => {
    const sc = $("tlScroll"), r = sc.getBoundingClientRect();
    const set = (ev) => { play.t = Math.max(0, (ev.clientX - r.left + sc.scrollLeft) / pxPer()); drawHead(); };
    set(e); $("tlRuler").setPointerCapture(e.pointerId);
    const mv = (ev) => set(ev), up = () => { $("tlRuler").removeEventListener("pointermove", mv); $("tlRuler").removeEventListener("pointerup", up); };
    $("tlRuler").addEventListener("pointermove", mv); $("tlRuler").addEventListener("pointerup", up);
  });
  // drag clips
  $("tlTracks").addEventListener("pointerdown", (e) => {
    const bar = e.target.closest("[data-bar]");
    if (!bar) { const row = e.target.closest("[data-el]"); if (row && row.dataset.el !== ui.sel) select(row.dataset.el); return; }
    const el = doc.elements.find((x) => x.id === bar.dataset.el), c = el && el.animations.find((x) => x.id === bar.dataset.bar);
    if (!c) return;
    const grip = !!e.target.closest("[data-grip]");
    if (ui.sel !== el.id || ui.clip !== c.id) { ui.sel = el.id; ui.clip = c.id; ui.tab = "anim"; renderElements(); renderProps(); attachGizmo(); rebuildHelpers(); }
    const x0 = e.clientX, start0 = c.start || 0, dur0 = c.duration;
    let moved = false;
    e.preventDefault();
    const mv = (ev) => {
      const dt = (ev.clientX - x0) / pxPer();
      if (!moved && Math.abs(ev.clientX - x0) < 3) return;
      if (!moved) { remember(); moved = true; }
      if (grip) c.duration = Math.max(1, Math.round(dur0 + dt * (c.speed || 1)));
      else c.start = Math.max(0, Math.round(start0 + dt));
      drawTimeline(); syncClipInputs();
    };
    // On the window: the bar is redrawn while dragging.
    const up = () => { window.removeEventListener("pointermove", mv); window.removeEventListener("pointerup", up); if (moved) { renderProps(); autosave(); } else drawTimeline(); };
    window.addEventListener("pointermove", mv); window.addEventListener("pointerup", up);
  });
  function syncClipInputs() {
    const c = selClip(); if (!c || ui.tab !== "anim") return;
    ["start", "duration"].forEach((p) => { const x = $("props").querySelector(`[data-s="clip"][data-p="${p}"]`); if (x) x.value = c[p]; });
  }
  $("tlLabels").addEventListener("click", (e) => {
    const l = e.target.closest("[data-el]"); if (!l) return;
    if (l.dataset.clip) { ui.sel = l.dataset.el; ui.clip = l.dataset.clip; ui.tab = "anim"; renderElements(); renderProps(); attachGizmo(); rebuildHelpers(); drawTimeline(); }
    else select(l.dataset.el);
  });
  $("tlZoom").value = ui.zoom;
  $("tlZoom").addEventListener("input", (e) => { ui.zoom = +e.target.value; drawTimeline(); autosave(); });
  $("tlToggle").addEventListener("click", () => {
    const tl = $("timeline"), c = tl.classList.toggle("collapsed");
    $("tlToggle").textContent = c ? "Show" : "Hide"; $("tlToggle").setAttribute("aria-expanded", !c);
  });

  /* ---------- Playback controls ---------- */
  function setPlaying(p) { play.playing = p; $("playBtn").textContent = p ? "❚❚" : "▶"; $("playBtn").setAttribute("aria-label", p ? "Pause" : "Play"); }
  $("playBtn").addEventListener("click", () => setPlaying(!play.playing));
  $("restartBtn").addEventListener("click", () => { play.t = 0; resetTriggers(); $("tlScroll").scrollLeft = 0; drawTimeline(); });
  $("speedSel").addEventListener("change", (e) => { play.speed = +e.target.value; });
  $("approachBtn").addEventListener("click", () => { doc.elements.forEach((e) => trigger(e, "approach")); });
  $("clickBtn").addEventListener("click", () => { const el = sel(); if (el) clickElement(el, el.click.button === "left" ? "left" : "right"); else S.toast("Select an element first."); });
  $("resetTrig").addEventListener("click", () => { resetTriggers(); drawTimeline(); });

  /* ---------- Toolbar ---------- */
  $("gizmoMode").addEventListener("click", (e) => { const b = e.target.closest("[data-mode]"); if (b) setMode(b.dataset.mode); });
  function setMode(m) { ui.mode = m; document.querySelectorAll("#gizmoMode [data-mode]").forEach((b) => b.classList.toggle("on", b.dataset.mode === m)); attachGizmo(); autosave(); }
  const toggle = (id, key, after) => { const b = $(id); b.setAttribute("aria-pressed", !!ui[key]); b.addEventListener("click", () => { ui[key] = !ui[key]; b.setAttribute("aria-pressed", ui[key]); if (after) after(); autosave(); }); };
  toggle("snapBtn", "snap", attachGizmo);
  toggle("hitboxBtn", "hitboxes", rebuildHelpers);
  toggle("interactBtn", "interact", () => { vp.classList.toggle("interact", ui.interact); if (gizmo) gizmo.enabled = !ui.interact; if (gizmo) gizmo.visible = !ui.interact; hint(); rebuildHelpers(); });
  toggle("camPlayer", "playerView", () => {
    if (!orbit) return;
    if (ui.playerView) { orbit.enabled = false; camera.position.set(ui.viewer.x, 1.62, ui.viewer.z); camera.lookAt(0, 1.2, 0); }
    else { orbit.enabled = true; camera.position.set(3.2, 2.4, 4.6); orbit.target.set(0, 1, 0); orbit.update(); }
    hint();
  });
  $("camReset").addEventListener("click", () => { if (ui.playerView) $("camPlayer").click(); frameCamera(); });
  function hint() {
    $("vpHint").textContent = ui.interact ? "Interact: left/right click elements like a player" : ui.playerView ? "Player view: what the preview player sees" : "Drag to orbit · right-drag to pan · scroll to zoom";
  }
  setMode(ui.mode);

  /* ================= Modals & files ================= */
  function modal(title, body, wide) {
    const back = document.createElement("div");
    back.className = "modal-back";
    back.innerHTML = `<div class="modal" role="dialog" aria-modal="true" aria-label="${esc(title)}" style="${wide ? "" : "width:min(640px,100%)"}"><div class="panel-head"><h3>${esc(title)}</h3><button class="btn sm ghost" data-close aria-label="Close">✕</button></div><div class="panel-body">${body}</div></div>`;
    back.addEventListener("click", (e) => { if (e.target === back || e.target.closest("[data-close]")) back.remove(); });
    back.addEventListener("keydown", (e) => { if (e.key === "Escape") back.remove(); });
    document.body.appendChild(back);
    const f = back.querySelector("button:not([data-close]), input"); if (f) f.focus();
    return back;
  }

  $("newBtn").addEventListener("click", () => {
    const back = modal("New hologram", `<p class="hint" style="margin-bottom:12px">Starts a new hologram. The current one is replaced (undo brings it back, or export it first).</p><div class="tpl-grid">${M.TEMPLATES.map((t) => `<button class="tpl" data-tpl="${t.id}"><b>${esc(t.name)}</b><span>${esc(t.description)}</span></button>`).join("")}</div>`, true);
    back.querySelectorAll("[data-tpl]").forEach((b) => b.addEventListener("click", () => {
      remember();
      doc = M.TEMPLATES.find((t) => t.id === b.dataset.tpl).make();
      ui.sel = doc.elements[0] ? doc.elements[0].id : null; ui.clip = null;
      play.t = 0; resetTriggers();
      back.remove(); everything(); frameCamera();
    }));
  });

  async function openFile(file) {
    try {
      const raw = JSON.parse(await file.text());
      const d = M.normalize(raw);
      remember();
      doc = d; ui.sel = doc.elements[0] ? doc.elements[0].id : null; ui.clip = null; play.t = 0; resetTriggers();
      everything(); frameCamera();
      S.toast(`Opened ${file.name} (${doc.elements.length} elements).`);
    } catch (e) {
      S.toast("Couldn't open " + file.name + ": " + (e instanceof SyntaxError ? "it isn't valid JSON." : e.message), "bad");
    }
  }
  $("openBtn").addEventListener("click", async () => { const [f] = await S.pickFiles(".json,application/json"); if (f) openFile(f); });
  document.addEventListener("dragover", (e) => { if (e.dataTransfer && [...e.dataTransfer.types].includes("Files")) e.preventDefault(); });
  document.addEventListener("drop", (e) => {
    const f = e.dataTransfer && e.dataTransfer.files[0]; if (!f) return;
    e.preventDefault();
    if (/\.json$/i.test(f.name)) openFile(f); else if (/\.(zip|jar)$/i.test(f.name)) loadTextures(f);
  });

  async function loadTextures(f) {
    S.toast("Reading " + f.name + "… (a Minecraft jar takes a few seconds)");
    try {
      const n = await TX.loadFile(f);
      S.toast(`Loaded ${n.items} item, ${n.blocks} block and ${n.glyphs} glyph textures.`);
      rebuildAll(); renderProps();
      const open = document.querySelector(".modal-back[data-tex]"); if (open) { open.remove(); texturesModal(); }
    } catch (e) { S.toast(e.message, "bad"); }
  }
  function texturesModal() {
    const c = TX.counts();
    const back = modal("Textures", `
      <div class="block" style="padding:0 0 12px;border:0">
        <p>The preview draws items and blocks with simple generated textures. For the real ones, load the Minecraft client jar or a resource pack. Only item, block and PHUWMC glyph textures are kept, in this browser.</p>
        <div class="msg">The jar is in your Minecraft folder: <code>.minecraft/versions/26.3/26.3.jar</code><br>Windows: <code>%APPDATA%\\.minecraft</code> · macOS: <code>~/Library/Application Support/minecraft</code> · Linux: <code>~/.minecraft</code></div>
        <div class="msg ${c.items + c.blocks ? "good" : ""}">${c.items + c.blocks ? `Loaded from ${esc(TX.source())}: ${c.items} items, ${c.blocks} blocks.` : "No textures loaded."} ${c.glyphs} glyphs available${c.glyphs ? " (" + Object.values(TX.glyphs()).filter((g) => g.from === "Rank Studio").length + " from Rank Studio)" : ""}.</div>
        <div class="inline"><button class="btn primary" id="texLoad">Load jar or pack…</button><button class="btn danger" id="texClear" ${c.items + c.blocks ? "" : "disabled"}>Forget textures</button><button class="btn ghost" id="texGlyphs" title="Pick up changes made in Rank Studio">Refresh glyphs</button></div>
        <p class="hint">Packs add to what's loaded, so you can load the jar and then your own pack on top. You can also drop a .jar or .zip anywhere on this page.</p>
      </div>`);
    back.dataset.tex = "1";
    back.querySelector("#texLoad").addEventListener("click", async () => { const [f] = await S.pickFiles(".jar,.zip"); if (f) loadTextures(f); });
    back.querySelector("#texClear").addEventListener("click", async () => { await TX.clear(); rebuildAll(); back.remove(); texturesModal(); });
    back.querySelector("#texGlyphs").addEventListener("click", async () => { await TX.refreshGlyphs(); rebuildAll(); renderProps(); back.remove(); texturesModal(); S.toast(TX.counts().glyphs + " glyphs available."); });
  }
  $("texBtn").addEventListener("click", texturesModal);

  function exportJSON() { return M.stringify(M.exportDoc(doc)); }
  /** The file name Studio Link accepts: holograms/<a-z 0-9 _ -, up to 32>.json */
  function fileName(name) { return (String(name || "hologram").toLowerCase().replace(/[^a-z0-9_-]+/g, "_").replace(/^_+|_+$/g, "").slice(0, 32)) || "hologram"; }
  $("exportBtn").addEventListener("click", () => {
    const probs = M.check(doc), bad = probs.filter((p) => p.level === "bad");
    const name = doc.name;
    const back = modal("Export for the PHUWMC plugin", `
      ${probs.map((p) => `<div class="msg ${p.level}" style="margin-bottom:6px">${esc(p.text)}</div>`).join("")}
      <div class="inline" style="margin:6px 0 14px"><button class="btn primary" id="dlJson" ${bad.length ? "disabled" : ""}>Download ${esc(name)}.json</button><button class="btn" id="copyJson">Copy JSON</button><span id="sendSlot"></span></div>
      <p class="hint" style="margin:-6px 0 14px">Or send it straight to your server with Studio Link: it arrives as <code>holograms/${esc(fileName(name))}.json</code> once an admin runs <code>/studio apply</code>. Then load it as below.</p>
      <ol class="steps" style="margin:0;padding-left:20px;display:grid;gap:8px">
        <li>Put the file in <code>plugins/PHUWMC/holograms/</code> on your server.</li>
        <li>In game, stand where it should be and run:<div class="cmds" style="margin-top:6px"><div class="cmd"><code>/hologram load ${esc(name)} here</code><button class="btn sm" data-copy="/hologram load ${esc(name)} here">Copy</button></div></div>
          ${doc.location ? `<span class="hint">It has a fixed location (${esc(doc.location.world)} ${doc.location.x}, ${doc.location.y}, ${doc.location.z}), so <code>/hologram load ${esc(name)}</code> works too, even from the console.</span>` : '<span class="hint">"here" saves your position into the file, so it comes back after restarts.</span>'}</li>
        <li>After changing it here, export again, replace the file and run <code>/hologram load ${esc(name)}</code> to see the changes. Your in-game location is kept if you set it here as fixed, or re-run with <code>here</code>.</li>
        <li><code>/hologram files</code> lists every file; <code>/hologram unload ${esc(name)}</code> hides it.</li>
      </ol>
      <p class="hint" style="margin-top:12px">To edit a hologram made with <code>/hologram create</code>, run <code>/hologram export &lt;name&gt;</code> and open the file from <code>plugins/PHUWMC/holograms/export/</code> here.</p>`);
    back.querySelector("#dlJson").addEventListener("click", async () => { if (await S.download(name + ".json", new Blob([exportJSON()], { type: "application/json" }))) S.toast("Exported " + name + ".json"); });
    back.querySelector("#copyJson").addEventListener("click", () => copy(exportJSON(), "JSON copied."));
    const send = S.link.button(() => ({ file: "holograms/" + fileName(name) + ".json", data: new Blob([exportJSON()], { type: "application/json" }) }));
    if (bad.length) send.disabled = true;
    back.querySelector("#sendSlot").replaceWith(send);
    back.querySelectorAll("[data-copy]").forEach((b) => b.addEventListener("click", () => copy(b.dataset.copy, "Command copied.")));
  });
  async function copy(text, msg) { try { await navigator.clipboard.writeText(text); S.toast(msg); } catch (e) { S.toast("Couldn't copy here. Select the text and copy it instead.", "bad"); } }

  /* ================= Keyboard ================= */
  document.addEventListener("keydown", (e) => {
    const typing = /INPUT|TEXTAREA|SELECT/.test(document.activeElement.tagName) || document.querySelector(".modal-back");
    const mod = e.ctrlKey || e.metaKey;
    if (mod && e.key.toLowerCase() === "z" && !typing) { e.preventDefault(); e.shiftKey ? redo() : undo(); return; }
    if (mod && e.key.toLowerCase() === "y" && !typing) { e.preventDefault(); redo(); return; }
    if (typing) return;
    if (mod && e.key.toLowerCase() === "d") { e.preventDefault(); duplicate(); return; }
    if (mod) return;
    if (e.key === " ") { e.preventDefault(); setPlaying(!play.playing); }
    else if (e.key === "Home") $("restartBtn").click();
    else if (e.key === "Delete" || e.key === "Backspace") { if (sel()) { e.preventDefault(); deleteSelected(); } }
    else if (e.key === "w" || e.key === "W") setMode("translate");
    else if (e.key === "e" || e.key === "E") setMode("rotate");
    else if (e.key === "r" || e.key === "R") setMode("scale");
    else if (e.key === "f" || e.key === "F") $("camReset").click();
  });
  $("undoBtn").addEventListener("click", undo);
  $("redoBtn").addEventListener("click", redo);

  /* ================= Lists for item/block/sound ids ================= */
  {
    const dl = (id, values) => { const d = document.createElement("datalist"); d.id = id; d.innerHTML = values.map((v) => `<option value="minecraft:${v}">`).join(""); document.body.appendChild(d); };
    dl("itemIds", ["diamond", "emerald", "amethyst_shard", "nether_star", "diamond_sword", "netherite_sword", "golden_apple", "enchanted_golden_apple", "totem_of_undying", "ender_pearl", "ender_eye", "blaze_rod", "heart_of_the_sea", "trident", "mace", "bow", "crossbow", "shield", "elytra", "compass", "clock", "book", "enchanted_book", "map", "paper", "gold_ingot", "iron_ingot", "netherite_ingot", "experience_bottle", "potion", "cake", "player_head", "dragon_egg", "beacon", "chest", "grass_block"]);
    dl("blockIds", ["amethyst_block", "diamond_block", "emerald_block", "gold_block", "netherite_block", "beacon", "sea_lantern", "glowstone", "obsidian", "crying_obsidian", "polished_blackstone", "stone_bricks", "quartz_block", "oak_planks", "oak_log", "grass_block", "glass", "white_stained_glass", "chest", "barrel", "crafting_table", "bookshelf", "end_portal_frame", "lodestone", "respawn_anchor", "tnt"]);
    dl("soundIds", ["entity.experience_orb.pickup", "entity.player.levelup", "block.note_block.pling", "block.note_block.bell", "block.amethyst_block.chime", "ui.button.click", "entity.villager.yes", "entity.villager.no", "block.beacon.activate", "entity.enderman.teleport"]);
  }

  /* ================= Start ================= */
  syncName(); rebuildAll(); renderElements(); renderProps(); drawTimeline(); updateUndo(); hint(); setPlaying(true);
  requestAnimationFrame((t) => { play.last = t; frame(t); });
  window.addEventListener("resize", () => drawTimelineSoon());

  // For automated checks.
  window.__holo = {
    get doc() { return doc; }, ui, play, M, objs,
    select, addElement, addClip: (type) => addClip(sel(), type), exportJSON, undo, redo,
    setTime(t) { play.t = t; drawHead(); }, pause() { setPlaying(false); }, click: (id, b) => clickElement(doc.elements.find((e) => e.id === id), b || "right"),
    renderer: () => renderer, frameCamera, openGlyphs,
  };
})();
