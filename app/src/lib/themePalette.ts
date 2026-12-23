/*
 * Flint's colour themes, defined in OKLCH (1.0.9). The one source for every theme's colours: styles/tokens.css holds what this
 * file makes (scripts/theme-tokens.mjs prints it, themePalette.test.ts keeps the two equal), and so does the game's
 * MenuTheme.Look (game-runtime, colour for colour; Orange in game stays Dawn's own look).
 *
 * How a theme is made:
 * - Surfaces: an even lightness ladder. A dark theme's page sits at L 0.155 with the rail one step (0.03) below and the four raised
 *   surfaces one step apiece above it; the light theme (Ice Cream) mirrors it around its cream page (panels lighter, wells darker).
 *   Every surface carries the same gentle tint, at the hue of the theme's accent, its chroma rising a little with lightness so the
 *   tint reads the same on each step.
 * - Accent: the theme's colour, with hover (lighter on a dark theme, deeper on the light one), pressed (deeper), the ink drawn on it
 *   (a deep shade of the accent itself, or near-white on Cherry's crimson) and its text tint (the accent made readable as words).
 *   Subtle states are the accent at a low alpha (tokens.css --accent-soft, --accent-line).
 * - Meanings: danger, warning and success share each theme's lightness and a chroma close to its accent's, so they sit in the
 *   palette; a meaning whose hue is near the accent's moves away from it (Cherry's and Raspberry's danger lean coral, Mint's success
 *   leans leaf green, Orange's warning leans gold).
 * - Text: the ink at the shared alphas (tokens.css --text .. --text-4), checked against WCAG AA on every surface.
 * - No gradients: every fill is one solid colour.
 */

export type Oklch = { l: number; c: number; h: number };
export type RGB = [number, number, number];

export type ThemeSource = {
  id: string;
  /** The English name and note (the app's are in its locales; the game's are these). */
  name: string;
  note: string;
  scheme: "dark" | "light";
  /** The surfaces' tint: its hue and its chroma on the page. */
  tint: { h: number; c: number };
  /** The page's lightness. */
  page: number;
  ink: Oklch;
  accent: Oklch;
  /** The text drawn on the accent: a deep shade of it, or near-white (a deep accent). */
  onAccent: "deep" | "white";
  /** Per-meaning hue (and chroma) moves, away from the accent. */
  meanings?: Partial<Record<"danger" | "warning" | "success", Partial<Oklch>>>;
};

/** The order the pickers show them in: Orange (the default), the light theme, then round the colour wheel. */
export const THEME_SOURCES: ThemeSource[] = [
  {
    id: "ember",
    name: "Orange",
    note: "Slate black, white and orange",
    scheme: "dark",
    tint: { h: 62, c: 0.0055 },
    page: 0.155,
    ink: { l: 0.948, c: 0.012, h: 75 },
    accent: { l: 0.705, c: 0.128, h: 62 },
    onAccent: "deep",
    meanings: { warning: { h: 92 } },
  },
  {
    id: "icecream",
    name: "Ice Cream",
    note: "Strawberry and vanilla",
    scheme: "light",
    tint: { h: 78, c: 0.019 },
    page: 0.895,
    ink: { l: 0.257, c: 0.017, h: 51 },
    accent: { l: 0.565, c: 0.158, h: 9 },
    onAccent: "white",
  },
  {
    id: "moss",
    name: "Mint",
    note: "Cool mint on charcoal",
    scheme: "dark",
    tint: { h: 172, c: 0.0095 },
    page: 0.155,
    ink: { l: 0.948, c: 0.013, h: 168 },
    accent: { l: 0.715, c: 0.122, h: 166 },
    onAccent: "deep",
    meanings: { success: { h: 138 } },
  },
  {
    id: "bloodstone",
    name: "Cherry",
    note: "Deep crimson",
    scheme: "dark",
    tint: { h: 18, c: 0.0075 },
    page: 0.15,
    ink: { l: 0.94, c: 0.012, h: 28 },
    accent: { l: 0.55, c: 0.158, h: 21 },
    onAccent: "white",
    meanings: { danger: { h: 40 } },
  },
  {
    id: "raspberry",
    name: "Raspberry",
    note: "Raspberry pink on charcoal",
    scheme: "dark",
    tint: { h: 352, c: 0.011 },
    page: 0.155,
    ink: { l: 0.948, c: 0.012, h: 352 },
    accent: { l: 0.69, c: 0.14, h: 352 },
    onAccent: "deep",
    meanings: { danger: { h: 36 } },
  },
  {
    id: "dusk",
    name: "Passion Fruit",
    note: "Plum violet",
    scheme: "dark",
    tint: { h: 302, c: 0.0155 },
    page: 0.155,
    ink: { l: 0.94, c: 0.016, h: 302 },
    accent: { l: 0.645, c: 0.11, h: 303 },
    onAccent: "deep",
  },
  {
    id: "aurora",
    name: "Blueberry",
    note: "Blueberry on deep indigo",
    scheme: "dark",
    tint: { h: 276, c: 0.024 },
    page: 0.16,
    ink: { l: 0.94, c: 0.018, h: 276 },
    accent: { l: 0.66, c: 0.138, h: 274 },
    onAccent: "deep",
  },
];

