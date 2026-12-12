// The NPC animations, exactly as in the approved mockup (NPC hover animations, Dec 2026).
// Rotations in degrees [x, y, z] on a figure facing the viewer; see make-model.js for how they map to Blockbench.
const D = Math.PI / 180;
/* Rig, as in Blockbench: hips → torso → head and arms (upper arm → forearm at the elbow); hips → legs
   (thigh → shin at the knee). Rotations in degrees [x, y, z]:
   torso/head x+ leans or looks down, y+ turns to the NPC's left; arms/legs x- swings forward,
   z+ moves the right limb out (the left one mirrors); forearm x- bends the elbow; shin x+ bends the knee.
   pos lifts the whole body in pixels (feet stay on the ground by themselves); spin turns around the middle. */
// sword = the sword in the right hand, turned relative to the hand ([90, 0, 0] points it forward).
const BONES = ["torso", "head", "rArm", "rFore", "lArm", "lFore", "rLeg", "rShin", "lLeg", "lShin", "sword"];
const IDLE0 = { torso: [2, 0, 0], head: [-2, 0, 0], rArm: [-8, 0, 12], rFore: [-30, 0, 0], lArm: [-6, 0, -12], lFore: [-28, 0, 0],
  rLeg: [-8, 0, 7], rShin: [14, 0, 0], lLeg: [4, 0, -7], lShin: [8, 0, 0], sword: [90, 0, 0] };
const crouch = { torso: [24, 0, 0], head: [-14, 0, 0], rArm: [42, 0, 12], rFore: [-12, 0, 0], lArm: [42, 0, -12], lFore: [-12, 0, 0],
  rLeg: [-48, 0, 6], rShin: [84, 0, 0], lLeg: [-48, 0, -6], lShin: [84, 0, 0] };
const armsUp = { torso: [-6, 0, 0], head: [-12, 0, 0], rArm: [-168, 0, 10], rFore: [-10, 0, 0], lArm: [-168, 0, -10], lFore: [-10, 0, 0],
  rLeg: [-6, 0, 4], rShin: [12, 0, 0], lLeg: [-6, 0, -4], lShin: [12, 0, 0] };
const tuck = { torso: [32, 0, 0], head: [22, 0, 0], rArm: [-55, 0, 14], rFore: [-95, 0, 0], lArm: [-55, 0, -14], lFore: [-95, 0, 0],
  rLeg: [-118, 0, 8], rShin: [132, 0, 0], lLeg: [-118, 0, -8], lShin: [132, 0, 0] };
const land = { torso: [20, 0, 0], head: [-8, 0, 0], rArm: [-48, 0, 22], rFore: [-30, 0, 0], lArm: [-48, 0, -22], lFore: [-30, 0, 0],
  rLeg: [-40, 0, 7], rShin: [70, 0, 0], lLeg: [-40, 0, -7], lShin: [70, 0, 0] };
