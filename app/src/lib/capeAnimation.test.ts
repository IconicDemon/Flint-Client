// Run with `npm test` (Node's built-in test runner; no extra dependencies).
import assert from "node:assert/strict";
import { test } from "node:test";
import { decodesHalved, drawnScale, frameAt, framePlace, isPlayable, playsSharp, previewScale, textureSize, untilNextFrame, type CapeAnimation, pixelsPerUnit, wantsSharpSet } from "./capeAnimation.ts";

/** The Store's e2e "standard" cape (game-runtime qa/tools/mock-store.mjs): 10 frames of their own durations at 16 px. */
const standard: CapeAnimation = {
  scale: 16,
  width: 352,
  height: 272,
  frameCount: 10,
  durationsMs: [40, 80, 120, 60, 260, 50, 90, 150, 70, 110],
  durationMs: 1030,
  framesPerStrip: 7,
  strips: [{ frames: 7 }, { frames: 3 }],
};
/** The "hd" one: 8 frames at 32 px per unit, 3 to a strip. */
const hd: CapeAnimation = {
  scale: 32,
  width: 704,
  height: 544,
  frameCount: 8,
  durationsMs: [60, 120, 90, 150, 45, 260, 80, 100],
  durationMs: 905,
  framesPerStrip: 3,
  strips: [{ frames: 3 }, { frames: 3 }, { frames: 2 }],
};

test("each frame shows for its own duration on the wall clock, and the loop repeats", () => {
  // Frame boundaries: 40, 120, 240, 300, 560, 610, 700, 850, 920, 1030.
  const at = (t: number) => frameAt(standard, t);
  assert.deepEqual([0, 39, 40, 119, 120, 239, 240, 299, 300, 559, 560, 1029].map(at), [0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 9]);
  assert.equal(at(1030), 0, "the loop starts again");
  assert.equal(at(1030 * 1000 + 300), 4);
  // Every client (the launcher and every game) shows the same frame at the same moment: the loop starts at now % loop.
  const now = 1_762_300_000_123;
  assert.equal(frameAt(standard, now), frameAt({ ...standard }, now));
  assert.equal(frameAt(standard, now), frameAt(standard, now % standard.durationMs));
  // Before 1970 still counts forward.
  assert.equal(at(-1), 9);
});

test("the next frame change is due when the current frame's time is up", () => {
  assert.equal(untilNextFrame(standard, 0), 40);
  assert.equal(untilNextFrame(standard, 39), 1);
  assert.equal(untilNextFrame(standard, 40), 80);
  assert.equal(untilNextFrame(standard, 1029), 1);
  assert.equal(untilNextFrame(standard, 1030 * 7 + 300), 260);
});

test("frames are found in their strips, HD three to a strip", () => {
  assert.deepEqual(framePlace(standard, 0), { strip: 0, y: 0 });
  assert.deepEqual(framePlace(standard, 6), { strip: 0, y: 6 * 272 });
  assert.deepEqual(framePlace(standard, 7), { strip: 1, y: 0 });
  assert.deepEqual(framePlace(hd, 4), { strip: 1, y: 544 });
  assert.deepEqual(framePlace(hd, 7), { strip: 2, y: 544 });
});

test("previews draw a 64x32-per-unit texture of at most 1024x512, HD frames halved", () => {
  assert.deepEqual(textureSize(standard), { width: 1024, height: 512 });
  assert.deepEqual(textureSize(hd), { width: 1024, height: 512 });
  assert.deepEqual(textureSize({ scale: 8 }), { width: 512, height: 256 });
  assert.deepEqual(textureSize({ scale: 4 }), { width: 256, height: 128 });
  assert.equal(previewScale(hd), 16);
  assert.equal(decodesHalved(hd), true);
  assert.equal(decodesHalved(standard), false);
  // The cape's front (x 1..10, y 1..16 of the 64x32 layout) lands where the UVs (normalized to 64x32) look for it at any size.
  for (const scale of [4, 8, 16, 32]) {
    const { width, height } = textureSize({ scale });
    assert.equal(width / 64, height / 32);
  }
});

test("YOUR PLAYER plays an HD cape's full strips at 32 px per unit too (bug 8); other capes' sets are already full size", () => {
  assert.equal(playsSharp(hd), true);
  assert.equal(playsSharp(standard), false);
  assert.equal(playsSharp({ scale: 8 }), false);
  // The scale a set draws at, from its strips' width: halved HD strips 16, the sharp set's 32, a 16 px cape's 16.
  assert.equal(drawnScale(hd, 352), 16);
  assert.equal(drawnScale(hd, 704), 32);
  assert.equal(drawnScale(standard, 352), 16);
});

test("only manifests the code can play are played", () => {
  assert.equal(isPlayable(standard), true);
  assert.equal(isPlayable(hd), true);
  assert.equal(isPlayable(null), false);
  assert.equal(isPlayable({ ...standard, scale: 12, width: 264, height: 204 }), false);
  assert.equal(isPlayable({ ...standard, durationMs: 1 }), false);
  assert.equal(isPlayable({ ...standard, frameCount: 11 }), false);
  assert.equal(isPlayable({ ...standard, strips: [{ frames: 7 }] }), false);
  assert.equal(isPlayable({ ...standard, strips: [{ frames: 7 }, { frames: 2 }] }), false);
  assert.equal(isPlayable({ ...standard, durationsMs: [0, ...standard.durationsMs.slice(1)], durationMs: 990 }), false);
});

