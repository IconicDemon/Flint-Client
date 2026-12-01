import { lazy, Suspense, useCallback, useEffect, useMemo, useState } from "react";
import type { Account, SavedSkin } from "../../lib/api";
import { NO_CAPE, type ShownCape } from "../../lib/capeSource";
import { FLINT_DISCORD_INVITE, cardAction, cardState, discordUnlock, rewardItem, type RewardCard } from "../../lib/community";
import { COLLECTIONS, SHOP_SORTS, gridColumns, grouped, notOwned, priceLine, shopList, shownCollections, type Collection, type ShopSort } from "../../lib/cosmeticsShop";
import { KIND_CATEGORIES, SLOT_LABELS, STORE_SLOTS, categoryById, categoryOf, kindOf, slotOf, type CategoryId, type KindCategoryId, type StoreSlot } from "../../lib/cosmeticTypes";
import { shortDate } from "../../lib/format";
import { useT } from "../../lib/i18n";
import { shownName } from "../../lib/storePage";
import { type StoreInventory, type StoreItem, type StoreWallet } from "../../lib/storeSync";
import { isEquipped, loadOutfits, outfitItems, saveOutfits, wheelOf, wornOutfit, type Outfit, type WheelEdit } from "../../lib/wardrobe";
import { Button, EmptyState, IconButton, Segmented, Spinner } from "../../ui/controls";
import { Icon, type IconName } from "../../ui/Icon";
import { Dropdown, Tooltip } from "../../ui/overlays";
import type { CommunityProps } from "../store/CommunityRewards";
import { useItemCape } from "../store/storeCape";
import type { Wearing } from "../store/wearing";
import { BadgesView } from "./Badges";
import { CreatorStorefront, CreatorsList } from "./Creators";
import { useStoreData, type Shop } from "./useStoreData";
import { EmoteWheel } from "./EmoteWheel";
import { ItemArt } from "./ItemArt";
import { OutfitsView } from "./Outfits";
import { BuyDialog, Byline, CosmeticTile, FactChips, GiftDialog, KindChip, MeritIcon, PriceTag, StoreTile } from "./ShopParts";
import { DailyCheckIn } from "./DailyCheckIn";
import { SkinChanger, SkinFront, useSkinLibrary } from "./SkinChanger";
import { useLoadoutModels } from "./useModels";
import { VirtualGrid } from "./WardrobeCard";

/**
 * The 3D stage, loaded when the Store or wardrobe first shows it: three.js (~520 KB of script) is no longer part of the
 * Store page itself, so the page opens at once; until the engine is in, the stage shows the skin in 2D where the character
 * stands (R13).
 */
const StorePreview = lazy(() => import("../store/StorePreview").then((m) => ({ default: m.StorePreview })));

/** The stage before the 3D engine is in: the same frame, the character drawn flat. */
function StageFallback({ skin, slim, label }: { skin: string | null; slim: boolean; label: string }) {
  return (
    <div className="store-stage store-stage-flat" role="img" aria-label={label}>
      <div className="store-stage-floor" aria-hidden />
      <div className="store-stage-canvas">
        <SkinFront src={skin} slim={slim} />
      </div>
    </div>
  );
}

type Props = {
  account: Account;
  /** The account's skin (data URL) and arm model. */
  skin: { dataUrl: string | null; model: "classic" | "slim" };
  /** The inventory with a wear on its way applied. */
  inventory: StoreInventory;
  /** A wear the Store hasn't answered yet. */
  pending: Wearing;
  error: { slot: StoreSlot; text: string } | null;
  readOnly: boolean;
  motion: boolean;
  /** The cape the account shows everywhere (the launcher-wide rule), for the preview while no other cape is looked at. */
  wornCape: ShownCape<ImageBitmap>;
  onWear: (slot: StoreSlot, cosmeticId: string | null) => void;
  onSetEmotes: (edit: WheelEdit) => Promise<void>;
  /** Opens the Store; with a kind (e.g. "wings"), its catalog filtered to that kind; with an item's slug, that item's page. */
  onOpenStore: (kind?: string, slug?: string) => void;
  onSkinApplied: () => Promise<void>;
  community: CommunityProps | null;
  /** The Store website's address (gift and creator links). */
  storeUrl: string;
  /** The Store wallet (Merit and its history: the daily check-ins); null until it has loaded. */
  wallet: StoreWallet | null;
  /** A link out (the Store's gift page, a creator's socials). */
  onOpenUrl: (url: string) => void;
  /** The Store took Merit for an item: refresh the inventory and the wallet. */
  onBought: () => void;
  /** Opens the Merit history. */
  onOpenMerit: () => void;
};

type Selection = { kind: "item"; item: StoreItem } | { kind: "outfit"; outfit: Outfit } | { kind: "skin"; skin: SavedSkin } | null;
type Mode = "cosmetics" | "store";
type CosTab = KindCategoryId | "outfits" | "skins" | "badges";
type StoreTab = "home" | "partners" | KindCategoryId;

const EXTRA_TABS: { id: "outfits" | "skins" | "badges"; label: "wardrobe.cat.outfits" | "wardrobe.cat.skins" | "wardrobe.cat.badges"; icon: IconName }[] = [
  { id: "outfits", label: "wardrobe.cat.outfits", icon: "layers" },
  { id: "skins", label: "wardrobe.cat.skins", icon: "user" },
  { id: "badges", label: "wardrobe.cat.badges", icon: "badge" },
];

const NO_SHOP: Shop = { items: [], collections: [] };

