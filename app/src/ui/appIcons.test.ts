// Run with `npm test` (Node's built-in test runner; no extra dependencies).
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import {
  APP_ICON_COLOURS,
  APP_ICON_FLAT,
  APP_ICON_STYLES,
  appIconColour,
  appIconFaces,
  appIconFrom,
  appIconMaster,
  DEFAULT_APP_ICON,
  cardFaces,
  contrast,
  drawAppIconPng,
  glassEdgeRows,
  glassLook,
  GLASS_BARS,
  overHex,
  isAppIcon,
  MASTERS,
  OLD_MONO_APP_ICON,
  PIXEL_MASTERS,
  classicBox,
  taskbarIconAt,
  cssLength,
  MATCH_THEME,
  OLD_APP_ICON_COLOURS,
  OLD_APP_ICON_IDS,
} from "./appIcons.ts";
import { derivePixelMark, pixelDiamonds, pixelIou } from "./pixelMark.ts";

const read = (path: string) => readFileSync(new URL(path, import.meta.url)).toString();
const rust = read("../../src-tauri/src/appicon.rs");
const hex = (value: string) => `0x${value.slice(1).toLowerCase()}`;

test("the picker draws exactly what the app draws: the same styles, colours (both looks) and masters, in order", () => {
  const styles = /pub const STYLES: &\[&str\] = &\[([^\]]*)\]/.exec(rust)?.[1].match(/"(\w+)"/g)?.map((s) => s.slice(1, -1));
  assert.deepEqual(styles, [...APP_ICON_STYLES], "appicon.rs STYLES");
  const table = (name: string) => {
    const block = new RegExp(String.raw`const ${name}: &\[Colour\] = &\[([\s\S]*?)\n\];`).exec(rust)?.[1] ?? "";
    return [...block.matchAll(/\("(\w+)", \[(0x\w+), (0x\w+), (0x\w+)\], \[(0x\w+), (0x\w+), (0x\w+)\]\)/g)].map((m) => ({
      id: m[1],
      onDark: m.slice(2, 5),
      onLight: m.slice(5, 8),
    }));
  };
  assert.deepEqual(
    table("COLOURS"),
    APP_ICON_COLOURS.map((c) => ({ id: c.id, onDark: c.onDark.map(hex), onLight: c.onLight.map(hex) })),
    "appicon.rs COLOURS",
  );
  assert.deepEqual(
    table("FLAT"),
    APP_ICON_COLOURS.map((c) => ({ id: c.id, onDark: APP_ICON_FLAT[c.id].onDark.map(hex), onLight: APP_ICON_FLAT[c.id].onLight.map(hex) })),
    "appicon.rs FLAT",
  );
  const masters = /pub const MASTERS: \[&\[&str\]; 3\] = \[([\s\S]*?)\n\];/.exec(rust)?.[1];
  const grids = masters?.split("&[").slice(1).map((block) => block.match(/"([.dlc]+)"/g)?.map((s) => s.slice(1, -1)));
  assert.deepEqual(grids, MASTERS.map((g) => [...g]), "appicon.rs MASTERS");
  const pixel = /pub const PIXEL_MASTERS: \[&\[&str\]; 3\] = \[([\s\S]*?)\n\];/.exec(rust)?.[1];
  const pixelGrids = pixel?.split("&[").slice(1).map((block) => block.match(/"([.dlc]+)"/g)?.map((s) => s.slice(1, -1)));
  assert.deepEqual(pixelGrids, PIXEL_MASTERS.map((g) => [...g]), "appicon.rs PIXEL_MASTERS");
  assert.ok(rust.includes(`pub const DEFAULT: &str = "${DEFAULT_APP_ICON}";`), "the same default");
  assert.ok(rust.includes(`pub const MATCH: &str = "${MATCH_THEME}";`), "the same Match theme id");
});

