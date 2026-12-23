import assert from "node:assert/strict";
import { test } from "node:test";
import { SESSION_RETRIES, sessionStore } from "./playSessionsStore.ts";
import type { PlaySession } from "./playStats.ts";

/** A virtual clock: timers run in order when time is advanced, and every pending promise settles between them. */
function clock() {
  let now = 0;
  const timers: { at: number; run: () => void }[] = [];
  const flush = () => new Promise((r) => setImmediate(r));
  return {
    later: (run: () => void, ms: number) => void timers.push({ at: now + ms, run }),
    async advance(ms: number) {
      const end = now + ms;
      await flush();
      for (;;) {
        timers.sort((a, b) => a.at - b.at);
        const next = timers[0];
        if (!next || next.at > end) break;
        timers.shift();
        now = next.at;
        next.run();
        for (let i = 0; i < 5; i++) await flush();
      }
      now = end;
    },
    pending: () => timers.length,
  };
}

const one: PlaySession[] = [{ profileId: "a", started: 100, seconds: 600 }];

test("a list that can't be read is tried four times, then never again until Try again or a new key", async () => {
  const c = clock();
  let calls = 0;
  const store = sessionStore(() => (calls++, Promise.reject(new Error("locked"))), c.later);
  store.load("k1");
  await c.advance(15_000);
  assert.equal(calls, 1 + SESSION_RETRIES, "no tight loop after giving up");
  assert.equal(store.get().failed, true);
  assert.equal(store.get().sessions, null);
  // Later renders ask for the same key again: nothing happens.
  store.load("k1");
  await c.advance(60_000);
  assert.equal(calls, 4);
  assert.equal(c.pending(), 0);
  // Try again: one fresh round (four tries), then quiet again.
  store.retry();
  assert.equal(store.get().failed, false, "loading again, not an error");
  await c.advance(60_000);
  assert.equal(calls, 8);
  // A new key (a game closed): a fresh round too.
  store.load("k2");
  await c.advance(60_000);
  assert.equal(calls, 12);
});

test("a read that works on a retry shows the list, and a newer key loads after it", async () => {
  const c = clock();
  let calls = 0;
  const store = sessionStore(() => (++calls < 3 ? Promise.reject(new Error("busy")) : Promise.resolve(one)), c.later);
  store.load("k1");
  await c.advance(10_000);
  assert.equal(calls, 3);
  assert.deepEqual(store.get(), { sessions: one, failed: false, newer: false });
  store.load("k1");
  await c.advance(1_000);
  assert.equal(calls, 3, "the same key isn't loaded twice");
  store.load("k2");
  await c.advance(1_000);
  assert.equal(calls, 4);
});

test("a failure after a good load keeps the list shown", async () => {
  const c = clock();
  let ok = true;
  const store = sessionStore(() => (ok ? Promise.resolve(one) : Promise.reject(new Error("gone"))), c.later);
  store.load("k1");
  await c.advance(0);
  ok = false;
  store.load("k2");
  await c.advance(30_000);
  assert.deepEqual(store.get().sessions, one);
  assert.equal(store.get().failed, true);
});

test("a list from a newer Flint stops at once, says so, and waits for a new key", async () => {
  const c = clock();
  let calls = 0;
  const store = sessionStore(() => (calls++, Promise.reject(new Error("newer-flint: Your play sessions were saved by a newer Flint."))), c.later);
  store.load("k1");
  await c.advance(30_000);
  assert.equal(calls, 1, "no retries: it reads the same every time");
  assert.deepEqual(store.get(), { sessions: null, failed: true, newer: true });
  store.load("k1");
  await c.advance(30_000);
  assert.equal(calls, 1);
  store.load("k2");
  await c.advance(0);
  assert.equal(calls, 2);
  // A string error (what Tauri rejects with) is told apart the same way.
  const plain = sessionStore(() => Promise.reject("newer-flint: x"), c.later);
  plain.load("k");
  await c.advance(0);
  assert.equal(plain.get().newer, true);
});
