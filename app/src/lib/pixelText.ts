/**
 * Pixel-font text drawn hard-edged (ui/PixelText.tsx): the text is set once at the font's own size (one canvas pixel per
 * font dot), every pixel becomes either ink or nothing, and the result is scaled up by a whole number. These are the pure
 * steps, so they are tested.
 */

/** Monocraft: 9 dots to the em (1080 units, 120 a dot); every letter is 6 dots wide (5 of ink, 1 of space). */
export const PIXEL_EM = 9;
export const PIXEL_ADVANCE = 6;

/**
 * Turns anti-aliased text into two-colour text, in place: a pixel at least half covered (alpha 128 or more) becomes `ink`
 * at full opacity, anything less becomes fully transparent. Returns how many pixels were ink.
 */
export function thresholdAlpha(data: Uint8ClampedArray, ink: readonly [number, number, number]): number {
  let count = 0;
  for (let i = 0; i < data.length; i += 4) {
    if (data[i + 3] >= 128) {
      data[i] = ink[0];
      data[i + 1] = ink[1];
      data[i + 2] = ink[2];
      data[i + 3] = 255;
      count++;
    } else {
      data[i] = data[i + 1] = data[i + 2] = data[i + 3] = 0;
    }
  }
  return count;
}

/** How many pixels are neither empty nor fully opaque (the blended ones a hard-edged font must not have). */
export function partialPixels(data: Uint8ClampedArray): number {
  let n = 0;
  for (let i = 3; i < data.length; i += 4) if (data[i] !== 0 && data[i] !== 255) n++;
  return n;
}

/**
 * Words into at most `maxLines` lines of at most `maxChars` letters (a monospaced font: width is letters), breaking at
 * spaces. Null when they don't fit, so the caller can try a smaller scale.
 */
export function wrapWords(text: string, maxChars: number, maxLines: number): string[] | null {
  const words = text.trim().split(/\s+/).filter(Boolean);
  if (!words.length) return [""];
  const lines: string[] = [];
  let line = "";
  for (const word of words) {
    if ([...word].length > maxChars) return null;
    const next = line ? `${line} ${word}` : word;
    if ([...next].length <= maxChars) line = next;
    else {
      lines.push(line);
      line = word;
    }
  }
  lines.push(line);
  return lines.length <= maxLines ? lines : null;
}

/** "rgb(12, 34, 56)" / "rgba(…)" / "#abc" / "#aabbcc" as [r, g, b] (black when it can't be read). */
export function parseColor(css: string): [number, number, number] {
  const rgb = css.match(/rgba?\(\s*(\d+)[,\s]+(\d+)[,\s]+(\d+)/);
  if (rgb) return [+rgb[1], +rgb[2], +rgb[3]];
  const hex = css.trim().match(/^#([0-9a-f]{3}|[0-9a-f]{6})$/i);
  if (hex) {
    const h = hex[1].length === 3 ? [...hex[1]].map((c) => c + c).join("") : hex[1];
    return [parseInt(h.slice(0, 2), 16), parseInt(h.slice(2, 4), 16), parseInt(h.slice(4, 6), 16)];
  }
  return [0, 0, 0];
}

/**
 * One RGBA pixel per font dot from text drawn `s` canvas pixels a dot: each dot reads the pixel at its centre, where a
 * dot of the font is fully in or fully out (its edges, where the rasteriser blends, are never read). `src` is `srcWidth`
 * pixels wide; the result is `w` x `h` dots.
 */
export function sampleDots(src: Uint8ClampedArray, srcWidth: number, s: number, w: number, h: number): Uint8ClampedArray {
  const out = new Uint8ClampedArray(w * h * 4);
  const mid = Math.floor(s / 2);
  for (let y = 0; y < h; y++) {
    for (let x = 0; x < w; x++) {
      const i = ((y * s + mid) * srcWidth + (x * s + mid)) * 4;
      out.set(src.subarray(i, i + 4), (y * w + x) * 4);
    }
  }
  return out;
}
