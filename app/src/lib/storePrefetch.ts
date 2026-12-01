/*
 * The Store page's data and first pictures, fetched while the launcher is idle after start-up (Shell.tsx), so the page
 * opens with its cards and their capes already there: the answers go to the caches the page reads (useStoreData.ts), the
 * pictures to the kept copies its picture calls read (lib/artKept.ts). Loaded on demand so the start-up bundle doesn't grow.
 */
import type { StoreItem } from "./storeSync";

/** Capes first (the page opens on them), then the rest in the Store's order; only items with a picture of their own. */
const firstPictures = (items: StoreItem[], count: number) =>
  [...items.filter((i) => i.kind === "cape"), ...items.filter((i) => i.kind !== "cape")].filter((i) => i.asset && i.asset.hasTexture !== false).slice(0, count);

export async function prefetchStore(uuid: string): Promise<void> {
  const [{ preloadStore, lastViews, storeInfo, storeInventoryQuiet }, { api }, { viewFor }, { cached }] = await Promise.all([
    import("../features/wardrobe/useStoreData"),
    import("./api"),
    import("./storeSync"),
    import("./storeCache"),
  ]);
  const quiet = (picture: Promise<unknown>) => void picture.catch(() => {});
  const shop = preloadStore();
  void storeInfo().catch(() => {});
  // What the last run showed: its pictures come from this computer's kept copies.
  for (const item of firstPictures(lastViews.get(uuid)?.inventory?.owned ?? [], 24)) quiet(api.storeAsset(uuid, item.cosmeticId));
  const view = viewFor(uuid, await storeInventoryQuiet(uuid).catch(() => null));
  if (view && !lastViews.ofThisRun(uuid)) lastViews.set(uuid, view);
  for (const item of firstPictures(view?.inventory?.owned ?? [], 24)) quiet(api.storeAsset(uuid, item.cosmeticId));
  await shop;
  for (const item of firstPictures(cached<{ items: StoreItem[] }>("store:shop")?.items ?? [], 12)) quiet(api.storeShopAsset(item.cosmeticId));
}
