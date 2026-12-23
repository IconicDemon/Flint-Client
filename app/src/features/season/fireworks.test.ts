import { test } from "node:test";
import assert from "node:assert/strict";
import { MAX_STARS, createShow, starLight, step } from "./fireworks.ts";

/** A small seeded random, so the show is the same every run. */
const seeded = (seed: number) => () => {
  seed = (seed * 1664525 + 1013904223) >>> 0;
  return seed / 2 ** 32;
};

test("a show launches, bursts, stays under the star cap and ends on its own", () => {
  const s = createShow(1600, 900, seeded(7));
  let most = 0;
  let frames = 0;
  let alive = true;
  while (alive && frames < 60 * 40) {
    alive = step(s, 1 / 60);
    most = Math.max(most, s.stars.length);
    frames++;
  }
  assert.equal(alive, false, "the show ends");
  assert.ok(s.time > 10 && s.time < 22, `about 12 s plus the last stars burning out (${s.time.toFixed(1)} s)`);
  assert.ok(most > 200, "bursts fill the sky");
  assert.ok(most <= MAX_STARS, "never more stars than the cap");
});

test("stars slow with drag and fall with gravity", () => {
  const s = createShow(1600, 900, seeded(3));
  s.plan = [{ at: 0, x: 0.5, kind: "largeBall" }];
  while (s.shells.length || s.plan.length) step(s, 1 / 60);
  const burstStar = s.stars.find((st) => st.size === 2 && !st.flash)!;
  const v0 = Math.hypot(burstStar.vx, burstStar.vy);
  for (let i = 0; i < 60; i++) step(s, 1 / 60);
  const later = s.stars.find((st) => st === burstStar);
  assert.ok(later, "still burning after a second");
  assert.ok(Math.abs(later!.vx) < v0 * 0.3, "drag has taken most of its sideways speed");
  assert.ok(later!.vy > 0, "and it is falling");
});

test("a star burns white-hot, then its colour, then cools and fades", () => {
  const red = [255, 72, 58] as const;
  assert.ok(starLight(red, 0).rgb.every((v, i) => v >= red[i]), "brighter than its colour at first");
  assert.deepEqual(starLight(red, 0.3).rgb, red);
  const end = starLight(red, 0.95);
  assert.ok(end.rgb[1] < red[1] && end.alpha < 0.1, "dimmer and redder at the end");
});
