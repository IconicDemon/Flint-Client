import assert from "node:assert/strict";
import { test } from "node:test";
import { flintInGame, profileWantsFlint } from "./flintInGame.ts";

test("a profile has Flint in the game unless it was set to launcher only", () => {
  assert.equal(flintInGame({ loader: "fabric" }, true), "on", "profiles saved before the choice existed");
  assert.equal(flintInGame({ loader: "fabric", flintInGame: null }, true), "on");
  assert.equal(flintInGame({ loader: "fabric", flintInGame: true }, true), "on");
  assert.equal(flintInGame({ loader: "fabric", flintInGame: false }, true), "off");
});

test("Settings still turns Flint off everywhere, and vanilla profiles have no choice", () => {
  assert.equal(flintInGame({ loader: "fabric" }, false), "allOff");
  assert.equal(flintInGame({ loader: "fabric", flintInGame: false }, false), "allOff");
  assert.equal(flintInGame({ loader: "vanilla" }, true), "none");
  assert.equal(flintInGame({ loader: "vanilla", flintInGame: false }, true), "none");
});

test("only an explicit off counts as off", () => {
  assert.equal(profileWantsFlint({}), true);
  assert.equal(profileWantsFlint({ flintInGame: undefined }), true);
  assert.equal(profileWantsFlint({ flintInGame: null }), true);
  assert.equal(profileWantsFlint({ flintInGame: false }), false);
});