/** One tab of the row: accent-filled with its label when active; an icon with a tooltip otherwise. */
function Tab({ active, icon, label, count, onClick }: { active: boolean; icon: IconName; label: string; count?: number; onClick: () => void }) {
  const button = (
    <button type="button" role="tab" aria-selected={active} aria-label={label} className={`fc-tab ${active ? "is-active" : ""}`} onClick={onClick}>
      <Icon name={icon} size={18} />
      <span className="fc-tab-label">{label}</span>
      {count !== undefined && count > 0 && <span className="fc-tab-count">{count}</span>}
    </button>
  );
  return active ? button : (
    <Tooltip label={count ? `${label} · ${count}` : label} side="bottom">
      {button}
    </Tooltip>
  );
}

/** Search box (the reference's flat field with a clear ×). */
function Search({ value, onChange, placeholder }: { value: string; onChange: (q: string) => void; placeholder: string }) {
  const t = useT();
  return (
    <label className="fc-search">
      <Icon name="search" size={15} />
      <input type="search" value={value} placeholder={placeholder} aria-label={placeholder} spellCheck={false} onChange={(e) => onChange(e.target.value)} />
      {value && <IconButton icon="x" size="sm" label={t("store.inventory.clearSearch")} onClick={() => onChange("")} />}
    </label>
  );
}

/**
 * Flint's Cosmetics and Store, in the structure of the owner's reference client, drawn in Flint's own look:
 * - **COSMETICS** is only what the account owns: a row of kind tabs (the active one accent-filled with its label, the
 *   others icons with tooltips), then Outfits, Skin Changer and Badges; a collection select and search over a grid of
 *   owned tiles; and YOUR PLAYER on the right, a big live 3D preview. Clicking a tile wears it at once (again: takes it off).
 * - **STORE** sells what the account doesn't own: Home (a featured banner and featured items), Partners (creator
 *   storefronts, only when the Store has them), then one page per kind (search, sort, big tiles with the Merit price).
 *   A tile opens the item page: the item on your player, its price, "Low balance" when Merit is short, Buy Now (Merit, in
 *   the app, with a confirm step) and Gift Player; a card-only item is bought on the website.
 * Only one 3D renderer runs at a time (YOUR PLAYER, or the item page's preview); grids are pictures.
 */
