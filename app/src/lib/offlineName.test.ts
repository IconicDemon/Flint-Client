import assert from "node:assert/strict";
import { test } from "node:test";
import { offlineNameProblem } from "./offlineName.ts";
// The same rule as api.ts OFFLINE_NAME (api.ts itself is not loadable under node --test).
const OFFLINE_NAME = /^[A-Za-z0-9_]{3,16}$/;

test("a good name passes", () => {
  assert.equal(offlineNameProblem("Builder_Max", []), null);
  assert.equal(offlineNameProblem("abc", []), null);
  assert.equal(offlineNameProblem("a".repeat(16), []), null);
});

test("bad characters are told apart from a bad length", () => {
  assert.equal(offlineNameProblem("Max-Builder!", []), "chars");
  assert.equal(offlineNameProblem("ab", []), "length");
  assert.equal(offlineNameProblem("a".repeat(17), []), "length");
  assert.equal(offlineNameProblem("", []), "length");
});

test("a name Flint already has is taken, whatever its case", () => {
  assert.equal(offlineNameProblem("iconicdemon", ["IconicDemon"]), "taken");
});

test("agrees with the backend's rule", () => {
  for (const name of ["Builder_Max", "ab", "x".repeat(17), "Max-Builder!", "Steve"]) {
    assert.equal(offlineNameProblem(name, []) === null, OFFLINE_NAME.test(name), name);
  }
});
