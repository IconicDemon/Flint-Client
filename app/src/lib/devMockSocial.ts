// Browser-only development stand-in for Friends (src-tauri/src/social.rs), used by devMock.ts. Never bundled into
// production builds. `?friends` gives six friends (one pinned, one in game, one with unread messages, one private message),
// two requests received and one sent; `?friends=empty|unavailable|connecting|offline|build` shows the other states, and
// `&friendsToast` sends a request and a message a moment after start-up. Without `friends`, the server isn't live yet.
// Chat files: Kestrel's chat has pictures, a schematic, a resource pack, a log and a file no longer there, with emoji. The
// paperclip "picks" files in turn (a picture, a pack, then a program that is refused); `window.flintMockDrop("drop",
// [path])` drops one. Uploads move at about 1 MB a second (`&friendsSlowUpload`: 25 s, for screenshots); a name with
// "fail" fails at half way (storage_error), "slow" is refused (rate_limited), "huge" is too large, "empty" is empty.
// `&friendsNoFiles`: a Store without the attachment routes yet (the first send answers "unavailable", then files are off).
// `&groups`: the server has group chats and invite rewards on (lib/groups.ts): three groups (one owned, one with unread
// messages, one muted) and an invite card with one friend counted and the first reward ready.
import type { Attachment, AttachKind, CheckedFile, UploadView } from "./attachments";
import type { Group, GroupMember, GroupMessage, GroupSystem, InviteView } from "./groups";
import type { ChatMessage, Friend, FriendRequest, Me, SearchPlayer, SocialSnapshot } from "./social";

type Emit = (event: string, payload: unknown) => void;
type Player = { uuid: string; name: string; colors: [hair: string, skin: string, eyes: string] };

const P = (uuid: string, name: string, hair: string, skin: string, eyes: string): Player => ({ uuid, name, colors: [hair, skin, eyes] });
const KESTREL = P("1a2b3c4d5e6f40718293a4b5c6d7e8f1", "Kestrel", "#3b2a20", "#d9a27a", "#4a7bd0");
const ASHWYN = P("2b3c4d5e6f7041829304b5c6d7e8f9a2", "Ashwyn", "#c9c3b8", "#e3b48e", "#3c8a5a");
const PIXELMOSS = P("3c4d5e6f708142939405c6d7e8f9a0b3", "Pixelmoss", "#4f7a3a", "#c98f66", "#2d2d2d");
const COPPERLEAF = P("4d5e6f70819243a4a516d7e8f9a0b1c4", "Copperleaf", "#b5652d", "#f0c9a5", "#5a3b22");
const RUNE = P("5e6f708192a344b5b627e8f9a0b1c2d5", "Rune_Wright", "#1d1d24", "#8d5a3c", "#d8d8e0");
const TIDE = P("6f708192a3b445c6c738f9a0b1c2d3e6", "Tidecaller", "#2c5a7a", "#e6bc98", "#2e6fb0");
const EMBERLYNN = P("7a8192a3b4c546d7d849a0b1c2d3e4f7", "Emberlynn", "#a8452c", "#efc3a0", "#6b4a2e");
const QUARTZITE = P("8b92a3b4c5d647e8e95ab1c2d3e4f5a8", "Quartzite", "#e8e2d6", "#c08b68", "#8a5cc0");
const NOMAD = P("9ca3b4c5d6e748f9fa6bc2d3e4f5a6b9", "Nether_Nomad", "#5a1f1f", "#b77a55", "#e0a040");
const MOSSY = P("adb4c5d6e7f849a0ab7cd3e4f5a6b7ca", "Mossy_Bricks", "#59654a", "#d3a07c", "#3d3d3d");
const LANTERN = P("bec5d6e7f8a94ab1bc8de4f5a6b7c8db", "Lanternfish", "#2a3b4c", "#e2b593", "#d9a441");
const PLAYERS = [KESTREL, ASHWYN, PIXELMOSS, COPPERLEAF, RUNE, TIDE, EMBERLYNN, QUARTZITE, NOMAD, MOSSY, LANTERN];

const MIN = 60_000;
const HOUR = 60 * MIN;
const DAY = 24 * HOUR;

/** A small face on a 64×64 skin: hair, skin, two eyes and a mouth, enough for a head in the list. */
const skins = new Map<string, string>();
export function demoSkin(uuid: string): string | null {
  const player = PLAYERS.find((p) => p.uuid === uuid);
  if (!player) return null;
  if (!skins.has(uuid)) {
    const [hair, skin, eyes] = player.colors;
    const c = document.createElement("canvas");
    c.width = c.height = 64;
    const g = c.getContext("2d")!;
    const px = (x: number, y: number, w: number, h: number, color: string) => {
      g.fillStyle = color;
      g.fillRect(x, y, w, h);
    };
    px(8, 8, 8, 8, skin);
    px(8, 8, 8, 2, hair);
    px(8, 10, 1, 2, hair);
    px(15, 10, 1, 2, hair);
    px(9, 12, 2, 1, "#f4f1ea");
    px(13, 12, 2, 1, "#f4f1ea");
    px(10, 12, 1, 1, eyes);
    px(13, 12, 1, 1, eyes);
    px(11, 14, 2, 1, "rgba(60,30,20,0.55)");
    px(9, 13, 1, 1, "rgba(0,0,0,0.06)");
    skins.set(uuid, c.toDataURL("image/png"));
  }
  return skins.get(uuid)!;
}

