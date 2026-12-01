import assert from "node:assert/strict";
import test from "node:test";
import { cached, forgetAll, hydrate, remember, revalidate } from "./storeCache.ts";
import { keep, keptViews, loadKept } from "./storeKept.ts";

function fakeStorage(quota = Infinity) {
  const data = new Map<string, string>();
  (globalThis as { localStorage?: unknown }).localStorage = {
    getItem: (k: string) => data.get(k) ?? null,
    setItem: (k: string, v: string) => {
      if (v.length > quota) throw new Error("QuotaExceededError");
      data.set(k, v);
    },
    removeItem: (k: string) => void data.delete(k),
  };
  return data;
}

test("an answer kept in one run is there in the next; a full or missing storage only means nothing kept", () => {
  const data = fakeStorage();
  keep("shop", { items: [1, 2] });
  assert.deepEqual(loadKept("shop"), { items: [1, 2] });
  keep("shop", undefined);
  assert.equal(loadKept("shop"), undefined);
  data.set("flint.store.kept.v1:bad", "{not json");
  assert.equal(loadKept("bad"), undefined);
  fakeStorage(10);
  keep("big", { text: "far more than ten characters" });
  assert.equal(loadKept("big"), undefined);
  delete (globalThis as { localStorage?: unknown }).localStorage;
  keep("none", 1);
  assert.equal(loadKept("none"), undefined);
});

test("a kept view shows at once in the next run but is never this run's answer until one comes", () => {
  fakeStorage();
  keptViews<{ v: number }>("view").set("ABC", { v: 3 });
  const next = keptViews<{ v: number }>("view");
  assert.ok(next.has("ABC"));
  assert.deepEqual(next.get("ABC"), { v: 3 });
  assert.equal(next.ofThisRun("ABC"), false);
  next.set("ABC", { v: 4 });
  assert.equal(next.ofThisRun("ABC"), true);
  next.delete("ABC");
  assert.equal(keptViews("view").has("ABC"), false, "a signed-out account's view is forgotten for later runs too");
});

test("a hydrated answer shows at once but is asked for again; it never replaces this run's answer", async () => {
  forgetAll();
  hydrate("k", { old: true });
  assert.deepEqual(cached("k"), { old: true });
  let asked = 0;
  await revalidate("k", async () => (asked++, { fresh: true }));
  assert.equal(asked, 1, "a kept answer is never fresh");
  assert.deepEqual(cached("k"), { fresh: true });
  hydrate("k", { old: true });
  assert.deepEqual(cached("k"), { fresh: true });
  remember("k", { fresh: 2 });
  assert.deepEqual(cached("k"), { fresh: 2 });
});
