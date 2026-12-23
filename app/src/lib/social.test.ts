// Run with `npm test`. The Friends page's own logic: sections, the badge, the chat's rows and the gift link.
import assert from "node:assert/strict";
import { test } from "node:test";
import { badgeCount, CHAT_WINDOW, chatItems, EMPTY_SNAPSHOT, errorKey, friendSections, giftUrl, isPlayerName, mergeMessages, messagePreview, sameChatRow, sameFriend, statusKey, unsent, WINDOW_TOP, windowStart, type ChatMessage, type Friend, type PendingMessage } from "./social.ts";

const friend = (name: string, extra: Partial<Friend> = {}): Friend => ({ uuid: name.toLowerCase().padEnd(32, "0"), name, status: "online", inGame: false, lastSeen: null, pinned: false, since: null, unread: 0, ...extra });
const ME = "a".repeat(32);
const YOU = "b".repeat(32);
const message = (id: number, from: string, at: number, extra: Partial<ChatMessage> = {}): ChatMessage => ({ id, from, to: from === ME ? YOU : ME, body: `m${id}`, sensitive: false, at, read: true, ...extra });

test("friends are listed pinned, then online, then offline", () => {
  const list = [
    friend("Zed", { status: "offline", lastSeen: 1000 }),
    friend("amy", { status: "away" }),
    friend("Bob", { inGame: true }),
    friend("Cat", { pinned: true, status: "offline" }),
    friend("Dan", { pinned: true }),
    friend("Eve", { status: "offline", lastSeen: 5000 }),
    friend("Ann"),
  ];
  const { pinned, online, offline } = friendSections(list);
  assert.deepEqual(pinned.map((f) => f.name), ["Dan", "Cat"]);
  assert.deepEqual(online.map((f) => f.name), ["Bob", "Ann", "amy"], "playing first, then by status and name");
  assert.deepEqual(offline.map((f) => f.name), ["Eve", "Zed"], "most recently seen first");
  assert.equal(statusKey(friend("x", { inGame: true })), "friends.status.inGame");
  assert.equal(statusKey(friend("x", { status: "offline", inGame: true })), "friends.status.offline");
});

test("the badge counts requests and unread messages", () => {
  assert.equal(badgeCount(null), 0);
  const snapshot = { ...EMPTY_SNAPSHOT, phase: "ready" as const, incoming: [{ id: 1, uuid: YOU, name: "B", at: null }], friends: [friend("A", { unread: 3 }), friend("B", { unread: 1 })] };
  assert.equal(badgeCount(snapshot), 5);
  assert.equal(badgeCount({ ...snapshot, phase: "signed_out" }), 0);
});

test("a chat groups messages by sender and day", () => {
  const day = new Date(2026, 10, 3, 12, 0).getTime();
  const pending: PendingMessage = { key: "p1", clientId: "6f1c2e0a-8f4b-4d55-9a7e-2b3c4d5e6f70", to: YOU, body: "on its way", sensitive: false, at: day + 86_400_000 + 60_000, failed: false };
  const items = chatItems(
    [
      message(1, YOU, day),
      message(2, YOU, day + 60_000),
      message(3, ME, day + 120_000),
      message(4, ME, day + 120_000 + 6 * 60_000),
      message(5, ME, day + 86_400_000),
      pending,
    ],
    ME,
  );
  const shape = items.map((i) => (i.type === "day" ? "day" : `${i.mine ? "me" : "you"}${i.first ? "^" : ""}${i.last ? "$" : ""}`));
  assert.deepEqual(shape, ["day", "you^", "you$", "me^$", "me^$", "day", "me^", "me$"]);
  assert.equal(items[items.length - 1].key, "c6f1c2e0a-8f4b-4d55-9a7e-2b3c4d5e6f70", "a send's row is keyed by its client id");
});