test("the default follows the launcher's theme; Orange is the brand's own colours, the installed icon's", () => {
  const tokens = read("../styles/tokens.css");
  assert.equal(DEFAULT_APP_ICON, "classic-theme");
  assert.equal(APP_ICON_COLOURS[0].id, "ember");
  for (const colour of APP_ICON_COLOURS[0].onDark) assert.ok(tokens.includes(colour), colour);
});

test("every theme has its colour, named as the theme picker names it, from the theme's own logo colours", () => {
  const tokens = read("../styles/tokens.css");
  const themes = new Set([...tokens.matchAll(/\[data-theme="(\w+)"\]/g)].map((m) => m[1]));
  for (const theme of themes) {
    const colour = APP_ICON_COLOURS.find((c) => c.id === theme);
    assert.ok(colour, `${theme} has an app icon colour`);
    assert.equal(colour.name, `appearance.themes.${theme}.name`, `${theme} is named as the theme`);
  }
  // Ice Cream's icon keeps its owner-approved strawberry faces (#c95d6e, #e37c8e): the 12-21 balance deepened the theme's
  // accent for contrast on cream, not the app icon (owner: "the icons look good").
  for (const { id, onDark } of APP_ICON_COLOURS.filter((c) => c.id !== "charcoal" && c.id !== "icecream")) {
    assert.ok(tokens.includes(onDark[0]), `${id}: ${onDark[0]} is a theme colour`);
    const accent = /^#(..)(..)(..)$/.exec(onDark[1])!.slice(1).map((h) => parseInt(h, 16)).join(", ");
    // Bloodstone's light face is a step lighter for the icon (its theme's two reds are 1.35:1 apart).
    if (id !== "bloodstone") assert.ok(tokens.includes(onDark[1]) || tokens.includes(accent), `${id}: ${onDark[1]} is a theme colour`);
  }
});

test("Match theme takes the launcher theme's colour, Orange's for one it doesn't know", () => {
  assert.equal(appIconColour("theme", "bloodstone").id, "bloodstone");
  assert.equal(appIconColour("theme", "nope").id, "ember");
  assert.equal(appIconColour("theme", "charcoal").id, "ember");
  assert.equal(appIconColour("moss", "bloodstone").id, "moss");
  assert.deepEqual(appIconFaces("classic", "theme", true, "icecream"), APP_ICON_COLOURS[1].onLight);
});

test("Flat is one ink of the colour in three flat tints; Flat in Charcoal is the one-ink mark Mono was", () => {
  const moss = APP_ICON_COLOURS.find((c) => c.id === "moss")!;
  assert.deepEqual(APP_ICON_FLAT.charcoal.onDark, ["#a8a29c", "#e6e1dc", "#ffffff"], "Mono's white ink");
  assert.deepEqual(APP_ICON_FLAT.charcoal.onLight, ["#5c534d", "#857d76", "#1c1714"], "Mono's dark ink");
  for (const { id } of APP_ICON_COLOURS) {
    for (const look of ["onDark", "onLight"] as const) assert.equal(new Set(APP_ICON_FLAT[id][look]).size, 3, `${id} ${look}: three tints`);
    // One ink: the three tints share a hue (Charcoal's is grey).
    const hue = (hex: string) => {
      const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255);
      const max = Math.max(r, g, b);
      const min = Math.min(r, g, b);
      if (max === min) return null;
      const h = max === r ? (g - b) / (max - min) : max === g ? 2 + (b - r) / (max - min) : 4 + (r - g) / (max - min);
      return (h * 60 + 360) % 360;
    };
    if (id !== "charcoal") {
      for (const look of ["onDark", "onLight"] as const) {
        const hues = APP_ICON_FLAT[id][look].map(hue) as number[];
        assert.ok(Math.max(...hues) - Math.min(...hues) < 12, `${id} ${look}: one ink (${hues.map((h) => h.toFixed(0))})`);
      }
    }
  }
  assert.deepEqual(appIconFaces("flat", "moss", false, "ember"), APP_ICON_FLAT.moss.onDark);
  assert.deepEqual(appIconFaces("flat", "theme", true, "dusk"), APP_ICON_FLAT.dusk.onLight);
  assert.deepEqual(appIconFaces("classic", "moss", true, "ember"), moss.onLight);
  assert.deepEqual(appIconFaces("pixel", "moss", false, "ember"), moss.onDark);
  assert.deepEqual(appIconFaces("glass", "moss", false, "ember"), moss.onDark);
});

