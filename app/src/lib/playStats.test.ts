import assert from "node:assert/strict";
import { test } from "node:test";
import { playStats, profilePlay, weeklyPlay } from "./playStats.ts";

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

test("a streak still counts until today ends, and earlier play counts toward the total but not as a session", () => {
  const sessions = [{ profileId: "a", started: 0, seconds: 88_800, earlier: true }, { profileId: "a", started: noon(1), seconds: 600 }, { profileId: "a", started: noon(2), seconds: 600 }];
  const stats = playStats(sessions, [{ id: "a", name: "A", playSeconds: 1 }], now);
  assert.equal(stats.streak, 2);
  assert.equal(stats.totalSeconds, 90_000);
  assert.equal(stats.earlierSeconds, 88_800);
  assert.equal(stats.sessions, 2);
  assert.equal(stats.longestSession, 600);
  assert.equal(stats.averageSession, 600);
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

test("by version adds a version's profiles together; last played is the newest end or launch", () => {
  const sessions = [
    { profileId: "a", started: 0, seconds: 3800, earlier: true },
    { profileId: "a", started: noon(4), seconds: 1200 },
    { profileId: "b", started: noon(2), seconds: 600 },
    { profileId: "c", started: noon(1), seconds: 3600 },
  ];
  const stats = playStats(sessions, [
    { id: "a", name: "Survival", playSeconds: 5000, gameVersion: "1.21.11" },
    { id: "b", name: "Bedwars", playSeconds: 600, gameVersion: "1.21.11", lastPlayed: noon(0) },
    { id: "c", name: "Old PvP", playSeconds: 0, gameVersion: "1.8.9" },
  ], now);
  assert.deepEqual(stats.byVersion.map((v) => [v.name, v.seconds, v.sessions]), [["1.21.11", 5600, 2], ["1.8.9", 3600, 1]]);
  // The list is the only source: a profile's own stored total is never read.
  assert.equal(stats.byProfile.find((p) => p.id === "c")?.seconds, 3600);
  assert.equal(stats.byProfile.find((p) => p.id === "a")?.lastPlayed, noon(4) + 1200);
  assert.equal(stats.byVersion[0].lastPlayed, noon(0));
  assert.equal(stats.lastPlayed, noon(0));
  assert.equal(playStats([], [], now).lastPlayed, null);
});

test("play per week: 12 weeks from Monday, oldest first, this week last, sessions in the week they started", () => {
  const sessions = [
    { profileId: "a", started: noon(0), seconds: 600 },
    { profileId: "a", started: noon(0) + 900, seconds: 1500 },
    { profileId: "a", started: noon(3), seconds: 7200 },
    { profileId: "b", started: noon(7), seconds: 1800 },
    { profileId: "a", started: noon(400), seconds: 7200 },
    { profileId: "a", started: noon(1), seconds: 0 },
  ];
  // 30 November 2026 is a Monday.
  const weeks = weeklyPlay(sessions, now);
  assert.equal(weeks.length, 12);
  assert.ok(weeks.every((w) => new Date(w.start * 1000).getDay() === 1));
  assert.equal(new Date(weeks[11].start * 1000).getDate(), 30);
  assert.deepEqual(weeks[11], { start: weeks[11].start, seconds: 2100, sessions: 2 });
  // Friday 27 and Monday 23 November are both last week.
  assert.equal(weeks[10].seconds, 9000);
  assert.equal(weeks[10].sessions, 2);
  // Play older than the 12 weeks, and empty sessions, aren't counted.
  assert.equal(weeks.reduce((sum, w) => sum + w.seconds, 0), 11_100);
  // A week from Sunday moves the boundary.
  const sunday = weeklyPlay(sessions, now, 12, 0);
  assert.equal(new Date(sunday[11].start * 1000).getDay(), 0);
  assert.equal(sunday[11].seconds, 2100);
  assert.equal(sunday[10].seconds, 9000);
});

test("the profile card and the dialog read one number: profilePlay agrees with byProfile and the total (round 5 P0-2)", () => {
  const sessions = [
    { profileId: "a", started: 0, seconds: 4000, earlier: true },
    { profileId: "a", started: noon(3), seconds: 50_000 },
    { profileId: "a", started: noon(1), seconds: 40_000 },
    { profileId: "b", started: noon(2), seconds: 600 },
    { profileId: "gone", started: noon(2), seconds: 900 },
  ];
  const profiles = [
    { id: "a", name: "Minecraft 26.2", playSeconds: 54_000, gameVersion: "26.2", lastPlayed: noon(0) },
    { id: "b", name: "PvP", playSeconds: 7200, gameVersion: "26.2" },
  ];
  const stats = playStats(sessions, profiles, now);
  for (const p of profiles) {
    const row = stats.byProfile.find((r) => r.id === p.id)!;
    const card = profilePlay(p, sessions);
    assert.equal(card.seconds, row.seconds);
    assert.equal(card.sessions, row.sessions);
    assert.equal(card.lastPlayed, row.lastPlayed);
  }
  assert.equal(profilePlay(profiles[0], sessions).seconds, 94_000, "sessions and earlier play, never the stored total");
  assert.equal(profilePlay(profiles[0], sessions).sessions, 2, "earlier play is not a session");
  assert.equal(profilePlay(profiles[1], sessions).seconds, 600);
  assert.equal(stats.totalSeconds, 94_000 + 600 + 900, "the total is the listed profiles plus a deleted profile's play");
  assert.equal(stats.byVersion[0].seconds, 94_600);
  assert.equal(stats.byVersion[0].sessions, 3);
});
