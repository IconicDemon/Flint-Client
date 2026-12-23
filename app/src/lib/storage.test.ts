import assert from "node:assert/strict";
import { test } from "node:test";
import type { StorageOverview } from "./api.ts";
import { DOWNLOAD_LIMITS, MIN_SEGMENT, STORAGE_CATEGORIES, barSegments, categoryTone, files, limitSetting, shareLabel } from "./storage.ts";

test("download settings stay in range and default to 32 files at once", () => {
  const { maxDownloads, maxInstalls } = DOWNLOAD_LIMITS;
  assert.equal(limitSetting(undefined, maxDownloads), 32);
  assert.equal(limitSetting(null, maxDownloads), 32);
  assert.equal(limitSetting("lots", maxDownloads), 32);
  assert.equal(limitSetting("", maxDownloads), 32);
  assert.equal(limitSetting(8, maxDownloads), 8);
  assert.equal(limitSetting("12", maxDownloads), 12);
  assert.equal(limitSetting(500, maxDownloads), 32);
  assert.equal(limitSetting(0, maxDownloads), 1);
  assert.equal(limitSetting(2.6, maxInstalls), 3);
  assert.equal(limitSetting(undefined, maxInstalls), 2);
  assert.equal(limitSetting(9, maxInstalls), 4);
});

const MB = 1024 * 1024;
type Categories = StorageOverview["categories"];
const cats = (sizes: Partial<Record<Categories[number]["id"], number>>): Categories =>
  Object.entries(sizes).map(([id, bytes]) => ({ id: id as Categories[number]["id"], bytes: bytes ?? 0, files: 1 }));
const sum = (values: number[]) => values.reduce((a, b) => a + b, 0);

test("the bar: the largest three largest first, the small rest as one Other, adding up to exactly 100", () => {
  const segments = barSegments(cats({ cache: 689 * MB, game: 685 * MB, profiles: 342 * MB, runtimes: 101 * MB, other: 106 * MB, temporary: 21 * MB }));
  assert.deepEqual(
    segments.map((s) => [s.id, s.tone]),
    [["cache", 0], ["game", 1], ["profiles", 2], ["rest", 3]],
    "by size, whatever order they arrive in; one accent, then greys",
  );
  assert.deepEqual(segments[3].members, ["other", "runtimes", "temporary"]);
  assert.equal(segments[3].bytes, 228 * MB);
  assert.equal(Math.round(sum(segments.map((s) => s.percent)) * 100) / 100, 100);
  assert.ok(Math.abs(segments[1].percent - (685 / 1944) * 100) < 0.01);
  assert.equal(categoryTone(segments, "runtimes"), 3);
  assert.equal(categoryTone(segments, "sync"), 3, "an empty category takes the faintest grey");
});

test("a category under the threshold never gets its own colour, and one alone keeps its name", () => {
  const segments = barSegments(cats({ game: 900 * MB, temporary: 5_000 }));
  assert.deepEqual(segments.map((s) => [s.id, s.tone]), [["game", 0], ["temporary", 3]]);
  assert.equal(segments[1].percent, MIN_SEGMENT, "still a sliver you can see");
  assert.equal(segments[0].percent, 100 - MIN_SEGMENT);
  const two = barSegments(cats({ game: 900 * MB, temporary: 5_000, rollback: 280 }));
  assert.deepEqual(two.map((s) => s.id), ["game", "rest"]);
  assert.equal(Math.round(sum(two.map((s) => s.percent)) * 100) / 100, 100);
});

test("empty and unreadable sizes leave nothing on the bar", () => {
  assert.deepEqual(barSegments([]), []);
  assert.deepEqual(barSegments(cats({ game: 0, cache: 0 })), []);
  assert.deepEqual(
    barSegments(cats({ game: Number.NaN, cache: 10 })).map((s) => [s.id, s.percent]),
    [["cache", 100]],
  );
});

test("one category fills the bar", () => {
  assert.deepEqual(barSegments(cats({ profiles: 42 })), [{ id: "profiles", bytes: 42, percent: 100, members: ["profiles"], tone: 0 }]);
});

test("shares read plainly", () => {
  assert.equal(shareLabel(50, 200), "25%");
  assert.equal(shareLabel(1, 1000), "under 1%");
  assert.equal(shareLabel(0, 1000), "0%");
  assert.equal(shareLabel(5, 0), "0%");
  assert.equal(files(1), "1 file");
  assert.equal(files(2400), `${(2400).toLocaleString()} files`);
});

test("every category the launcher reports has a label and a note", () => {
  for (const id of ["game", "profiles", "runtimes", "cache", "rollback", "sync", "temporary", "other"]) {
    const category = STORAGE_CATEGORIES.find((c) => c.id === id);
    assert.ok(category && category.label && category.note, id);
  }
});

test("a cleanup's legend size, button and in-use note add up on screen (round 6 P2-5)", async () => {
  const { sharedDigits } = await import("./storage.ts");
  const { bytes } = await import("./format.ts");
  const MB = 1024 ** 2;
  const overview = (all: number, removable: number) =>
    ({ categories: [{ id: "temporary", bytes: all, files: 3 }], reclaimable: { temporary: removable } }) as unknown as Parameters<typeof sharedDigits>[0];
  // 20.5 = 18.4 + 2.1: whole megabytes would read 21 = 18 + 2, so one decimal.
  const d = sharedDigits(overview(20.5 * MB, 18.4 * MB), "temporary");
  assert.equal(d, 1);
  assert.deepEqual([bytes(20.5 * MB, d), bytes(18.4 * MB, d), bytes(2.1 * MB, d)], ["20.5 MB", "18.4 MB", "2.1 MB"]);
  // Whole megabytes that add up stay whole; nothing in use, or a size under a megabyte, keeps the usual digits.
  assert.equal(sharedDigits(overview(21 * MB, 19 * MB), "temporary"), 0);
  assert.equal(sharedDigits(overview(21 * MB, 21 * MB), "temporary"), undefined);
  assert.equal(sharedDigits(overview(21 * MB, 20.6 * MB), "temporary"), undefined);
});
