import assert from "node:assert/strict";
import test from "node:test";
import { cached, forgetAll, remember, revalidate, subscribe } from "./storeCache.ts";

test("a kept answer shows at once; the same answer again tells nobody (no re-render)", () => {
  forgetAll();
  const seen: unknown[] = [];
  const off = subscribe("k", (v) => seen.push(v));
  remember("k", { a: 1 });
  remember("k", { a: 1 });
  remember("k", { a: 2 });
  off();
  assert.deepEqual(seen, [{ a: 1 }, { a: 2 }]);
  assert.deepEqual(cached("k"), { a: 2 });
});

test("one request at a time; a fresh answer isn't asked again; a failed refresh keeps the last answer", async () => {
  forgetAll();
  let calls = 0;
  const load = () => (calls++, Promise.resolve([1, 2]));
  await Promise.all([revalidate("x", load, { now: 0 }), revalidate("x", load, { now: 0 })]);
  assert.equal(calls, 1);
  await revalidate("x", load, { now: Date.now() });
  assert.equal(calls, 1, "fresh: not asked again");
  const kept = await revalidate("x", () => Promise.reject(new Error("offline")), { force: true });
  assert.deepEqual(kept, [1, 2]);
  await assert.rejects(revalidate("y", () => Promise.reject(new Error("offline"))));
});
