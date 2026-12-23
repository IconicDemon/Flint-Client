import { test } from "node:test";
import assert from "node:assert/strict";
import { collectNotes, inviteOf, loadRead, markAllRead, markRead, saveRead, unreadCount, type NoteSources } from "./notifications.ts";
import type { ChatMessage } from "./social.ts";

const ME = "a".repeat(32);
const FRIEND = "b".repeat(32);
const NOW = Date.parse("2026-12-20T20:00:00Z");

const b64url = (o: unknown) => Buffer.from(JSON.stringify(o), "utf8").toString("base64url");
const invite = (over: Record<string, unknown> = {}) =>
  `Join my Minecraft world "Skyblock" (26.3)\nflint:invite:1:${b64url({ kind: "invite", id: "k3Jd9aQ2xP", world: "Skyblock", address: "abacus-ability.us.e4mc.link", mc: "26.3", expires: Math.floor(NOW / 1000) + 3600, friendsOnly: true, ...over })}`;
const msg = (id: number, from: string, body: string, at: number): ChatMessage => ({ id, from, to: from === ME ? FRIEND : ME, body, sensitive: false, at, read: false });

const base = (over: Partial<NoteSources> = {}): NoteSources => ({
  me: ME,
  requests: [],
  names: { [FRIEND]: "Alex" },
  conversations: {},
  gifts: [],
  rewardReady: null,
  update: null,
  now: NOW,
  ...over,
});

test("an invite is read only from the marker line, with every field checked", () => {
  assert.equal(inviteOf(invite())?.world, "Skyblock");
  assert.equal(inviteOf("hello"), null);
  assert.equal(inviteOf(invite({ address: "Bad Host!" })), null);
  assert.equal(inviteOf(invite({ mc: "26" })), null);
  assert.equal(inviteOf(invite({ world: "" })), null);
  assert.equal(inviteOf(invite({ expires: Date.now() })), null, "milliseconds are refused");
  assert.equal(inviteOf(invite({ address: "host:70000" })), null);
  assert.equal(inviteOf(`${invite()}\nmore text`), null, "the marker must be the last line");
});

test("open invites from friends become notes; closed, expired and own ones don't", () => {
  const open = collectNotes(base({ conversations: { [FRIEND]: { messages: [msg(1, FRIEND, invite(), NOW - 60_000)] } } }));
  assert.deepEqual(open.map((n) => [n.kind, n.id]), [["invite", "invite:k3Jd9aQ2xP"]]);
  assert.equal(open[0].kind === "invite" && open[0].name, "Alex");

  const closed = collectNotes(base({ conversations: { [FRIEND]: { messages: [msg(1, FRIEND, invite(), NOW - 60_000), msg(2, FRIEND, invite({ kind: "closed" }), NOW - 30_000)] } } }));
  assert.equal(closed.length, 0);

  const expired = collectNotes(base({ conversations: { [FRIEND]: { messages: [msg(1, FRIEND, invite({ expires: Math.floor(NOW / 1000) - 1 }), NOW - 60_000)] } } }));
  assert.equal(expired.length, 0);

  const mine = collectNotes(base({ conversations: { [FRIEND]: { messages: [msg(1, ME, invite(), NOW - 60_000)] } } }));
  assert.equal(mine.length, 0);
});

test("requests, recent gifts, the reward and the update, newest first with the undated ones on top", () => {
  const notes = collectNotes(
    base({
      requests: [{ id: 7, uuid: FRIEND, name: "Alex", at: NOW - 3_600_000 }],
      gifts: [
        { cosmeticId: "c1", name: "Frost Cape", gift: true, giftFrom: "Sam", grantedAt: new Date(NOW - 60_000).toISOString() },
        { cosmeticId: "c2", name: "Old Cape", gift: true, giftFrom: "Sam", grantedAt: new Date(NOW - 40 * 86_400_000).toISOString() },
        { cosmeticId: "c3", name: "Bought Cape", gift: false, grantedAt: new Date(NOW).toISOString() },
      ],
      rewardReady: { day: "2026-12-20", amount: 10 },
      update: "1.0.9",
    }),
  );
  assert.deepEqual(
    notes.map((n) => n.id),
    ["update:1.0.9", "reward:2026-12-20", "gift:c1", "request:7"],
  );
});

test("mark all read, then a new note is the only unread one; read ids are kept per account", () => {
  const first = collectNotes(base({ requests: [{ id: 1, uuid: FRIEND, name: "Alex", at: NOW }] }));
  const read = markAllRead(first, []);
  assert.equal(unreadCount(first, read), 0);
  const later = collectNotes(base({ requests: [{ id: 1, uuid: FRIEND, name: "Alex", at: NOW }, { id: 2, uuid: FRIEND, name: "Alex", at: NOW + 1 }] }));
  assert.equal(unreadCount(later, read), 1);
  assert.deepEqual(markRead("request:2", read), ["request:1", "request:2"]);

  const box = new Map<string, string>();
  const storage = { getItem: (k: string) => box.get(k) ?? null, setItem: (k: string, v: string) => void box.set(k, v) };
  saveRead(ME, read, storage);
  assert.deepEqual(loadRead(ME, storage), ["request:1"]);
  assert.deepEqual(loadRead(FRIEND, storage), []);
  assert.deepEqual(loadRead(null, storage), []);
});
