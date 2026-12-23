import assert from "node:assert/strict";
import { test } from "node:test";
import { CODE_LENGTH, codeChars, codeOf, expiresText, fillCode } from "./storeCode.ts";
import { normalizeStoreCode } from "./storeSync.ts";

const empty = () => Array.from({ length: CODE_LENGTH }, () => "");

test("pasting a whole code fills every box, however it is written", () => {
  for (const pasted of ["ABCD-1234", "abcd1234", " ab cd - 12 34 ", "ABCD 1234\n"]) {
    const { boxes, focus } = fillCode(empty(), 3, pasted);
    assert.equal(codeOf(boxes), "ABCD-1234", pasted);
    assert.equal(focus, CODE_LENGTH - 1);
  }
});

test("typing fills one box and moves on; letters the Store never uses read as digits", () => {
  let state = fillCode(empty(), 0, "g");
  assert.deepEqual([state.boxes[0], state.focus], ["G", 1]);
  state = fillCode(state.boxes, 1, "o");
  assert.equal(state.boxes[1], "0");
  state = fillCode(state.boxes, 2, "l");
  assert.equal(state.boxes[2], "1");
  assert.equal(codeOf(state.boxes), null);
});

test("characters outside the code alphabet are dropped", () => {
  assert.deepEqual(codeChars("u!?"), []);
  assert.deepEqual(fillCode(empty(), 2, "u").boxes, empty());
});

test("a part of a code fills from the box it was put in", () => {
  const { boxes, focus } = fillCode(empty(), 4, "123");
  assert.deepEqual(boxes, ["", "", "", "", "1", "2", "3", ""]);
  assert.equal(focus, 7);
});

test("the boxes agree with the Store's own code rule", () => {
  for (const code of ["GXV9-MC1G", "0000-ZZZZ", "abcd efgh"]) {
    assert.equal(codeOf(fillCode(empty(), 0, code).boxes), normalizeStoreCode(code));
  }
});

test("time left as m:ss", () => {
  assert.equal(expiresText(552_000), "9:12");
  assert.equal(expiresText(600_000), "10:00");
  assert.equal(expiresText(-5), "0:00");
  assert.equal(expiresText(1), "0:01");
});
