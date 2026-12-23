// Makes the in-game emoji data from the Flint app's emoji list (app/src/data/emoji.json: the same 1870 emoji, names and
// order) and the Noto Emoji 32 px pictures (googlefonts/noto-emoji, 2D/png/32; Apache 2.0, flags public domain).
//
//   node make_emoji_data.mjs <noto-emoji checkout> <out folder> [emoji.json, default the app's]
//
// Writes <out>/emoji.tsv (what EmojiData reads) and <out>/cells.txt (one Noto file per atlas cell, for PackAtlas.java).
// emoji.tsv: one line per emoji: group, emoji, name, keywords, cell, then the five skin-toned forms as "text:cell" (empty
// when it takes no tones). The tones go where the app puts them (lib/emoji.ts withSkinTone). Lines starting "#" are notes.
import fs from "node:fs";
import path from "node:path";
import url from "node:url";

const [noto, out, list] = process.argv.slice(2);
if (!noto || !out) {
  console.error("usage: node make_emoji_data.mjs <noto-emoji checkout> <out> [emoji.json]");
  process.exit(2);
}
const here = path.dirname(url.fileURLToPath(import.meta.url));
const data = JSON.parse(fs.readFileSync(list ?? path.join(here, "../../../app/src/data/emoji.json"), "utf8"));
const files = new Set(fs.readdirSync(path.join(noto, "2D/png/32")));
const flags = new Set(fs.readdirSync(path.join(noto, "third_party/region-flags/png")));

const ZWJ = "\u200D";
const VS16 = "\uFE0F";
const MODIFIER_BASE = /^\p{Emoji_Modifier_Base}$/u;
const MODIFIER = /^\p{Emoji_Modifier}$/u;
const HANDSHAKE = "\u{1F91D}";
const TONES = ["\u{1F3FB}", "\u{1F3FC}", "\u{1F3FD}", "\u{1F3FE}", "\u{1F3FF}"];

function withSkinTone(emoji, modifier) {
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

// Noto's file for an emoji: its code points in hex (at least 4 digits), VS16 left out.
function notoFile(emoji) {
  const points = Array.from(emoji).filter((c) => c !== VS16).map((c) => c.codePointAt(0).toString(16).padStart(4, "0"));
  return `emoji_u${points.join("_")}.png`;
}

const cells = [];
const cellOf = new Map();
// A flag Noto's 32 px set doesn't carry: region-flags' picture (two regional indicators: "US.png"; a subdivision's tag
// letters: "GB-ENG.png"), fitted into the cell by PackAtlas.
function flagFile(emoji) {
  const points = Array.from(emoji).map((c) => c.codePointAt(0));
  if (points.length === 2 && points.every((p) => p >= 0x1f1e6 && p <= 0x1f1ff)) {
    return String.fromCharCode(...points.map((p) => p - 0x1f1e6 + 65)) + ".png";
  }
  if (points[0] === 0x1f3f4 && points.at(-1) === 0xe007f && points.length > 3) {
    const tag = String.fromCharCode(...points.slice(1, -1).map((p) => p - 0xe0000)).toUpperCase();
    return tag.slice(0, 2) + "-" + tag.slice(2) + ".png";
  }
  return null;
}

function cell(emoji) {
  let file = notoFile(emoji);
  if (files.has(file)) {
    file = "2D/png/32/" + file;
  } else {
    const flag = flagFile(emoji);
    if (!flag || !flags.has(flag)) return -1;
    file = "third_party/region-flags/png/" + flag;
  }
  if (!cellOf.has(file)) {
    cellOf.set(file, cells.length);
    cells.push(file);
  }
  return cellOf.get(file);
}

const clean = (s) => s.replace(/[\t\r\n]/g, " ");
const lines = [`# ${data.source}; pictures: Noto Emoji 32 px (Apache 2.0)`];
let missing = 0;
let toned = 0;
for (const [group, rows] of data.groups) {
  for (const [emoji, name, keywords, tone] of rows) {
    const c = cell(emoji);
    if (c < 0) missing++;
    const fields = [group, emoji, clean(name), clean(keywords), String(c)];
    if (tone > 0) {
      for (const m of TONES) {
        const t = withSkinTone(emoji, m);
        fields.push(`${t}:${cell(t)}`);
        toned++;
      }
    }
    lines.push(fields.join("\t"));
  }
}
fs.mkdirSync(out, { recursive: true });
fs.writeFileSync(path.join(out, "emoji.tsv"), lines.join("\n") + "\n");
fs.writeFileSync(path.join(out, "cells.txt"), cells.join("\n") + "\n");
console.log(`emoji ${lines.length - 1}, toned forms ${toned}, cells ${cells.length}, without a picture ${missing}`);
