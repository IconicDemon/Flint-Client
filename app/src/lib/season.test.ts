import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { join, relative } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import {
  DEFAULT_SEASON_CONFIG as D,
  celebratedYear,
  countdownText,
  decodeConfig,
  effectiveSeason,
  gameLoading,
  gameWindowUp,
  encodeConfig,
  inWindow,
  msToNextMinute,
  newYearMidnight,
  newYearPhase,
  parseConfig,
  parsePreview,
  seasonUntilMs,
  withLiveSeason,
  parseStamp,
  previewDate,
  seasonAt,
  seasonClock,
  seasonNear,
  seasonTagLive,
  snowMask,
  tooManyDropped,
  videoPlan,
} from "./season.ts";

const at = (y: number, mo: number, d: number, h = 0, mi = 0, s = 0) => new Date(y, mo - 1, d, h, mi, s);

test("the built-in default is exactly the contract's JSON", () => {
  assert.equal(
    JSON.stringify(D),
    '{"v":1,"enabled":true,"windows":[{"id":"winter","from":"12-01T00:00","until":"01-02T00:00"},{"id":"christmas","from":"12-24T00:00","until":"12-27T00:00"},{"id":"newyear","from":"12-31T00:00","until":"01-02T00:00"}]}',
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
  assert.equal(seasonAt(at(2027, 1, 1, 23, 59, 59), D), "newyear");
  assert.equal(seasonAt(at(2027, 1, 2), D), "off", "Jan 2 00:00: every winter look is gone by itself, no update");
  assert.equal(seasonAt(at(2027, 1, 15, 10), D), "off");
  assert.equal(seasonAt(at(2027, 7, 4), D), "off");
  assert.equal(seasonAt(at(2028, 2, 29), D), "off", "a leap day is just another day");
  assert.equal(seasonAt(at(2026, 12, 25), { ...D, enabled: false }), "off", "the kill switch");
});

test("winter ends with January 1 (owner, 12-20): on through Jan 1 23:59, off from Jan 2 00:00", () => {
  const winter = D.windows.find((w) => w.id === "winter")!;
  assert.equal(winter.until, "01-02T00:00");
  assert.equal(inWindow(at(2026, 12, 31, 23, 59), winter), true);
  assert.equal(inWindow(at(2027, 1, 1, 23, 59), winter), true);
  assert.equal(inWindow(at(2027, 1, 2, 0, 0), winter), false);
  assert.notEqual(seasonAt(at(2026, 12, 31, 23, 59), D), "off");
  assert.notEqual(seasonAt(at(2027, 1, 1, 23, 59), D), "off");
  assert.equal(seasonAt(at(2027, 1, 2, 0, 0), D), "off");
  assert.equal(seasonAt(at(2027, 1, 10, 12), D), "off");
});

test("a Store item's season label ends with its season; the item stays", () => {
  const winter = { seasonLabel: "Winter 2026" };
  assert.equal(seasonTagLive(winter, at(2026, 12, 31, 23, 59)), true);
  assert.equal(seasonTagLive(winter, at(2027, 1, 1, 23, 59)), true);
  assert.equal(seasonTagLive(winter, at(2027, 1, 2, 0, 0)), false, "no season_until: gone with the player's winter dates");
  assert.equal(seasonTagLive({ seasonLabel: "Christmas" }, at(2027, 3, 1)), false);
  assert.equal(seasonTagLive(winter, at(2027, 1, 2), { ...D, enabled: false }), false, "the kill switch doesn't bring a label back");
  assert.equal(seasonTagLive(winter, at(2026, 12, 10), { ...D, enabled: false }), true, "labels follow the dates, not the look");
  assert.equal(seasonTagLive({ seasonLabel: "Halloween 2026" }, at(2027, 3, 1)), true, "another label is the Store's to end");
  assert.equal(seasonTagLive({ seasonLabel: null }, at(2027, 3, 1)), true);
  // season_until decides when the Store sends it, either way.
  const until = { seasonLabel: "Winter 2026", seasonUntil: "2027-01-05T00:00:00Z" };
  assert.equal(seasonTagLive(until, new Date(Date.parse("2027-01-04T23:59:59Z"))), true);
  assert.equal(seasonTagLive(until, new Date(Date.parse("2027-01-05T00:00:00Z"))), false);
  assert.equal(seasonTagLive({ seasonLabel: "Spring", seasonUntil: "2027-04-01T00:00:00Z" }, new Date(Date.parse("2027-04-02T00:00:00Z"))), false);
  assert.equal(seasonTagLive({ seasonLabel: "Winter 2026", seasonUntil: "soon" }, at(2026, 12, 10)), true, "not a date: as if missing");
});

test("season_until with no zone is the player's local wall clock, exclusive (Store contract 12-21)", () => {
  assert.equal(seasonUntilMs("2027-01-02T00:00:00"), at(2027, 1, 2).getTime());
  assert.equal(seasonUntilMs("2027-01-02T16:30"), at(2027, 1, 2, 16, 30).getTime());
  assert.equal(seasonUntilMs("2027-01-02T00:00:00Z"), Date.parse("2027-01-02T00:00:00Z"), "a zone: that instant");
  assert.ok(Number.isNaN(seasonUntilMs("2027-13-02T00:00:00")));
  assert.ok(Number.isNaN(seasonUntilMs("soon")));
  const local = { seasonLabel: "Winter 2026", seasonUntil: "2027-01-02T00:00:00" };
  assert.equal(seasonTagLive(local, at(2027, 1, 1, 23, 59, 59)), true);
  assert.equal(seasonTagLive(local, at(2027, 1, 2, 0, 0, 0)), false, "gone from the end itself");
  const shop = { name: "Frost Cape", seasonal: true, seasonLabel: "Winter 2026", seasonUntil: "2027-01-02T00:00:00", limited: true };
  const before = withLiveSeason(shop, at(2027, 1, 1, 12));
  assert.equal(before, shop, "in season: untouched");
  const after = withLiveSeason(shop, at(2027, 1, 2, 0, 0, 1));
  assert.equal(after.seasonal, false);
  assert.equal(after.seasonLabel, null);
  assert.equal(after.name, "Frost Cape");
  assert.equal(after.limited, true, "the rest of the item stays");
  const noEnd = { seasonal: true, seasonLabel: "Halloween 2026", seasonUntil: null };
  assert.equal(withLiveSeason(noEnd, at(2027, 3, 1)), noEnd, "missing key: no end");
  const plain = { seasonal: false, seasonLabel: null };
  assert.equal(withLiveSeason(plain, at(2027, 3, 1)), plain);
});

test("Home's snow is cut out of every UI box (audit G10)", () => {
  const svg = (m: string) => decodeURIComponent(m.slice("url(\"data:image/svg+xml,".length, -2));
  const full = svg(snowMask(1560, 940, []));
  assert.match(full, /width="1560" height="940"/);
  assert.doesNotMatch(full, /<g fill="#000"><rect/, "no UI, no hole");
  const cut = svg(snowMask(1560, 940, [{ x: 72, y: 330, w: 300, h: 60 }, { x: 1180, y: 60, w: 340, h: 200 }], 10));
  assert.match(cut, /<rect x="62" y="320" width="320" height="80" rx="14"\/>/, "padded by 10 on every side");
  assert.match(cut, /<rect x="1170" y="50" width="360" height="220"/);
  assert.match(cut, /mask="url\(#m\)"/, "an alpha mask: CSS masks read alpha");
  // Boxes outside the zone, or with no size (a hidden page), cut nothing.
  const none = svg(snowMask(800, 600, [{ x: 900, y: 10, w: 50, h: 50 }, { x: 10, y: 10, w: 0, h: 0 }]));
  assert.doesNotMatch(none, /<g fill="#000"><rect/);
});

test("no Flint logo or mark wears a snow cap, on any screen (audit G10, E-3)", () => {
  // The real three-facet mark only (owner): a season dresses the background, never the logo, a card or a button.
  const src = fileURLToPath(new URL("..", import.meta.url));
  const files = (dir: string): string[] =>
    readdirSync(dir, { withFileTypes: true }).flatMap((e) =>
      e.isDirectory() ? files(join(dir, e.name)) : /\.(css|tsx?)$/.test(e.name) && !/\.test\.ts$/.test(e.name) ? [join(dir, e.name)] : [],
    );
  const problems: string[] = [];
  for (const path of files(src)) {
    const text = readFileSync(path, "utf8");
    const file = relative(src, path).replace(/\\/g, "/");
    if (/snow-?cap/i.test(text)) problems.push(`${file}: a snow cap`);
    // Rules only: a comment that names the logo or Play (to say they stay plain) is not a rule on them.
    for (const m of text.replace(/\/\*[\s\S]*?\*\//g, "").matchAll(/([^{}]*\[data-season[^{]*)\{/g)) {
      if (/logo|mark|merit|reward|brand|play-btn/i.test(m[1])) problems.push(`${file}: season dress on ${m[1].trim()}`);
    }
  }
  assert.deepEqual(problems, []);
});

test("no season chip in the top bar, not even the New Year countdown (audit G8, 12-20)", () => {
  const src = fileURLToPath(new URL("..", import.meta.url));
  const shell = readFileSync(join(src, "features/shell/Shell.tsx"), "utf8");
  const season = readFileSync(join(src, "features/season/Season.tsx"), "utf8") + readFileSync(join(src, "styles/season.css"), "utf8");
  assert.doesNotMatch(shell, /SeasonChip/);
  assert.doesNotMatch(season, /season-chip|SeasonChip/);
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

test("Home's loop plays on while Minecraft loads, and pauses once its window is up", () => {
  assert.equal(gameWindowUp({}), false);
  assert.equal(gameWindowUp({ a: { state: "launching" } }), false, "preparing the launch");
  assert.equal(gameWindowUp({ a: { state: "running", windowOpen: false } }), false, "Java started, no window yet");
  assert.equal(gameWindowUp({ a: { state: "running", windowOpen: true } }), true);
  assert.equal(gameWindowUp({ a: { state: "running" } }), true, "a state from before windowOpen counts as open");
  assert.equal(gameWindowUp({ a: { state: "ready" }, b: { state: "running", windowOpen: true } }), true, "any game's window");
  assert.equal(gameWindowUp({ a: { state: "ready", windowOpen: true } }), false, "a game that ended");
});

test("while Minecraft loads, the loop's lag guard waits (the game's start-up takes the CPU)", () => {
  assert.equal(gameLoading({}), false);
  assert.equal(gameLoading({ a: { state: "launching" } }), false);
  assert.equal(gameLoading({ a: { state: "running", windowOpen: false } }), true);
  assert.equal(gameLoading({ a: { state: "running", windowOpen: true } }), false);
  assert.equal(gameLoading({ a: { state: "running" } }), false);
});
