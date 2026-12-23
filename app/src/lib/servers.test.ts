// Run with `npm test` (Node's built-in test runner; no extra dependencies).
import assert from "node:assert/strict";
import { test } from "node:test";
import { compactCount, keptIcons, looksOffline, motdLines, pingBars, samples, smoothed, visible, withIcons, type ServerEntry, type ServerStatus } from "./servers.ts";

const entry = (id: string, name: string, extra: Partial<ServerEntry> = {}): ServerEntry => ({
  id,
  name,
  address: `${name.toLowerCase().replace(/\s/g, "")}.example`,
  source: "catalog",
  tags: [],
  blurb: null,
  prefers: "latest",
  versions: null,
  profiles: [],
  icon: null,
  favorite: false,
  lastPlayed: null,
  ...extra,
});

const up = (players: number, ping = 50, motd = ""): ServerStatus => ({
  online: true,
  playersOnline: players,
  playersMax: 1000,
  version: "1.21",
  protocol: 774,
  motd: motd ? [{ text: motd }] : [],
  favicon: null,
  pingMs: ping,
  legacy: false,
  error: null,
  checkedAt: 1,
});
const down: ServerStatus = {
  ...up(0),
  online: false,
  playersOnline: null,
  pingMs: null,
  error: "The server isn't accepting connections.",
};

const entries = [
  entry("c:a", "Alpha", { tags: ["PvP"] }),
  entry("c:b", "Bravo", { tags: ["SMP"], favorite: true }),
  entry("c:c", "Charlie", { tags: ["PvP", "Practice"] }),
  entry("c:d", "Delta"),
  entry("y:1", "Home", { source: "yours", profiles: ["Survival"] }),
  entry("u:1", "Friends", { source: "added" }),
];
const statuses = {
  "c:a": up(500, 120),
  "c:b": up(33000, 40, "Bed Wars and more"),
  "c:c": down,
  "y:1": up(2, 5),
};

test("the main list ranks listed servers by players, answered first, down ones last", () => {
  assert.deepEqual(
    visible(entries, statuses, "all", "", "players").map((e) => e.id),
    ["c:b", "c:a", "c:d", "c:c"],
  );
  assert.deepEqual(
    visible(entries, statuses, "all", "", "ping").map((e) => e.id),
    ["c:b", "c:a", "c:d", "c:c"],
  );
  assert.deepEqual(
    visible(entries, statuses, "all", "", "name").map((e) => e.id),
    ["c:a", "c:b", "c:c", "c:d"],
  );
});

test("views and search", () => {
  assert.deepEqual(
    visible(entries, statuses, "tag:PvP", "", "players").map((e) => e.id),
    ["c:a", "c:c"],
  );
  assert.deepEqual(
    visible(entries, statuses, "favorites", "", "players").map((e) => e.id),
    ["c:b"],
  );
  assert.deepEqual(
    visible(entries, statuses, "yours", "", "name").map((e) => e.id),
    ["u:1", "y:1"],
  );
  assert.deepEqual(
    visible(entries, statuses, "all", "bed wars", "players").map((e) => e.id),
    ["c:b"],
    "the message of the day is searched too",
  );
  assert.deepEqual(
    visible(entries, statuses, "all", "  CHAR ", "players").map((e) => e.id),
    ["c:c"],
  );
});

test("ping bars follow the game's thresholds", () => {
  assert.deepEqual([null, -1, 0, 149, 150, 299, 300, 599, 600, 999, 1000, 5000].map(pingBars), [0, 0, 5, 5, 4, 4, 3, 3, 2, 2, 1, 1]);
});

test("player counts read naturally", () => {
  assert.equal(compactCount(812, "en"), "812");
  assert.equal(compactCount(4321, "en"), "4,321");
  assert.equal(compactCount(33222, "en"), "33.2K");
  assert.equal(compactCount(1_250_000, "en"), "1.3M");
});

test("offline is only said when nothing at all answers", () => {
  const unreachable = { ...down, error: "Flint couldn't reach the server." };
  assert.equal(looksOffline([unreachable, unreachable, unreachable]), true);
  assert.equal(looksOffline([unreachable, unreachable]), false, "too few answers to tell");
  assert.equal(looksOffline([unreachable, up(1), unreachable]), false);
});

test("history samples are listed servers that answered", () => {
  assert.deepEqual(samples(entries, statuses), [
    ["c:a", 500],
    ["c:b", 33000],
  ]);
});

test("a week of hourly history reads as four-hour averages, the last bucket ending at the newest hour", () => {
  const week = Array.from({ length: 10 }, (_, i) => ({ at: 3600 * i, players: i * 10 }));
  assert.deepEqual(smoothed(week, 4), [
    { at: 3600 * 3, players: 15 },
    { at: 3600 * 7, players: 55 },
    { at: 3600 * 9, players: 85 },
  ]);
  assert.deepEqual(smoothed([], 4), []);
});

test("a message of the day shows its visible lines: obfuscated runs left out, ends trimmed, empty lines gone", () => {
  const lines = motdLines([
    { text: "PvP Land", color: "#FF5555", bold: true },
    { text: " | Duels  \n" },
    { text: "??????", obfuscated: true },
    { text: " Winter tournament ", color: "#FFFF55" },
    { text: "??????", obfuscated: true },
    { text: "\n   \n" },
  ]);
  assert.deepEqual(lines, [
    [
      { text: "PvP Land", color: "#FF5555", bold: true },
      { text: " | Duels" },
    ],
    [{ text: "Winter tournament", color: "#FFFF55" }],
  ]);
  assert.deepEqual(motdLines([{ text: "|||", obfuscated: true }]), []);
  assert.deepEqual(motdLines([]), []);
});

test("a server's last picture is kept until a new one comes; bad or huge pictures aren't", () => {
  const pic = (n: number) => `data:image/png;base64,${"A".repeat(n)}`;
  const kept = { "c:a": pic(10) };
  const same = withIcons(kept, { "c:a": { ...up(1), favicon: pic(10) }, "c:c": down });
  assert.equal(same, kept, "nothing new: the same object, so nothing is written");
  const next = withIcons(kept, { "c:a": { ...up(1), favicon: pic(12) }, "c:b": { ...up(1), favicon: pic(5) } });
  assert.deepEqual(next, { "c:a": pic(12), "c:b": pic(5) });
  assert.deepEqual(kept, { "c:a": pic(10) }, "the kept pictures aren't changed in place");
  const rejected = withIcons({}, { x: { ...up(1), favicon: "https://example.com/a.png" }, y: { ...up(1), favicon: pic(60_000) } });
  assert.deepEqual(rejected, {});
  assert.deepEqual(keptIcons(), {}, "no storage (Node): none kept, no throw");
});
