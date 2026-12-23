// Prints Flint's theme colours, made from their OKLCH definitions (src/lib/themePalette.ts), in the form each place needs:
//   node scripts/theme-tokens.mjs css    the theme blocks of src/styles/tokens.css
//   node scripts/theme-tokens.mjs java   the rows of the game's MenuTheme.Look (game-runtime)
//   node scripts/theme-tokens.mjs json   every token with its OKLCH source and contrast checks (for designs)
// src/lib/themePalette.test.ts fails when tokens.css or MenuTheme.java no longer match what this prints.
import { THEME_SOURCES, contrastChecks, oklchTokens, rgbOf, themeTokens, TEXT_ALPHAS, STEP } from "../src/lib/themePalette.ts";

const ENUM = { icecream: "ICE_CREAM", moss: "MOSS", bloodstone: "BLOODSTONE", raspberry: "RASPBERRY", dusk: "DUSK", aurora: "AURORA" };
const channels = (hex) => rgbOf(hex).join(", ");
const num = (n) => String(Number(n.toFixed(4)));
const src = (o) => `oklch(${num(o.l)} ${num(o.c)} ${num(o.h)})`;

/** A theme's block for tokens.css. */
function cssBlock(t) {
  const k = themeTokens(t);
  const light = t.scheme === "light";
  const deepHover = light || t.onAccent === "white";
  const head = t.id === "ember" ? ":root,\n[data-theme=\"ember\"]" : `[data-theme="${t.id}"],\n:root[data-theme="${t.id}"]`;
  const lines = [
    `/* ---------- ${t.name} (id ${t.id}${t.id === "ember" ? ", the default" : ""}): ${t.note.toLowerCase()} ----------`,
    `   OKLCH: page L ${num(t.page)}, tint h ${num(t.tint.h)} c ${num(t.tint.c)}; ink ${src(t.ink)}; accent ${src(t.accent)}. */`,
    `${head} {`,
    `  --bg-rgb: ${channels(k.bg)};`,
    `  --ink-rgb: ${channels(k.ink)};`,
    `  --accent-rgb: ${channels(k.accent)};`,
    `  --danger-rgb: ${channels(k.danger)};`,
    `  --warning-rgb: ${channels(k.warning)};`,
    `  --success-rgb: ${channels(k.success)};`,
    "",
    ...(t.id === "ember" ? ["  --bg: rgb(var(--bg-rgb));", "  --fg: rgb(var(--ink-rgb));"] : []),
    `  --rail: ${k.rail};`,
    `  --surface-1: ${k.surface1};`,
    `  --surface-2: ${k.surface2};`,
    `  --surface-3: ${k.surface3};`,
    `  --surface-4: ${k.surface4};`,
    "",
    "  --accent: rgb(var(--accent-rgb));",
    `  --accent-hover: ${k.accentHover};`,
    `  --accent-press: ${k.accentPress};`,
    `  --accent-ink: ${k.accentInk};`,
    `  --accent-text: ${k.accentText};`,
    `  --accent-mark: ${k.accentMark};`,
    "  /* One solid fill (no gradients). Declared in each theme, so a theme preview inside another theme shows its own. */",
    "  --accent-fill: rgb(var(--accent-rgb));",
    "  --accent-fill-hover: var(--accent-hover);",
    "  --accent-fill-press: var(--accent-press);",
    "",
    ...(t.id === "ember"
      ? ["  /* The Flint mark (ui/Logo.tsx): its brand amber on Orange; another theme draws it in its own accent. */", "  --logo-dark: #b45309;", "  --logo-light: #d97706;", "  --logo-core: #fef3e2;"]
      : ["  --logo-dark: var(--accent-press);", `  --logo-light: ${deepHover ? "rgb(var(--accent-rgb))" : "var(--accent-hover)"};`, "  --logo-core: rgb(var(--ink-rgb));"]),
    ...(light
      ? [
          "",
          "  /* The light theme: hints and icons a little stronger, warm shadows, a lighter scrim. */",
          "  --text-2: rgba(var(--ink-rgb), 0.82);",
          "  --text-3: rgba(var(--ink-rgb), 0.76);",
          "  --text-4: rgba(var(--ink-rgb), 0.45);",
          "  --line: rgba(var(--ink-rgb), 0.18);",
          "  --line-strong: rgba(var(--ink-rgb), 0.26);",
          "  --line-focus: rgba(var(--ink-rgb), 0.4);",
          "  --hover: rgba(var(--ink-rgb), 0.045);",
          "  --press: rgba(var(--ink-rgb), 0.07);",
          "  --selected: rgba(var(--accent-rgb), 0.12);",
          "  --shadow-1: 0 1px 2px rgba(80, 50, 30, 0.08);",
          "  --shadow-2: 0 10px 28px rgba(80, 50, 30, 0.1);",
          "  --shadow-3: 0 28px 70px rgba(80, 50, 30, 0.14);",
          "  --scrim: rgba(60, 40, 28, 0.32);",
        ]
      : []),
    `  color-scheme: ${t.scheme};`,
    "}",
  ];
  return lines.join("\n");
}

