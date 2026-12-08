// Run with `npm test`.
import assert from "node:assert/strict";
import { test } from "node:test";
import { relaunchAfter } from "./repairRelaunch.ts";

const fix = { kind: "files" as const, name: "Game files" };

test("Fix-it starts the game again only when it fixed something and nothing is left", () => {
  assert.equal(relaunchAfter({ fixed: [fix], remaining: [] }), true);
  // Something it couldn't fix (a graphics driver, a file in use): the card says so; no launch that would fail the same way.
  assert.equal(relaunchAfter({ fixed: [fix], remaining: ["The graphics driver crashed"] }), false);
  // Nothing found: no relaunch loop.
  assert.equal(relaunchAfter({ fixed: [], remaining: [] }), false);
  assert.equal(relaunchAfter(null), false);
});
