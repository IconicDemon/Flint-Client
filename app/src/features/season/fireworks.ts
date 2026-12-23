// The New Year fireworks (Season.tsx Fireworks draws them): a short physical show in the sky behind Home's scene. Shells
// rise out of the haze over the village on a spark trail, slow as they climb and burst near the top; the stars fly out with
// randomised speeds and spread (never evenly spaced), slowed by air drag and pulled down by gravity, burn bright, then in
// their colour, then darken and shrink as they cool, flickering as they burn out. Burst shapes are the game's own: small
// ball, large ball, star, creeper and burst; some shells twinkle (stars that pop into short flashes of their colour).
// One colour a burst. Separate square stars (2 CSS px, 1 as they die), plain compositing: no trails on stars, no smear,
// glow, halo or additive blending; the brightness is the stars themselves. No DOM here: the caller owns the canvas, the
// clock and pausing.

export type Rgb = readonly [number, number, number];

/** Flame colours of real firework stars at natural saturation: strontium red, barium green, copper blue, sodium gold, a warm magnesium white. */
export const STAR_COLOURS: readonly Rgb[] = [
  [236, 84, 66],
  [112, 206, 124],
  [104, 146, 236],
  [246, 186, 96],
  [250, 228, 176],
];
/** The climbing shell's own burning fuse (its trail sparks are a little more orange). */
const SHELL_FLAME: Rgb = [255, 226, 180];
const SHELL_SPARK: Rgb = [255, 196, 120];

export type Kind = "smallBall" | "largeBall" | "star" | "creeper" | "burst";

type Star = {
  x: number;
  y: number;
  vx: number;
  vy: number;
  age: number;
  life: number;
  drag: number;
  colour: Rgb;
  /** Twinkle: pops into flashes at this age (seconds), then is gone. */
  pop: number;
  /** A twinkle flash (a short blink of the star's colour, no motion to speak of). */
  flash: boolean;
  size: number;
  seed: number;
};

type Shell = { x: number; y: number; vx: number; vy: number; burstAt: number; kind: Kind; colour: Rgb; twinkle: boolean; spark: number };

export type Show = {
  /** Seconds since the show began (only advanced while it plays). */
  time: number;
  shells: Shell[];
  stars: Star[];
  /** Shells still to launch: [at seconds, x fraction, kind]. */
  plan: { at: number; x: number; kind: Kind }[];
  /** The sky's size in CSS px (the canvas: the sky band above Home's scene). */
  w: number;
  h: number;
  rand: () => number;
};

/** At most this many stars at once (a busy finale stays smooth on a slow laptop). */
export const MAX_STARS = 2400;

/** Weighted burst shapes: mostly balls and bursts, a star now and then, a creeper rarely. */
const KIND_WEIGHTS: [Kind, number][] = [
  ["largeBall", 0.3],
  ["burst", 0.3],
  ["smallBall", 0.22],
  ["star", 0.12],
  ["creeper", 0.06],
];
const pickKind = (r: number): Kind => {
  let acc = 0;
  for (const [k, w] of KIND_WEIGHTS) {
    acc += w;
    if (r < acc) return k;
  }
  return "largeBall";
};

/**
 * Where shells may burst across the window (fractions of its width): the open sky left and right of the player, clear of
 * the tree's star, the player's head and name, and under the right column's cards only at the edge.
 */
export const SKY_BANDS: readonly (readonly [number, number])[] = [
  [0.33, 0.43],
  [0.7, 0.75],
];
const skyX = (r: () => number) => {
  const band = SKY_BANDS[r() < 0.62 ? 0 : 1];
  return band[0] + r() * (band[1] - band[0]);
};