test("a send keeps its row when its answer comes (no second entrance, no jump)", () => {
  const clientId = "6f1c2e0a-8f4b-4d55-9a7e-2b3c4d5e6f70";
  const pending: PendingMessage = { key: "p1", clientId, to: YOU, body: "on its way", sensitive: false, at: 5_000, failed: false };
  const [sending] = chatItems([message(1, YOU, 1_000), pending], ME).filter((i) => i.type === "message").slice(-1);
  const [sent] = chatItems([message(1, YOU, 1_000), message(2, ME, 5_100, { body: "on its way", clientId })], ME).filter((i) => i.type === "message").slice(-1);
  assert.equal(sending.key, sent.key);
  assert.ok(!sameChatRow(sending, sent), "the same row, re-rendered as sent");
  assert.equal(chatItems([message(3, YOU, 1_000)], ME)[1].key, "m3", "a message without a client id: by its id");
});

test("messages merge by id, oldest first", () => {
  const merged = mergeMessages([message(3, ME, 3), message(1, YOU, 1)], [message(2, YOU, 2), message(3, ME, 3, { body: "edited" })]);
  assert.deepEqual(merged.map((m) => [m.id, m.body]), [[1, "m1"], [2, "m2"], [3, "edited"]]);
});

test("a send whose message arrived already shows once", () => {
  const sending = (key: string, clientId: string, to = YOU, failed = false): PendingMessage => ({ key, clientId, to, body: key, sensitive: false, at: 1, failed });
  const pending = [sending("p1", "c-1"), sending("p2", "c-2"), sending("p3", "c-3", YOU, true), sending("p4", "c-4", "c".repeat(32))];
  const arrived = [message(7, ME, 1, { clientId: "c-1" }), message(8, ME, 1, { clientId: "c-3" }), message(9, YOU, 1)];
  // p3 failed, but its message was stored after all (its answer never came): shown once, as the message.
  assert.deepEqual(unsent(pending, arrived, YOU).map((p) => p.key), ["p2"]);
  assert.deepEqual(unsent(pending, [], YOU).map((p) => p.key), ["p1", "p2", "p3"]);
});

test("the gift link names the friend for the Store", () => {
  assert.equal(giftUrl("https://store.flintclient.com/", "8667ba71-b85a-4004-af54-457a9734eed7", "Steve & co"), "https://store.flintclient.com/cosmetics/?for=gift&to=8667ba71b85a4004af54457a9734eed7&toName=Steve%20%26%20co");
});

test("names and error codes", () => {
  assert.ok(isPlayerName("Steve_01") && !isPlayerName("") && !isPlayerName("seventeen_letters") && !isPlayerName("no spaces"));
  assert.equal(errorKey("not_on_flint"), "friends.errors.notOnFlint");
  assert.equal(errorKey("something new"), "friends.errors.generic");
  assert.equal(errorKey(new Error("x")), "friends.errors.generic");
});

test("a long chat renders its newest rows, and the window stays put as messages come and go", () => {
  const rows = (n: number, from = 0) => Array.from({ length: n }, (_, i) => ({ key: `m${from + i}` }));
  assert.equal(windowStart(rows(10), null), 0, "a short chat: everything");
  assert.equal(windowStart(rows(200), null), 200 - CHAT_WINDOW, "a long one: the newest");
  const pinned = rows(200)[120].key;
  assert.equal(windowStart(rows(205), pinned), 120, "new messages below: the first row stays");
  assert.equal(windowStart([...rows(50, -50), ...rows(200)], pinned), 170, "older rows loaded above: still the same row");
  assert.equal(windowStart(rows(200), "gone"), 200 - CHAT_WINDOW, "a row no longer there: the newest");
  assert.equal(windowStart(rows(100), rows(100)[90].key), 100 - CHAT_WINDOW, "never fewer rows than the window holds");
  assert.equal(windowStart(rows(300), WINDOW_TOP), 0, "after an older page: from the top");
});

