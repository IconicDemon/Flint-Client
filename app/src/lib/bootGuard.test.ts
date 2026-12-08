// Run with `npm test` (Node's built-in test runner; no extra dependencies).
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { runInNewContext } from "node:vm";
import { isUiCacheKey, markBootMounted, MAX_ERROR_MESSAGE, resetUiData, shortErrorMessage, UI_CACHE_KEYS, UI_CACHE_PREFIXES } from "./bootGuard.ts";

const GUARD_SOURCE = readFileSync(new URL("../../public/boot-guard.js", import.meta.url), "utf8");

/** A Map-backed Storage. */
function storage(entries: Record<string, string> = {}) {
  const map = new Map(Object.entries(entries));
  return {
    map,
    get length() {
      return map.size;
    },
    key: (i: number) => [...map.keys()][i] ?? null,
    getItem: (k: string) => map.get(k) ?? null,
    setItem: (k: string, v: string) => void map.set(k, v),
    removeItem: (k: string) => void map.delete(k),
    clear: () => map.clear(),
  };
}

/** Just enough DOM for public/boot-guard.js. */
class FakeElement {
  tagName: string;
  className = "";
  textContent = "";
  type = "";
  children: FakeElement[] = [];
  parentNode: FakeElement | null = null;
  attributes: Record<string, string> = {};
  listeners: Record<string, (() => void)[]> = {};
  constructor(tag: string, className = "") {
    this.tagName = tag.toUpperCase();
    this.className = className;
  }
  appendChild(child: FakeElement) {
    child.parentNode = this;
    this.children.push(child);
    return child;
  }
  removeChild(child: FakeElement) {
    this.children = this.children.filter((c) => c !== child);
    child.parentNode = null;
    return child;
  }
  setAttribute(name: string, value: string) {
    this.attributes[name] = value;
  }
  addEventListener(type: string, fn: () => void) {
    (this.listeners[type] ??= []).push(fn);
  }
  click() {
    for (const fn of this.listeners.click ?? []) fn();
  }
  all(): FakeElement[] {
    return [this, ...this.children.flatMap((c) => c.all())];
  }
  querySelector(selector: string): FakeElement | null {
    const cls = selector.slice(1);
    return this.all().find((e) => e !== this && e.className.split(" ").includes(cls)) ?? null;
  }
  text(): string {
    return [this.textContent, ...this.children.map((c) => c.text())].filter(Boolean).join(" | ");
  }
}

function setup(opts: { withBoot?: boolean; local?: Record<string, string> } = {}) {
  const body = new FakeElement("body");
  const root = body.appendChild(new FakeElement("div", "root"));
  if (opts.withBoot !== false) {
    const boot = root.appendChild(new FakeElement("div", "boot"));
    boot.appendChild(new FakeElement("span", "boot-name"));
    boot.appendChild(new FakeElement("span", "boot-slow"));
  }
  const timers = new Map<number, () => void>();
  let nextTimer = 1;
  const listeners: Record<string, ((event: unknown) => void)[]> = {};
  let reloads = 0;
  const local = storage(opts.local);
  const session = storage({ "snappy-reloaded": "1", "flint-library-source": "modrinth" });
  const win: Record<string, unknown> = {
    document: { querySelector: (s: string) => body.querySelector(s), createElement: (tag: string) => new FakeElement(tag) },
    setTimeout: (fn: () => void) => {
      const id = nextTimer++;
      timers.set(id, fn);
      return id;
    },
    clearTimeout: (id: number) => void timers.delete(id),
    addEventListener: (type: string, fn: (event: unknown) => void) => void (listeners[type] ??= []).push(fn),
    location: { reload: () => void reloads++ },
    localStorage: local,
    sessionStorage: session,
    console: { error: () => {} },
  };
  runInNewContext(GUARD_SOURCE, { window: win });
  const guard = win.__flintBootGuard as { errors: string[]; timer: number | null; MOUNT_TIMEOUT_MS: number; resetUiData: typeof resetUiData; describe: (v: unknown) => string };
  return {
    win,
    guard,
    body,
    local,
    session,
    reloads: () => reloads,
    fire: (type: string, event: unknown) => listeners[type]?.forEach((fn) => fn(event)),
    runTimers: () => {
      const pending = [...timers.values()];
      timers.clear();
      pending.forEach((fn) => fn());
    },
    pendingTimers: () => timers.size,
    boot: () => body.querySelector(".boot"),
  };
}

const LOCAL = {
  "flint-library-view": "list",
  "flint.store.kept.v1:capes": "{}",
  "flint.store.kept.v1:home": "{}",
  "flint-wardrobe-outfits:abc": "[]",
  "flint-skin-favourites:abc": "[]",
  "flint-trusted-link-hosts": "[]",
  "flint.iconColors": "[]",
};

test("only the interface caches count as resettable", () => {
  assert.ok(isUiCacheKey("flint-library-view"));
  assert.ok(isUiCacheKey("flint.store.kept.v1:capes"));
  for (const kept of ["flint-wardrobe-outfits:abc", "flint-skin-favourites:abc", "flint-trusted-link-hosts", "flint.iconColors", "flint.store.kept.v2:x", "account"]) {
    assert.equal(isUiCacheKey(kept), false, kept);
  }
  assert.equal(isUiCacheKey(null), false);
});

