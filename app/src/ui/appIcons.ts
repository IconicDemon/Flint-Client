import type { MessageKey } from "../lib/i18n";

/**
 * Settings → Appearance → App icon. A choice is a style and a colour: always the real Flint mark (ui/Logo.tsx), never an
 * outline, and never on a tile. src-tauri/src/appicon.rs draws the real icons from the same masters and colours (this file's
 * test keeps the two equal); the picker's previews are drawn from here.
 *
 * The colours are the launcher's themes, each from its own logo colours, and Charcoal; Match theme (the default) takes the
 * launcher theme's. Each has two looks: one for a dark taskbar, one for a light taskbar (its core in a deep ink, as the
 * launcher's light theme draws the logo), so the mark stands out on both. The picker shows the look for the taskbar Windows
 * has now (appicon.rs `app_icon_taskbar`).
 */

/** Classic: the brand's three faces in a colour. Flat: the mark in one ink of a colour, three flat tints of it. Pixel: the mark
 * as pixel art in a colour. Glass: the brand's faces as see-through tints of a colour, with a 1 px edge on whole pixels. */
export const APP_ICON_STYLES = ["classic", "flat", "pixel", "glass"] as const;
export type AppIconStyle = (typeof APP_ICON_STYLES)[number];

export const APP_ICON_STYLE_NAMES: Record<AppIconStyle, MessageKey> = {
  classic: "settings.appearance.appIcon.style.classic",
  flat: "settings.appearance.appIcon.style.flat",
  pixel: "settings.appearance.appIcon.style.pixel",
  glass: "settings.appearance.appIcon.style.glass",
};

export const APP_ICON_STYLE_NOTES: Record<AppIconStyle, MessageKey> = {
  classic: "settings.appearance.appIcon.note.classic",
  flat: "settings.appearance.appIcon.note.flat",
  pixel: "settings.appearance.appIcon.note.pixel",
  glass: "settings.appearance.appIcon.note.glass",
};

/** The mark's faces: the dark face (the body), the light face, the core. */
export type Faces = readonly [string, string, string];

/**
 * The colours, in the picker's order after Match theme: one per launcher theme, named as the theme picker names it, from the
 * theme's own logo colours (styles/tokens.css --logo-*), then Charcoal (flint-stone grey). On a light taskbar the core takes
 * the launcher's ink and Moss goes a step deeper, where its own green would be faint; Charcoal's stone is a step lighter on a
 * dark taskbar, where the darker stone sinks into it, and its core turns from white to ink on a light one; Bloodstone's light
 * face is a step lighter than its theme's (#bc4148), whose two reds are too close to read as two faces at icon sizes. Kept
 * equal to src-tauri/src/appicon.rs `COLOURS`.
 */
export const APP_ICON_COLOURS = [
  { id: "ember", name: "appearance.themes.ember.name", onDark: ["#b45309", "#d97706", "#fef3e2"], onLight: ["#b45309", "#d97706", "#2a211c"] },
  { id: "icecream", name: "appearance.themes.icecream.name", onDark: ["#c95d6e", "#e37c8e", "#fbf6ee"], onLight: ["#c95d6e", "#e37c8e", "#2a211c"] },
  { id: "moss", name: "appearance.themes.moss.name", onDark: ["#34a47d", "#5cc9a0", "#e6f1ec"], onLight: ["#267a5c", "#34a47d", "#2a211c"] },
  { id: "bloodstone", name: "appearance.themes.bloodstone.name", onDark: ["#a22d36", "#cf5a60", "#f3e8e7"], onLight: ["#a22d36", "#cf5a60", "#2a211c"] },
  { id: "raspberry", name: "appearance.themes.raspberry.name", onDark: ["#c1618f", "#e983b2", "#f5ebef"], onLight: ["#c1618f", "#dc74a4", "#2a211c"] },
  { id: "dusk", name: "appearance.themes.dusk.name", onDark: ["#8569ab", "#a98bd2", "#ede9f4"], onLight: ["#8569ab", "#a98bd2", "#2a211c"] },
  { id: "aurora", name: "appearance.themes.aurora.name", onDark: ["#6675cb", "#8698f3", "#e8eaf8"], onLight: ["#6675cb", "#8698f3", "#2a211c"] },
  { id: "charcoal", name: "settings.appearance.appIcon.charcoal", onDark: ["#857d76", "#a39b94", "#f3ede5"], onLight: ["#6b645e", "#8f8780", "#1c1714"] },
] as const satisfies readonly { id: string; name: MessageKey; onDark: Faces; onLight: Faces }[];

