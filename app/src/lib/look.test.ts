import assert from "node:assert/strict";
import { test } from "node:test";
import { DEFAULT_LOOK, fontFace, LOOK_PARTS, lookAll, lookChoices, lookNow, lookSummary, normalizeLook, sameLook } from "./look.ts";

test("the parts are the ones the game reads, in the order Settings lists them", () => {
  assert.deepEqual([...LOOK_PARTS], ["rshift", "title", "background", "pause", "font", "logo", "toasts"]);
});

test("a missing or odd look is the New UI, part by part", () => {
  assert.deepEqual(normalizeLook(undefined), DEFAULT_LOOK);
  assert.deepEqual(normalizeLook(null), DEFAULT_LOOK);
  assert.deepEqual(normalizeLook("old"), DEFAULT_LOOK, "a bare string is not a look");
  assert.deepEqual(normalizeLook(["old"]), DEFAULT_LOOK);
  assert.deepEqual(normalizeLook({ rshift: "old", title: "OLD", pause: true, font: "old", extra: "old" }), {
    rshift: "old",
    title: "new",
    background: "new",
    pause: "new",
    font: "old",
    logo: "new",
    toasts: "new",
  });
  assert.ok(!("extra" in normalizeLook({ extra: "old" })), "unknown parts are dropped");
  assert.ok(!("cosmetics" in normalizeLook({ cosmetics: "old" })), "the in-game Cosmetics and Store stay New UI: never saved");
});

test("the title background alone can be Winter, and only while the event runs", () => {
  assert.equal(normalizeLook({ background: "winter" }).background, "winter", "kept as saved");
  for (const p of LOOK_PARTS.filter((p) => p !== "background")) assert.equal(normalizeLook({ [p]: "winter" })[p], "new", `${p} has no winter`);
  assert.deepEqual(lookChoices("background", true), ["new", "old", "winter"]);
  assert.deepEqual(lookChoices("background", false), ["new", "old"], "after the event the choice is gone");
  assert.deepEqual(lookChoices("rshift", true), ["new", "old"]);
  const winter = normalizeLook({ background: "winter", pause: "old" });
  assert.equal(lookNow(winter, true).background, "winter");
  assert.deepEqual(lookNow(winter, false), { ...DEFAULT_LOOK, pause: "old" }, "a saved winter counts as New UI after the event");
  assert.equal(lookSummary({ ...DEFAULT_LOOK, background: "winter" }), "new", "the winter background is part of the New UI");
  assert.ok(!sameLook(lookAll("new"), { ...DEFAULT_LOOK, background: "winter" }), "All New UI changes a winter background");
});

test("all New UI and all Old UI", () => {
  assert.deepEqual(lookAll("new"), DEFAULT_LOOK);
  for (const p of LOOK_PARTS) assert.equal(lookAll("old")[p], "old");
});

test("the row's summary and the staged-change check", () => {
  assert.equal(lookSummary(DEFAULT_LOOK), "new");
  assert.equal(lookSummary(lookAll("old")), "old");
  assert.equal(lookSummary({ ...DEFAULT_LOOK, background: "old" }), "mixed");
  assert.ok(sameLook(DEFAULT_LOOK, normalizeLook({})));
  assert.ok(!sameLook(DEFAULT_LOOK, { ...DEFAULT_LOOK, font: "old" }));
});

test("the Old UI font puts Sora where the New UI has Space Grotesk, and leaves the other fonts alone", () => {
  const old = { ...DEFAULT_LOOK, font: "old" as const };
  assert.equal(fontFace("grotesk", DEFAULT_LOOK), "grotesk");
  assert.equal(fontFace("grotesk", old), "sora");
  assert.equal(fontFace("default", old), "default");
  assert.equal(fontFace("minecraft", old), "minecraft");
  assert.equal(fontFace("grotesk", { ...lookAll("old"), font: "new" }), "grotesk", "only the Font part decides the font");
});