test("reset clears sessionStorage and the interface caches, keeping the player's own data", () => {
  const local = storage(LOCAL);
  const session = storage({ a: "1" });
  const removed = resetUiData(local, session);
  assert.deepEqual(removed.sort(), ["flint-library-view", "flint.store.kept.v1:capes", "flint.store.kept.v1:home"]);
  assert.deepEqual([...local.map.keys()].sort(), ["flint-skin-favourites:abc", "flint-trusted-link-hosts", "flint-wardrobe-outfits:abc", "flint.iconColors"]);
  assert.equal(session.length, 0);
});

test("reset never throws when storage is unavailable", () => {
  const broken = {
    get length(): number {
      throw new Error("denied");
    },
    key: () => null,
    removeItem: () => {},
    clear: () => {
      throw new Error("denied");
    },
  };
  assert.deepEqual(resetUiData(broken, broken), []);
  assert.deepEqual(resetUiData(null, undefined), []);
});

test("error messages are one short line", () => {
  assert.equal(shortErrorMessage(new TypeError("x is undefined\n    at App.tsx:1")), "TypeError: x is undefined");
  assert.equal(shortErrorMessage("boom"), "boom");
  const long = shortErrorMessage(new Error("y".repeat(1000)));
  assert.equal(long.length, MAX_ERROR_MESSAGE);
  assert.ok(long.endsWith("…"));
});

test("markBootMounted sets the flag and stops the watchdog", () => {
  let stopped = 0;
  const win: { __flintMounted?: boolean; __flintBootGuard?: { markMounted: () => void } } = { __flintBootGuard: { markMounted: () => void stopped++ } };
  markBootMounted(win);
  assert.equal(win.__flintMounted, true);
  assert.equal(stopped, 1);
  assert.doesNotThrow(() => markBootMounted({}));
});

test("the watchdog script resets exactly the same keys as the app", () => {
  const { guard } = setup();
  const fromScript = storage(LOCAL);
  const fromApp = storage(LOCAL);
  assert.deepEqual([...guard.resetUiData(fromScript, storage())].sort(), resetUiData(fromApp, storage()).sort());
  assert.deepEqual([...fromScript.map.keys()], [...fromApp.map.keys()]);
  assert.ok(GUARD_SOURCE.includes(JSON.stringify(UI_CACHE_KEYS)), "UI_CACHE_KEYS differ from public/boot-guard.js");
  assert.ok(GUARD_SOURCE.includes(JSON.stringify(UI_CACHE_PREFIXES)), "UI_CACHE_PREFIXES differ from public/boot-guard.js");
});

test("the watchdog waits 20 seconds", () => {
  const { guard } = setup();
  assert.equal(guard.MOUNT_TIMEOUT_MS, 20_000);
});

test("a start-up that never finishes shows the recovery choices with the first error", () => {
  const t = setup({ local: LOCAL });
  t.fire("error", { target: t.win, error: new TypeError("Cannot read properties of undefined (reading 'map')") });
  t.fire("unhandledrejection", { reason: new Error("second") });
  t.runTimers();
  const boot = t.boot()!;
  assert.equal(boot.querySelector(".boot-slow"), null, "the 'taking longer' hint is replaced");
  assert.equal(boot.attributes.role, "alert");
  const text = boot.text();
  assert.match(text, /Flint couldn't start/);
  assert.match(text, /TypeError: Cannot read properties of undefined \(reading 'map'\)/);
  assert.doesNotMatch(text, /second/);
  const buttons = boot.all().filter((e) => e.tagName === "BUTTON");
  assert.deepEqual(buttons.map((b) => b.textContent), ["Reload", "Reset interface data and reload"]);

  buttons[0].click();
  assert.equal(t.reloads(), 1);
  assert.equal(t.local.length, Object.keys(LOCAL).length, "plain Reload keeps everything");

  buttons[1].click();
  assert.equal(t.reloads(), 2);
  assert.equal(t.session.length, 0);
  assert.equal(t.local.getItem("flint-library-view"), null);
  assert.equal(t.local.getItem("flint.store.kept.v1:capes"), null);
  assert.equal(t.local.getItem("flint-wardrobe-outfits:abc"), "[]");
});

test("a slow start that mounts in time cancels the watchdog", () => {
  const t = setup();
  markBootMounted(t.win);
  assert.equal(t.pendingTimers(), 0);
  t.runTimers();
  assert.ok(t.boot()!.querySelector(".boot-slow"), "the start-up screen is untouched");
  assert.equal(t.boot()!.querySelector(".boot-recovery"), null);
});

test("the mounted flag alone also stops the watchdog", () => {
  const t = setup();
  t.win.__flintMounted = true;
  t.runTimers();
  assert.equal(t.boot()!.querySelector(".boot-recovery"), null);
});

test("nothing is replaced once the app (or its own failure screen) has taken over the window", () => {
  const t = setup({ withBoot: false });
  t.runTimers();
  assert.equal(t.body.querySelector(".boot-recovery"), null);
});

test("a script file that fails to load is named; failing pictures are ignored", () => {
  const t = setup();
  t.fire("error", { target: { tagName: "img", src: "https://example.invalid/a.png" } });
  t.fire("error", { target: { tagName: "script", src: "http://tauri.localhost/assets/index-abc.js" } });
  assert.deepEqual([...t.guard.errors], ["Couldn't load http://tauri.localhost/assets/index-abc.js"]);
  t.runTimers();
  assert.match(t.boot()!.text(), /Couldn't load http:\/\/tauri\.localhost\/assets\/index-abc\.js/);
});

test("a start-up without any error still offers the choices, without an error line", () => {
  const t = setup();
  t.runTimers();
  assert.ok(t.boot()!.querySelector(".boot-recovery"));
  assert.equal(t.boot()!.querySelector(".boot-recovery-error"), null);
});
