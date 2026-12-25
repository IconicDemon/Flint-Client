import assert from "node:assert/strict";
import { test } from "node:test";
import { balanceAfter, buyOutcome, creatorLink, dailyStrip, giftItemLink, gridColumns, isNew, newIdempotencyKey, notOwned, ownedListed, priceLine, shopList, shownCollections } from "./cosmeticsShop.ts";
import type { StoreItem } from "./storeSync.ts";

const NOW = Date.parse("2026-11-14T18:00:00Z");
const item = (n: number, extra: Partial<StoreItem> = {}): StoreItem => ({
  cosmeticId: `00000000-0000-4000-8000-${String(n).padStart(12, "0")}`,
  slug: `item-${n}`,
  kind: "cape",
  name: `Item ${n}`,
  test: false,
  gift: false,
  listed: true,
  shop: true,
  ...extra,
});

test("an old-shape catalog item has no sale, no creator and isn't new", () => {
  const old = item(1, { priceCoins: 600, directPriceMinor: 499, directCurrency: "USD" });
  assert.equal(isNew(old, NOW), false);
  const p = priceLine(old, "en-US");
  assert.deepEqual(p, { money: "$4.99", listMoney: null, merit: 600, listMerit: null, markdown: 0 });
  assert.deepEqual(shownCollections([old], NOW), ["all"]);
});

test("a sale strikes the list prices and shows the markdown", () => {
  const p = priceLine(item(2, { priceCoins: 800, listPriceCoins: 1000, directPriceMinor: 400, listDirectPriceMinor: 500, directCurrency: "USD", markdownPercent: 20 }), "en-US");
  assert.deepEqual(p, { money: "$4.00", listMoney: "$5.00", merit: 800, listMerit: 1000, markdown: 20 });
  // A card-only item has no Merit price (no "Buy with Merit").
  assert.equal(priceLine(item(3, { priceCoins: null, directPriceMinor: 299, directCurrency: "EUR" }), "en-US").merit, null);
});

test("kind lists show only what isn't owned, once", () => {
  const a = item(1), b = item(2), c = item(3);
  assert.deepEqual(notOwned([a, b, b, c], [b]).map((i) => i.slug), ["item-1", "item-3"]);
});

test("a Store kind keeps what the account owns of it, once, after what is for sale", () => {
  // The owner's 1.9.1 report: the only pet and wings for sale were owned, and the Store showed only Capes.
  const cape = item(1), pet = item(2, { kind: "pet" }), wings = item(3, { kind: "wings" }), unlisted = item(4, { kind: "pet" });
  const listed = [cape, pet, pet, wings];
  const owned = [pet, wings, unlisted];
  assert.deepEqual(ownedListed(listed, owned).map((i) => i.slug), ["item-2", "item-3"]);
  const all = [...notOwned(listed, owned), ...ownedListed(listed, owned)];
  assert.deepEqual([...new Set(all.map((i) => i.kind))], ["cape", "pet", "wings"]);
});

test("collections, search and sorts", () => {
  const list = [
    item(1, { name: "Frost Cape", priceCoins: 600, releasedAt: "2026-11-10T00:00:00Z", creator: { handle: "kestrel", displayName: "Kestrel" } }),
    item(2, { name: "Sun Crown", kind: "headwear", priceCoins: 450, releasedAt: "2026-09-01T00:00:00Z" }),
    item(3, { name: "Ember Cape", priceCoins: 1200, markdownPercent: 10, listPriceCoins: 1400, releasedAt: "2026-10-01T00:00:00Z", animated: true }),
  ];
  const all = { category: null, query: "", collection: "all" as const, sort: "newest" as const, now: NOW };
  assert.deepEqual(shopList(list, all).map((i) => i.cosmeticId.slice(-1)), ["1", "3", "2"]);
  assert.deepEqual(shopList(list, { ...all, category: "capes" }).map((i) => i.name), ["Frost Cape", "Ember Cape"]);
  assert.deepEqual(shopList(list, { ...all, sort: "priceLow" }).map((i) => i.name), ["Sun Crown", "Frost Cape", "Ember Cape"]);
  assert.deepEqual(shopList(list, { ...all, sort: "priceHigh" }).map((i) => i.name), ["Ember Cape", "Frost Cape", "Sun Crown"]);
  assert.deepEqual(shopList(list, { ...all, collection: "new" }).map((i) => i.name), ["Frost Cape"]);
  assert.deepEqual(shopList(list, { ...all, collection: "sale" }).map((i) => i.name), ["Ember Cape"]);
  assert.deepEqual(shopList(list, { ...all, collection: "creators" }).map((i) => i.name), ["Frost Cape"]);
  assert.deepEqual(shopList(list, { ...all, query: "kestrel" }).map((i) => i.name), ["Frost Cape"]);
  assert.deepEqual(shownCollections(list, NOW), ["all", "new", "sale", "animated", "creators", "flint"]);
});