test("Glass: see-through over a near-solid core that reads on the bar, and a light edge of the light face", () => {
  for (const { id, onDark, onLight } of APP_ICON_COLOURS) {
    for (const light of [false, true]) {
      const bar = light ? GLASS_BARS.light : GLASS_BARS.dark;
      const look = glassLook(light ? onLight : onDark, light);
      assert.ok(look.alpha.every((a) => a < 255) && look.alpha[0] < look.alpha[1], `${id}: see-through`);
      if (!light) assert.ok(look.alpha[2] >= 225, `${id}: the core is near-solid on a dark bar, as in the approved sample`);
      const shown = look.faces.map((face, i) => overHex(face, look.alpha[i], bar));
      // Glass is the owner-approved sample's on both bars (its pixels are matched below), not a 3:1 rule.
      assert.ok(contrast(shown[2], shown[0]) >= 1.8, `${id} light ${light}: the core on the body`);
      assert.ok(contrast(shown[2], bar) >= 4.5, `${id} light ${light}: the core reads`);
      // The edge: Classic's light face 60 % (light bar) or 75 % (dark) toward white, as in the sample; lighter than the face.
      const classic = (light ? onLight : onDark)[1];
      const want = [1, 3, 5].map((k) => { const v = parseInt(classic.slice(k, k + 2), 16); return Math.round(v + (255 - v) * (light ? 0.6 : 0.75)); });
      assert.deepEqual([1, 3, 5].map((k) => parseInt(look.edge.slice(k, k + 2), 16)), want, `${id} light ${light}: the edge ${look.edge}`);
      const sum = (hex: string) => [1, 3, 5].reduce((n, k) => n + parseInt(hex.slice(k, k + 2), 16), 0);
      assert.ok(sum(look.edge) > sum(shown[1]), `${id} light ${light}: a light edge on the light face`);
    }
  }
});

test("Glass is the same in the app: appicon.rs's table of every colour's Glass equals glassLook", () => {
  const rust = read("../../src-tauri/src/appicon.rs");
  const block = /const GLASS_LOOKS: &\[\(&str, bool, \[u32; 3\], u32\)\] = &\[([\s\S]*?)\n {4}\];/.exec(rust);
  assert.ok(block, "appicon.rs GLASS_LOOKS");
  const rows = [...block[1].matchAll(/\("(\w+)", (true|false), \[0x(\w{6}), 0x(\w{6}), 0x(\w{6})\], 0x(\w{6})\)/g)];
  assert.equal(rows.length, APP_ICON_COLOURS.length * 2);
  for (const [, id, light, f0, f1, f2, edge] of rows) {
    const colour = APP_ICON_COLOURS.find((c) => c.id === id)!;
    const look = glassLook(light === "true" ? colour.onLight : colour.onDark, light === "true");
    assert.deepEqual([...look.faces, look.edge], [f0, f1, f2, edge].map((h) => `#${h}`), `${id} light ${light}`);
  }
});

test("Glass's edge at 16, 20 and 24 px leaves the light face whole: only rows where it is 3 cells wide", () => {
  assert.deepEqual(glassEdgeRows(MASTERS[0]), [], "no edge at 16 px: it would be a dash");
  assert.deepEqual(glassEdgeRows(MASTERS[1]), [3, 4, 5, 6, 7]);
  for (const grid of MASTERS) {
    for (const r of glassEdgeRows(grid)) assert.match(grid[r].replace(/\.+$/, ""), /lll$/, `${grid.length} px row ${r}`);
  }
});

