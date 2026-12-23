// Run with `npm test`. The emoji picker's logic: its data, search, skin tones, recents, how far the system's font goes and
// the emoji-only messages shown big.
import assert from "node:assert/strict";
import { test } from "node:test";
import data from "../data/emoji.json" with { type: "json" };
import { emojiOnly, GROUPS, pushRecent, readRecent, readTone, RECENT_MAX, searchEmoji, shownEmoji, supportedVersion, unpack, VERSION_PROBES, withSkinTone, type EmojiData } from "./emoji.ts";

const DATA = data as unknown as EmojiData;
const ALL = unpack(DATA);
const find = (emoji: string) => ALL.find((e) => e.emoji === emoji);

test("the shipped list is the picker's groups, in order, small, with a source to credit", () => {
  assert.deepEqual(DATA.groups.map(([slug]) => slug), [...GROUPS]);
  assert.match(DATA.source, /unicode-emoji-json .* emojilib .*MIT/);
  assert.ok(ALL.length > 1500 && ALL.length < 2500, `${ALL.length} emoji`);
  assert.equal(new Set(ALL.map((e) => e.emoji)).size, ALL.length, "no emoji twice");
  assert.ok(ALL.every((e) => e.name && e.version > 0 && e.version <= 15), "named, Emoji 15 at most");
  assert.ok(!ALL.some((e) => /\p{Emoji_Modifier}/u.test(e.emoji)), "toned forms are made, not listed");
  assert.ok(JSON.stringify(data).length < 130_000, "the lazy chunk stays small");
  assert.equal(find("👍")?.tone, 1);
  assert.equal(find("🤝")?.tone, 14, "the handshake's tones came in Emoji 14");
  assert.equal(find("😀")?.tone, 0);
  const old = unpack(DATA, 12);
  assert.ok(old.length < ALL.length && old.every((e) => e.version <= 12), "a system with an older font sees only what it draws");
});

test("skin tones go after each person or hand", () => {
  assert.equal(withSkinTone("👍", 3), "👍🏽");
  assert.equal(withSkinTone("👍", 0), "👍", "no tone: as it is");
  assert.equal(withSkinTone("☝️", 1), "☝🏻", "the VS16 goes");
  assert.equal(withSkinTone("🏌️‍♂️", 5), "🏌🏿‍♂️", "the sign after the ZWJ stays");
  assert.equal(withSkinTone("🧑‍🤝‍🧑", 2), "🧑🏼‍🤝‍🧑🏼", "both people; not the handshake between them");
  assert.equal(withSkinTone("🤝", 4), "🤝🏾", "a handshake alone takes it");
  assert.equal(withSkinTone("👩‍❤️‍👨", 1), "👩🏻‍❤️‍👨🏻", "not the heart");
  assert.equal(withSkinTone("👍🏻", 5), "👍🏿", "a tone already there is replaced");
  assert.equal(withSkinTone("🧑‍🚀", 3), "🧑🏽‍🚀");
  assert.equal(withSkinTone("😀", 3), "😀", "a face takes none");
  assert.equal(withSkinTone("👍", 9), "👍", "an unknown tone is none");
  // Every emoji the data says takes a tone gets one, and nothing else changes.
  const bare = (s: string) => s.replace(/\u{1F3FD}|\uFE0F/gu, "");
  for (const e of ALL.filter((x) => x.tone > 0)) {
    const toned = withSkinTone(e.emoji, 3);
    assert.ok(toned.includes("\u{1F3FD}"), e.name);
    assert.equal(bare(toned), bare(e.emoji), e.name);
  }
  assert.equal(shownEmoji(find("👍")!, 3), "👍🏽");
  assert.equal(shownEmoji(find("😀")!, 3), "😀");
  assert.equal(shownEmoji(find("🤝")!, 3, 13.1), "🤝", "a font from before Emoji 14 gets the plain handshake");
  assert.equal(shownEmoji(find("🤝")!, 3, 15), "🤝🏽");
});

