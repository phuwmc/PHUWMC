// Builds the lobby NPC model for BetterModel from the approved mockup's animations.
//
//   node tools/npc-animations/make-model.js
//
// Reads animations.js (the mockup's keyframes), steve.bbmodel (BetterModel's own player rig, MIT,
// see steve.bbmodel.LICENSE.md) and sword.png, and writes:
//   src/main/resources/npcanimations/phuwmc_npc.bbmodel  - the player model with every animation
//   src/main/resources/npcanimations/phuwmc_npc.json     - names, lengths and when the particles go off
//
// How the mockup maps onto the model:
// - The mockup's figure faces +Z; BetterModel's (Blockbench 5) faces -Z. Turning a figure half way
//   round Y turns a rotation (x, y, z) into (-x, y, -z) and a position (x, y, z) into (-x, y, -z).
//   Both use three.js' "ZYX" Euler order, and Blockbench 5 keyframes are plain three.js angles.
// - The mockup mirrors z on arms and legs (SIDE_Z), so that is applied first, as it does.
// - Everything the mockup computes at play time (feet kept on the ground, the body spinning round its
//   middle, the hand spin, parts flying apart) is worked out here at 20 frames a second and stored as
//   plain keyframes, using the steve rig's own sizes (15/16 of the mockup's).
// - "Spin, burst and rebuild" can't break the skin into 30 little blocks in game, so the body vanishes in
//   a puff of block chips and comes back part by part from the feet up, at the mockup's times.
'use strict';
const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const { A, BONES } = require('./animations.js');

const HERE = __dirname;
const OUT = path.join(HERE, '..', '..', 'src', 'main', 'resources', 'npcanimations');
const D = Math.PI / 180;
const S = 0.9375; // steve.bbmodel is 15/16 of the mockup's size
const FPS = 20;

// The mockup's names for the animations, as the model calls them (idle is "guard" in game).
const NAME = { idle: 'guard' };
const modelName = (k) => NAME[k] || k;

const MAP = {
  torso: 'phip_hip', head: 'h_ph_head', rArm: 'pra_right_arm', rFore: 'prfa_right_forearm', lArm: 'pla_left_arm',
  lFore: 'plfa_left_forearm', rLeg: 'prl_right_leg', rShin: 'prfl_right_foreleg', lLeg: 'pll_left_leg', lShin: 'plfl_left_foreleg',
  sword: 'sword',
};
const SIDE_Z = { rArm: -1, rFore: -1, rLeg: -1, rShin: -1, lArm: -1, lFore: -1, lLeg: -1, lShin: -1 };
// From the mockup: how far (pixels) and how much (degrees) each part flies off at full burst.
const BURST = {
  head: { d: [0, 8, 3], r: [-200, 140, 30] }, torso: { d: [0, 3, -5], r: [30, 0, 0] },
  rArm: { d: [-9, 4, 3], r: [0, 0, -150] }, lArm: { d: [9, 5, -2], r: [0, 0, 170] },
  rFore: { d: [-4, -5, 6], r: [160, 0, 0] }, lFore: { d: [5, -4, 5], r: [-140, 0, 0] },
  rLeg: { d: [-6, -6, 3], r: [0, 0, -90] }, lLeg: { d: [6, -6, -3], r: [0, 0, 100] },
  rShin: { d: [-3, -7, -4], r: [-120, 0, 0] }, lShin: { d: [3, -7, 5], r: [130, 0, 0] },
};
// From the mockup: when each animation hits the ground [time, "feet" | "hand", strength].
const HITS = {
  jump: [[0.98, 'feet', 1.2]], flip: [[1.4, 'feet', 1.2]], slash: [[0.94, 'feet', 1.3]], celebrate: [[0.72, 'feet', 1], [1.15, 'feet', 0.7]],
  explode: [[1.98, 'feet', 1.3]], levitate: [[3.66, 'feet', 0.6]], leaves: [[3.82, 'feet', 0.6]], aha: [[0.48, 'feet', 0.5]],
  scout: [[3.05, 'hand', 1], [4.93, 'feet', 1.2]],
};
// Rebuild: vanishes at 0.72 s, then each part pops back from the feet up (mockup: 1.45 s to 2.95 s).
const REBUILD = { gone: 0.72, parts: [[['prl_right_leg', 'pll_left_leg'], 1.45], [['phip_hip'], 1.95], [['pra_right_arm', 'pla_left_arm'], 2.3], [['h_ph_head'], 2.65]] };

