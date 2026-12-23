import assert from "node:assert/strict";
import { test } from "node:test";
import { markSeen, parsePicks, pickFolder, shownFromFolders, unseenFolders, type FolderPicks } from "./shotFolders.ts";

// Made-up folder paths (never the real ones on this computer).
const A = "C:\\Users\\Player\\AppData\\Roaming\\.minecraft\\screenshots";
const B = "D:\\Games\\Instances\\Survival\\screenshots";
const C = "D:\\Minecraft\\PvP\\screenshots";
const folders = [{ path: A, count: 3 }, { path: B, count: 1 }];
const shots = [{ folder: A, name: "1.png" }, { folder: B, name: "2.png" }, { folder: A, name: "3.png" }];

test("every folder found shows until the player unticks it", () => {
  const none: FolderPicks = { seen: [], hidden: [] };
  assert.deepEqual(shownFromFolders(shots, none), shots);
  const noB = pickFolder(none, B, false);
  assert.deepEqual(noB.hidden, [B]);
  assert.deepEqual(shownFromFolders(shots, noB).map((s) => s.name), ["1.png", "3.png"]);
  assert.deepEqual(pickFolder(noB, B, true).hidden, [], "ticked again");
  assert.deepEqual(pickFolder(noB, B, false).hidden, [B], "unticking twice keeps one entry");
});

test("the found list shows until Done, and again for a folder found later", () => {
  let picks: FolderPicks = { seen: [], hidden: [] };
  assert.deepEqual(unseenFolders(folders, picks), [A, B]);
  picks = markSeen(picks, folders);
  assert.deepEqual(unseenFolders(folders, picks), []);
  assert.deepEqual(unseenFolders([...folders, { path: C, count: 5 }], picks), [C], "a new folder brings the list back");
  assert.deepEqual(markSeen(picks, folders).seen, [A, B], "no duplicates");
});

test("a saved checklist that can't be read is an empty one", () => {
  assert.deepEqual(parsePicks(null), { seen: [], hidden: [] });
  assert.deepEqual(parsePicks("not json"), { seen: [], hidden: [] });
  assert.deepEqual(parsePicks("null"), { seen: [], hidden: [] });
  assert.deepEqual(parsePicks(JSON.stringify({ seen: [A, 3], hidden: "x" })), { seen: [A], hidden: [] });
  assert.deepEqual(parsePicks(JSON.stringify({ seen: [A], hidden: [B] })), { seen: [A], hidden: [B] });
});
