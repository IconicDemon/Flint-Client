/*
 * The top bar's notifications (features/shell/NotificationsBell.tsx, 1.0.9): only what the launcher already receives,
 * gathered into one list. Friend requests (the Friends snapshot), world invites (a friend's chat message carrying the
 * 1.0.9 invite marker, redesign-109 invite-message.md), Store gifts (owned items marked as a gift), the daily Merit
 * reward waiting to be collected, and a Flint update. What was read is kept on this computer. Pure, so it is tested.
 */
import type { ChatMessage, FriendRequest } from "./social.ts";

export type NoteKind = "request" | "invite" | "gift" | "reward" | "update";

export type Note =
  | { id: string; kind: "request"; at: number | null; requestId: number | string; uuid: string; name: string }
  | { id: string; kind: "invite"; at: number | null; uuid: string; name: string; world: string; mc: string; expires: number }
  | { id: string; kind: "gift"; at: number | null; from: string; item: string; cosmeticId: string }
  | { id: string; kind: "reward"; at: number | null; amount: number }
  | { id: string; kind: "update"; at: number | null; version: string };

/** An owned Store item that came as a gift (lib/storeSync.ts `StoreItem`: `gift`, `giftFrom`, `grantedAt`). */
export type GiftSource = { cosmeticId: string; name: string; gift?: boolean; giftFrom?: string | null; grantedAt?: string | null };

export type NoteSources = {
  /** The player's own UUID (their sent invites are never a notification). */
  me: string | null;
  requests: readonly FriendRequest[];
  /** Friends' names by UUID, for the invites' senders. */
  names: Readonly<Record<string, string>>;
  conversations: Readonly<Record<string, { messages: readonly ChatMessage[] }>>;
  gifts: readonly GiftSource[];
  /** Today's daily reward is open and not collected: what it gives; null otherwise. */
  rewardReady: { day: string; amount: number } | null;
  /** A newer Flint is published; null otherwise. */
  update: string | null;
  now: number;
};

/** The newest this many, at most. */
export const MAX_NOTES = 30;
/** Gifts older than this are not news any more. */
const GIFT_DAYS = 14;
const DAY = 86_400_000;

const INVITE_MARK = "flint:invite:1:";
const INVITE_ID = /^[A-Za-z0-9_-]{8,64}$/;
const ADDRESS = /^[a-z0-9.-]{1,253}(:[0-9]{1,5})?$/;
const MC = /^[0-9]+(\.[0-9]+){1,2}$/;

type InvitePayload = { kind: "invite" | "closed"; id: string; world: string; address: string; mc: string; expires: number; friendsOnly: boolean };

function base64UrlText(data: string): string | null {
  if (!/^[A-Za-z0-9_-]+$/.test(data)) return null;
  try {
    const b64 = data.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((data.length + 3) % 4);
    const bin = atob(b64);
    const bytes = Uint8Array.from(bin, (c) => c.charCodeAt(0));
    return new TextDecoder("utf-8", { fatal: true }).decode(bytes);
  } catch {
    return null;
  }
}

/** A chat message's world invite (invite-message.md sections 1 and 3), or null when it is an ordinary message. */
export function inviteOf(body: string): InvitePayload | null {
  const last = body.split("\n").pop() ?? "";
  if (!last.startsWith(INVITE_MARK)) return null;
  const text = base64UrlText(last.slice(INVITE_MARK.length));
  if (!text) return null;
  let p: unknown;
  try {
    p = JSON.parse(text);
  } catch {
    return null;
  }
  if (!p || typeof p !== "object" || Array.isArray(p)) return null;
  const o = p as Record<string, unknown>;
  const ok =
    (o.kind === "invite" || o.kind === "closed") &&
    typeof o.id === "string" &&
    INVITE_ID.test(o.id) &&
    typeof o.world === "string" &&
    o.world.trim().length > 0 &&
    [...o.world].length <= 48 &&
    typeof o.address === "string" &&
    ADDRESS.test(o.address) &&
    typeof o.mc === "string" &&
    MC.test(o.mc) &&
    typeof o.expires === "number" &&
    Number.isInteger(o.expires) &&
    o.expires > 0 &&
    o.expires < 1e11 &&
    typeof o.friendsOnly === "boolean";
  if (!ok) return null;
  const port = (o.address as string).split(":")[1];
  if (port !== undefined && (Number(port) < 1 || Number(port) > 65535)) return null;
  return o as unknown as InvitePayload;
}

