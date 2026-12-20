// Run with `npm test` (Node's built-in test runner; no extra dependencies).
import assert from "node:assert/strict";
import { test } from "node:test";
import { iconSources, shownIcon } from "./projectIcon.ts";

const MODRINTH = "https://cdn.modrinth.com/data/w7ThoJFB/icon.webp";
const JAR = "http://flint-modicon.localhost/p1/zoomify.jar";

test("the Modrinth icon first, then the jar's own logo, each once", () => {
  assert.deepEqual(iconSources(MODRINTH, JAR), [MODRINTH, JAR]);
  assert.deepEqual(iconSources(null, JAR), [JAR]);
  assert.deepEqual(iconSources(JAR, JAR), [JAR]);
  assert.deepEqual(iconSources(undefined, null), []);
});

test("a dead Modrinth link shows the jar's logo; both dead show the symbol", () => {
  assert.equal(shownIcon(iconSources(MODRINTH, JAR), []), MODRINTH);
  assert.equal(shownIcon(iconSources(MODRINTH, JAR), [MODRINTH]), JAR);
  assert.equal(shownIcon(iconSources(MODRINTH, JAR), [MODRINTH, JAR]), undefined);
});

test("a Modrinth icon that arrives after the jar's logo failed is shown, not skipped", () => {
  // The row first shows a hand-added jar: no Modrinth icon yet, and the jar has no logo (its address fails).
  const failed = [JAR];
  assert.equal(shownIcon(iconSources(null, JAR), failed), undefined);
  // Modrinth then names the jar: its icon shows (counting failures by position skipped it and showed the symbol).
  assert.equal(shownIcon(iconSources(MODRINTH, JAR), failed), MODRINTH);
});