/** Match theme: the colour of the launcher's theme (appicon.rs `MATCH`). */
export const MATCH_THEME = "theme";

export type AppIconColour = (typeof APP_ICON_COLOURS)[number]["id"] | typeof MATCH_THEME;
export type AppIconId = `${AppIconStyle}-${AppIconColour}`;

export const DEFAULT_APP_ICON: AppIconId = "classic-theme";

/**
 * The mark drawn by hand on the pixel grid at 16, 20 and 24 px tall (9, 11 and 13 wide): a 1 px point, even two-row steps down
 * the cap, the light face right of the ridge, the core's point on its own axis (a cell left of the cap's). `d` the dark face, `l`
 * the light face, `c` the core. Classic, Flat and Glass draw them at exactly their own sizes, where the brand's shapes scaled
 * down would blur the faces together. Kept equal to appicon.rs `MASTERS`.
 */
export const MASTERS: readonly (readonly string[])[] = [
  [
    "....l....",
    "...dll...",
    "...dll...",
    "..ddlll..",
    "..ddlll..",
    ".dddllll.",
    ".ddccdll.",
    "dddccdddl",
    ".dccccdd.",
    "..ccccc..",
    "..ccccc..",
    "..cccc...",
    "..cccc...",
    "...cc....",
    "...cc....",
    "...c.....",
  ],
  [
    ".....l.....",
    "....dll....",
    "....dll....",
    "...ddlll...",
    "...ddlll...",
    "..dddllll..",
    "..dddllll..",
    ".dddddllll.",
    ".dddccddll.",
    "dddccccdddl",
    ".ddccccddd.",
    "..ccccccd..",
    "..ccccccc..",
    "..ccccccc..",
    "..cccccc...",
    "...cccc....",
    "...cccc....",
    "....cc.....",
    "....cc.....",
    "....c......",
  ],
  [
    "......l......",
    ".....dll.....",
    ".....dll.....",
    "....ddlll....",
    "....ddlll....",
    "...dddllll...",
    "...dddllll...",
    "..ddddlllll..",
    "..ddddlllll..",
    ".ddddccdllll.",
    ".dddcccdddll.",
    "ddddccccddddl",
    ".ddccccccddd.",
    "..dcccccccd..",
    "..ccccccccc..",
    "..ccccccccc..",
    "...ccccccc...",
    "...ccccccc...",
    "...cccccc....",
    "....cccc.....",
    "....cccc.....",
    "....ccc......",
    ".....cc......",
    ".....c.......",
  ],
];

/** Pixel's own marks, 8, 12 and 16 cells tall (5, 7 and 9 wide): evenly stepped pixel diamonds derived from the brand's
 * vector (ui/pixelMark.ts `derivePixelMark`; its test checks these are its output). Kept equal to appicon.rs
 * `PIXEL_MASTERS`. */
export const PIXEL_MASTERS: readonly (readonly string[])[] = [
  ["..l..", ".dll.", ".dll.", "ddcdl", "dcccd", ".ccc.", ".ccc.", "..c.."],
  ["...l...", "..dll..", "..dll..", ".dddll.", ".dddll.", "ddccddd", "ddcccdd", ".ccccc.", ".ccccc.", "..ccc..", "..ccc..", "...c..."],
  [
    "....l....", "...dll...", "...dll...", "..ddlll..", "..ddlll..", ".ddddlll.", ".ddccdll.", "dddccdddd", "ddccccddd",
    ".ccccccd.", ".ccccccc.", "..ccccc..", "..ccccc..", "...ccc...", "...ccc...", "....c....",
  ],
];

/** Classic's footprint at `size` device pixels, [width, height] (appicon.rs `classic_box`): its master's plus a column where it
 * has one, else the shapes' at 92 % of the height. */
