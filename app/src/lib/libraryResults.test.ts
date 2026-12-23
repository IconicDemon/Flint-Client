import assert from "node:assert/strict";
import { test } from "node:test";
import { prefetchLibrary, ResultsCache, resultsKey, searchParams } from "./libraryResults.ts";
import type { LibraryResults, LibrarySearchParams } from "./api.ts";

const page = (total: number, unavailable?: string) => ({ hits: [], total, offset: 0, unavailable }) as unknown as LibraryResults;
const profile = { gameVersion: "26.3", loader: "fabric" };

test("a profile narrows every kind but modpacks, which are Fabric packs", () => {
  assert.deepEqual(searchParams("mod", profile, "", "relevance", 0, []), { kind: "mod", query: "", index: "relevance", offset: 0, limit: 20, gameVersion: "26.3", loader: "fabric", categories: [] });
  const pack = searchParams("modpack", profile, "x", "downloads", 24, ["a"]);
  assert.equal(pack.gameVersion, null);
  assert.equal(pack.loader, "fabric");
  assert.equal(searchParams("shader", null, "", "relevance", 0, []).loader, null);
});

test("the key tells sites, tabs, searches, pages, page sizes and profiles apart", () => {
  const p = searchParams("mod", profile, "", "relevance", 0, []);
  const keys = new Set([
    resultsKey("modrinth", p),
    resultsKey("curseforge", p),
    resultsKey("modrinth", { ...p, kind: "shader" }),
    resultsKey("modrinth", { ...p, query: "sodium" }),
    resultsKey("modrinth", { ...p, offset: 24 }),
    resultsKey("modrinth", { ...p, gameVersion: "1.8.9" }),
    resultsKey("modrinth", { ...p, categories: ["optimization"] }),
    resultsKey("modrinth", { ...p, limit: 50 }),
  ]);
  assert.equal(keys.size, 8);
});

test("the cache keeps the most recently used pages and never a site's 'can't answer now'", () => {
  const cache = new ResultsCache(2);
  cache.remember("a", page(1));
  cache.remember("b", page(2));
  cache.remember("a", page(3));
  cache.remember("c", page(4));
  assert.equal(cache.has("b"), false, "the least recently used went first");
  assert.equal(cache.get("a")?.total, 3);
  cache.remember("d", page(0, "offline"));
  assert.equal(cache.has("d"), false);
});

test("the Library's opening page is fetched ahead into the cache, once", async () => {
  const cache = new ResultsCache();
  const asked: LibrarySearchParams[] = [];
  const search = async (p: LibrarySearchParams) => {
    asked.push(p);
    return page(42);
  };
  await prefetchLibrary("modrinth", profile, search, cache);
  await prefetchLibrary("modrinth", profile, search, cache);
  assert.equal(asked.length, 1);
  assert.equal(cache.get(resultsKey("modrinth", searchParams("mod", profile, "", "relevance", 0, [])))?.total, 42);
  // A failed fetch leaves nothing behind: the page asks again when it opens.
  const empty = new ResultsCache();
  await prefetchLibrary("modrinth", profile, async () => Promise.reject(new Error("offline")), empty);
  assert.equal(empty.has(resultsKey("modrinth", searchParams("mod", profile, "", "relevance", 0, []))), false);
});
