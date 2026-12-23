/**
 * Animated capes on the Store page beyond the cape a player wears (which lib/displayedCape.ts keeps): the frames of an item
 * pointed at for the stage, and the inventory's moving thumbnails, with one shared clock for those.
 *
 * - Strips come checked from `api.storeCapeStrip` and are decoded by lib/capeTexture.ts (HD at half size, area-averaged).
 * - An item pointed at keeps its decoded strips for the stage's driver (lib/capeTexture.ts `createCapeDriver`); the last
 *   few stay, older ones are freed a little later (the stage may still be drawing one of their frames).
 * - Thumbnails are each frame's front (10 × 16 units) at the tile's own device pixels, area-averaged from the art (owner
 *   round 8: an 8 px-per-unit copy stretched over the tile was the blur on hover), from the Store's lighter copy
 *   (`animation.preview`) only when it is as sharp as the tile needs; 24 MB a cape, 96 MB together, cut off the main thread.
 * - Streamed (owner round 13: a cape moves within a second): strips are fetched four at a time per cape in the order they
 *   play, from the one the wall clock is about to show, and a preview or thumbnail moves once that one is in, holding its
 *   latest frame while the rest come in. Decodes go through one queue for the page, three at a time, the cape most recently pointed at first; nothing moves while the window is hidden or behind another, or nobody has used it
 *   for a minute (lib/renderLoop.ts `motionWanted`), and each thumbnail only while it is on screen.
 */
import { frameAt, framePlace, heldFrame, isPlayable, playOrder, playsSharp, previewScale, stagePreviewOf, type CapeAnimation } from "../../lib/capeAnimation";
import type { PlayableAnimation } from "../../lib/capeSource";
import { CAPE_FRONT, thumbnailPlan, type ThumbSize } from "../../lib/capeThumbnail";
import { decodeStrip, eachStrip, loadStrips, releaseStrips, stripsDone } from "../../lib/capeStrips";
import { createDecodeQueue, createRecency } from "../../lib/decodeQueue";
import { motionWanted } from "../../lib/renderLoop";
import { onWindowFocus } from "../../lib/windowFocus";

/** Where an animated cape's strips come from: PNG bytes, one strip at a time; `preview`: the Store's lighter copy's. */
export type AnimationSource = {
  key: string;
  manifest: CapeAnimation;
  strip: (index: number) => Promise<ArrayBuffer>;
  preview?: { manifest: CapeAnimation; strip: (index: number) => Promise<ArrayBuffer> };
  /** Fetches strip `index` (of the lighter copy with `preview`) into Flint's disk cache only: nothing comes back. */
  warm?: (index: number, preview: boolean) => Promise<unknown>;
  /** HD strips decoded at their own size, not halved: the stage's sharp set ({@link sharpStageSource}). */
  full?: boolean;
};

// ---------- prefetch: what a hover will play, fetched while the tile is on screen ----------

/** Prefetches running at once (behind anything a preview asks for: the Rust side downloads them in the background). */
const PREFETCHES = 2;
/** A tile on screen this long has its strips prefetched (scrolling past fetches nothing). */
export const PREFETCH_AFTER_MS = 400;
const warmed = new Set<string>();
const prefetchQueue: { key: string; run: () => Promise<unknown> }[] = [];
let prefetching = 0;

function pumpPrefetch() {
  while (prefetching < PREFETCHES && prefetchQueue.length) {
    const job = prefetchQueue.shift()!;
    prefetching++;
    job.run().finally(() => {
      prefetching--;
      pumpPrefetch();
    });
  }
}

/**
 * Fetches into the disk cache the strips a hover on this cape's tile plays first (owner round 13: a tile moves within a second
 * of the pointer, cold): the Store's lighter copy when it has one (the tile's first frames), else its own strips. Once per cape
 * and session; returns the way to take it back off the queue (the tile left the screen before its turn).
 */
export function prefetchAnimation(source: AnimationSource): () => void {
  const warm = source.warm;
  if (!warm || warmed.has(source.key)) return () => {};
  const light = source.preview?.manifest ?? null;
  const anim = light ?? source.manifest;
  const job = {
    key: source.key,
    run: async () => {
      warmed.add(source.key);
      for (const i of playOrder(anim, Date.now() + 1000)) await warm(i, !!light).catch(() => {});
    },
  };
  prefetchQueue.push(job);
  pumpPrefetch();
  return () => {
    const at = prefetchQueue.indexOf(job);
    if (at >= 0) prefetchQueue.splice(at, 1);
  };
}