export function classicBox(size: number): [number, number] {
  const grid = MASTERS.find((g) => g.length === size);
  return grid ? [grid[0].length + 1, size] : [Math.floor((size * 236 * 212) / (256 * 370)), Math.floor((size * 236) / 256)];
}

/** The master `style` draws at `size` device pixels and the pixels a cell takes (appicon.rs `master`). Pixel: of every mark at
 * every whole cell of at least 2 px that fits the icon, the most detailed one whose height is within a tenth (2 px at least) of
 * Classic's at that size, else the closest, so Pixel fills the same box as Classic. Classic, Flat and Glass: a master only at its own size. */
export function appIconMaster(style: AppIconStyle, size: number): { grid: readonly string[]; cell: number } | null {
  if (style === "pixel") {
    const height = classicBox(size)[1];
    const near = Math.max(2, height / 10);
    let best: { grid: readonly string[]; cell: number } | null = null;
    const off = (f: { grid: readonly string[]; cell: number }) => Math.abs(f.grid.length * f.cell - height);
    // The most detailed mark within a tenth (2 px at least) of Classic's height; failing that, the closest.
    const better = (f: { grid: readonly string[]; cell: number }, than: { grid: readonly string[]; cell: number }) => {
      const [a, b] = [off(f) <= near, off(than) <= near];
      if (a !== b) return a;
      if (a && f.grid.length !== than.grid.length) return f.grid.length > than.grid.length;
      return off(f) < off(than) || (off(f) === off(than) && f.grid.length > than.grid.length);
    };
    for (const grid of PIXEL_MASTERS) {
      for (let cell = 2; grid.length * cell <= size && grid[0].length * cell <= size; cell++) {
        const f = { grid, cell };
        if (!best || better(f, best)) best = f;
      }
    }
    return best ?? { grid: PIXEL_MASTERS[0], cell: 1 };
  }
  const grid = MASTERS.find((g) => g.length === size);
  return grid ? { grid, cell: 1 } : null;
}

/** `device` device pixels as a CSS length the layout keeps exactly: CSS lengths are laid out in 64ths of a pixel, and the
 * scaling is a 32-bit number (1.2 is 1.2000000477), so 24 / 1.2 would be cut to 19.984 and the bitmap drawn 23.98 px tall,
 * resampled. Rounded to the nearest 64th it is 20, 24 device pixels. */
export function cssLength(device: number, ratio: number): number {
  return Math.round((device / ratio) * 64) / 64;
}

/** Where the taskbar preview draws a `size` px bitmap in its `width`×`height` device-pixel canvas: centred, on whole pixels. */
export function taskbarIconAt(width: number, height: number, size: number): { x: number; y: number } {
  return { x: Math.floor((width - size) / 2), y: Math.floor((height - size) / 2) };
}

/** Ids saved by earlier 1.0.9 builds, and what they are now (appicon.rs `OLD_IDS`, `OLD_COLOURS`). */
export const OLD_APP_ICON_IDS: Record<string, AppIconId> = {
  flint: DEFAULT_APP_ICON,
  raspberry: "classic-raspberry",
  blueberry: "classic-aurora",
  midnight: "classic-charcoal",
  snow: "classic-icecream",
};
export const OLD_APP_ICON_COLOURS: Record<string, AppIconColour> = {
  orange: "ember",
  mint: "moss",
  cherry: "bloodstone",
  cream: "icecream",
  blueberry: "aurora",
  passionfruit: "dusk",
};

export function splitAppIcon(id: AppIconId): { style: AppIconStyle; colour: AppIconColour } {
  const at = id.indexOf("-");
  return { style: id.slice(0, at) as AppIconStyle, colour: id.slice(at + 1) as AppIconColour };
}

/** What Mono (earlier 1.0.9 builds, one ink and no colour) is now: Flat in Charcoal, the very same look. */
export const OLD_MONO_APP_ICON: AppIconId = "flat-charcoal";

const own = (record: object, key: string) => Object.prototype.hasOwnProperty.call(record, key);

