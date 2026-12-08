import assert from "node:assert/strict";
import { test } from "node:test";
import {
  DEFAULT_SEASON_CONFIG as D,
  celebratedYear,
  countdownText,
  decodeConfig,
  effectiveSeason,
  encodeConfig,
  msToNextMinute,
  newYearMidnight,
  newYearPhase,
  parseConfig,
  parsePreview,
  parseStamp,
  previewDate,
  seasonAt,
  seasonClock,
  seasonNear,
  tooManyDropped,
  videoPlan,
} from "./season.ts";

const at = (y: number, mo: number, d: number, h = 0, mi = 0, s = 0) => new Date(y, mo - 1, d, h, mi, s);

test("the built-in default is exactly the contract's JSON", () => {
  assert.equal(
    JSON.stringify(D),
    '{"v":1,"enabled":true,"windows":[{"id":"winter","from":"12-01T00:00","until":"01-15T10:00"},{"id":"christmas","from":"12-24T00:00","until":"12-27T00:00"},{"id":"newyear","from":"12-31T00:00","until":"01-02T00:00"}]}',
  );
});

test("windows on the local clock, wrapping over the year end, with priority", () => {
  assert.equal(seasonAt(at(2026, 11, 30, 23, 59, 59), D), "off");
  assert.equal(seasonAt(at(2026, 12, 1), D), "winter");
  assert.equal(seasonAt(at(2026, 12, 23, 23, 59), D), "winter");
  assert.equal(seasonAt(at(2026, 12, 24), D), "christmas");
  assert.equal(seasonAt(at(2026, 12, 25, 12), D), "christmas");
  assert.equal(seasonAt(at(2026, 12, 26, 23, 59, 59), D), "christmas");
  assert.equal(seasonAt(at(2026, 12, 27), D), "winter");
  assert.equal(seasonAt(at(2026, 12, 31), D), "newyear");
  assert.equal(seasonAt(at(2026, 12, 31, 23, 59, 59), D), "newyear");
  assert.equal(seasonAt(at(2027, 1, 1), D), "newyear");
  assert.equal(seasonAt(at(2027, 1, 2), D), "winter");
  assert.equal(seasonAt(at(2027, 1, 15, 9, 59, 59), D), "winter");
  assert.equal(seasonAt(at(2027, 1, 15, 10), D), "off", "Jan 15 10:00 AM: the old look is back, no update");
  assert.equal(seasonAt(at(2027, 7, 4), D), "off");
  assert.equal(seasonAt(at(2028, 2, 29), D), "off", "a leap day is just another day");
  assert.equal(seasonAt(at(2026, 12, 25), { ...D, enabled: false }), "off", "the kill switch");
});

test("configs are checked field by field", () => {
  assert.deepEqual(parseConfig(JSON.parse(JSON.stringify(D))), D);
  assert.deepEqual(parseConfig({ ...D, extra: 1 }), D, "unknown fields are dropped");
  assert.equal(parseConfig(null), null);
  assert.equal(parseConfig({ ...D, v: 2 }), null);
  assert.equal(parseConfig({ ...D, enabled: "yes" }), null);
  assert.equal(parseConfig({ ...D, windows: [{ id: "easter", from: "04-01T00:00", until: "04-02T00:00" }] }), null);
  assert.equal(parseConfig({ ...D, windows: [{ id: "winter", from: "02-30T00:00", until: "03-01T00:00" }] }), null);
  assert.equal(parseConfig({ ...D, windows: [{ id: "winter", from: "12-01T24:00", until: "01-01T00:00" }] }), null);
  assert.equal(parseConfig({ ...D, windows: [{ id: "winter", from: "12-01T00:00", until: "12-01T00:00" }] }), null);
  assert.deepEqual(parseConfig({ v: 1, enabled: false, windows: [] }), { v: 1, enabled: false, windows: [] });
  assert.equal(parseStamp("12-31T23:59:50"), null, "seconds are for previews only");
  assert.deepEqual(parseStamp("12-31T23:59:50", true), { month: 12, day: 31, hour: 23, minute: 59, second: 50 });
});