/**
 * The page's strip decodes, three at a time, the cape most recently pointed at (selected, or a tile hovered) first: the
 * cape under the pointer never waits behind the ones passed over.
 */
const queue = createDecodeQueue(3);
const recency = createRecency();
const STAGE_FIRST = 1e9;

// ---------- an item pointed at, for the stage ----------

/** Sets kept (a hovered or selected cape's full strips, halved: up to ~46 MB each for 120 HD frames). */
const PREVIEWS_KEPT = 4;
const RELEASE_AFTER_MS = 10_000;
/**
 * A set of frames being decoded or kept. `stage`: a stage asked for it (it is then decoded first and never given up);
 * `wanters`: tiles that asked for it (a tile's sharp frames are cut from it) and haven't let go yet; `complete`: every strip in.
 */
type SetEntry = { frames: Promise<PlayableAnimation<ImageBitmap>>; wanters: number; stage: boolean; complete: boolean };
const previews = new Map<string, SetEntry>();
/** Thrown when nobody wants a set being decoded any more (only tiles asked, and the pointer left them all). */
const UNWANTED_SET = new Error("frames no longer wanted");
/** The ones playing (their first strip in), for a preview's first render (no flash of the poster for a cape already played). */
const decoded = new Map<string, PlayableAnimation<ImageBitmap>>();

/** A set already playable, or null. */
export const knownFrames = (key: string) => decoded.get(key) ?? null;

/**
 * The stage's set of an animation: its full strips, or for an HD cape the Store's 16 px-per-unit copy when it has one (what
 * the stage draws anyway, a quarter of the bytes; lib/capeAnimation.ts `stagePreviewOf`). A copy at 8 is the cards' only.
 */
export const stageSource = (source: AnimationSource): AnimationSource =>
  source.preview && stagePreviewOf({ ...source.manifest, preview: source.preview.manifest })
    ? { key: `${source.key}:s16`, manifest: source.preview.manifest, strip: source.preview.strip }
    : { key: `${source.key}:f`, manifest: source.manifest, strip: source.strip };

/**
 * The stage's sharp set of an HD animation (bug 8, 1.0.9): its full strips at their own 32 px per unit, which YOUR PLAYER
 * swaps to once they are all in (lib/capeAnimation.ts `playsSharp`); null when the stage set is already the art's own size.
 * Only a stage asks for it (never a tile or a hover), and at most {@link SHARP_KEPT} are kept when no stage holds them.
 */
export const sharpStageSource = (source: AnimationSource): AnimationSource | null =>
  playsSharp(source.manifest) ? { key: `${source.key}:x`, manifest: source.manifest, strip: source.strip, full: true } : null;

/** Whether every strip of a set is in (the stage swaps to a sharp set only then, so it never holds a frame mid-loop). */
export const framesComplete = (key: string) => previews.get(key)?.complete ?? false;

/**
 * The item's strips for the stage's cape driver; the same object while it is kept. Streams (owner round 13): it resolves as
 * soon as the strip the wall clock is on is decoded, and the rest fill in, in the order they play (lib/capeStrips.ts). Rejects
 * if a strip fails before that; one failing later frees the strips (the stage then shows the poster).
 * Without `signal` it is a stage's (decoded before any tile's work); a tile passes its `signal` and the decoding stops if
 * every tile that asked let go before a stage asked too. Hovering a tile thus decodes the set the stage will show:
 * clicking it then plays at once, and the tile's sharp frames are cut from the same decode.
 */
