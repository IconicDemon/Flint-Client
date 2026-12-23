/*
 * The Store 1.0.5 commands the Cosmetics/Store pages use (store_home, store_creators, store_creator, store_buy), read
 * defensively: camelCase or snake_case, missing fields defaulted, a command a build doesn't have yet answered as "none"
 * (no Creators, no featured banner) instead of breaking the page. Production may still send the OLD catalog shape: the
 * pages then simply have no creators, sales or banners.
 */
import { seasonTagLive } from "./season.ts";
import type { StoreBuyResult, StoreCreator, StoreCreatorPage, StoreShopItem } from "./storeSync.ts";

type Raw = Record<string, unknown>;
/** api.ts on first use, so the readers below load (and are unit-tested) without Tauri. */
const callCommand = async <T,>(command: string, args?: Record<string, unknown>): Promise<T> => (await import("./api.ts")).callCommand<T>(command, args);
const obj = (v: unknown): Raw => (v && typeof v === "object" && !Array.isArray(v) ? (v as Raw) : {});
const arr = (v: unknown): unknown[] => (Array.isArray(v) ? v : []);
const str = (v: unknown): string | null => (typeof v === "string" && v.trim() ? v : null);
const num = (v: unknown): number | null => (typeof v === "number" && Number.isFinite(v) ? v : typeof v === "string" && v.trim() && Number.isFinite(Number(v)) ? Number(v) : null);
const pick = (o: Raw, ...keys: string[]) => keys.map((k) => o[k]).find((v) => v !== undefined && v !== null);
const https = (v: unknown) => {
  const s = str(v);
  return s && /^https:\/\//i.test(s) ? s : s && /^data:image\//.test(s) ? s : null;
};

/** One catalog item in the launcher's shape, from either spelling. */
export function readItem(v: unknown): StoreShopItem | null {
  const o = obj(v);
  const cosmeticId = str(pick(o, "cosmeticId", "cosmetic_id", "id"));
  const name = str(o.name);
  const kind = str(o.kind);
  if (!cosmeticId || !name || !kind) return null;
  const seasonLabel = str(pick(o, "seasonLabel", "season_label"));
  // A season label ends with its season (season_until, else the player's winter dates for a winter one); the item stays.
  const seasonLive = seasonTagLive({ seasonLabel, seasonUntil: str(pick(o, "seasonUntil", "season_until")) });
  const c = obj(o.creator);
  const handle = str(c.handle);
  return {
    cosmeticId,
    slug: str(o.slug) ?? "",
    kind,
    slot: (str(o.slot) as StoreShopItem["slot"]) ?? null,
    name,
    priceCoins: num(pick(o, "priceCoins", "price_coins")),
    directPriceMinor: num(pick(o, "directPriceMinor", "direct_price_minor")),
    directCurrency: str(pick(o, "directCurrency", "direct_currency")),
    asset: (o.asset as StoreShopItem["asset"]) ?? null,
    description: str(o.description),
    creator: handle ? { handle, displayName: str(pick(c, "displayName", "display_name", "name")) ?? handle, avatarUrl: https(pick(c, "avatarUrl", "avatar_url")) } : null,
    releasedAt: str(pick(o, "releasedAt", "released_at")),
    listPriceCoins: num(pick(o, "listPriceCoins", "list_price_coins", "listPrice")),
    listDirectPriceMinor: num(pick(o, "listDirectPriceMinor", "list_direct_price_minor")),
    markdownPercent: num(pick(o, "markdownPercent", "markdown_percent")) ?? 0,
    animated: !!o.animated,
    hd: !!o.hd,
    limitedEdition: !!pick(o, "limitedEdition", "limited_edition", "limited"),
    seasonal: seasonLive && !!o.seasonal,
    seasonLabel: seasonLive ? seasonLabel : null,
    tags: arr(o.tags).filter((t): t is string => typeof t === "string").slice(0, 12),
    collections: arr(o.collections).filter((t): t is string => typeof t === "string").slice(0, 24),
  };
}

const items = (v: unknown) => arr(v).map(readItem).filter((i): i is StoreShopItem => !!i);

export function readCreator(v: unknown): StoreCreator | null {
  const o = obj(v);
  const handle = str(o.handle);
  if (!handle) return null;
  return {
    handle,
    displayName: str(pick(o, "displayName", "display_name", "name")) ?? handle,
    avatarUrl: https(pick(o, "avatarUrl", "avatar_url", "avatar")),
    bannerUrl: https(pick(o, "bannerUrl", "banner_url", "banner")),
    accent: str(o.accent),
    bio: str(o.bio),
    links: arr(o.links)
      .map((l) => ({ url: https(obj(l).url) ?? "", label: str(obj(l).label) ?? "" }))
      .filter((l) => l.url)
      .slice(0, 8),
    itemCount: num(pick(o, "itemCount", "item_count")) ?? 0,
    previewItems: items(pick(o, "previewItems", "preview_items")).slice(0, 10),
  };
}

/** The Store's creators; `available: false` when the Store (or this build) has none to show. */
export async function storeCreators(): Promise<{ available: boolean; creators: StoreCreator[] }> {
  try {
    const r = obj(await callCommand<unknown>("store_creators"));
    const creators = arr(r.creators).map(readCreator).filter((c): c is StoreCreator => !!c);
    return { available: r.available === undefined ? creators.length > 0 : !!r.available, creators };
  } catch {
    return { available: false, creators: [] };
  }
}