/** Everything to show, newest first (undated ones, the reward and the update, on top), at most `MAX_NOTES`. */
export function collectNotes(src: NoteSources): Note[] {
  const notes: Note[] = [];
  if (src.update) notes.push({ id: `update:${src.update}`, kind: "update", at: null, version: src.update });
  if (src.rewardReady) notes.push({ id: `reward:${src.rewardReady.day}`, kind: "reward", at: null, amount: src.rewardReady.amount });

  for (const r of src.requests) notes.push({ id: `request:${r.id}`, kind: "request", at: r.at, requestId: r.id, uuid: r.uuid, name: r.name });

  // Open invites from friends: the newest message per session id decides (a "closed" one ends it), never the player's own.
  const sessions = new Map<string, { from: string; at: number | null; payload: InvitePayload }>();
  for (const [friend, conversation] of Object.entries(src.conversations)) {
    for (const m of conversation.messages) {
      if (m.from === src.me || m.from !== friend) continue;
      const payload = inviteOf(m.body);
      if (!payload) continue;
      const seen = sessions.get(payload.id);
      if (!seen || (m.at ?? 0) >= (seen.at ?? 0)) sessions.set(payload.id, { from: m.from, at: m.at, payload });
    }
  }
  for (const [id, s] of sessions) {
    if (s.payload.kind !== "invite" || s.payload.expires * 1000 <= src.now) continue;
    notes.push({ id: `invite:${id}`, kind: "invite", at: s.at, uuid: s.from, name: src.names[s.from] ?? "", world: s.payload.world, mc: s.payload.mc, expires: s.payload.expires });
  }

  for (const g of src.gifts) {
    if (!g.gift) continue;
    const at = g.grantedAt ? Date.parse(g.grantedAt) : NaN;
    if (Number.isNaN(at) || src.now - at > GIFT_DAYS * DAY) continue;
    notes.push({ id: `gift:${g.cosmeticId}`, kind: "gift", at, from: g.giftFrom ?? "", item: g.name, cosmeticId: g.cosmeticId });
  }

  const when = (n: Note) => (n.at === null ? Number.POSITIVE_INFINITY : n.at);
  return notes.sort((a, b) => when(b) - when(a)).slice(0, MAX_NOTES);
}

/** What was read, kept on this computer: the notes' ids (a new request, gift or version is a new id). */
export type ReadNotes = readonly string[];
/** Kept ids, at most (the oldest are dropped first). */
const MAX_READ = 300;

export const unreadCount = (notes: readonly Note[], read: ReadNotes): number => notes.filter((n) => !read.includes(n.id)).length;

/** Every note shown counts as read; ids no longer shown are kept a while, so a note that comes back stays read. */
export function markAllRead(notes: readonly Note[], read: ReadNotes): string[] {
  const next = [...read.filter((id) => !notes.some((n) => n.id === id)), ...notes.map((n) => n.id)];
  return next.slice(-MAX_READ);
}

export function markRead(id: string, read: ReadNotes): string[] {
  return read.includes(id) ? [...read] : [...read, id].slice(-MAX_READ);
}

const STORAGE_KEY = "flint.notifications.read.v1";

/** The read ids for an account (each account has its own requests and gifts). */
export function loadRead(account: string | null, storage: Pick<Storage, "getItem"> | null = globalThis.localStorage ?? null): string[] {
  if (!account || !storage) return [];
  try {
    const all = JSON.parse(storage.getItem(STORAGE_KEY) ?? "{}") as Record<string, unknown>;
    const list = all[account];
    return Array.isArray(list) ? list.filter((x): x is string => typeof x === "string").slice(-MAX_READ) : [];
  } catch {
    return [];
  }
}

export function saveRead(account: string | null, read: ReadNotes, storage: Pick<Storage, "getItem" | "setItem"> | null = globalThis.localStorage ?? null): void {
  if (!account || !storage) return;
  try {
    const all = JSON.parse(storage.getItem(STORAGE_KEY) ?? "{}") as Record<string, unknown>;
    all[account] = read.slice(-MAX_READ);
    storage.setItem(STORAGE_KEY, JSON.stringify(all));
  } catch {
    // Storage full or blocked: the read marks last until Flint closes.
  }
}
