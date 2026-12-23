/**
 * An animated Flint cape's strips: fetched, decoded to ImageBitmaps and freed. Kept apart from capeTexture.ts (which needs
 * three.js) so the eager start-up path (Home's displayed cape, lib/displayedCape.ts) never pulls three.js into the first
 * bundle; the 3D previews load it with their own chunks.
 */
import { decodesHalved, stripType, type CapeAnimation } from "./capeAnimation";
const BITMAP: ImageBitmapOptions = { premultiplyAlpha: "none", colorSpaceConversion: "none" };

/**
 * The strip's frames as an ImageBitmap, checked against the manifest's size; HD strips decoded at half size (area-averaged,
 * as the reference for a sharp preview is: never every other pixel, which broke an HD cape's fine lines into a smear)
 * unless `full` (a thumbnail cut from it at once, then freed).
 */
export async function decodeStrip(bytes: ArrayBuffer, manifest: CapeAnimation, index: number, full = false): Promise<ImageBitmap> {
  const width = manifest.width;
  const height = manifest.strips[index].frames * manifest.height;
  const blob = new Blob([bytes], { type: stripType(bytes) });
  if (!full && decodesHalved(manifest)) {
    const half = { resizeWidth: width / 2, resizeHeight: height / 2 };
    try {
      const bitmap = await createImageBitmap(blob, { ...BITMAP, ...half, resizeQuality: "high" });
      if (bitmap.width === half.resizeWidth && bitmap.height === half.resizeHeight) return bitmap;
      bitmap.close();
    } catch {
      // A web view that can't resize while decoding: halve through a canvas below.
    }
    const whole = await createImageBitmap(blob, BITMAP);
    try {
      if (whole.width !== width || whole.height !== height) throw new Error("This cape's animation isn't the size the Flint Store listed.");
      const canvas = document.createElement("canvas");
      canvas.width = half.resizeWidth;
      canvas.height = half.resizeHeight;
      const g = canvas.getContext("2d")!;
      g.imageSmoothingEnabled = true;
      g.imageSmoothingQuality = "high";
      g.drawImage(whole, 0, 0, half.resizeWidth, half.resizeHeight);
      return await createImageBitmap(canvas);
    } finally {
      whole.close();
    }
  }
  const bitmap = await createImageBitmap(blob, BITMAP);
  if (bitmap.width !== width || bitmap.height !== height) {
    bitmap.close();
    throw new Error("This cape's animation isn't the size the Flint Store listed.");
  }
  return bitmap;
}


/** A set of strips being loaded: who listens for the rest, when it is whole, and whether it was released meanwhile. */
type Progress = { done: Promise<void>; listeners: Set<(index: number) => void>; released: boolean };
const progress = new WeakMap<ImageBitmap[], Progress>();

/** Strips fetched at once for one animation: the network, not the decode, is what a cold cape waits on. */
const FETCHES = 4;

/**
 * Calls `onStrip(i)` for every strip of `strips` (a set from {@link loadStrips}) decoded so far, then for each one decoded
 * later; returns the way to stop listening.
 */
export function eachStrip(strips: ImageBitmap[], onStrip: (index: number) => void): () => void {
  strips.forEach((s, i) => s && onStrip(i));
  const p = progress.get(strips);
  if (!p) return () => {};
  p.listeners.add(onStrip);
  return () => p.listeners.delete(onStrip);
}

/** Settles once every strip of `strips` is decoded (rejects if one failed: the set is then released). */
export function stripsDone(strips: ImageBitmap[]): Promise<void> {
  return progress.get(strips)?.done ?? Promise.resolve();
}

/**
 * An animation's strips, fetched with `fetchStrip` (four at a time) and decoded through `run` (the Store page's one queue,
 * features/store/capeFrames.ts; without it at once), in `order` (lib/capeAnimation.ts `playOrder`: the strip due first).
 * Streams (owner round 13: a cape moves within a second, not after its last strip): the array is handed over as soon as the
 * first strip in `order` is decoded and fills in as the rest are ({@link eachStrip}, {@link stripsDone}); previews hold the
 * latest frame that is in (`heldFrame`). `full`: HD strips at their own size, not halved (the stage's sharp set). If a strip fails (or `wanted()` turns false first), every strip decoded is freed:
 * before the hand-over the promise rejects, after it the strips are closed (width 0), which previews take as gone.
 */
export function loadStrips(
  manifest: CapeAnimation,
  fetchStrip: (index: number) => Promise<ArrayBuffer>,
  run: <T>(task: () => Promise<T>) => Promise<T> = (task) => task(),
  options: { order?: number[]; wanted?: () => boolean; full?: boolean } = {},
): Promise<ImageBitmap[]> {
  const order = options.order ?? manifest.strips.map((_, i) => i);
  const out: ImageBitmap[] = new Array(manifest.strips.length);
  let settle!: { resolve: () => void; reject: (e: unknown) => void };
  const p: Progress = { done: new Promise<void>((resolve, reject) => (settle = { resolve, reject })), listeners: new Set(), released: false };
  p.done.catch(() => {});
  progress.set(out, p);
  let next = 0;
  let failed: unknown = null;
  let left = order.length;
  // Development only: the QA harness reads each load's timings (first strip in, every strip in).
  const timing = import.meta.env?.DEV && typeof window !== "undefined" ? { strips: order.length, bytes: 0, start: performance.now(), first: -1, all: -1, failed: false } : null;
  if (timing) ((window as unknown as { __capeLoads?: unknown[] }).__capeLoads ??= []).push(timing);
  return new Promise<ImageBitmap[]>((handOver, refuse) => {
    let handed = false;
    const fail = (e: unknown) => {
      if (failed !== null) return;
      failed = e;
      if (timing) timing.failed = true;
      releaseStrips(out);
      settle.reject(e);
      if (!handed) refuse(e);
    };
    const worker = async () => {
      while (failed === null && !p.released && next < order.length) {
        const i = order[next++];
        try {
          if (options.wanted && !options.wanted()) throw new Error("frames no longer wanted");
          const bytes = await fetchStrip(i);
          if (timing) timing.bytes += bytes.byteLength;
          if (failed !== null || p.released) return;
          const bitmap = await run(() => decodeStrip(bytes, manifest, i, options.full));
          if (failed !== null || p.released) {
            bitmap.close();
            return;
          }
          out[i] = bitmap;
        } catch (e) {
          fail(e);
          return;
        }
        if (!handed && out[order[0]]) {
          handed = true;
          if (timing) timing.first = Math.round(performance.now() - timing.start);
          handOver(out);
        }
        p.listeners.forEach((l) => l(i));
        if (--left === 0) {
          if (timing) timing.all = Math.round(performance.now() - timing.start);
          settle.resolve();
        }
      }
    };
    for (let w = 0; w < Math.min(FETCHES, order.length); w++) void worker();
  });
}

/** Frees decoded strips; a set still loading stops, and strips decoded after this are closed at once. */
export function releaseStrips(strips: ImageBitmap[]) {
  const p = progress.get(strips);
  if (p) p.released = true;
  for (const s of strips) s?.close();
}