test("strips load in the order they are played, from the one the wall clock is about to show", async () => {
  const { playOrder, heldFrame } = await import("./capeAnimation.ts");
  // hd: frames 0-2 in strip 0 (0..270 ms), 3-5 in strip 1 (270..725), 6-7 in strip 2 (725..905).
  assert.deepEqual(playOrder(hd, 0, 0), [0, 1, 2]);
  assert.deepEqual(playOrder(hd, 300, 0), [1, 2, 0]);
  assert.deepEqual(playOrder(hd, 800, 0), [2, 0, 1]);
  // With the lead: 600 + 250 = 850 is strip 2's.
  assert.deepEqual(playOrder(hd, 600), [2, 0, 1]);
  assert.deepEqual(playOrder(hd, 905 * 1000 + 300, 0), [1, 2, 0]);
  // Holding: the frame itself when it is in, else the latest one before it (wrapping), else -1.
  const inSet = (s: Set<number>) => (g: number) => s.has(g);
  assert.equal(heldFrame(8, 4, inSet(new Set([3, 4, 5]))), 4);
  assert.equal(heldFrame(8, 7, inSet(new Set([3, 4, 5]))), 5);
  assert.equal(heldFrame(8, 1, inSet(new Set([3, 4, 5]))), 5, "wraps back past frame 0");
  assert.equal(heldFrame(8, 1, inSet(new Set())), -1);
});

test("an HD cape plays the Store's 16 px copy on the stage, never a copy at 8, and strips are PNG or WebP", async () => {
  const { stagePreviewOf, stripType } = await import("./capeAnimation.ts");
  const copy = (scale: number): CapeAnimation => {
    const per = Math.floor(2048 / (17 * scale));
    const strips = Array.from({ length: Math.ceil(8 / per) }, (_, i) => ({ frames: Math.min(per, 8 - i * per) }));
    return { ...hd, scale, width: 22 * scale, height: 17 * scale, framesPerStrip: per, strips };
  };
  assert.equal(stagePreviewOf({ ...hd, preview: copy(16) })?.scale, 16);
  assert.equal(stagePreviewOf({ ...hd, preview: copy(8) }), null, "8 px is the cards' only (owner round 8)");
  assert.equal(stagePreviewOf(hd), null);
  assert.equal(stagePreviewOf({ ...standard, preview: copy(8) }), null, "a 16 px cape plays its own strips");
  assert.equal(stagePreviewOf({ ...hd, preview: { ...copy(16), frameCount: 7, durationsMs: hd.durationsMs.slice(0, 7), durationMs: 805, strips: [{ frames: 7 }] } }), null, "every frame or none");
  const bytes = (...b: (number | string)[]) => new Uint8Array(b.flatMap((x) => (typeof x === "string" ? [...x].map((c) => c.charCodeAt(0)) : [x]))).buffer;
  assert.equal(stripType(bytes("RIFF", 100, 0, 0, 0, "WEBPVP8L")), "image/webp");
  assert.equal(stripType(bytes(0x89, "PNG", 13, 10, 26, 10, "IHDR")), "image/png");
  assert.equal(stripType(bytes("RIFF")), "image/png");
});

test("bug 8: a preview plays an HD cape's full set once its 16 px copy would be magnified past one device pixel per texel", () => {
  // skinview3d's camera distance for a fov and zoom (SkinViewer.adjustCameraDistance).
  const distance = (fov: number, zoom: number) => 4.5 + 16.5 / Math.tan((fov / 360) * Math.PI) / zoom;
  // Home's character (fov 26, zoom 0.78), 560 CSS px tall: about 12.6 device px per texel at 1x, 15.8 at 1.25x, 25.2 at 2x.
  const home = (deviceHeight: number) => pixelsPerUnit(deviceHeight, 26, distance(26, 0.78));
  assert.ok(Math.abs(home(560) - 12.6) < 0.1, String(home(560)));
  assert.equal(wantsSharpSet(home(560)), false, "1x: the 16 px copy is drawn at its own size or smaller");
  assert.equal(wantsSharpSet(home(700)), false, "1.25x: still about one texel per device pixel");
  assert.equal(wantsSharpSet(home(1120)), true, "2x (or a taller window): magnified, the full set plays");
  // The Skins page (fov 30): its first zoom (0.62) draws a 600 px canvas at about 10.8; zoomed all the way in (1.3), 21.
  const skins = (zoom: number) => pixelsPerUnit(600, 30, distance(30, zoom));
  assert.equal(wantsSharpSet(skins(0.62)), false);
  assert.equal(wantsSharpSet(skins(1.3)), true);
  assert.equal(wantsSharpSet(16), false, "exactly one device pixel per texel");
  assert.equal(pixelsPerUnit(0, 30, 50), 0, "no canvas yet");
});
