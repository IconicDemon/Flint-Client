// Run with `npm test`. Group chats and invites as the Friends page reads them (lib/groups.ts).
import assert from "node:assert/strict";
import { test } from "node:test";
import {
  asChatMessage,
  canRemove,
  cleanGroupName,
  cleanInviteCode,
  defaultGroupName,
  groupNameOk,
  groupsUnread,
  mergeGroupMessages,
  minutesLeft,
  seenBy,
  systemLine,
  type Group,
  type GroupMember,
  type GroupMessage,
} from "./groups.ts";
import { badgeCount, EMPTY_SNAPSHOT } from "./social.ts";

const ME = "a".repeat(32);
const ALEX = "b".repeat(32);
const KAI = "c".repeat(32);
const member = (uuid: string, name: string, role: GroupMember["role"] = "member", readUpTo = 0): GroupMember => ({ uuid, name, role, readUpTo });
const group = (extra: Partial<Group> = {}): Group => ({
  id: "9f0c1d2e3a4b4c5d8e6f7a8b9c0d1e2f",
  name: "Squad",
  icon: "",
  role: "owner",
  muted: false,
  members: [member(ME, "Me", "owner"), member(ALEX, "Alex", "admin"), member(KAI, "Kai")],
  unread: 0,
  last: null,
  createdAt: null,
  ...extra,
});
const msg = (id: number, from: string | null, extra: Partial<GroupMessage> = {}): GroupMessage => ({ id, group: group().id, from, fromName: from === ALEX ? "Alex" : null, kind: "text", body: `m${id}`, sensitive: false, at: 1000 * id, ...extra });

test("a group's name is one tidy line of 1 to 32 characters, made from the friends picked when none is given", () => {
  assert.equal(cleanGroupName("  Bed   wars \n squad "), "Bed wars squad");
  assert.equal(groupNameOk(" "), false);
  assert.equal(groupNameOk("x".repeat(32)), true);
  assert.equal(groupNameOk("x".repeat(33)), false);
  assert.equal(groupNameOk("🔥".repeat(32)), true, "counted in characters, not UTF-16 units");
  assert.equal(defaultGroupName(["Alex", "Kai"]), "Alex & Kai");
  assert.equal(defaultGroupName(["Alex", "Kai", "Noor"]), "Alex, Kai & Noor");
  assert.equal(defaultGroupName(["Alex", "Kai", "Noor", "Sam", "Lee"]), "Alex, Kai +3");
  assert.ok(defaultGroupName(["Abcdefghijklmnop", "Qrstuvwxyzabcdef", "Ghijklmnopqrstuv"]).length <= 32);
});

test("unread messages count in the sidebar badge unless the group is muted, and only while groups are on", () => {
  const view = { enabled: true, list: [group({ unread: 3 }), group({ id: "d".repeat(32), unread: 5, muted: true })], chats: {} };
  assert.equal(groupsUnread(view), 3);
  assert.equal(groupsUnread({ ...view, enabled: false }), 0);
  assert.equal(groupsUnread(undefined), 0);
  const snapshot = { ...EMPTY_SNAPSHOT, phase: "ready" as const, incoming: [{ id: 1, uuid: KAI, name: "Kai", at: null }], groups: view };
  assert.equal(badgeCount(snapshot), 4, "a request and three group messages");
});

const WORDS = {
  you: "You",
  youObject: "you",
  others: (n: number) => (n === 1 ? "1 other" : `${n} others`),
  list: (names: string[]) => new Intl.ListFormat("en-GB", { type: "conjunction" }).format(names),
};