export function previewFrames(source: AnimationSource, signal?: AbortSignal): Promise<PlayableAnimation<ImageBitmap>> {
  const key = source.key;
  recency.touch(key);
  let entry = previews.get(key);
  // One every asker let go of before it was whole is stopping: start again rather than hand out its rejection.
  if (entry && !entry.stage && entry.wanters <= 0 && !entry.complete) entry = undefined;
  const fresh = !entry;
  if (!entry) entry = { frames: null as unknown as SetEntry["frames"], wanters: 0, stage: false, complete: false };
  const mine: SetEntry = entry;
  previews.delete(key);
  previews.set(key, mine);
  if (!signal) mine.stage = true;
  else if (!mine.complete) {
    mine.wanters++;
    let counted = true;
    const done = () => {
      if (counted) mine.wanters--;
      counted = false;
    };
    signal.addEventListener("abort", done, { once: true });
    // Wanted until every strip is in (not only the first: the rest stream in after it), or the tile lets go.
    const whole = () => mine.frames.then((f) => stripsDone(f.strips)).then(done, done);
    if (!fresh) whole();
    else queueMicrotask(whole);
  }
  if (fresh) {
    const wanted = () => mine.stage || mine.wanters > 0;
    // The stage's frames before any tile's (YOUR PLAYER is the big picture; a tile shows its lighter copy meanwhile).
    const run = <T,>(task: () => Promise<T>) =>
      queue.run(
        () => (mine.stage ? STAGE_FIRST : 0) + recency.of(key),
        () => (wanted() ? task() : Promise.reject(UNWANTED_SET)),
      );
    const order = playOrder(source.manifest, Date.now());
    mine.frames = loadStrips(source.manifest, source.strip, run, { order, wanted, full: source.full }).then((strips) => ({ manifest: source.manifest, strips }));
    mine.frames.then(
      (frames) => {
        if (previews.get(key) !== mine) return;
        decoded.set(key, frames);
        stripsDone(frames.strips).then(
          () => (mine.complete = true),
          // A strip failed (or nobody wants the rest): its strips are freed, so it is forgotten and asked for again.
          () => {
            if (previews.get(key) !== mine) return;
            previews.delete(key);
            decoded.delete(key);
          },
        );
      },
      () => previews.get(key) === mine && previews.delete(key),
    );
    trimPreviews();
  }
  return mine.frames;
}

/**
 * Sets a stage is showing: never freed while held. (Before, the oldest set was freed after six newer ones however it was
 * used: clicking through a few HD capes, whose lighter and full sets count two each, froze the worn cape and any cape
 * picked again on its first frame, because the stage kept the freed set and held its poster.)
 */
const held = new Map<string, number>();

/** Keeps the set `key` while the caller shows it; returns the way to let it go. */
export function holdFrames(key: string): () => void {
  held.set(key, (held.get(key) ?? 0) + 1);
  return () => {
    const n = (held.get(key) ?? 1) - 1;
    if (n > 0) held.set(key, n);
    else held.delete(key);
    trimPreviews();
  };
}

/** Sharp sets (full-size HD strips, up to ~184 MB for 120 frames) kept when no stage holds them: the last one shown. */
const SHARP_KEPT = 1;
const isSharp = (key: string) => key.endsWith(":x");

/** Frees the least recently asked sets past the four kept (sharp ones past one), never one a stage holds. */
function trimPreviews() {
  let sharp = 0;
  previews.forEach((_, key) => isSharp(key) && !held.has(key) && sharp++);
  for (const [key, { frames }] of previews) {
    const over = isSharp(key) ? sharp > SHARP_KEPT : false;
    if (previews.size <= PREVIEWS_KEPT && !over) continue;
    if (held.has(key)) continue;
    if (isSharp(key)) sharp--;
    previews.delete(key);
    decoded.delete(key);
    frames.then((f) => window.setTimeout(() => !held.has(key) && !previews.has(key) && releaseStrips(f.strips), RELEASE_AFTER_MS), () => {});
  }
}

// ---------- thumbnails ----------

/**
 * A cape's thumbnail frames. Streams like the stage's strips: handed over with the frames of the strip due first, the rest
 * filling in (`done` settles when every frame is cut; it rejects when they couldn't be, and the frames are then freed).
 */
export type Thumbnail = {
  manifest: CapeAnimation;
  width: number;
  height: number;
  bytes: number;
  draw(ctx: CanvasRenderingContext2D, index: number): void;
  done: Promise<void>;
};

/** A cape's thumbnail frames at most this many bytes (RGBA), all of them at most THUMBS_BUDGET (least recently used go). */
const THUMB_BUDGET = 24 * 1024 * 1024;
const THUMBS_BUDGET = 96 * 1024 * 1024;
const thumbs = new Map<string, ThumbEntry>();

/** Thrown when nobody wants a thumbnail being cut any more (the pointer left the tile before it was ready). */
const UNWANTED = new Error("thumbnail no longer wanted");