/** The ladder's step (OKLCH lightness). */
export const STEP = 0.03;

/** The shared text alphas (tokens.css), dark themes then the light one. */
export const TEXT_ALPHAS = {
  dark: { text: 0.94, text2: 0.68, text3: 0.56, text4: 0.36 },
  light: { text: 0.94, text2: 0.82, text3: 0.76, text4: 0.45 },
};

export type ThemeTokens = {
  rail: string;
  bg: string;
  surface1: string;
  surface2: string;
  surface3: string;
  surface4: string;
  ink: string;
  accent: string;
  accentHover: string;
  accentPress: string;
  accentInk: string;
  accentText: string;
  /** The accent as a thin mark (the selected ring, a dot): 3:1 on every surface. The accent itself, deepened on cream. */
  accentMark: string;
  danger: string;
  warning: string;
  success: string;
};

// ---------- colour maths ----------

const rad = (deg: number) => (deg * Math.PI) / 180;

function oklchToLinear({ l, c, h }: Oklch): RGB {
  const a = c * Math.cos(rad(h));
  const b = c * Math.sin(rad(h));
  const l_ = (l + 0.3963377774 * a + 0.2158037573 * b) ** 3;
  const m_ = (l - 0.1055613458 * a - 0.0638541728 * b) ** 3;
  const s_ = (l - 0.0894841775 * a - 1.291485548 * b) ** 3;
  return [
    4.0767416621 * l_ - 3.3077115913 * m_ + 0.2309699292 * s_,
    -1.2684380046 * l_ + 2.6097574011 * m_ - 0.3413193965 * s_,
    -0.0041960863 * l_ - 0.7034186147 * m_ + 1.707614701 * s_,
  ];
}

const inGamut = (rgb: RGB) => rgb.every((v) => v >= -1e-6 && v <= 1 + 1e-6);
const encode = (v: number) => {
  const x = Math.min(1, Math.max(0, v));
  return Math.round(255 * (x <= 0.0031308 ? 12.92 * x : 1.055 * x ** (1 / 2.4) - 0.055));
};

/** sRGB (0-255) for an OKLCH colour; outside sRGB its chroma is lowered (hue and lightness kept) until it fits. */
export function toRgb(color: Oklch): RGB {
  let linear = oklchToLinear(color);
  if (!inGamut(linear)) {
    let lo = 0;
    let hi = color.c;
    for (let i = 0; i < 24; i++) {
      const mid = (lo + hi) / 2;
      if (inGamut(oklchToLinear({ ...color, c: mid }))) lo = mid;
      else hi = mid;
    }
    linear = oklchToLinear({ ...color, c: lo });
  }
  return linear.map(encode) as RGB;
}

export const hex = (rgb: RGB) => `#${rgb.map((v) => v.toString(16).padStart(2, "0")).join("")}`;
export const rgbOf = (value: string): RGB => [0, 2, 4].map((i) => parseInt(value.replace("#", "").slice(i, i + 2), 16)) as RGB;
const css = (color: Oklch) => hex(toRgb(color));

