/*
 * Flint's interface sounds, rendered from a short recipe into samples. One renderer for the launcher (played from an
 * AudioBuffer) and for the in-game .ogg files (game-runtime/tools/ui_sounds/make_ui_sounds.mjs imports this file), so
 * both sound exactly alike.
 *
 * Every sound is a few soft mallet taps on a small wooden or felt body: each tap is a handful of damped partials with a
 * rounded (raised-cosine) attack, a slight pitch settle at the start, a gentle low-pass and a fade to true zero at the end.
 * No noise or "air" anywhere, and no long ringing sine: every partial dies away in tens of milliseconds.
 *
 * Plain TypeScript with erasable types only, so Node can import it directly.
 */

/** One partial of a tap: frequency ratio to the tap's pitch, level, and decay as a multiple of the tap's decay. */
export type Partial = readonly [ratio: number, level: number, decayScale: number];

/** One tap: `at` seconds into the sound, pitch `f` Hz, `gain` relative to the loudest tap, decay `tau` seconds. */
export type Tap = { at: number; f: number; gain: number; tau: number };

/** A material: the partials every tap is made of, how it is struck and how dull it sounds. */
export type Material = {
  partials: readonly Partial[];
  /** Raised-cosine attack, seconds. 2 ms and up never clicks; longer is softer. */
  attack: number;
  /** The pitch starts this much higher and settles in ~10 ms: the "thock" of a struck body. */
  drop: number;
  /** Two-pole low-pass corner, Hz: how muted the material is. */
  lowpass: number;
};

export type Recipe = { taps: readonly Tap[]; peakDb: number };

export type SetName = "A" | "B" | "C";
export type CueName =
  | "click" | "tick" | "open" | "close" | "launch" | "success" | "error" | "message"
  | "toggle" | "request" | "online" | "sent";

/** The fade to zero at the end of every sound, and the silence after the last tap's decay. */
const END_FADE_S = 0.012;
const TAIL_TAUS = 4;
const DROP_TAU_S = 0.009;
const DC_HIGHPASS_HZ = 40;

export const MATERIALS: Record<SetName, Material> = {
  // A, Felt: a felt mallet on a small wooden box. The dullest and softest; a warm "tock" (~340 Hz).
  A: { partials: [[1, 1, 1], [2.32, 0.22, 0.55], [4.1, 0.06, 0.3]], attack: 0.004, drop: 0.1, lowpass: 2100 },
  // B, Wood: a muted rosewood bar under a soft mallet. A touch of tone, still short and round.
  B: { partials: [[1, 1, 1], [3.93, 0.16, 0.32], [9.1, 0.03, 0.14]], attack: 0.0025, drop: 0.05, lowpass: 3400 },
  // C, Pebble: a small rounded key under a fingertip. Quick pitch settle, almost no ring; the lightest.
  C: { partials: [[1, 1, 1], [2.0, 0.12, 0.5], [3.0, 0.04, 0.3]], attack: 0.003, drop: 0.28, lowpass: 2800 },
};

/** Each set's tap pitch and decay. */
const VOICE: Record<SetName, { p: number; tau: number }> = {
  A: { p: 340, tau: 0.02 },
  B: { p: 520, tau: 0.024 },
  C: { p: 620, tau: 0.013 },
};

