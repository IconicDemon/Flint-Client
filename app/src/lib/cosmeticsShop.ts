/*
 * The Cosmetics page's shop rules (the launcher page, features/wardrobe/Wardrobe.tsx): what a kind's list
 * shows (only what the account doesn't own), the collection select, the sorts, the price line with a sale, the in-app
 * Merit purchase's outcome, gift links, and the daily check-in strip next to the Merit balance. Pure, so it is tested
 * (cosmeticsShop.test.ts) and the same on every Store shape: an older catalog without the 1.0.5 fields just has no sales,
 * no creators and nothing "new".
 */
import { categoryOf, type CategoryId } from "./cosmeticTypes.ts";
import type { MessageKey } from "./i18n.ts";
import { numberFormat } from "./intlCache.ts";
import type { StoreItem, StoreWallet } from "./storeSync.ts";

/** The collection select ("All collections"). */
/** A derived collection, or one of the Store's own (`col:<slug>`, from `collections`). */
export type Collection = "all" | "new" | "sale" | "animated" | "limited" | "seasonal" | "creators" | "flint" | `col:${string}`;
export const COLLECTIONS: { value: Collection; label: MessageKey }[] = [
  { value: "all", label: "cosm.collection.all" },
  { value: "new", label: "cosm.collection.new" },
  { value: "sale", label: "cosm.collection.sale" },
  { value: "animated", label: "cosm.collection.animated" },
  { value: "limited", label: "cosm.collection.limited" },
  { value: "seasonal", label: "cosm.collection.seasonal" },
  { value: "creators", label: "cosm.collection.creators" },
  { value: "flint", label: "cosm.collection.flint" },
];

export type ShopSort = "relevance" | "newest" | "priceLow" | "priceHigh" | "name";
export const SHOP_SORTS: { value: ShopSort; label: MessageKey }[] = [
  { value: "relevance", label: "cosm.sort.relevance" },
  { value: "newest", label: "store.inventory.sort.newest" },
  { value: "priceLow", label: "cosm.sort.priceLow" },
  { value: "priceHigh", label: "cosm.sort.priceHigh" },
  { value: "name", label: "store.inventory.sort.name" },
];

/** "NEW": released in the last 14 days. */
export const NEW_DAYS = 14;
export function isNew(item: Pick<StoreItem, "releasedAt">, now = Date.now()): boolean {
  const at = item.releasedAt ? Date.parse(item.releasedAt) : NaN;
  return Number.isFinite(at) && at <= now + 60_000 && now - at < NEW_DAYS * 86_400_000;
}

export const onSale = (item: Pick<StoreItem, "markdownPercent">) => (item.markdownPercent ?? 0) > 0;

function animated(item: StoreItem): boolean {
  return !!item.animated || !!item.asset?.animation;
}

export function inCollection(item: StoreItem, c: Collection, now = Date.now()): boolean {
  if (c.startsWith("col:")) return (item.collections ?? []).includes(c.slice(4));
  switch (c) {
    case "all":
      return true;
    case "new":
      return isNew(item, now);
    case "sale":
      return onSale(item);
    case "animated":
      return animated(item);
    case "limited":
      return !!item.limitedEdition;
    case "seasonal":
      return !!item.seasonal;
    case "creators":
      return !!item.creator;
    case "flint":
      return !item.creator;
    default:
      return true;
  }
}

/** The collections that have something in `items` (All always): the select never offers an empty list. */
export function shownCollections(items: readonly StoreItem[], now = Date.now()): Collection[] {
  return COLLECTIONS.map((c) => c.value as Collection).filter((c) => c === "all" || (items.some((i) => inCollection(i, c, now)) && (c !== "flint" || items.some((i) => i.creator))));
}

const words = (s: string) => s.toLocaleLowerCase().normalize("NFKD").replace(/[̀-ͯ]/g, "");

/** Name, creator, tags and season, any order of words. */
export function matches(item: StoreItem, query: string): boolean {
  const q = words(query.trim());
  if (!q) return true;
  const hay = words([item.name, item.creator?.displayName, item.creator?.handle, item.seasonLabel, ...(item.tags ?? [])].filter(Boolean).join(" "));
  return q.split(/\s+/).every((w) => hay.includes(w));
}

const priceOf = (i: StoreItem) => (typeof i.priceCoins === "number" ? i.priceCoins : typeof i.directPriceMinor === "number" ? i.directPriceMinor : Infinity);
const releasedOf = (i: StoreItem) => (i.releasedAt ? Date.parse(i.releasedAt) || 0 : 0);