export function Wardrobe(props: Props) {
  const { account, skin, inventory, pending, error, readOnly, motion, wornCape, onWear, onSetEmotes, onOpenStore, community, storeUrl, wallet, onOpenUrl, onBought, onOpenMerit } = props;
  const t = useT();
  const uuid = account.uuid;
  const [mode, setMode] = useState<Mode>(() => (inventory.owned.some((o) => kindOf(o.kind)) ? "cosmetics" : "store"));
  const [cosTab, setCosTab] = useState<CosTab>(() => KIND_CATEGORIES.find((id) => inventory.owned.some((o) => categoryOf(o) === id)) ?? "capes");
  const [storeTab, setStoreTab] = useState<StoreTab>("home");
  const [creator, setCreator] = useState<string | null>(null);
  const [detail, setDetail] = useState<StoreItem | null>(null);
  const [query, setQuery] = useState("");
  const [collection, setCollection] = useState<Collection>("all");
  const [sort, setSort] = useState<ShopSort>("relevance");
  const [selection, setSelection] = useState<Selection>(null);
  const [buying, setBuying] = useState<StoreItem | null>(null);
  const [gifting, setGifting] = useState<StoreItem | null>(null);
  const [outfits, setOutfitsState] = useState<Outfit[]>(() => loadOutfits(uuid));
  const [variant, setVariant] = useState<"classic" | "slim">(skin.model);
  const [onMe, setOnMe] = useState(true);
  const library = useSkinLibrary(uuid);
  const creators = useStoreData("creators") ?? null;
  const home = useStoreData("home") ?? null;
  const setOutfits = useCallback(
    (next: Outfit[]) => {
      setOutfitsState(next);
      saveOutfits(uuid, next);
    },
    [uuid],
  );

  // What the account doesn't own: community rewards it hasn't earned and the Store's catalog for sale.
  const cards = community?.cards ?? [];
  const shopData = useStoreData("shop") ?? NO_SHOP;
  const shop = shopData.items;
  const collections = useMemo(() => {
    const seen = new Set<string>();
    return [...shopData.collections, ...(home?.collections ?? [])].filter((c) => !seen.has(c.slug) && (seen.add(c.slug), true));
  }, [shopData.collections, home]);
  const [homeCol, setHomeCol] = useState<string | null>(null);
  const [bannerAt, setBannerAt] = useState(0);
  // Banners rotate (paused while the window is hidden; reduced motion keeps the first).
  useEffect(() => {
    const n = home?.banners.length ?? 0;
    if (n < 2 || !motion) return;
    const id = window.setInterval(() => !document.hidden && setBannerAt((i) => (i + 1) % n), home!.rotateMs);
    return () => window.clearInterval(id);
  }, [home, motion]);
  /** The collection select: the derived ones with items, then the Store's own collections with items. */
  const collectionOptions = (items: readonly StoreItem[]) => [
    ...COLLECTIONS.filter((c) => shownCollections(items).includes(c.value)).map((c) => ({ value: c.value as Collection, label: t(c.label) })),
    ...collections.filter((c) => items.some((i) => i.collections?.includes(c.slug))).map((c) => ({ value: `col:${c.slug}` as Collection, label: c.title })),
  ];
  const owned = useMemo(() => new Map(inventory.owned.map((o) => [o.cosmeticId, o])), [inventory.owned]);
  const ownedIds = useMemo(() => new Set(owned.keys()), [owned]);
  const forSale = useMemo(() => notOwned([...cards.filter((c) => !c.item).map((c) => rewardItem(c.reward)), ...shop], inventory.owned), [cards, shop, inventory.owned]);
  const balance = inventory.balance ?? wallet?.balance ?? null;
  const partners = !!creators?.available;

  const reset = () => {
    setQuery("");
    setCollection("all");
    setDetail(null);
  };
  const goCos = (tab: CosTab) => {
    setMode("cosmetics");
    setCosTab(tab);
    setSelection(null);
    reset();
  };
  const goStore = (tab: StoreTab) => {
    setMode("store");
    setStoreTab(tab);
    setCreator(null);
    setHomeCol(null);
    setSort("relevance");
    reset();
  };
  // A storefront's item or a featured item may be owned: its page then offers Equip.
  const openItem = (item: StoreItem) => setDetail(owned.get(item.cosmeticId) ?? item);
  const openCreator = (handle: string) => {
    setMode("store");
    setStoreTab("partners");
    setCreator(handle);
    reset();
  };

  // A bought item leaves the Store lists (the inventory now owns it): its page switches to Equip.
  useEffect(() => {
    if (detail?.listed && owned.has(detail.cosmeticId)) setDetail(owned.get(detail.cosmeticId)!);
  }, [owned, detail]);
  useEffect(() => {
    if (selection?.kind === "item" && !owned.has(selection.item.cosmeticId)) setSelection(null);
  }, [owned, selection]);
  useEffect(() => {
    if (selection?.kind === "skin") setVariant(selection.skin.variant);
  }, [selection]);

  // ---------- the stage (one renderer) ----------
  const stageItem: StoreItem | null = mode === "store" ? detail : selection?.kind === "item" ? selection.item : null;
  const shown = useMemo(() => {
    const worn = (slot: StoreSlot) => owned.get(inventory.equipped[slot] ?? "") ?? null;
    const slots = Object.fromEntries(STORE_SLOTS.map((slot) => [slot, mode === "store" && !onMe ? null : worn(slot)])) as Record<StoreSlot, StoreItem | null>;
    if (stageItem) {
      const slot = slotOf(stageItem);
      if (slot) slots[slot] = stageItem;
    } else if (mode === "cosmetics" && selection?.kind === "outfit") {
      for (const slot of STORE_SLOTS) if (slot in selection.outfit.slots) slots[slot] = owned.get(selection.outfit.slots[slot] ?? "") ?? null;
    }
    return slots;
  }, [owned, inventory.equipped, stageItem, selection, mode, onMe]);
  const wornCapeItem = owned.get(inventory.equipped.cape ?? "") ?? null;
  const itemCape = useItemCape(uuid, shown.cape, motion);
  const cape: ShownCape<ImageBitmap> = shown.cape ? (itemCape ?? wornCape) : wornCapeItem || (mode === "store" && !onMe) ? NO_CAPE : wornCape;
  const modelItems = useMemo(() => STORE_SLOTS.filter((s) => s !== "cape").map((s) => shown[s]), [shown]);
  const models = useLoadoutModels(uuid, modelItems);
  const previewSkin = mode === "cosmetics" && selection?.kind === "skin" ? (library.pngs[selection.skin.id] ?? null) : skin.dataUrl;
  const previewModel = mode === "cosmetics" && selection?.kind === "skin" ? variant : skin.model;
  const outfit = wornOutfit(outfits, inventory);
  const stageCategory: CategoryId = stageItem ? categoryOf(stageItem) : mode === "cosmetics" && cosTab in { outfits: 1, skins: 1, badges: 1 } ? "capes" : (cosTab as CategoryId);
  const back = stageCategory === "capes" || stageCategory === "wings" || (mode === "cosmetics" && cosTab === "outfits");
  const stageLabel = shown.cape ? t("store.preview.labelCape", { name: account.username, cape: shownName(shown.cape) }) : t("store.preview.label", { name: account.username });
  const stage = (
    <Suspense fallback={<StageFallback skin={previewSkin} slim={previewModel === "slim"} label={stageLabel} />}>
      <StorePreview
        skin={previewSkin}
        model={previewModel}
        cape={cape}
        motion={motion}
        models={models}
        zoomable
        facing={back ? "back" : "front"}
        label={stageLabel}
        tag={null}
      />
    </Suspense>
  );

  const toggle = (item: StoreItem) => {
    if (readOnly || !owned.has(item.cosmeticId)) return;
    // An emote's EQUIP puts it on the wheel's first empty place (or the first), EQUIPPED takes it off: as its panel does.
    if (kindOf(item.kind) === "emote") {
      if (inventory.emotes == null) return;
      const remove = isEquipped(inventory, item);
      void onSetEmotes((asked) => {
        if (remove) return asked.map((id) => (id === item.cosmeticId ? null : id));
        if (asked.includes(item.cosmeticId)) return asked;
        const free = asked.indexOf(null);
        return asked.map((id, i) => (i === (free >= 0 ? free : 0) ? item.cosmeticId : id));
      }).catch(() => {});
      return;
    }
    const slot = slotOf(item);
    if (!slot) return;
    onWear(slot, isEquipped(inventory, item) ? null : item.cosmeticId);
  };

  // ---------- COSMETICS ----------
  const cosKind = (KIND_CATEGORIES as string[]).includes(cosTab) ? (cosTab as KindCategoryId) : null;
  const ownedIn = useMemo(() => (cosKind ? inventory.owned.filter((o) => categoryOf(o) === cosKind) : []), [inventory.owned, cosKind]);
  const ownedList = useMemo(() => shopList(ownedIn, { category: null, query, collection, sort: "relevance" }), [ownedIn, query, collection]);
  const ownedCollections = collectionOptions(ownedIn);
  const ownedCount = (id: KindCategoryId) => inventory.owned.filter((o) => categoryOf(o) === id).length;

  const cosList = (() => {
    if (cosTab === "outfits")
      return (
        <OutfitsView
          uuid={uuid}
          inventory={inventory}
          outfits={outfits}
          selected={selection?.kind === "outfit" ? selection.outfit.id : null}
          worn={outfit?.id ?? null}
          motion={motion}
          readOnly={readOnly}
          onSelect={(o) => setSelection(o ? { kind: "outfit", outfit: o } : null)}
          onChange={setOutfits}
          onWear={onWear}
        />
      );
    if (cosTab === "skins") return <SkinChanger uuid={uuid} library={library} selected={selection?.kind === "skin" ? selection.skin.id : null} onSelect={(s) => setSelection(s ? { kind: "skin", skin: s } : null)} />;
    if (cosTab === "badges") return <BadgesView account={account} />;
    const kindMeta = categoryById(cosTab);
    if (cosTab === "emotes" && !ownedIn.length) return <NoneYet icon={kindMeta.icon} onShop={() => goStore("emotes")} />;
    return (
      <>
        {/* The wheel beside the owned emotes: an emote is picked in the grid, then a place on the wheel. */}
        {cosTab === "emotes" && (
          <EmoteWheel uuid={uuid} inventory={inventory} selected={selection?.kind === "item" ? selection.item : null} readOnly={readOnly} motion={motion} onSet={onSetEmotes} onSelect={(item) => setSelection(item ? { kind: "item", item } : null)} />
        )}
        <div className="fc-controls">
          {ownedCollections.length > 1 && (
            <Dropdown label={t("cosm.collection.label")} value={collection} onChange={setCollection} className="fc-select" options={ownedCollections} />
          )}
          <Search value={query} onChange={setQuery} placeholder={t("cosm.search")} />
        </div>
        {error && kindMeta.kind && error.slot === slotOf({ kind: kindMeta.kind }) && (
          <p className="store-inline-error" role="alert">
            <Icon name="alert" size={14} />
            {error.text}
          </p>
        )}
        <div className="fc-gridpanel wd-main-body">
          {ownedList.length ? (
            <VirtualGrid
              label={t(kindMeta.label)}
              items={ownedList}
              columns={gridColumns}
              keyOf={(item) => item.cosmeticId}
              selectedKey={selection?.kind === "item" ? selection.item.cosmeticId : null}
              render={(item) => (
                <CosmeticTile
                  uuid={uuid}
                  item={item}
                  owned
                  selected={selection?.kind === "item" && selection.item.cosmeticId === item.cosmeticId}
                  equipped={isEquipped(inventory, item)}
                  pending={!!pending && pending.cosmeticId === item.cosmeticId}
                  motion={motion}
                  readOnly={readOnly}
                  onSelect={(it) => {
                    setSelection({ kind: "item", item: it });
                    // An emote is selected to be placed on the wheel; other items are worn at once.
                    if (kindOf(it.kind) !== "emote") toggle(it);
                  }}
                  onAction={toggle}
                />
              )}
            />
          ) : query.trim() || collection !== "all" ? (
            <EmptyState compact icon="search" title={t("store.inventory.noMatch", { query: query.trim() || t(COLLECTIONS.find((c) => c.value === collection)!.label) })} action={<Button size="sm" onClick={reset}>{t("wardrobe.filter.clear")}</Button>} />
          ) : (
            <NoneYet icon={kindMeta.icon} onShop={() => goStore(cosTab as KindCategoryId)} />
          )}
        </div>
      </>
    );
  })();

  const cosmetics = (
    <div className="fc-cos">
      <div className={`fc-cos-list ${cosTab === "emotes" ? "is-emotes" : ""}`}>{cosList}</div>
      <aside className="fc-player" aria-labelledby="fc-player-title">
        <h3 id="fc-player-title" className="fc-player-title">
          {selection?.kind === "item" ? shownName(selection.item) : selection?.kind === "outfit" ? selection.outfit.name : t("cosm.yourPlayer")}
        </h3>
        <div className="fc-player-stage wd-stage">{stage}</div>
        <LoadoutPanel
          uuid={uuid}
          selection={selection}
          inventory={inventory}
          pending={pending}
          readOnly={readOnly}
          motion={motion}
          onSetEmotes={onSetEmotes}
          variant={variant}
          onVariant={setVariant}
          cards={cards}
          community={community}
          onWear={onWear}
          onOpenStore={onOpenStore}
          onSkinApplied={props.onSkinApplied}
          library={library}
          shown={shown}
        />
      </aside>
    </div>
  );

  // ---------- STORE ----------
  const storeKind = storeTab !== "home" && storeTab !== "partners" ? storeTab : null;
  const kindList = useMemo(() => (storeKind ? shopList(forSale, { category: storeKind, query, collection, sort }) : []), [forSale, storeKind, query, sort, collection]);
  const tiles = (items: StoreItem[], label: string) =>
    items.length ? (
      <VirtualGrid
        className="fc-store-vgrid"
        label={label}
        items={items}
        keyOf={(item) => item.cosmeticId}
        selectedKey={null}
        columns={gridColumns}
        render={(item) => <StoreTile uuid={uuid} item={item} owned={ownedIds.has(item.cosmeticId)} motion={motion} onOpen={openItem} />}
      />
    ) : (
      <EmptyState compact icon="search" title={query.trim() ? t("store.inventory.noMatch", { query: query.trim() }) : t("cosm.store.empty", { kind: label })} />
    );
  const kindCollections = storeKind ? collectionOptions(forSale.filter((i) => categoryOf(i) === storeKind)) : [];
  const sortSelect = <Dropdown label={t("store.inventory.sort.label")} value={sort} onChange={setSort} className="fc-select" options={SHOP_SORTS.map((s) => ({ value: s.value, label: t(s.label) }))} />;

  const featured = useMemo(() => {
    const byId = new Map([...shop, ...inventory.owned].map((i) => [i.cosmeticId, i]));
    const picked = (home?.featured ?? []).map((id) => byId.get(id)).filter((i): i is StoreItem => !!i);
    return picked.length ? picked : shopList(forSale.filter((i) => i.shop), { category: null, query: "", collection: "all", sort: "newest" }).slice(0, 8);
  }, [home, shop, inventory.owned, forSale]);

  const storeBody = (() => {
    if (detail) return itemPage();
    if (storeTab === "partners") {
      if (creator)
        return (
          <CreatorStorefront
            handle={creator}
            storeUrl={storeUrl}
            ownedIds={ownedIds}
            onBack={() => setCreator(null)}
            onOpenUrl={onOpenUrl}
            renderGrid={(items, label) => tiles(items, label)}
          />
        );
      return (
        <div className="fc-store-page">
          {creators?.available && (
            <div className="fc-controls">
              <Search value={query} onChange={setQuery} placeholder={t("cosm.partners.search")} />
            </div>
          )}
          <div className="fc-scroll">
            {!creators ? (
              <Loading />
            ) : creators.available ? (
              <CreatorsList uuid={uuid} creators={creators.creators} query={query} onOpen={openCreator} onBecome={() => onOpenUrl(`${storeUrl.replace(/\/+$/, "")}/creator/`)} />
            ) : (
              <PartnersSoon onBecome={() => onOpenUrl(`${storeUrl.replace(/\/+$/, "")}/creator/`)} />
            )}
          </div>
        </div>
      );
    }
    if (storeTab === "home") {
      if (homeCol) {
        const col = collections.find((c) => c.slug === homeCol);
        const items = shopList([...forSale, ...inventory.owned], { category: null, query, collection: `col:${homeCol}`, sort });
        return (
          <div className="fc-store-page">
            <div className="fc-controls">
              <button type="button" className="fc-back" onClick={() => setHomeCol(null)}>
                <Icon name="chevronLeft" size={14} />
                {t("cosm.home.title")}
              </button>
              <strong className="fc-controls-title">{col?.title ?? homeCol}</strong>
              <Search value={query} onChange={setQuery} placeholder={t("cosm.search")} />
              {sortSelect}
            </div>
            {col?.description && <p className="fc-col-desc">{col.description}</p>}
            <div className="fc-scroll">{tiles(items, col?.title ?? homeCol)}</div>
          </div>
        );
      }
      const banners = home?.banners ?? [];
      const banner = banners.length ? banners[bannerAt % banners.length] : null;
      const openBanner = (b: NonNullable<typeof banner>) => {
        const item = b.cosmeticId ? [...shop, ...inventory.owned].find((i) => i.cosmeticId === b.cosmeticId) : null;
        if (item) openItem(item);
        else if (b.collection) setHomeCol(b.collection);
        else if (b.handle && partners) openCreator(b.handle);
        else if (b.linkUrl) onOpenUrl(b.linkUrl);
      };
      const cols = collections.filter((c) => c.ids.length || [...forSale, ...inventory.owned].some((i) => i.collections?.includes(c.slug)));
      const colRow = cols.length > 0 && (
        <div className="fc-col-row" role="list" aria-label={t("cosm.home.collections")}>
          {cols.map((c) => (
            <button key={c.slug} type="button" role="listitem" className="fc-col-chip" onClick={() => setHomeCol(c.slug)}>
              <Icon name="layers" size={13} />
              {c.title}
            </button>
          ))}
        </div>
      );
      if (!banner)
        return (
          <div className="fc-store-page">
            {colRow}
            <div className="fc-scroll">{featured.length ? tiles(featured, t("cosm.home.featured")) : <EmptyState icon="bag" title={t("cosm.home.empty")} body={t("cosm.home.emptyBody")} />}</div>
          </div>
        );
      return (
        <div className="fc-home">
          <div className="fc-home-hero">
            <button type="button" className="fc-banner" onClick={() => openBanner(banner)} aria-label={banner.alt || banner.title}>
              <span className="fc-watermark" aria-hidden />
              {banner.imageUrl && <img key={banner.id} src={banner.imageUrl} alt="" draggable={false} />}
              {banner.title && <span className="fc-banner-title">{banner.title}</span>}
            </button>
            {banners.length > 1 && (
              <div className="fc-banner-dots" role="tablist" aria-label={t("cosm.home.banners")}>
                {banners.map((b, i) => (
                  <button key={b.id} type="button" role="tab" aria-selected={i === bannerAt % banners.length} aria-label={b.title || b.alt} onClick={() => setBannerAt(i)} />
                ))}
              </div>
            )}
            {colRow}
          </div>
          <aside className="fc-home-list" aria-label={t("cosm.home.featured")}>
            <div className="fc-home-scroll">
              {featured.map((item) => (
                <StoreTile key={item.cosmeticId} uuid={uuid} item={item} owned={ownedIds.has(item.cosmeticId)} motion={false} onOpen={openItem} compact />
              ))}
            </div>
          </aside>
        </div>
      );
    }
    return (
      <div className="fc-store-page">
        <div className="fc-controls">
          {kindCollections.length > 1 && <Dropdown label={t("cosm.collection.label")} value={collection} onChange={setCollection} className="fc-select" options={kindCollections} />}
          <Search value={query} onChange={setQuery} placeholder={t("cosm.search")} />
          {sortSelect}
        </div>
        <div className="fc-scroll">{tiles(kindList, t(categoryById(storeTab).label))}</div>
      </div>
    );
  })();

  /** The item page: the item on your player, its facts, its price, Buy Now / Gift Player (or Equip when owned). */
  function itemPage() {
    const item = detail!;
    const isOwned = owned.has(item.cosmeticId);
    const card = cards.find((c) => c.reward.cosmeticId === item.cosmeticId) ?? null;
    const p = priceLine(item);
    const short = p.merit !== null && balance !== null && balance < p.merit;
    const slot = slotOf(item);
    const equipped = isOwned && isEquipped(inventory, item);
    return (
      <div className="fc-item">
        <div className="fc-item-stage">
          <div className="fc-item-stage-head">
            <button type="button" className="fc-back" onClick={() => setDetail(null)}>
              <Icon name="chevronLeft" size={14} />
              {t("common.back")}
            </button>
            <span className="fc-item-stage-title">{t("cosm.item.preview")}</span>
          </div>
          <div className="fc-item-canvas wd-stage">{stage}</div>
          <div className="fc-item-stage-foot">
            <span className="faint">{t("cosm.item.dragHint")}</span>
            <Segmented
              label={t("cosm.item.previewOn")}
              value={onMe ? "me" : "item"}
              onChange={(v) => setOnMe(v === "me")}
              options={[
                { value: "me", label: t("cosm.item.onMe") },
                { value: "item", label: t("cosm.item.itemOnly") },
              ]}
            />
          </div>
        </div>
        <div className="fc-item-side">
          <KindChip item={item} />
          <h3 className="fc-item-name">{shownName(item)}</h3>
          <Byline item={item} onOpen={partners ? openCreator : undefined} />
          {item.description && <p className="fc-item-desc">{item.description}</p>}
          <FactChips item={item} />
          <div className="fc-item-spacer" />
          {isOwned ? (
            <div className="fc-item-buy">
              <span className="fc-owned-pill">
                <Icon name="check" size={13} />
                {t("cosm.item.owned")}
              </span>
              {slot && (
                <Button variant={equipped ? "secondary" : "primary"} size="lg" icon={equipped ? "x" : "check"} disabled={readOnly} loading={!!pending && pending.slot === slot} onClick={() => toggle(item)}>
                  {equipped ? t("wardrobe.unequip") : t("wardrobe.equip")}
                </Button>
              )}
            </div>
          ) : card && !item.shop ? (
            <RewardPanel card={card} community={community} />
          ) : (
            <div className="fc-item-buy">
              <div className="fc-item-price">
                <PriceTag item={item} size="lg" />
                {short ? <span className="fc-low">{t("cosm.buy.lowBalanceCaps")}</span> : <span className="fc-item-note">{t("cosm.buy.addedNote")}</span>}
              </div>
              {p.merit !== null && balance !== null && (
                <p className="fc-item-balance">
                  <MeritIcon size={13} />
                  {short ? t("cosm.buy.needMore", { amount: grouped(p.merit - balance) }) : t("cosm.buy.afterLine", { before: grouped(balance), after: grouped(balance - p.merit) })}
                </p>
              )}
              <div className="fc-item-buttons">
                {p.merit !== null ? (
                  <Button variant="primary" size="lg" className="fc-btn-buy" disabled={readOnly || short} onClick={() => setBuying(item)}>
                    {t("cosm.buy.now")}
                  </Button>
                ) : (
                  <Button variant="primary" size="lg" className="fc-btn-buy" iconRight="external" onClick={() => onOpenStore(item.kind, item.slug || undefined)}>
                    {t("cosm.buy.website")}
                  </Button>
                )}
                <Button variant="secondary" size="lg" icon="gift" onClick={() => setGifting(item)}>
                  {t("cosm.gift.button")}
                </Button>
              </div>
              {short && (
                <Button variant="ghost" iconRight="external" onClick={() => onOpenUrl(`${storeUrl.replace(/\/+$/, "")}/merit/`)}>
                  {t("cosm.buy.getMerit")}
                </Button>
              )}
              {p.merit !== null && p.money && (
                <Button variant="ghost" iconRight="external" onClick={() => onOpenStore(item.kind, item.slug || undefined)}>
                  {t("cosm.getInStoreFor", { price: p.money })}
                </Button>
              )}
            </div>
          )}
        </div>
      </div>
    );
  }

  // ---------- frame ----------
  const title =
    mode === "cosmetics"
      ? t(cosTab in { outfits: 1, skins: 1, badges: 1 } ? EXTRA_TABS.find((x) => x.id === cosTab)!.label : categoryById(cosTab as CategoryId).label)
      : detail
        ? t(categoryById(categoryOf(detail)).label)
        : storeTab === "home"
          ? t("cosm.home.featured")
          : storeTab === "partners"
            ? t("cosm.partners.title")
            : t(categoryById(storeTab).label);

  return (
    <div className={`fc is-${mode}`}>
      <header className="fc-head">
        <div className="fc-modes" role="tablist" aria-label={t("cosm.modes")}>
          <button type="button" role="tab" aria-selected={mode === "cosmetics"} className={`fc-mode ${mode === "cosmetics" ? "is-active" : ""}`} onClick={() => goCos(cosTab)}>
            <Icon name="shirt" size={16} />
            {t("cosm.mode.cosmetics")}
          </button>
          <button type="button" role="tab" aria-selected={mode === "store"} className={`fc-mode ${mode === "store" ? "is-active" : ""}`} onClick={() => goStore(storeTab)}>
            <Icon name="bag" size={16} />
            {t("cosm.mode.store")}
          </button>
        </div>
        <h2 className="fc-title">{title}</h2>
        <div className="fc-head-side">
          <DailyCheckIn wallet={wallet} onOpenHistory={onOpenMerit} />
        </div>
      </header>
      <nav className="fc-tabs" role="tablist" aria-label={t("wardrobe.categories")}>
        {mode === "cosmetics" ? (
          <>
            {KIND_CATEGORIES.map((id) => (
              <Tab key={id} active={cosTab === id} icon={categoryById(id).icon} label={t(categoryById(id).label)} count={ownedCount(id)} onClick={() => goCos(id)} />
            ))}
            <span className="fc-tabs-sep" aria-hidden />
            {EXTRA_TABS.map((x) => (
              <Tab key={x.id} active={cosTab === x.id} icon={x.icon} label={t(x.label)} onClick={() => goCos(x.id)} />
            ))}
          </>
        ) : (
          <>
            <Tab active={storeTab === "home" && !detail} icon="grid" label={t("cosm.home.title")} onClick={() => goStore("home")} />
            <Tab active={storeTab === "partners" && !detail} icon="star" label={t("cosm.partners.title")} onClick={() => goStore("partners")} />
            <span className="fc-tabs-sep" aria-hidden />
            {KIND_CATEGORIES.map((id) => (
              <Tab key={id} active={storeTab === id && !detail} icon={categoryById(id).icon} label={t(categoryById(id).label)} count={forSale.filter((i) => categoryOf(i) === id).length} onClick={() => goStore(id)} />
            ))}
          </>
        )}
      </nav>
      <div className="fc-panel" key={`${mode}:${mode === "cosmetics" ? cosTab : storeTab}:${creator ?? ""}:${detail?.cosmeticId ?? ""}`}>
        {mode === "cosmetics" ? cosmetics : storeBody}
      </div>
      <BuyDialog
        uuid={uuid}
        item={buying}
        balance={balance}
        onClose={() => setBuying(null)}
        onBought={() => onBought()}
        onEquip={(it) => {
          const slot = slotOf(it);
          if (slot) onWear(slot, it.cosmeticId);
        }}
        onStore={(it, path) => (path === "merit" ? onOpenUrl(`${storeUrl.replace(/\/+$/, "")}/merit/`) : onOpenStore(it.kind, it.slug || undefined))}
      />
      <GiftDialog item={gifting} storeUrl={storeUrl} onClose={() => setGifting(null)} onOpen={(url) => (onOpenUrl(url), setGifting(null))} />
    </div>
  );
}

