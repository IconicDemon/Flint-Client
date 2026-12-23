import assert from "node:assert/strict";
import { test } from "node:test";
import { t } from "./i18n.ts";
import { playLine } from "./playLine.ts";
import { playStats, weeklyPlay } from "./playStats.ts";

const now = new Date(2026, 11, 20, 18, 0, 0).getTime() / 1000;
const HOUR = 3600;
const profile = { id: "a", name: "Minecraft 26.2", gameVersion: "26.2", createdAt: now - 90 * 86400, lastPlayed: now - 2 * HOUR, playSeconds: 15 * HOUR };

test("upgrade from 1.0.8: the old total is one earlier entry, counted in every total, never as sessions or weeks", () => {
  // What playstats.rs carries over on the first run of 1.0.9: the profile's stored total, no sessions yet.
  const sessions = [{ profileId: "a", started: 0, seconds: 15 * HOUR, earlier: true }];
  const stats = playStats(sessions, [profile], now);
  assert.equal(stats.totalSeconds, 15 * HOUR);
  assert.equal(stats.earlierSeconds, 15 * HOUR);
  assert.equal(stats.sessions, 0);
  assert.equal(stats.averageSession, 0);
  assert.equal(stats.daysPlayed, 0);
  assert.ok(stats.recent.every((d) => d.seconds === 0));
  assert.ok(weeklyPlay(sessions, now).every((w) => w.seconds === 0 && w.sessions === 0));
  assert.deepEqual(stats.byProfile.map((p) => [p.id, p.seconds, p.sessions]), [["a", 15 * HOUR, 0]]);
  assert.deepEqual(stats.byVersion.map((v) => [v.id, v.seconds]), [["26.2", 15 * HOUR]]);
  // The card reads the same 15 hours as the dialog.
  assert.equal(playLine(profile, t, sessions, false, now), "Played 2 hours ago · 15 hours in all");
});

test("a truly empty profile: nothing counted anywhere, and the stored total is never read", () => {
  const fresh = { ...profile, lastPlayed: null, playSeconds: 15 * HOUR };
  const stats = playStats([], [fresh], now);
  assert.equal(stats.totalSeconds, 0);
  assert.equal(stats.earlierSeconds, 0);
  assert.equal(stats.sessions, 0);
  assert.deepEqual(stats.byProfile, []);
  assert.equal(playLine(fresh, t, [], false, now), "Created Sep 21, 2026");
});

test("running: the card says Playing now with the same total, and no hours while the list is still loading", () => {
  const sessions = [
    { profileId: "a", started: 0, seconds: 15 * HOUR, earlier: true },
    { profileId: "a", started: now - 30 * 86400, seconds: 71 * HOUR },
  ];
  assert.equal(playLine(profile, t, sessions, true, now), "Playing now · 86 hours in all");
  assert.equal(playLine(profile, t, sessions, false, now), "Played 2 hours ago · 86 hours in all");
  assert.equal(playLine(profile, t, null, true, now), "Playing now");
  assert.equal(playLine(profile, t, null, false, now), "Played 2 hours ago");
});

test("a profile made today says how long ago, an older one its date", () => {
  const fresh = { id: "n", name: "New", createdAt: now - 3 * HOUR, lastPlayed: null };
  assert.equal(playLine(fresh, t, [], false, now), "Created 3 hours ago");
});
