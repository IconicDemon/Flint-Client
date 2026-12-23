// Run with `npm test`. Chat files as the interface handles them: what an error code says, the first look by name, the
// picture's box, code points, the caret, the object-URL cache and the upload progress store.
import assert from "node:assert/strict";
import { test } from "node:test";
import en from "../locales/en.json" with { type: "json" };
import {
  attachErrorKey,
  attachmentPreviewKey,
  codePoints,
  createFilesSwitch,
  createUploadStore,
  createUrlCache,
  fileFailure,
  guessByName,
  imageBox,
  insertAtCaret,
  isCancelled,
  isFilesOff,
  isInlineImage,
  kindKey,
  needsTrustNote,
  progressOf,
  type UploadView,
} from "./attachments.ts";
import { errorKey } from "./social.ts";

const ENGLISH = en as Record<string, string>;

test("every error code says something friendly, in the contract's words", () => {
  const say = (code: unknown) => ENGLISH[attachErrorKey(code, errorKey)];
  assert.equal(say("too_large"), "Files can be up to 5 MB.");
  assert.equal(say("blocked_type"), "This file type can't be sent.");
  assert.equal(say("rate_limited"), "Slow down, try again in a moment.");
  assert.equal(say("not_friends"), "You can only send files to friends.");
  assert.equal(say("storage_error"), "Couldn't upload. Try again.");
  assert.equal(say("attachment_not_found"), "File no longer available.");
  assert.equal(say("link_expired"), "Couldn't upload. Try again.");
  // The rest are the Friends errors.
  assert.equal(attachErrorKey("offline", errorKey), "friends.errors.offline");
  assert.equal(attachErrorKey("account", errorKey), "friends.errors.account");
  assert.equal(attachErrorKey("too_long", errorKey), "friends.errors.tooLong");
  assert.equal(attachErrorKey("something new", errorKey), "friends.errors.generic");
  assert.equal(attachErrorKey(undefined, errorKey), "friends.errors.generic");
  for (const code of ["too_large", "blocked_type", "rate_limited", "not_friends", "storage_error", "attachment_not_found", "empty", "unreadable", "unavailable", "busy"]) {
    assert.ok(ENGLISH[attachErrorKey(code, errorKey)], `${code} has an English text`);
  }
  assert.ok(isCancelled("cancelled"));
  assert.ok(!isCancelled("storage_error"));
});

test("a first look by name refuses programs at once and guesses the kind", () => {
  for (const name of ["setup.exe", "x.MSI", "run.bat", "a.cmd", "b.ps1", "c.sh", "d.vbs", "e.scr", "f.dll", "g.app", "h.dmg", "i.apk", "mod.jar", "Mod.JAR", "x.command", "x.pkg", "x.scpt", "x.terminal", "x.AppImage", "x.deb", "x.desktop", "x.lnk", "x.js", "x.py"]) {
    assert.deepEqual(guessByName(name), { blocked: true }, name);
  }
  assert.deepEqual(guessByName("shot.PNG"), { blocked: false, kind: "image" });
  assert.deepEqual(guessByName("photo.jpeg"), { blocked: false, kind: "image" });
  assert.deepEqual(guessByName("clip.mp4"), { blocked: false, kind: "video" });
  assert.deepEqual(guessByName("latest.log"), { blocked: false, kind: "text" });
  assert.deepEqual(guessByName("base.litematic"), { blocked: false, kind: "schematic" });
  assert.deepEqual(guessByName("house.mcstructure"), { blocked: false, kind: "schematic" });
  assert.deepEqual(guessByName("Faithful.zip"), { blocked: false, kind: "resource_pack" });
  assert.deepEqual(guessByName("notes.docx"), { blocked: false, kind: null }, "unknown: the backend says no");
  assert.deepEqual(guessByName("README"), { blocked: false, kind: null });
  assert.deepEqual(guessByName(".exe"), { blocked: false, kind: null }, "a dot file has no extension");
});

test("what a file message says in a note, and how its kind is named", () => {
  assert.equal(attachmentPreviewKey({ kind: "image" }), "friends.files.sentPicture");
  assert.equal(attachmentPreviewKey({ kind: "video" }), "friends.files.sentVideo");
  assert.equal(attachmentPreviewKey({ kind: "resource_pack" }), "friends.files.sentFile");
  assert.equal(attachmentPreviewKey({ kind: "hologram" }), "friends.files.sentFile", "a kind from a newer server is a file");
  assert.equal(kindKey("schematic"), "friends.files.kind.schematic");
  assert.equal(kindKey("hologram"), "friends.files.kind.file");
  assert.ok(needsTrustNote({ kind: "resource_pack" }));
  assert.ok(!needsTrustNote({ kind: "image" }));
  const picture = { kind: "image", type: "image/png", deleted: false };
  assert.ok(isInlineImage(picture));
  assert.ok(!isInlineImage({ ...picture, deleted: true }), "a deleted one says so instead");
  assert.ok(!isInlineImage({ ...picture, type: "image/svg+xml" }), "only the four the server takes");
  assert.ok(!isInlineImage({ ...picture, kind: "text" }));
});

