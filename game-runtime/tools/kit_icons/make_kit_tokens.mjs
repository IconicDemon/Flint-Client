// The kit's theme table (DsPalettes.java) from the themes' tokens.json (the same names as the app's themePalette.ts).
//   node tools/kit_icons/make_kit_tokens.mjs <tokens.json>
import { readFileSync, writeFileSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
const root = path.resolve(here, "..", "..");
const file = process.argv[2] || "tokens.json";
const data = JSON.parse(readFileSync(file, "utf8"));
const ROLES = ["--rail", "--bg", "--surface-1", "--surface-2", "--surface-3", "--surface-4", "--fg", "--text", "--text-2", "--text-3",
  "--text-4", "--line", "--line-strong", "--line-focus", "--hover", "--press", "--selected", "--accent", "--accent-hover",
  "--accent-press", "--accent-ink", "--accent-text", "--accent-mark", "--accent-soft", "--accent-line", "--danger", "--danger-soft",
  "--warning", "--warning-soft", "--success", "--success-soft"];

function argb(v) {
  v = v.trim();
  let m = v.match(/^#([0-9a-f]{6})$/i);
  if (m) return (0xff000000 | parseInt(m[1], 16)) >>> 0;
  m = v.match(/^rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*(?:,\s*([\d.]+))?\s*\)$/);
  if (m) {
    const a = m[4] === undefined ? 255 : Math.round(parseFloat(m[4]) * 255);
    return ((a << 24) | (+m[1] << 16) | (+m[2] << 8) | +m[3]) >>> 0;
  }
  throw new Error("colour " + v);
}
const hex = (n) => "0x" + n.toString(16).toUpperCase().padStart(8, "0");
const themes = data.order.map((id) => data.themes.find((t) => t.id === id));
const rows = themes.map((t) => {
  const cols = ROLES.map((r) => {
    if (!(r in t.tokens)) throw new Error(t.id + " lacks " + r);
    return hex(argb(t.tokens[r]));
  });
  return `\t\tnew Palette("${t.id}", "${t.name}", ${t.scheme === "light"}, new int[] {${cols.join(", ")}})`;
});
const out = `package com.flintclient.client.ui.kit.ds;

/**
 * The seven themes' colour roles, generated from the themes' {@code tokens.json} ({@code tools/kit_icons/make_kit_tokens.mjs}: do
 * not edit). Order of {@link #ROLES}: the CSS names the app uses. Platform-free.
 */
final class DsPalettes {
	/** The roles, in the order of each palette's colours. */
	static final String[] ROLES = {${ROLES.map((r) => `"${r}"`).join(", ")}};

	record Palette(String id, String name, boolean light, int[] argb) {
	}

	static final Palette[] ALL = {
${rows.join(",\n")}
	};

	private DsPalettes() {
	}
}
`;
writeFileSync(path.join(root, "src", "client", "java", "com", "flintclient", "client", "ui", "kit", "ds", "DsPalettes.java"), out);
console.log("DsPalettes.java:", themes.map((t) => t.id).join(" "));
