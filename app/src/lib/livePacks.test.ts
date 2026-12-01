import assert from "node:assert/strict";
import { test } from "node:test";
import { IRIS_PROJECT, liveInstall, liveOutcome, removableWhileRunning } from "./livePacks.ts";

const item = (kind: "mod" | "resourcepack" | "shader" | "datapack", projectId = "AAAA1111") => ({ kind, projectId });

test("with the game closed an install is as before", () => {
  assert.deepEqual(liveInstall(false, [item("mod"), item("resourcepack")]), { state: "closed" });
  assert.deepEqual(liveInstall(false, []), { state: "closed" });
});

test("packs go into the running game; a mod goes in too and applies the next time the profile starts", () => {
  assert.deepEqual(liveInstall(true, [item("resourcepack")]), { state: "live", packs: 1, datapack: false, nextStart: null });
  assert.deepEqual(liveInstall(true, [item("shader"), item("resourcepack")]), { state: "live", packs: 2, datapack: false, nextStart: null });
  assert.deepEqual(liveInstall(true, [item("datapack")]), { state: "live", packs: 0, datapack: true, nextStart: null });
  assert.deepEqual(liveInstall(true, [item("mod")]), { state: "live", packs: 0, datapack: false, nextStart: "mods" });
  assert.deepEqual(liveInstall(true, [item("resourcepack"), item("mod")]), { state: "live", packs: 1, datapack: false, nextStart: "mods" });
});

test("a shader pack that brings Iris says the shader loader is what waits for the next start", () => {
  assert.deepEqual(liveInstall(true, [item("shader"), item("mod", IRIS_PROJECT)]), { state: "live", packs: 1, datapack: false, nextStart: "iris" });
  // Iris with another mod, or Iris alone, is just mods.
  assert.equal((liveInstall(true, [item("shader"), item("mod", IRIS_PROJECT), item("mod")]) as { nextStart: string }).nextStart, "mods");
  assert.equal((liveInstall(true, [item("mod", IRIS_PROJECT)]) as { nextStart: string }).nextStart, "mods");
});

test("a finished install with a mod says it applies at the next start", () => {
  assert.equal(liveOutcome({ installed: ["AppleSkin"], live: { enable: false, datapack: false, applies: true, restart: true } }), "nextStart");
  assert.equal(liveOutcome({ installed: ["A"], live: { enable: false, datapack: false, restart: false } }), "listed");
});

test("only mods are locked while the game runs", () => {
  assert.equal(removableWhileRunning("resourcepack"), true);
  assert.equal(removableWhileRunning("shader"), true);
  assert.equal(removableWhileRunning("datapack"), true);
  assert.equal(removableWhileRunning("mod"), false);
});

test("a finished job's live result picks its toast", () => {
  assert.equal(liveOutcome({ installed: ["A"], failed: [] }), null);
  assert.equal(liveOutcome(null), null);
  assert.equal(liveOutcome(undefined), null);
  assert.equal(liveOutcome({ installed: ["A"], live: { enable: true, datapack: false } }), "on");
  assert.equal(liveOutcome({ installed: ["A"], live: { enable: false, datapack: false } }), "listed");
  assert.equal(liveOutcome({ installed: ["A"], live: { enable: false, datapack: true } }), "datapack");
  assert.equal(liveOutcome({ installed: ["A", "B"], live: { enable: true, datapack: true } }), "on");
  // A game without Flint's runtime lists the pack but doesn't turn it on by itself.
  assert.equal(liveOutcome({ installed: ["A"], live: { enable: true, datapack: false, applies: false } }), "listed");
  assert.equal(liveOutcome({ installed: ["A"], live: { enable: true, datapack: false, applies: true } }), "on");
});
