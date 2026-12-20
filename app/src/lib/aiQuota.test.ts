// Run with `npm test`.
import assert from "node:assert/strict";
import { test } from "node:test";
import { formatDuration, quotaCount, quotaFromError, quotaLabel, quotaNow, quotaReset } from "./aiQuota.ts";

test("the quota pill says what the server counted", () => {
  assert.equal(quotaLabel({ limit: 3, remaining: 3, resetInMs: null }), "3 searches remaining");
  assert.equal(quotaLabel({ limit: 3, remaining: 1, resetInMs: null }), "1 search left");
  // A window is running as soon as one search is used: the countdown shows with searches still left.
  assert.equal(quotaLabel({ limit: 3, remaining: 2, resetInMs: (11 * 60 + 24) * 60_000 }), "2 searches remaining · Resets in 11h 24m");
  assert.equal(quotaLabel({ limit: 3, remaining: 3, resetInMs: null }), "3 searches remaining");
  assert.equal(quotaLabel({ limit: 3, remaining: 0, resetInMs: (11 * 60 + 24) * 60_000 }), "Your searches reset in 11h 24m");
  assert.equal(quotaLabel({ limit: 3, remaining: 0, resetInMs: null }), "Your searches reset soon");
});

test("durations round up to the minute", () => {
  assert.equal(formatDuration(12 * 3600_000), "12h");
  assert.equal(formatDuration(59 * 60_000 + 1), "1h");
  assert.equal(formatDuration(5 * 60_000), "5m");
  assert.equal(formatDuration(30_000), "under a minute");
});

test("quota errors carry the server's countdown", () => {
  assert.deepEqual(quotaFromError('AI_QUOTA:{"limit":3,"remaining":0,"resetInMs":43200000}'), { limit: 3, remaining: 0, resetInMs: 43_200_000 });
  assert.deepEqual(quotaFromError("AI_QUOTA:not json"), {
    limit: 3,
    remaining: 0,
    resetInMs: null,
  });
  assert.equal(quotaFromError("AI_RATE_LIMIT"), null);
});

test("the meter: count and countdown, with the window's end giving every search back", () => {
  const q = { limit: 3, remaining: 2, resetInMs: 12 * 3600_000 };
  assert.equal(quotaCount(q), "2 of 3 left");
  assert.equal(quotaReset(q.resetInMs), "Resets in 12h");
  assert.equal(quotaReset(null), null, "nothing used: no window, no countdown");

  const later = quotaNow(q, 11 * 3600_000 + 36 * 60_000);
  assert.deepEqual({ remaining: later.remaining, msLeft: later.msLeft, due: later.due }, { remaining: 2, msLeft: 24 * 60_000, due: false });
  assert.equal(quotaReset(later.msLeft), "Resets in 24m");

  // The owner's report: 2/3 twelve hours later must read 3/3, and the server is asked again.
  const after = quotaNow(q, 12 * 3600_000);
  assert.deepEqual({ remaining: after.remaining, msLeft: after.msLeft, due: after.due }, { remaining: 3, msLeft: null, due: true });
  assert.equal(quotaCount(after), "3 of 3 left");
  const exhausted = quotaNow({ limit: 3, remaining: 0, resetInMs: 60_000 }, 61_000);
  assert.equal(exhausted.remaining, 3);

  const fresh = quotaNow({ limit: 3, remaining: 3, resetInMs: null }, 99 * 3600_000);
  assert.deepEqual({ remaining: fresh.remaining, msLeft: fresh.msLeft, due: fresh.due }, { remaining: 3, msLeft: null, due: false });
  assert.equal(quotaNow(q, -5).msLeft, 12 * 3600_000, "a clock that went backwards changes nothing");
});

test("answers from the 1.0.7 gateway (no reset time until the last search) still show sanely", () => {
  // If the app ships before the gateway: partly used comes with no reset time, and nothing is made up.
  const partly = quotaNow({ limit: 3, remaining: 2, resetInMs: null }, 13 * 3600_000);
  assert.deepEqual([quotaCount(partly), quotaReset(partly.msLeft), partly.due], ["2 of 3 left", null, false]);
  // Used up: the countdown runs, and at its end every search is back and the count is read again.
  const out = { limit: 3, remaining: 0, resetInMs: 43_200_000 };
  assert.equal(quotaReset(quotaNow(out, 6 * 3600_000).msLeft), "Resets in 6h");
  const ended = quotaNow(out, 12 * 3600_000);
  assert.deepEqual([quotaCount(ended), quotaReset(ended.msLeft), ended.due], ["3 of 3 left", null, true]);
  // An answer already at its end never shows "Resets in 0" or a stuck countdown: it is due, and read again.
  const odd = quotaNow({ limit: 3, remaining: 0, resetInMs: 0 }, 0);
  assert.deepEqual([quotaReset(odd.msLeft), odd.due], [null, true]);
});