test("Glass at 16, 20 and 24 px puts each face's opacity on once, as appicon.rs does", () => {
  // A stand-in 2D canvas: enough for the masters' path (solid rectangles, then the pixels read back and put).
  let last: Uint8ClampedArray | null = null;
  const make = () => {
    let w = 0;
    const ctx = {
      fillStyle: "#000000",
      globalAlpha: 1,
      data: null as Uint8ClampedArray | null,
      fillRect(x: number, y: number, rw: number, rh: number) {
        const [r, g, b] = [1, 3, 5].map((i) => parseInt(String(this.fillStyle).slice(i, i + 2), 16));
        for (let yy = y; yy < y + rh; yy++) for (let xx = x; xx < x + rw; xx++) this.data!.set([r, g, b, Math.round(255 * this.globalAlpha)], (yy * w + xx) * 4);
      },
      getImageData: () => ({ data: new Uint8ClampedArray(ctx.data!) }),
      putImageData(image: { data: Uint8ClampedArray }) { last = image.data; },
    };
    return {
      set width(v: number) { w = v; ctx.data = new Uint8ClampedArray(v * v * 4); },
      get width() { return w; },
      height: 0,
      getContext: () => ctx,
      toDataURL: () => "data:image/png;base64,",
    };
  };
  (globalThis as { document?: unknown }).document = { createElement: make };
  try {
    for (const size of [16, 20, 24]) {
      for (const light of [false, true]) {
        const look = glassLook(APP_ICON_COLOURS[3].onDark, light);
        drawAppIconPng("glass", APP_ICON_COLOURS[3].onDark, size, light);
        const alphas = new Set<number>();
        for (let p = 3; p < last!.length; p += 4) if (last![p]) alphas.add(last![p]);
        const want = [...look.alpha, ...(size === 16 ? [] : [255])].sort((a, b) => a - b);
        assert.deepEqual([...alphas].sort((a, b) => a - b), want, `${size} px light ${light}: ${[...alphas]}`);
      }
    }
  } finally {
    delete (globalThis as { document?: unknown }).document;
  }
});

test("every face on a card is at least 3:1 against the card, without an outline", () => {
  for (const card of ["#fffdfa", "#f3f3f3", "#151010", "#0e1412", "#101222", "#202020"]) {
    const light = card.startsWith("#f");
    for (const { id, onDark, onLight } of APP_ICON_COLOURS) {
      for (const faces of [light ? onLight : onDark, light ? APP_ICON_FLAT[id].onLight : APP_ICON_FLAT[id].onDark]) {
        const shown = cardFaces(faces, card, light);
        for (const face of shown) assert.ok(contrast(face, card) >= 3, `${id} on ${card}: ${face} ${contrast(face, card).toFixed(2)}`);
        faces.forEach((face, i) => contrast(face, card) >= 3 && assert.equal(shown[i], face, `${id}: a face that reads is kept`));
      }
    }
  }
});

