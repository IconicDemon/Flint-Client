// The 1.0.9 kit's icon atlases: every icon in icons.txt (Tabler Icons 3.60, MIT; filled:<name> from Tabler's filled set;
// custom:<name> = Flint-only glyphs drawn on the same 24 grid and stroke) rasterised to pixel-snapped PNGs, one atlas per GUI
// scale (1-4), each holding the five kit sizes (8, 10, 12, 14 and 16 UI units = 16-32 px at GUI 2). Also writes the DsIcon enum.
//
//   node tools/kit_icons/make_kit_icons.mjs <dir with node_modules holding @tabler/icons and playwright-core>
//
// Out: src/client/resources/assets/flintclient/textures/kit/icons-<s>.png + icons-<s>.txt, and
//      src/client/java/com/flintclient/client/ui/kit/ds/DsIcon.java.
// Strokes follow direction A (see strokePx); an odd whole stroke is shifted half a pixel so straight lines land on the grid.
// Icons are white with coverage in alpha (the game tints them), sampled nearest at exactly their size: crisp, no per-icon textures.
import { readFileSync, writeFileSync, mkdirSync, existsSync } from "node:fs";
import path from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import { createRequire } from "node:module";

const here = path.dirname(fileURLToPath(import.meta.url));
const root = path.resolve(here, "..", "..");
const mods = process.argv[2] || "_build";
const require = createRequire(path.join(mods, "package.json"));
const { chromium } = require("playwright-core");
const tablerDir = path.join(mods, "node_modules", "@tabler", "icons", "icons");

const CUSTOM = {
  cape: '<path d="M8 3.5h8"/><path d="M8 3.5 6 20.5l6-2.5 6 2.5-2-17"/><path d="M10 3.5a2 2 0 0 0 4 0"/>',
  wings: '<path d="M12 9C10 6 6 4.5 2.5 5.5c.2 5.5 3 9.5 9.5 11"/><path d="M12 9c2-3 6-4.5 9.5-3.5-.2 5.5-3 9.5-9.5 11"/><path d="M5.5 9c1.8.4 3.6 1.5 5 3"/><path d="M18.5 9c-1.8.4-3.6 1.5-5 3"/>',
  "emote-wheel": '<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="3"/><path d="M12 3v6M12 15v6M3 12h6M15 12h6"/>',
  flint: '<path d="M12 2.5 17.5 11 12 15.5 6.5 11z"/><path d="M11 12.5l3 4.5-3 4.5-2-4.5z"/>',
};

const lines = readFileSync(path.join(here, "icons.txt"), "utf8").split(/\r?\n/).map((l) => l.trim()).filter((l) => l && !l.startsWith("#"));
const inner = (svg) => svg.replace(/^[\s\S]*?<svg[^>]*>/, "").replace(/<\/svg>\s*$/, "").replace(/<path stroke="none" d="M0 0h24v24H0z" fill="none"\s*\/>/, "");
const icons = lines.map((key) => {
  const [kind, name] = key.includes(":") ? key.split(":") : ["outline", key];
  let body;
  if (kind === "custom") {
    if (name === "flame-off") body = inner(readFileSync(path.join(tablerDir, "outline", "flame.svg"), "utf8")) + '<path d="M3 3l18 18"/>';
    else body = CUSTOM[name];
  } else {
    body = inner(readFileSync(path.join(tablerDir, kind, name + ".svg"), "utf8"));
  }
  if (!body) throw new Error("no icon " + key);
  const enumName = (/^\d/.test(name) ? "N" : "") + name.toUpperCase().replace(/-/g, "_") + (kind === "filled" ? "_FILLED" : "");
  return { key, kind, name, body, enumName, filled: kind === "filled" };
});

// Direction A: 16, 20, 24, 28 and 32 px at GUI 2 (8-16 units); strokes 1.5 px up to 20 px and 2 px above, at GUI 2, doubling at
// GUI 4. Whole pixels except GUI 2's 1.5 (as the mockups draw it).
const UNITS = [8, 10, 12, 14, 16];
const SCALES = [1, 2, 3, 4];
const strokePx = (u, scale) => {
  const v = (u <= 10 ? 0.75 : 1.0) * scale;
  return Math.max(1, scale === 2 ? v : Math.round(v));
};
const seen = new Set();
for (const ic of icons) { if (seen.has(ic.enumName)) throw new Error("duplicate icon " + ic.enumName); seen.add(ic.enumName); }

