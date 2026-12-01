import { useEffect, useState } from "react";
import { api } from "../../lib/api";
import { noteVersions } from "../../lib/artKept";
import { cached, hydrate, remember, revalidate, subscribe } from "../../lib/storeCache";
import { keep, keptViews, loadKept } from "../../lib/storeKept";
import { readShop, storeCreators, storeHome, type StoreCollection, type StoreHome } from "../../lib/storeApi";
import { shopItem, type StoreCreator, type StoreInfo, type StoreItem, type StoreView } from "../../lib/storeSync";

/*
 * The Store page's shared answers (the catalog for sale, Store Home, the creators), kept between visits: shown at once
 * from the last visit, asked again quietly, and only a changed answer re-renders. The page preloads them beside the
 * inventory, so a cold start shows one skeleton and then everything together.
 *
 * They are also kept across launcher runs (lib/storeKept.ts): after a restart the page shows the last run's answers at
 * once instead of the skeleton, and asks again as it would after 30 s. An empty answer (the Store couldn't be reached)
 * never replaces a kept one.
 */

export type Shop = { items: StoreItem[]; collections: StoreCollection[] };
export type Creators = { available: boolean; creators: StoreCreator[] };

const loaders = {
  shop: (): Promise<Shop> =>
    api.storeShop().then(
      (raw) => {
        const shop = readShop(raw);
        return { items: shop.items.map(shopItem), collections: shop.collections };
      },
      (): Shop => ({ items: [], collections: [] }),
    ),
  home: (): Promise<StoreHome> => storeHome(),
  creators: (): Promise<Creators> => storeCreators(),
};
type Name = keyof typeof loaders;
type Value<N extends Name> = Awaited<ReturnType<(typeof loaders)[N]>>;
const KEY = (name: Name) => `store:${name}`;
const NAMES = Object.keys(loaders) as Name[];

/** Whether an answer says something (an unreachable Store answers empty: the kept one stays). */
const worthKeeping = (name: Name, value: unknown) => {
  const v = value as Partial<Shop & Creators> | null | undefined;
  if (!v) return false;
  if (name === "shop") return (v.items?.length ?? 0) > 0;
  if (name === "creators") return !!v.available;
  const home = value as Partial<StoreHome>;
  return (home.banners?.length ?? 0) > 0 || (home.featured?.length ?? 0) > 0 || (home.collections?.length ?? 0) > 0;
};

const load =
  <N extends Name>(name: N) =>
  () =>
    (loaders[name]() as Promise<Value<N>>).then((value) => {
      if (name === "shop") noteVersions("shop", (value as Shop).items);
      if (worthKeeping(name, value)) keep(KEY(name), value);
      else {
        // An empty answer (the Store unreachable) leaves the answer already shown: returning it would replace the
        // catalog, Home and creators with nothing on screen too, not only on disk.
        const shown = cached<Value<N>>(KEY(name));
        if (shown !== undefined && worthKeeping(name, shown)) return shown;
      }
      return value;
    });

// The last run's answers, before anything asks.
for (const name of NAMES) hydrate(KEY(name), loadKept(KEY(name)));
// The pictures of what they list are kept per approved version (lib/artKept.ts).
noteVersions("shop", cached<Shop>(KEY("shop"))?.items);

/** The Store page's last inventory answer per account, kept across runs (the page shows it at once, then asks again). */
export const lastViews = keptViews<StoreView>("store:view", (uuid, view) => noteVersions(uuid, view.inventory?.owned));

/** Starts (or refreshes) every shared answer; resolves when each has one. */
export function preloadStore(): Promise<unknown> {
  return Promise.allSettled(NAMES.map((name) => revalidate<unknown>(KEY(name), load(name))));
}

/** Whether every shared answer is already kept (a warm visit: no skeleton). */
export const storeDataWarm = () => NAMES.every((name) => cached(KEY(name)) !== undefined);

/** One shared answer: the kept one at once (undefined on a cold start), then each changed answer. */
export function useStoreData<N extends Name>(name: N): Value<N> | undefined {
  const [value, setValue] = useState<Value<N> | undefined>(() => cached<Value<N>>(KEY(name)));
  useEffect(() => {
    const off = subscribe<Value<N>>(KEY(name), setValue);
    // An answer that came between the first render and now.
    const now = cached<Value<N>>(KEY(name));
    if (now !== undefined) setValue(now);
    void revalidate(KEY(name), load(name)).catch(() => {});
    return off;
  }, [name]);
  return value;
}

// ---------- the first two calls of a Store page visit ----------

/** One call at a time: the idle prefetch's and the page's own become one (cleared once it answers). */
function shared<T>(inFlight: Map<string, Promise<T>>, key: string, ask: () => Promise<T>): Promise<T> {
  const known = inFlight.get(key);
  if (known) return known;
  const call = ask();
  inFlight.set(key, call);
  const done = () => void inFlight.delete(key);
  call.then(done, done);
  return call;
}

const infoCalls = new Map<string, Promise<StoreInfo>>();
const INFO_KEY = "store:info";

/** The Store's connection facts kept from the last answer (this run's or an earlier run's), for the page's first frame. */
export const keptStoreInfo = (): StoreInfo | null => cached<StoreInfo>(INFO_KEY) ?? loadKept<StoreInfo>(INFO_KEY) ?? null;

/** `store_info`, shared between the idle prefetch and the page, and kept for the next first frame. */
export const storeInfo = (): Promise<StoreInfo> =>
  shared(infoCalls, INFO_KEY, () =>
    api.storeInfo().then((info) => {
      remember(INFO_KEY, info);
      keep(INFO_KEY, info);
      return info;
    }),
  );

const inventoryCalls = new Map<string, Promise<StoreView>>();

/** A quiet (non-interactive) `store_inventory` for `uuid`, shared between the idle prefetch and the page. */
export const storeInventoryQuiet = (uuid: string): Promise<StoreView> => shared(inventoryCalls, uuid, () => api.storeInventory(uuid, false));