// A whole-body pose at a time, so each animation reads as a list of poses (missing bones keep the last value).
const at = (t, p) => [t, p];
// Guard stance, relaxed: two slow, deep breaths, a long unhurried glance to the left during the first and to
// the right during the second. Arms hang loose with soft elbows; knees barely bent.
function guardPoses() {
  const out = [], len = 10, mix = (a, b, f) => a.map((v, i) => v + (b[i] - v) * f);
  const OUT = { torso: [1, 0, 0], head: [-1, 0, 0], rArm: [-4, 0, 8], rFore: [-14, 0, 0], lArm: [-3, 0, -8], lFore: [-12, 0, 0], rLeg: [-5, 0, 6], rShin: [8, 0, 0], lLeg: [3, 0, -6], lShin: [5, 0, 0] };
  const IN = { torso: [-1, 0, 0], head: [-3, 2, 0], rArm: [-6, 0, 11], rFore: [-18, 0, 0], lArm: [-5, 0, -11], lFore: [-16, 0, 0], rLeg: [-6, 0, 6], rShin: [10, 0, 0], lLeg: [2, 0, -6], lShin: [6, 0, 0] };
  // Look: [start, turn done, hold until, back by, head yaw, head tilt]
  const looks = [[1.6, 2.9, 4.2, 5.4, 32, 4], [6.6, 7.9, 9.0, 9.9, -30, -4]];
  for (let t = 0; t <= len + 1e-6; t += 0.25) {
    const breath = (1 - Math.cos((t / 5) * 2 * Math.PI)) / 2, p = {};
    for (const b in IN) p[b] = mix(OUT[b], IN[b], breath);
    let yaw = 0, tilt = 0;
    for (const [a, b, c, d, y, z] of looks) {
      let f = t < a || t > d ? 0 : t < b ? (t - a) / (b - a) : t <= c ? 1 : 1 - (t - c) / (d - c);
      f = f * f * (3 - 2 * f); yaw += y * f; tilt += z * f;
    }
    p.head = [p.head[0] - Math.abs(tilt) * 0.3, p.head[1] + yaw, p.head[2] + tilt];
    p.torso = [p.torso[0], p.torso[1] + yaw * 0.15, p.torso[2]];
    out.push([Math.round(t * 100) / 100, p]);
  }
  return out;
}
const A = {
  idle: { name: "Guard stance", kind: "idle", len: 10, loop: true, desc: "Relaxed: loose arms, slow deep breaths, an unhurried look to the left, then later to the right.",
    poses: guardPoses() },
  think: { name: "Thinking", kind: "idle", len: 4.4, loop: true, desc: "Hand on chin, head tilting, a foot tapping while it ponders.",
    poses: [
      at(0, { torso: [4, 0, 0], head: [10, 12, 14], rArm: [-64, 39, 17], rFore: [-96, 0, 0], lArm: [-85, -54, -74], lFore: [-71, 0, 0], rLeg: [-4, 0, 5], rShin: [8, 0, 0], lLeg: [-6, 0, -6], lShin: [10, 0, 0] }),
      at(1.4, { head: [10, 4, 16] }),
      at(2.2, { head: [6, -8, -8], lLeg: [-10, 0, -6], lShin: [24, 0, 0] }), at(2.45, { lLeg: [-4, 0, -6], lShin: [8, 0, 0] }),
      at(2.7, { lLeg: [-10, 0, -6], lShin: [24, 0, 0] }), at(2.95, { lLeg: [-4, 0, -6], lShin: [8, 0, 0] }),
      at(3.6, { head: [8, 6, 10] }),
      at(4.4, { torso: [4, 0, 0], head: [10, 12, 14], rArm: [-64, 39, 17], rFore: [-96, 0, 0], lArm: [-85, -54, -74], lFore: [-71, 0, 0], rLeg: [-4, 0, 5], rShin: [8, 0, 0], lLeg: [-6, 0, -6], lShin: [10, 0, 0] })] },
  scout: { name: "Look around and hand spin", kind: "look", len: 5.6, desc: "Leans in, looks left, looks right, then drops onto one hand and spins twice before kicking back to its feet.",
    poses: [at(0, IDLE0),
      at(0.55, { torso: [28, 0, 0], head: [-26, 0, 0], rArm: [-30, 0, 10], rFore: [-42, 0, 0], lArm: [-30, 0, -10], lFore: [-42, 0, 0], rLeg: [-14, 0, 6], rShin: [26, 0, 0], lLeg: [-4, 0, -6], lShin: [20, 0, 0] }),
      at(0.9, { torso: [22, 0, 0], head: [-20, 4, 0] }),
      at(1.25, { torso: [20, 16, 0], head: [-14, 58, 6], rArm: [-26, 0, 12], lArm: [-34, 0, -8] }),
      at(1.6, { torso: [20, 16, 0], head: [-12, 62, 6] }),
      at(2.0, { torso: [20, -16, 0], head: [-14, -58, -6], rArm: [-34, 0, 8], lArm: [-26, 0, -12] }),
      at(2.3, { torso: [20, -16, 0], head: [-12, -62, -6] }),
      at(2.6, crouch),
      // Reaches up with the right arm and tips over onto that hand.
      at(2.85, { torso: [6, 0, 0], head: [-10, 0, 0], rArm: [-176, 0, 6], rFore: [-4, 0, 0], lArm: [-40, 0, -60], lFore: [-20, 0, 0], rLeg: [-30, 0, 10], rShin: [50, 0, 0], lLeg: [-10, 0, -10], lShin: [20, 0, 0] }),
      // Upside down on one hand: free arm out, legs in a wide V, spinning.
      at(3.15, { torso: [0, 0, 0], head: [-45, 0, 0], rArm: [-180, 0, 0], rFore: [0, 0, 0], lArm: [0, 0, -95], lFore: [-6, 0, 0], rLeg: [0, 0, 34], rShin: [4, 0, 0], lLeg: [0, 0, -34], lShin: [4, 0, 0] }),
      at(3.75, { rLeg: [10, 0, 40], lLeg: [-10, 0, -28], lArm: [0, 0, -100] }),
      at(4.3, { rLeg: [-8, 0, 30], lLeg: [8, 0, -40], lArm: [0, 0, -90] }),
      // Kicks the legs over and lands on its feet.
      at(4.55, { torso: [-10, 0, 0], head: [0, 0, 0], rArm: [-170, 0, 20], lArm: [-150, 0, -40], rLeg: [-60, 0, 10], rShin: [70, 0, 0], lLeg: [-20, 0, -10], lShin: [30, 0, 0] }),
      at(4.95, land), at(5.6, IDLE0)],
    pos: [[0, [0, 0, 0]], [4.4, [0, 0, 0]], [4.7, [0, 7, 0]], [4.93, [0, 0, 0]], [5.6, [0, 0, 0]]],
    spin: [[0, [0, 0, 0]], [2.75, [0, 0, 0]], [3.12, [180, 0, -15]], [4.4, [180, 0, -15]], [4.9, [360, 0, 0]], [5.6, [360, 0, 0]]],
    // hand = [how much the right hand is planted on the ground (0 to 1), turn around that hand in degrees]
    // shrug lifts the right shoulder a little so the straight arm reaches past the head.
    shrug: [[0, [0, 0, 0]], [2.85, [0, 0, 0]], [3.1, [2.5, 0, 0]], [4.35, [2.5, 0, 0]], [4.6, [0, 0, 0]], [5.6, [0, 0, 0]]],
    hand: [[0, [0, 0, 0]], [2.72, [0, 0, 0]], [3.05, [1, 0, 0]], [3.15, [1, 0, 0]], [4.3, [1, 720, 0]], [4.62, [0, 720, 0]], [5.6, [0, 720, 0]]] },
  slash: { name: "Jump slash", kind: "look", len: 2.2, prop: "sword", desc: "Two-handed wind-up over the shoulder in a lunge, leaps, and strikes down across the body.",
    poses: [at(0, IDLE0),
      // Wind-up: both hands on the grip, blade up over the right shoulder, front leg bent, back leg long.
      at(0.34, { torso: [6, -25, 0], head: [0, 22, 0], rArm: [-2, 28, -18], rFore: [-73, 0, 0], lArm: [-29, 15, 60], lFore: [-7, 0, 0], sword: [54, 0, 0],
        rLeg: [22, 0, 8], rShin: [34, 0, 0], lLeg: [-34, 0, -8], lShin: [44, 0, 0] }),
      at(0.44, { torso: [10, -27, 0], rLeg: [26, 0, 8], rShin: [40, 0, 0], lLeg: [-40, 0, -8], lShin: [56, 0, 0] }),
      // In the air: blade drawn back behind the head.
      at(0.6, { torso: [-8, -30, 0], head: [-6, 26, 0], rArm: [4, 1, -68], rFore: [-98, 0, 0], lArm: [-128, -24, -85], lFore: [-14, 0, 0], sword: [56, 0, -42],
        rLeg: [-30, 0, 6], rShin: [60, 0, 0], lLeg: [-50, 0, -6], lShin: [80, 0, 0] }),
      // Strike: down and across to the left.
      at(0.76, { torso: [24, 25, 0], head: [-10, -18, 0], rArm: [-40, 16, -18], rFore: [-3, 0, 0], lArm: [-36, -38, 21], lFore: [-3, 0, 0], sword: [144, 0, -20],
        rLeg: [10, 0, 8], rShin: [30, 0, 0], lLeg: [-40, 0, -8], lShin: [50, 0, 0] }),
      at(0.96, { rLeg: [18, 0, 8], rShin: [46, 0, 0], lLeg: [-48, 0, -8], lShin: [70, 0, 0], torso: [28, 25, 0] }),
      at(1.35, { torso: [16, 18, 0], head: [-6, -12, 0], rLeg: [12, 0, 8], rShin: [30, 0, 0], lLeg: [-34, 0, -8], lShin: [44, 0, 0] }),
      // Lets go with the left hand and twirls the sword once.
      at(1.6, { torso: [6, 4, 0], head: [-4, 0, 0], rArm: [-50, 0, 24], rFore: [-30, 0, 0], sword: [90, 0, 0], lArm: [-6, 0, -14], lFore: [-28, 0, 0] }),
      at(1.85, { rArm: [-52, 0, 24], rFore: [-32, 0, 0], sword: [450, 0, 0] }),
      at(2.2, Object.assign({}, IDLE0, { sword: [450, 0, 0] }))],
    pos: [[0, [0, 0, 0]], [0.44, [0, 0, 0]], [0.62, [0, 13, 0]], [0.78, [0, 7, 0]], [0.94, [0, 0, 0]], [2.2, [0, 0, 0]]],
    fx: [[0.64, 0.9]] },
  salute: { name: "Sword salute", kind: "look", len: 2.3, prop: "sword", desc: "Raises the blade in front of its face, a short bow, then sweeps it down.",
    poses: [at(0, IDLE0),
      at(0.4, { torso: [0, 0, 0], head: [-2, 0, 0], rArm: [-62, 0, -22], rFore: [-82, 0, 0], sword: [142, 0, 0], rLeg: [-2, 0, 5], rShin: [2, 0, 0], lLeg: [-2, 0, -5], lShin: [2, 0, 0] }),
      at(0.9, { rArm: [-62, 0, -22], rFore: [-82, 0, 0], sword: [142, 0, 0] }),
      at(1.25, { torso: [28, 0, 0], head: [14, 0, 0], rArm: [-40, 0, -14], rFore: [-80, 0, 0], sword: [150, 0, 0], lArm: [10, 0, -6], lFore: [-10, 0, 0] }),
      at(1.6, { torso: [4, 0, 0], head: [-4, 0, 0], rArm: [-30, 0, 30], rFore: [-6, 0, 0], sword: [130, 0, 0] }),
      at(2.3, IDLE0)] },
  aha: { name: "Aha! moment", kind: "look", len: 1.7, desc: "Pops out of thinking, one finger up, a little hop.",
    poses: [at(0, { torso: [4, 0, 0], head: [10, 12, 14], rArm: [-64, 39, 17], rFore: [-96, 0, 0], lArm: [-85, -54, -74], lFore: [-71, 0, 0], rLeg: [-4, 0, 5], rShin: [8, 0, 0], lLeg: [-6, 0, -6], lShin: [10, 0, 0] }),
      at(0.25, { torso: [-6, 0, 0], head: [-16, 0, -6], rArm: [-172, 0, 8], rFore: [-4, 0, 0], lArm: [-6, 0, -14], lFore: [-30, 0, 0], rShin: [20, 0, 0], lShin: [20, 0, 0], rLeg: [-10, 0, 5], lLeg: [-10, 0, -6] }),
      at(0.9, { head: [-14, 0, 6], rArm: [-168, 0, 8] }),
      at(1.7, IDLE0)],
    pos: [[0, [0, 0, 0]], [0.12, [0, 0, 0]], [0.3, [0, 4, 0]], [0.48, [0, 0, 0]], [1.7, [0, 0, 0]]] },
  explode: { name: "Jump and fall apart", kind: "look", len: 2.6, desc: "Jumps, every body part bursts off spinning, hangs in the air, then snaps back together for the landing.",
    poses: [at(0, IDLE0), at(0.3, crouch), at(0.55, armsUp),
      at(1.0, { torso: [6, 0, 0], head: [-10, 0, 0], rArm: [-120, 0, 40], rFore: [-30, 0, 0], lArm: [-120, 0, -40], lFore: [-30, 0, 0], rLeg: [-20, 0, 14], rShin: [30, 0, 0], lLeg: [-20, 0, -14], lShin: [30, 0, 0] }),
      at(1.75, { torso: [4, 0, 0], head: [-6, 0, 0], rArm: [-60, 0, 30], rFore: [-20, 0, 0], lArm: [-60, 0, -30], lFore: [-20, 0, 0], rLeg: [-14, 0, 8], rShin: [24, 0, 0], lLeg: [-14, 0, -8], lShin: [24, 0, 0] }),
      at(2.0, land), at(2.6, IDLE0)],
    pos: [[0, [0, 0, 0]], [0.3, [0, 0, 0]], [0.6, [0, 11, 0]], [1.0, [0, 13, 0]], [1.55, [0, 12, 0]], [1.98, [0, 0, 0]], [2.6, [0, 0, 0]]],
    burst: [[0, [0, 0, 0]], [0.6, [0, 0, 0]], [0.82, [0.85, 0, 0]], [1.05, [1, 0, 0]], [1.4, [1.04, 0, 0]], [1.68, [-0.06, 0, 0]], [1.78, [0, 0, 0]], [2.6, [0, 0, 0]]] },
  rebuild: { name: "Spin, burst and rebuild", kind: "look", len: 3.9, desc: "Jumps with a quick 360 spin, bursts apart, breaks into 30 blocks that land in a pile, then rebuilds from the feet up.",
    poses: [at(0, IDLE0), at(0.28, crouch), at(0.48, armsUp),
      at(0.7, { torso: [4, 0, 0], head: [-10, 0, 0], rArm: [-100, 0, 50], rFore: [-20, 0, 0], lArm: [-100, 0, -50], lFore: [-20, 0, 0], rLeg: [-16, 0, 10], rShin: [26, 0, 0], lLeg: [-16, 0, -10], lShin: [26, 0, 0] }),
      at(0.9, { torso: [0, 0, 0], head: [0, 0, 0], rArm: [0, 0, 12], rFore: [-8, 0, 0], lArm: [0, 0, -12], lFore: [-8, 0, 0], rLeg: [0, 0, 5], rShin: [2, 0, 0], lLeg: [0, 0, -5], lShin: [2, 0, 0] }),
      at(3.05, { torso: [0, 0, 0], head: [0, 0, 0], rArm: [0, 0, 12], lArm: [0, 0, -12] }),
      at(3.2, { head: [-6, 22, 6] }), at(3.35, { head: [-6, -22, -6] }), at(3.5, { head: [-4, 0, 0], rArm: [-30, 0, 30], lArm: [-30, 0, -30], rFore: [-50, 0, 0], lFore: [-50, 0, 0] }),
      at(3.9, IDLE0)],
    pos: [[0, [0, 0, 0]], [0.28, [0, 0, 0]], [0.52, [0, 13, 0]], [0.7, [0, 16, 0]], [0.72, [0, 0, 0]], [3.9, [0, 0, 0]]],
    spin: [[0, [0, 0, 0]], [0.3, [0, 0, 0]], [0.7, [0, 360, 0]], [3.9, [0, 360, 0]]],
    frags: [0.7] },
  levitate: { name: "Hop and levitate", kind: "look", len: 4.4, desc: "A small hop, then it floats up, turns slowly in mid-air with arms out and legs dangling, and drifts back down.",
    poses: [at(0, IDLE0),
      at(0.2, { torso: [12, 0, 0], head: [-8, 0, 0], rArm: [20, 0, 14], rFore: [-14, 0, 0], lArm: [20, 0, -14], lFore: [-14, 0, 0], rLeg: [-24, 0, 6], rShin: [42, 0, 0], lLeg: [-24, 0, -6], lShin: [42, 0, 0] }),
      at(0.42, { torso: [-4, 0, 0], head: [-12, 0, 0], rArm: [-20, 0, 40], rFore: [-10, 0, 0], lArm: [-20, 0, -40], lFore: [-10, 0, 0], rLeg: [0, 0, 4], rShin: [6, 0, 0], lLeg: [0, 0, -4], lShin: [6, 0, 0] }),
      at(1.2, { torso: [-6, 0, 0], head: [-14, 0, 0], rArm: [-10, 0, 52], rFore: [-22, 0, 0], lArm: [-10, 0, -52], lFore: [-22, 0, 0], rLeg: [8, 0, 5], rShin: [20, 0, 0], lLeg: [-6, 0, -5], lShin: [12, 0, 0] }),
      at(1.9, { rArm: [-12, 0, 60], lArm: [-12, 0, -60], rLeg: [-4, 0, 5], rShin: [12, 0, 0], lLeg: [8, 0, -5], lShin: [22, 0, 0], head: [-10, 6, 4] }),
      at(2.6, { rArm: [-10, 0, 50], lArm: [-10, 0, -50], rLeg: [8, 0, 5], rShin: [22, 0, 0], lLeg: [-6, 0, -5], lShin: [12, 0, 0], head: [-14, -6, -4] }),
      at(3.2, { torso: [-2, 0, 0], head: [-4, 0, 0], rArm: [-16, 0, 34], rFore: [-18, 0, 0], lArm: [-16, 0, -34], lFore: [-18, 0, 0], rLeg: [-6, 0, 5], rShin: [10, 0, 0], lLeg: [-6, 0, -5], lShin: [10, 0, 0] }),
      at(3.7, { torso: [10, 0, 0], head: [-6, 0, 0], rArm: [-20, 0, 24], rFore: [-24, 0, 0], lArm: [-20, 0, -24], lFore: [-24, 0, 0], rLeg: [-22, 0, 6], rShin: [36, 0, 0], lLeg: [-22, 0, -6], lShin: [36, 0, 0] }),
      at(4.4, IDLE0)],
    pos: [[0, [0, 0, 0]], [0.2, [0, 0, 0]], [0.42, [0, 5, 0]], [0.62, [0, 6, 0]], [1.3, [0, 14, 0]], [1.75, [0, 16, 0]], [2.2, [0, 14, 0]], [2.65, [0, 16, 0]], [3.05, [0, 13, 0]], [3.66, [0, 0, 0]], [4.4, [0, 0, 0]]],
    spin: [[0, [0, 0, 0]], [1.0, [0, 0, 0]], [3.2, [0, 360, 0]], [4.4, [0, 360, 0]]],
    aura: [0.5, 3.5] },
  leaves: { name: "Hop and leaf whirl", kind: "look", len: 4.6, desc: "A small hop, floats up with the arms opening wider as it leaves the ground, while falling leaves spiral around it; then it drifts back down.",
    poses: [at(0, IDLE0),
      at(0.2, { torso: [12, 0, 0], head: [-8, 0, 0], rArm: [20, 0, 14], rFore: [-14, 0, 0], lArm: [20, 0, -14], lFore: [-14, 0, 0], rLeg: [-24, 0, 6], rShin: [42, 0, 0], lLeg: [-24, 0, -6], lShin: [42, 0, 0] }),
      at(0.42, { torso: [-4, 0, 0], head: [-12, 0, 0], rArm: [-14, 0, 30], rFore: [-14, 0, 0], lArm: [-14, 0, -30], lFore: [-14, 0, 0], rLeg: [0, 0, 4], rShin: [6, 0, 0], lLeg: [0, 0, -4], lShin: [6, 0, 0] }),
      at(0.85, { torso: [-6, 0, 0], head: [-14, 0, 0], rArm: [-10, 0, 52], rFore: [-12, 0, 0], lArm: [-10, 0, -52], lFore: [-12, 0, 0], rLeg: [6, 0, 5], rShin: [16, 0, 0], lLeg: [-4, 0, -5], lShin: [10, 0, 0] }),
      at(1.35, { torso: [-8, 0, 0], head: [-18, 0, 0], rArm: [-6, 0, 78], rFore: [-6, 0, 0], lArm: [-6, 0, -78], lFore: [-6, 0, 0], rLeg: [8, 0, 6], rShin: [20, 0, 0], lLeg: [-6, 0, -6], lShin: [12, 0, 0] }),
      at(2.0, { rArm: [-8, 0, 84], lArm: [-8, 0, -84], rLeg: [-4, 0, 6], rShin: [12, 0, 0], lLeg: [8, 0, -6], lShin: [22, 0, 0], head: [-16, 8, 4] }),
      at(2.7, { rArm: [-6, 0, 78], lArm: [-6, 0, -78], rLeg: [8, 0, 6], rShin: [22, 0, 0], lLeg: [-6, 0, -6], lShin: [12, 0, 0], head: [-18, -8, -4] }),
      at(3.3, { torso: [-2, 0, 0], head: [-6, 0, 0], rArm: [-14, 0, 40], rFore: [-16, 0, 0], lArm: [-14, 0, -40], lFore: [-16, 0, 0], rLeg: [-6, 0, 5], rShin: [10, 0, 0], lLeg: [-6, 0, -5], lShin: [10, 0, 0] }),
      at(3.85, { torso: [10, 0, 0], head: [-6, 0, 0], rArm: [-20, 0, 24], rFore: [-24, 0, 0], lArm: [-20, 0, -24], lFore: [-24, 0, 0], rLeg: [-22, 0, 6], rShin: [36, 0, 0], lLeg: [-22, 0, -6], lShin: [36, 0, 0] }),
      at(4.6, IDLE0)],
    pos: [[0, [0, 0, 0]], [0.2, [0, 0, 0]], [0.42, [0, 5, 0]], [0.62, [0, 6, 0]], [1.35, [0, 14, 0]], [1.8, [0, 16, 0]], [2.3, [0, 14, 0]], [2.8, [0, 16, 0]], [3.2, [0, 13, 0]], [3.82, [0, 0, 0]], [4.6, [0, 0, 0]]],
    spin: [[0, [0, 0, 0]], [1.0, [0, 0, 0]], [3.3, [0, -360, 0]], [4.6, [0, -360, 0]]],
    leaves: [0.55, 3.4] },
  wave: { name: "Wave", kind: "look", len: 2.1, desc: "Turns a little, raises the hand and waves from the elbow.",
    poses: [at(0, IDLE0),
      at(0.15, { rArm: [-14, 0, 20], rFore: [-50, 0, 0] }),
      at(0.4, { torso: [0, -10, -4], head: [-6, -14, -8], rArm: [-10, 0, 135], rFore: [-6, 0, -38], rShin: [8, 0, 0], lShin: [16, 0, 0] }),
      at(0.62, { rFore: [-6, 0, 6] }), at(0.84, { rFore: [-6, 0, -40] }), at(1.06, { rFore: [-6, 0, 6] }), at(1.28, { rFore: [-6, 0, -40] }),
      at(1.5, { rArm: [-10, 0, 128], rFore: [-6, 0, -20], head: [-6, -10, -6] }), at(2.1, IDLE0)] },
  nod: { name: "Nod and greet", kind: "look", len: 1.7, desc: "Leans in a touch, two nods, a small raised hand.",
    poses: [at(0, IDLE0),
      at(0.25, { torso: [10, 0, 0], head: [14, 0, 0], rArm: [-36, 0, 14], rFore: [-62, 0, 0] }),
      at(0.45, { head: [-4, 0, 0] }), at(0.65, { head: [12, 0, 0] }), at(0.9, { head: [-2, 2, 0], torso: [6, 0, 0] }),
      at(1.15, { rArm: [-30, 0, 14], rFore: [-56, 0, 0] }), at(1.7, IDLE0)] },
  point: { name: "Point ahead", kind: "look", len: 2.3, desc: "Winds up, points with a straight arm, looks where it points.",
    poses: [at(0, IDLE0),
      at(0.16, { rArm: [-22, 0, 14], rFore: [-70, 0, 0], torso: [4, 4, 0] }),
      at(0.4, { torso: [4, -16, 0], head: [-2, -18, 0], rArm: [-90, -10, 4], rFore: [-4, 0, 0], lArm: [6, 0, -14], lFore: [-20, 0, 0], rShin: [6, 0, 0], lShin: [18, 0, 0] }),
      at(1.6, { torso: [4, -15, 0], head: [-2, -16, 0], rArm: [-88, -10, 4] }), at(2.3, IDLE0)] },
  celebrate: { name: "Celebrate", kind: "look", len: 3.1, desc: "Dips, jumps with both arms up, a fist-pump hop, then a big happy wave.",
    poses: [at(0, IDLE0), at(0.22, crouch),
      at(0.45, { torso: [-8, 0, 0], head: [-18, 0, 0], rArm: [-10, 0, 160], rFore: [-10, 0, 0], lArm: [-10, 0, -160], lFore: [-10, 0, 0], rLeg: [-4, 0, 10], rShin: [10, 0, 0], lLeg: [-4, 0, -10], lShin: [10, 0, 0] }),
      at(0.72, land),
      at(0.95, { torso: [-4, 0, 0], head: [-14, 0, 0], rArm: [-10, 0, 150], rFore: [-70, 0, 0], lArm: [-10, 0, -150], lFore: [-70, 0, 0], rLeg: [-6, 0, 8], rShin: [12, 0, 0], lLeg: [-6, 0, -8], lShin: [12, 0, 0] }),
      at(1.15, { rFore: [-10, 0, 0], lFore: [-10, 0, 0], rLeg: [-24, 0, 7], rShin: [40, 0, 0], lLeg: [-24, 0, -7], lShin: [40, 0, 0], torso: [8, 0, 0] }),
      // A big wave with the right hand while the left arm drops.
      at(1.45, { torso: [0, -8, -3], head: [-8, -12, -6], rArm: [-10, 0, 140], rFore: [-6, 0, -36], lArm: [-6, 0, -16], lFore: [-30, 0, 0],
        rLeg: [-8, 0, 7], rShin: [14, 0, 0], lLeg: [4, 0, -7], lShin: [10, 0, 0] }),
      at(1.67, { rFore: [-6, 0, 8] }), at(1.89, { rFore: [-6, 0, -40] }), at(2.11, { rFore: [-6, 0, 8] }), at(2.33, { rFore: [-6, 0, -40] }),
      at(2.55, { rArm: [-10, 0, 130], rFore: [-6, 0, -18] }),
      at(3.1, IDLE0)],
    pos: [[0, [0, 0, 0]], [0.22, [0, 0, 0]], [0.45, [0, 6, 0]], [0.72, [0, 0, 0]], [0.95, [0, 3, 0]], [1.15, [0, 0, 0]], [3.1, [0, 0, 0]]] },
  jump: { name: "Jump", kind: "look", len: 1.5, desc: "Deep crouch, arms swing up for the leap, knees tuck, soft landing.",
    poses: [at(0, IDLE0), at(0.3, crouch), at(0.55, armsUp),
      at(0.8, { torso: [4, 0, 0], head: [-6, 0, 0], rArm: [-110, 0, 22], rFore: [-30, 0, 0], lArm: [-110, 0, -22], lFore: [-30, 0, 0], rLeg: [-34, 0, 6], rShin: [56, 0, 0], lLeg: [-34, 0, -6], lShin: [56, 0, 0] }),
      at(1.0, land), at(1.5, IDLE0)],
    pos: [[0, [0, 0, 0]], [0.3, [0, 0, 0]], [0.62, [0, 13, 0]], [0.8, [0, 9, 0]], [0.98, [0, 0, 0]], [1.5, [0, 0, 0]]] },
  flip: { name: "Backflip", kind: "look", len: 1.9, desc: "Crouch, throw the arms, tuck and turn a full flip, land in a crouch.",
    poses: [at(0, IDLE0), at(0.32, crouch), at(0.55, armsUp), at(0.82, tuck),
      at(1.2, { torso: [10, 0, 0], head: [0, 0, 0], rArm: [-80, 0, 40], rFore: [-20, 0, 0], lArm: [-80, 0, -40], lFore: [-20, 0, 0], rLeg: [-32, 0, 6], rShin: [42, 0, 0], lLeg: [-32, 0, -6], lShin: [42, 0, 0] }),
      at(1.42, land), at(1.9, IDLE0)],
    pos: [[0, [0, 0, 0]], [0.32, [0, 0, 0]], [0.62, [0, 10, 0]], [0.88, [0, 17, 0]], [1.12, [0, 14, 0]], [1.4, [0, 0, 0]], [1.9, [0, 0, 0]]],
    spin: [[0, [0, 0, 0]], [0.58, [0, 0, 0]], [1.34, [360, 0, 0]], [1.9, [360, 0, 0]]] },
};
// Turn each animation's list of poses into keyframes per bone (a bone keeps its last value between poses).
for (const a of Object.values(A)) {
  a.bones = {};
  for (const b of BONES) {
    let last = IDLE0[b]; a.bones[b] = [];
    for (const [t, p] of a.poses) { if (p[b]) last = p[b]; a.bones[b].push([t, last]); }
  }
}
module.exports = { A, BONES, IDLE0 };
