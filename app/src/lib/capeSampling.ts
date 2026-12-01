/**
 * How a cape texture is magnified on a launcher preview: HD artwork smoothly (linear), pixel art as crisp squares (nearest).
 * Far away both are area-averaged through mipmaps (lib/capeTexture.ts `crispCape`). The same rule as the game's
 * (game-runtime control/feature/CapeSampling.java, owner round 20): nearest magnification of a painted 16 to 32 px per unit
 * cape broke its one-pixel lines into jagged steps; a pixel-art cape (Minecraft's 64×32, or one enlarged block for block)
 * keeps its hard pixel edges.
 *
 * The test, on the cape region only (22 × 17 units), once per picture: its real detail (pixels per unit divided by the largest
 * power-of-two block in which every block is one colour); 16 or more is artwork, 4 or fewer pixel art, and 8 artwork only with
 * more than {@link ART_COLOURS} colours. Pure (RGBA bytes); the canvas read is in {@link smoothSource}.
 */

/** A cape at 8 real pixels per unit with more colours than this is painted art. */
export const ART_COLOURS = 256;
const ATLAS_W = 22;
const ATLAS_H = 17;

/** The RGBA pixel at `i` as one number, fully transparent pixels all alike. */
const px = (d: ArrayLike<number>, i: number) => (d[i + 3] === 0 ? 0 : ((d[i] << 24) | (d[i + 1] << 16) | (d[i + 2] << 8) | d[i + 3]) >>> 0);

function uniform(d: ArrayLike<number>, width: number, w: number, h: number, b: number): boolean {
  for (let y = 0; y < h; y++) {
    const row = y * width;
    const top = (y - (y % b)) * width;
    for (let x = 0; x < w; x++) {
      if (px(d, (row + x) * 4) !== px(d, (top + x - (x % b)) * 4)) return false;
    }
  }
  return true;
}

function colours(d: ArrayLike<number>, width: number, w: number, h: number, max: number): number {
  const seen = new Set<number>();
  for (let y = 0; y < h; y++) {
    for (let x = 0; x < w; x++) {
      seen.add(px(d, (y * width + x) * 4));
      if (seen.size >= max) return seen.size;
    }
  }
  return seen.size;
}

/**
 * Whether a cape picture (`rgba`: `width` pixels wide, at least the cape region tall; `scale` px per unit) is HD art. `rgba`
 * may hold only the cape region's rows when `width` is the whole texture's.
 */
export function smoothCape(rgba: ArrayLike<number>, width: number, scale: number): boolean {
  // QA's before/after build (VITE_QA_NEAREST_CAPES=1): every cape nearest up close, as before round 20.
  if ((import.meta as { env?: Record<string, string | undefined> }).env?.VITE_QA_NEAREST_CAPES === "1") return false;
  if (!Number.isInteger(scale) || scale < 8 || rgba.length < width * ATLAS_H * scale * 4) return false;
  const w = ATLAS_W * scale;
  const h = ATLAS_H * scale;
  let block = 1;
  while (block < scale && uniform(rgba, width, w, h, block * 2)) block *= 2;
  const detail = scale / block;
  if (detail >= 16) return true;
  if (detail < 8) return false;
  return colours(rgba, width, w, h, ART_COLOURS + 1) > ART_COLOURS;
}

const decided = new WeakMap<object, boolean>();

/** {@link smoothCape} of a picture (a whole 64×32-layout cape texture), read once through a canvas; false if it can't be read. */
export function smoothSource(source: (HTMLImageElement | HTMLCanvasElement | ImageBitmap) & { width: number; height: number }): boolean {
  const known = decided.get(source);
  if (known !== undefined) return known;
  let smooth = false;
  try {
    const width = "naturalWidth" in source && source.naturalWidth ? source.naturalWidth : source.width;
    const height = "naturalHeight" in source && source.naturalHeight ? source.naturalHeight : source.height;
    const scale = width / 64;
    if (Number.isInteger(scale) && scale >= 8 && height === scale * 32) {
      const canvas = document.createElement("canvas");
      canvas.width = ATLAS_W * scale;
      canvas.height = ATLAS_H * scale;
      const g = canvas.getContext("2d", { willReadFrequently: true });
      if (g) {
        g.imageSmoothingEnabled = false;
        g.drawImage(source, 0, 0);
        smooth = smoothCape(g.getImageData(0, 0, canvas.width, canvas.height).data, canvas.width, scale);
      }
    }
  } catch {
    smooth = false;
  }
  decided.set(source, smooth);
  return smooth;
}
