import assert from "node:assert/strict";
import { test } from "node:test";
import { cleanDescription } from "./modDescription.ts";

// A made-up client name: the filter goes by wording, so no real name is needed (or kept anywhere).
test("sentences that send players to another client are dropped by their wording", () => {
  assert.equal(cleanDescription("A configurable zoom key. Works best with Acme Client."), "A configurable zoom key.");
  assert.equal(cleanDescription("Best with Acme Client! Smooth zoom for every version."), "Smooth zoom for every version.");
  assert.equal(cleanDescription("Made for Acme Client. Keeps the vanilla look."), "Keeps the vanilla look.");
  assert.equal(cleanDescription("A minimap. It works BEST WITH the Acme Client launcher? Yes."), "A minimap. Yes.");
  assert.equal(cleanDescription("Made for Acme Client 1.21.1 players. Faster chunks."), "Faster chunks.", "a version number doesn't split the sentence");
});

test("other descriptions are kept as they are", () => {
  assert.equal(cleanDescription("Modern rendering engine with big FPS gains."), "Modern rendering engine with big FPS gains.");
  assert.equal(cleanDescription("Supports 1.21.1 and 26.2. Works with Sodium."), "Supports 1.21.1 and 26.2. Works with Sodium.");
  assert.equal(cleanDescription("Handmade foreground textures."), "Handmade foreground textures.", "a word that only contains the phrase stays");
  assert.equal(cleanDescription("  Trimmed.  "), "Trimmed.");
});

test("nothing left, or nothing given, is an empty description", () => {
  assert.equal(cleanDescription("Works best with Acme Client"), "");
  assert.equal(cleanDescription(""), "");
  assert.equal(cleanDescription(null), "");
  assert.equal(cleanDescription(undefined), "");
});