/** OKLCH of an sRGB colour (for checks and notes). */
export function toOklch(value: string): Oklch {
  const lin = rgbOf(value).map((v) => {
    const s = v / 255;
    return s <= 0.04045 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4;
  });
  const l = Math.cbrt(0.4122214708 * lin[0] + 0.5363325363 * lin[1] + 0.0514459929 * lin[2]);
  const m = Math.cbrt(0.2119034982 * lin[0] + 0.6806995451 * lin[1] + 0.1073969566 * lin[2]);
  const s = Math.cbrt(0.0883024619 * lin[0] + 0.2817188376 * lin[1] + 0.6299787005 * lin[2]);
  const a = 1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s;
  const b = 0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s;
  const h = (Math.atan2(b, a) * 180) / Math.PI;
  return { l: 0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s, c: Math.hypot(a, b), h: h < 0 ? h + 360 : h };
}

export function luminance([r, g, b]: RGB): number {
  const f = (v: number) => {
    const s = v / 255;
    return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4;
  };
  return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b);
}

/** WCAG contrast ratio. */
export function contrast(a: RGB, b: RGB): number {
  const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x);
  return (hi + 0.05) / (lo + 0.05);
}

/** `top` at alpha `a` over `bottom`, as the browser blends it (in sRGB). */
export const over = (top: RGB, a: number, bottom: RGB): RGB => top.map((v, i) => v * a + bottom[i] * (1 - a)) as RGB;

// ---------- a theme's tokens ----------

/** A surface at lightness `l`: the theme's tint, its chroma rising with lightness (a dark theme) so each step reads alike. */
function surface(t: ThemeSource, l: number, scale = 1): Oklch {
  const c = t.scheme === "dark" ? t.tint.c * Math.sqrt(l / t.page) : t.tint.c;
  return { l, c: c * scale, h: t.tint.h };
}

/** The ladder in OKLCH: rail, page, then the four raised surfaces. */
export function ladder(t: ThemeSource): Record<"rail" | "bg" | "surface1" | "surface2" | "surface3" | "surface4", Oklch> {
  const p = t.page;
  if (t.scheme === "dark") {
    return {
      rail: surface(t, p - STEP),
      bg: surface(t, p),
      surface1: surface(t, p + STEP),
      surface2: surface(t, p + 2 * STEP),
      surface3: surface(t, p + 3 * STEP),
      surface4: surface(t, p + 4 * STEP),
    };
  }
  // The light theme (balance 12-21): a darker vanilla page; panels and cards well above it (near white, lightly tinted); wells
  // (images, fields) a mid tone between the two, so a card on a panel reads as one object; hover a step under the well; the
  // rail and the pressed / border-strong surface below the page.
  return {
    rail: surface(t, p - STEP * 0.8, 1.15),
    bg: surface(t, p),
    surface1: surface(t, Math.min(0.99, p + STEP * 2.7), 0.5),
    surface2: surface(t, p + STEP * 1.25, 0.85),
    surface3: surface(t, p + STEP * 0.55, 0.95),
    surface4: surface(t, p - STEP * 2.6, 1.3),
  };
}

