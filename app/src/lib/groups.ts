/*
 * Friends group chats and invite rewards as the interface sees them (src-tauri/src/social/groups.rs). Both are behind the
 * server's own switches (Backend 8600 `social_groups_enabled`, `invite_rewards_enabled`, off until go-live): the snapshot's
 * `groups.enabled` and the invite view's `enabled` say so, and nothing of either shows while they're off. Group ids and
 * UUIDs are 32 lowercase hex.
 */
import type { Attachment } from "./attachments.ts";
import type { MessageKey, Vars } from "./i18n";
import type { ChatMessage } from "./social";

export type GroupRole = "owner" | "admin" | "member";
export type GroupMember = { uuid: string; name: string; role: GroupRole; readUpTo: number };
/** What a system line says happened (a newer server may say more: shown plainly). */
export type GroupSystem = { event: string; by: string | null; byName: string | null; uuids: string[]; names: string[]; name: string | null };
export type GroupMessage = {
  id: number;
  group: string;
  from: string | null;
  fromName: string | null;
  kind: "text" | "system";
  body: string;
  sensitive: boolean;
  at: number | null;
  system?: GroupSystem;
  clientId?: string;
  attachment?: Attachment | null;
};
export type Group = {
  id: string;
  name: string;
  /** What older builds set as the picture (an emoji or `color:#rrggbb`). Never shown: a group is its members' heads. */
  icon: string;
  role: GroupRole;
  muted: boolean;
  members: GroupMember[];
  unread: number;
  last: GroupMessage | null;
  createdAt: number | null;
};
export type GroupChat = { messages: GroupMessage[]; loaded: boolean };
export type GroupsView = { enabled: boolean; list: Group[]; chats: Record<string, GroupChat> };

export const EMPTY_GROUPS: GroupsView = { enabled: false, list: [], chats: {} };

/** Friends to pick to make a group (the player is the third), and the most in one. */
export const GROUP_MIN_PICKED = 2;
export const GROUP_MAX_MEMBERS = 20;
export const GROUP_NAME_MAX = 32;

/** A group name as the server takes it: one line, 1 to 32 characters. */
export function cleanGroupName(name: string): string {
  return name.replace(/\s+/g, " ").trim();
}

export function groupNameOk(name: string): boolean {
  const n = [...cleanGroupName(name)].length;
  return n >= 1 && n <= GROUP_NAME_MAX;
}

/** A name made from the members picked, when the player gives none: "Alex, Kai & Noor", "Alex, Kai +3". */
export function defaultGroupName(names: string[]): string {
  if (names.length <= 3) {
    const joined = names.length > 1 ? `${names.slice(0, -1).join(", ")} & ${names[names.length - 1]}` : (names[0] ?? "");
    if ([...joined].length <= GROUP_NAME_MAX) return joined;
  }
  return `${names.slice(0, 2).join(", ")} +${names.length - 2}`.slice(0, GROUP_NAME_MAX);
}

/** Unread across groups that aren't muted (the sidebar's number). */
export function groupsUnread(groups: GroupsView | undefined): number {
  if (!groups?.enabled) return 0;
  return groups.list.reduce((sum, g) => sum + (g.muted ? 0 : g.unread), 0);
}

/**
 * How system lines say people: the player as a subject ("You made the group") and as an object ("Alex added you"),
 * a list in the language ("you, Kai and Noor"), and "2 others" past three names.
 */
export type SystemWords = { you: string; youObject: string; others: (count: number) => string; list: (names: string[]) => string };

