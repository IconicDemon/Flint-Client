// Run with `npm test` (Node's built-in test runner; no extra dependencies).
import assert from "node:assert/strict";
import { test } from "node:test";
import { smoothCape } from "./capeSampling.ts";

/** The cape region (22×17 units) at `scale`, as RGBA: painted (gradients, noise, thin light curves) or `pixel` art. */
function region(scale: number, kind: "painted" | "pixel", enlarge = 1, seed = 1): { data: Uint8ClampedArray; width: number } {
  let s = seed;
  const rnd = (n: number) => ((s = (s * 1103515245 + 12345) & 0x7fffffff), s % n);
  const base = scale / enlarge;
  const bw = 22 * base;
  const bh = 17 * base;
  const small = new Uint8ClampedArray(bw * bh * 4);
  const palette = [[29, 29, 43], [176, 46, 38], [249, 255, 254], [60, 68, 170]];
  for (let y = 0; y < bh; y++) {
    for (let x = 0; x < bw; x++) {
      const i = (y * bw + x) * 4;
      if (kind === "pixel") {
        const c = palette[rnd(palette.length)];
        small.set([c[0], c[1], c[2], 255], i);
      } else {
        const line = Math.abs(Math.sin(Math.hypot(x - bw / 3, y - bh / 2) / (base * 0.7))) < 0.08;
        const b = 20 + Math.floor((x * 40) / bw) + rnd(6);
        small.set(line ? [230, 220, 225, 255] : [b + 10, b + rnd(5), b + 20 + rnd(5), 255], i);
      }
    }
  }
  const width = 22 * scale;
  const data = new Uint8ClampedArray(width * 17 * scale * 4);
  for (let y = 0; y < 17 * scale; y++) {
    for (let x = 0; x < width; x++) {
      const from = (Math.floor(y / enlarge) * bw + Math.floor(x / enlarge)) * 4;
      data.set(small.subarray(from, from + 4), (y * width + x) * 4);
    }
  }
  return { data, width };
}

test("HD painted capes are magnified smoothly", () => {
  for (const scale of [16, 32]) {
    const { data, width } = region(scale, "painted");
    assert.equal(smoothCape(data, width, scale), true, `${scale} px per unit`);
  }
  const eight = region(8, "painted");
  assert.equal(smoothCape(eight.data, eight.width, 8), true, "painted at 8 px per unit");
});

test("pixel art stays nearest, block-upscaled too", () => {
  const flat = region(8, "pixel");
  assert.equal(smoothCape(flat.data, flat.width, 8), false, "4-colour art at 8 px per unit");
  for (const k of [8, 16, 32]) {
    const up = region(k, "pixel", k);
    assert.equal(smoothCape(up.data, up.width, k), false, `64x32 enlarged ${k}x`);
  }
  const four = region(32, "painted", 8);
  assert.equal(smoothCape(four.data, four.width, 32), false, "4 px per unit enlarged 8x");
  const small = region(4, "painted");
  assert.equal(smoothCape(small.data, small.width, 4), false, "4 px per unit");
});