/** A show of about `seconds` (12 by default): single shells, a few pairs, then a short finale. */
export function planShow(rand: () => number, seconds = 12): Show["plan"] {
  const plan: Show["plan"] = [];
  let t = 0.2;
  while (t < seconds - 4) {
    plan.push({ at: t, x: skyX(rand), kind: pickKind(rand()) });
    if (rand() < 0.25) plan.push({ at: t + 0.15 + rand() * 0.25, x: skyX(rand), kind: pickKind(rand()) });
    t += 0.6 + rand() * 0.65;
  }
  // The finale: a quick volley.
  for (let k = 0; k < 6; k++) plan.push({ at: t + k * (0.15 + rand() * 0.1), x: skyX(rand), kind: k % 2 ? "burst" : "largeBall" });
  return plan.sort((a, b) => a.at - b.at);
}

export function createShow(w: number, h: number, rand: () => number = Math.random, seconds = 12): Show {
  return { time: 0, shells: [], stars: [], plan: planShow(rand, seconds), w, h, rand };
}

/** Gravity and burst sizes scale with the sky's height, so the show looks the same in a small or a 4K window. */
const gravity = (s: Show) => s.h * 0.32;

function launch(s: Show, xFrac: number, kind: Kind) {
  const r = s.rand;
  const g = gravity(s) * 1.6;
  // Bursts high in the sky band (its top 18-45 %), well above the ridge line.
  const apex = s.h * (0.18 + r() * 0.27);
  const climb = s.h - apex;
  const vy = -Math.sqrt(2 * g * climb);
  const colour = STAR_COLOURS[Math.floor(r() * STAR_COLOURS.length)];
  s.shells.push({ x: s.w * xFrac, y: s.h + 4, vx: (r() - 0.5) * s.w * 0.01, vy, burstAt: -vy / g - 0.06 - r() * 0.1, kind, colour, twinkle: r() < 0.3, spark: 0 });
}

function star(s: Show, x: number, y: number, vx: number, vy: number, life: number, drag: number, colour: Rgb, extra: Partial<Star> = {}): void {
  if (s.stars.length >= MAX_STARS) return;
  s.stars.push({ x, y, vx, vy, age: 0, life, drag, colour, pop: Infinity, flash: false, size: 2, seed: s.rand(), ...extra });
}

/** The creeper face, as the shape a creeper shell draws (8x8 cells; 1 = stars). */
const CREEPER = ["11000011", "11000011", "00011000", "00111100", "00111100", "00100100"];

/** The five points of a star outline at angle `a` (0..2pi): its radius there, 1 at the points, 0.45 in the notches. */
function starRadius(a: number): number {
  const seg = (Math.PI * 2) / 10;
  const i = Math.floor(a / seg);
  const f = a / seg - i;
  const r0 = i % 2 ? 0.45 : 1;
  const r1 = i % 2 ? 1 : 0.45;
  return r0 + (r1 - r0) * f;
}