/**
 * Frames filled in as they are cut, drawn with the latest one in standing in for one still on its way. `start()` gives the
 * thumbnail once `first` is in, `finish()`/`fail()` settle `done` (failing frees every frame).
 */
function streamedThumbnail(anim: CapeAnimation, width: number, height: number) {
  const frames: ImageBitmap[] = new Array(anim.frameCount);
  let settle!: { resolve: () => void; reject: (e: unknown) => void };
  const done = new Promise<void>((resolve, reject) => (settle = { resolve, reject }));
  done.catch(() => {});
  const thumb: Thumbnail = {
    manifest: anim,
    width,
    height,
    bytes: width * height * 4 * anim.frameCount,
    done,
    draw(ctx, index) {
      const g = heldFrame(anim.frameCount, index, (f) => !!frames[f] && frames[f].width > 0);
      if (g < 0) return;
      ctx.imageSmoothingEnabled = false;
      ctx.clearRect(0, 0, width, height);
      ctx.drawImage(frames[g], 0, 0);
    },
  };
  let failed = false;
  return {
    thumb,
    frames,
    get failed() {
      return failed;
    },
    finish: () => settle.resolve(),
    fail(e: unknown) {
      if (failed) return;
      failed = true;
      frames.forEach((b) => b?.close());
      settle.reject(e);
    },
  };
}

async function cutThumbnail(full: AnimationSource, want: ThumbSize, key: string, wanted: () => boolean, light: boolean, signal: AbortSignal): Promise<Thumbnail> {
  const plan = thumbnailPlan(full.manifest, full.preview?.manifest ?? null, want, THUMB_BUDGET);
  // `light`: the lighter copy, smoothed up to the tile, only to start moving while the sharp frames are cut.
  if (light) Object.assign(plan, { light: true, pixelated: false });
  // The sharp frames from the stage's own decode when it has the pixels the tile needs (an HD cape's strips, halved): one
  // decode for both, and a click on the tile then plays at once.
  if (!plan.light && previewScale(full.manifest) >= plan.height / CAPE_FRONT.height) return fromStageSet(full, plan, signal);
  const source = plan.light && full.preview ? full.preview : full;
  const anim = source.manifest;
  if (!isPlayable(anim)) throw new Error("not playable");
  const { width, height } = plan;
  const out = streamedThumbnail(anim, width, height);
  /** Strip `i`'s frames, cut: the strip at the art's own size (decoded, used and freed at once), each frame's front
   * area-averaged straight to the tile's pixels, never through a half-size copy or every n-th pixel. */
  const cutStrip = async (i: number, bytes: ArrayBuffer) => {
    const strip = await decodeStrip(bytes, anim, i, true);
    try {
      const unit = anim.scale;
      const crops: Promise<ImageBitmap>[] = [];
      for (let f = 0; f < anim.strips[i].frames; f++) {
        // Cropped and scaled by the browser off the main thread.
        crops.push(
          createImageBitmap(strip, CAPE_FRONT.x * unit, f * anim.height + CAPE_FRONT.y * unit, CAPE_FRONT.width * unit, CAPE_FRONT.height * unit, {
            resizeWidth: width,
            resizeHeight: height,
            resizeQuality: plan.pixelated ? "pixelated" : "high",
          }),
        );
      }
      const cut = await Promise.all(crops);
      if (out.failed) return cut.forEach((b) => b.close());
      cut.forEach((bitmap, f) => (out.frames[i * anim.framesPerStrip + f] = bitmap));
    } finally {
      strip.close();
    }
  };
  // In the order they play, from the strip the wall clock is about to show: the tile moves once that one is cut.
  const order = playOrder(anim, Date.now());
  let next = 0;
  let left = order.length;
  return new Promise<Thumbnail>((resolve, reject) => {
    let handed = false;
    const worker = async () => {
      while (!out.failed && next < order.length) {
        const i = order[next++];
        try {
          if (!wanted()) throw UNWANTED;
          // Fetched side by side (the network is the wait), decoded and cut off the main thread a few at a time.
          const bytes = await source.strip(i);
          if (!wanted()) throw UNWANTED;
          await queue.run(() => recency.of(key), () => cutStrip(i, bytes));
        } catch (e) {
          out.fail(e);
          if (!handed) reject(e);
          return;
        }
        if (!handed && out.frames[order[0] * anim.framesPerStrip]) {
          handed = true;
          resolve(out.thumb);
        }
        if (--left === 0) out.finish();
      }
    };
    for (let w = 0; w < Math.min(4, order.length); w++) void worker();
  });
}

