/*
 * The browser preview's News page and Quick Play (lib/devMock.ts): Mojang's real launcher content feed, read live from
 * the browser (the files allow any origin) and shaped as src-tauri/src/mcnews.rs shapes it, so the page shows real news
 * and patch notes. `?news=offline` answers like a computer with no internet and a saved copy.
 */
import type { McArticle, McBlock, McFeed, McPatchNote, McPatchNoteBody } from "./mcNews";

const BASE = "https://launchercontent.mojang.com";

const text = (v: unknown, max: number): string | null => (typeof v === "string" && v.trim() && v.length <= max ? v.trim() : null);
const image = (v: unknown): string | null => {
  const url = (v as { url?: unknown } | null)?.url;
  return typeof url === "string" && url.startsWith("/v2/images/") && !url.includes("..") ? BASE + url : null;
};
const day = (v: unknown): string | null => (typeof v === "string" && /^\d{4}-\d{2}-\d{2}/.test(v) ? v : null);

async function json(url: string): Promise<Record<string, unknown>> {
  const r = await fetch(url);
  if (!r.ok) throw `Minecraft news: ${r.status}`;
  return r.json();
}

function newest<T extends { id: string; date: string }>(list: T[], max: number): T[] {
  const seen = new Set<string>();
  return list
    .sort((a, b) => b.date.localeCompare(a.date))
    .filter((e) => !seen.has(e.id) && !!seen.add(e.id))
    .slice(0, max);
}

const offline = (params: URLSearchParams) => params.get("news") === "offline";

export async function mockMcNews(params: URLSearchParams): Promise<McFeed<McArticle>> {
  // `?news=loading`: the feed never answers, so the page shows its loading shape.
  if (params.get("news") === "loading") return new Promise(() => {});
  const feed = await json(`${BASE}/v2/news.json`);
  const entries = ((feed.entries as Record<string, unknown>[]) ?? [])
    // As mcnews.rs: Java's list, spin-offs (Dungeons, Legends, Education) left out.
    .filter((e) => Array.isArray(e.newsType) && e.newsType.includes("Java") && !/dungeons|legends|education|earth|story mode/i.test(String(e.category ?? "")))
    .flatMap((e): McArticle[] => {
      const id = text(e.id, 100);
      const title = text(e.title, 140);
      const date = day(e.date);
      if (!id || !title || !date) return [];
      const link = typeof e.readMoreLink === "string" && /^https:\/\/(www\.)?minecraft\.net\//.test(e.readMoreLink) ? e.readMoreLink : null;
      return [{ id, title, date, category: text(e.category, 60) ?? "", tag: text(e.tag, 40) ?? "", text: text(e.text, 800) ?? "", image: image(e.newsPageImage) ?? image(e.playPageImage), url: link }];
    });
  return { entries: newest(entries, 30), fetchedAt: Math.floor(Date.now() / 1000) - (offline(params) ? 7200 : 0), offline: offline(params) };
}

export async function mockMcPatchNotes(params: URLSearchParams): Promise<McFeed<McPatchNote>> {
  const feed = await json(`${BASE}/v2/javaPatchNotes.json`);
  const entries = ((feed.entries as Record<string, unknown>[]) ?? []).flatMap((e): McPatchNote[] => {
    const id = text(e.id, 64);
    const title = text(e.title, 140);
    const version = text(e.version, 40);
    const date = day(e.date);
    if (!id || !title || !version || !date || (e.type !== "release" && e.type !== "snapshot")) return [];
    return [{ id, title, version, type: e.type, date, summary: text(e.shortText, 1200) ?? "", image: image(e.image) }];
  });
  return { entries: newest(entries, 80), fetchedAt: Math.floor(Date.now() / 1000) - (offline(params) ? 7200 : 0), offline: offline(params) };
}

/** A note's HTML as plain blocks, as mcnews.rs `note_blocks` makes them. */
function blocks(html: string): McBlock[] {
  const doc = new DOMParser().parseFromString(html, "text/html");
  const out: McBlock[] = [];
  const clean = (s: string | null) => (s ?? "").replace(/\s+/g, " ").trim();
  doc.body.querySelectorAll("h1, h2, h3, h4, h5, p, li").forEach((el) => {
    const tag = el.tagName.toLowerCase();
    if (tag === "li") {
      // A list item's own text, without its nested list.
      const copy = el.cloneNode(true) as HTMLElement;
      copy.querySelectorAll("ul, ol").forEach((n) => n.remove());
      const t = clean(copy.textContent);
      let depth = -1;
      for (let p: Element | null = el.parentElement; p; p = p.parentElement) if (p.tagName === "UL" || p.tagName === "OL") depth++;
      if (t) out.push({ t: "li", text: t, depth: Math.max(0, depth) });
      return;
    }
    if (el.closest("li")) return;
    const t = clean(el.textContent);
    if (t) out.push({ t: tag === "p" ? "p" : tag === "h1" || tag === "h2" ? "h" : "s", text: t });
  });
  return out;
}

export async function mockMcPatchNote(id: string): Promise<McPatchNoteBody> {
  const note = await json(`${BASE}/v2/javaPatchNotes/${encodeURIComponent(id)}.json`);
  return { id, title: text(note.title, 140) ?? "", version: text(note.version, 40) ?? "", date: day(note.date), image: image(note.image), blocks: blocks(String(note.body ?? "")), offline: false };
}