export const isAppIcon = (value: unknown): value is AppIconId => {
  if (typeof value !== "string") return false;
  const at = value.indexOf("-");
  if (at < 0) return false;
  const colour = value.slice(at + 1);
  return (APP_ICON_STYLES as readonly string[]).includes(value.slice(0, at)) && (colour === MATCH_THEME || APP_ICON_COLOURS.some((c) => c.id === colour));
};

/** A saved value as a choice: an older id as what it is now (any Mono as Flat in Charcoal); anything unknown is the default. */
export function appIconFrom(value: unknown): AppIconId {
  if (typeof value !== "string") return DEFAULT_APP_ICON;
  if (value.startsWith("mono-")) return OLD_MONO_APP_ICON;
  if (isAppIcon(value)) return value;
  if (own(OLD_APP_ICON_IDS, value)) return OLD_APP_ICON_IDS[value];
  const at = value.indexOf("-");
  const colour = value.slice(at + 1);
  if (at > 0 && own(OLD_APP_ICON_COLOURS, colour)) {
    const now = `${value.slice(0, at)}-${OLD_APP_ICON_COLOURS[colour]}`;
    if (isAppIcon(now)) return now;
  }
  return DEFAULT_APP_ICON;
}

/** A colour as one of the eight, Match theme as the launcher theme's (Ember's for one it doesn't know). */
export function appIconColour(colour: AppIconColour, theme: string): (typeof APP_ICON_COLOURS)[number] {
  const id = colour === MATCH_THEME ? theme : colour;
  return APP_ICON_COLOURS.find((c) => c.id === id && (colour !== MATCH_THEME || c.id !== "charcoal")) ?? APP_ICON_COLOURS[0];
}

/** Windows 11's taskbar, light and dark: the picker's "On your taskbar" preview (appicon.rs tests' LIGHT_BAR, DARK_BAR). */
export const TASKBAR = { light: "#f3f3f3", dark: "#202020" } as const;

/**
 * Flat: one ink of each colour, three flat tints of it (dark face, light face, core). On a dark taskbar the core is the colour's
 * light tone lifted toward white and the faces darker steps of it; on a light one the core is the colour's deepest ink and the
 * faces lighter steps. Charcoal is the one-ink mark earlier builds called Mono: white on a dark taskbar, the launcher's ink on a
 * light one. Kept equal to appicon.rs `FLAT`.
 */
export const APP_ICON_FLAT: Record<(typeof APP_ICON_COLOURS)[number]["id"], { onDark: Faces; onLight: Faces }> = {
  ember: { onDark: ["#986e3d", "#ca9352", "#e6a75d"], onLight: ["#b45309", "#c9834e", "#512504"] },
  icecream: { onDark: ["#9c7078", "#d196a0", "#edaab6"], onLight: ["#c95d6e", "#d88a97", "#5a2a31"] },
  moss: { onDark: ["#62917f", "#83c2aa", "#95dcc1"], onLight: ["#267a5c", "#639f8a", "#113729"] },
  bloodstone: { onDark: ["#8b575a", "#ba7478", "#d38488"], onLight: ["#a22d36", "#bc686e", "#491418"] },
  raspberry: { onDark: ["#9f7387", "#d499b4", "#f1aecd"], onLight: ["#c1618f", "#d28dae", "#572c40"] },
  dusk: { onDark: ["#837795", "#af9ec7", "#c7b4e2"], onLight: ["#8569ab", "#a793c3", "#3c2f4d"] },
  aurora: { onDark: ["#747ca3", "#9ba5d9", "#b0bcf7"], onLight: ["#6675cb", "#919cda", "#2e355b"] },
  charcoal: { onDark: ["#a8a29c", "#e6e1dc", "#ffffff"], onLight: ["#5c534d", "#857d76", "#1c1714"] },
};

/** A style's faces in a colour (Match theme: `theme`'s), on a light or a dark taskbar (appicon.rs `faces`). Glass takes the
 * colour's own faces; `glassLook` makes them see-through. */
export function appIconFaces(style: AppIconStyle, colour: AppIconColour, light: boolean, theme: string): Faces {
  const found = appIconColour(colour, theme);
  if (style === "flat") return light ? APP_ICON_FLAT[found.id].onLight : APP_ICON_FLAT[found.id].onDark;
  return light ? found.onLight : found.onDark;
}