/** A kind's shop list: the category's items (`category` null: every kind), in the collection, matching the search, sorted. */
export function shopList(items: readonly StoreItem[], o: { category: CategoryId | null; query: string; collection: Collection; sort: ShopSort; now?: number }): StoreItem[] {
  const now = o.now ?? Date.now();
  const out = items.filter((i) => (o.category === null || categoryOf(i) === o.category) && inCollection(i, o.collection, now) && matches(i, o.query));
  const byName = (a: StoreItem, b: StoreItem) => a.name.localeCompare(b.name);
  const sorts: Record<ShopSort, (a: StoreItem, b: StoreItem) => number> = {
    relevance: () => 0,
    newest: (a, b) => releasedOf(b) - releasedOf(a),
    priceLow: (a, b) => priceOf(a) - priceOf(b) || byName(a, b),
    priceHigh: (a, b) => (priceOf(b) === Infinity ? -1 : priceOf(a) === Infinity ? 1 : priceOf(b) - priceOf(a)) || byName(a, b),
    name: byName,
  };
  // Stable: "Relevance" is the Store's own order, and "Newest" keeps the Store's own order among items without a date.
  return out.map((item, at) => ({ item, at })).sort((a, b) => sorts[o.sort](a.item, b.item) || a.at - b.at).map((x) => x.item);
}

/**
 * What the account owns of what the Store lists, once each, in the Store's order: a Store kind page lists these after what is
 * for sale (their tiles say Owned, their page Equip), so a kind never leaves the Store once it is bought or earned (1.9.1).
 */
export function ownedListed(listed: readonly StoreItem[], owned: readonly StoreItem[]): StoreItem[] {
  const mine = new Set(owned.map((o) => o.cosmeticId));
  const seen = new Set<string>();
  return listed.filter((i) => mine.has(i.cosmeticId) && !seen.has(i.cosmeticId) && (seen.add(i.cosmeticId), true));
}

/** What the account doesn't own, once each (the catalog and the community rewards may both list an item). */
export function notOwned(listed: readonly StoreItem[], owned: readonly StoreItem[]): StoreItem[] {
  const seen = new Set(owned.map((o) => o.cosmeticId));
  return listed.filter((i) => (seen.has(i.cosmeticId) ? false : (seen.add(i.cosmeticId), true)));
}

// ---------- prices ----------

/** The amount in the player's language and the item's currency ("$5.94"); null without one. */
export function money(minor: number | null | undefined, currency: string | null | undefined, locale?: string): string | null {
  if (typeof minor !== "number" || !Number.isFinite(minor) || minor < 0 || !currency || !/^[A-Z]{3}$/.test(currency)) return null;
  try {
    const format = numberFormat(locale, { style: "currency", currency });
    // Minor units follow the currency (cents for USD, none for JPY), as the tiles' price (storeSync `moneyText`) reads them.
    return format.format(minor / 10 ** (format.resolvedOptions().maximumFractionDigits ?? 2));
  } catch {
    return `${(minor / 100).toFixed(2)} ${currency}`;
  }
}

export const grouped = (n: number, locale?: string) => numberFormat(locale).format(n);

/**
 * A not-owned item's price line: the money price, then Merit; on sale, each with its list price (to strike through) and
 * the markdown. `merit` is null for a card-only item (no "Buy with Merit"), `money` null for a Merit-only one.
 */
export type PriceLine = { money: string | null; listMoney: string | null; merit: number | null; listMerit: number | null; markdown: number };
export function priceLine(item: StoreItem, locale?: string): PriceLine {
  const markdown = onSale(item) ? Math.round(item.markdownPercent ?? 0) : 0;
  const merit = typeof item.priceCoins === "number" && item.priceCoins >= 0 ? item.priceCoins : null;
  const m = money(item.directPriceMinor, item.directCurrency, locale);
  const listMerit = markdown && typeof item.listPriceCoins === "number" && merit !== null && item.listPriceCoins > merit ? item.listPriceCoins : null;
  const listMoney =
    markdown && typeof item.listDirectPriceMinor === "number" && typeof item.directPriceMinor === "number" && item.listDirectPriceMinor > item.directPriceMinor
      ? money(item.listDirectPriceMinor, item.directCurrency, locale)
      : null;
  return { money: m, listMoney, merit, listMerit, markdown };
}

// ---------- the Merit purchase ----------

/** An idempotency key, made when the confirm dialog opens and kept for retries, so a double click never charges twice. */
export function newIdempotencyKey(random: () => string = () => crypto.randomUUID()): string {
  return `flint-${random()}`.replace(/[^A-Za-z0-9_-]/g, "").slice(0, 128);
}

/** The purchase dialog's state after an answer. */
export type BuyOutcome =
  | { state: "done"; balance: number | null; replay: boolean }
  | { state: "short"; balance: number | null }
  | { state: "priceChanged"; price: number | null }
  | { state: "owned" }
  | { state: "notForSale" }
  | { state: "signIn" }
  | { state: "retry"; message: MessageKey };

