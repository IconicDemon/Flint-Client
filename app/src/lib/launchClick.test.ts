import assert from "node:assert/strict";
import { test } from "node:test";
import { actionFor, DOUBLE_CLICK_MS, mayPause, type LaunchAction } from "./launchClick.ts";

const launch: LaunchAction = { kind: "launch", seq: 3, profileId: "a", at: 1000 };

test("an action belongs only to the profile it was started on", () => {
  assert.equal(actionFor(launch, "a"), launch);
  assert.equal(actionFor(launch, "b"), null);
  assert.equal(actionFor(null, "a"), null);
  assert.equal(actionFor(launch, undefined), null);
});

test("a double-click on Play does not pause the launch it started", () => {
  assert.equal(mayPause("checking", launch, launch.at + 200), false);
  // A launch stuck checking can still be stopped with a later click.
  assert.equal(mayPause("checking", launch, launch.at + DOUBLE_CLICK_MS + 1), true);
  // A real download shows "Pause" and pauses at once.
  assert.equal(mayPause("downloading", launch, launch.at + 200), true);
});

test("pausing needs a check or download", () => {
  assert.equal(mayPause("ready", null, 0), false);
  assert.equal(mayPause("launching", launch, 0), false);
  assert.equal(mayPause("checking", null, 0), true);
  assert.equal(mayPause("checking", { ...launch, kind: "install" }, launch.at + 1), true);
});