test("Pixel's marks are the evenly stepped diamonds derived from the brand's vector", () => {
  for (const grid of PIXEL_MASTERS) {
    const [rows, cols] = [grid.length, grid[0].length];
    assert.deepEqual([...grid], derivePixelMark(rows, cols), `${rows}x${cols} is pixelMark.ts's output`);
    const half = grid.map((line) => (line.replace(/\./g, "").length - 1) / 2);
    const mid = (cols - 1) / 2;
    grid.forEach((line, r) => {
      const from = line.search(/[dlc]/);
      assert.equal(from, mid - half[r], `${rows}x${cols} row ${r}: symmetric`);
      assert.ok(!/[dlc]\.+[dlc]/.test(line), `${rows}x${cols} row ${r}: one run`);
    });
    assert.equal(half[0], 0, "a one-cell apex");
    assert.equal(half[rows - 1], 0, "a one-cell tip");
    assert.ok(half[rows - 2] >= 1, "the tip is one row: no stem");
    const top = half.indexOf(Math.max(...half));
    half.forEach((h, r) => r && assert.ok(Math.abs(h - half[r - 1]) <= 1, `${rows}x${cols}: one cell a side at a time`));
    half.forEach((h, r) => r && r <= top && assert.ok(h >= half[r - 1], `${rows}x${cols}: widening to the widest row`));
    half.forEach((h, r) => r > top && assert.ok(h <= half[r - 1], `${rows}x${cols}: narrowing after it`));
    assert.ok(pixelDiamonds(rows, cols).some((o) => o.join() === half.join()), `${rows}x${cols}: an evenly stepped diamond`);
    // The V: the core starts on one row in the middle of the cap and only widens until the widest row.
    const core = grid.map((line) => [...line].filter((k) => k === "c").length);
    const first = core.findIndex((n) => n > 0);
    assert.ok(first > 0 && first <= top && core[first] <= 2, `${rows}x${cols}: the core's point meets the cap`);
    for (let r = first + 1; r <= top; r++) assert.ok(core[r] >= core[r - 1], `${rows}x${cols}: the core widens down the cap`);
    assert.ok(grid.slice(0, first).every((line) => !line.includes("c")), `${rows}x${cols}: only the cap above the core`);
  }
  // Silhouette against the vector: 0.80 and up, but the 5-wide one at 16 and 20 px (0.75), where reading as a diamond wins.
  for (const grid of PIXEL_MASTERS) assert.ok(pixelIou(grid) >= (grid[0].length === 5 ? 0.75 : 0.8), `${grid.length}x${grid[0].length}: ${pixelIou(grid)}`);
});

test("each size takes its own master, and Pixel fills the height Classic does", () => {
  const pick = (style: "classic" | "flat" | "pixel" | "glass", size: number) => {
    const found = appIconMaster(style, size);
    return found && [found.grid.length, found.cell];
  };
  for (const [size, rows, cell] of [[16, 8, 2], [20, 8, 2], [24, 12, 2], [30, 12, 2], [32, 16, 2], [36, 16, 2], [40, 12, 3], [42, 12, 3], [48, 16, 3], [64, 16, 4], [96, 16, 5], [256, 16, 15]]) {
    assert.deepEqual(pick("pixel", size), [rows, cell], `pixel at ${size}`);
  }
  for (let size = 16; size <= 256; size++) {
    const { grid, cell } = appIconMaster("pixel", size)!;
    assert.ok(grid[0].length * cell <= size && grid.length * cell <= size, `pixel at ${size} fits the icon`);
    // Within a tenth of Classic's height, 5 px at most below 48 (exact at 16, 24 and 36; 20 to 23 px take the 5-wide mark at 16 px).
    assert.ok(Math.abs(grid.length * cell - classicBox(size)[1]) <= Math.max(5, classicBox(size)[1] / 10), `pixel at ${size}: ${grid.length * cell} vs ${classicBox(size)[1]}`);
  }
  for (const size of [16, 24, 36]) assert.ok(Math.abs(appIconMaster("pixel", size)!.grid.length * appIconMaster("pixel", size)!.cell - classicBox(size)[1]) <= 1, `${size}`);
  assert.deepEqual(pick("classic", 20), [20, 1]);
  assert.deepEqual(pick("flat", 24), [24, 1], "Flat at 24 is the hand-drawn mark");
  assert.deepEqual(pick("glass", 16), [16, 1], "Glass at 16 is the hand-drawn mark");
  assert.equal(pick("flat", 48), null);
});

