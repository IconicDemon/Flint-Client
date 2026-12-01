// Run with `npm test`. The shared PET SEAT spec (owner round 8), with the game's numbers: on top of the right shoulder,
// over the arm, feet on the sleeve's top, never within the head's column (hat layer included).
import assert from "node:assert/strict";
import { test } from "node:test";
import { footprint, HEAD_CLEAR, petSeat, type Box } from "./petSeat.ts";

/** The production red panda ("The Red Menace") in skin space as buildFree builds it (Bedrock x, y − 24, −z). */
const pandaCubes: Box[] = [
  { min: [-9.35, 0.3, -1.8], max: [-5.85, 3.3, 1.2] }, // body
  { min: [-7.1, 0.3, -0.8], max: [-6.1, 1.1, 1.6] }, // paws
  { min: [-9.1, 0.3, -0.8], max: [-8.1, 1.1, 1.6] },
  { min: [-9.85, 3.3, -1.5], max: [-5.35, 6.8, 2] }, // head
  { min: [-9.85, 6.8, 0.4], max: [-8.35, 8.3, 1] }, // ears
  { min: [-6.85, 6.8, 0.4], max: [-5.35, 8.3, 1] },
  { min: [-8.25, 0.8, -3.7], max: [-6.95, 2.1, -2.1] }, // tail, held up
];
const panda: Box = { min: [-9.85, 0.3, -6.1], max: [-5.35, 8.3, 2] };
const place = (seat: ReturnType<typeof petSeat>, x: number, y: number, z: number) => [
  seat.position[0] + (x + seat.offset[0]) * seat.scale,
  seat.position[1] + (y + seat.offset[1]) * seat.scale,
  seat.position[2] + (z + seat.offset[2]) * seat.scale,
];

test("the production red panda sits where the game seats it: x −9.0..−4.5, feet on the sleeve, unscaled", () => {
  const foot = footprint(pandaCubes)!;
  const seat = petSeat(panda, foot);
  assert.equal(seat.scale, 1);
  const [x0, y0] = place(seat, panda.min[0], panda.min[1], 0);
  const [x1] = place(seat, panda.max[0], panda.max[1], 0);
  assert.ok(Math.abs(x0 - -9.0) < 1e-9, `left edge ${x0}`);
  assert.ok(Math.abs(x1 - -4.5) < 1e-9, `inner edge ${x1}`);
  assert.ok(Math.abs(y0 - 0.25) < 1e-9);
  // Its feet centred at z 0 (over the arm), on the player's right.
  const [, , z0] = place(seat, 0, 0, foot.min[2]);
  const [, , z1] = place(seat, 0, 0, foot.max[2]);
  assert.ok(Math.abs((z0 + z1) / 2) < 1e-9);
});

test("a narrow pet sits over the arm's centre; nothing ever comes within the head's column", () => {
  const parrot: Box = { min: [-1, 0, -1.5], max: [1, 6, 1.5] };
  const seat = petSeat(parrot, parrot);
  assert.deepEqual(seat.position, [-6, 0.25, 0]);
  for (const pet of [panda, parrot, { min: [-10, 0, -2], max: [10, 4, 2] } as Box]) {
    const s = petSeat(pet, footprint([pet])!);
    assert.ok(place(s, pet.max[0], 0, 0)[0] <= -HEAD_CLEAR + 1e-9);
  }
});

test("a big pet is scaled to 4.5 px wide or 9 px tall, a small one never blown up", () => {
  const wide: Box = { min: [-5, 0, -2], max: [5, 4, 2] };
  assert.equal(petSeat(wide, wide).scale, 0.45);
  const tall: Box = { min: [-1, 0, -1], max: [1, 18, 1] };
  assert.equal(petSeat(tall, tall).scale, 0.5);
  const tiny: Box = { min: [-1, 0, -1], max: [0, 1, 0] };
  assert.equal(petSeat(tiny, tiny).scale, 1);
});

test("the feet are what the pet stands on, not a tail held up", () => {
  const foot = footprint(pandaCubes)!;
  assert.deepEqual(foot.min, [-9.35, 0.3, -1.8]);
  assert.deepEqual(foot.max, [-5.85, 3.3, 1.6]);
  assert.equal(footprint([]), null);
});
