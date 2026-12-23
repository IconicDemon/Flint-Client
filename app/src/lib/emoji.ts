/*
 * Emoji for the chat. The picker's list (src/data/emoji.json, built by scripts/emoji-data.mjs from unicode-emoji-json and
 * emojilib, both MIT) is loaded only when the picker opens (features/friends/EmojiPicker.tsx); here are the pure parts:
 * reading that list, search, skin tones, the recent ones, and the emoji-only check that makes "😂" big in a bubble. Emoji
 * are drawn by the system's emoji font everywhere, so nothing here draws.
 */

/** One row of src/data/emoji.json: the emoji, its name, more words to find it by, the Emoji version its skin tones came
 * in (0: none) and its own Emoji version. */
export type EmojiRow = [emoji: string, name: string, keywords: string, tone: number, version: number];
export type EmojiData = { source: string; groups: [slug: string, rows: EmojiRow[]][] };
export type Emoji = { emoji: string; name: string; keywords: string; tone: number; version: number; group: string };

/** The picker's groups, in Unicode's order (the data's slugs). */
export const GROUPS = ["smileys_emotion", "people_body", "animals_nature", "food_drink", "travel_places", "activities", "objects", "symbols", "flags"] as const;
export type GroupSlug = (typeof GROUPS)[number];

/**
 * The emoji, in order, that this system can draw: none newer than `maxVersion` (the newest Emoji version its font has,
 * `supportedVersion`), so the picker never shows an empty box.
 */
export function unpack(data: EmojiData, maxVersion = Infinity): Emoji[] {
  const list: Emoji[] = [];
  for (const [group, rows] of data.groups) {
    for (const [emoji, name, keywords, tone, version] of rows) {
      if (version <= maxVersion) list.push({ emoji, name, keywords, tone, version, group });
    }
  }
  return list;
}

/** No tone (the yellow default), then light to dark (Fitzpatrick 1-2 to 6). */
export const SKIN_TONES = ["", "\u{1F3FB}", "\u{1F3FC}", "\u{1F3FD}", "\u{1F3FE}", "\u{1F3FF}"] as const;
export type SkinTone = 0 | 1 | 2 | 3 | 4 | 5;
export const isSkinTone = (n: unknown): n is SkinTone => typeof n === "number" && Number.isInteger(n) && n >= 0 && n <= 5;

const ZWJ = "\u200D";
const VS16 = "\uFE0F";
const MODIFIER_BASE = /^\p{Emoji_Modifier_Base}$/u;
const MODIFIER = /^\p{Emoji_Modifier}$/u;
/** 🤝 takes a tone on its own, but in "people holding hands" the tones go on the people. */
const HANDSHAKE = "\u{1F91D}";

/**
 * `emoji` in skin tone `tone`: the tone goes right after each person or hand in it (in place of a following VS16, and in
 * place of a tone it has), so 👍 → 👍🏽, ☝️ → ☝🏽, 🏌️‍♂️ → 🏌🏽‍♂️, 🧑‍🤝‍🧑 → 🧑🏽‍🤝‍🧑🏽. Only for emoji whose data says they take tones
 * (`Emoji.tone`); tone 0 is the emoji as it is.
 */
export function withSkinTone(emoji: string, tone: number): string {
  const modifier = SKIN_TONES[tone] ?? "";
  if (!modifier) return emoji;
  const parts = emoji.split(ZWJ);
  return parts
    .map((part) => {
      const points = Array.from(part);
      const first = points[0];
      if (!first || !MODIFIER_BASE.test(first) || (parts.length > 1 && first === HANDSHAKE)) return part;
      let rest = points.slice(1);
      if (rest[0] === VS16) rest = rest.slice(1);
      if (rest[0] && MODIFIER.test(rest[0])) rest = rest.slice(1);
      return first + modifier + rest.join("");
    })
    .join(ZWJ);
}

/**
 * How an emoji shows in the picker and goes into a message with the player's tone: toned only when it takes tones and the
 * system draws its toned forms (🤝's came in Emoji 14, years after 🤝 itself).
 */
export const shownEmoji = (e: Pick<Emoji, "emoji" | "tone">, tone: number, maxVersion = Infinity) => (e.tone > 0 && e.tone <= maxVersion ? withSkinTone(e.emoji, tone) : e.emoji);

const words = (text: string) => text.toLowerCase().split(/[^\p{L}\p{N}]+/u).filter(Boolean);

/**
 * The emoji whose name or keywords have every word of `query` (each a word's start: "thu u" finds 👍 "thumbs up"), best
 * first: the name itself, a name starting with the query, then a word of the name, then a keyword; in the list's order
 * within each. A leading ":" (as typed in other chats) is ignored.
 */