test("only real choices are icons; earlier ids are read as what they are now", () => {
  assert.ok(isAppIcon("pixel-moss"));
  assert.ok(isAppIcon("flat-charcoal"));
  assert.ok(isAppIcon("classic-theme"));
  assert.ok(isAppIcon("flat-moss"));
  assert.ok(isAppIcon("glass-moss"));
  assert.ok(!isAppIcon("mono-charcoal"), "Mono is Flat now");
  assert.ok(!isAppIcon("classic-blueberry"));
  assert.ok(!isAppIcon("classic-"));
  assert.ok(!isAppIcon("snow"));
  assert.ok(!isAppIcon(undefined));
  assert.equal(appIconFrom("snow"), "classic-icecream");
  assert.equal(appIconFrom("midnight"), "classic-charcoal");
  assert.equal(appIconFrom("blueberry"), "classic-aurora", "Blueberry stays Blueberry, never Orange");
  assert.equal(appIconFrom("classic-blueberry"), "classic-aurora");
  assert.equal(appIconFrom("flint"), DEFAULT_APP_ICON);
  assert.equal(appIconFrom("classic-orange"), "classic-ember");
  assert.equal(appIconFrom("pixel-mint"), "pixel-moss");
  assert.equal(appIconFrom("mono-cream"), OLD_MONO_APP_ICON, "Mono, any colour, is Flat in Charcoal: the same look");
  assert.equal(appIconFrom("mono-theme"), "flat-charcoal");
  assert.equal(appIconFrom("glass-cream"), "glass-icecream");
  assert.equal(appIconFrom("../evil"), DEFAULT_APP_ICON);
  assert.equal(appIconFrom("toString"), DEFAULT_APP_ICON);
  assert.equal(appIconFrom("classic-toString"), DEFAULT_APP_ICON);
  assert.equal(appIconFrom(3), DEFAULT_APP_ICON);
  for (const [old, now] of Object.entries(OLD_APP_ICON_IDS)) {
    assert.ok(rust.includes(`("${old}", ${now === DEFAULT_APP_ICON ? "DEFAULT" : `"${now}"`})`), `appicon.rs reads ${old} as ${now}`);
  }
  for (const [old, now] of Object.entries(OLD_APP_ICON_COLOURS)) assert.ok(rust.includes(`("${old}", "${now}")`), `appicon.rs reads ${old} as ${now}`);
});

test("the taskbar preview draws its bitmap whole, centred on whole device pixels", () => {
  // The canvas takes the device pixels its box covers (devicePixelContentBoxSize), which can be one more or less than
  // 3 × and 2 × the icon size at a fractional scaling; the bitmap is drawn at its own size, never scaled.
  for (const size of [24, 30, 36, 42, 48, 64]) {
    for (const dw of [-1, 0, 1]) {
      for (const dh of [-1, 0, 1]) {
        const [width, height] = [size * 3 + dw, size * 2 + dh];
        const { x, y } = taskbarIconAt(width, height, size);
        assert.ok(Number.isInteger(x) && Number.isInteger(y), `${size} in ${width}×${height}: whole pixels`);
        assert.ok(x >= 0 && y >= 0 && x + size <= width && y + size <= height, `${size} in ${width}×${height}: inside`);
        const [left, right, top, bottom] = [x, width - size - x, y, height - size - y];
        assert.ok(right - left >= 0 && right - left <= 1 && bottom - top >= 0 && bottom - top <= 1, `${size} in ${width}×${height}: centred`);
      }
    }
  }
  assert.deepEqual(taskbarIconAt(108, 72, 36), { x: 36, y: 18 });
  assert.deepEqual(taskbarIconAt(91, 61, 30), { x: 30, y: 15 });
  // Lengths: whole 64ths (what the layout keeps) that come to the whole device size, at the scalings browsers report and the
  // launcher's real ones (Windows scaling × its window zoom).
  for (const ratio of [1, 1.02, 1.1, 1.2000000476837158, 1.25, 1.375, 1.475, 1.5, 1.600000023841858, 1.75, 2, 2.04]) {
    for (const device of [24, 30, 36, 42, 48, 72, 108]) {
      const css = cssLength(device, ratio);
      assert.equal(css * 64, Math.round(css * 64), `${device} px at ${ratio}: whole 64ths`);
      assert.ok(Math.abs(css * ratio - device) <= ratio / 128 + 1e-9, `${device} px at ${ratio}: ${css * ratio} device px`);
    }
  }
  assert.equal(cssLength(24, 1.2000000476837158), 20, "24 px at 120 %: 20, never 19.984");
});