export async function storeCreator(handle: string): Promise<StoreCreatorPage> {
  const r = obj(await callCommand<unknown>("store_creator", { handle }));
  const creator = readCreator(r.creator);
  if (!creator) throw new Error("That creator's storefront isn't there any more.");
  const cosmetics = items(pick(r, "cosmetics", "items"));
  const known = new Set(cosmetics.map((c) => c.cosmeticId));
  const ids = (v: unknown) => arr(v).filter((id): id is string => typeof id === "string" && known.has(id));
  return {
    creator,
    cosmetics,
    featured: ids(r.featured),
    sections: arr(r.sections)
      .map((s) => ({ title: str(obj(s).title) ?? "", cosmeticIds: ids(pick(obj(s), "cosmeticIds", "cosmetic_ids", "ids")) }))
      .filter((s) => s.title && s.cosmeticIds.length),
  };
}

/** A Store collection: its slug, title, description and items. */
export type StoreCollection = { slug: string; title: string; description: string | null; ids: string[] };
/** A staff collection or banner that promotes a season ("Winter Event") ends with it: its season_until, else the player's winter dates. */
const promoLive = (o: Raw, title: string | null) => seasonTagLive({ seasonLabel: title, seasonUntil: str(pick(o, "seasonUntil", "season_until", "endsAt", "ends_at")) });
const readCollections = (v: unknown): StoreCollection[] =>
  arr(v)
    .filter((c) => promoLive(obj(c), str(obj(c).title)))
    .map((c) => {
      const o = obj(c);
      return { slug: str(o.slug) ?? "", title: str(o.title) ?? "", description: str(o.description), ids: arr(o.ids).filter((id): id is string => typeof id === "string") };
    })
    .filter((c) => c.slug && c.title);

/** `store_shop`: a list of items (older builds) or `{items, collections}`. */
export function readShop(raw: unknown): { items: StoreShopItem[]; collections: StoreCollection[] } {
  if (Array.isArray(raw)) return { items: items(raw), collections: [] };
  const o = obj(raw);
  return { items: items(o.items), collections: readCollections(o.collections) };
}

/** Store Home: rotating banners (title, 16:9 picture, what they open), featured ids and collections. */
export type StoreBanner = { id: string; title: string; alt: string; imageUrl: string | null; collection: string | null; cosmeticId: string | null; linkUrl: string | null; handle: string | null };
export type StoreHome = { banners: StoreBanner[]; featured: string[]; collections: StoreCollection[]; rotateMs: number };
export async function storeHome(): Promise<StoreHome> {
  try {
    const r = obj(await callCommand<unknown>("store_home"));
    return readHome(r);
  } catch {
    return { banners: [], featured: [], collections: [], rotateMs: 8000 };
  }
}

/** store_home's answer, checked; a season's banners and collections go with the season (the items stay in the Store). */
export function readHome(r: Raw): StoreHome {
  const ended = new Set(
    arr(r.collections)
      .map(obj)
      .filter((c) => !promoLive(c, str(c.title)))
      .map((c) => str(c.slug))
      .filter((slug): slug is string => !!slug),
  );
  const bannerLive = (o: Raw) => promoLive(o, [str(o.title), str(o.alt)].filter(Boolean).join(" ") || null) && !ended.has(str(o.collection) ?? "");
  return {
    banners: arr(r.banners)
      .map(obj)
      .filter(bannerLive)
      .map((o, i) => ({
        id: str(o.id) ?? String(i),
        title: str(o.title) ?? "",
        alt: str(o.alt) ?? str(o.title) ?? "",
        imageUrl: https(pick(o, "imageUrl", "image_url", "artUrl", "art", "url")),
        collection: str(o.collection),
        cosmeticId: str(pick(o, "linkCosmeticId", "cosmeticId", "cosmetic_id")),
        linkUrl: https(pick(o, "linkUrl", "link_url")),
        handle: str(o.handle),
      }))
      .filter((b) => b.title || b.imageUrl),
    featured: arr(r.featured).filter((id): id is string => typeof id === "string"),
    collections: readCollections(r.collections),
    rotateMs: Math.max(3000, Math.min(60_000, num(pick(r, "rotateMs", "rotate_ms")) ?? 8000)),
  };
}

/**
 * Buys with Merit (`POST /api/v1/me/coins/buy/`). A refusal is an answer (`ok: false` + `error`), never a throw; a
 * thrown error (offline, a build without the command) reads as `offline`/`unavailable`.
 */
export async function storeBuy(uuid: string, cosmeticId: string, expectedPrice: number | null, idempotencyKey: string): Promise<StoreBuyResult> {
  try {
    const r = obj(await callCommand<unknown>("store_buy", { uuid, cosmeticId, expectedPrice, idempotencyKey }));
    const ok = r.ok === true;
    return {
      ok,
      replay: !!r.replay,
      orderId: str(pick(r, "orderId", "order_id")),
      balance: num(r.balance),
      priceCoins: num(pick(r, "priceCoins", "price_coins", "price")),
      error: ok ? null : (str(r.error) ?? "unavailable"),
    };
  } catch (e) {
    const text = String(e ?? "");
    return { ok: false, replay: false, orderId: null, balance: null, priceCoins: null, error: /offline|reach|network|connect/i.test(text) ? "offline" : /sign/i.test(text) ? "signed_out" : "unavailable" };
  }
}