test("every Merit purchase answer has its state", () => {
  assert.deepEqual(buyOutcome({ ok: true, replay: false, balance: 425 }), { state: "done", balance: 425, replay: false });
  assert.deepEqual(buyOutcome({ ok: false, error: "insufficient_coins", balance: 100 }), { state: "short", balance: 100 });
  assert.deepEqual(buyOutcome({ ok: false, error: "price_changed", priceCoins: 700 }), { state: "priceChanged", price: 700 });
  assert.deepEqual(buyOutcome({ ok: false, error: "already_owned" }), { state: "owned" });
  assert.deepEqual(buyOutcome({ ok: false, error: "not_for_sale" }), { state: "notForSale" });
  assert.deepEqual(buyOutcome({ ok: false, error: "signed_out" }), { state: "signIn" });
  assert.deepEqual(buyOutcome({ ok: false, error: "offline" }), { state: "retry", message: "cosm.buy.offline" });
  assert.deepEqual(buyOutcome({ ok: false, error: "unavailable" }), { state: "retry", message: "cosm.buy.busy" });
  assert.equal(balanceAfter(2040, 1615), 425);
  assert.equal(balanceAfter(null, 1615), null);
  const key = newIdempotencyKey(() => "123e4567-e89b-12d3-a456-426614174000");
  assert.match(key, /^[A-Za-z0-9_-]{8,128}$/);
});

test("gift and creator links", () => {
  const s = "https://store.flintclient.com/";
  assert.equal(giftItemLink(s, "frost-cape", "069A79F4-44E9-4726-A5BE-FCA90E38AAF5"), "https://store.flintclient.com/cosmetics/frost-cape/?for=gift&to=069a79f444e94726a5befca90e38aaf5");
  assert.equal(giftItemLink(s, "frost-cape"), "https://store.flintclient.com/cosmetics/frost-cape/");
  assert.equal(giftItemLink(s, "../x"), "https://store.flintclient.com/cart/?for=gift");
  assert.equal(creatorLink(s, "kestrel"), "https://store.flintclient.com/creators/kestrel/");
  assert.equal(creatorLink(s, "a/b"), "https://store.flintclient.com/");
});

test("the daily check-in strip counts days in a row", () => {
  const now = new Date(2026, 10, 14, 18);
  const at = (d: number) => new Date(2026, 10, d, 9).toISOString();
  const ledger = [12, 13, 14].map((d) => ({ delta: 10, balanceAfter: null, reason: "daily_reward", createdAt: at(d) }));
  ledger.push({ delta: 500, balanceAfter: null, reason: "purchase", createdAt: at(11) });
  const s = dailyStrip(ledger, now);
  assert.deepEqual(s, { days: [false, false, false, false, true, true, true], streak: 3, today: true, todayAmount: 10 });
  const y = dailyStrip(ledger.slice(0, 2), now);
  assert.equal(y.today, false);
  assert.equal(y.streak, 2, "yesterday's streak still counts until today is missed");
  assert.equal(dailyStrip(null, now).streak, 0);
});

test("grids show four tiles a row from the default window up, fewer only when tight, never one", () => {
  // Cosmetics beside YOUR PLAYER (~984 px) and a Store page (~1516 px) at 1920×1080.
  assert.equal(gridColumns(984), 4);
  assert.equal(gridColumns(1516), 4);
  // The default window: Cosmetics beside the preview (~900 px) now reads a clean four, as the owner asked (round 7).
  assert.equal(gridColumns(910), 4);
  assert.equal(gridColumns(1102), 4);
  // Only a genuinely tight grid (about the minimum window) drops to three, then two; never one.
  assert.equal(gridColumns(700), 3);
  assert.equal(gridColumns(560), 3);
  assert.equal(gridColumns(480), 2);
  assert.equal(gridColumns(120), 2);
  // Very wide screens add columns — smaller tiles, never bigger.
  assert.equal(gridColumns(2100), 5);
  assert.equal(gridColumns(2600), 6);
});