/** A made-up picture for the chat: a blocky landscape (`seed` changes the sky), as PNG bytes. */
async function demoPicture(w: number, h: number, seed: number): Promise<ArrayBuffer> {
  const c = document.createElement("canvas");
  c.width = w;
  c.height = h;
  const g = c.getContext("2d")!;
  const sky = g.createLinearGradient(0, 0, 0, h);
  sky.addColorStop(0, seed % 2 ? "#f6a96b" : "#6fb6e8");
  sky.addColorStop(1, seed % 2 ? "#f3d9a6" : "#cbe8f6");
  g.fillStyle = sky;
  g.fillRect(0, 0, w, h);
  g.fillStyle = seed % 2 ? "#fff1c9" : "#fffbe6";
  g.fillRect(w * 0.72, h * 0.16, h * 0.14, h * 0.14);
  const block = Math.max(8, Math.round(w / 40));
  for (let x = 0; x < w; x += block) {
    const ground = Math.round((h * 0.62 + Math.sin(x / (w / 6) + seed) * h * 0.08) / block) * block;
    g.fillStyle = "#5d9b3f";
    g.fillRect(x, ground, block, block);
    g.fillStyle = "#7a5534";
    g.fillRect(x, ground + block, block, h - ground);
    g.fillStyle = "rgba(0,0,0,0.08)";
    g.fillRect(x, ground + block * 3, block, h);
    if ((x / block) % 9 === 3) {
      g.fillStyle = "#6b4a2b";
      g.fillRect(x, ground - block * 3, block, block * 3);
      g.fillStyle = "#3f7d34";
      g.fillRect(x - block, ground - block * 5, block * 3, block * 2);
    }
  }
  const blob = await new Promise<Blob>((r) => c.toBlob((b) => r(b!), "image/png"));
  return blob.arrayBuffer();
}

const MB = 1024 * 1024;

