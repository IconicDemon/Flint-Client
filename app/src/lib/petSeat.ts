/**
 * Where a pet sits on the player (owner round 8, the shared PET SEAT spec): ON TOP OF THE RIGHT SHOULDER, like a vanilla
 * parrot on the shoulder (ParrotOnShoulderLayer): its feet on the top of the right arm (the sleeve layer), over the arm,
 * attached to the body, never within the head's column. The numbers are the game's (R8-GAME-COSMETICS, game-runtime's
 * worn pet and previews), so the app's YOUR PLAYER shows the pet exactly where the game does. Pure, for the tests.
 *
 * Skin space (skinview3d): the neck (and the shoulders' top) at y 0, the face at +z, the player's right at −x. The head
 * with its hat layer spans x −4.5..4.5; the right arm's centre is x −6 (classic; a slim arm's −5.5 sits within the same
 * seat), its sleeve's top at y 0.25.
 *
 * The rule: the pet's rest-pose box; its feet = the cubes within 0.35 px of its lowest point; scale s = min(1, 4.5 px /
 * width, 9 px / height); the feet's centre at z 0 and x = min(−6, −4.5 − s·(max x − feet centre x)) (over the arm's centre
 * unless any part would come nearer the middle than 4.5 px); the lowest point on the sleeve's top (y 0.25).
 */

export type Box = { min: [number, number, number]; max: [number, number, number] };

/** The most a pet takes up on the shoulder (px): wider or taller ones are scaled down, smaller ones never up. */
export const PET_MAX = { width: 4.5, height: 9 } as const;
/** The head with its hat layer: no part of a pet comes nearer the middle than this. */
export const HEAD_CLEAR = 4.5;
/** The right arm's centre, and the top of its sleeve layer. */
export const SHOULDER = { x: -6, y: 0.25, z: 0 } as const;

export type Seat = {
  /** Where the pet's holder goes (skin space): on the shoulder. */
  position: [number, number, number];
  /** The pet's own offset inside its holder (before scale): its feet's centre to the origin, its lowest point at y 0. */
  offset: [number, number, number];
  scale: number;
};

/** The seat for a pet whose rest pose fills `box`, standing on `foot` (both in skin space as it was built). */
export function petSeat(box: Box, foot: Box): Seat {
  const width = Math.max(0.01, box.max[0] - box.min[0]);
  const height = Math.max(0.01, box.max[1] - box.min[1]);
  const scale = Math.min(1, PET_MAX.width / width, PET_MAX.height / height);
  const cx = (foot.min[0] + foot.max[0]) / 2;
  const cz = (foot.min[2] + foot.max[2]) / 2;
  const x = Math.min(SHOULDER.x, -HEAD_CLEAR - scale * (box.max[0] - cx));
  return { position: [x, SHOULDER.y, SHOULDER.z], offset: [-cx, -box.min[1], -cz], scale };
}

/** The feet: the cubes whose bottom is within `slack` px of the model's lowest point (a tail held up doesn't count). */
export function footprint(cubes: Box[], slack = 0.35): Box | null {
  if (!cubes.length) return null;
  const low = Math.min(...cubes.map((c) => c.min[1]));
  const feet = cubes.filter((c) => c.min[1] <= low + slack);
  return {
    min: [Math.min(...feet.map((c) => c.min[0])), low, Math.min(...feet.map((c) => c.min[2]))],
    max: [Math.max(...feet.map((c) => c.max[0])), Math.max(...feet.map((c) => c.max[1])), Math.max(...feet.map((c) => c.max[2]))],
  };
}