test("search finds by name and keyword, best match first", () => {
  const names = (q: string) => searchEmoji(ALL, q).map((e) => e.emoji);
  assert.equal(names("thumbs up")[0], "👍");
  assert.ok(names("thu u").includes("👍"), "each word's start");
  assert.ok(names(":fire:").includes("🔥"), "colons ignored");
  assert.ok(names("FIRE").includes("🔥"), "any case");
  assert.equal(names("red heart")[0], "❤️", "the name itself first");
  assert.ok(searchEmoji(ALL, "heart").slice(0, 5).every((e) => e.name.startsWith("heart")), "then names that start with it");
  // Every result whose name has the words comes before those found only by a keyword.
  const inName = (e: { name: string }, q: string) => q.split(" ").every((w) => e.name.toLowerCase().split(/[^\p{L}\p{N}]+/u).some((n) => n.startsWith(w)));
  for (const q of ["cat", "smile", "car", "happy"]) {
    const found = searchEmoji(ALL, q);
    assert.ok(found.length > 0, q);
    const firstKeyword = found.findIndex((e) => !inName(e, q));
    if (firstKeyword >= 0) assert.ok(found.slice(firstKeyword).every((e) => !inName(e, q)), `${q}: names before keywords`);
  }
  assert.deepEqual(names(""), []);
  assert.deepEqual(names("   "), []);
  assert.deepEqual(names("zzzqqq"), []);
  assert.ok(searchEmoji(ALL, "a", 10).length === 10, "at most the limit");
});

test("recents keep the newest first, once each, and survive anything in storage", () => {
  assert.deepEqual(pushRecent([], "😀"), ["😀"]);
  assert.deepEqual(pushRecent(["😀", "🔥"], "🔥"), ["🔥", "😀"]);
  const full = Array.from({ length: RECENT_MAX }, (_, i) => String.fromCodePoint(0x1f600 + i));
  const next = pushRecent(full, "🔥");
  assert.equal(next.length, RECENT_MAX);
  assert.equal(next[0], "🔥");
  assert.ok(!next.includes(full[RECENT_MAX - 1]), "the oldest falls off");
  assert.deepEqual(readRecent(JSON.stringify(["😀", "😀", 5, null, "🔥"])), ["😀", "🔥"]);
  assert.deepEqual(readRecent("not json"), []);
  assert.deepEqual(readRecent(null), []);
  assert.deepEqual(readRecent('{"a":1}'), []);
  assert.equal(readTone("3"), 3);
  assert.equal(readTone(null), 0);
  assert.equal(readTone("7"), 0);
  assert.equal(readTone("2.5"), 0);
});

test("how far the font goes is the newest probe it draws; none drawn means it can't tell", () => {
  const upTo = (version: number) => (emoji: string) => VERSION_PROBES.some(([v, e]) => e === emoji && v <= version);
  assert.equal(supportedVersion(upTo(15)), 15);
  assert.equal(supportedVersion(upTo(13)), 13);
  assert.equal(supportedVersion(upTo(12.5)), 12.1);
  assert.equal(supportedVersion(() => false), Infinity);
});

test("a message of one to three emoji shows big", () => {
  assert.equal(emojiOnly("😂"), 1);
  assert.equal(emojiOnly(" 😂 🔥 "), 2);
  assert.equal(emojiOnly("👍🏽🇫🇷🏳️‍🌈"), 3, "tones, flags and ZWJ sequences count once");
  assert.equal(emojiOnly("👨‍👩‍👧‍👦"), 1);
  assert.equal(emojiOnly("1️⃣"), 1, "a keycap");
  assert.equal(emojiOnly("😂😂😂😂"), 0, "more than three: normal size");
  assert.equal(emojiOnly("lol 😂"), 0);
  assert.equal(emojiOnly("123"), 0);
  assert.equal(emojiOnly(""), 0);
  assert.equal(emojiOnly("   "), 0);
});
