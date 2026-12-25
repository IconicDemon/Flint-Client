/**
 * Flint look (1.9.1 "New vs Old"): New UI or Old UI, part by part. The app's `look` setting holds one pick per part; the
 * game reads it once per launch as `ui.look` (src-tauri/src/perfcore.rs ui_look, the game's LookChoice), and the app's own
 * font face follows its Font part from the next start. A part missing, or set to anything else, is the New UI. The title
 * background has a third choice while the winter event runs, the winter background ("winter"); once the event is over a
 * saved "winter" counts as the New UI (the game drops it back to Flint Live too).
 */

/**
 * The parts, in the order Settings → Appearance → Flint look lists them: perfcore.rs LOOK_PARTS without "cosmetics" (the
 * in-game Cosmetics and Store stay New UI by the owner's choice, so the app never saves that part and the game gets "new").
 */
export const LOOK_PARTS = ["rshift", "title", "background", "pause", "font", "logo", "toasts"] as const;
export type LookPart = (typeof LOOK_PARTS)[number];
export type LookPick = "new" | "old";
/** A part's saved value: "winter" only ever for the title background. */
export type LookValue = LookPick | "winter";
export type Look = Record<LookPart, LookValue>;

/** Every part on one side: all New UI (the default) or all Old UI. */
export const lookAll = (pick: LookPick): Look => Object.fromEntries(LOOK_PARTS.map((p) => [p, pick])) as Look;

export const DEFAULT_LOOK: Look = lookAll("new");

/** The choices a part offers: New UI and Old UI, and for the title background Winter while the event runs. */
export const lookChoices = (part: LookPart, winter: boolean): LookValue[] => (part === "background" && winter ? ["new", "old", "winter"] : ["new", "old"]);

/** A saved `look` as the app keeps it: every part present, each "new" or "old" (or the background "winter"); else New UI. */
export function normalizeLook(raw: unknown): Look {
  const picks = raw && typeof raw === "object" && !Array.isArray(raw) ? (raw as Record<string, unknown>) : {};
  return Object.fromEntries(LOOK_PARTS.map((p) => [p, picks[p] === "old" ? "old" : p === "background" && picks[p] === "winter" ? "winter" : "new"])) as Look;
}

/** The look as it applies now: a saved winter background counts as the New UI outside the winter event. */
export const lookNow = (look: Look, winter: boolean): Look => (look.background === "winter" && !winter ? { ...look, background: "new" } : look);

export const sameLook = (a: Look, b: Look) => LOOK_PARTS.every((p) => a[p] === b[p]);

/** The row's summary: every part New UI, every part Old UI, or a mix. The winter background is part of the New UI. */
export function lookSummary(look: Look): "new" | "old" | "mixed" {
  const old = LOOK_PARTS.filter((p) => look[p] === "old").length;
  return old === 0 ? "new" : old === LOOK_PARTS.length ? "old" : "mixed";
}

/**
 * The face the app's text is set in (the root's data-font) for a Font setting and the look Flint started with: the Old UI
 * Font part puts Sora (1.0.8) where the New UI has Space Grotesk (1.0.9). Flint Default and Minecraft are the same in both.
 */
export function fontFace(font: string, look: Look): string {
  return font === "grotesk" && look.font === "old" ? "sora" : font;
}