const rgb = (hex: string) => [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));
const toHex = (c: number[]) => `#${c.map((v) => Math.round(v).toString(16).padStart(2, "0")).join("")}`;
const mixHex = (a: string, b: string, t: number) => toHex(rgb(a).map((v, i) => v + (rgb(b)[i] - v) * t));

/** The launcher's ink, the deep brown-black of its light theme (a face too pale for a light card is taken toward it). */
const INK = "#2a211c";

/** Windows 11's taskbar, dark and light (appicon.rs `bar_or_default`): what Glass is made to read on. */
export const GLASS_BARS = { dark: "#202020", light: "#f3f3f3" } as const;

/** `colour` at `alpha` (0–255) over `bar`, each channel rounded (appicon.rs `over`). */
export function overHex(colour: string, alpha: number, bar: string): string {
  return toHex(rgb(colour).map((v, i) => Math.round((v * alpha + rgb(bar)[i] * (255 - alpha)) / 255)));
}

/**
 * Glass (appicon.rs `glass`): the faces as tints of the colour that let the taskbar through, each face's opacity (0–255), and
 * the edge's colour, exactly as in the owner-approved sample: the cap see-through, the core near-solid, and a crisp 1 px light
 * edge (Classic's light face toward white, solid) down the top facets. On a dark taskbar the dark face shows at 60 % (153), the
 * light face 15 % toward white at 78 % (199), the cream core at 90 % (230), the edge 75 % toward white; on a light taskbar the
 * colour's own faces show bright at 74 % and 84 % (189, 214) over the near-solid dark core at 92 % (235), the edge 60 % toward
 * white. No glow, bloom or blur.
 */
export function glassLook(faces: Faces, light: boolean): { faces: Faces; alpha: [number, number, number]; edge: string } {
  if (light) return { faces, alpha: [189, 214, 235], edge: mixHex(faces[1], "#ffffff", 0.6) };
  return { faces: [faces[0], mixHex(faces[1], "#ffffff", 0.15), faces[2]], alpha: [153, 199, 230], edge: mixHex(faces[1], "#ffffff", 0.75) };
}

/** The rows of a master that get Glass's edge: from the point to the first widest row, those whose light face ends the row
 * at least 3 cells wide, so the edge never takes the light face over (appicon.rs `master_edge_rows`). None at 16 px, where
 * that leaves a short dash, not an edge. */
export function glassEdgeRows(grid: readonly string[]): number[] {
  if (grid.length <= 16) return [];
  const widths = grid.map((line) => line.replace(/\./g, "").length);
  const wing = widths.indexOf(Math.max(...widths));
  const rows: number[] = [];
  for (let r = 0; r <= wing; r++) {
    const run = grid[r].replace(/\.+$/, "").match(/l*$/)![0].length;
    if (run >= 3) rows.push(r);
  }
  return rows;
}

/** WCAG contrast of two colours. */
export function contrast(a: string, b: string): number {
  const lum = (hex: string) => {
    const [r, g, b2] = rgb(hex).map((v) => {
      const c = v / 255;
      return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
    });
    return 0.2126 * r + 0.7152 * g + 0.0722 * b2;
  };
  const [x, y] = [lum(a), lum(b)].sort((p, q) => q - p);
  return (x + 0.05) / (y + 0.05);
}

/** A card's faces: each face that falls under 3:1 against the card is taken a step at a time toward the launcher's ink (on a
 * light card) or toward white (on a dark one) until it clears it, so every face reads on the card. The taskbar keeps the
 * colour's own faces. Glass isn't taken here: it is the approved sample's own look on any background (`glassLook`). */
export function cardFaces(faces: Faces, card: string, light: boolean): Faces {
  return faces.map((face) => {
    let out = face;
    for (let step = 1; contrast(out, card) < 3 && step <= 20; step++) out = mixHex(face, light ? INK : "#ffffff", step * 0.05);
    return out;
  }) as unknown as Faces;
}

