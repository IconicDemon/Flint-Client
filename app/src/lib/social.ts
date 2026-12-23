/*
 * Friends as the interface sees it: the backend's snapshot and events (src-tauri/src/social.rs), and the pure helpers
 * the Friends page and its notifications share. Times are milliseconds since the epoch; UUIDs are 32 lowercase hex.
 */
import { attachmentPreviewKey, type Attachment, type CheckedFile } from "./attachments.ts";
import { groupsUnread, type GroupMessage, type GroupsView } from "./groups.ts";
import type { MessageKey } from "./i18n";

export type FriendStatus = "online" | "busy" | "away" | "offline";
export type MyStatus = "online" | "busy" | "away" | "invisible";

/** Who sees when the player was last on, and who may send them Store gifts (src-tauri social.rs LAST_SEEN, GIFTS). */
export type LastSeenRule = "friends" | "nobody";
export type GiftsRule = "everyone" | "friends" | "nobody";
export const LAST_SEEN_RULES: readonly LastSeenRule[] = ["friends", "nobody"];
export const GIFTS_RULES: readonly GiftsRule[] = ["everyone", "friends", "nobody"];
/** `lastSeen` and `gifts` come only from a Friends server that has those settings (none: the row isn't offered). */
export type Me = { uuid: string; name: string; status: MyStatus; allowRequests: boolean; lastSeen?: LastSeenRule; gifts?: GiftsRule };
export type Friend = { uuid: string; name: string; status: FriendStatus; inGame: boolean; lastSeen: number | null; pinned: boolean; since: number | null; unread: number };
export type FriendRequest = { id: number | string; uuid: string; name: string; at: number | null };
/**
 * `clientId`: the sender's id for it, when the server says (the sender's "sending" copy is replaced by it). `attachment`:
 * the file sent with it (lib/attachments.ts); its `body` may then be empty.
 */
export type ChatMessage = { id: number; from: string; to: string; body: string; sensitive: boolean; at: number | null; read: boolean; clientId?: string; attachment?: Attachment | null };
export type Conversation = { messages: ChatMessage[]; loaded: boolean };
export type SocialPhase = "signed_out" | "connecting" | "unavailable" | "ready" | "error";

export type SocialSnapshot = {
  /** This build knows where Friends lives. */
  configured: boolean;
  phase: SocialPhase;
  account: string | null;
  me: Me | null;
  friends: Friend[];
  incoming: FriendRequest[];
  outgoing: FriendRequest[];
  conversations: Record<string, Conversation>;
  /** The last sync failed for want of a network: what's shown is the last state. */
  offline: boolean;
  error: string | null;
  syncedAt: number | null;
  focus: string | null;
  /** The list shown is the last run's, kept on this computer, until the first sync: no status in it is live. */
  stale: boolean;
  /** The Flint Store's push socket is open: what friends do arrives at once. */
  live: boolean;
  /** Friends typing to the player now. */
  typing: string[];
  /** Group chats (lib/groups.ts): only the open group's chat is carried; `enabled` false while the server has them off. */
  groups?: GroupsView;
};

export type SocialEvent =
  | { kind: "request"; id: number | string; uuid: string; name: string }
  | { kind: "accepted"; uuid: string; name: string }
  | { kind: "message"; name: string; message: ChatMessage }
  | { kind: "online"; uuid: string; name: string; status: FriendStatus }
  | { kind: "groupMessage"; group: string; title: string; name: string; message: GroupMessage }
  /** Someone used the player's invite: signed up with it ("joined"), played a while ("progress"), or counts now. */
  | {
      kind: "invite";
      uuid: string;
      name: string;
      state: "joined" | "progress" | "counted" | "not_counted";
      /** Where the player stands now (friends who count, and the 1 / 3 / 5 steps), when the server said. */
      count?: number | null;
      tiers?: { at: number; merit: number; state: "locked" | "ready" | "claimed" }[];
    };

export type SearchPlayer = { uuid: string; name: string; relation: "none" | "friend" | "incoming" | "outgoing" | "self"; accepts: boolean };

/** A file on its way with a message: the checked file on this computer. */
export type PendingFile = Required<Pick<CheckedFile, "path" | "name" | "size" | "kind" | "type">>;

/**
 * A message on its way: shown at once, and replaced by the real one when the server has it. `clientId` goes with every
 * try, so a retry after a timeout is never stored twice (and a file already uploaded isn't uploaded again).
 */
export type PendingMessage = { key: string; clientId: string; to: string; body: string; sensitive: boolean; at: number; failed: boolean; file?: PendingFile; error?: string; /** To a group: `to` is its id. */ group?: boolean };

export const EMPTY_SNAPSHOT: SocialSnapshot = {
  configured: true,
  phase: "connecting",
  account: null,
  me: null,
  friends: [],
  incoming: [],
  outgoing: [],
  conversations: {},
  offline: false,
  error: null,
  syncedAt: null,
  focus: null,
  stale: false,
  live: false,
  typing: [],
};

