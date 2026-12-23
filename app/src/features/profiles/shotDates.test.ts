import assert from "node:assert/strict";
import { test } from "node:test";
import { byDay, dayLabel, takenAt, whenText } from "./shotDates.ts";

test("a screenshot's time comes from Minecraft's file name, else from the file", () => {
  assert.deepEqual(takenAt({ taken: "2026-12-20T16:40:05", modified: 0 }), new Date(2026, 11, 20, 16, 40, 5));
  assert.deepEqual(takenAt({ taken: null, modified: 1_800_000_000 }), new Date(1_800_000_000 * 1000));
  assert.deepEqual(takenAt({ taken: "not a date", modified: 1_800_000_000 }), new Date(1_800_000_000 * 1000));
  assert.deepEqual(takenAt({ modified: 1_800_000_000 }), new Date(1_800_000_000 * 1000));
});

test("times read in 12-hour form, as the owner writes them", () => {
  assert.equal(whenText(new Date(2026, 11, 20, 16, 40)), "Dec 20, 2026 · 4:40 PM");
  assert.equal(whenText(new Date(2026, 11, 20, 0, 5)), "Dec 20, 2026 · 12:05 AM");
});

test("shots group under Today, Yesterday and their day, newest first", () => {
  const now = new Date(2026, 11, 20, 18, 0);
  assert.equal(dayLabel(new Date(2026, 11, 20, 1, 0), now), "Today");
  assert.equal(dayLabel(new Date(2026, 11, 19, 23, 59), now), "Yesterday");
  assert.equal(dayLabel(new Date(2026, 11, 18, 9, 0), now), "Dec 18");
  assert.equal(dayLabel(new Date(2025, 11, 18, 9, 0), now), "Dec 18, 2025");
  // Yesterday across a month's start.
  assert.equal(dayLabel(new Date(2026, 10, 30, 22, 0), new Date(2026, 11, 1, 8, 0)), "Yesterday");
  const shots = [new Date(2026, 11, 18, 9), new Date(2026, 11, 20, 9), new Date(2026, 11, 20, 17), new Date(2026, 11, 19, 12)];
  const groups = byDay(shots, (d) => d, now);
  assert.deepEqual(groups.map((g) => g.label), ["Today", "Yesterday", "Dec 18"]);
  assert.deepEqual(groups[0].items, [new Date(2026, 11, 20, 17), new Date(2026, 11, 20, 9)]);
});