// Shelf packing, tallest first, 1 px apart.
function pack(scale) {
  const items = [];
  icons.forEach((ic, i) => UNITS.forEach((u) => items.push({ i, u, p: u * scale })));
  items.sort((a, b) => b.p - a.p || a.i - b.i);
  const area = items.reduce((s, it) => s + (it.p + 1) * (it.p + 1), 0);
  let width = 64;
  while (width * width < area * 1.12) width *= 2;
  width = Math.min(width, 4096);
  let x = 0, y = 0, shelf = 0;
  for (const it of items) {
    if (x + it.p > width) { x = 0; y += shelf + 1; shelf = 0; }
    it.u = x; it.v = y; x += it.p + 1; shelf = Math.max(shelf, it.p);
  }
  const height = y + shelf;
  return { width, height, items };
}

const exe = ["C:/Program Files/Google/Chrome/Application/chrome.exe", "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe"].find(existsSync);
const browser = await chromium.launch({ executablePath: exe, headless: true, args: ["--mute-audio"] });
const page = await browser.newPage();
await page.setContent("<html><body></body></html>");
const outTex = path.join(root, "src", "client", "resources", "assets", "flintclient", "textures", "kit");
mkdirSync(outTex, { recursive: true });

for (const scale of SCALES) {
  const { width, height, items } = pack(scale);
  const jobs = items.map((it) => {
    const ic = icons[it.i];
    const sw = strokePx(it.u, scale);
    const shift = !ic.filled && Number.isInteger(sw) && sw % 2 === 1 ? 0.5 : 0;
    const attrs = ic.filled
      ? 'fill="#ffffff" stroke="none"'
      : `fill="none" stroke="#ffffff" stroke-width="${(sw * 24) / it.p}" stroke-linecap="round" stroke-linejoin="round"`;
    const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="${it.p}" height="${it.p}" viewBox="0 0 24 24" ${attrs}><g transform="translate(${(shift * 24) / it.p} ${(shift * 24) / it.p})">${ic.body}</g></svg>`;
    return { svg, u: it.u, v: it.v, p: it.p };
  });
  const dataUrl = await page.evaluate(async ({ width, height, jobs }) => {
    const canvas = document.createElement("canvas");
    canvas.width = width; canvas.height = height;
    const g = canvas.getContext("2d");
    for (const j of jobs) {
      const img = new Image();
      img.src = "data:image/svg+xml;base64," + btoa(j.svg);
      await img.decode();
      g.drawImage(img, j.u, j.v, j.p, j.p);
    }
    return canvas.toDataURL("image/png");
  }, { width, height, jobs });
  writeFileSync(path.join(outTex, `icons-${scale}.png`), Buffer.from(dataUrl.split(",")[1], "base64"));
  const index = [`atlas ${width} ${height}`];
  for (const it of items) index.push(`${icons[it.i].enumName} ${it.p} ${it.u} ${it.v}`);
  writeFileSync(path.join(outTex, `icons-${scale}.txt`), index.join("\n") + "\n");
  console.log(`scale ${scale}: ${width}x${height}, ${items.length} sprites`);
}
await browser.close();

const javaOut = path.join(root, "src", "client", "java", "com", "flintclient", "client", "ui", "kit", "ds", "DsIcon.java");
const consts = icons.map((ic) => `\t/** ${ic.kind === "custom" ? "Flint-only (custom, same grid and stroke)" : "Tabler " + ic.kind} {@code ${ic.name}}. */\n\t${ic.enumName}`).join(",\n");
writeFileSync(javaOut, `package com.flintclient.client.ui.kit.ds;

/**
 * Every icon in the kit's atlas (generated by {@code tools/kit_icons/make_kit_icons.mjs} from {@code icons.txt}: do not edit).
 * Tabler Icons 3.60 (MIT, outline; {@code _FILLED} from its filled set) plus Flint-only glyphs drawn on the same 24 grid and
 * stroke. Draw with {@link DsIcons#draw}.
 */
public enum DsIcon {
${consts};
}
`);
console.log("DsIcon.java:", icons.length, "icons");