test("a picture's box is known before it loads", () => {
  const max = { w: 320, h: 280 };
  assert.deepEqual(imageBox(1920, 1080, max), { w: 320, h: 180 }, "scaled to the width");
  assert.deepEqual(imageBox(600, 1200, max), { w: 140, h: 280 }, "scaled to the height");
  assert.deepEqual(imageBox(100, 80, max), { w: 100, h: 80 }, "never scaled up");
  assert.deepEqual(imageBox(4000, 10, max), { w: 320, h: 48 }, "a sliver still has room to click");
  assert.deepEqual(imageBox(null, null, max), { w: 200, h: 200 }, "unknown: a square");
  assert.deepEqual(imageBox(0, 50, max), { w: 200, h: 200 });
});

test("the 1000 limit counts code points, and an emoji goes in at the caret", () => {
  assert.equal(codePoints("abc"), 3);
  assert.equal(codePoints("😀"), 1, "one code point, two UTF-16 units");
  assert.equal("😀".length, 2);
  assert.equal(codePoints("👍🏽"), 2);
  assert.equal(codePoints("👨‍👩‍👧‍👦"), 7, "a family is seven, as the server counts");
  assert.equal(codePoints("😀".repeat(1000)), 1000);
  assert.deepEqual(insertAtCaret("hello world", 5, 5, "😀"), { text: "hello😀 world", caret: 7 });
  assert.deepEqual(insertAtCaret("hello world", 6, 11, "🔥"), { text: "hello 🔥", caret: 8 }, "replaces the selection");
  assert.deepEqual(insertAtCaret("", 0, 0, "👍"), { text: "👍", caret: 2 });
  assert.deepEqual(insertAtCaret("ab", 9, 9, "x"), { text: "abx", caret: 3 }, "a caret past the end is the end");
});

test("object URLs: the most recent kept, the rest revoked", () => {
  const revoked: string[] = [];
  const cache = createUrlCache(2, (u) => revoked.push(u));
  cache.set("a", "blob:a");
  cache.set("b", "blob:b");
  assert.equal(cache.get("a"), "blob:a", "a used again: now the newest");
  cache.set("c", "blob:c");
  assert.deepEqual(revoked, ["blob:b"]);
  assert.equal(cache.get("b"), undefined);
  cache.set("a", "blob:a2");
  assert.deepEqual(revoked, ["blob:b", "blob:a"], "a replaced URL is revoked");
  assert.equal(cache.size, 2);
  cache.clear();
  assert.deepEqual(revoked.sort(), ["blob:a", "blob:a2", "blob:b", "blob:c"].sort());
  assert.equal(cache.size, 0);
});

test("upload progress: per upload, only its listeners hear", () => {
  const view = (clientId: string, extra: Partial<UploadView> = {}): UploadView => ({ clientId, to: "b".repeat(32), name: "a.png", size: 100, sent: 0, state: "uploading", error: null, messageId: null, ...extra });
  const store = createUploadStore();
  let heardA = 0;
  let heardB = 0;
  const offA = store.subscribe("a", () => heardA++);
  store.subscribe("b", () => heardB++);
  store.set(view("a", { sent: 40 }));
  assert.equal(store.get("a")?.sent, 40);
  assert.equal(heardA, 1);
  assert.equal(heardB, 0);
  store.set(view("a", { sent: 40 }));
  assert.equal(heardA, 1, "nothing new: nobody told");
  assert.equal(progressOf(store.get("a")!), 0.4);
  assert.equal(progressOf(view("a", { state: "sending", sent: 10 })), 1, "uploaded: the message is on its way");
  assert.equal(progressOf(view("a", { size: 0 })), 0);
  store.forget("a");
  assert.equal(store.get("a"), undefined);
  assert.equal(heardA, 2);
  offA();
  store.set(view("a", { sent: 90 }));
  assert.equal(heardA, 2, "unsubscribed");
});

test("a Store without the attachment routes turns files off quietly: no toast, no retry, emoji and text unaffected", () => {
  // The backend answers "unavailable" for a 404/405/501 from the routes (social/attachments.rs).
  assert.equal(ENGLISH[attachErrorKey("unavailable", errorKey)], "Sending files isn't available yet.");
  assert.equal(isFilesOff("unavailable"), true);
  assert.equal(isFilesOff("storage_error"), false);
  assert.deepEqual(fileFailure("unavailable"), { toast: false, filesOff: true, remove: false }, "the row says why, the paperclip goes");
  assert.deepEqual(fileFailure("cancelled"), { toast: false, filesOff: false, remove: true });
  assert.deepEqual(fileFailure("storage_error"), { toast: true, filesOff: false, remove: false });
  assert.deepEqual(fileFailure("too_large"), { toast: true, filesOff: false, remove: false });

  const files = createFilesSwitch();
  let heard = 0;
  const off = files.subscribe(() => heard++);
  assert.equal(files.get(), true, "on until a send finds out");
  files.set(false);
  files.set(false);
  assert.equal(files.get(), false);
  assert.equal(heard, 1, "told once, however many sends fail");
  files.set(true);
  assert.equal(heard, 2, "back on when the backend says so (it asks again after 10 minutes)");
  off();
  files.set(false);
  assert.equal(heard, 2);
});