/** Partners before the Store has storefronts: a polished "coming soon", never a missing tab. */
function PartnersSoon({ onBecome }: { onBecome: () => void }) {
  const t = useT();
  return (
    <section className="fc-soon" aria-labelledby="fc-soon-title">
      <span className="fc-soon-cards" aria-hidden>
        <i />
        <i />
        <i />
        <i />
      </span>
      <span className="fc-soon-chip">{t("cosm.partners.soonChip")}</span>
      <h3 id="fc-soon-title">{t("cosm.partners.soonTitle")}</h3>
      <p>{t("cosm.partners.soonBody")}</p>
      <Button variant="secondary" iconRight="external" onClick={onBecome}>
        {t("cosm.creators.become")}
      </Button>
    </section>
  );
}

function Loading() {
  return (
    <div className="fc-loading">
      <Spinner size={18} />
    </div>
  );
}

/** An empty kind in COSMETICS: Flint's wording, and the way to the Store. */
function NoneYet({ icon, onShop }: { icon: IconName; onShop: () => void }) {
  const t = useT();
  return (
    <EmptyState
      icon={icon}
      title={t("cosm.none.title")}
      body={t("cosm.none.body")}
      action={
        <Button variant="secondary" icon="bag" onClick={onShop}>
          {t("cosm.none.shop")}
        </Button>
      }
    />
  );
}