/** A tile's frames cropped from the stage's decoded set, each frame's front area-averaged to the tile's pixels, as its strips come in. */
async function fromStageSet(full: AnimationSource, plan: { width: number; height: number; pixelated: boolean }, signal: AbortSignal): Promise<Thumbnail> {
  const set = await previewFrames(stageSource(full), signal);
  const anim = set.manifest;
  const { width, height } = plan;
  const out = streamedThumbnail(anim, width, height);
  const cutStrip = async (s: number) => {
    const bitmap = set.strips[s];
    if (!bitmap || bitmap.width === 0) throw UNWANTED;
    // 1, or ½ for a strip decoded at half size.
    const k = bitmap.width / anim.width;
    const unit = anim.scale * k;
    const first = s * anim.framesPerStrip;
    const batch: Promise<ImageBitmap>[] = [];
    for (let f = first; f < first + anim.strips[s].frames; f++) {
      const { y } = framePlace(anim, f);
      batch.push(
        createImageBitmap(bitmap, CAPE_FRONT.x * unit, y * k + CAPE_FRONT.y * unit, CAPE_FRONT.width * unit, CAPE_FRONT.height * unit, {
          resizeWidth: width,
          resizeHeight: height,
          resizeQuality: plan.pixelated ? "pixelated" : "high",
        }),
      );
    }
    const cut = await Promise.all(batch);
    if (out.failed) return cut.forEach((b) => b.close());
    cut.forEach((b, i) => (out.frames[first + i] = b));
  };
  let left = anim.strips.length;
  return new Promise<Thumbnail>((resolve, reject) => {
    let handed = false;
    let stop = () => {};
    const fail = (e: unknown) => {
      stop();
      out.fail(e);
      if (!handed) reject(e);
    };
    stripsDone(set.strips).catch(fail);
    stop = eachStrip(set.strips, (s) => {
      if (signal.aborted && !handed) return fail(UNWANTED);
      cutStrip(s).then(() => {
        if (out.failed) return;
        if (!handed) {
          handed = true;
          resolve(out.thumb);
        }
        if (--left === 0) {
          stop();
          out.finish();
        }
      }, fail);
    });
  });
}

const thumbKey = (source: AnimationSource, want: ThumbSize, light: boolean) => `${source.key}:${Math.round(want.width)}x${Math.round(want.height)}${light ? ":light" : ""}`;

/**
 * Whether the sharp thumbnail comes from the full strips while the Store's lighter copy could start the tile moving sooner
 * (an HD cape whose copy is 8 px per unit): the tile then plays that copy for the moment the sharp frames take.
 */
export function startsLight(source: AnimationSource, want: ThumbSize): boolean {
  return !!source.preview && !thumbnailPlan(source.manifest, source.preview.manifest, want, THUMB_BUDGET).light && !thumbs.get(thumbKey(source, want, false))?.bytes;
}

/** Frees the lighter copy's thumbnail once the sharp one shows. */
export function dropLight(source: AnimationSource, want: ThumbSize) {
  thumbs.delete(thumbKey(source, want, true));
}

type ThumbEntry = { frames: Promise<Thumbnail>; bytes: number; wanters: number; stop: AbortController; complete: boolean };

/**
 * The animation's thumbnail frames at `want` device pixels (the tile's own), cut once per size and shared; the least
 * recently used go past 96 MB. Cutting stops (and the promise rejects, or the frames are freed) once every caller's `signal`
 * aborted before it was whole: a tile the pointer only passed over never keeps the queue busy.
 */
