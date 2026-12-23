import assert from "node:assert/strict";
import { test } from "node:test";
import { historyPreview, meritHistory, rowTotal } from "./meritHistory.ts";

const at = (month: number, day: number, hour = 12) => new Date(2026, month, day, hour, 0, 0).toISOString();
const daily = (month: number, day: number, d = 5) => ({ delta: d, balanceAfter: null, reason: "daily_reward", createdAt: at(month, day) });

test("empty or missing history: no months", () => {
  assert.deepEqual(meritHistory([]), []);
  assert.deepEqual(meritHistory(null), []);
});

test("months newest first, each with its total", () => {
  const months = meritHistory([daily(10, 3), { delta: 550, balanceAfter: 560, reason: "purchase", createdAt: at(10, 6) }, daily(11, 1), daily(11, 2, 10)]);
  assert.deepEqual(
    months.map((m) => [m.start?.getMonth(), m.total]),
    [
      [11, 15],
      [10, 555],
    ],
  );
});

test("daily rewards next to each other fold into one line; a lone one stays a row", () => {
  const ledger = [daily(11, 20), daily(11, 19), daily(11, 18), { delta: -250, balanceAfter: 0, reason: "spend", createdAt: at(11, 10) }, daily(11, 5)];
  const [dec] = meritHistory(ledger);
  assert.deepEqual(
    dec.rows.map((r) => r.kind),
    ["daily", "entry", "entry"],
  );
  const run = dec.rows[0];
  assert.equal(run.kind, "daily");
  if (run.kind === "daily") {
    assert.equal(run.entries.length, 3);
    assert.equal(run.total, 15);
    assert.equal(run.from, at(11, 18));
    assert.equal(run.to, at(11, 20));
  }
  assert.equal(rowTotal(dec.rows[1]), -250);
});

test("a month boundary splits a run of daily rewards", () => {
  const months = meritHistory([daily(11, 2), daily(11, 1), daily(10, 30), daily(10, 29)]);
  assert.equal(months.length, 2);
  assert.ok(months.every((m) => m.rows.length === 1 && m.rows[0].kind === "daily"));
});

test("order in the ledger doesn't matter; undated movements come last", () => {
  const months = meritHistory([{ delta: 1, balanceAfter: null, reason: "adjustment", createdAt: null }, daily(11, 1), daily(11, 3)]);
  assert.equal(months[0].rows[0].kind, "daily");
  assert.equal(months[months.length - 1].start, null);
});

test("the preview is the newest movements, one line each", () => {
  const rows = historyPreview([daily(11, 20), daily(11, 19), { delta: 550, balanceAfter: null, reason: "purchase", createdAt: at(11, 1) }, daily(10, 2), daily(10, 1)], 3);
  assert.deepEqual(
    rows.map((r) => (r.kind === "entry" ? r.entry.reason : r.kind)),
    ["daily_reward", "daily_reward", "purchase"],
  );
  assert.equal(new Set(rows.map((r) => r.key)).size, 3);
});