test("a row re-renders only when what it shows changed", () => {
  const me = "aaaa";
  const msg = (extra: Partial<ChatMessage> = {}): ChatMessage => ({ id: 1, from: "bbbb", to: me, body: "hi", sensitive: false, at: 1_000, read: false, ...extra });
  const [a] = chatItems([msg()], me).filter((i) => i.type === "message");
  const [b] = chatItems([msg({ read: true })], me).filter((i) => i.type === "message");
  assert.ok(sameChatRow(a, b), "a copy from a new snapshot (read changes nothing shown)");
  const [c] = chatItems([msg({ body: "hello" })], me).filter((i) => i.type === "message");
  assert.ok(!sameChatRow(a, c), "an edited body");
  const [d, e] = chatItems([msg(), msg({ id: 2, at: 2_000 })], me).filter((i) => i.type === "message");
  assert.ok(!sameChatRow(a, d), "no longer the last of its group: its time moves");
  assert.ok(e);
  const pending: PendingMessage = { key: "p1", clientId: "c", to: "bbbb", body: "yo", sensitive: false, at: 3_000, failed: false };
  const [p] = chatItems([pending], me).filter((i) => i.type === "message");
  const [q] = chatItems([{ ...pending, failed: true }], me).filter((i) => i.type === "message");
  assert.ok(!sameChatRow(p, q), "a send that failed");

  const friend: Friend = { uuid: "bbbb", name: "Alex", status: "online", inGame: false, lastSeen: null, pinned: false, since: null, unread: 0 };
  assert.ok(sameFriend(friend, { ...friend }));
  assert.ok(!sameFriend(friend, { ...friend, unread: 1 }));
  assert.ok(!sameFriend(friend, { ...friend, status: "away" }));
});
test("a note says what a file message sent, and a private one never shows its text", () => {
  const picture = { id: "a".repeat(32), name: "shot.png", kind: "image", type: "image/png", size: 10, width: 4, height: 3, deleted: false };
  assert.deepEqual(messagePreview({ body: "", sensitive: false, attachment: picture }), { key: "friends.files.sentPicture" });
  assert.deepEqual(messagePreview({ body: "", sensitive: false, attachment: { ...picture, kind: "video" } }), { key: "friends.files.sentVideo" });
  assert.deepEqual(messagePreview({ body: "  ", sensitive: false, attachment: { ...picture, kind: "schematic" } }), { key: "friends.files.sentFile" });
  assert.deepEqual(messagePreview({ body: "look at this\nbase", sensitive: false, attachment: picture }), { text: "look at this base" }, "the text when there is some");
  assert.deepEqual(messagePreview({ body: "", sensitive: true, attachment: picture }), { key: "friends.toast.sentPrivate" }, "the private rule is unchanged");
  assert.deepEqual(messagePreview({ body: "hi 😀", sensitive: false }), { text: "hi 😀" });
  assert.deepEqual(messagePreview({ body: "😀".repeat(200), sensitive: false }, 120), { text: "😀".repeat(120) }, "cut by code points, never inside an emoji");
});

test("a chat row re-renders when its file changes", () => {
  const picture = { id: "a".repeat(32), name: "shot.png", kind: "image", type: "image/png", size: 10, width: 4, height: 3, deleted: false };
  const [a] = chatItems([message(1, YOU, 1000, { body: "", attachment: picture })], ME);
  const [, b] = chatItems([message(1, YOU, 1000, { body: "", attachment: { ...picture } })], ME);
  const [, c] = chatItems([message(1, YOU, 1000, { body: "", attachment: { ...picture, deleted: true } })], ME);
  const [, d] = chatItems([message(1, YOU, 1000, { body: "" })], ME);
  const first = chatItems([message(1, YOU, 1000, { body: "", attachment: picture })], ME)[1];
  assert.equal(a.type, "day");
  assert.ok(sameChatRow(first, b), "the same file again: same row");
  assert.ok(!sameChatRow(first, c), "deleted since");
  assert.ok(!sameChatRow(first, d));
  const file = { path: "C:/x/a.png", name: "a.png", size: 10, kind: "image" as const, type: "image/png" };
  const pending = (extra: Partial<PendingMessage>): PendingMessage => ({ key: "p1", clientId: "c1", to: YOU, body: "", sensitive: false, at: 1000, failed: false, file, ...extra });
  const [, p] = chatItems([pending({})], ME);
  const [, q] = chatItems([pending({ failed: true, error: "too_large" })], ME);
  assert.ok(!sameChatRow(p, q), "a failed upload shows why");
});