/** Under the preview: what is selected, and the one thing to do with it (Equip, Unequip, Apply, Wear outfit). */
function LoadoutPanel({
  uuid,
  selection,
  inventory,
  pending,
  readOnly,
  motion,
  variant,
  onVariant,
  cards,
  community,
  onWear,
  onOpenStore: _onOpenStore,
  onSkinApplied,
  onSetEmotes,
  library,
  shown,
}: {
  uuid: string;
  selection: Selection;
  inventory: StoreInventory;
  pending: Wearing;
  readOnly: boolean;
  motion: boolean;
  variant: "classic" | "slim";
  onVariant: (v: "classic" | "slim") => void;
  cards: RewardCard[];
  community: CommunityProps | null;
  onWear: (slot: StoreSlot, cosmeticId: string | null) => void;
  onOpenStore: (kind?: string, slug?: string) => void;
  onSkinApplied: () => Promise<void>;
  onSetEmotes: (edit: WheelEdit) => Promise<void>;
  library: ReturnType<typeof useSkinLibrary>;
  shown: Record<StoreSlot, StoreItem | null>;
}) {
  const t = useT();
  const [busy, setBusy] = useState(false);

  if (selection?.kind === "skin")
    return (
      <div className="wd-panel">
        <div className="wd-panel-title">
          <span className="wd-panel-art">
            <SkinFront src={library.pngs[selection.skin.id] ?? null} slim={variant === "slim"} />
          </span>
          <span>
            <strong>{selection.skin.name}</strong>
            <span className="faint">{selection.skin.source === "username" ? t("wardrobe.skins.fromUser", { name: selection.skin.origin }) : selection.skin.source === "file" ? t("wardrobe.skins.fromFile") : t("wardrobe.skins.fromUrl")}</span>
          </span>
        </div>
        <Segmented
          label={t("skins.change.armStyle")}
          value={variant}
          onChange={onVariant}
          options={[
            { value: "classic", label: t("skins.change.classic") },
            { value: "slim", label: t("skins.change.slim") },
          ]}
        />
        <Button
          variant="primary"
          icon="upload"
          loading={library.applying === selection.skin.id}
          onClick={() => void library.apply(selection.skin, variant).then(async (ok) => { if (ok) await onSkinApplied(); })}
        >
          {t("skins.change.apply")}
        </Button>
        <p className="faint wd-note">{t("wardrobe.skins.applyNote")}</p>
      </div>
    );

  if (selection?.kind === "outfit") {
    const items = outfitItems(selection.outfit, inventory);
    return (
      <div className="wd-panel">
        <div className="wd-panel-title">
          <span>
            <strong>{selection.outfit.name}</strong>
            <span className="faint">{t("wardrobe.outfits.items", { count: items.length })}</span>
          </span>
        </div>
        <p className="faint wd-note">{t("wardrobe.outfits.wearHint")}</p>
      </div>
    );
  }

  if (selection?.kind === "item") {
    const item = selection.item;
    const slot = slotOf(item);
    const kind = kindOf(item.kind);
    const equipped = isEquipped(inventory, item);
    const wheel = wheelOf(inventory);
    const onWheel = kind === "emote" && wheel.includes(item.cosmeticId);
    const card = cards.find((c) => c.reward.cosmeticId === item.cosmeticId) ?? null;
    const isPending = !!pending && pending.slot === slot;

    return (
      <div className="wd-panel">
        <div className="wd-panel-title">
          <span className="wd-panel-art">
            <ItemArt uuid={uuid} item={item} motion={motion} small />
          </span>
          <span>
            <strong title={item.name}>{shownName(item)}</strong>
            <span className="faint">{[slot ? t(SLOT_LABELS[slot]) : kind === "emote" ? t("wardrobe.cat.emotes") : t("wardrobe.cat.more"), itemMeta(item, t)].filter(Boolean).join(" · ")}</span>
          </span>
        </div>
        {item.giftMessage && <p className="wd-gift-note">{t("store.tile.giftMessage", { message: item.giftMessage })}</p>}
        {item.listed && card ? (
          <RewardPanel card={card} community={community} />
        ) : item.listed ? (
          <p className="faint wd-note">{t("wardrobe.locked.note")}</p>
        ) : kind === "emote" ? (
          <Button
            variant={onWheel ? "secondary" : "primary"}
            icon={onWheel ? "x" : "plus"}
            disabled={readOnly || busy || (!onWheel && inventory.emotes == null)}
            loading={busy}
            onClick={() => {
              setBusy(true);
              // On the wheel as last asked for, so it adds to edits still being saved.
              const remove = onWheel;
              void onSetEmotes((asked) => {
                if (remove) return asked.map((id) => (id === item.cosmeticId ? null : id));
                if (asked.includes(item.cosmeticId)) return asked;
                const free = asked.indexOf(null);
                return asked.map((id, i) => (i === (free >= 0 ? free : 0) ? item.cosmeticId : id));
              }).finally(() => setBusy(false));
            }}
          >
            {onWheel ? t("wardrobe.emotes.remove") : t("wardrobe.emotes.add")}
          </Button>
        ) : slot ? (
          <Button
            variant={equipped ? "secondary" : "primary"}
            icon={equipped ? "x" : "check"}
            disabled={readOnly}
            loading={isPending}
            onClick={() => onWear(slot, equipped ? null : item.cosmeticId)}
          >
            {equipped ? t("wardrobe.unequip") : t("wardrobe.equip")}
          </Button>
        ) : (
          <p className="faint wd-note">{t("wardrobe.more.note")}</p>
        )}
        {item.asset?.model?.hidesCape && <p className="faint wd-note">{t("wardrobe.hidesCape")}</p>}
        {kind === "emote" && <p className="faint wd-note">{t("wardrobe.emotes.inGame")}</p>}

      </div>
    );
  }

  // Nothing selected: what is worn, slot by slot.
  const worn = STORE_SLOTS.map((slot) => [slot, shown[slot]] as const).filter(([, item]) => item);
  return (
    <div className="wd-panel">
      {worn.length ? (
        <ul className="wd-worn" aria-label={t("wardrobe.loadout.wearing")}>
          {worn.map(([slot, item]) => (
            <li key={slot}>
              <span className="wd-worn-art">
                <ItemArt uuid={uuid} item={item!} motion={false} small />
              </span>
              <span className="wd-worn-text">
                <span className="faint">{t(SLOT_LABELS[slot])}</span>
                <strong title={item!.name}>{shownName(item!)}</strong>
              </span>
              <IconButton icon="x" size="sm" label={t("wardrobe.unequipNamed", { name: shownName(item!) })} disabled={readOnly} onClick={() => onWear(slot, null)} />
            </li>
          ))}
        </ul>
      ) : (
        <p className="faint wd-note">{t("wardrobe.loadout.nothing")}</p>
      )}
    </div>
  );
}

