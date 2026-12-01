import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { GLYPH_GROUPS, GLYPHS } from "./glyphs.ts";

test("the drawn icons the picker offers are the ones the backend accepts, each once", () => {
  const rust = readFileSync(new URL("../../src-tauri/src/profileicon.rs", import.meta.url), "utf8");
  const list = rust.match(/pub const GLYPHS: &\[&str\] = &\[([\s\S]*?)\];/);
  assert.ok(list, "GLYPHS in profileicon.rs");
  const accepted = [...list[1].matchAll(/"([^"]+)"/g)].map((m) => m[1]);
  const offered = GLYPH_GROUPS.flatMap((g) => g.icons);
  assert.deepEqual(offered, accepted);
  assert.equal(new Set(offered).size, offered.length);
  assert.ok(offered.length >= 60);
  for (const name of offered) assert.ok(GLYPHS[name], `${name} has a drawing`);
});

test("the drawings are plain shapes: no scripts, links or styles", () => {
  for (const [name, markup] of Object.entries(GLYPHS)) {
    assert.match(markup, /^(<(path|circle|rect|line|polyline|polygon|ellipse)\b[^<>]*\/>)+$/, name);
    assert.doesNotMatch(markup, /script|href|on\w+=|style=/i, name);
  }
});