function burst(s: Show, sh: Shell) {
  const r = s.rand;
  const jitter = () => 0.75 + r() * 0.5; // each star its own speed (+-25 %)
  const sphere = () => {
    // A direction in 3D seen from the side: stars bunch toward the rim as real shells do.
    const z = r() * 2 - 1;
    const a = r() * Math.PI * 2;
    const k = Math.sqrt(1 - z * z);
    return [Math.cos(a) * k, Math.sin(a) * k] as const;
  };
  const large = s.h * (0.42 + r() * 0.08);
  const life = () => 1.3 + r() * 0.7;
  const pop = () => (sh.twinkle ? 0.6 + r() * 0.7 : Infinity);
  const out = (dx: number, dy: number, v: number) => star(s, sh.x, sh.y, dx * v + sh.vx * 0.3, dy * v + sh.vy * 0.15, life(), 1.9, sh.colour, { pop: pop() });
  switch (sh.kind) {
    case "smallBall": {
      const n = 80 + Math.floor(r() * 40);
      for (let i = 0; i < n; i++) {
        const [dx, dy] = sphere();
        out(dx, dy, large * 0.55 * jitter());
      }
      break;
    }
    case "largeBall": {
      const n = 200 + Math.floor(r() * 70);
      for (let i = 0; i < n; i++) {
        const [dx, dy] = sphere();
        out(dx, dy, large * jitter());
      }
      break;
    }
    case "burst": {
      // Uneven: speeds from slow to full, so the edge is ragged and the middle stays filled.
      const n = 160 + Math.floor(r() * 50);
      for (let i = 0; i < n; i++) {
        const [dx, dy] = sphere();
        out(dx, dy, large * (0.15 + Math.pow(r(), 0.7) * 0.95));
      }
      break;
    }
    case "star": {
      const n = 150 + Math.floor(r() * 40);
      const spin = r() * Math.PI * 2;
      const tilt = 0.75 + r() * 0.25;
      for (let i = 0; i < n; i++) {
        const a = r() * Math.PI * 2;
        const rad = starRadius(a) * (0.85 + r() * 0.3);
        const x = Math.cos(a + spin) * rad;
        const y = Math.sin(a + spin) * rad * tilt;
        out(x + (r() - 0.5) * 0.12, y + (r() - 0.5) * 0.12, large * 0.95);
      }
      break;
    }
    case "creeper": {
      const tilt = 0.85 + r() * 0.15;
      for (let row = 0; row < CREEPER.length; row++) {
        for (let col = 0; col < 8; col++) {
          if (CREEPER[row][col] !== "1") continue;
          for (let k = 0; k < 4; k++) {
            const x = (col + r() - 4) / 4;
            const y = ((row + r() - 3) / 4) * tilt;
            out(x + (r() - 0.5) * 0.06, y + (r() - 0.5) * 0.06, large * 0.85);
          }
        }
      }
      break;
    }
  }
}

/** Advance the show by dt seconds (clamped by the caller). Returns false once nothing is left to draw or launch. */
export function step(s: Show, dt: number): boolean {
  s.time += dt;
  const r = s.rand;
  while (s.plan.length && s.plan[0].at <= s.time) {
    const p = s.plan.shift()!;
    launch(s, p.x, p.kind);
  }
  const g = gravity(s);
  for (let i = s.shells.length - 1; i >= 0; i--) {
    const sh = s.shells[i];
    sh.vy += g * 1.6 * dt;
    sh.x += sh.vx * dt;
    sh.y += sh.vy * dt;
    sh.burstAt -= dt;
    // The climbing trail: short-lived sparks falling off the shell (the only trail in the show).
    sh.spark += dt;
    while (sh.spark > 0.014) {
      sh.spark -= 0.014;
      star(s, sh.x + (r() - 0.5) * 1.5, sh.y + 2, (r() - 0.5) * 8, 6 + r() * 12, 0.22 + r() * 0.25, 3, SHELL_SPARK, { size: 1 });
    }
    if (sh.burstAt <= 0) {
      burst(s, sh);
      s.shells.splice(i, 1);
    }
  }
  for (let i = s.stars.length - 1; i >= 0; i--) {
    const st = s.stars[i];
    st.age += dt;
    if (st.age >= st.life) {
      s.stars.splice(i, 1);
      continue;
    }
    if (st.age >= st.pop) {
      // Twinkle: the star splits into a few short flashes of its own colour where it is.
      for (let k = 0; k < 3; k++) star(s, st.x + (r() - 0.5) * 6, st.y + (r() - 0.5) * 6, 0, 0, 0.06 + r() * 0.12, 0, st.colour, { flash: true });
      s.stars.splice(i, 1);
      continue;
    }
    const k = Math.exp(-st.drag * dt);
    st.vx *= k;
    st.vy = st.vy * k + g * dt;
    st.x += st.vx * dt;
    st.y += st.vy * dt;
  }
  return s.plan.length > 0 || s.shells.length > 0 || s.stars.length > 0;
}

const lift = (c: Rgb, k: number): Rgb => [c[0] + (255 - c[0]) * k, c[1] + (255 - c[1]) * k, c[2] + (255 - c[2]) * k];