test("Glass on a dark taskbar is the owner-approved sample: its cap faces, core and edge match the sample's pixels", () => {
  // Read from the approved styles4 sample sheet (48 px, #202020 bar): each face as it shows (dark, light, core), and the 1 px edge.
  const SAMPLE: Record<string, { faces: [string, string, string]; edge: string }> = {
    moss: { faces: ["#2c6f58", "#62aa8f", "#d2dcd8"], edge: "#d6f2e7" },
    ember: { faces: ["#793f12", "#b57329", "#e8decf"], edge: "#f6ddc1" },
    aurora: { faces: ["#4a5387", "#7e89c6", "#d4d6e2"], edge: "#e1e5fc" },
    charcoal: { faces: ["#5d5854", "#918c87", "#ded9d1"], edge: "#e8e6e4" },
  };
  const channels = (h: string) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));
  const lum = (h: string) => { const [r, g, b] = channels(h).map((v) => { const s = v / 255; return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4; }); return 0.2126 * r + 0.7152 * g + 0.0722 * b; };
  for (const [id, want] of Object.entries(SAMPLE)) {
    const look = glassLook(APP_ICON_COLOURS.find((c) => c.id === id)!.onDark, false);
    look.faces.forEach((face, i) => {
      const shown = overHex(face, look.alpha[i], GLASS_BARS.dark);
      // Within 3 % of its luminance, or 0.002 for a near-black face, where one channel step is already more than 3 %.
      assert.ok(Math.abs(lum(shown) - lum(want.faces[i])) <= Math.max(0.03 * lum(want.faces[i]), 0.002), `${id}: face ${i} ${shown} vs the sample's ${want.faces[i]}`);
      channels(shown).forEach((v, k) => assert.ok(Math.abs(v - channels(want.faces[i])[k]) <= 3, `${id}: face ${i} ${shown} vs ${want.faces[i]}`));
    });
    channels(look.edge).forEach((v, k) => assert.ok(Math.abs(v - channels(want.edge)[k]) <= 2, `${id}: edge ${look.edge} vs ${want.edge}`));
  }
});

test("Glass on a light taskbar is the owner-approved sample: its cap faces, core and edge match the sample's pixels", () => {
  // Read from the approved styles4 sample sheet (48 px, #f3f3f3 bar): each face as it shows, and the 1 px edge.
  const SAMPLE: Record<string, { faces: [string, string, string]; edge: string }> = {
    moss: { faces: ["#5b9983", "#53b190", "#3a322d"], edge: "#aedbcb" },
    ember: { faces: ["#c47d46", "#dd8b2c", "#3a322d"], edge: "#f0c99b" },
    aurora: { faces: ["#8b96d5", "#97a7f3", "#3a322d"], edge: "#cfd6fa" },
    charcoal: { faces: ["#8e8985", "#9f9892", "#2d2926"], edge: "#d2cfcc" },
  };
  const channels = (h: string) => [1, 3, 5].map((i) => parseInt(h.slice(i, i + 2), 16));
  const lum = (h: string) => { const [r, g, b] = channels(h).map((v) => { const s = v / 255; return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4; }); return 0.2126 * r + 0.7152 * g + 0.0722 * b; };
  for (const [id, want] of Object.entries(SAMPLE)) {
    const look = glassLook(APP_ICON_COLOURS.find((c) => c.id === id)!.onLight, true);
    look.faces.forEach((face, i) => {
      const shown = overHex(face, look.alpha[i], GLASS_BARS.light);
      // Within 3 % of its luminance, or 0.002 for a near-black core, where one channel step is already more than 3 %.
      assert.ok(Math.abs(lum(shown) - lum(want.faces[i])) <= Math.max(0.03 * lum(want.faces[i]), 0.002), `${id}: face ${i} ${shown} vs the sample's ${want.faces[i]}`);
      channels(shown).forEach((v, k) => assert.ok(Math.abs(v - channels(want.faces[i])[k]) <= 3, `${id}: face ${i} ${shown} vs ${want.faces[i]}`));
    });
    channels(look.edge).forEach((v, k) => assert.ok(Math.abs(v - channels(want.edge)[k]) <= 2, `${id}: edge ${look.edge} vs ${want.edge}`));
  }
});
