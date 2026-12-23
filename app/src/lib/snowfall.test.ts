import assert from "node:assert/strict";
import { test } from "node:test";
import { MAX_FLAKES, SNOW_DEPTHS, seeded, snowFlakes } from "./snowfall.ts";

test("the snow is the same for the same seed and size, another for another seed", () => {
  assert.deepEqual(snowFlakes(1920, 1080), snowFlakes(1920, 1080));
  assert.notDeepEqual(snowFlakes(1920, 1080, 1), snowFlakes(1920, 1080, 2));
  const r = seeded(7);
  for (let i = 0; i < 1000; i++) {
    const v = r();
    assert.ok(v >= 0 && v < 1);
  }
});

test("as many flakes as the area asks for, never more than the most", () => {
  const small = snowFlakes(800, 500);
  const hd = snowFlakes(1920, 1080);
  assert.ok(small.length > 10 && small.length < hd.length);
  assert.ok(hd.length <= MAX_FLAKES);
  assert.ok(snowFlakes(3840, 2160).length <= MAX_FLAKES + SNOW_DEPTHS.length);
  assert.equal(snowFlakes(0, 900).length, 0);
});

test("every flake its own: no grid, no two alike (3325 x 904 at 1.54 is 2159 x 587 CSS px; portrait 1080 x 1872)", () => {
  for (const [w, h] of [
    [2159, 587],
    [1080, 1872],
    [1920, 1080],
  ]) {
    const flakes = snowFlakes(w, h);
    // No repeat across: for any period from 100 to 900 px, hardly any flake has a twin that far to its right at the same phase
    // and speed (the old 384 px tile at 1.54 repeated every flake every 591 px).
    for (let period = 100; period <= 900; period += 7) {
      let twins = 0;
      for (const a of flakes) {
        for (const b of flakes) {
          if (a === b) continue;
          if (Math.abs((b.x - a.x) * w - period) < 1.5 && Math.abs(b.fall - a.fall) < 0.5 && Math.abs(b.phase - a.phase) < 0.5) twins++;
        }
      }
      assert.ok(twins <= 1, `${w}x${h}: ${twins} twins ${period} px apart`);
    }
    // Speeds, phases, drifts and sways spread out, not one value per depth.
    const falls = new Set(flakes.map((f) => f.fall));
    const drifts = new Set(flakes.map((f) => f.drift));
    assert.ok(falls.size > flakes.length * 0.9, "own speeds");
    assert.ok(drifts.size > flakes.length * 0.9, "own drifts");
    for (const f of flakes) {
      assert.ok(f.x >= 0 && f.x < 1);
      assert.ok(f.phase >= 0 && f.phase <= f.fall);
      assert.ok(f.fall > 0 && Number.isFinite(f.fall));
      assert.ok(f.size === 2 || f.size === 4, "whole CSS px squares");
    }
  }
});
