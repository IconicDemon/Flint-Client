import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { contrast, contrastChecks, ladder, oklchTokens, rgbOf, STEP, THEME_SOURCES, themeTokens, toOklch, toRgb, type Oklch } from "./themePalette.ts";

/*
 * The themes' OKLCH definitions (themePalette.ts) are the one source of their colours: styles/tokens.css and the game's
 * MenuTheme.Look must hold exactly what they make (scripts/theme-tokens.mjs css|java prints both), and what they make must be
 * an even ladder, readable (WCAG AA) and one solid colour per fill.
 */

const css = readFileSync(new URL("../styles/tokens.css", import.meta.url), "utf8");
const settings = readFileSync(new URL("./settings.tsx", import.meta.url), "utf8");
const menuTheme = readFileSync(
  new URL("../../../game-runtime/src/client/java/com/flintclient/client/control/model/MenuTheme.java", import.meta.url),
  "utf8",
);

function block(theme: string): string {
  const at = css.indexOf(`[data-theme="${theme}"]`);
  assert.ok(at >= 0, `${theme} has a block in tokens.css`);
  return css.slice(at, css.indexOf("}", at));
}

function token(theme: string, name: string): string {
  const m = block(theme).match(new RegExp(`--${name}:\\s*([^;]+);`));
  assert.ok(m, `${theme}: --${name} in tokens.css`);
  return m[1].trim();
}

const channelsHex = (value: string) => `#${value.split(",").map((n) => Number(n.trim()).toString(16).padStart(2, "0")).join("")}`;

