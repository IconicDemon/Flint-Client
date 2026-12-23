/*
 * Chat files as the interface sees them (src-tauri/src/social/attachments.rs): the message's `attachment`, a picked or
 * dropped file's check, an upload's progress, and the pure helpers the chat shares (what a code says, how big a picture's
 * box is, which object URLs to keep). Nothing here touches the DOM, so all of it is unit-tested.
 */
import type { MessageKey } from "./i18n";

/** What the server sends; a newer server may name other kinds (shown as a file). */
export type AttachKind = "image" | "video" | "text" | "schematic" | "resource_pack";
export type Attachment = {
  id: string;
  name: string;
  kind: AttachKind | (string & {});
  type: string;
  size: number;
  width: number | null;
  height: number | null;
  /** The file is gone (deleted, removed after a report, or past 90 days). */
  deleted: boolean;
};

/** A file the player picked or dropped, checked by the backend: `kind` and `type`, or `error`. */
export type CheckedFile = { path: string; name: string; size?: number; kind?: AttachKind; type?: string; error?: string };

export type UploadState = "uploading" | "sending" | "failed" | "done";
/** `social:upload`: one upload's progress, at most ten times a second. */
export type UploadView = { clientId: string; to: string; name: string; size: number; sent: number; state: UploadState; error: string | null; messageId: number | null };

/** 5 MB, the server's limit. */
export const MAX_FILE = 5_242_880;

/** Refused without asking the backend: programs, installers and scripts on Windows, macOS and Linux, and every jar (the same list as the backend's `BLOCKED_EXTENSIONS`). */
export const BLOCKED_EXTENSIONS = [
  "exe", "msi", "bat", "cmd", "ps1", "sh", "vbs", "scr", "dll", "app", "dmg", "apk", "jar",
  "command", "tool", "pkg", "mpkg", "scpt", "scptd", "applescript", "terminal", "workflow", "action",
  "run", "bin", "appimage", "deb", "rpm", "desktop",
  "lnk", "url", "reg", "hta", "js", "jse", "wsf", "msp", "cpl", "com", "pif", "ps1xml", "psm1",
  "py", "pyw", "rb", "pl",
] as const;

const BY_EXTENSION: Record<string, AttachKind> = {
  png: "image",
  jpg: "image",
  jpeg: "image",
  gif: "image",
  webp: "image",
  mp4: "video",
  txt: "text",
  log: "text",
  litematic: "schematic",
  schem: "schematic",
  schematic: "schematic",
  nbt: "schematic",
  mcstructure: "schematic",
  zip: "resource_pack",
};

export const extensionOf = (name: string) => {
  const dot = name.lastIndexOf(".");
  return dot > 0 ? name.slice(dot + 1).toLowerCase() : "";
};

/**
 * A first look by name, before the backend reads the file: `blocked` for a program or script (refused at once), else the
 * kind its extension suggests (the backend still checks the content), or null for a name that can't be sent.
 */
export function guessByName(name: string): { blocked: true } | { blocked: false; kind: AttachKind | null } {
  const ext = extensionOf(name);
  if ((BLOCKED_EXTENSIONS as readonly string[]).includes(ext)) return { blocked: true };
  return { blocked: false, kind: BY_EXTENSION[ext] ?? null };
}

/** The friendly text for an attachment code; anything else goes to the Friends errors (`fallback`). */
const ATTACH_ERRORS: Record<string, MessageKey> = {
  too_large: "friends.files.errors.tooLarge",
  blocked_type: "friends.files.errors.blockedType",
  rate_limited: "friends.files.errors.rateLimited",
  not_friends: "friends.files.errors.notFriends",
  storage_error: "friends.files.errors.storage",
  attachment_not_found: "friends.files.errors.gone",
  link_expired: "friends.files.errors.storage",
  empty: "friends.files.errors.empty",
  unreadable: "friends.files.errors.unreadable",
  unavailable: "friends.files.errors.unavailable",
  busy: "friends.files.errors.busy",
  one_at_a_time: "friends.files.errors.oneAtATime",
};

export function attachErrorKey(code: unknown, fallback: (code: unknown) => MessageKey): MessageKey {
  return (typeof code === "string" && ATTACH_ERRORS[code]) || fallback(code);
}

/** A cancel the player asked for: not an error to show. */
export const isCancelled = (code: unknown) => code === "cancelled";

/** The Store has no attachment routes yet (it answered 404/405/501): sending files is off for a while. */
export const isFilesOff = (code: unknown) => code === "unavailable";

/**
 * What a failed send of a file does: a toast, unless the player cancelled it or files are off (the message row says why,
 * and the attach button goes away, so nothing repeats); `filesOff` turns the attach button off.
 */
export function fileFailure(code: unknown): { toast: boolean; filesOff: boolean; remove: boolean } {
  if (isCancelled(code)) return { toast: false, filesOff: false, remove: true };
  if (isFilesOff(code)) return { toast: false, filesOff: true, remove: false };
  return { toast: true, filesOff: false, remove: false };
}

/**
 * Whether sending files is on: false while the Store has no attachment routes yet (the backend remembers it for 10
 * minutes; the chat asks it again whenever a chat opens). Text and emoji never depend on it.
 */
