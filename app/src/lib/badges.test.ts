// Run with `npm test` (Node's built-in test runner; no extra dependencies).
import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { test } from "node:test";
import { equipBadge, shown, TAGS, UNKNOWN, type Badges } from "./badges.ts";

const read = (path: string) => readFileSync(new URL(path, import.meta.url));

test("every mark shows its own picture and the name the game gives it", (t) => {
  // features/wardrobe/Badges.tsx: each picture import and each MARKS row.
  const view = read("../features/wardrobe/Badges.tsx").toString();
  const pictures = new Map([...view.matchAll(/import (\w+) from "\.\.\/\.\.\/assets\/badges\/tag_(\w+)\.png";/g)].map((m) => [m[1], m[2]]));
  const marks = [...view.matchAll(/^\s+(\w+): \{ art: (\w+), name: "([\w.]+)" \},$/gm)].map((m) => ({ tag: m[1], file: pictures.get(m[2]), key: m[3] }));
  assert.deepEqual(marks.map((m) => m.tag).sort(), [...TAGS].sort(), "one row per mark");
  for (const m of marks) assert.equal(m.file, m.tag, `${m.tag} shows tag_${m.tag}.png`);
  assert.equal(new Set(marks.map((m) => m.key)).size, marks.length, "no two marks share a name");
  const english = JSON.parse(read("../locales/en.json").toString()) as Record<string, string>;
  for (const m of marks) assert.ok(english[m.key], `${m.key} is in en.json`);

  // The game's pictures and names (FlintPlayers.Tag, WardrobePage.badgeName), where the repository has the game.
  const game = new URL("../../../game-runtime/src/client/", import.meta.url);
  const page = new URL("java/com/flintclient/client/control/rshift/WardrobePage.java", game);
  if (!existsSync(page)) return t.skip("no game-runtime beside the app");
  const badgeName = /static String badgeName\(FlintPlayers\.Tag \w+\) \{([\s\S]*?)\};/.exec(readFileSync(page, "utf8"));
  assert.ok(badgeName, "WardrobePage.badgeName");
  const names = new Map([...badgeName[1].matchAll(/case (\w+) -> "([^"]+)";/g)].map((m) => [m[1].toLowerCase(), m[2]]));
  for (const m of marks) {
    assert.equal(english[m.key], names.get(m.tag), `${m.tag}: the launcher's English name is the game's`);
    const ours = read(`../assets/badges/tag_${m.tag}.png`);
    const theirs = readFileSync(new URL(`resources/assets/flintclient/textures/font/tag_${m.tag}.png`, game));
    assert.ok(ours.equals(theirs), `tag_${m.tag}.png is the game's picture`);
  }
});

test("today's Store (no badges sent) shows the Flint mark only", () => {
  assert.deepEqual(shown(UNKNOWN), { badges: ["default"], badge: "default" });
  assert.deepEqual(shown(null), { badges: ["default"], badge: "default" });
});

test("owned marks: default first and once, unknown names left out, a worn one not owned shows the Flint mark", () => {
  assert.deepEqual(shown({ known: true, badges: ["staff", "default", "emperor", "vip", "staff"], badge: "vip" }), { badges: ["default", "staff", "vip"], badge: "vip" });
  assert.equal(shown({ known: true, badges: ["default", "staff"], badge: "owner" }).badge, "default");
});

test("Equip shows the pick at once and keeps the Store's answer", async () => {
  const seen: Badges[] = [];
  const now: Badges = { known: true, badges: ["default", "staff"], badge: "staff" };
  const error = await equipBadge(now, "default", async (tag) => ({ ...now, badge: tag }), (b) => seen.push(b));
  assert.equal(error, null);
  assert.deepEqual(seen.map((b) => b.badge), ["default", "default"]);
});

test("a refused Equip puts the previous badge back and says why", async () => {
  const seen: Badges[] = [];
  const now: Badges = { known: true, badges: ["default", "staff"], badge: "staff" };
  const error = await equipBadge(now, "default", async () => Promise.reject("You're changing your badge too often. Wait a minute and try again."), (b) => seen.push(b));
  assert.match(error ?? "", /too often/);
  assert.deepEqual(seen.map((b) => b.badge), ["default", "staff"]);
  assert.equal(seen.at(-1), now);
});
