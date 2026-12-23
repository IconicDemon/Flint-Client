/**
 * The Store sign-in code's eight boxes (`ABCD-1234`): what a box keeps from what was typed or pasted. Case, spaces and
 * dashes don't matter, and O, I and L (never in the Store's codes) read as the digits they look like, the same rule as
 * normalizeStoreCode (lib/storeSync.ts) and `normalize_code` in src-tauri/src/store/mod.rs. Pure, so it is tested.
 */
export const CODE_LENGTH = 8;
/** The Store's code alphabet (Crockford-like: no I, L, O, U). */
const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";

/** The code characters in some text, in order, at most eight. */
export function codeChars(input: string): string[] {
  const out: string[] = [];
  for (const raw of input.toUpperCase()) {
    const c = raw === "O" ? "0" : raw === "I" || raw === "L" ? "1" : raw;
    if (ALPHABET.includes(c)) out.push(c);
    if (out.length === CODE_LENGTH) break;
  }
  return out;
}

/**
 * The boxes after typing or pasting `input` into box `index`: a whole code (8 characters) always fills every box from the
 * first; anything shorter fills from `index` on. `focus` is the box to go to next (the last one once all are full).
 */
export function fillCode(boxes: readonly string[], index: number, input: string): { boxes: string[]; focus: number } {
  const chars = codeChars(input);
  const next = Array.from({ length: CODE_LENGTH }, (_, i) => boxes[i] ?? "");
  if (!chars.length) return { boxes: next, focus: index };
  const from = chars.length === CODE_LENGTH ? 0 : index;
  chars.slice(0, CODE_LENGTH - from).forEach((c, i) => (next[from + i] = c));
  return { boxes: next, focus: Math.min(from + chars.length, CODE_LENGTH - 1) };
}

/** The code as the Store writes it, once every box is filled; null before. */
export function codeOf(boxes: readonly string[]): string | null {
  const chars = boxes.join("");
  return chars.length === CODE_LENGTH ? `${chars.slice(0, 4)}-${chars.slice(4)}` : null;
}

/** "9:12": what is left of the code's 10 minutes, from when the code was asked for. */
export function expiresText(msLeft: number): string {
  const s = Math.max(0, Math.ceil(msLeft / 1000));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
}

/** A Store sign-in code lives 10 minutes (the Store's rule, see src-tauri/src/store/mod.rs). */
export const CODE_LIFETIME_MS = 10 * 60_000;