// ---- The rig (steve.bbmodel), in model pixels ----
const ORIGIN = {
  player_root: [0, 17, 0], phip_hip: [0, 11.25, 0], pw_waist: [0, 15, 0], pc_chest: [0, 18.75, 0], h_ph_head: [0, 22.5, 0],
  pra_right_arm: [5, 22, 0], prfa_right_forearm: [5, 16.5, 0], pla_left_arm: [-5, 22, 0], plfa_left_forearm: [-5, 16.5, 0],
  prl_right_leg: [1.875, 11.25, 0], prfl_right_foreleg: [1.875, 5.625, 0], pll_left_leg: [-1.875, 11.25, 0], plfl_left_foreleg: [-1.875, 5.625, 0],
  sword: [5.625, 10.875, -0.5 * S],
};
const PARENT = {
  phip_hip: 'player_root', pw_waist: 'phip_hip', pc_chest: 'pw_waist', h_ph_head: 'pc_chest', pra_right_arm: 'pc_chest',
  prfa_right_forearm: 'pra_right_arm', pla_left_arm: 'pc_chest', plfa_left_forearm: 'pla_left_arm', prl_right_leg: 'player_root',
  prfl_right_foreleg: 'prl_right_leg', pll_left_leg: 'player_root', plfl_left_foreleg: 'pll_left_leg', sword: 'prfa_right_forearm',
};
const FOOT = [[0, -5.625, 1.875], [0, -5.625, -1.875], [0, -5.625, 0]];
const HAND = [0, -5.25, 0];
const SPIN_CENTRE = 14 * S;

// ---- 4x4 matrices (row major) ----
const I = () => [[1, 0, 0, 0], [0, 1, 0, 0], [0, 0, 1, 0], [0, 0, 0, 1]];
function mul(a, b) {
  const r = [[0, 0, 0, 0], [0, 0, 0, 0], [0, 0, 0, 0], [0, 0, 0, 0]];
  for (let i = 0; i < 4; i++) for (let j = 0; j < 4; j++) for (let k = 0; k < 4; k++) r[i][j] += a[i][k] * b[k][j];
  return r;
}
const T = (x, y, z) => [[1, 0, 0, x], [0, 1, 0, y], [0, 0, 1, z], [0, 0, 0, 1]];
const RX = (a) => [[1, 0, 0, 0], [0, Math.cos(a), -Math.sin(a), 0], [0, Math.sin(a), Math.cos(a), 0], [0, 0, 0, 1]];
const RY = (a) => [[Math.cos(a), 0, Math.sin(a), 0], [0, 1, 0, 0], [-Math.sin(a), 0, Math.cos(a), 0], [0, 0, 0, 1]];
const RZ = (a) => [[Math.cos(a), -Math.sin(a), 0, 0], [Math.sin(a), Math.cos(a), 0, 0], [0, 0, 1, 0], [0, 0, 0, 1]];
// three.js order "ZYX": matrix = Rz * Ry * Rx; "XYZ": Rx * Ry * Rz. Angles in degrees.
const ZYX = (e) => mul(RZ(e[2] * D), mul(RY(e[1] * D), RX(e[0] * D)));
const XYZ = (e) => mul(RX(e[0] * D), mul(RY(e[1] * D), RZ(e[2] * D)));
const pt = (m, p) => [0, 1, 2].map((i) => m[i][0] * p[0] + m[i][1] * p[1] + m[i][2] * p[2] + m[i][3]);
function toZYX(m) { // as three.js Euler.setFromRotationMatrix(m, "ZYX"), in degrees
  const c = (v) => Math.max(-1, Math.min(1, v));
  const y = Math.asin(-c(m[2][0]));
  let x, z;
  if (Math.abs(m[2][0]) < 0.9999999) { x = Math.atan2(m[2][1], m[2][2]); z = Math.atan2(m[1][0], m[0][0]); }
  else { x = 0; z = Math.atan2(-m[0][1], m[1][1]); }
  return [x / D, y / D, z / D];
}
function nearest(e, prev) { // the same rotation written closest to the previous frame's angles
  const wrap = (v, p) => v + 360 * Math.round((p - v) / 360);
  const cands = [e, [e[0] + 180, 180 - e[1], e[2] + 180]].map((c) => c.map((v, i) => wrap(v, prev[i])));
  const dist = (c) => c.reduce((s, v, i) => s + Math.abs(v - prev[i]), 0);
  return dist(cands[0]) <= dist(cands[1]) ? cands[0] : cands[1];
}