export function buyOutcome(r: { ok: boolean; replay?: boolean; balance?: number | null; priceCoins?: number | null; error?: string | null }): BuyOutcome {
  if (r.ok) return { state: "done", balance: r.balance ?? null, replay: !!r.replay };
  switch (r.error) {
    case "insufficient_coins":
      return { state: "short", balance: r.balance ?? null };
    case "price_changed":
      return { state: "priceChanged", price: r.priceCoins ?? null };
    case "already_owned":
      return { state: "owned" };
    case "not_for_sale":
    case "price_unset":
    case "not_found":
      return { state: "notForSale" };
    case "signed_out":
      return { state: "signIn" };
    case "offline":
      return { state: "retry", message: "cosm.buy.offline" };
    case "gift_requires_cart":
      return { state: "retry", message: "cosm.buy.giftInStore" };
    default:
      return { state: "retry", message: "cosm.buy.busy" };
  }
}

/** The balance after paying `price`, or null when either isn't known. */
export function balanceAfter(balance: number | null | undefined, price: number | null | undefined): number | null {
  return typeof balance === "number" && typeof price === "number" ? balance - price : null;
}

// ---------- links ----------

const base = (storeUrl: string) => storeUrl.replace(/\/+$/, "");
const goodSlug = (slug: string | null | undefined) => !!slug && /^[a-z0-9][a-z0-9-]{0,79}$/.test(slug);

/** "Gift to Player": the item's Store page set to gift it to a friend (`?for=gift&to=<uuid>`), or to anyone. */
export function giftItemLink(storeUrl: string, slug: string | null | undefined, to?: string | null): string {
  const page = goodSlug(slug) ? `${base(storeUrl)}/cosmetics/${slug}/` : `${base(storeUrl)}/cart/`;
  const uuid = to?.replace(/-/g, "").toLowerCase();
  return uuid && /^[0-9a-f]{32}$/.test(uuid) ? `${page}?for=gift&to=${uuid}` : goodSlug(slug) ? page : `${page}?for=gift`;
}

/** A creator's storefront on the Store website. */
export function creatorLink(storeUrl: string, handle: string): string {
  return /^[A-Za-z0-9_-]{1,40}$/.test(handle) ? `${base(storeUrl)}/creators/${handle}/` : `${base(storeUrl)}/`;
}

// ---------- daily check-ins ----------

/**
 * The daily check-in strip beside the Merit balance, from the Store wallet's history (`daily_reward` entries): this
 * week's seven days (oldest first; true where one was collected), the streak of days in a row up to today or yesterday,
 * and whether today's is collected. Days are the player's local days.
 */
export type DailyStrip = { days: boolean[]; streak: number; today: boolean; todayAmount: number | null };
export function dailyStrip(ledger: StoreWallet["ledger"] | null | undefined, now = new Date()): DailyStrip {
  const dayKey = (d: Date) => `${d.getFullYear()}-${d.getMonth()}-${d.getDate()}`;
  const got = new Map<string, number>();
  for (const e of ledger ?? []) {
    if (e.reason !== "daily_reward" || !e.createdAt) continue;
    const at = new Date(e.createdAt);
    if (Number.isNaN(at.getTime())) continue;
    got.set(dayKey(at), (got.get(dayKey(at)) ?? 0) + (e.delta ?? 0));
  }
  const back = (n: number) => new Date(now.getFullYear(), now.getMonth(), now.getDate() - n);
  const days = Array.from({ length: 7 }, (_, i) => got.has(dayKey(back(6 - i))));
  const today = got.has(dayKey(now));
  let streak = 0;
  for (let n = today ? 0 : 1; got.has(dayKey(back(n))) && n < 400; n++) streak++;
  return { days, streak, today, todayAmount: today ? (got.get(dayKey(now)) ?? null) : null };
}

/**
 * Tiles per row in a Cosmetics or Store grid `width` px wide (the owner round 7: "clean four-column, smaller tiles, not
 * oversized"). Four is the comfortable default from a narrow grid up: the Cosmetics grid reserves ~420px for YOUR PLAYER,
 * so at the default window its grid column is ~900px and must already read four; a Store page (full width) reaches four
 * sooner and only grows to five/six on very wide screens, where more columns mean smaller tiles, never bigger. Three then
 * two as the window narrows. One rule for both pages, so their tiles read as one family.
 */
export function gridColumns(width: number): number {
  return width >= 2240 ? 6 : width >= 1800 ? 5 : width >= 820 ? 4 : width >= 540 ? 3 : 2;
}