test("base64url round trip, no padding, URL-safe", () => {
  const text = encodeConfig(D);
  assert.match(text, /^[A-Za-z0-9_-]+$/);
  assert.deepEqual(decodeConfig(text), D);
  assert.equal(decodeConfig("not base64!"), null);
  assert.equal(Buffer.from(text, "base64url").toString("utf8"), JSON.stringify(D), "what Rust and Java decode");
});

test("previews: an id alone shows that look, a time moves on at real speed", () => {
  assert.equal(parsePreview(""), null);
  assert.equal(parsePreview("summer"), null);
  assert.equal(parsePreview("winter@13-01T00:00"), null);
  assert.deepEqual(parsePreview("off"), { id: "off", start: null });
  assert.equal(parsePreview("christmas")?.start?.day, 25);
  const p = parsePreview("newyear@12-31T23:59:50");
  assert.ok(p?.start);
  const clock = seasonClock(p, new Date());
  const year = previewDate(p.start, new Date()).getFullYear();
  assert.equal(clock().getFullYear(), year);
  assert.equal(clock().getDate(), 31);
  assert.equal(previewDate({ month: 1, day: 15, hour: 10, minute: 0, second: 0 }, at(2026, 12, 6)).getFullYear(), 2027);
  assert.equal(previewDate({ month: 12, day: 25, hour: 0, minute: 0, second: 0 }, at(2027, 1, 3)).getFullYear(), 2026);
  assert.equal(effectiveSeason(at(2026, 12, 25), D, { id: "off", start: null }), "off");
  assert.equal(effectiveSeason(at(2026, 12, 25), { ...D, enabled: false }, { id: "christmas", start: null }), "christmas", "QA sees it even with the kill switch");
});

test("New Year: the year is computed, the countdown counts to local midnight", () => {
  assert.equal(celebratedYear(at(2026, 12, 31, 23, 59, 50)), 2027);
  assert.equal(celebratedYear(at(2027, 1, 1, 0, 0, 10)), 2027);
  assert.equal(celebratedYear(at(2030, 12, 31)), 2031);
  assert.equal(newYearMidnight(at(2026, 12, 31, 23, 59, 50)).getTime() - at(2026, 12, 31, 23, 59, 50).getTime(), 10_000);
  assert.equal(newYearPhase(at(2026, 12, 31, 8)), "eve");
  assert.equal(newYearPhase(at(2027, 1, 1, 0, 0, 10)), "day");
  assert.equal(newYearPhase(at(2027, 1, 2)), null);
  assert.equal(countdownText(10_000), "0:10");
  assert.equal(countdownText(3_723_000), "1:02:03");
  assert.equal(countdownText(-5), "0:00");
});

test("the remote copy is asked for only near or inside a season", () => {
  assert.equal(seasonNear(at(2027, 6, 1), D), false);
  assert.equal(seasonNear(at(2026, 11, 27), D), true);
  assert.equal(seasonNear(at(2026, 12, 10), D), true);
  assert.equal(seasonNear(at(2027, 1, 20), D), false);
  assert.equal(seasonNear(at(2026, 12, 10), { ...D, enabled: false }), false);
});

test("timing, video variant and the lag guard", () => {
  assert.equal(msToNextMinute(at(2026, 12, 6, 18, 0, 59)), 1005);
  assert.deepEqual(videoPlan("windows", 1920, 1, false), { format: "mp4", size: "1080" });
  assert.deepEqual(videoPlan("macos", 1280, 2, false), { format: "mp4", size: "1080" });
  assert.deepEqual(videoPlan("windows", 1280, 1, false), { format: "mp4", size: "720" });
  assert.deepEqual(videoPlan("linux", 2560, 1, false), { format: "webm", size: "1080" });
  assert.deepEqual(videoPlan("windows", 2560, 1, true), { format: "mp4", size: "720" });
  assert.deepEqual(videoPlan("windows", 1920, 1, false, 1080, 4), { format: "mp4", size: "720" }, "2 MP on 4 cores");
  assert.deepEqual(videoPlan("windows", 1920, 1, false, 1080, 8), { format: "mp4", size: "1080" });
  assert.deepEqual(videoPlan("macos", 1280, 2, false, 800, 4), { format: "mp4", size: "720" }, "Retina 4 MP on 4 cores");
  assert.equal(tooManyDropped(20, 10), false, "too few frames to judge");
  assert.equal(tooManyDropped(150, 7), false);
  assert.equal(tooManyDropped(150, 9), true);
});