// ---- The mockup's smooth curve through keyframes (monotone cubic, copied as is) ----
function sample(keys, t) {
  if (!keys || !keys.length) return null;
  const n = keys.length;
  if (t <= keys[0][0]) return keys[0][1];
  if (t >= keys[n - 1][0]) return keys[n - 1][1];
  let i = 1; while (t > keys[i][0]) i++;
  const [t0, p0] = keys[i - 1], [t1, p1] = keys[i], h = t1 - t0, u = (t - t0) / h;
  const tan = (k) => {
    if (k <= 0 || k >= n - 1) return p0.map(() => 0);
    const [ta, a] = keys[k - 1], [tk, c] = keys[k], [tb, b] = keys[k + 1];
    return c.map((v, j) => {
      const s0 = (v - a[j]) / (tk - ta), s1 = (b[j] - v) / (tb - tk);
      if (s0 * s1 <= 0) return 0;
      const m = (b[j] - a[j]) / (tb - ta), lim = 3 * Math.min(Math.abs(s0), Math.abs(s1));
      return Math.sign(m) * Math.min(Math.abs(m), lim);
    });
  };
  const m0 = tan(i - 1), m1 = tan(i), u2 = u * u, u3 = u2 * u;
  const h00 = 2 * u3 - 3 * u2 + 1, h10 = u3 - 2 * u2 + u, h01 = -2 * u3 + 3 * u2, h11 = u3 - u2;
  return p0.map((v, j) => h00 * v + h10 * h * m0[j] + h01 * p1[j] + h11 * h * m1[j]);
}