/** A system line's words: the key and its names. `me`: the player. */
export function systemLine(system: GroupSystem, me: string, words: SystemWords): { key: MessageKey; vars: Vars } {
  const by = system.by === me ? words.you : (system.byName ?? "?");
  const named = (you: string) => {
    const names = system.uuids.map((u, i) => (u === me ? you : (system.names[i] ?? "?")));
    return names.length <= 3 ? words.list(names) : words.list([...names.slice(0, 2), words.others(names.length - 2)]);
  };
  const who = named(words.youObject);
  switch (system.event) {
    case "created":
      return { key: "groups.system.created", vars: { by } };
    case "added":
      return { key: "groups.system.added", vars: { by, who } };
    case "removed":
      return { key: "groups.system.removed", vars: { by, who } };
    case "left":
      return { key: "groups.system.left", vars: { by } };
    case "renamed":
      return { key: "groups.system.renamed", vars: { by, name: system.name ?? "" } };
    case "icon":
      return { key: "groups.system.icon", vars: { by } };
    case "admin":
      return { key: "groups.system.admin", vars: { by, who } };
    case "member":
      return { key: "groups.system.member", vars: { by, who } };
    case "owner":
      return { key: "groups.system.owner", vars: { who: system.uuids.length ? named(words.you) : by } };
    default:
      return { key: "groups.system.changed", vars: { by } };
  }
}

/** A group message as the chat's own rows read it (the DM chat's grouping and day rows apply as they are). */
export function asChatMessage(message: GroupMessage): ChatMessage {
  return {
    id: message.id,
    from: message.from ?? "",
    to: message.group,
    body: message.body,
    sensitive: message.sensitive,
    at: message.at,
    read: true,
    clientId: message.clientId,
    attachment: message.attachment ?? null,
  };
}

/** The others' text messages a member has read: who saw the player's last message ("Seen by Alex, Kai"). */
export function seenBy(group: Group, messageId: number, me: string): string[] {
  return group.members.filter((m) => m.uuid !== me && m.readUpTo >= messageId).map((m) => m.name);
}

/** May `me` (with `role`) remove `member`? The owner anyone; an admin plain members. */
export function canRemove(role: GroupRole, member: GroupMember, me: string): boolean {
  if (member.uuid === me) return false;
  return role === "owner" || (role === "admin" && member.role === "member");
}

/** Messages kept plus the ones confirmed since, oldest first, without repeats. */
export function mergeGroupMessages(...lists: GroupMessage[][]): GroupMessage[] {
  const byId = new Map<number, GroupMessage>();
  for (const list of lists) for (const m of list) byId.set(m.id, m);
  return [...byId.values()].sort((a, b) => a.id - b.id);
}


// ---------- invites ----------

export type Invited = { uuid: string; name: string; at: number | null; state: "playing" | "counted" | "not_counted"; playedSeconds: number; reason: string | null };
export type InviteTier = { tier: 1 | 3 | 5; merit: number; cosmetic: { id: string; name: string } | null; state: "locked" | "ready" | "claimed" };
export type InviteView = {
  enabled: boolean;
  code: string;
  link: string;
  neededSeconds: number;
  claimDays: number;
  counted: number;
  invited: Invited[];
  tiers: InviteTier[];
  canEnterCode: boolean;
  invitedBy: string | null;
};

export const INVITE_TIERS = [1, 3, 5] as const;

/** Said on the window when the server says the player's invites changed (FriendsProvider, the live "invite" event). */
export const INVITES_CHANGED = "flint:invites-changed";

/** Runs `fn` each time the player's invites change; returns the stop. */
export function onInvitesChanged(fn: () => void): () => void {
  window.addEventListener(INVITES_CHANGED, fn);
  return () => window.removeEventListener(INVITES_CHANGED, fn);
}

/** A code as typed or pasted (a whole link too): the 8 characters, upper case; null when it can't be one. */
export function cleanInviteCode(text: string): string | null {
  const last = text.trim().replace(/\/+$/, "").split("/").pop() ?? "";
  const code = last.replace(/[^A-Za-z0-9]/g, "").toUpperCase();
  return /^[A-HJ-NP-Z2-9]{8}$/.test(code) ? code : null;
}

/** Minutes left for an invited friend to count. */
export const minutesLeft = (friend: Invited, needed: number) => Math.max(0, Math.ceil((needed - friend.playedSeconds) / 60));
