import assert from "node:assert/strict";
import { test } from "node:test";
import { parseColor, partialPixels, sampleDots, thresholdAlpha, wrapWords } from "./pixelText.ts";

const px = (...alphas: number[]) => new Uint8ClampedArray(alphas.flatMap((a) => [255, 255, 255, a]));

test("the threshold makes every pixel ink or nothing: half covered or more is ink", () => {
  const data = px(0, 1, 64, 127, 128, 129, 200, 254, 255);
  const ink = thresholdAlpha(data, [10, 20, 30]);
  assert.equal(ink, 5);
  const alphas = [...data].filter((_, i) => i % 4 === 3);
  assert.deepEqual(alphas, [0, 0, 0, 0, 255, 255, 255, 255, 255]);
  // Ink takes the ink colour; empty pixels are fully clear (no white left in a transparent pixel).
  assert.deepEqual([...data.slice(16, 20)], [10, 20, 30, 255]);
  assert.deepEqual([...data.slice(12, 16)], [0, 0, 0, 0]);
  assert.equal(partialPixels(data), 0);
});

test("blended pixels are counted before the threshold and gone after it", () => {
  const data = px(0, 90, 160, 255, 30);
  assert.equal(partialPixels(data), 3);
  thresholdAlpha(data, [0, 0, 0]);
  assert.equal(partialPixels(data), 0);
});

test("words wrap at spaces within the width and the line limit", () => {
  assert.deepEqual(wrapWords("Fast and clean.", 20, 2), ["Fast and clean."]);
  assert.deepEqual(wrapWords("Fast and clean.", 9, 2), ["Fast and", "clean."]);
  assert.equal(wrapWords("Fast and clean.", 5, 2), null); // three lines
  assert.equal(wrapWords("Extraordinarily", 9, 2), null); // a word wider than the line
  assert.deepEqual(wrapWords("  Aa  ", 2, 1), ["Aa"]);
});

test("colours read from computed styles", () => {
  assert.deepEqual(parseColor("rgb(245, 240, 232)"), [245, 240, 232]);
  assert.deepEqual(parseColor("rgba(1, 2, 3, 0.5)"), [1, 2, 3]);
  assert.deepEqual(parseColor("#0a0B0c"), [10, 11, 12]);
  assert.deepEqual(parseColor("#abc"), [170, 187, 204]);
  assert.deepEqual(parseColor("color(srgb 1 1 1)"), [0, 0, 0]);
});

test("dots are read at their centres, so a blended glyph edge never decides a dot", () => {
  // A 2 x 1 dot image drawn 4 pixels a dot: dot 0 fully inked with soft edges, dot 1 empty with a soft edge.
  const s = 4;
  const row = [40, 255, 255, 120, 90, 0, 0, 10];
  const src = new Uint8ClampedArray(row.length * s * 4);
  for (let y = 0; y < s; y++) row.forEach((a, x) => (src[(y * row.length + x) * 4 + 3] = a));
  const dots = sampleDots(src, row.length, s, 2, 1);
  assert.deepEqual([dots[3], dots[7]], [255, 0]);
  thresholdAlpha(dots, [1, 2, 3]);
  assert.equal(partialPixels(dots), 0);
});
