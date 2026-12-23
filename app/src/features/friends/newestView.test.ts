// Run with `npm test`. When the newest message in a chat counts as seen (read receipts, the jump to the newest message).
import assert from "node:assert/strict";
import { test } from "node:test";
import { newestInView } from "./newestView.ts";

// The 940x560 window with the jump shown: a 198 px list.
const view = { top: 0, bottom: 198 };

test("a picture taller than the list counts as seen once the list is at its end", () => {
  // 260 px picture message, list scrolled to the bottom: its top is above the view.
  assert.deepEqual(newestInView({ top: -72, bottom: 188 }, view, 0), { inView: true, out: false });
});

test("a picture taller than the list counts as seen when its bottom edge is in view", () => {
  // "Seen by" and the list padding still below it: not quite at the end.
  assert.equal(newestInView({ top: -80, bottom: 180 }, view, 24).inView, true);
});

test("a tall picture whose bottom is still below the view is not seen", () => {
  const at = newestInView({ top: 28, bottom: 288 }, view, 100);
  assert.equal(at.inView, false);
  assert.equal(at.out, false);
});

test("a short message cut by the top of the list is not seen, one wholly in view is", () => {
  assert.equal(newestInView({ top: -20, bottom: 20 }, view, 30).inView, false);
  assert.equal(newestInView({ top: 140, bottom: 180 }, view, 20).inView, true);
});

test("a newest message wholly below the view is out of view (the jump shows)", () => {
  assert.deepEqual(newestInView({ top: 400, bottom: 440 }, view, 260), { inView: false, out: true });
});

test("no messages: nothing to wait for", () => {
  assert.deepEqual(newestInView(null, view, 0), { inView: true, out: false });
});