export const MAX_MESSAGE = 1000;
/** The counter shows from here. */
export const COUNTER_FROM = 900;

/** A Minecraft name as Mojang allows it. */
export const isPlayerName = (name: string) => /^[A-Za-z0-9_]{1,16}$/.test(name);

/** Pending requests and unread messages (groups not muted too): the number on the sidebar's Friends button. */
export function badgeCount(snapshot: SocialSnapshot | null): number {
  if (!snapshot || snapshot.phase === "signed_out") return 0;
  return snapshot.incoming.length + snapshot.friends.reduce((sum, f) => sum + f.unread, 0) + groupsUnread(snapshot.groups);
}

const STATUS_ORDER: Record<FriendStatus, number> = { online: 0, busy: 1, away: 2, offline: 3 };
const byName = (a: Friend, b: Friend) => a.name.localeCompare(b.name, undefined, { sensitivity: "base" });

/** Pinned (online ones first), then online, busy and away, then offline (most recently seen first). */
export function friendSections(friends: Friend[]): { pinned: Friend[]; online: Friend[]; offline: Friend[] } {
  const pinned = friends.filter((f) => f.pinned).sort((a, b) => STATUS_ORDER[a.status] - STATUS_ORDER[b.status] || byName(a, b));
  const rest = friends.filter((f) => !f.pinned);
  const online = rest.filter((f) => f.status !== "offline").sort((a, b) => Number(b.inGame) - Number(a.inGame) || STATUS_ORDER[a.status] - STATUS_ORDER[b.status] || byName(a, b));
  const offline = rest.filter((f) => f.status === "offline").sort((a, b) => (b.lastSeen ?? 0) - (a.lastSeen ?? 0) || byName(a, b));
  return { pinned, online, offline };
}

/** The dot's colour class for a status. */
export const statusTone = (status: FriendStatus | MyStatus) => (status === "invisible" ? "offline" : status);

/** The label of a friend's status ("In game" while they play). The offline label gets "· 2 h ago" from the caller. */
export function statusKey(friend: Pick<Friend, "status" | "inGame">): MessageKey {
  if (friend.status === "offline") return "friends.status.offline";
  if (friend.inGame) return "friends.status.inGame";
  return friend.status === "busy" ? "friends.status.busy" : friend.status === "away" ? "friends.status.away" : "friends.status.online";
}

export const MY_STATUS_KEYS: Record<MyStatus, MessageKey> = {
  online: "friends.status.online",
  busy: "friends.status.busy",
  away: "friends.status.away",
  invisible: "friends.status.invisible",
};

/** What the backend's error codes say. Anything else is the generic "didn't work". */
export const ERROR_KEYS: Record<string, MessageKey> = {
  offline: "friends.errors.offline",
  not_on_flint: "friends.errors.notOnFlint",
  not_accepting: "friends.errors.notAccepting",
  already_friends: "friends.errors.alreadyFriends",
  already_sent: "friends.errors.alreadySent",
  self: "friends.errors.self",
  too_many: "friends.errors.tooMany",
  rate_limited: "friends.errors.rateLimited",
  not_found: "friends.errors.notFound",
  not_friends: "friends.errors.notFriends",
  empty: "friends.errors.empty",
  too_long: "friends.errors.tooLong",
  mojang: "friends.errors.mojang",
  account: "friends.errors.account",
  unverified: "friends.errors.mojang",
  invalid: "friends.errors.generic",
};

export const errorKey = (code: unknown): MessageKey => (typeof code === "string" && ERROR_KEYS[code]) || "friends.errors.generic";

/**
 * What a note or a list says for a message: a private one never shows its text, one with a file and no text says what was
 * sent ("Sent a picture"), else the text on one line (at most `max` characters).
 */
export function messagePreview(message: Pick<ChatMessage, "body" | "sensitive" | "attachment">, max = 120): { key: MessageKey } | { text: string } {
  if (message.sensitive) return { key: "friends.toast.sentPrivate" };
  const text = message.body.replace(/\s+/g, " ").trim();
  if (!text && message.attachment) return { key: attachmentPreviewKey(message.attachment) };
  return { text: Array.from(text).slice(0, max).join("") };
}

/** Where "Send a gift" goes: the Store's cosmetics, set up as a gift for this friend. */
export function giftUrl(storeUrl: string, uuid: string, name: string): string {
  const base = storeUrl.replace(/\/+$/, "");
  return `${base}/cosmetics/?for=gift&to=${encodeURIComponent(uuid.replace(/-/g, ""))}&toName=${encodeURIComponent(name)}`;
}

/** The conversation as shown: the backend's messages, older pages, sends already confirmed; by id, no repeats. */
export function mergeMessages(...lists: ChatMessage[][]): ChatMessage[] {
  const byId = new Map<number, ChatMessage>();
  for (const list of lists) for (const m of list) byId.set(m.id, m);
  return Array.from(byId.values()).sort((a, b) => a.id - b.id);
}