test("the app offers exactly the themes defined in OKLCH, in the same order", () => {
  const ids = [...settings.split("export const THEMES")[1].split("];")[0].matchAll(/\{ id: "([a-z]+)", name: "([^"]+)", note: "([^"]+)"/g)];
  assert.deepEqual(
    ids.map((m) => [m[1], m[2], m[3]]),
    THEME_SOURCES.map((t) => [t.id, t.name, t.note]),
  );
  assert.deepEqual(
    THEME_SOURCES.map((t) => t.name),
    ["Orange", "Ice Cream", "Mint", "Cherry", "Raspberry", "Passion Fruit", "Blueberry"],
  );
});

for (const t of THEME_SOURCES) {
  test(`${t.name}: tokens.css holds what its OKLCH definition makes`, () => {
    const k = themeTokens(t);
    const pairs: [string, string, string][] = [
      ["bg-rgb", channelsHex(token(t.id, "bg-rgb")), k.bg],
      ["ink-rgb", channelsHex(token(t.id, "ink-rgb")), k.ink],
      ["accent-rgb", channelsHex(token(t.id, "accent-rgb")), k.accent],
      ["danger-rgb", channelsHex(token(t.id, "danger-rgb")), k.danger],
      ["warning-rgb", channelsHex(token(t.id, "warning-rgb")), k.warning],
      ["success-rgb", channelsHex(token(t.id, "success-rgb")), k.success],
      ["rail", token(t.id, "rail"), k.rail],
      ["surface-1", token(t.id, "surface-1"), k.surface1],
      ["surface-2", token(t.id, "surface-2"), k.surface2],
      ["surface-3", token(t.id, "surface-3"), k.surface3],
      ["surface-4", token(t.id, "surface-4"), k.surface4],
      ["accent-hover", token(t.id, "accent-hover"), k.accentHover],
      ["accent-press", token(t.id, "accent-press"), k.accentPress],
      ["accent-ink", token(t.id, "accent-ink"), k.accentInk],
      ["accent-text", token(t.id, "accent-text"), k.accentText],
      ["accent-mark", token(t.id, "accent-mark"), k.accentMark],
    ];
    const wrong = pairs.filter(([, have, want]) => have.toLowerCase() !== want).map(([name, have, want]) => `--${name}: ${have}, made ${want}`);
    assert.deepEqual(wrong, [], "run `node scripts/theme-tokens.mjs css` and paste its blocks into tokens.css");
  });

  test(`${t.name}: every fill is one solid colour (no gradients)`, () => {
    assert.ok(!/gradient/i.test(block(t.id).replace(/\/\*[\s\S]*?\*\//g, "")), `${t.id}'s block draws no gradient`);
    assert.equal(token(t.id, "accent-fill"), "rgb(var(--accent-rgb))");
    assert.equal(token(t.id, "accent-fill-hover"), "var(--accent-hover)");
    assert.equal(token(t.id, "accent-fill-press"), "var(--accent-press)");
  });

  test(`${t.name}: readable everywhere (WCAG AA: 4.5:1 words, 3:1 hints and marks)`, () => {
    const failures = contrastChecks(t)
      .filter((c) => c.ratio < c.min)
      .map((c) => `${c.what}: ${c.ratio.toFixed(2)}:1 < ${c.min}:1`);
    assert.deepEqual(failures, []);
  });

  test(`${t.name}: the surfaces are an even lightness ladder with one gentle tint`, () => {
    const steps = Object.values(ladder(t));
    const made = [themeTokens(t).rail, themeTokens(t).bg, themeTokens(t).surface1, themeTokens(t).surface2, themeTokens(t).surface3, themeTokens(t).surface4].map(toOklch);
    if (t.scheme === "dark") {
      // rail, page, then four raised surfaces, each one step lighter (measured on the 8-bit colours, so within rounding).
      for (let i = 1; i < made.length; i++) {
        const step = made[i].l - made[i - 1].l;
        assert.ok(Math.abs(step - STEP) < 0.006, `${t.id}: step ${i} is ${step.toFixed(4)}, not ${STEP}`);
      }
    } else {
      // The light theme: panels well above the page, wells between them, hover a step under the well; the rail and the strong
      // surface below the page.
      const [rail, bg, s1, s2, s3, s4] = made.map((o) => o.l);
      assert.ok(s1 > s2 && s2 > s3 && s3 > bg && bg > rail && rail > s4, `${t.id}: ${made.map((o) => o.l.toFixed(3)).join(" ")}`);
    }
    for (const s of steps) {
      assert.equal(s.h, t.tint.h, "one tint hue on every surface");
      assert.ok(s.c <= 0.045, `${t.id}: a gentle tint (chroma ${s.c.toFixed(4)})`);
    }
  });
}

test("hover and pressed are shades of the accent, and hover only makes its words clearer", () => {
  for (const t of THEME_SOURCES) {
    const o = oklchTokens(t);
    for (const shade of [o.accentHover, o.accentPress]) {
      assert.ok(Math.abs(shade.h - o.accent.h) <= 2, `${t.id}: same hue`);
      assert.ok(Math.abs(shade.l - o.accent.l) <= 0.1, `${t.id}: a shade, not another colour`);
    }
    assert.ok(o.accentPress.l < o.accent.l, `${t.id}: pressed is deeper`);
    if (t.scheme === "dark") {
      const k = themeTokens(t);
      const ink = rgbOf(k.accentInk);
      assert.ok(contrast(ink, rgbOf(k.accentHover)) >= contrast(ink, rgbOf(k.accent)), `${t.id}: hover keeps its words at least as clear`);
    }
  }
});

/** OKLCH distance (ΔE OK). */
function distance(a: Oklch, b: Oklch): number {
  const ab = (o: Oklch) => [o.c * Math.cos((o.h * Math.PI) / 180), o.c * Math.sin((o.h * Math.PI) / 180)];
  const [a1, b1] = ab(a);
  const [a2, b2] = ab(b);
  return Math.hypot(a.l - b.l, a1 - a2, b1 - b2);
}

test("Raspberry is its own theme: a pink on a tinted charcoal, apart from Cherry's crimson and Ice Cream's light page", () => {
  const by = (id: string) => THEME_SOURCES.find((t) => t.id === id)!;
  const raspberry = by("raspberry");
  assert.equal(raspberry.scheme, "dark");
  const accent = toOklch(themeTokens(raspberry).accent);
  assert.ok(accent.h > 340 || accent.h < 5, "a pink-rose hue");
  assert.ok(accent.c < 0.16, "not neon");
  assert.ok(accent.l < 0.8, "not a pastel bubblegum");
  assert.ok(distance(raspberry.accent, by("bloodstone").accent) > 0.12, "far from Cherry's deep crimson");
  assert.ok(distance(raspberry.accent, by("icecream").accent) > 0.04, "apart from Ice Cream's strawberry");
  assert.ok(by("icecream").scheme === "light", "and Ice Cream is the light theme");
  assert.ok(distance(raspberry.accent, by("dusk").accent) > 0.1, "apart from Passion Fruit's violet");
});

test("the game's looks are the app's colours, colour for colour (Orange in game keeps Dawn's own look)", () => {
  const ENUM: Record<string, string> = { icecream: "ICE_CREAM", moss: "MOSS", bloodstone: "BLOODSTONE", raspberry: "RASPBERRY", dusk: "DUSK", aurora: "AURORA" };
  for (const t of THEME_SOURCES.filter((s) => s.id !== "ember")) {
    const row = menuTheme.match(new RegExp(`\\b${ENUM[t.id]}\\("([^"]+)", "([^"]+)",((?:\\s*0x[0-9A-F]{6},?){12})\\)`));
    assert.ok(row, `MenuTheme.Look.${ENUM[t.id]}`);
    assert.equal(row[1], t.name);
    assert.equal(row[2], t.note);
    const k = themeTokens(t);
    const want = [k.bg, k.rail, k.surface1, k.surface2, k.surface3, k.surface4, k.ink, k.accent, k.accentHover, k.accentPress, k.accentInk, k.accentText];
    const have = [...row[3].matchAll(/0x([0-9A-F]{6})/g)].map((m) => `#${m[1].toLowerCase()}`);
    assert.deepEqual(have, want, `${ENUM[t.id]}: run \`node scripts/theme-tokens.mjs java\``);
  }
});

test("the colour maths: OKLCH round trip, and out-of-gamut colours keep their hue", () => {
  for (const hex of ["#d88c43", "#0e0c0a", "#fbf5ec", "#dc74a4"]) {
    const back = toRgb(toOklch(hex));
    assert.equal(`#${back.map((v) => v.toString(16).padStart(2, "0")).join("")}`, hex);
  }
  const wild = toOklch(`#${toRgb({ l: 0.7, c: 0.4, h: 352 }).map((v) => v.toString(16).padStart(2, "0")).join("")}`);
  assert.ok(Math.abs(wild.h - 352) < 3, "a chroma sRGB can't show is lowered, the hue kept");
});
