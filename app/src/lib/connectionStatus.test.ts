import assert from "node:assert/strict";
import { test } from "node:test";
import { connectionNotice } from "./connectionStatus.ts";

test("no internet wins, then a lost sign-in, then unreachable sign-in services", () => {
  assert.deepEqual(connectionNotice(false, { state: "signedOut", username: "Steve" }), { kind: "offline" });
  assert.deepEqual(connectionNotice(true, { state: "signedOut", username: "Steve" }), { kind: "signedOut", username: "Steve" });
  assert.deepEqual(connectionNotice(true, { state: "unreachable", username: "Steve" }), { kind: "authDown" });
});

test("a working, unknown or missing sign-in shows nothing", () => {
  assert.equal(connectionNotice(true, { state: "ok", username: "Steve" }), null);
  assert.equal(connectionNotice(true, { state: "unknown" }), null);
  assert.equal(connectionNotice(true, { state: "none" }), null);
  assert.equal(connectionNotice(true, null), null);
});
