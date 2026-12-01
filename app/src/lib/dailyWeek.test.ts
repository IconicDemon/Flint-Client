import assert from "node:assert/strict";
import { test } from "node:test";
import { dailyWeek, waitText } from "./dailyWeek.ts";

const now = new Date(2026, 10, 14, 21, 0, 0);
const at = (daysBack: number, hour = 12) => new Date(2026, 10, 14 - daysBack, hour, 0, 0).toISOString();
const claim = (daysBack: number, delta: number, hour = 12) => ({ delta, balanceAfter: null, reason: "daily_reward", createdAt: at(daysBack, hour) });

test("nothing claimed: day 1 waits today, no streak", () => {
  const w = dailyWeek([], now);
  assert.equal(w.streak, 0);
  assert.equal(w.best, 0);
  assert.equal(w.today, false);
  assert.deepEqual(w.days.map((d) => d.state), ["today", "future", "future", "future", "future", "future", "future"]);
  assert.equal(w.days[6].bonus, true);
  assert.equal(w.nextAt, null);
});

test("three days up to yesterday: days 1-3 claimed with what they gave, day 4 waits", () => {
  const w = dailyWeek([claim(1, 10), claim(2, 5), claim(3, 5), { delta: -200, balanceAfter: null, reason: "spend", createdAt: at(1) }], now);
  assert.equal(w.streak, 3);
  assert.deepEqual(w.days.map((d) => d.state), ["claimed", "claimed", "claimed", "today", "future", "future", "future"]);
  assert.deepEqual(w.days.map((d) => d.amount), [5, 5, 10, null, null, null, null]);
});

test("collected today: the next day is next, and the next reward opens 24 hours after the claim", () => {
  const w = dailyWeek([claim(0, 15, 9), claim(1, 10), claim(2, 5), claim(3, 5)], now);
  assert.equal(w.today, true);
  assert.equal(w.todayAmount, 15);
  assert.deepEqual(w.days.map((d) => d.state), ["claimed", "claimed", "claimed", "claimed", "next", "future", "future"]);
  assert.equal(w.nextAt, new Date(2026, 10, 15, 9, 0, 0).getTime());
});

test("a week done: the next week starts at day 1; the best streak survives a gap", () => {
  const ledger = [0, 1, 2, 3, 4, 5, 6].map((n) => claim(n + 1, 5));
  const w = dailyWeek(ledger, now);
  assert.equal(w.streak, 7);
  assert.equal(w.days[0].state, "today");
  const gap = dailyWeek([claim(1, 5), claim(5, 5), claim(6, 5), claim(7, 5), claim(8, 5)], now);
  assert.equal(gap.streak, 1);
  assert.equal(gap.best, 4);
});

test("wait text", () => {
  assert.deepEqual(waitText(5 * 3_600_000 + 12 * 60_000), { hours: 5, minutes: 12 });
  assert.deepEqual(waitText(30_000), { hours: 0, minutes: 1 });
});
