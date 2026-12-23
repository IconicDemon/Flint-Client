import { test } from "node:test";
import assert from "node:assert/strict";
import { afterReload, articleSource, columnsFor, feedDay, filterNotes, fullRows, leadLines, nativeWidth, noteSections, type FeedLoad, type McPatchNote } from "./mcNews.ts";

test("a bare feed day is that day at noon where the player is", () => {
  const d = feedDay("2026-12-17");
  assert.equal(d.getDate(), 17);
  assert.equal(d.getHours(), 12);
  assert.equal(feedDay("2026-12-17T14:36:40.000Z").toISOString(), "2026-12-17T14:36:40.000Z");
});

test("patch notes filter by kind", () => {
  const notes: McPatchNote[] = [
    { id: "a", title: "A", version: "26.4.1", type: "release", date: "2026-12-17", summary: "", image: null },
    { id: "b", title: "B", version: "26w51a", type: "snapshot", date: "2026-12-16", summary: "", image: null },
  ];
  assert.deepEqual(filterNotes(notes, "release").map((n) => n.id), ["a"]);
  assert.deepEqual(filterNotes(notes, "snapshot").map((n) => n.id), ["b"]);
  assert.equal(filterNotes(notes, "all").length, 2);
});

test("a note's blocks group into sections with their lists", () => {
  const sections = noteSections([
    { t: "p", text: "Intro" },
    { t: "h", text: "Changes" },
    { t: "li", text: "One", depth: 1 },
    { t: "li", text: "Two", depth: 2 },
    { t: "s", text: "Blocks" },
    { t: "li", text: "Three", depth: 1 },
    { t: "h", text: "Empty" },
  ]);
  assert.deepEqual(sections, [
    { heading: null, parts: [{ kind: "p", text: "Intro" }] },
    {
      heading: "Changes",
      parts: [
        { kind: "list", items: [{ text: "One", depth: 1 }, { text: "Two", depth: 2 }] },
        { kind: "s", text: "Blocks" },
        { kind: "list", items: [{ text: "Three", depth: 1 }] },
      ],
    },
    { heading: "Empty", parts: [] },
  ]);
});

test("an article's source line: Java Edition, or Minecraft for Mojang's cross-edition drops", () => {
  assert.equal(articleSource("Minecraft: Java Edition"), "Java Edition");
  assert.equal(articleSource("Minecraft for Windows"), "Minecraft");
  assert.equal(articleSource(""), "");
});

test("a quiet reload replaces the news shown, but a failed or older read never wipes it", () => {
  const live = (id: string, offline = false, fetchedAt = 10) => ({ entries: [id], fetchedAt, offline });
  const shown: FeedLoad<string> = { state: "ready", feed: live("a") };
  assert.deepEqual(afterReload(shown, { ok: true, feed: live("b", false, 20) }), { state: "ready", feed: live("b", false, 20) });
  assert.equal(afterReload(shown, { ok: false, message: "no connection" }), shown);
  assert.equal(afterReload(shown, { ok: true, feed: live("old", true, 5) }), shown, "an older saved copy doesn't replace live news");
  assert.deepEqual(afterReload(shown, { ok: true, feed: live("a", true, 10) }), { state: "ready", feed: live("a", true, 10) }, "the same copy, now known to be offline, says so");
  const offline: FeedLoad<string> = { state: "ready", feed: live("old", true) };
  assert.deepEqual(afterReload(offline, { ok: true, feed: live("new", false, 30) }), { state: "ready", feed: live("new", false, 30) });
  assert.deepEqual(afterReload({ state: "loading" }, { ok: false, message: "down" }, true), { state: "error", message: "down" }, "the first read failing with nothing shown");
  assert.deepEqual(afterReload({ state: "loading" }, { ok: false, message: "down" }), { state: "loading" }, "a quiet read failing never flashes an error over loading");
  assert.deepEqual(afterReload({ state: "error", message: "down" }, { ok: true, feed: live("c") }), { state: "ready", feed: live("c") });
});

test("grid rows are full, and Mojang's art is never drawn bigger than it is", () => {
  assert.equal(columnsFor(1450, 280, 16), 4);
  assert.equal(columnsFor(800, 280, 16), 2);
  assert.equal(columnsFor(100, 280, 16), 1);
  assert.equal(fullRows(29, 4), 28);
  assert.equal(fullRows(29, 2), 28);
  assert.equal(fullRows(3, 4), 3, "fewer than a row: all shown");
  assert.equal(fullRows(8, 4), 8);
  assert.equal(nativeWidth(772, 1), 772);
  assert.equal(nativeWidth(772, 1.2), 643);
  assert.equal(nativeWidth(772, 2), 386);
  assert.equal(nativeWidth(540, 0.5), 540, "never wider than native on a low-density screen");
  assert.equal(leadLines(350, 160, 21), 9);
  assert.equal(leadLines(200, 180, 21), 2, "at least two lines");
});