export function searchEmoji(list: readonly Emoji[], query: string, limit = 120): Emoji[] {
  const q = query.trim().toLowerCase().replace(/^:+|:+$/g, "");
  const tokens = words(q);
  if (tokens.length === 0) return [];
  const scored: { e: Emoji; score: number; at: number }[] = [];
  list.forEach((e, at) => {
    const name = e.name.toLowerCase();
    const nameWords = words(name);
    let keywordWords: string[] | null = null;
    let inName = true;
    for (const token of tokens) {
      if (nameWords.some((w) => w.startsWith(token))) continue;
      keywordWords ??= words(e.keywords);
      if (!keywordWords.some((w) => w.startsWith(token))) return;
      inName = false;
    }
    const score = name === q ? 0 : name.startsWith(q) ? 1 : inName ? 2 : 3;
    scored.push({ e, score, at });
  });
  scored.sort((a, b) => a.score - b.score || a.at - b.at);
  return scored.slice(0, limit).map((s) => s.e);
}

/** The recently used emoji (newest first, as their untoned selves), `max` of them. */
export const RECENT_MAX = 24;
export function pushRecent(list: readonly string[], emoji: string, max = RECENT_MAX): string[] {
  return [emoji, ...list.filter((e) => e !== emoji)].slice(0, max);
}

/** Reads the kept recent list: strings only, no repeats, at most `max` (anything else in storage is ignored). */
export function readRecent(raw: string | null, max = RECENT_MAX): string[] {
  try {
    const list = JSON.parse(raw ?? "[]");
    if (!Array.isArray(list)) return [];
    const seen = new Set<string>();
    for (const e of list) if (typeof e === "string" && e && e.length <= 32) seen.add(e);
    return Array.from(seen).slice(0, max);
  } catch {
    return [];
  }
}

/** The keys they're kept under (the player's own choices: "Reset interface data" keeps them). */
export const RECENT_KEY = "flint.emoji.recent";
export const TONE_KEY = "flint.emoji.tone";

export function readTone(raw: string | null): SkinTone {
  const n = Number(raw);
  return raw !== null && isSkinTone(n) ? n : 0;
}

/**
 * One emoji each Emoji version brought (newest first): the newest one the system draws as one picture is how far its emoji
 * font goes. ZWJ ones also catch a font that draws the parts side by side.
 */
export const VERSION_PROBES: readonly [version: number, emoji: string][] = [
  [15, "\u{1FAE8}"], // 🫨 shaking face
  [14, "\u{1FAE0}"], // 🫠 melting face
  [13.1, "\u{1F62E}\u200D\u{1F4A8}"], // 😮‍💨 face exhaling
  [13, "\u{1F972}"], // 🥲 smiling face with tear
  [12.1, "\u{1F9D1}\u200D\u{1F9B0}"], // 🧑‍🦰 person: red hair
  [12, "\u{1F971}"], // 🥱 yawning face
  [11, "\u{1F970}"], // 🥰 smiling face with hearts
  [5, "\u{1F929}"], // 🤩 star-struck
  [4, "\u{1F923}"], // 🤣 rolling on the floor laughing
  [1, "\u{1F600}"], // 😀 grinning face
];

/**
 * The newest Emoji version the system draws, given `draws` (does it draw this emoji as one colour picture?). When it draws
 * none of them, `draws` can't tell (no colour emoji font, or no canvas): everything shows, as the chat would show it.
 */
export function supportedVersion(draws: (emoji: string) => boolean): number {
  for (const [version, emoji] of VERSION_PROBES) if (draws(emoji)) return version;
  return Infinity;
}

/** One emoji as typed: a flag, a keycap, or a picture with its tone, VS16 and ZWJ parts (and a subdivision flag's tags). */
const ONE_EMOJI = /\p{Regional_Indicator}{2}|[#*0-9]\uFE0F?\u20E3|\p{Extended_Pictographic}(?:\uFE0F|\p{Emoji_Modifier})*(?:\u200D\p{Extended_Pictographic}(?:\uFE0F|\p{Emoji_Modifier})*)*[\u{E0020}-\u{E007F}]*/uy;

/** A message of only 1 to `max` emoji (spaces aside) shows them big, as other chats do; 0 for any other message. */
export function emojiOnly(text: string, max = 3): number {
  const s = text.replace(/\s+/gu, "");
  if (!s || s.length > 80) return 0;
  let at = 0;
  let count = 0;
  while (at < s.length) {
    ONE_EMOJI.lastIndex = at;
    const match = ONE_EMOJI.exec(s);
    if (!match) return 0;
    at += match[0].length;
    if (++count > max) return 0;
  }
  return count;
}