/** The pose at time t: each model bone's rotation and position keyframe values, and where it is in the world. */
function frame(a, t) {
  const rot = {}, pos = {};
  const E = {};
  for (const b of BONES) {
    const r = sample(a.bones[b], t);
    E[b] = [r[0], r[1], r[2] * (SIDE_Z[b] || 1)];
  }
  const conv = (e) => [-e[0], e[1], -e[2]];
  // Model-space transforms with the root standing still (root at its rest place).
  const world = (name, rots, offs) => {
    if (name === 'player_root') return T(...ORIGIN.player_root);
    const p = PARENT[name], o = ORIGIN[name], po = ORIGIN[p], off = offs[name] || [0, 0, 0];
    return mul(world(p, rots, offs), mul(T(o[0] - po[0] + off[0], o[1] - po[1] + off[1], o[2] - po[2] + off[2]), ZYX(rots[name] || [0, 0, 0])));
  };
  for (const b of BONES) rot[MAP[b]] = conv(E[b]);
  // Feet on the ground: bent knees lower the body (worked out before any parts fly off, as in the mockup).
  let low = Infinity;
  for (const s of ['prfl_right_foreleg', 'plfl_left_foreleg']) {
    const w = world(s, rot, {});
    for (const f of FOOT) low = Math.min(low, pt(w, f)[1]);
  }
  // Parts flying apart.
  const burst = (sample(a.burst, t) || [0])[0];
  if (burst) {
    for (const b in BURST) {
      const q = BURST[b];
      E[b] = E[b].map((v, i) => v + q.r[i] * burst);
      rot[MAP[b]] = conv(E[b]);
      pos[MAP[b]] = [-q.d[0] * burst * S, q.d[1] * burst * S, -q.d[2] * burst * S];
    }
  }
  const shrug = sample(a.shrug, t);
  if (shrug && shrug[0]) {
    const p = pos.pra_right_arm || [0, 0, 0];
    pos.pra_right_arm = [p[0], p[1] + shrug[0] * S, p[2]];
  }
  const lift = sample(a.pos, t) || [0, 0, 0], sp = sample(a.spin, t) || [0, 0, 0];
  const rootPos = [-lift[0] * S, lift[1] * S - low, -lift[2] * S];
  const spinM = mul(T(0, SPIN_CENTRE, 0), mul(XYZ([sp[0], sp[1], -sp[2]]), T(0, -SPIN_CENTRE, 0)));
  let M = mul(T(...rootPos), spinM);
  // One-hand spin: the right hand goes to the middle of the ground, then the body turns round it.
  const hs = sample(a.hand, t);
  if (hs && hs[0] > 0.001) {
    const hp = pt(mul(M, world('prfa_right_forearm', rot, pos)), HAND), w = hs[0];
    rootPos[0] -= hp[0] * w; rootPos[2] -= hp[2] * w; rootPos[1] += (0.6 * S - hp[1]) * w;
    M = mul(T(...rootPos), spinM);
  }
  if (hs) M = mul(RY(hs[1] * D), M);
  const o = ORIGIN.player_root, moved = pt(M, o);
  return { rot, pos, M, rootRot: toZYX(M), rootPos: [moved[0] - o[0], moved[1] - o[1], moved[2] - o[2]], at: (name, p) => pt(mul(M, world(name, rot, pos)), p) };
}