const java = (hex) => "0x" + hex.slice(1).toUpperCase();

/** A theme's row of the game's MenuTheme.Look. */
function javaRow(t) {
  const k = themeTokens(t);
  const values = [k.bg, k.rail, k.surface1, k.surface2, k.surface3, k.surface4, k.ink, k.accent, k.accentHover, k.accentPress, k.accentInk, k.accentText].map(java);
  return `\t\t${ENUM[t.id]}("${t.name}", "${t.note}", ${values.slice(0, 9).join(", ")},\n\t\t\t${values.slice(9).join(", ")}),`;
}

const what = process.argv[2] ?? "css";

if (what === "css") {
  console.log(THEME_SOURCES.map(cssBlock).join("\n\n"));
} else if (what === "java") {
  console.log(THEME_SOURCES.filter((t) => t.id !== "ember").map(javaRow).join("\n"));
} else if (what === "json") {
  const round = (n, d = 4) => Number(n.toFixed(d));
  const oklch = (o) => `oklch(${round(o.l, 3)} ${round(o.c, 4)} ${round(o.h, 1)})`;
  const themes = THEME_SOURCES.map((t) => {
    const k = themeTokens(t);
    const o = oklchTokens(t);
    const rgba = (hex, a) => `rgba(${rgbOf(hex).join(", ")}, ${a})`;
    const alphas = TEXT_ALPHAS[t.scheme];
    const light = t.scheme === "light";
    const checks = contrastChecks(t);
    return {
      id: t.id,
      name: t.name,
      note: t.note,
      scheme: t.scheme,
      source: { tint: t.tint, page: t.page, ink: t.ink, accent: t.accent, onAccent: t.onAccent, meanings: t.meanings ?? {} },
      tokens: {
        "--rail": k.rail,
        "--bg": k.bg,
        "--surface-1": k.surface1,
        "--surface-2": k.surface2,
        "--surface-3": k.surface3,
        "--surface-4": k.surface4,
        "--fg": k.ink,
        "--text": rgba(k.ink, alphas.text),
        "--text-2": rgba(k.ink, alphas.text2),
        "--text-3": rgba(k.ink, alphas.text3),
        "--text-4": rgba(k.ink, alphas.text4),
        "--line": rgba(k.ink, light ? 0.18 : 0.07),
        "--line-strong": rgba(k.ink, light ? 0.26 : 0.13),
        "--line-focus": rgba(k.ink, light ? 0.4 : 0.28),
        "--hover": rgba(k.ink, light ? 0.045 : 0.05),
        "--press": rgba(k.ink, light ? 0.07 : 0.08),
        "--selected": light ? rgba(k.accent, 0.12) : rgba(k.ink, 0.09),
        "--accent": k.accent,
        "--accent-hover": k.accentHover,
        "--accent-press": k.accentPress,
        "--accent-ink": k.accentInk,
        "--accent-text": k.accentText,
        "--accent-mark": k.accentMark,
        "--accent-soft": rgba(k.accent, 0.13),
        "--accent-line": rgba(k.accent, 0.42),
        "--accent-fill": k.accent,
        "--accent-fill-hover": k.accentHover,
        "--accent-fill-press": k.accentPress,
        "--danger": k.danger,
        "--danger-soft": rgba(k.danger, 0.12),
        "--warning": k.warning,
        "--warning-soft": rgba(k.warning, 0.12),
        "--success": k.success,
        "--success-soft": rgba(k.success, 0.12),
      },
      oklch: Object.fromEntries(Object.entries(o).map(([name, v]) => [name, oklch(v)])),
      contrast: checks.map((c) => ({ pair: c.what, ratio: round(c.ratio, 2), min: c.min, pass: c.ratio >= c.min })),
    };
  });
  console.log(
    JSON.stringify(
      {
        version: "1.0.9",
        about: "Flint Client colour themes. Source: app/src/lib/themePalette.ts (OKLCH); CSS: app/src/styles/tokens.css; game: MenuTheme.Look.",
        ladderStep: STEP,
        textAlphas: TEXT_ALPHAS,
        order: THEME_SOURCES.map((t) => t.id),
        themes,
      },
      null,
      2,
    ),
  );
} else {
  console.error("usage: node scripts/theme-tokens.mjs css|java|json");
  process.exit(2);
}