/**
 * The sends to `to` still shown as on their way: one whose message arrived already (pushed back before its own answer came,
 * or stored although its answer never came) shows once, as the real message; a failed one stays, to retry or discard.
 */
export function unsent(pending: PendingMessage[], messages: ChatMessage[], to: string): PendingMessage[] {
  const arrived = new Set(messages.map((m) => m.clientId).filter((id): id is string => !!id));
  return pending.filter((p) => p.to === to && !arrived.has(p.clientId));
}

/** Messages close together from one person form a group; their time shows once, under the last of them. */
const GROUP_GAP_MS = 5 * 60_000;

export type ChatItem =
  | { type: "day"; key: string; at: number }
  | { type: "message"; key: string; message: ChatMessage | PendingMessage; mine: boolean; first: boolean; last: boolean };

const dayOf = (ms: number) => {
  const d = new Date(ms);
  return `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`;
};

const isPending = (m: ChatMessage | PendingMessage): m is PendingMessage => "key" in m;
const senderOf = (m: ChatMessage | PendingMessage, me: string) => (isPending(m) ? me : m.from);
const timeOf = (m: ChatMessage | PendingMessage, fallback: number) => m.at ?? fallback;

/**
 * A message row's key: the sender's id for a send (on its way, then the real message that replaces it), so the row stays
 * the same row when the answer comes (no second entrance, no jump); else the message's id.
 */
export const rowKey = (m: ChatMessage | PendingMessage): string => (isPending(m) || m.clientId ? `c${m.clientId}` : `m${m.id}`);

/** The chat as rows: a separator for each day, and each message with its place in its group. */
export function chatItems(messages: (ChatMessage | PendingMessage)[], me: string): ChatItem[] {
  const items: ChatItem[] = [];
  let lastDay = "";
  let previous: ChatMessage | PendingMessage | null = null;
  let previousAt = 0;
  for (const message of messages) {
    const at = timeOf(message, previousAt);
    const day = dayOf(at);
    const newDay = day !== lastDay;
    if (newDay) {
      items.push({ type: "day", key: `day-${day}`, at });
      lastDay = day;
    }
    const sender = senderOf(message, me);
    const continues = !!previous && !newDay && senderOf(previous, me) === sender && at - previousAt < GROUP_GAP_MS;
    if (continues) {
      const before = items[items.length - 1];
      if (before.type === "message") before.last = false;
    }
    items.push({ type: "message", key: rowKey(message), message, mine: sender === me, first: !continues, last: true });
    previous = message;
    previousAt = at;
  }
  return items;
}

export { isPending };

/** The chat renders the newest `CHAT_WINDOW` rows; scrolling up reveals `CHAT_WINDOW_STEP` more at a time. */
export const CHAT_WINDOW = 80;
export const CHAT_WINDOW_STEP = 30;
/** `firstKey` for "everything from the top" (after an older page loads). */
export const WINDOW_TOP = "\0top";

/**
 * Where the rendered rows start. `firstKey` is the row the window was pinned to (null: not yet): it stays put as new
 * messages arrive below and older ones load above, so nothing on screen moves; there are always at least `size` rows
 * when the chat has them.
 */
export function windowStart(items: { key: string }[], firstKey: string | null, size = CHAT_WINDOW): number {
  const newest = Math.max(0, items.length - size);
  if (firstKey === WINDOW_TOP) return 0;
  const at = firstKey === null ? -1 : items.findIndex((item) => item.key === firstKey);
  return at < 0 ? newest : Math.min(at, newest);
}

/** Same look, same row: a chat row re-renders only when what it shows changed. */
export function sameChatRow(a: ChatItem, b: ChatItem): boolean {
  if (a === b) return true;
  if (a.type !== b.type || a.key !== b.key) return false;
  if (a.type === "day" || b.type === "day") return a.type === "day" && b.type === "day" && dayOf(a.at) === dayOf(b.at);
  const x = a.message;
  const y = b.message;
  return (
    a.mine === b.mine &&
    a.first === b.first &&
    a.last === b.last &&
    x.body === y.body &&
    x.sensitive === y.sensitive &&
    x.at === y.at &&
    isPending(x) === isPending(y) &&
    (!isPending(x) || (x.failed === (y as PendingMessage).failed && x.error === (y as PendingMessage).error && x.file === (y as PendingMessage).file)) &&
    sameAttachment(isPending(x) ? undefined : x.attachment, isPending(y) ? undefined : y.attachment)
  );
}

const sameAttachment = (a: Attachment | null | undefined, b: Attachment | null | undefined) => a === b || (!!a && !!b && a.id === b.id && a.deleted === b.deleted && a.name === b.name);

/** Same look, same row: a friend in the list re-renders only when what it shows changed. */
export function sameFriend(a: Friend, b: Friend): boolean {
  return a === b || (a.uuid === b.uuid && a.name === b.name && a.status === b.status && a.inGame === b.inGame && a.lastSeen === b.lastSeen && a.pinned === b.pinned && a.unread === b.unread);
}