export function createSocialMock(params: URLSearchParams, me: () => { uuid: string; name: string } | null, emit: Emit) {
  const mode = params.get("friends");
  const demo = mode === "";
  const now = Date.now();
  let nextId = 5000;
  let focus: string | null = null;
  let my: Me | null = null;

  const friend = (p: Player, extra: Partial<Friend>): Friend => ({ uuid: p.uuid, name: p.name, status: "online", inGame: false, lastSeen: null, pinned: false, since: now - 40 * DAY, unread: 0, ...extra });
  let friends: Friend[] = demo
    ? [
        friend(KESTREL, { pinned: true }),
        friend(ASHWYN, { inGame: true }),
        friend(PIXELMOSS, { status: "away", unread: 3 }),
        friend(COPPERLEAF, { status: "busy" }),
        friend(RUNE, { status: "offline", lastSeen: now - 2 * HOUR }),
        friend(TIDE, { status: "offline", lastSeen: now - 3 * DAY }),
      ]
    : [];
  let incoming: FriendRequest[] = demo
    ? [
        { id: 71, uuid: EMBERLYNN.uuid, name: EMBERLYNN.name, at: now - 20 * MIN },
        { id: 72, uuid: QUARTZITE.uuid, name: QUARTZITE.name, at: now - DAY },
      ]
    : [];
  let outgoing: FriendRequest[] = demo ? [{ id: 73, uuid: NOMAD.uuid, name: NOMAD.name, at: now - 2 * DAY }] : [];

  const conversations: Record<string, ChatMessage[]> = {};
  // Chat files: what each attachment is, and how to make its bytes.
  const files = new Map<string, { attachment: Attachment; bytes: () => Promise<ArrayBuffer> }>();
  let nextFile = 1;
  const file = (name: string, kind: AttachKind | string, type: string, size: number, extra: Partial<Attachment> = {}, bytes?: () => Promise<ArrayBuffer>): Attachment => {
    const id = (nextFile++).toString(16).padStart(32, "f");
    const attachment: Attachment = { id, name, kind, type, size, width: null, height: null, deleted: false, ...extra };
    files.set(id, { attachment, bytes: bytes ?? (async () => new TextEncoder().encode(`${name}\n`).buffer as ArrayBuffer) });
    return attachment;
  };
  const LOG = "[19:42:01] [Server thread/INFO]: Starting minecraft server version 1.21.4\n[19:42:03] [Server thread/INFO]: Preparing level \"world\"\n[19:42:07] [Server thread/INFO]: Done (3.912s)! For help, type \"help\"\n[19:44:18] [Server thread/WARN]: Can't keep up! Is the server overloaded? Running 2104ms or 42 ticks behind\n";
  const say = (with_: Player, mine: boolean, ago: number, body: string, extra: Partial<ChatMessage> = {}) => {
    const self = me()?.uuid ?? "";
    (conversations[with_.uuid] ??= []).push({ id: nextId++, from: mine ? self : with_.uuid, to: mine ? with_.uuid : self, body, sensitive: false, at: now - ago, read: true, ...extra });
  };
  if (demo) {
    const yesterday = (h: number, m: number) => {
      const d = new Date(now - DAY);
      d.setHours(h, m, 0, 0);
      return now - d.getTime();
    };
    say(ASHWYN, false, 3 * DAY, "thanks for the help with the farm, it's working");
    say(RUNE, false, yesterday(20, 12), "can you hop on my alt for the event? here's the login");
    say(RUNE, false, yesterday(20, 12) - 20_000, "rune_alt:Sunset42", { sensitive: true });
    say(RUNE, true, yesterday(20, 15), "ok, just this once. change it after, and never send that in chat again");
    say(KESTREL, false, yesterday(21, 40), "gg, that bedwars run was clean");
    say(KESTREL, true, yesterday(21, 41), "the bridge clutch at the end though");
    say(KESTREL, true, yesterday(21, 41) - 30_000, "same time tomorrow?");
    say(KESTREL, false, 54 * MIN, "yep, I'll be on around 7");
    say(KESTREL, false, 53 * MIN, "bringing the new texture pack, it's so much calmer than the old one");
    say(KESTREL, true, 46 * MIN, "perfect. I'll set up the private server so we can test it first");
    say(KESTREL, false, 40 * MIN, "here's the pack", { attachment: file("Calm-Pack-v3.zip", "resource_pack", "application/zip", 2.4 * MB) });
    say(KESTREL, false, 39 * MIN, "", { attachment: file("spawn-at-sunset.png", "image", "image/png", 812_000, { width: 1280, height: 720 }, () => demoPicture(1280, 720, 1)) });
    say(KESTREL, true, 31 * MIN, "that sunset though");
    say(KESTREL, true, 30 * MIN, "here's the base so far, paste it with Litematica", { attachment: file("castle-base.litematic", "schematic", "application/octet-stream", 186_000) });
    say(KESTREL, true, 29 * MIN, "", { attachment: file("castle-from-above.png", "image", "image/png", 640_000, { width: 900, height: 900 }, () => demoPicture(900, 900, 2)) });
    say(KESTREL, false, 22 * MIN, "the server crashed again, log attached", { attachment: file("latest.log", "text", "text/plain", 96_400, {}, async () => new TextEncoder().encode(LOG.repeat(30)).buffer as ArrayBuffer) });
    say(KESTREL, false, 21 * MIN, "", { attachment: file("old-world-backup.mcstructure", "schematic", "application/octet-stream", 3.1 * MB, { deleted: true }) });
    say(KESTREL, true, 18 * MIN, "haha");
    say(KESTREL, true, 18 * MIN - 10_000, "ok I'll look at it tonight 👍🏽");
    say(PIXELMOSS, false, 12 * MIN, "hey!", { read: false });
    say(PIXELMOSS, false, 11 * MIN, "are you around later?", { read: false });
    say(PIXELMOSS, false, 10 * MIN, "found a seed with a mushroom island right at spawn", { read: false });
  }

  // Group chats (`&groups`): as groups.rs shows them; the open group's chat is the one carried in the snapshot.
  const groupsOn = demo && params.has("groups");
  const groups: Group[] = [];
  const groupChats: Record<string, GroupMessage[]> = {};
  const self0 = () => me() ?? { uuid: "", name: "You" };
  const member = (p: { uuid: string; name: string }, role: GroupMember["role"] = "member", readUpTo = 0): GroupMember => ({ uuid: p.uuid, name: p.name, role, readUpTo });
  const groupSay = (group: Group, from: { uuid: string; name: string } | null, ago: number, body: string, extra: Partial<GroupMessage> = {}) => {
    const message: GroupMessage = { id: nextId++, group: group.id, from: from?.uuid ?? null, fromName: from?.name ?? null, kind: "text", body, sensitive: false, at: now - ago, ...extra };
    (groupChats[group.id] ??= []).push(message);
    group.last = message;
    return message;
  };
  const sys = (group: Group, ago: number, system: Partial<GroupSystem> & { event: string }) =>
    groupSay(group, null, ago, "", { kind: "system", system: { by: null, byName: null, uuids: [], names: [], name: null, ...system } });
  if (groupsOn) {
    const you = self0();
    const squad: Group = { id: "9f0c1d2e3a4b4c5d8e6f7a8b9c0d1e2f", name: "Bedwars squad", icon: "", role: "owner", muted: false, members: [member(you, "owner"), member(KESTREL, "admin"), member(ASHWYN), member(PIXELMOSS)], unread: 0, last: null, createdAt: now - 6 * DAY };
    sys(squad, 6 * DAY, { event: "created", by: you.uuid, byName: you.name });
    sys(squad, 6 * DAY - MIN, { event: "added", by: you.uuid, byName: you.name, uuids: [KESTREL.uuid, ASHWYN.uuid, PIXELMOSS.uuid], names: [KESTREL.name, ASHWYN.name, PIXELMOSS.name] });
    groupSay(squad, KESTREL, 2 * HOUR, "who's on tonight? 4v4 at 8");
    groupSay(squad, ASHWYN, 2 * HOUR - 40_000, "me");
    groupSay(squad, PIXELMOSS, 2 * HOUR - 70_000, "in, but I'm on bridge duty again");
    groupSay(squad, KESTREL, 95 * MIN, "", { attachment: file("bedwars-win.png", "image", "image/png", 720_000, { width: 1280, height: 720 }, () => demoPicture(1280, 720, 4)) });
    groupSay(squad, KESTREL, 95 * MIN - 20_000, "last night's final");
    groupSay(squad, you, 70 * MIN, "that clutch was unreal");
    const last = groupSay(squad, you, 70 * MIN - 15_000, "8 it is, I'll make the party");
    squad.members = squad.members.map((m) => (m.uuid === KESTREL.uuid || m.uuid === ASHWYN.uuid ? { ...m, readUpTo: last.id } : m.uuid === you.uuid ? { ...m, readUpTo: last.id } : m));
    const castle: Group = { id: "7c3b5a6d8e9f40a1b2c3d4e5f6a7b8c9", name: "Castle build", icon: "", role: "member", muted: false, members: [member(COPPERLEAF, "owner"), member(you), member(KESTREL), member(RUNE, "admin")], unread: 2, last: null, createdAt: now - 3 * DAY };
    sys(castle, 3 * DAY, { event: "created", by: COPPERLEAF.uuid, byName: COPPERLEAF.name });
    sys(castle, 3 * DAY - MIN, { event: "added", by: COPPERLEAF.uuid, byName: COPPERLEAF.name, uuids: [you.uuid, KESTREL.uuid, RUNE.uuid], names: [you.name, KESTREL.name, RUNE.name] });
    sys(castle, 2 * DAY, { event: "admin", by: COPPERLEAF.uuid, byName: COPPERLEAF.name, uuids: [RUNE.uuid], names: [RUNE.name] });
    groupSay(castle, RUNE, 30 * MIN, "west tower is done, roof next", { attachment: file("castle-west.litematic", "schematic", "application/octet-stream", 214_000) });
    groupSay(castle, COPPERLEAF, 8 * MIN, "can someone bring 3 stacks of deepslate?");
    groupSay(castle, COPPERLEAF, 7 * MIN, "and lanterns for the hall");
    // `&tallnewest`: the newest message a portrait picture taller than a short window's list (read receipts, the jump).
    if (params.has("tallnewest")) {
      groupSay(castle, RUNE, 6 * MIN, "the hall at night", { attachment: file("hall-night.png", "image", "image/png", 930_000, { width: 720, height: 1280 }, () => demoPicture(720, 1280, 6)) });
      castle.unread = 3;
    }
    const night: Group = { id: "3e63dd0a1b2c4d5e8f9a0b1c2d3e4f5a", name: "SMP night crew", icon: "", role: "member", muted: true, members: [member(TIDE, "owner"), member(you), member(ASHWYN), member(PIXELMOSS), member(COPPERLEAF)], unread: 5, last: null, createdAt: now - 20 * DAY };
    sys(night, 20 * DAY, { event: "created", by: TIDE.uuid, byName: TIDE.name });
    for (let i = 0; i < 5; i++) groupSay(night, i % 2 ? ASHWYN : TIDE, 5 * HOUR - i * MIN, ["server restart at 2", "ok", "bring your elytra", "the end is reset btw", "dragon's back"][i]);
    groups.push(castle, squad, night);
  }
  const invites: InviteView = {
    enabled: true,
    code: "K7QF2MZP",
    link: "https://flintclient.com/invite/K7QF2MZP",
    neededSeconds: 3600,
    claimDays: 7,
    counted: 1,
    invited: [
      { uuid: ASHWYN.uuid, name: ASHWYN.name, at: now - 4 * DAY, state: "counted", playedSeconds: 3600, reason: null },
      { uuid: EMBERLYNN.uuid, name: EMBERLYNN.name, at: now - DAY, state: "playing", playedSeconds: 2460, reason: null },
      { uuid: LANTERN.uuid, name: LANTERN.name, at: now - 3 * HOUR, state: "not_counted", playedSeconds: 900, reason: "same_device" },
    ],
    tiers: [
      { tier: 1, merit: 100, cosmetic: null, state: "ready" },
      { tier: 3, merit: 350, cosmetic: { id: "invite-ember-cape", name: "Ember Trail Cape" }, state: "locked" },
      { tier: 5, merit: 550, cosmetic: null, state: "locked" },
    ],
    canEnterCode: false,
    invitedBy: null,
  };
  const sortGroups = () => groups.sort((a, b) => (b.last?.id ?? 0) - (a.last?.id ?? 0));
  sortGroups();
  const groupOf = (id: unknown) => {
    const group = groups.find((g) => g.id === id);
    if (!group) throw "not_found";
    return group;
  };
  const changed = (group: Group, patch: Partial<Group>) => {
    const next = { ...group, ...patch };
    groups.splice(groups.indexOf(group), 1, next);
    sortGroups();
    publish();
    return next;
  };

  // `&friendsStress`: measurement data (lib/perf and the R11 harness): 60 more friends and a full 200-message chat with
  // Kestrel, plus `window.flintMockSocial` to push messages, typing and presence changes the way the backend would.
  let typing: string[] = [];
  if (demo && params.has("friendsStress")) {
    for (let i = 0; i < 60; i++) {
      const uuid = `f${i.toString(16).padStart(3, "0")}`.padEnd(32, "0");
      friends.push(friend({ uuid, name: `Player_${i}`, colors: ["#333", "#ccc", "#000"] }, { status: i % 3 === 0 ? "offline" : "online", lastSeen: now - i * HOUR }));
    }
    const list: ChatMessage[] = (conversations[KESTREL.uuid] = []);
    const self = me()?.uuid ?? "";
    for (let i = 0; i < 200; i++) {
      const mine = i % 3 === 0;
      list.push({ id: 1000 + i, from: mine ? self : KESTREL.uuid, to: mine ? KESTREL.uuid : self, body: `message ${i}: ${"the quick brown fox jumps over the lazy dog ".repeat(1 + (i % 4))}`, sensitive: false, at: now - (200 - i) * 20 * MIN, read: true });
    }
  }
  (window as unknown as { flintMockSocial: unknown }).flintMockSocial = {
    incoming: (body: string) => {
      const message: ChatMessage = { id: nextId++, from: KESTREL.uuid, to: me()?.uuid ?? "", body, sensitive: false, at: Date.now(), read: false };
      (conversations[KESTREL.uuid] ??= []).push(message);
      publish();
      emit("social:event", { kind: "message", name: KESTREL.name, message });
    },
    typing: (on: boolean) => {
      typing = on ? [KESTREL.uuid] : [];
      publish();
    },
    presence: () => {
      friends = friends.map((f, i) => (i === friends.length - 1 ? { ...f, status: f.status === "offline" ? "online" : "offline" } : f));
      publish();
    },
  };

  const configured = mode !== "build";
  const phase = (): SocialSnapshot["phase"] => {
    if (!me()) return "signed_out";
    if (mode === null || mode === "unavailable") return "unavailable";
    if (mode === "connecting") return "connecting";
    if (mode === "offline") return "error";
    return "ready";
  };

  const snapshot = (): SocialSnapshot => {
    const self = me();
    if (self && (!my || my.uuid !== self.uuid)) my = { uuid: self.uuid, name: self.name, status: "online", allowRequests: true, lastSeen: "friends", gifts: "friends" };
    const ready = phase() === "ready";
    return {
      configured,
      phase: configured ? phase() : "unavailable",
      account: self?.uuid ?? null,
      me: ready ? my : null,
      friends: ready ? friends : [],
      incoming: ready ? incoming : [],
      outgoing: ready ? outgoing : [],
      conversations: ready ? Object.fromEntries(Object.entries(conversations).map(([k, v]) => [k, { messages: v.slice(-200), loaded: true }])) : {},
      offline: mode === "offline",
      error: mode === "offline" ? "offline" : null,
      syncedAt: ready ? Date.now() : null,
      focus,
      stale: false,
      live: ready,
      typing: ready ? typing : [],
      groups: groupsOn && ready
        ? { enabled: true, list: groups, chats: focus && groupChats[focus] ? { [focus]: { messages: groupChats[focus].slice(-200), loaded: true } } : {} }
        : { enabled: false, list: [], chats: {} },
    };
  };
  const publish = () => emit("social:update", snapshot());
  const player = (name: string) => PLAYERS.find((p) => p.name.toLowerCase() === name.toLowerCase()) ?? null;
  const replies = ["sounds good", "on my way", "haha yes", "give me 5 min", "nice, send me the coords"];

  if (params.has("friendsToast") && demo) {
    window.setTimeout(() => {
      incoming = [{ id: 80, uuid: LANTERN.uuid, name: LANTERN.name, at: Date.now() }, ...incoming];
      publish();
      emit("social:event", { kind: "request", id: 80, uuid: LANTERN.uuid, name: LANTERN.name });
      const message: ChatMessage = { id: nextId++, from: COPPERLEAF.uuid, to: me()?.uuid ?? "", body: "you up for the build battle tonight?", sensitive: false, at: Date.now(), read: false };
      (conversations[COPPERLEAF.uuid] ??= []).push(message);
      friends = friends.map((f) => (f.uuid === COPPERLEAF.uuid ? { ...f, unread: f.unread + 1 } : f));
      publish();
      emit("social:event", { kind: "message", name: COPPERLEAF.name, message });
    }, 1200);
  }

  // Files to send: checked by name here (the backend reads the content).
  const PICKS = ["C:\\Users\\you\\Pictures\\new-farm.png", "C:\\Users\\you\\Downloads\\Faithful-32x.zip", "C:\\Users\\you\\Downloads\\FreeCapes.exe"];
  let picks = 0;
  const KINDS: Record<string, [AttachKind, string]> = {
    png: ["image", "image/png"],
    jpg: ["image", "image/jpeg"],
    jpeg: ["image", "image/jpeg"],
    gif: ["image", "image/gif"],
    webp: ["image", "image/webp"],
    mp4: ["video", "video/mp4"],
    txt: ["text", "text/plain"],
    log: ["text", "text/plain"],
    litematic: ["schematic", "application/octet-stream"],
    schem: ["schematic", "application/octet-stream"],
    nbt: ["schematic", "application/octet-stream"],
    mcstructure: ["schematic", "application/octet-stream"],
    zip: ["resource_pack", "application/zip"],
  };
  const check = (path: string): CheckedFile => {
    const name = path.split(/[\\/]/).pop() ?? path;
    const known = KINDS[name.split(".").pop()?.toLowerCase() ?? ""];
    if (!known) return { path, name, error: "blocked_type" };
    if (/huge/i.test(name)) return { path, name, size: 9 * MB, error: "too_large" };
    if (/empty/i.test(name)) return { path, name, size: 0, error: "empty" };
    return { path, name, size: known[0] === "image" ? 1.6 * MB : 3.2 * MB, kind: known[0], type: known[1] };
  };
  const uploads = new Map<string, { cancelled: boolean }>();
  let filesOff = false;
  const attachSend = async (args: Record<string, any>): Promise<ChatMessage> => {
    const self = me();
    const to = String(args.to);
    const clientId = String(args.clientId);
    if (params.has("friendsNoFiles")) {
      filesOff = true;
      throw "unavailable";
    }
    const checked = check(String(args.path));
    if (checked.error) throw checked.error;
    if (/slow/i.test(checked.name)) throw "rate_limited";
    const size = checked.size!;
    const state = { cancelled: false };
    uploads.set(clientId, state);
    const tell = (sent: number, s: UploadView["state"], error: string | null = null, messageId: number | null = null) =>
      emit("social:upload", { clientId, to, name: checked.name, size, sent, state: s, error, messageId } satisfies UploadView);
    const seconds = params.has("friendsSlowUpload") ? 25 : Math.max(1, size / MB);
    const started = Date.now();
    try {
      for (;;) {
        await new Promise((r) => setTimeout(r, 100));
        if (state.cancelled) {
          tell(0, "failed", "cancelled");
          throw "cancelled";
        }
        const sent = Math.min(size, Math.round((size * (Date.now() - started)) / (seconds * 1000)));
        if (/fail/i.test(checked.name) && sent > size / 2) {
          tell(sent, "failed", "storage_error");
          throw "storage_error";
        }
        tell(sent, sent >= size ? "sending" : "uploading");
        if (sent >= size) break;
      }
    } finally {
      uploads.delete(clientId);
    }
    const kind = checked.kind!;
    const attachment = file(checked.name, kind, checked.type!, size, kind === "image" ? { width: 1280, height: 720 } : {}, kind === "image" ? () => demoPicture(1280, 720, 3) : undefined);
    const body = String(args.body ?? "").trim();
    const message: ChatMessage = { id: nextId++, from: self?.uuid ?? "", to, body, sensitive: !!args.sensitive, at: Date.now(), read: false, clientId, attachment };
    (conversations[to] ??= []).push(message);
    tell(size, "done", null, message.id);
    publish();
    return message;
  };

  const groupCommand = async (cmd: string, args: Record<string, any>): Promise<unknown> => {
    const you = self0();
    if (!groupsOn && cmd !== "social_invites") throw "disabled";
    switch (cmd) {
      case "social_groups_refresh":
        publish();
        return true;
      case "social_group_create": {
        const picked = (args.members as string[]).map((uuid) => friends.find((f) => f.uuid === uuid)).filter((f): f is Friend => !!f);
        if (picked.length < 2) throw "too_few";
        await new Promise((r) => setTimeout(r, 300));
        const group: Group = { id: crypto.randomUUID().replace(/-/g, ""), name: String(args.name), icon: args.icon ?? "", role: "owner", muted: false, members: [member(you, "owner"), ...picked.map((f) => member(f))], unread: 0, last: null, createdAt: Date.now() };
        const at = now - Date.now();
        sys(group, at, { event: "created", by: you.uuid, byName: you.name });
        sys(group, at, { event: "added", by: you.uuid, byName: you.name, uuids: picked.map((f) => f.uuid), names: picked.map((f) => f.name) });
        groups.unshift(group);
        publish();
        return group;
      }
      case "social_group_update": {
        const group = groupOf(args.group);
        // `?groupFail`: the server turns the change down (the rename dialog stays open and the error shows over it).
        if (params.has("groupFail")) {
          await new Promise((r) => setTimeout(r, 300));
          throw "rate_limited";
        }
        if (args.name) sys(group, now - Date.now(), { event: "renamed", by: you.uuid, byName: you.name, name: args.name });
        if (args.icon) sys(group, now - Date.now(), { event: "icon", by: you.uuid, byName: you.name });
        return changed(group, { ...(args.name ? { name: args.name } : {}), ...(args.icon ? { icon: args.icon } : {}), last: group.last });
      }
      case "social_group_add": {
        const group = groupOf(args.group);
        const picked = (args.members as string[]).map((uuid) => friends.find((f) => f.uuid === uuid)).filter((f): f is Friend => !!f);
        sys(group, now - Date.now(), { event: "added", by: you.uuid, byName: you.name, uuids: picked.map((f) => f.uuid), names: picked.map((f) => f.name) });
        return changed(group, { members: [...group.members, ...picked.map((f) => member(f))], last: group.last });
      }
      case "social_group_remove": {
        const group = groupOf(args.group);
        const gone = group.members.find((m) => m.uuid === args.member);
        if (!gone) throw "not_found";
        sys(group, now - Date.now(), { event: "removed", by: you.uuid, byName: you.name, uuids: [gone.uuid], names: [gone.name] });
        return changed(group, { members: group.members.filter((m) => m !== gone), last: group.last });
      }
      case "social_group_role": {
        const group = groupOf(args.group);
        const role = args.role as GroupMember["role"];
        const target = group.members.find((m) => m.uuid === args.member);
        if (!target) throw "not_found";
        sys(group, now - Date.now(), { event: role === "owner" ? "owner" : role, by: you.uuid, byName: you.name, uuids: [target.uuid], names: [target.name] });
        const members = group.members.map((m) => (m.uuid === target.uuid ? { ...m, role } : role === "owner" && m.uuid === you.uuid ? { ...m, role: "admin" as const } : m));
        return changed(group, { members, role: role === "owner" ? "admin" : group.role, last: group.last });
      }
      case "social_group_leave": {
        const group = groupOf(args.group);
        groups.splice(groups.indexOf(group), 1);
        publish();
        return;
      }
      case "social_group_mute":
        return changed(groupOf(args.group), { muted: !!args.muted });
      case "social_group_history": {
        const list = groupChats[String(args.group)] ?? [];
        const before = typeof args.before === "number" ? args.before : Infinity;
        return list.filter((m) => m.id < before).slice(-(args.limit ?? 30));
      }
      case "social_group_send":
      case "social_group_attach_send": {
        const group = groupOf(args.group);
        await new Promise((r) => setTimeout(r, 260));
        const body = String(args.body ?? "").trim();
        const attachment = cmd === "social_group_attach_send" ? file(String(args.path).split(/[\\/]/).pop() ?? "file", "image", "image/png", 1.6 * MB, { width: 1280, height: 720 }, () => demoPicture(1280, 720, 5)) : undefined;
        if (!body && !attachment) throw "empty";
        const message = groupSay(group, you, now - Date.now(), body, { clientId: args.clientId, ...(attachment ? { attachment } : {}) });
        changed(group, { last: message, members: group.members.map((m) => (m.uuid === you.uuid ? { ...m, readUpTo: message.id } : m)) });
        const other = group.members.find((m) => m.uuid !== you.uuid && friends.some((f) => f.uuid === m.uuid && f.status !== "offline"));
        if (other) {
          window.setTimeout(() => {
            const current = groups.find((g) => g.id === group.id);
            if (!current) return;
            const reply = groupSay(current, other, now - Date.now(), replies[message.id % replies.length]);
            const seen = current.members.map((m) => (m.uuid === other.uuid ? { ...m, readUpTo: reply.id } : m));
            changed(current, { last: reply, members: seen, unread: focus === current.id ? current.unread : current.unread + 1 });
            if (!current.muted) emit("social:event", { kind: "groupMessage", group: current.id, title: current.name, name: other.name, message: reply });
          }, 2400);
        }
        return message;
      }
      case "social_group_read": {
        const group = groupOf(args.group);
        changed(group, { unread: 0, members: group.members.map((m) => (m.uuid === you.uuid ? { ...m, readUpTo: Math.max(m.readUpTo, Number(args.upTo)) } : m)) });
        return;
      }
      case "social_group_message_delete":
        return;
      case "social_invites":
        return { ...invites, enabled: groupsOn };
      case "social_invite_redeem": {
        const tier = invites.tiers.find((x) => x.tier === args.tier);
        if (!tier || tier.state !== "ready") throw "locked";
        tier.state = "claimed";
        return { tier: tier.tier, merit: tier.merit, cosmetic: tier.cosmetic?.name ?? null };
      }
      case "social_invite_claim":
        throw "too_late";
    }
    throw new Error(`devMock: unknown command ${cmd}`);
  };

  return async function invoke(cmd: string, args: Record<string, any>): Promise<unknown> {
    const self = me();
    switch (cmd) {
      case "social_snapshot":
        return snapshot();
      case "social_focus":
        // As social.rs: a change is published at once.
        if ((args.chat ?? null) !== focus) {
          focus = args.chat ?? null;
          publish();
        }
        return;
      case "social_typing":
        return;
      case "social_refresh":
        return;
      case "social_settings":
        if (my) my = { ...my, ...(args.status ? { status: args.status } : {}), ...(typeof args.allowRequests === "boolean" ? { allowRequests: args.allowRequests } : {}), ...(args.lastSeen ? { lastSeen: args.lastSeen } : {}), ...(args.gifts ? { gifts: args.gifts } : {}) };
        publish();
        return my;
      case "social_search": {
        const q = String(args.query).toLowerCase();
        const relation = (p: Player): SearchPlayer["relation"] =>
          friends.some((f) => f.uuid === p.uuid) ? "friend" : incoming.some((r) => r.uuid === p.uuid) ? "incoming" : outgoing.some((r) => r.uuid === p.uuid) ? "outgoing" : "none";
        const found: SearchPlayer[] = PLAYERS.filter((p) => p.name.toLowerCase().includes(q)).map((p) => ({ uuid: p.uuid, name: p.name, relation: relation(p), accepts: p !== TIDE }));
        if (self && self.name.toLowerCase().startsWith(q)) found.push({ uuid: self.uuid, name: self.name, relation: "self", accepts: true });
        return found.sort((a, b) => Number(a.name.toLowerCase() !== q) - Number(b.name.toLowerCase() !== q) || a.name.length - b.name.length || a.name.localeCompare(b.name));
      }
      case "social_request": {
        const p = player(String(args.name));
        if (!p) throw "not_on_flint";
        if (friends.some((f) => f.uuid === p.uuid)) throw "already_friends";
        if (outgoing.some((r) => r.uuid === p.uuid)) throw "already_sent";
        if (incoming.some((r) => r.uuid === p.uuid)) {
          incoming = incoming.filter((r) => r.uuid !== p.uuid);
          friends = [...friends, friend(p, { since: Date.now() })];
          publish();
          return "accepted";
        }
        outgoing = [{ id: nextId++, uuid: p.uuid, name: p.name, at: Date.now() }, ...outgoing];
        publish();
        return "sent";
      }
      case "social_respond": {
        const request = incoming.find((r) => r.id === args.requestId);
        if (!request) throw "not_found";
        incoming = incoming.filter((r) => r !== request);
        if (args.accept) friends = [...friends, friend(PLAYERS.find((p) => p.uuid === request.uuid)!, { since: Date.now() })];
        publish();
        return;
      }
      case "social_cancel":
        outgoing = outgoing.filter((r) => r.id !== args.requestId);
        publish();
        return;
      case "social_remove":
        friends = friends.filter((f) => f.uuid !== args.uuid);
        delete conversations[args.uuid];
        publish();
        return;
      case "social_pin":
        friends = friends.map((f) => (f.uuid === args.uuid ? { ...f, pinned: !!args.pinned } : f));
        publish();
        return;
      case "social_send": {
        await new Promise((r) => setTimeout(r, 260));
        const to = String(args.to);
        const body = String(args.body).trim();
        if (!body) throw "empty";
        if (Array.from(body).length > 1000) throw "too_long";
        // Like the backend: the sender's own copy keeps the send's client id (its row stays the same row when the answer comes).
        const clientId = args.clientId ? String(args.clientId) : undefined;
        const message: ChatMessage = { id: nextId++, from: self?.uuid ?? "", to, body, sensitive: !!args.sensitive || /\S+@\S+\.\S+/.test(body), at: Date.now(), read: false, ...(clientId ? { clientId } : {}) };
        (conversations[to] ??= []).push(message);
        publish();
        const them = friends.find((f) => f.uuid === to);
        if (them && them.status !== "offline") {
          window.setTimeout(() => {
            const reply: ChatMessage = { id: nextId++, from: to, to: self?.uuid ?? "", body: replies[message.id % replies.length], sensitive: false, at: Date.now(), read: false };
            conversations[to].push(reply);
            friends = friends.map((f) => (f.uuid === to ? { ...f, unread: f.unread + 1 } : f));
            publish();
            emit("social:event", { kind: "message", name: them.name, message: reply });
          }, 2400);
        }
        return message;
      }
      case "social_attach_check":
        return (args.paths as string[]).map(check);
      case "social_attach_pick": {
        const path = PICKS[picks++ % PICKS.length];
        return check(path);
      }
      case "social_attach_send":
        return attachSend(args);
      case "social_attach_available":
        return !filesOff;
      case "social_attach_cancel": {
        const upload = uploads.get(String(args.clientId));
        if (!upload) return false;
        upload.cancelled = true;
        return true;
      }
      case "social_attachment_bytes": {
        const entry = files.get(String(args.id));
        if (!entry || entry.attachment.deleted) throw "attachment_not_found";
        await new Promise((r) => setTimeout(r, 120));
        return entry.bytes();
      }
      case "social_attachment_save": {
        const entry = files.get(String(args.id));
        if (!entry || entry.attachment.deleted) throw "attachment_not_found";
        return `C:\\Users\\you\\Downloads\\${entry.attachment.name}`;
      }
      case "social_history": {
        const list = conversations[args.with] ?? [];
        const before = typeof args.before === "number" ? args.before : Infinity;
        const older = list.filter((m) => m.id < before);
        return older.slice(-(args.limit ?? 50));
      }
      case "social_read":
        for (const m of conversations[args.with] ?? []) if (m.from === args.with && m.id <= args.upTo) m.read = true;
        friends = friends.map((f) => (f.uuid === args.with ? { ...f, unread: 0 } : f));
        publish();
        return;
    }
    if (cmd.startsWith("social_group") || cmd.startsWith("social_invite")) return groupCommand(cmd, args);
    throw new Error(`devMock: unknown command ${cmd}`);
  };
}
