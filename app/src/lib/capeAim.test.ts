import assert from "node:assert/strict";
import { test } from "node:test";
import { aimStrip } from "./capeAnimation.ts";

test("an animated cape's frame is shown by moving the strip texture's UVs, nothing redrawn", () => {
  const t = { o: [0, 0], r: [1, 1], offset: { set(x: number, y: number) { t.o = [x, y]; } }, repeat: { set(x: number, y: number) { t.r = [x, y]; } } };
  // The cape's UV (u, v) over Minecraft's 64×32 cape texture (v = 1 at the top) lands on frame `local` of a strip of `n`.
  const at = (u: number, v: number) => [u * t.r[0] + t.o[0], v * t.r[1] + t.o[1]];
  const close = (a: number[], b: number[]) => a.every((x, i) => Math.abs(x - b[i]) < 1e-9);
  aimStrip(t, 0, 3);
  assert.ok(close(at(0, 1), [0, 0]), "the atlas's top left is the strip's top left");
  assert.ok(close(at(22 / 64, 1 - 17 / 32), [1, 1 / 3]), "its bottom right ends the first frame");
  aimStrip(t, 2, 3);
  assert.ok(close(at(0, 1), [0, 2 / 3]), "the third frame starts two thirds down");
  assert.ok(close(at(22 / 64, 1 - 17 / 32), [1, 1]));
  aimStrip(t, 0, 1);
  assert.ok(close(at(11 / 64, 1 - 8.5 / 32), [0.5, 0.5]), "a one-frame strip: the atlas's middle is the strip's");
});
