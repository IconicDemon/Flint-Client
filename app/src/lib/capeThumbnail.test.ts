// Run with `npm test` (Node's built-in test runner; no extra dependencies).
import assert from "node:assert/strict";
import { test } from "node:test";
import { CAPE_FRONT, thumbnailPlan } from "./capeThumbnail.ts";

const MB = 1024 * 1024;
/** A 4-wide tile's cape box at 1.25× (owner's screen): 123 × 197 device pixels, about 12.3 px per unit. */
const tile = { width: 123, height: 197 };

test("a thumbnail keeps the cape's front", () => {
  assert.deepEqual(CAPE_FRONT, { x: 1, y: 1, width: 10, height: 16 }, "the front of the 64 × 32 cape texture");
});

test("a thumbnail is cut at the tile's own device pixels, never a small copy stretched over it", () => {
  const plan = thumbnailPlan({ scale: 32, frameCount: 60 }, { scale: 8 }, tile, 24 * MB);
  assert.equal(plan.width, 123);
  assert.equal(plan.height, 197);
});

test("the lighter copy only when it has as many pixels per unit as the tile shows", () => {
  // Crimson Bloom: an 8 px copy can't fill 12.3 px per unit: the full strips, area-averaged.
  assert.deepEqual(thumbnailPlan({ scale: 32, frameCount: 60 }, { scale: 8 }, tile, 24 * MB), { width: 123, height: 197, light: false, pixelated: false });
  // Frostveil: its 16 px copy is enough.
  assert.equal(thumbnailPlan({ scale: 32, frameCount: 120 }, { scale: 16 }, tile, 24 * MB).light, true);
  // At 2× the tile needs 19.7 px per unit: the full 32 px strips.
  assert.equal(thumbnailPlan({ scale: 32, frameCount: 120 }, { scale: 16 }, { width: 197, height: 315 }, 32 * MB).light, false);
  // No lighter copy at all.
  assert.equal(thumbnailPlan({ scale: 16, frameCount: 48 }, null, tile, 24 * MB).light, false);
});

test("pixel art smaller than the tile is drawn pixel for pixel, never smoothed", () => {
  // Draconis: 4 px per unit on a 12.3 px-per-unit tile.
  assert.equal(thumbnailPlan({ scale: 4, frameCount: 15 }, null, tile, 24 * MB).pixelated, true);
  assert.equal(thumbnailPlan({ scale: 32, frameCount: 15 }, null, tile, 24 * MB).pixelated, false);
});

test("all frames stay within the budget (smaller frames, same shape)", () => {
  const plan = thumbnailPlan({ scale: 32, frameCount: 120 }, null, { width: 400, height: 640 }, 24 * MB);
  assert.ok(plan.width * plan.height * 4 * 120 <= 24 * MB);
  assert.ok(Math.abs(plan.width / plan.height - CAPE_FRONT.width / CAPE_FRONT.height) < 0.02);
  assert.equal(thumbnailPlan({ scale: 4, frameCount: 2 }, null, { width: 0, height: 0 }, 1).width, 1);
});
