import assert from "node:assert/strict";
import { test } from "node:test";
import { readHome, readItem } from "./storeApi.ts";

const item = (extra: Record<string, unknown>) => readItem({ cosmetic_id: "c1", name: "Frost Cape", kind: "cape", seasonal: true, season_label: "Winter 2026", ...extra })!;

test("an item's season label and Seasonal badge end with season_until; the item stays", () => {
  const past = item({ season_until: "2020-01-02T00:00:00Z", limited_edition: true });
  assert.equal(past.seasonal, false);
  assert.equal(past.seasonLabel, null);
  assert.equal(past.name, "Frost Cape");
  assert.equal(past.limitedEdition, true);
  const future = item({ season_until: "2099-01-02T00:00:00Z" });
  assert.equal(future.seasonal, true);
  assert.equal(future.seasonLabel, "Winter 2026");
  assert.equal(item({ seasonal: false, season_label: null }).seasonal, false);
});

test("a season's Store collections and banners end with it; the rest stay", () => {
  const home = readHome({
    collections: [
      { slug: "winter-event", title: "Winter Event", ends_at: "2020-01-02T00:00:00Z", ids: ["c1"] },
      { slug: "creators", title: "Creator picks", ids: ["c1"] },
    ],
    banners: [
      { id: "b1", title: "The Winter Event is here", image_url: "https://cdn.example/w.png", collection: "winter-event", season_until: "2099-01-01T00:00:00Z" },
      { id: "b2", title: "Snowy capes", image_url: "https://cdn.example/s.png", collection: "winter-event" },
      { id: "b3", title: "New from creators", image_url: "https://cdn.example/c.png", collection: "creators" },
      { id: "b4", title: "Holiday sale", image_url: "https://cdn.example/h.png", season_until: "2020-01-01T00:00:00Z" },
    ],
    featured: ["c1"],
  });
  assert.deepEqual(home.collections.map((c) => c.slug), ["creators"]);
  assert.deepEqual(home.banners.map((b) => b.id), ["b3"], "a banner of an ended collection, or past its own end, goes");
  assert.deepEqual(home.featured, ["c1"]);
});