/** Every theme token in OKLCH. */
export function oklchTokens(t: ThemeSource): Record<keyof ThemeTokens, Oklch> {
  const a = t.accent;
  const dark = t.scheme === "dark";
  const white = t.onAccent === "white";
  // Hover moves away from the ink drawn on the accent, so its words only get clearer: lighter under a deep ink, deeper under
  // Cherry's white; on cream it deepens a little (the cocoa ink still reads). Pressed is always deeper.
  const hover: Oklch = !dark
    ? { l: a.l - 0.045, c: a.c + 0.006, h: a.h + 1 }
    : white
      ? { l: a.l - 0.035, c: a.c - 0.004, h: a.h }
      : { l: a.l + 0.045, c: a.c - 0.004, h: a.h };
  const press: Oklch = !dark ? { l: a.l - 0.09, c: a.c + 0.01, h: a.h + 2 } : { l: a.l - 0.07, c: a.c - 0.006, h: a.h };
  const onAccent: Oklch = white ? { l: 0.975, c: 0.012, h: a.h } : dark ? { l: 0.2, c: Math.min(0.045, a.c * 0.3), h: a.h } : t.ink;
  const accentText: Oklch = dark
    ? white
      ? { l: 0.73, c: 0.125, h: a.h - 2 }
      : { l: 0.815, c: Math.min(0.105, a.c * 0.78), h: a.h }
    : { l: 0.485, c: 0.15, h: a.h + 4 };
  // The meanings at the theme's lightness band and a chroma near its accent's.
  const chroma = Math.min(0.13, Math.max(0.105, a.c * 0.9));
  const base = dark
    ? { danger: { l: 0.705, c: chroma + 0.01, h: 25 }, warning: { l: 0.81, c: chroma - 0.005, h: 78 }, success: { l: 0.76, c: chroma - 0.012, h: 152 } }
    : { danger: { l: 0.485, c: 0.165, h: 28 }, warning: { l: 0.47, c: 0.105, h: 68 }, success: { l: 0.46, c: 0.105, h: 152 } };
  const meaning = (k: "danger" | "warning" | "success"): Oklch => ({ ...base[k], ...(t.meanings?.[k] ?? {}) });
  return {
    ...ladder(t),
    ink: t.ink,
    accent: a,
    accentHover: hover,
    accentPress: press,
    accentInk: onAccent,
    accentText,
    // A ring in the pastel strawberry is too faint on cream: there it takes a deeper strawberry, between hover and pressed.
    accentMark: dark ? a : { l: a.l - 0.075, c: a.c + 0.01, h: a.h + 2 },
    danger: meaning("danger"),
    warning: meaning("warning"),
    success: meaning("success"),
  };
}

/** Every theme token in sRGB hex. */
export function themeTokens(t: ThemeSource): ThemeTokens {
  const o = oklchTokens(t);
  return Object.fromEntries(Object.entries(o).map(([k, v]) => [k, css(v)])) as ThemeTokens;
}

// ---------- checks ----------

/** Every pair the themes promise to keep readable (WCAG AA): [what, ratio, minimum]. */
export function contrastChecks(t: ThemeSource): { what: string; ratio: number; min: number }[] {
  const k = themeTokens(t);
  const alphas = TEXT_ALPHAS[t.scheme];
  const ink = rgbOf(k.ink);
  const out: { what: string; ratio: number; min: number }[] = [];
  const need = (what: string, fg: RGB, bg: RGB, min: number) => out.push({ what, ratio: contrast(fg, bg), min });
  const surfaces: [string, string][] = [
    ["page", k.bg],
    ["surface-1", k.surface1],
    ["surface-2", k.surface2],
    ["surface-3", k.surface3],
  ];
  for (const [where, value] of surfaces) {
    const s = rgbOf(value);
    need(`text on ${where}`, over(ink, alphas.text, s), s, 4.5);
    need(`secondary text on ${where}`, over(ink, alphas.text2, s), s, 4.5);
    need(`hints on ${where}`, over(ink, alphas.text3, s), s, 3);
    need(`accent text on ${where}`, rgbOf(k.accentText), s, 4.5);
    need(`danger text on ${where}`, rgbOf(k.danger), s, 4.5);
    need(`warning text on ${where}`, rgbOf(k.warning), s, 4.5);
    need(`success text on ${where}`, rgbOf(k.success), s, 4.5);
    need(`the accent as a mark on ${where}`, rgbOf(k.accentMark), s, 3);
  }
  const s4 = rgbOf(k.surface4);
  need("text on surface-4", over(ink, alphas.text, s4), s4, 4.5);
  need("hints on surface-4", over(ink, alphas.text3, s4), s4, 3);
  need("the focus ring on the page", rgbOf(k.accentText), rgbOf(k.bg), 3);
  need("primary-button text on its fill", rgbOf(k.accentInk), rgbOf(k.accent), 4.5);
  need("primary-button text on its hover", rgbOf(k.accentInk), rgbOf(k.accentHover), 4.5);
  need("primary-button text on its pressed fill", rgbOf(k.accentInk), rgbOf(k.accentPress), 3);
  return out;
}
