// Run with `npm test`. The strip decode queue: a few at a time, the most recently wanted cape first.
import assert from "node:assert/strict";
import { test } from "node:test";
import { createDecodeQueue, createRecency } from "./decodeQueue.ts";

const tick = () => new Promise((r) => setTimeout(r, 0));

test("at most `slots` run at once, and the most recently wanted waits least", async () => {
  const queue = createDecodeQueue(2);
  const recency = createRecency();
  const order: string[] = [];
  const gates = new Map<string, () => void>();
  const job = (key: string) => {
    recency.touch(key);
    return queue.run(
      () => recency.of(key),
      () =>
        new Promise<void>((resolve) => {
          order.push(key);
          gates.set(key, resolve);
        }),
    );
  };
  const all = ["a", "b", "c", "d", "e"].map(job);
  await tick();
  assert.deepEqual(order, ["a", "b"]);
  assert.deepEqual(queue.size, { waiting: 3, running: 2 });
  // The pointer comes back to c: it goes before d and e.
  recency.touch("c");
  gates.get("a")!();
  await tick();
  await tick();
  assert.deepEqual(order, ["a", "b", "c"]);
  gates.get("b")!();
  await tick();
  await tick();
  assert.deepEqual(order, ["a", "b", "c", "e"]);
  for (const k of ["c", "e"]) gates.get(k)!();
  await tick();
  await tick();
  gates.get("d")!();
  await Promise.all(all);
  assert.deepEqual(order, ["a", "b", "c", "e", "d"]);
  assert.deepEqual(queue.size, { waiting: 0, running: 0 });
});

test("a failing task frees its slot and rejects", async () => {
  const queue = createDecodeQueue(1);
  await assert.rejects(queue.run(() => 0, () => Promise.reject(new Error("bad strip"))));
  await assert.rejects(
    queue.run(
      () => 0,
      () => {
        throw new Error("thrown");
      },
    ),
  );
  assert.equal(await queue.run(() => 0, () => Promise.resolve(7)), 7);
});