/** When and how an owned item came: "Gift from Kestrel", "Bought Nov 3", "Added Nov 3"; nothing for a listed reward. */
function itemMeta(item: StoreItem, t: ReturnType<typeof useT>): string | null {
  if (item.listed) return null;
  if (item.gift && item.giftFrom) return t("store.tile.giftFrom", { name: item.giftFrom });
  const date = shortDate(item.grantedAt);
  if (!date) return null;
  return item.obtainedVia === "purchase" ? t("store.obtained.purchasedOn", { date }) : t("store.inventory.added", { date });
}

/** A Community Reward the account doesn't have: what earns it, and the one thing to do next. */
function RewardPanel({ card, community }: { card: RewardCard; community: CommunityProps | null }) {
  const t = useT();
  const state = cardState(card);
  const action = cardAction(card);
  const discord = discordUnlock(card.reward);
  // A Flint Discord reward always offers the server (the Store's invite, else Flint's), and Connect Discord too when the
  // Store can't see the account's Discord yet.
  const invite = action?.kind === "invite" ? action : discord && card.status === "locked" ? { url: FLINT_DISCORD_INVITE, label: discord.button } : null;
  return (
    <div className="wd-reward">
      <span className={`wd-reward-state is-${state.tone}`}>
        {state.busy ? <Spinner size={11} /> : <Icon name="lock" size={12} />}
        {t(state.label)}
      </span>
      {discord ? <p className="wd-reward-req">{t(discord.how)}</p> : card.reward.requirement.label && <p className="wd-reward-req">{card.reward.requirement.label}</p>}
      {state.note && <p className="faint wd-note">{t(state.note)}</p>}
      {community && invite && (
        <Button className="btn-discord" icon="discord" iconRight="external" onClick={() => community.onInvite(invite.url)}>
          {t(discord ? discord.button : invite.label)}
        </Button>
      )}
      {community && action?.kind === "connect" && (
        <Button className="btn-discord-quiet" icon="discord" onClick={() => community.onConnect()}>
          {t(action.label)}
        </Button>
      )}
    </div>
  );
}
