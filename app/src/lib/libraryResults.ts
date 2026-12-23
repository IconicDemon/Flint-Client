// The Library's search results for this run of the app. They outlive the page: every visit to Library mounts the page
// afresh, and without this a second visit waited for the network again behind placeholders (R13: 0.7–0.9 s when the
// backend's short cache had expired). The first page of the default view is fetched once the launcher has settled, so the
// first visit has it too. Kept apart from the page (no React, no api import) so it can be tested.
import type { LibraryKind, LibraryResults, LibrarySearchParams } from "./api";
import { unavailableOf, type ContentSource } from "./contentSource.ts";

/** Results per page of the Library unless the player picks another size (Settings: libraryPerPage). */
export const LIBRARY_PAGE = 20;
/** CurseForge returns at most 50 results per page. */
export const CURSEFORGE_MAX_PAGE = 50;
/** How many result pages are kept (the least recently used go first). */
const KEPT = 60;

type ProfileLike = { gameVersion: string; loader: string } | null;

/** What a search asks for: a profile's version and loader narrow every kind but modpacks (Fabric packs then). */
export function searchParams(kind: LibraryKind, profile: ProfileLike, query: string, index: LibrarySearchParams["index"], offset: number, categories: string[], limit: number = LIBRARY_PAGE): LibrarySearchParams {
  return {
    kind,
    query,
    index,
    offset,
    limit,
    gameVersion: profile && kind !== "modpack" ? profile.gameVersion : null,
    loader: profile && kind !== "modpack" ? profile.loader : kind === "modpack" ? "fabric" : null,
    categories,
  };
}

export function resultsKey(source: ContentSource, p: LibrarySearchParams): string {
  return [source, p.kind, p.query, p.index, p.offset, p.limit, p.categories.join(","), p.gameVersion ?? "", p.loader ?? ""].join("|");
}

export class ResultsCache {
  private readonly pages = new Map<string, LibraryResults>();
  /** Sites and profiles whose other tabs were already loaded ahead. */
  readonly warmed = new Set<string>();
  private readonly kept: number;
  constructor(kept = KEPT) {
    this.kept = kept;
  }

  get(key: string): LibraryResults | undefined {
    return this.pages.get(key);
  }

  has(key: string): boolean {
    return this.pages.has(key);
  }

  /** Keeps an answer, unless it's the site saying it can't answer now (offline, busy...): that's asked again next time. */
  remember(key: string, results: LibraryResults) {
    if (unavailableOf(results)) return;
    this.pages.delete(key);
    this.pages.set(key, results);
    if (this.pages.size > this.kept) this.pages.delete(this.pages.keys().next().value!);
  }
}

export const libraryResults = new ResultsCache();

let ahead: Promise<unknown> | null = null;

/**
 * The first page of the Library as it opens (Mods, no search, by relevance, for `profile`), fetched into the cache ahead of
 * the first visit. Once per run; a failure is simply not kept (the page asks again when it opens).
 */
export function prefetchLibrary(source: ContentSource, profile: ProfileLike, search: (p: LibrarySearchParams) => Promise<LibraryResults>, cache = libraryResults) {
  const params = searchParams("mod", profile, "", "relevance", 0, []);
  const key = resultsKey(source, params);
  if (cache.has(key) || (ahead && cache === libraryResults)) return ahead ?? Promise.resolve();
  const run = search(params)
    .then((r) => cache.remember(key, r))
    .catch(() => {});
  if (cache === libraryResults) ahead = run;
  return run;
}