/** The mark's faces on the brand's 512-unit canvas (ui/Logo.tsx; appicon.rs `FACES`): dark face, light face, core. */
const FACE_POINTS = [
  [256, 60, 351, 228, 256, 312, 161, 228],
  [256, 60, 351, 228, 256, 186],
  [239, 172, 318, 284, 239, 410, 194, 284],
] as const;

/** The icon at `size` px as a PNG data URL, drawn as appicon.rs `draw` draws it (a master on whole pixels, else the brand's
 * shapes at 92 % of the height; Glass see-through with its edge): the browser preview's stand-in for the app's own bitmap. */
export function drawAppIconPng(style: AppIconStyle, faces: Faces, size: number, light = false): string {
  const glass = style === "glass" ? glassLook(faces, light) : null;
  if (glass) faces = glass.faces;
  const canvas = document.createElement("canvas");
  canvas.width = canvas.height = size;
  const g = canvas.getContext("2d")!;
  const master = appIconMaster(style, size);
  if (master) {
    const { grid, cell } = master;
    const ox = Math.floor((size - grid[0].length * cell) / 2);
    const oy = Math.floor((size - grid.length * cell) / 2);
    const fill: Record<string, string> = { d: faces[0], l: faces[1], c: faces[2] };
    grid.forEach((line, row) =>
      [...line].forEach((kind, col) => {
        if (kind === ".") return;
        // Solid here: Glass's opacity is put on once, below.
        g.fillStyle = fill[kind];
        g.fillRect(ox + col * cell, oy + row * cell, cell, cell);
      }),
    );
  } else {
    const scale = (size * 236) / 256 / 370;
    g.translate((size - 212 * scale) / 2 - 150 * scale, (size - 370 * scale) / 2 - 50 * scale);
    g.scale(scale, scale);
    FACE_POINTS.forEach((points, i) => {
      g.beginPath();
      for (let p = 0; p < points.length; p += 2) g.lineTo(points[p], points[p + 1]);
      g.closePath();
      g.fillStyle = faces[i];
      g.fill();
    });
    g.setTransform(1, 0, 0, 1, 0, 0);
  }
  if (glass) {
    // The faces drawn opaque stand in for the coverage; then made see-through face by face is beyond a 2D canvas, so the
    // preview takes the faces' opacity as a whole and draws the edge on the outline's right side, as the app does.
    const data = g.getImageData(0, 0, size, size);
    const alphaOf = (r: number, gg: number, b: number) => {
      const near = faces.map((f) => rgb(f)).map((c) => Math.abs(c[0] - r) + Math.abs(c[1] - gg) + Math.abs(c[2] - b));
      return glass.alpha[near.indexOf(Math.min(...near))];
    };
    const edges: number[] = [];
    if (master) {
      // A master: the rightmost pixel of the rows `glassEdgeRows` gives.
      const { grid, cell } = master;
      const ox = Math.floor((size - grid[0].length * cell) / 2);
      const oy = Math.floor((size - grid.length * cell) / 2);
      for (const r of glassEdgeRows(grid)) {
        const x = ox + (grid[r].replace(/\.+$/, "").length * cell) - 1;
        for (let dy = 0; dy < cell; dy++) edges.push(((oy + r * cell + dy) * size + x) * 4);
      }
    } else {
      let wide = 0;
      let wing = 0;
      for (let y = 0; y < size; y++) {
        let n = 0;
        for (let x = 0; x < size; x++) if (data.data[(y * size + x) * 4 + 3] >= 128) n++;
        if (n > wide) [wide, wing] = [n, y];
      }
      for (let y = 0; y <= wing; y++) {
        for (let x = size - 1; x >= 0; x--) {
          if (data.data[(y * size + x) * 4 + 3] < 128) continue;
          edges.push((y * size + x) * 4);
          break;
        }
      }
    }
    for (let p = 0; p < size * size; p++) {
      const a = data.data[p * 4 + 3];
      if (a) data.data[p * 4 + 3] = Math.round((a * alphaOf(data.data[p * 4], data.data[p * 4 + 1], data.data[p * 4 + 2])) / 255);
    }
    const edge = rgb(glass.edge);
    for (const p of edges) data.data.set([...edge, 255], p);
    g.putImageData(data, 0, 0);
  }
  return canvas.toDataURL("image/png");
}