/** A star's colour and brightness at a point of its life: bright first, then its colour, then darkening as it cools (never whitening). */
export function starLight(colour: Rgb, t: number): { rgb: Rgb; alpha: number } {
  if (t < 0.08) return { rgb: lift(colour, 0.45 * (1 - t / 0.08)), alpha: 1 };
  const cool = Math.max(0, (t - 0.5) / 0.5);
  const ember: Rgb = [colour[0] * 0.62, colour[1] * 0.42, colour[2] * 0.36];
  const rgb: Rgb = [colour[0] + (ember[0] - colour[0]) * cool, colour[1] + (ember[1] - colour[1]) * cool, colour[2] + (ember[2] - colour[2]) * cool];
  return { rgb, alpha: Math.pow(1 - t, 0.9) };
}

/** Colour strings, made once per colour (to 4 levels a channel, finer than the eye sees on a 2 px star). */
const cssCache = new Map<number, string>();
function css(c: Rgb): string {
  const r = c[0] & 0xfc, g = c[1] & 0xfc, b = c[2] & 0xfc;
  const key = (r << 16) | (g << 8) | b;
  let v = cssCache.get(key);
  if (!v) cssCache.set(key, (v = `rgb(${r},${g},${b})`));
  return v;
}

/**
 * A star seen through a bright daytime haze (the light themes' snowy scene): its colour a little deeper so it reads, then
 * taken about a third of the way toward the haze's own colour, as distant fireworks are by day.
 */
export function throughHaze(c: Rgb, haze: Rgb): Rgb {
  const avg = (c[0] + c[1] + c[2]) / 3;
  const deep = (v: number) => Math.max(0, Math.min(255, avg * 0.75 + (v - avg) * 1.25));
  const d: Rgb = [deep(c[0]), deep(c[1]), deep(c[2])];
  return [d[0] + (haze[0] - d[0]) * 0.3, d[1] + (haze[1] - d[1]) * 0.3, d[2] + (haze[2] - d[2]) * 0.3];
}

/**
 * Draw the show: the canvas is `dpr` device px per CSS px; every star is one separate whole-device-pixel square (2 CSS px,
 * 1 as it dies). Plain source-over compositing: nothing is added up, blurred, smeared or haloed. `haze`: the scene's fog
 * colour on a light theme, null on a dark one.
 */
export function draw(ctx: CanvasRenderingContext2D, s: Show, dpr: number, haze: Rgb | null = null) {
  const tone = haze ? (c: Rgb) => throughHaze(c, haze) : (c: Rgb) => c;
  ctx.globalCompositeOperation = "source-over";
  ctx.clearRect(0, 0, ctx.canvas.width, ctx.canvas.height);
  const px = (v: number) => Math.round(v * dpr);
  ctx.globalAlpha = 1;
  ctx.fillStyle = css(tone(SHELL_FLAME));
  const z = Math.max(1, Math.round(2 * dpr));
  for (const sh of s.shells) ctx.fillRect(px(sh.x) - (z >> 1), px(sh.y) - (z >> 1), z, z);
  for (const st of s.stars) {
    const t = st.age / st.life;
    const lit = st.flash ? { rgb: lift(st.colour, 0.3), alpha: 1 } : starLight(st.colour, t);
    let a = lit.alpha;
    // Burning out: an irregular flicker (each star its own), stronger near the end.
    if (t > 0.45 && !st.flash) {
      const f = Math.sin(st.age * 38 + st.seed * 50) * Math.sin(st.age * 23 + st.seed * 17);
      a *= 0.72 + 0.28 * f;
    }
    if (a <= 0.03) continue;
    ctx.fillStyle = css(tone(lit.rgb));
    const size = Math.max(1, Math.round((t > 0.72 ? 1 : st.size) * dpr));
    const half = size >> 1;
    ctx.globalAlpha = Math.min(1, a);
    ctx.fillRect(px(st.x) - half, px(st.y) - half, size, size);
  }
  ctx.globalAlpha = 1;
}
