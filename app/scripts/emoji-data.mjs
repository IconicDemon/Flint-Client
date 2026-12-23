// Builds src/data/emoji.json, the emoji picker's data (src/features/friends/EmojiPicker.tsx), from two MIT-licensed
// packages by Mu-An Chiou: unicode-emoji-json (names, groups, order, skin-tone support and Emoji versions, from Unicode's
// emoji-test.txt) and emojilib (search keywords). Neither is a dependency of the app: unpack them anywhere and run
//
//   node scripts/emoji-data.mjs <unicode-emoji-json package dir> <emojilib package dir>
//
// The output is compact on purpose (it is a lazy chunk, loaded only when the picker opens): per group, rows of
// [emoji, name, extra keywords, tone, Emoji version], with at most a few keywords that aren't already in the name.
// tone: the Emoji version its skin tones came in (0: it takes none). Emoji newer than MAX_VERSION are left out (most
// systems can't draw them yet).
import { readFileSync, writeFileSync } from "node:fs";
import { join, dirname } from "node:path";
import { fileURLToPath } from "node:url";

const MAX_VERSION = 15.0;
const MAX_KEYWORDS = 3;
const [uej, lib] = process.argv.slice(2);
if (!uej || !lib) {
  console.error("usage: node scripts/emoji-data.mjs <unicode-emoji-json dir> <emojilib dir>");
  process.exit(2);
}
const read = (path) => JSON.parse(readFileSync(path, "utf8"));
const groups = read(join(uej, "data-by-group.json"));
const keywords = read(join(lib, "dist", "emoji-en-US.json"));
const versions = { uej: read(join(uej, "package.json")).version, lib: read(join(lib, "package.json")).version };

const out = [];
let count = 0;
for (const group of groups) {
  if (group.slug === "component") continue;
  const rows = [];
  for (const e of group.emojis) {
    const version = Number(e.emoji_version);
    if (!(version <= MAX_VERSION)) continue;
    const name = e.name;
    const words = new Set(name.toLowerCase().split(/[^a-z0-9]+/).filter(Boolean));
    const extra = [];
    for (const k of keywords[e.emoji] ?? []) {
      const word = k.toLowerCase().replace(/_/g, " ").trim();
      if (!word || word.length > 24 || /[^a-z0-9 ]/.test(word)) continue;
      if (word.split(" ").every((w) => words.has(w))) continue;
      if (extra.includes(word)) continue;
      extra.push(word);
      if (extra.length >= MAX_KEYWORDS) break;
    }
    const tone = e.skin_tone_support ? Number(e.skin_tone_support_unicode_version) || 1 : 0;
    rows.push([e.emoji, name, extra.join(" "), tone, version]);
    count++;
  }
  if (rows.length) out.push([group.slug, rows]);
}

const here = dirname(fileURLToPath(import.meta.url));
const file = join(here, "..", "src", "data", "emoji.json");
const data = { source: `unicode-emoji-json ${versions.uej} and emojilib ${versions.lib} (MIT, Mu-An Chiou)`, groups: out };
writeFileSync(file, JSON.stringify(data) + "\n");
console.log(`${count} emoji in ${out.length} groups, ${readFileSync(file).length} bytes -> ${file}`);