export function createFilesSwitch(initial = true) {
  let on = initial;
  const listeners = new Set<() => void>();
  return {
    get: () => on,
    set(next: boolean) {
      if (next === on) return;
      on = next;
      listeners.forEach((l) => l());
    },
    subscribe(listener: () => void): () => void {
      listeners.add(listener);
      return () => void listeners.delete(listener);
    },
  };
}
export type FilesSwitch = ReturnType<typeof createFilesSwitch>;
/** The app's one switch (FriendsProvider turns it off, the composer reads it). */
export const filesSwitch = createFilesSwitch();

/** What a notification or a list preview says for a message with a file and no text worth showing. */
export function attachmentPreviewKey(attachment: Pick<Attachment, "kind">): MessageKey {
  if (attachment.kind === "image") return "friends.files.sentPicture";
  if (attachment.kind === "video") return "friends.files.sentVideo";
  return "friends.files.sentFile";
}

const INLINE_TYPES = new Set(["image/png", "image/jpeg", "image/gif", "image/webp"]);

/** Shown in the chat as a picture (else a card). */
export const isInlineImage = (a: Pick<Attachment, "kind" | "type" | "deleted">) => a.kind === "image" && !a.deleted && INLINE_TYPES.has(a.type);

const KIND_KEYS: Record<string, MessageKey> = {
  image: "friends.files.kind.image",
  video: "friends.files.kind.video",
  text: "friends.files.kind.text",
  schematic: "friends.files.kind.schematic",
  resource_pack: "friends.files.kind.pack",
};

/** The kind's name on a card or the composer's chip ("Schematic"); a kind this build doesn't know is a "File". */
export const kindKey = (kind: string): MessageKey => KIND_KEYS[kind] ?? "friends.files.kind.file";

/** A resource pack: its card carries the "only from people you trust" note. */
export const needsTrustNote = (a: Pick<Attachment, "kind">) => a.kind === "resource_pack";

/**
 * The box a picture takes in the chat, known before it loads (so nothing below it jumps): its own size, scaled down to fit
 * `max` (never up), at least `min` a side; a square `fallback` when the server didn't say.
 */
export function imageBox(width: number | null, height: number | null, max: { w: number; h: number }, min = 48, fallback = 200): { w: number; h: number } {
  if (!width || !height || width <= 0 || height <= 0) {
    const side = Math.min(fallback, max.w, max.h);
    return { w: side, h: side };
  }
  const scale = Math.min(1, max.w / width, max.h / height);
  return { w: Math.max(min, Math.round(width * scale)), h: Math.max(min, Math.round(height * scale)) };
}

/** Code points, not UTF-16 units: the server's 1000 counts 😀 as one (a family emoji is seven). */
export const codePoints = (text: string) => Array.from(text).length;

/** Text with `insert` put in place of the selection; the caret after it. */
export function insertAtCaret(text: string, start: number, end: number, insert: string): { text: string; caret: number } {
  const a = Math.max(0, Math.min(start, text.length));
  const b = Math.max(a, Math.min(end, text.length));
  return { text: text.slice(0, a) + insert + text.slice(b), caret: a + insert.length };
}

/**
 * Object URLs for pictures, the most recent `limit` kept: an older one is revoked when it falls out (a picture scrolled far
 * away loads again from Flint's cache if it comes back).
 */
export function createUrlCache(limit: number, revoke: (url: string) => void) {
  const urls = new Map<string, string>();
  return {
    get(id: string): string | undefined {
      const url = urls.get(id);
      if (url !== undefined) {
        urls.delete(id);
        urls.set(id, url);
      }
      return url;
    },
    set(id: string, url: string) {
      const old = urls.get(id);
      if (old !== undefined && old !== url) revoke(old);
      urls.delete(id);
      urls.set(id, url);
      while (urls.size > limit) {
        const [oldest, oldUrl] = urls.entries().next().value as [string, string];
        urls.delete(oldest);
        revoke(oldUrl);
      }
    },
    get size() {
      return urls.size;
    },
    clear() {
      for (const url of urls.values()) revoke(url);
      urls.clear();
    },
  };
}

/** Upload progress, 0 to 1. */
export const progressOf = (u: Pick<UploadView, "sent" | "size" | "state">) => (u.state === "sending" || u.state === "done" ? 1 : u.size > 0 ? Math.min(1, u.sent / u.size) : 0);

/**
 * Upload progress as `social:upload` reports it, kept outside React state: only the row showing an upload re-renders as
 * it moves (useSyncExternalStore with `subscribe(clientId, …)` and `get(clientId)`), never the whole chat.
 */
export function createUploadStore() {
  const views = new Map<string, UploadView>();
  const listeners = new Map<string, Set<() => void>>();
  const tell = (id: string) => listeners.get(id)?.forEach((l) => l());
  return {
    get: (clientId: string): UploadView | undefined => views.get(clientId),
    set(view: UploadView) {
      const old = views.get(view.clientId);
      if (old && old.sent === view.sent && old.state === view.state && old.error === view.error && old.messageId === view.messageId) return;
      views.set(view.clientId, view);
      tell(view.clientId);
    },
    forget(clientId: string) {
      if (views.delete(clientId)) tell(clientId);
    },
    subscribe(clientId: string, listener: () => void): () => void {
      let set = listeners.get(clientId);
      if (!set) listeners.set(clientId, (set = new Set()));
      set.add(listener);
      return () => {
        set.delete(listener);
        if (set.size === 0) listeners.delete(clientId);
      };
    },
  };
}
export type UploadStore = ReturnType<typeof createUploadStore>;