export function thumbnailFrames(source: AnimationSource, want: ThumbSize, signal?: AbortSignal, light = false): Promise<Thumbnail> {
  const key = thumbKey(source, want, light);
  recency.touch(key);
  let entry = thumbs.get(key);
  // One every tile let go of before it was whole is stopping: cut it again rather than hand out its rejection.
  if (entry && !entry.complete && entry.stop.signal.aborted) entry = undefined;
  const fresh = !entry;
  if (!entry) entry = { frames: null as unknown as Promise<Thumbnail>, bytes: 0, wanters: 0, stop: new AbortController(), complete: false };
  const mine: ThumbEntry = entry;
  thumbs.delete(key);
  thumbs.set(key, mine);
  if (!mine.complete) {
    // Counted before the cut starts: it checks for callers before each strip. Wanted until every frame is cut.
    mine.wanters++;
    let counted = true;
    const done = () => {
      if (counted) mine.wanters--;
      counted = false;
      // Nobody waits for it any more and it isn't whole: it stops (and the set it may be cut from can stop too).
      if (mine.wanters <= 0 && !mine.complete) mine.stop.abort();
    };
    signal?.addEventListener("abort", done, { once: true });
    if (fresh) mine.frames = cutThumbnail(source, want, key, () => mine.wanters > 0, light, mine.stop.signal);
    mine.frames.then(
      (t) =>
        t.done.then(() => {
          mine.complete = true;
          done();
        }, done),
      done,
    );
  }
  if (fresh)
    mine.frames.then(
      (t) => {
        mine.bytes = t.bytes;
        t.done.catch(() => thumbs.get(key) === mine && thumbs.delete(key));
        let total = 0;
        thumbs.forEach((e) => (total += e.bytes));
        for (const [k, e] of thumbs) {
          if (total <= THUMBS_BUDGET) break;
          if (k === key || !e.bytes) continue;
          thumbs.delete(k);
          total -= e.bytes;
        }
      },
      () => thumbs.get(key) === mine && thumbs.delete(key),
    );
  return mine.frames;
}

/** The frame of `thumb` at `epochMs`, on the wall clock as everywhere else. */
export const thumbnailFrame = (thumb: Thumbnail, epochMs: number) => frameAt(thumb.manifest, epochMs);

// ---------- the thumbnails' clock ----------

type Tick = (now: number) => void;
const ticks = new Set<Tick>();
let raf = 0;
let detach: (() => void) | null = null;
const activity = { focused: true, visible: true, inputAt: 0 };

const wanted = () => motionWanted({ enabled: true, visible: activity.visible, focused: activity.focused, now: performance.now(), inputAt: activity.inputAt });

function frame() {
  raf = 0;
  if (!ticks.size || !wanted()) return;
  const now = Date.now();
  ticks.forEach((tick) => tick(now));
  raf = requestAnimationFrame(frame);
}

function wake() {
  if (!raf && ticks.size && wanted()) raf = requestAnimationFrame(frame);
}

function attach() {
  activity.focused = document.hasFocus();
  activity.visible = !document.hidden;
  activity.inputAt = performance.now();
  const onInput = () => {
    activity.inputAt = performance.now();
    wake();
  };
  const onFocus = (focused: boolean) => {
    activity.focused = focused;
    if (focused) onInput();
  };
  const onVisibility = () => {
    activity.visible = !document.hidden;
    wake();
  };
  const onWebFocus = () => onFocus(true);
  const onWebBlur = () => onFocus(false);
  const offNative = onWindowFocus(onFocus);
  window.addEventListener("pointermove", onInput, { passive: true });
  window.addEventListener("pointerdown", onInput, { passive: true });
  window.addEventListener("wheel", onInput, { passive: true });
  window.addEventListener("keydown", onInput);
  window.addEventListener("focus", onWebFocus);
  window.addEventListener("blur", onWebBlur);
  document.addEventListener("visibilitychange", onVisibility);
  detach = () => {
    offNative();
    window.removeEventListener("pointermove", onInput);
    window.removeEventListener("pointerdown", onInput);
    window.removeEventListener("wheel", onInput);
    window.removeEventListener("keydown", onInput);
    window.removeEventListener("focus", onWebFocus);
    window.removeEventListener("blur", onWebBlur);
    document.removeEventListener("visibilitychange", onVisibility);
  };
}

/**
 * Calls `tick` with the wall clock (ms) once a display frame while thumbnails should move; returns the way to stop.
 * Nothing runs once no thumbnail listens, the window is hidden or behind another, or nobody has used it for a minute.
 */
export function onThumbnailTick(tick: Tick): () => void {
  if (!ticks.size && !detach) attach();
  ticks.add(tick);
  wake();
  return () => {
    ticks.delete(tick);
    if (!ticks.size) {
      if (raf) cancelAnimationFrame(raf);
      raf = 0;
      detach?.();
      detach = null;
    }
  };
}
