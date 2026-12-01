import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { hexToHsv, hsvToHex, normalizeHex, NAMED_TILES, tileColor, tileShades, tileStops } from "./color.ts";

test("hex colours are read in any of the usual spellings", () => {
  assert.equal(normalizeHex("#ABCDEF"), "#abcdef");
  assert.equal(normalizeHex("abc"), "#aabbcc");
  assert.equal(normalizeHex(" #f80 "), "#ff8800");
  assert.equal(normalizeHex("#abcd"), null);
  assert.equal(normalizeHex("orange"), null);
});

test("a colour survives the picker's hue, saturation and value", () => {
  for (const hex of ["#ff0000", "#00ff00", "#0000ff", "#ec7834", "#272a33", "#ffffff", "#000000", "#7f7f7f"]) {
    assert.equal(hsvToHex(hexToHsv(hex)!), hex);
  }
  assert.deepEqual(hexToHsv("#ff0000"), { h: 0, s: 1, v: 1 });
  assert.equal(hsvToHex({ h: 360, s: 1, v: 1 }), "#ff0000", "a full turn is red again");
});

test("a tile is lighter at the top and deeper at the bottom", () => {
  const [top, bottom] = tileShades("#808080");
  assert.ok(hexToHsv(top)!.v > 0.5 && hexToHsv(bottom)!.v < 0.5);
  assert.equal(tileColor("ember"), "#ec7834", "a named tile starts the picker at its colour");
  assert.equal(tileColor("#123456"), "#123456");
  assert.equal(tileColor("unknown"), "#ec7834");
});

test("a picked colour's tile has a lighter glow and a deeper pool, and every named tile the backend offers has a colour", () => {
  const s = tileStops("#4d87eb");
  const v = (h: string) => hexToHsv(h)!.v;
  assert.ok(v(s.hi) > v(s.a) && v(s.lo) < v(s.b), "glow over the light shade, pool under the deep one");
  assert.ok(Math.abs(hexToHsv(s.hi)!.h - hexToHsv("#4d87eb")!.h) < 30, "the glow keeps the colour's family");
  const grey = tileStops("#808080");
  assert.equal(hexToHsv(grey.lo)!.s, 0, "a grey stays grey");
  const rust = readFileSync(new URL("../../src-tauri/src/profileicon.rs", import.meta.url), "utf8");
  const colors = [...rust.match(/pub const COLORS: &\[&str\] = &\[([\s\S]*?)\];/)![1].matchAll(/"([^"]+)"/g)].map((m) => m[1]);
  assert.deepEqual(Object.keys(NAMED_TILES), colors);
  const css = readFileSync(new URL("../styles/profiles.css", import.meta.url), "utf8");
  for (const name of colors) assert.match(css, new RegExp(String.raw`\.tile-${name} \{\s*--tile-a: #[0-9a-f]{6};\s*--tile-b: #[0-9a-f]{6};\s*--tile-hi: #[0-9a-f]{6};\s*--tile-lo: #[0-9a-f]{6};`), name);
});