test("group lines name who did what: You as the subject, you in a list, two others past three names", () => {
  const added = systemLine({ event: "added", by: ME, byName: "Me", uuids: [ALEX, KAI], names: ["Alex", "Kai"], name: null }, ME, WORDS);
  assert.deepEqual(added, { key: "groups.system.added", vars: { by: "You", who: "Alex and Kai" } });
  const three = systemLine({ event: "added", by: ALEX, byName: "Copperleaf", uuids: [ME, KAI, "e".repeat(32)], names: ["Me", "Kestrel", "Pixelmoss"], name: null }, ME, WORDS);
  assert.deepEqual(three.vars, { by: "Copperleaf", who: "you, Kestrel and Pixelmoss" });
  const five = systemLine({ event: "removed", by: ALEX, byName: "Alex", uuids: [KAI, "e".repeat(32), "f".repeat(32), "1".repeat(32), "2".repeat(32)], names: ["Kai", "Noor", "Sam", "Lee", "Ash"], name: null }, ME, WORDS);
  assert.equal(five.vars.who, "Kai, Noor and 3 others");
  assert.equal(systemLine({ event: "owner", by: ALEX, byName: "Alex", uuids: [ME], names: ["Me"], name: null }, ME, WORDS).vars.who, "You", "the owner line starts with the name");
  assert.equal(systemLine({ event: "renamed", by: ALEX, byName: "Alex", uuids: [], names: [], name: "Castle" }, ME, WORDS).vars.name, "Castle");
  assert.equal(systemLine({ event: "member", by: ME, byName: "Me", uuids: [ALEX], names: ["Alex"], name: null }, ME, WORDS).key, "groups.system.member");
  assert.equal(systemLine({ event: "something_new", by: ALEX, byName: "Alex", uuids: [], names: [], name: null }, ME, WORDS).key, "groups.system.changed", "a newer server's line is still shown");
});

test("the owner removes anyone, an admin only plain members, nobody themselves", () => {
  const plain = member(KAI, "Kai");
  const admin = member(ALEX, "Alex", "admin");
  assert.equal(canRemove("owner", admin, ME), true);
  assert.equal(canRemove("admin", plain, ME), true);
  assert.equal(canRemove("admin", admin, ME), false);
  assert.equal(canRemove("member", plain, ME), false);
  assert.equal(canRemove("owner", member(ME, "Me", "owner"), ME), false);
});

test("seen by: the others who read up to the message", () => {
  const g = group({ members: [member(ME, "Me", "owner", 9), member(ALEX, "Alex", "admin", 9), member(KAI, "Kai", "member", 4)] });
  assert.deepEqual(seenBy(g, 9, ME), ["Alex"]);
  assert.deepEqual(seenBy(g, 4, ME), ["Alex", "Kai"]);
});

test("group messages merge by id, oldest first, and read as chat rows", () => {
  const merged = mergeGroupMessages([msg(3, ALEX), msg(1, ME)], [msg(2, KAI), msg(3, ALEX, { body: "edited" })]);
  assert.deepEqual(merged.map((m) => m.id), [1, 2, 3]);
  assert.equal(merged[2].body, "edited", "the later copy wins");
  const row = asChatMessage(msg(5, null, { kind: "system", body: "" }));
  assert.equal(row.from, "", "a system line has no sender");
  assert.equal(row.to, group().id);
});

test("an invited friend shows the whole minutes left to count", () => {
  assert.equal(minutesLeft({ uuid: KAI, name: "Kai", at: null, state: "playing", playedSeconds: 2460, reason: null }, 3600), 19);
  assert.equal(minutesLeft({ uuid: KAI, name: "Kai", at: null, state: "counted", playedSeconds: 4000, reason: null }, 3600), 0);
});

test("an invite code is taken as typed or pasted as a whole link", () => {
  assert.equal(cleanInviteCode("k7qf2mzp"), "K7QF2MZP");
  assert.equal(cleanInviteCode(" https://flintclient.com/invite/K7QF2MZP/ "), "K7QF2MZP");
  assert.equal(cleanInviteCode("K7QF-2MZP"), "K7QF2MZP");
  assert.equal(cleanInviteCode("K7QF2MZ"), null, "too short");
  assert.equal(cleanInviteCode("K7QF2MZ0"), null, "0 and O, 1 and I are never in a code");
});
