import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";
import { contrast, over, rgbOf, THEME_SOURCES, TEXT_ALPHAS, themeTokens, toOklch, type RGB } from "./themePalette.ts";

/*
 * Balance (owner 12-21: "Ice Cream goes way too white, barely anything is visible"): no theme may wash out or go extreme.
 * Beyond the WCAG checks (themeContrast.test.ts), every theme keeps:
 * - its cards apart from the page: a light theme's cards a clear luminance step above the cream page (1.1:1 or more, so never
 *   near-white on near-white) and its strong hairline 1.4:1 or more against the page;
 * - body text at 7:1 or more and secondary text at 4.5:1 or more on the page and on its cards;
 * - its accent as a control (a switch, the active tab, a primary fill) at 3:1 or more against the page and the cards, and the
 *   words on that fill at 4.5:1;
 * - a light page that is cream, not white (OKLCH L 0.96 or less), and a dark page that is not pitch black (L 0.13 or more);
 * - gentle colour: page tint chroma 0.028 or less (as the 8-bit colour measures), accent chroma 0.17 or less (no neon).
 */

/** The hairline alphas the app draws (tokens.css: the shared --line-strong; the light theme's own). */
const LINE_STRONG = { dark: 0.13, light: 0.2 };

for (const t of THEME_SOURCES) {
  test(`${t.name}: balanced (cards apart from the page, text strong, accent visible, nothing extreme)`, () => {
    const k = themeTokens(t);
    const light = t.scheme === "light";
    const ink = rgbOf(k.ink);
    const page = rgbOf(k.bg);
    const card = rgbOf(k.surface1);
    const alphas = TEXT_ALPHAS[t.scheme];
    const failures: string[] = [];
    const need = (what: string, value: number, min: number) => value + 1e-9 < min && failures.push(`${what}: ${value.toFixed(2)} < ${min}`);
    if (light) {
      need("cards a clear step above the page", contrast(card, page), 1.1);
    } else {
      need("cards a step above the page (OKLCH L)", toOklch(k.surface1).l - toOklch(k.bg).l, 0.025);
    }
    need("strong hairline on the page", contrast(over(ink, LINE_STRONG[t.scheme], page), page), 1.3);
    if (light) need("strong hairline on the page (light)", contrast(over(ink, LINE_STRONG.light, page), page), 1.4);
    for (const [where, s] of [["page", page], ["card", card]] as [string, RGB][]) {
      need(`body text on the ${where}`, contrast(over(ink, alphas.text, s), s), 7);
      need(`secondary text on the ${where}`, contrast(over(ink, alphas.text2, s), s), 4.5);
      need(`the accent as a control on the ${where}`, contrast(rgbOf(k.accent), s), 3);
    }
    need("words on the accent fill", contrast(rgbOf(k.accentInk), rgbOf(k.accent)), 4.5);
    const pageL = toOklch(k.bg).l;
    if (light) need("a cream page, not white (1 - L)", 1 - pageL, 0.04);
    else need("a dark page, not pitch black (L)", pageL, 0.13);
    need("a gentle page tint (0.028 - chroma)", 0.028 - toOklch(k.bg).c, 0);
    need("no neon accent (0.17 - chroma)", 0.17 - t.accent.c, 0);
    assert.deepEqual(failures, []);
  });
}

test("the balance check catches a washed-out light theme (the old Ice Cream)", () => {
  const old = { ...THEME_SOURCES.find((t) => t.id === "icecream")!, page: 0.975, tint: { h: 80, c: 0.012 }, accent: { l: 0.705, c: 0.128, h: 10 } };
  const k = themeTokens(old);
  assert.ok(contrast(rgbOf(k.accent), rgbOf(k.surface1)) < 3, "its pastel strawberry was under 3:1 on its cards");
  assert.ok(1 - toOklch(k.bg).l < 0.04, "and its page was near white");
});

// Presence dots (groups review 12-21): the launcher's fixed status colours on every theme, Online green, Away yellow, Busy red,
// never the accent (an orange accent read as Away, a strawberry one as Busy). The game draws the same colours (DsTheme.STATUS_*).
test("presence dots keep fixed, distinct hues on every theme, the same in the launcher and the game", () => {
  const friends = readFileSync(new URL("../styles/friends.css", import.meta.url), "utf8");
  const dsTheme = readFileSync(new URL("../../../game-runtime/src/client/java/com/flintclient/client/ui/kit/ds/DsTheme.java", import.meta.url), "utf8");
  const block = (sel: string) => friends.split(sel)[1].split("}")[0];
  const pick = (css: string, name: string) => css.match(new RegExp(`--status-${name}:\\s*(#[0-9a-f]{6})`))![1];
  const java = (name: string, light: boolean) => {
    const m = dsTheme.match(new RegExp(`STATUS_${name.toUpperCase()} = light \\? 0xFF([0-9A-F]{6}) : 0xFF([0-9A-F]{6});`))!;
    return `#${m[light ? 1 : 2]}`.toLowerCase();
  };
  const bands: Record<string, [number, number]> = { online: [130, 170], away: [70, 100], busy: [15, 40] };
  const failures: string[] = [];
  for (const t of THEME_SOURCES) {
    const light = t.scheme === "light";
    const css = light ? block(`[data-theme="${t.id}"] {`) : block(":root {");
    const k = themeTokens(t);
    const dots = Object.keys(bands).map((n) => [n, pick(css, n)] as const);
    for (const [i, [n, hex]] of dots.entries()) {
      const h = toOklch(hex).h;
      if (h < bands[n][0] || h > bands[n][1]) failures.push(`${t.name} ${n} hue ${Math.round(h)}`);
      if (java(n, light) !== hex) failures.push(`${t.name} ${n}: game ${java(n, light)} vs launcher ${hex}`);
      for (const s of [k.bg, k.surface1]) if (contrast(rgbOf(hex), rgbOf(s)) < 3) failures.push(`${t.name} ${n} dot under 3:1 on ${s}`);
      for (const [m, other] of dots.slice(i + 1)) {
        if (contrast(rgbOf(hex), rgbOf(other)) < 1.15) failures.push(`${t.name} ${n} and ${m} too close in lightness`);
      }
    }
  }
  assert.deepEqual(failures, []);
});
