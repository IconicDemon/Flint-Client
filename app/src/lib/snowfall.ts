// Home's winter snow (features/season Snowfall): every flake its own, from a seeded random, so nothing repeats across the window
// (fit review 12-22: the old tiled layers showed the same pairs of flakes every ~590 px at 3325 x 904). Pure.

/** One flake: where it starts across (0..1 of the width), how it falls and sways, and how it looks. */
export type Flake = {
  /** Left edge, as a share of the zone's width (0..1). */
  x: number;
  /** Seconds to fall the zone's height (its own speed). */
  fall: number;
  /** Where in its fall it is at the start (seconds into it: a negative animation delay). */
  phase: number;
  /** How far it drifts sideways over the whole fall, CSS px (mostly with the wind, some against). */
  drift: number;
  /** How far it sways either side of its line, CSS px. */
  sway: number;
  /** Its square's side, CSS px (whole: crisp pixel snow). */
  size: number;
  /** Its opacity (0..1): the far ones fainter. */
  alpha: number;
};

/**
 * Three depths, far to near, as the old layers had them (light on purpose, owner 12-06): flakes per million CSS px², their
 * size, opacity, falling speed (CSS px a second) and drift with the wind (CSS px a second).
 */
export const SNOW_DEPTHS = [
  { perMillion: 70, size: 2, alpha: 0.38, speed: 8, wind: 1.7 },
  { perMillion: 36, size: 2, alpha: 0.62, speed: 15, wind: 3.3 },
  { perMillion: 18, size: 4, alpha: 0.85, speed: 29, wind: 6.4 },
] as const;

/** The most flakes at once, whatever the window (a 4K window has the same light snow, a little sparser, at a fixed cost). */
export const MAX_FLAKES = 220;

/** A small seeded random (mulberry32): the same snow for the same seed, any seed a different one. */
export function seeded(seed: number): () => number {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * The flakes for a zone {@code width} x {@code height} CSS px: as many as the depths' densities ask for its area (never more
 * than {@link MAX_FLAKES}, the depths kept in proportion), each with its own place across, speed (±25 %), phase, drift and
 * sway. The same seed and size give the same snow.
 */
export function snowFlakes(width: number, height: number, seed = 1221): Flake[] {
  const w = Math.max(0, width);
  const h = Math.max(1, height);
  const area = (w * h) / 1_000_000;
  const wanted = SNOW_DEPTHS.map((d) => d.perMillion * area);
  const total = wanted.reduce((a, b) => a + b, 0);
  const scale = total > MAX_FLAKES ? MAX_FLAKES / total : 1;
  const random = seeded(seed);
  const flakes: Flake[] = [];
  SNOW_DEPTHS.forEach((d, i) => {
    const n = Math.round(wanted[i] * scale);
    for (let k = 0; k < n; k++) {
      const speed = d.speed * (0.75 + random() * 0.5);
      // Falls a little more than the zone (it starts just above and ends just below).
      const fall = (h + 16) / speed;
      // Mostly with the wind, a few still or against it.
      const drift = d.wind * fall * (random() * 1.6 - 0.3);
      flakes.push({
        x: random(),
        fall: round(fall),
        phase: round(random() * fall),
        drift: round(drift),
        sway: round(2 + random() * (4 + 4 * i)),
        size: d.size,
        alpha: round(d.alpha * (0.8 + random() * 0.2)),
      });
    }
  });
  return flakes;
}

function round(v: number): number {
  return Math.round(v * 100) / 100;
}
