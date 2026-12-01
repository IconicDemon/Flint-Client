import assert from "node:assert/strict";
import { test } from "node:test";
import { playStats } from "./playStats.ts";

/** Local noon `daysAgo` days before `now`'s day, so tests don't depend on the time zone. */
const now = new Date(2026, 10, 30, 18, 0, 0).getTime() / 1000;
const noon = (daysAgo: number) => new Date(2026, 10, 30 - daysAgo, 12, 0, 0).getTime() / 1000;

test("totals, sessions, streaks and the last days come from the sessions", () => {
  const sessions = [
    { profileId: "a", started: noon(10), seconds: 600 },
    { profileId: "a", started: noon(9), seconds: 1200 },
    { profileId: "b", started: noon(2), seconds: 3600 },
    { profileId: "b", started: noon(1), seconds: 1800 },
    { profileId: "a", started: noon(1) + 600, seconds: 600 },
    { profileId: "a", started: noon(0), seconds: 300 },
  ];
  const stats = playStats(sessions, [
    { id: "a", name: "Survival", playSeconds: 2700 },
    { id: "b", name: "PvP", playSeconds: 5400 },
    { id: "c", name: "Never", playSeconds: 0 },
  ], now, 14);
  assert.equal(stats.sessions, 6);
  assert.equal(stats.daysPlayed, 5);
  assert.equal(stats.streak, 3);
  assert.equal(stats.bestStreak, 3);
  assert.equal(stats.longestSession, 3600);
  assert.equal(stats.averageSession, Math.round(8100 / 6));
  assert.equal(stats.totalSeconds, 8100);
  assert.equal(stats.recent.length, 14);
  assert.equal(stats.recent[13].seconds, 300);
  assert.equal(stats.recent[12].seconds, 2400);
  assert.equal(stats.recent[0].seconds, 0);
  assert.deepEqual(stats.byProfile.map((p) => p.name), ["PvP", "Survival"]);
});

test("a streak still counts until today ends, and older play counts toward the total", () => {
  const stats = playStats([{ profileId: "a", started: noon(1), seconds: 600 }, { profileId: "a", started: noon(2), seconds: 600 }], [{ id: "a", name: "A", playSeconds: 90_000 }], now);
  assert.equal(stats.streak, 2);
  assert.equal(stats.totalSeconds, 90_000);
  const gap = playStats([{ profileId: "a", started: noon(3), seconds: 600 }], [], now);
  assert.equal(gap.streak, 0);
  assert.equal(gap.bestStreak, 1);
});

test("no sessions at all", () => {
  const stats = playStats([], [], now);
  assert.equal(stats.sessions, 0);
  assert.equal(stats.averageSession, 0);
  assert.equal(stats.streak, 0);
  assert.deepEqual(stats.byProfile, []);
});
