// The podium poses, exactly as in the approved mockup (NPC poses, 15 Dec 2026), minus "Sitting" (a pedestal
// has nothing to sit on). Each is a still pose: one keyframe held in a loop.
// Rotations in degrees [x, y, z] on a figure facing the viewer; see make-model.js for how they map to Blockbench.
/* Rig, as in Blockbench: hips -> torso -> head and arms (upper arm -> forearm at the elbow); hips -> legs
   (thigh -> shin at the knee). torso/head x+ leans or looks down, y+ turns to the figure's left; arms/legs
   x- swings forward, z+ moves the right limb out (the left one mirrors); forearm x- bends the elbow;
   shin x+ bends the knee. sword = the sword in the right hand ([90, 0, 0] points it forward). */
const BONES = ["torso", "head", "rArm", "rFore", "lArm", "lFore", "rLeg", "rShin", "lLeg", "lShin", "sword"];
const IDLE0 = { torso: [0, 0, 0], head: [0, 0, 0], rArm: [0, 0, 5], rFore: [-8, 0, 0], lArm: [0, 0, -5], lFore: [-8, 0, 0],
  rLeg: [0, 0, 2], rShin: [0, 0, 0], lLeg: [0, 0, -2], lShin: [0, 0, 0], sword: [90, 0, 0] };
const P = [
  { id: "standing", name: "Standing", desc: "Relaxed and upright, arms loose. The default for any NPC.", p: {} },
  { id: "arms-crossed", name: "Arms crossed", desc: "Arms folded across the chest. Good for a guard or a shopkeeper.",
    p: { head: [-4, 0, 0], rArm: [-30, 62, 6], rFore: [-100, 0, 0], lArm: [-36, -62, -6], lFore: [-92, 0, 0], rLeg: [0, 0, 5], lLeg: [0, 0, -5] } },
  { id: "hands-on-hips", name: "Hands on hips", desc: "Elbows out, fists on hips, chin up. Confident, for a game host.",
    p: { head: [-6, 0, 0], rArm: [0, 90, 42], rFore: [-112, 0, 0], lArm: [0, -90, -42], lFore: [-112, 0, 0], rLeg: [0, 0, 6], lLeg: [0, 0, -6] } },
  { id: "waving", name: "Waving", desc: "Right hand raised beside the head, a friendly hello for the spawn NPC.",
    p: { head: [-4, -6, -6], torso: [0, 0, 0], rArm: [0, -90, 100], rFore: [-80, 0, 0], lArm: [0, 0, -6] } },
  { id: "thinking", name: "Thinking", desc: "Hand on chin, head tilted. Taken from the old thinking idle.",
    p: { torso: [4, 0, 0], head: [10, 12, 14], rArm: [-64, 39, 17], rFore: [-96, 0, 0], lArm: [-85, -54, -74], lFore: [-71, 0, 0], rLeg: [-4, 0, 5], rShin: [8, 0, 0], lLeg: [-6, 0, -6], lShin: [10, 0, 0] } },
  { id: "pointing", name: "Pointing", desc: "Points straight ahead at the player. For a 'click me' or 'this way' NPC.",
    p: { head: [-2, 0, 0], torso: [0, -8, 0], rArm: [-88, 6, 4], rFore: [-4, 0, 0], lArm: [0, 0, -8], rLeg: [-6, 0, 4], lLeg: [4, 0, -4] } },
  { id: "salute", name: "Salute", desc: "Right hand at the brow, standing to attention.",
    p: { head: [-4, 0, 0], rArm: [-25, -90, 85], rFore: [-140, 0, 0], lArm: [0, 0, -2], lFore: [0, 0, 0], rLeg: [0, 0, 1], lLeg: [0, 0, -1] } },
  { id: "sword-salute", name: "Sword salute", desc: "Blade held up in front of the face. Taken from the old sword greeting.", sword: true,
    p: { head: [-2, 0, 0], rArm: [-62, 0, -22], rFore: [-82, 0, 0], sword: [142, 0, 0], rLeg: [-2, 0, 5], lLeg: [-2, 0, -5] } },
  { id: "sword-shoulder", name: "Sword on shoulder", desc: "Sword resting back over the right shoulder, weight on one leg.", sword: true,
    p: { torso: [0, 6, 0], head: [-4, -8, 0], rArm: [-40, 0, 12], rFore: [-118, 0, 0], sword: [205, 0, 0], lArm: [0, 0, -10], lFore: [-12, 0, 0], rLeg: [-4, 0, 7], lLeg: [6, 0, -3], lShin: [12, 0, 0] } },
  { id: "cheering", name: "Cheering", desc: "Both arms up in the air. Nice by a podium or the Party Games NPC.",
    p: { torso: [-6, 0, 0], head: [-12, 0, 0], rArm: [-12, 0, 150], rFore: [-10, 0, 0], lArm: [-12, 0, -150], lFore: [-10, 0, 0], rLeg: [0, 0, 5], lLeg: [0, 0, -5] } },
  { id: "dab", name: "Dab", desc: "Face tucked into one elbow, the other arm flung up and out. The classic victory dab.",
    p: { torso: [10, 14, -4], head: [34, 26, 14], rArm: [-20, 0, 125], rFore: [-4, 0, 0], lArm: [-112, -40, -20], lFore: [-100, 0, 0], rLeg: [-6, 0, 16], rShin: [4, 0, 0], lLeg: [8, 0, -12], lShin: [22, 0, 0] } },
  { id: "flex", name: "Flexing", desc: "Both arms up, showing off the muscles. For the winner's spot.",
    p: { head: [-8, 0, 0], torso: [-2, 0, 0], rArm: [0, -90, 95], rFore: [-100, 0, 0], lArm: [0, 90, -95], lFore: [-100, 0, 0], rLeg: [0, 0, 8], lLeg: [0, 0, -8] } },
  { id: "sitting", name: "Sitting", desc: "Seated on a block with hands on knees. Place the NPC on a slab or stair.", seat: true,
    p: { torso: [-4, 0, 0], head: [-4, 0, 0], rArm: [-50, 0, 6], rFore: [-24, 0, 0], lArm: [-50, 0, -6], lFore: [-24, 0, 0], rLeg: [-90, 0, 4], rShin: [90, 0, 0], lLeg: [-90, 0, -4], lShin: [90, 0, 0] } },
  { id: "bowing", name: "Bowing", desc: "A polite bow, one hand on the chest. For a welcome or thank-you NPC.",
    p: { torso: [36, 0, 0], head: [8, 0, 0], rArm: [-30, 60, 8], rFore: [-104, 0, 0], lArm: [14, 0, -4], lFore: [-6, 0, 0], rLeg: [-4, 0, 3], lLeg: [-4, 0, -3] } },
];
const A = {};
for (const p of P) {
  if (p.seat) continue;
  const pose = Object.assign({}, IDLE0, p.p);
  A[p.id] = { name: p.name, kind: "pose", len: 1, loop: true, prop: p.sword ? "sword" : undefined, desc: p.desc,
    poses: [[0, pose], [1, pose]] };
}
for (const a of Object.values(A)) {
  a.bones = {};
  for (const b of BONES) a.bones[b] = a.poses.map(([t, p]) => [t, p[b]]);
}
module.exports = { A, BONES, IDLE0 };
