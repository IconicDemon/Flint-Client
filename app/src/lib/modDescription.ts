/*
 * A project's short description as Modrinth or CurseForge sends it, for the Library's cards, drawer, install plan and Flint
 * AI. Sentences that send players to another client or launcher ("Works best with …", "Best with …", "Made for …") are
 * dropped by their wording, never by a name: Flint names no other client, and keeps no list of them.
 */

/** A sentence that points somewhere else: "works best with", "best with", "made for". */
const POINTS_ELSEWHERE = /\b(?:works\s+)?best\s+with\b|\bmade\s+for\b/i;

/** Sentences end at ".", "!" or "?" followed by a space or the end ("1.21.1" stays one word). */
const SENTENCE_END = /(?<=[.!?])\s+/;

/** The description without the sentences that point elsewhere; "" when nothing is left. */
export function cleanDescription(text: string | null | undefined): string {
  if (!text) return "";
  return text
    .trim()
    .split(SENTENCE_END)
    .filter((sentence) => sentence && !POINTS_ELSEWHERE.test(sentence))
    .join(" ")
    .trim();
}