/** The cues for one set, in that set's pitch and decay. Ratios keep every set on the same warm, consonant intervals. */
export function recipes(set: SetName): Record<CueName, Recipe> {
  const { p, tau } = VOICE[set];
  const tap = (at: number, ratio: number, gain = 1, decay = 1): Tap => ({ at, f: p * ratio, gain, tau: tau * decay });
  return {
    // A deliberate action: one soft tap.
    click: { taps: [tap(0, 1)], peakDb: -18 },
    // A slider step: a smaller, lighter tap.
    tick: { taps: [tap(0, 1.5, 1, 0.6)], peakDb: -23 },
    // Picking one of several in the launcher: the click, a little higher and lighter.
    toggle: { taps: [tap(0, 1.25, 1, 0.8)], peakDb: -20 },
    // Opening: two taps stepping up a fourth.
    open: { taps: [tap(0, 1), tap(0.05, 4 / 3, 0.8)], peakDb: -18 },
    // Closing: the same two taps stepping down, the second quieter.
    close: { taps: [tap(0, 4 / 3, 0.9), tap(0.045, 1, 0.75)], peakDb: -18.5 },
    // Play: three taps rising (root, third, fifth), the last left to settle a little longer. A soft "ready".
    launch: { taps: [tap(0, 0.75, 0.85), tap(0.07, 0.945, 0.9), tap(0.14, 1.125, 1, 2.2)], peakDb: -18 },
    // Done: two taps up a major third, the second a little longer.
    success: { taps: [tap(0, 1), tap(0.08, 1.25, 0.95, 1.6)], peakDb: -18 },
    // Something went wrong: two low taps stepping down. Noticeable, never alarming.
    error: { taps: [tap(0, 0.75), tap(0.09, 0.667, 0.9, 1.3)], peakDb: -18 },
    // A message: two soft taps, a step apart.
    message: { taps: [tap(0, 1.125, 0.9), tap(0.085, 1.333)], peakDb: -19 },
    // A friend request: three taps rising.
    request: { taps: [tap(0, 1, 0.85), tap(0.075, 1.125, 0.9), tap(0.15, 1.333, 1, 1.3)], peakDb: -19 },
    // A friend online: two soft taps up a fifth.
    online: { taps: [tap(0, 1, 0.85), tap(0.09, 1.5, 0.9, 1.3)], peakDb: -20 },
    // Your own send: the quietest single tap.
    sent: { taps: [tap(0, 1.333, 1, 0.7)], peakDb: -23 },
  };
}

const rise = (x: number) => 0.5 - 0.5 * Math.cos(Math.PI * Math.min(1, Math.max(0, x)));

/** Length of a recipe in seconds: the last tap's decay plus the end fade. */
export function duration(recipe: Recipe, material: Material): number {
  let end = 0;
  for (const t of recipe.taps) {
    const longest = Math.max(...material.partials.map(([, , d]) => d)) * t.tau;
    end = Math.max(end, t.at + material.attack + longest * TAIL_TAUS);
  }
  return end + END_FADE_S;
}

/** Renders a recipe to mono samples in [-1, 1], peak at `recipe.peakDb` dBFS. */
export function render(recipe: Recipe, material: Material, rate: number): Float32Array {
  const n = Math.max(2, Math.round(duration(recipe, material) * rate));
  const y = new Float64Array(n);
  for (const t of recipe.taps) {
    const start = Math.round(t.at * rate);
    for (const [ratio, level, decayScale] of material.partials) {
      const f0 = t.f * ratio;
      if (f0 >= rate / 2.2) continue;
      const tau = t.tau * decayScale;
      let phase = 0;
      for (let i = start; i < n; i++) {
        const s = (i - start) / rate;
        const env = rise(s / material.attack) * Math.exp(-Math.max(0, s - material.attack) / tau);
        if (s > material.attack && env < 1e-5) break;
        y[i] += Math.sin(phase) * env * level * t.gain;
        phase += (2 * Math.PI * f0 * (1 + material.drop * Math.exp(-s / DROP_TAU_S))) / rate;
      }
    }
  }
  // Two-pole low-pass (muted, warm), then a one-pole high-pass (no DC offset).
  const k = 1 - Math.exp((-2 * Math.PI * material.lowpass) / rate);
  const r = Math.exp((-2 * Math.PI * DC_HIGHPASS_HZ) / rate);
  let a = 0, b = 0, px = 0, hp = 0;
  for (let i = 0; i < n; i++) {
    a += k * (y[i] - a);
    b += k * (a - b);
    hp = r * (hp + b - px);
    px = b;
    y[i] = hp;
  }
  // Fade to true zero at the end; the first and last samples are exactly silent.
  const fade = Math.min(n - 1, Math.round(END_FADE_S * rate));
  for (let j = 0; j < fade; j++) y[n - fade + j] *= 1 - rise(j / (fade - 1));
  y[0] = 0;
  y[n - 1] = 0;
  let peak = 0;
  for (const v of y) peak = Math.max(peak, Math.abs(v));
  const g = peak > 0 ? 10 ** (recipe.peakDb / 20) / peak : 0;
  const out = new Float32Array(n);
  for (let i = 0; i < n; i++) out[i] = y[i] * g;
  return out;
}

/** The shipped set. */
export const SHIPPED_SET: SetName = "A";

/** One cue of the shipped set (or another set, for previews), rendered at `rate`. */
export function renderCue(cue: CueName, rate: number, set: SetName = SHIPPED_SET): Float32Array {
  return render(recipes(set)[cue], MATERIALS[set], rate);
}
