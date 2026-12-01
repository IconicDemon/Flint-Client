/**
 * An animated cape as a flat thumbnail (the Store page's tiles): only the cape's front, at the tile's own device pixels,
 * within a memory budget. Pure, for the tests; the timing is lib/capeAnimation.ts's, the drawing features/store/capeFrames.ts's.
 */
import type { CapeAnimation } from "./capeAnimation.ts";

/** The cape's front in the 22×17 atlas (and the 64×32 texture), in units: what a flat thumbnail shows. */
export const CAPE_FRONT = { x: 1, y: 1, width: 10, height: 16 } as const;

/** The thumbnail's size in device pixels (the tile's cape box × devicePixelRatio). */
export type ThumbSize = { width: number; height: number };

export type ThumbPlan = {
  /** The frames' size: the tile's own pixels (smaller only past the budget). */
  width: number;
  height: number;
  /** Cut from the Store's lighter copy: only when it has at least as many pixels per unit as the tile shows. */
  light: boolean;
  /** Pixel art shown larger than its texels stays pixel for pixel; art with more texels than the tile is area-averaged. */
  pixelated: boolean;
};

/**
 * How to cut a cape's thumbnail frames for a tile `want` device pixels: at that size (owner round 8: an 8 px-per-unit
 * thumbnail stretched over the tile was the blur on hover), from the lighter copy only when it is as sharp as the tile
 * needs (else the full strips), all frames together within `budget` bytes as RGBA.
 */
export function thumbnailPlan(full: Pick<CapeAnimation, "scale" | "frameCount">, light: Pick<CapeAnimation, "scale"> | null, want: ThumbSize, budget: number): ThumbPlan {
  let width = Math.max(1, Math.round(want.width));
  let height = Math.max(1, Math.round(want.height));
  const bytes = width * height * 4 * full.frameCount;
  if (bytes > budget) {
    const k = Math.sqrt(budget / bytes);
    width = Math.max(1, Math.floor(width * k));
    height = Math.max(1, Math.floor(height * k));
  }
  const need = height / CAPE_FRONT.height;
  const useLight = !!light && light.scale >= need;
  const scale = useLight ? light!.scale : full.scale;
  return { width, height, light: useLight, pixelated: scale < need };
}