// ---- Keyframes ----
const r4 = (v) => Math.round(v * 1e4) / 1e4;
/** Drops keys that a straight line between their neighbours already gives (within tol). */
function simplify(keys, tol) {
  if (keys.length <= 2) return keys;
  const out = [keys[0]];
  for (let i = 1; i < keys.length - 1; i++) {
    const a = out[out.length - 1], b = keys[i + 1], k = keys[i], f = (k[0] - a[0]) / (b[0] - a[0]);
    if (k[1].some((v, j) => Math.abs(v - (a[1][j] + (b[1][j] - a[1][j]) * f)) > tol)) out.push(k);
  }
  out.push(keys[keys.length - 1]);
  return out;
}
const uuid = (s) => {
  const h = crypto.createHash('md5').update('phuwmc-npc:' + s).digest('hex');
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20, 32)}`;
};
const key = (anim, bone, channel, t, v, interp) => ({
  channel, data_points: [{ x: String(r4(v[0])), y: String(r4(v[1])), z: String(r4(v[2])) }],
  uuid: uuid(`${anim}/${bone}/${channel}/${t}`), time: r4(t), color: -1, interpolation: interp || 'linear',
});

function build(k, groupUuid) {
  const a = A[k], len = a.len, name = modelName(k);
  const times = [];
  for (let i = 0; i * (1 / FPS) < len - 1e-9; i++) times.push(i / FPS);
  times.push(len);
  const tracks = {}; // bone -> channel -> [[t, v]]
  const put = (bone, ch, t, v) => { ((tracks[bone] ||= {})[ch] ||= []).push([t, v]); };
  let prevRoot = [0, 0, 0];
  for (const t of times) {
    const f = frame(a, t);
    for (const b of BONES) put(MAP[b], 'rotation', t, f.rot[MAP[b]]);
    for (const b in f.pos) put(b, 'position', t, f.pos[b]);
    prevRoot = nearest(f.rootRot, prevRoot);
    put('player_root', 'rotation', t, prevRoot);
    put('player_root', 'position', t, f.rootPos);
  }
  // Bones that move only some of the time still need a rest key at the ends.
  for (const bone in tracks) for (const ch in tracks[bone]) {
    const list = tracks[bone][ch];
    if (list[0][0] > 0) list.unshift([0, [0, 0, 0]]);
    if (list[list.length - 1][0] < len) list.push([len, [0, 0, 0]]);
  }
  // The sword shows only in the sword animations (every animation sets it, so one never leaks into another).
  const sw = a.prop === 'sword' ? 1 : 0;
  put('sword', 'scale', 0, [sw, sw, sw]); put('sword', 'scale', len, [sw, sw, sw]);
  if (a.frags) {
    const g = REBUILD.gone;
    for (const [bones, back] of REBUILD.parts) for (const b of bones) {
      const s = tracks[b] ||= {};
      s.scale = [[0, [1, 1, 1]], [g - 0.02, [1, 1, 1]], [g, [0, 0, 0]], [back, [0, 0, 0]], [back + 0.18, [1.12, 1.12, 1.12]], [back + 0.3, [1, 1, 1]], [len, [1, 1, 1]]];
    }
  }
  const animators = {};
  for (const bone in tracks) {
    const keyframes = [];
    for (const ch in tracks[bone]) {
      const list = ch === 'scale' ? tracks[bone][ch] : simplify(tracks[bone][ch], 0.02);
      if (ch !== 'scale' && list.every((p) => p[1].every((v) => Math.abs(v) < 1e-6))) continue;
      for (const [t, v] of list) keyframes.push(key(name, bone, ch, t, v));
    }
    if (keyframes.length) animators[groupUuid[bone]] = { name: bone, type: 'bone', rotation_global: false, quaternion_interpolation: false, keyframes };
  }
  return {
    uuid: uuid('anim/' + name), name, loop: a.loop ? 'loop' : 'once', override: false, length: len, snapping: FPS,
    selected: false, saved: true, path: '', anim_time_update: '', blend_weight: '', start_delay: '', loop_delay: '', animators,
  };
}

/** What the plugin needs to know about an animation: its length, and the particles it plays (only for the looker). */
function meta(k) {
  const a = A[k], m = { label: a.name, kind: a.kind === 'idle' ? 'idle' : 'greeting', length: a.len, loop: !!a.loop };
  const b = (p) => [r4(p[0] / 16), r4(p[1] / 16), r4(-p[2] / 16)]; // model pixels -> blocks: right, up, forward
  if (HITS[k]) {
    m.hits = HITS[k].map(([t, where, power]) => {
      const f = frame(a, t);
      const points = where === 'hand' ? [b(f.at('prfa_right_forearm', HAND))]
        : ['prfl_right_foreleg', 'plfl_left_foreleg'].map((s) => b(f.at(s, [0, -5.625, 0])));
      return { time: t, power, points };
    });
  }
  if (a.fx) m.slash = a.fx[0];
  if (a.aura) m.aura = a.aura;
  if (a.leaves) m.leaves = a.leaves;
  if (a.frags) m.rebuild = { gone: REBUILD.gone, back: REBUILD.parts.map((p) => p[1]) };
  if (a.prop) m.prop = a.prop;
  return m;
}

if (require.main === module) main();
module.exports = { frame, A };

function main() {
// ---- The model file ----
const steve = JSON.parse(fs.readFileSync(path.join(HERE, 'steve.bbmodel'), 'utf8'));
const model = JSON.parse(JSON.stringify(steve));
model.name = 'phuwmc_npc';
model.model_identifier = '';
// No name tag bone: the FancyNpcs NPC already shows its name.
const tagGroup = model.groups.find((g) => g.name === 'tag_name');
const dropEls = new Set();
const stripTag = (list) => list.filter((c) => {
  if (typeof c === 'object' && c.uuid === tagGroup.uuid) { (c.children || []).forEach((e) => typeof e === 'string' && dropEls.add(e)); return false; }
  if (typeof c === 'object' && c.children) c.children = stripTag(c.children);
  return true;
});
model.outliner = stripTag(model.outliner);
model.groups = model.groups.filter((g) => g.uuid !== tagGroup.uuid);
model.elements = model.elements.filter((e) => !dropEls.has(e.uuid));

// The sword: a flat 16x16 icon held in the right hand (grip pixel 2.5, 12.5 on the bone), tilted so the blade
// runs along the bone's +y, as in the mockup.
const swordPng = fs.readFileSync(path.join(HERE, 'sword.png'));
model.textures.push(Object.assign({}, steve.textures[0], {
  name: 'sword.png', id: '1', width: 16, height: 16, uv_width: 16, uv_height: 16, uuid: uuid('tex/sword'),
  source: 'data:image/png;base64,' + swordPng.toString('base64'),
}));
const u = 0.95 * S, O = ORIGIN.sword;
const swordGroup = { uuid: uuid('group/sword'), export: true, locked: false, origin: O, rotation: [0, 0, 0], color: 0, name: 'sword', children: [], reset: false, shade: true, mirror_uv: false, selected: false, visibility: true, autouv: 0, isOpen: true };
const iconGroup = Object.assign({}, swordGroup, { uuid: uuid('group/swordicon'), name: 'swordicon', rotation: [0, 0, -42.6] });
const swordCube = {
  name: 'blade', box_uv: false, render_order: 'default', locked: false, allow_mirror_modeling: true,
  // Pixel columns 0..16 run from +x to -x (the icon reads the right way round from in front), rows 0..16 from y +13u down to -3u.
  from: [O[0] - 13 * u, O[1] - 3 * u, O[2] - 0.5 * u], to: [O[0] + 3 * u, O[1] + 13 * u, O[2] + 0.5 * u],
  autouv: 0, color: 1, origin: O, uv_offset: [0, 0],
  faces: {
    north: { uv: [0, 0, 16, 16], texture: 1 }, south: { uv: [16, 0, 0, 16], texture: 1 },
    east: { uv: [0, 0, 0, 0], texture: null }, west: { uv: [0, 0, 0, 0], texture: null }, up: { uv: [0, 0, 0, 0], texture: null }, down: { uv: [0, 0, 0, 0], texture: null },
  },
  type: 'cube', uuid: uuid('el/blade'),
};
model.groups.push(swordGroup, iconGroup);
model.elements.push(swordCube);
const forearm = model.groups.find((g) => g.name === 'prfa_right_forearm');
(function addTo(list) {
  for (const c of list) if (typeof c === 'object') {
    if (c.uuid === forearm.uuid) c.children.push({ uuid: swordGroup.uuid, isOpen: true, children: [{ uuid: iconGroup.uuid, isOpen: true, children: [swordCube.uuid] }] });
    else if (c.children) addTo(c.children);
  }
})(model.outliner);

const groupUuid = {};
for (const g of model.groups) groupUuid[g.name] = g.uuid;
model.animations = Object.keys(A).map((k) => build(k, groupUuid));

const info = { model: 'phuwmc_npc', fps: FPS, animations: {} };
for (const k of Object.keys(A)) info.animations[modelName(k)] = meta(k);

fs.mkdirSync(OUT, { recursive: true });
fs.writeFileSync(path.join(OUT, 'phuwmc_npc.bbmodel'), JSON.stringify(model));
fs.writeFileSync(path.join(OUT, 'phuwmc_npc.json'), JSON.stringify(info, null, 2) + '\n');
const size = fs.statSync(path.join(OUT, 'phuwmc_npc.bbmodel')).size;
console.log(`phuwmc_npc.bbmodel: ${model.animations.length} animations, ${(size / 1024).toFixed(0)} KB`);
for (const [n, m] of Object.entries(info.animations)) console.log(`  ${n.padEnd(10)} ${m.kind.padEnd(8)} ${m.length}s${m.hits ? '  hits ' + m.hits.length : ''}`);
}
