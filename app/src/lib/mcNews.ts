/*
 * The News page's data (features/news/NewsPage.tsx, 1.0.9): Minecraft's Java news and patch notes as Rust checked them
 * (src-tauri/src/mcnews.rs, from Mojang's launcher content feed), and Flint's own releases. Pure helpers, tested.
 */

/** A Java Edition news article (`mc_news`): `url` only on minecraft.net, `image` only on Mojang's content host. */
export type McArticle = { id: string; title: string; date: string; category: string; tag: string; text: string; image: string | null; url: string | null };

/** Sent by the launcher after it reads the feeds again (shortly after start, then every 30 minutes): the page reloads quietly. */
export const MC_NEWS_UPDATED = "mc-news-updated";

/**
 * Where an article belongs, short, for the line over its title: "Minecraft: Java Edition" reads "Java Edition"; Mojang's
 * cross-edition drops (filed as "Minecraft for Windows" but listed for Java too) read "Minecraft".
 */
export function articleSource(category: string): string {
  if (/^minecraft for windows$/i.test(category.trim())) return "Minecraft";
  return category.replace(/^Minecraft:\s*/i, "").trim();
}

/** A patch note in the list (`mc_patch_notes`). */
export type McPatchNote = { id: string; title: string; version: string; type: "release" | "snapshot"; date: string; summary: string; image: string | null };
/** A patch note's text as plain blocks (`mc_patch_note`): headings, sub-headings, paragraphs, list items. */
export type McBlock = { t: "h" | "s" | "p"; text: string } | { t: "li"; text: string; depth: number };
export type McPatchNoteBody = { id: string; title: string; version: string; date: string | null; image: string | null; blocks: McBlock[]; offline: boolean };
/** A feed's answer: `offline` when it is the copy Flint saved the last time. `fetchedAt` in seconds. */
export type McFeed<T> = { entries: T[]; fetchedAt: number | null; offline: boolean };

/** A feed as the page holds it. */
export type FeedLoad<T> = { state: "loading" } | { state: "error"; message: string } | { state: "ready"; feed: McFeed<T> };
export type FeedResult<T> = { ok: true; feed: McFeed<T> } | { ok: false; message: string };

/**
 * A read's answer applied to what the page shows. A new answer replaces it, except an older saved copy over newer live
 * news. A failed read shows an error only when it was the page's first read and nothing is shown; a quiet reload that
 * fails never changes the page (review v5, P2-6).
 */
export function afterReload<T>(shown: FeedLoad<T>, next: FeedResult<T>, first = false): FeedLoad<T> {
  if (next.ok) {
    const older = shown.state === "ready" && !shown.feed.offline && next.feed.offline && (next.feed.fetchedAt ?? 0) < (shown.feed.fetchedAt ?? 0);
    return older ? shown : { state: "ready", feed: next.feed };
  }
  return first && shown.state !== "ready" ? { state: "error", message: next.message } : shown;
}

/** How many grid columns of at least `min` px fit `width` with `gap` between them (at least one). */
export function columnsFor(width: number, min: number, gap: number): number {
  return Math.max(1, Math.floor((width + gap) / (min + gap)));
}

/** How many cards to show under the lead so every row is full (review v5, P2-10): all of them when there aren't a row's worth. */
export function fullRows(count: number, columns: number): number {
  return count < columns ? count : count - (count % columns);
}

/** The widest a picture of `native` pixels may be drawn, in CSS px, so it is never upscaled on this screen (review v5, P1-4). */
export function nativeWidth(native: number, dpr: number): number {
  return Math.floor(native / Math.max(1, dpr));
}

/** Summary lines that fit beside the lead's picture: the picture's height less the card's other lines, at least two. */
export function leadLines(pictureHeight: number, otherHeight: number, lineHeight: number): number {
  return Math.max(2, Math.floor((pictureHeight - otherHeight) / Math.max(1, lineHeight)));
}

/** A feed date (`2026-12-17` or a full ISO time) as a Date; a bare day is that day where the player is, at noon. */
export function feedDay(date: string): Date {
  return new Date(date.length === 10 ? `${date}T12:00:00` : date);
}

export type PatchFilter = "all" | "release" | "snapshot";

export function filterNotes(notes: readonly McPatchNote[], filter: PatchFilter): McPatchNote[] {
  return filter === "all" ? [...notes] : notes.filter((n) => n.type === filter);
}

/**
 * A patch note's blocks grouped for reading: each heading starts a section, and list items in a row become one list
 * (with their depth kept). Text before the first heading is the intro.
 */
export type NoteSection = { heading: string | null; parts: ({ kind: "p" | "s"; text: string } | { kind: "list"; items: { text: string; depth: number }[] })[] };

export function noteSections(blocks: readonly McBlock[]): NoteSection[] {
  const sections: NoteSection[] = [{ heading: null, parts: [] }];
  for (const b of blocks) {
    const current = sections[sections.length - 1];
    if (b.t === "h") {
      sections.push({ heading: b.text, parts: [] });
    } else if (b.t === "li") {
      const last = current.parts[current.parts.length - 1];
      if (last && last.kind === "list") last.items.push({ text: b.text, depth: b.depth });
      else current.parts.push({ kind: "list", items: [{ text: b.text, depth: b.depth }] });
    } else {
      current.parts.push({ kind: b.t, text: b.text });
    }
  }
  return sections.filter((s) => s.heading !== null || s.parts.length > 0);
}
