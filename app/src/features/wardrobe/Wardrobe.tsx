import { lazy, Suspense, useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import type { Account, SavedSkin } from "../../lib/api";
import { NO_CAPE, type ShownCape } from "../../lib/capeSource";
import { FLINT_DISCORD_INVITE, cardAction, cardState, discordUnlock, rewardItem, type RewardCard } from "../../lib/community";
import { COLLECTIONS, SHOP_SORTS, grouped, notOwned, ownedListed, priceLine, shopList, shownCollections, type Collection, type ShopSort } from "../../lib/cosmeticsShop";
import { KIND_CATEGORIES, SLOT_LABELS, STORE_SLOTS, categoryById, categoryOf, kindOf, slotOf, type CategoryId, type KindCategoryId, type StoreSlot } from "../../lib/cosmeticTypes";
import { shortDate } from "../../lib/format";
import { currentLocale, useT } from "../../lib/i18n";
import { shownName } from "../../lib/storePage";
import { type StoreInventory, type StoreItem, type StoreWallet } from "../../lib/storeSync";
import { MAX_OUTFITS, isEquipped, loadOutfits, nextOutfitName, outfitItems, saveOutfits, wheelAdd, wornOutfit, wornSlots, type Outfit, type WheelEdit } from "../../lib/wardrobe";
import { Button, EmptyState, IconButton, Segmented, Spinner } from "../../ui/controls";
import { Icon, type IconName } from "../../ui/Icon";
import { Dropdown, Tooltip, useToast } from "../../ui/overlays";
import { PageSidebar } from "../../ui/PageSidebar";
import type { CommunityProps } from "../store/CommunityRewards";
import { useItemCape } from "../store/storeCape";
import type { Wearing } from "../store/wearing";
import { BadgesView } from "./Badges";
import { CreatorStorefront, CreatorsList } from "./Creators";
import { useStoreData, type Shop } from "./useStoreData";
import { EmoteWheel, WheelButton } from "./EmoteWheel";
import { CapeHeroArt, PlayerSkinProvider, PlayerStudio, StudioArt } from "./Studio";
import { OutfitsView } from "./Outfits";
import { BuyDialog, Byline, CosmeticTile, GiftDialog, ItemTags, MeritIcon, PriceTag, StoreTile } from "./ShopParts";
import { DailyCheckIn } from "./DailyCheckIn";
import { SkinChanger, SkinFront, useSkinLibrary } from "./SkinChanger";
import { useEmoteClip, useLoadoutModels } from "./useModels";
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
  /** The page's frame (StorePage): back to where the player came from, the header's quiet actions, notices, test Store. */
  frame: CosmeticsFrame;
};

/** What the page around the wardrobe gives it: the sidebar's back arrow and the header's own pieces. */
export type CosmeticsFrame = {
  onBack?: () => void;
  /** "Support a creator" and the "⋯" menu, after the streak chip. */
  actions?: ReactNode;
  /** A notice over the content (the Store can't be reached: read only). */
  notice?: ReactNode;
  /** The chip beside the title when Flint talks to a test Store. */
  titleChip?: ReactNode;
  /** The Merit balance the page shows (StorePage's: the last known one while the Store is out of reach). */
  balance?: number | null;
  /** The balance is the last known one, not live. */
  balanceStale?: boolean;
};

type Selection = { kind: "item"; item: StoreItem } | { kind: "outfit"; outfit: Outfit } | { kind: "skin"; skin: SavedSkin } | { kind: "nocape" } | null;
type Mode = "cosmetics" | "store";
type CosTab = KindCategoryId | "outfits" | "skins" | "badges";
type StoreTab = "home" | "partners" | KindCategoryId;

const EXTRA_TABS: { id: "outfits" | "skins" | "badges"; label: "wardrobe.cat.outfits" | "wardrobe.cat.skins" | "wardrobe.cat.badges"; icon: IconName }[] = [
  { id: "outfits", label: "wardrobe.cat.outfits", icon: "layers" },
  { id: "skins", label: "wardrobe.cat.skins", icon: "user" },
  { id: "badges", label: "wardrobe.cat.badges", icon: "badge" },
];

/** The preview's slot strip, in the game's order, each with the category it opens. */
const SLOT_CATEGORY: Record<StoreSlot, KindCategoryId> = { cape: "capes", back: "wings", head: "headwear", aura: "auras", pet: "pets", shield: "shields", hands: "gloves" };
const SLOT_SHORT: Record<StoreSlot, "cosm.slot.cape" | "cosm.slot.wings" | "cosm.slot.hat" | "cosm.slot.aura" | "cosm.slot.pet" | "cosm.slot.shield" | "cosm.slot.gloves"> = {
  cape: "cosm.slot.cape",
  back: "cosm.slot.wings",
  head: "cosm.slot.hat",
  aura: "cosm.slot.aura",
  pet: "cosm.slot.pet",
  shield: "cosm.slot.shield",
  hands: "cosm.slot.gloves",
};

const NO_SHOP: Shop = { items: [], collections: [] };
/** The "No cape" tile, first in Capes. */
const NO_CAPE_TILE = { nocape: true } as const;

/** The Merit word for a balance, in the count's plural form ("1 Merit", "1,250 Merits", ru мерит/мерита/меритов): the
 *  language's whole amount ("1,250 Merits") with its number taken out, as the card shows the number on its own. */
function meritWord(amount: string): string {
  return amount.replace(/\d[\d\s.,'\u00a0\u202f]*/u, "").trim();
}
type CapeCell = StoreItem | typeof NO_CAPE_TILE;

/** Tiles 196 px wide or more, 12 px apart: three beside the preview at 1560 × 940, two at 1280 × 720. */
/** Wardrobe tiles about 183 px wide (four across the 780 px content at 1560 × 940), Store cards about 249 (three). */
/** Wardrobe tiles about 170 px wide; three to a row at least once the grid is 440 px wide (a 1280 window: about 160 px each). */
const tileColumns = (width: number) => Math.max(width >= 440 ? 3 : 2, Math.floor((width + 16) / (170 + 16)));
// At least three to a row (review 12-20: two at 1280 made the tiles so tall no name or price showed).
// Two columns in the smallest windows (cards stay at least ~200 px, names and prices whole), else three or more.
const cardColumns = (width: number) => (width < 620 ? 2 : Math.max(3, Math.floor((width + 16) / (232 + 16))));

/** A category's name inside a sentence ("Search capes…"): lower case, except in German, where nouns keep their capital. */
const inSentence = (label: string) => (currentLocale() === "de" ? label : label.toLocaleLowerCase(currentLocale()));

/** Search box (a flat field with a clear ×). */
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
 * Flint's Cosmetics: a page of its own, laid out like the launcher's Settings.
 * - **The sidebar** (the page's own, with a back arrow): a Wardrobe / Store switch, then the categories with counts (Wear:
 *   every kind; Yours: Outfits, Skin Changer, Badges; in the Store: Featured, Partners and the kinds for sale), and the
 *   Merit card at the bottom (balance, History, Open Flint Store).
 * - **The header**: the category's name and one line about it, then the streak chip, Support a creator and "⋯".
 * - **The content**: big crisp tiles (a cape at its own resolution, never smoothed up). A click tries the item on in the
 *   preview; the preview's panel has the one action (Equip, Unequip, Buy); a double click equips at once.
 * - **The preview**: the player in 3D (a slow idle turn with Animations on, drag to turn), a labelled slot strip of what
 *   is worn, and what is selected with its actions.
 * Only one 3D renderer runs at a time; grids are pictures.
 */
export function Wardrobe(props: Props) {
  const { account, skin, inventory, pending, error, readOnly, motion, wornCape, onWear, onSetEmotes, onOpenStore, community, storeUrl, wallet, onOpenUrl, onBought, onOpenMerit, frame } = props;
  const t = useT();
  const toast = useToast();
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
  /** The bar under the stage that holds the stage's view tools (StorePreview `toolsHost`). */
  const [toolsHost, setToolsHost] = useState<HTMLDivElement | null>(null);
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
  // The Store's banners: one at a time, changed with the dots (they never turn by themselves: no loops on the page).
  const [bannerAt, setBannerAt] = useState(0);
  /** The collection select: the derived ones with items, then the Store's own collections with items. */
  const collectionOptions = (items: readonly StoreItem[]) => [
    ...COLLECTIONS.filter((c) => shownCollections(items).includes(c.value)).map((c) => ({ value: c.value as Collection, label: t(c.label) })),
    ...collections.filter((c) => items.some((i) => i.collections?.includes(c.slug))).map((c) => ({ value: `col:${c.slug}` as Collection, label: c.title })),
  ];
  const owned = useMemo(() => new Map(inventory.owned.map((o) => [o.cosmeticId, o])), [inventory.owned]);
  const ownedIds = useMemo(() => new Set(owned.keys()), [owned]);
  const forSale = useMemo(() => notOwned([...cards.filter((c) => !c.item).map((c) => rewardItem(c.reward)), ...shop], inventory.owned), [cards, shop, inventory.owned]);
  // 1.9.1 (owner): what the account owns of the Store's listing stays in the Store, after what is for sale, so a kind never
  // disappears from the Store's categories once its items are bought or earned (the Wardrobe still lists only what is owned).
  const ownedInStore = useMemo(() => ownedListed([...cards.map((c) => rewardItem(c.reward)), ...shop], inventory.owned), [cards, shop, inventory.owned]);
  const inStore = useMemo(() => [...forSale, ...ownedInStore], [forSale, ownedInStore]);
  const balance = inventory.balance ?? wallet?.balance ?? null;
  const partners = !!creators?.available;

  const reset = () => {
    setQuery("");
    setCollection("all");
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
    setDetail(null);
    reset();
  };
  // A storefront's item or a featured item may be owned: its panel then offers Equip.
  const openItem = (item: StoreItem) => setDetail(owned.get(item.cosmeticId) ?? item);
  const openCreator = (handle: string) => {
    setMode("store");
    setStoreTab("partners");
    setCreator(handle);
    setDetail(null);
    reset();
  };

  // A bought item leaves the Store lists (the inventory now owns it): its panel switches to Equip.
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
    const slots = Object.fromEntries(STORE_SLOTS.map((slot) => [slot, worn(slot)])) as Record<StoreSlot, StoreItem | null>;
    if (stageItem) {
      const slot = slotOf(stageItem);
      if (slot) slots[slot] = stageItem;
    } else if (mode === "cosmetics" && selection?.kind === "outfit") {
      for (const slot of STORE_SLOTS) if (slot in selection.outfit.slots) slots[slot] = owned.get(selection.outfit.slots[slot] ?? "") ?? null;
    } else if (mode === "cosmetics" && selection?.kind === "nocape") {
      slots.cape = null;
    }
    return slots;
  }, [owned, inventory.equipped, stageItem, selection, mode]);
  const wornCapeItem = owned.get(inventory.equipped.cape ?? "") ?? null;
  /** A worn item that hides the cape in game (the Store's hides_cape: Demon Wing), if any. */
  const capeHider = STORE_SLOTS.filter((s) => s !== "cape").map((s) => owned.get(inventory.equipped[s] ?? "")).find((i) => i?.asset?.model?.hidesCape) ?? null;
  // Its frames are always made ready (one cape): the stage plays them unless paused, and under reduced motion it starts
  // paused on frame 0 with Play to start them (1.9.1: Play there used to leave an animated cape still).
  const itemCape = useItemCape(uuid, shown.cape, true);
  const noCape = (mode === "cosmetics" && selection?.kind === "nocape") || (!shown.cape && !!wornCapeItem);
  const cape: ShownCape<ImageBitmap> = shown.cape ? (itemCape ?? wornCape) : noCape ? NO_CAPE : wornCape;
  // A cape put on or taken off fades in on the player (180 ms, opacity only): the stage restarts one of two equal
  // animations, so the 3D view is never rebuilt for it. Keyed on which cape, so an HD cape's sharper frames arriving
  // later never blink it.
  const capeId = cape.source === "flint" ? cape.cosmeticId : cape.source === "minecraft" ? cape.url : "none";
  const [capeSwap, setCapeSwap] = useState<0 | 1 | null>(null);
  const lastCape = useRef(capeId);
  useEffect(() => {
    if (lastCape.current === capeId) return;
    lastCape.current = capeId;
    setCapeSwap((n) => (n === 0 ? 1 : 0));
  }, [capeId]);
  // 1.9.1 (owner: "clicking on the capes, it is not equipping, or if it does, it is not showing"): wings the Store marks as
  // hiding the cape (Demon Wing) hid every cape picked on the stage. Looking at capes, the stage shows the cape without
  // them, and the panel says what hides it in game with a way to take it off.
  const capeFocus = !!shown.cape && (stageItem ? categoryOf(stageItem) === "capes" : mode === "cosmetics" && cosTab === "capes");
  const modelItems = useMemo(
    () => STORE_SLOTS.filter((s) => s !== "cape").map((s) => (capeFocus && shown[s]?.asset?.model?.hidesCape ? null : shown[s])),
    [shown, capeFocus],
  );
  const models = useLoadoutModels(uuid, modelItems);
  // An emote looked at plays on the player, looped while it is shown (the game's pose, lib/emotePose.ts).
  const emote = useEmoteClip(uuid, stageItem);
  const previewSkin = mode === "cosmetics" && selection?.kind === "skin" ? (library.pngs[selection.skin.id] ?? null) : skin.dataUrl;
  const previewModel = mode === "cosmetics" && selection?.kind === "skin" ? variant : skin.model;
  const outfit = wornOutfit(outfits, inventory);
  const stageCategory: CategoryId = stageItem ? categoryOf(stageItem) : mode === "cosmetics" && cosTab in { outfits: 1, skins: 1, badges: 1 } ? "capes" : mode === "store" ? "capes" : (cosTab as CategoryId);
  const back = stageCategory === "capes" || stageCategory === "wings" || (mode === "cosmetics" && cosTab === "outfits");
  const stageLabel = shown.cape ? t("store.preview.labelCape", { name: account.username, cape: shownName(shown.cape) }) : t("store.preview.label", { name: account.username });
  const stage = (
    <Suspense fallback={<StageFallback skin={previewSkin} slim={previewModel === "slim"} label={stageLabel} />}>
      <StorePreview
        toolsHost={toolsHost}
        skin={previewSkin}
        model={previewModel}
        cape={cape}
        motion={motion}
        models={models}
        emote={emote}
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
        // A full wheel is left as it is: the panel's button asks which place to replace.
        return wheelAdd(asked, item.cosmeticId) ?? asked;
      }).catch(() => {});
      return;
    }
    const slot = slotOf(item);
    if (!slot) return;
    onWear(slot, isEquipped(inventory, item) ? null : item.cosmeticId);
  };

  /**
   * A click on an owned tile (1.9.1, owner: "clicking on the capes, it is not equipping"): the preview shows it and it is put
   * on at once (shown worn while the Store saves it; a refusal brings the previous one back with the reason). Clicking what
   * is already worn only shows it: taking it off is the panel's Unequip, or No cape. An emote only shows (the wheel places it).
   */
  const pickOwned = (item: StoreItem) => {
    setSelection({ kind: "item", item });
    const slot = slotOf(item);
    if (readOnly || !slot || !owned.has(item.cosmeticId) || isEquipped(inventory, item)) return;
    onWear(slot, item.cosmeticId);
  };

  /** "Save outfit": what is worn now, under the next free name (Outfits renames and wears them). */
  const saveOutfit = () => {
    if (outfits.length >= MAX_OUTFITS) return;
    const name = nextOutfitName(outfits, t("wardrobe.outfits.defaultName"));
    setOutfits([{ id: `o${Date.now().toString(36)}${Math.random().toString(36).slice(2, 6)}`, name, createdAt: Date.now(), slots: wornSlots(inventory) }, ...outfits].slice(0, MAX_OUTFITS));
    toast({ tone: "success", title: t("wardrobe.outfits.saved", { name }) });
  };

  // ---------- COSMETICS ----------
  const cosKind = (KIND_CATEGORIES as string[]).includes(cosTab) ? (cosTab as KindCategoryId) : null;
  const ownedIn = useMemo(() => (cosKind ? inventory.owned.filter((o) => categoryOf(o) === cosKind) : []), [inventory.owned, cosKind]);
  const ownedList = useMemo(() => shopList(ownedIn, { category: null, query, collection, sort: "relevance" }), [ownedIn, query, collection]);
  const ownedCollections = collectionOptions(ownedIn);
  const ownedCount = (id: KindCategoryId) => inventory.owned.filter((o) => categoryOf(o) === id).length;
  // Capes start with "No cape" (hide the cape), unless a search or collection narrows the list.
  // ...then the cape worn when the page opened, so it is second (the v2 design); it keeps that place while other capes are
  // tried or equipped, so the grid never reshuffles under the pointer.
  const firstWorn = useRef<string | null>(null);
  if (firstWorn.current === null && inventory.owned.length) firstWorn.current = inventory.equipped.cape ?? "";
  const capeCells = useMemo<CapeCell[]>(() => {
    if (!(cosTab === "capes" && ownedList.length && !query.trim() && collection === "all")) return ownedList;
    const worn = ownedList.find((i) => i.cosmeticId === firstWorn.current);
    return worn ? [NO_CAPE_TILE, worn, ...ownedList.filter((i) => i !== worn)] : [NO_CAPE_TILE, ...ownedList];
    // firstWorn is set once, before the first list with it.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [cosTab, ownedList, query, collection, firstWorn.current]);
  const capeOn = !!inventory.equipped.cape;
  const selectedKey = selection?.kind === "item" ? selection.item.cosmeticId : selection?.kind === "nocape" ? "nocape" : null;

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
    if (!ownedIn.length) return <EmptyKind category={cosTab as KindCategoryId} items={forSale} uuid={uuid} motion={motion} balance={balance} onTry={(item) => (goStore(cosTab as KindCategoryId), openItem(item))} onShop={() => goStore(cosTab as KindCategoryId)} />;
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
          <Search value={query} onChange={setQuery} placeholder={t("cosm.searchKind", { kind: inSentence(t(kindMeta.label)) })} />
        </div>
        {error && kindMeta.kind && error.slot === slotOf({ kind: kindMeta.kind }) && (
          <p className="store-inline-error" role="alert">
            <Icon name="alert" size={14} />
            {error.text}
          </p>
        )}
        <div className="fc-gridpanel wd-main-body cz-scroll">
          {capeCells.length ? (
            <VirtualGrid<CapeCell>
              label={t(kindMeta.label)}
              items={capeCells}
              columns={tileColumns}
              keyOf={(cell) => ("nocape" in cell ? "nocape" : cell.cosmeticId)}
              selectedKey={selectedKey}
              render={(cell) =>
                "nocape" in cell ? (
                  <NoCapeTile skin={skin.dataUrl} slim={skin.model === "slim"} selected={selection?.kind === "nocape"} worn={!capeOn} pending={!!pending && pending.slot === "cape" && !pending.cosmeticId} onSelect={() => (setSelection({ kind: "nocape" }), !readOnly && capeOn && onWear("cape", null))} onWear={() => !readOnly && capeOn && onWear("cape", null)} />
                ) : (
                  <CosmeticTile
                    uuid={uuid}
                    item={cell}
                    owned
                    selected={selection?.kind === "item" && selection.item.cosmeticId === cell.cosmeticId}
                    equipped={isEquipped(inventory, cell)}
                    pending={!!pending && pending.cosmeticId === cell.cosmeticId}
                    motion={motion}
                    readOnly={readOnly}
                    onSelect={pickOwned}
                    onAction={pickOwned}
                  />
                )
              }
            />
          ) : (
            <EmptyState compact icon="search" title={t("store.inventory.noMatch", { query: query.trim() || t(COLLECTIONS.find((c) => c.value === collection)?.label ?? "cosm.collection.label") })} action={<Button size="sm" onClick={reset}>{t("wardrobe.filter.clear")}</Button>} />
          )}
        </div>
      </>
    );
  })();

  // ---------- STORE ----------
  const storeKind = storeTab !== "home" && storeTab !== "partners" ? storeTab : null;
  const kindList = useMemo(
    () => (storeKind ? [...shopList(forSale, { category: storeKind, query, collection, sort }), ...shopList(ownedInStore, { category: storeKind, query, collection, sort })] : []),
    [forSale, ownedInStore, storeKind, query, sort, collection],
  );
  const tiles = (items: StoreItem[], label: string) =>
    items.length ? (
      <VirtualGrid
        className="fc-store-vgrid"
        label={label}
        items={items}
        keyOf={(item) => item.cosmeticId}
        selectedKey={detail?.cosmeticId ?? null}
        columns={cardColumns}
        render={(item) => <StoreTile uuid={uuid} item={item} owned={ownedIds.has(item.cosmeticId)} motion={motion} selected={detail?.cosmeticId === item.cosmeticId} onOpen={openItem} />}
      />
    ) : (
      <EmptyState compact icon="search" title={query.trim() ? t("store.inventory.noMatch", { query: query.trim() }) : t("cosm.store.empty", { kind: label })} />
    );
  const kindCollections = storeKind ? collectionOptions(inStore.filter((i) => categoryOf(i) === storeKind)) : [];
  const sortSelect = <Dropdown label={t("store.inventory.sort.label")} value={sort} onChange={setSort} className="fc-select" options={SHOP_SORTS.map((s) => ({ value: s.value, label: t(s.label) }))} />;

  // The Store's own picks (store_home `featured`), else the newest items for sale: the section says which it is.
  const { featured, curated } = useMemo(() => {
    const byId = new Map([...shop, ...inventory.owned].map((i) => [i.cosmeticId, i]));
    const picked = (home?.featured ?? []).map((id) => byId.get(id)).filter((i): i is StoreItem => !!i);
    return picked.length
      ? { featured: picked, curated: true }
      : { featured: shopList(forSale.filter((i) => i.shop), { category: null, query: "", collection: "all", sort: "newest" }).slice(0, 8), curated: false };
  }, [home, shop, inventory.owned, forSale]);

  const storeBody = (() => {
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
          <div className="fc-scroll cz-scroll">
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
                {t("cosm.home.featured")}
              </button>
              <strong className="fc-controls-title">{col?.title ?? homeCol}</strong>
              <Search value={query} onChange={setQuery} placeholder={t("cosm.search")} />
              {sortSelect}
            </div>
            {col?.description && <p className="fc-col-desc">{col.description}</p>}
            <div className="fc-scroll cz-scroll">{tiles(items, col?.title ?? homeCol)}</div>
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
      // 1.0.9 v2: a banner that leads to a cape (or to a collection with one), or no banner at all with a featured cape,
      // is the studio hero: the cape alone and on the mannequin, with its name, price, View and Try on. A banner that is
      // only a picture keeps its picture.
      const capes = [...shop, ...inventory.owned].filter((i) => i.kind === "cape" && i.asset?.hasTexture !== false);
      // Without banners, the hero shows the first featured capes, one at a time, changed with the dots.
      const featuredCapes = banners.length ? [] : featured.filter((i) => i.kind === "cape" && i.asset?.hasTexture !== false).slice(0, 4);
      const heroItem = banner
        ? banner.cosmeticId
          ? (capes.find((i) => i.cosmeticId === banner.cosmeticId) ?? null)
          : banner.collection
            ? (shopList(capes, { category: null, query: "", collection: `col:${banner.collection}`, sort: "relevance" })[0] ?? null)
            : null
        : (featuredCapes[bannerAt % Math.max(1, featuredCapes.length)] ?? null);
      // The chip names what the hero really is: its banner's collection or title, the item's season ("Winter 2026"), else the
      // Store's spotlight. No end date is shown: the Store sends none.
      // See all: the first category with items for sale (the sidebar's first).
      const seeAllCat = KIND_CATEGORIES.find((id) => forSale.some((i) => categoryOf(i) === id)) ?? null;
      const heroChip = banner ? (banner.collection ? (collections.find((c) => c.slug === banner.collection)?.title ?? banner.title) : banner.title) : (heroItem?.seasonLabel ?? t("cosm.home.pick"));
      // The row never repeats what the spotlight shows (or rotates through), so changing the dots never reflows it.
      const heroIds = new Set((banner ? (heroItem ? [heroItem] : []) : featuredCapes).map((i) => i.cosmeticId));
      const rowSource = curated ? featured : shopList(forSale.filter((i) => i.shop), { category: null, query: "", collection: "all", sort: "newest" });
      const rowLeft = rowSource.filter((i) => !heroIds.has(i.cosmeticId)).slice(0, 8);
      const rowItems = rowLeft.length ? rowLeft : featured.filter((i) => i.cosmeticId !== heroItem?.cosmeticId);
      return (
        <div className="fc-store-page">
          <div className="fc-scroll cz-scroll cz-home">
            {heroItem ? (
              <CapeHero
                uuid={uuid}
                item={owned.get(heroItem.cosmeticId) ?? heroItem}
                chip={heroChip}
                owned={ownedIds.has(heroItem.cosmeticId)}
                onView={() => openItem(heroItem)}
                onTry={() => openItem(heroItem)}
                dots={
                  banners.length > 1 ? (
                    <div className="cz-banner-dots" role="tablist" aria-label={t("cosm.home.banners")}>
                      {banners.map((b, i) => (
                        <button key={b.id} type="button" role="tab" aria-selected={i === bannerAt % banners.length} aria-label={b.title || b.alt} onClick={() => setBannerAt(i)} />
                      ))}
                    </div>
                  ) : featuredCapes.length > 1 ? (
                    <div className="cz-banner-dots" role="tablist" aria-label={t("cosm.home.banners")}>
                      {featuredCapes.map((c, i) => (
                        <button key={c.cosmeticId} type="button" role="tab" aria-selected={i === bannerAt % featuredCapes.length} aria-label={shownName(c)} onClick={() => setBannerAt(i)} />
                      ))}
                    </div>
                  ) : null
                }
              />
            ) : banner && (
              <div className="cz-hero">
                <button type="button" className="cz-banner" onClick={() => openBanner(banner)} aria-label={banner.alt || banner.title}>
                  {banner.imageUrl && <img key={banner.id} src={banner.imageUrl} alt="" draggable={false} />}
                  {banner.title && <span className="cz-banner-title">{banner.title}</span>}
                </button>
                {banners.length > 1 && (
                  <div className="cz-banner-dots" role="tablist" aria-label={t("cosm.home.banners")}>
                    {banners.map((b, i) => (
                      <button key={b.id} type="button" role="tab" aria-selected={i === bannerAt % banners.length} aria-label={b.title || b.alt} onClick={() => setBannerAt(i)} />
                    ))}
                  </div>
                )}
              </div>
            )}
            {cols.length > 0 && (
              <div className="fc-col-row" role="list" aria-label={t("cosm.home.collections")}>
                {cols.map((c) => (
                  <button key={c.slug} type="button" role="listitem" className="fc-col-chip" onClick={() => setHomeCol(c.slug)}>
                    <Icon name="layers" size={13} />
                    {c.title}
                  </button>
                ))}
              </div>
            )}
            {rowItems.length ? (
              <>
                <div className="cz-section-head">
                  <h3 className="cz-section-title">{curated ? t("cosm.home.picked") : t("cosm.home.newest")}</h3>
                  {seeAllCat && (
                    <button type="button" className="cz-section-link" onClick={() => goStore(seeAllCat)}>
                      {t("cosm.empty.seeAll", { kind: inSentence(t(categoryById(seeAllCat).label)) })}
                      <Icon name="chevronRight" size={13} />
                    </button>
                  )}
                </div>
                {tiles(rowItems, curated ? t("cosm.home.picked") : t("cosm.home.newest"))}
              </>
            ) : heroItem ? null : (
              <EmptyState icon="bag" title={t("cosm.home.empty")} body={t("cosm.home.emptyBody")} />
            )}
          </div>
        </div>
      );
    }
    return (
      <div className="fc-store-page">
        <div className="fc-controls">
          {kindCollections.length > 1 && <Dropdown label={t("cosm.collection.label")} value={collection} onChange={setCollection} className="fc-select" options={kindCollections} />}
          <Search value={query} onChange={setQuery} placeholder={t("cosm.searchKind", { kind: inSentence(t(categoryById(storeTab as KindCategoryId).label)) })} />
          {sortSelect}
        </div>
        <div className="fc-scroll cz-scroll">{tiles(kindList, t(categoryById(storeTab).label))}</div>
      </div>
    );
  })();

  // ---------- the preview panel ----------
  /** The item the panel is about: what is tried on, else what this category has on. */
  const wornHere = cosKind && cosKind !== "emotes" ? (STORE_SLOTS.map((s) => shown[s]).find((i) => i && categoryOf(i) === cosKind) ?? null) : null;
  const focusItem: StoreItem | null = mode === "store" ? detail : selection?.kind === "item" ? selection.item : selection === null ? wornHere : null;
  // One primary per view, the panel's (Equip, Buy, Apply) or an empty kind's Try on: the sidebar's Open Flint Store is a
  // quiet outline button (1.0.9 v2).

  // A row for each slot with something on it, the same rows in the Wardrobe and the Store: never an empty slot (owner
  // checklist 12-20). Nothing on: no rows. The Store's item view has none: its stage gets the room.
  // The item the panel below already names isn't named again in a row (review v4, P2-5: "Crimson Bloom" twice).
  const wellSlots = STORE_SLOTS.filter((slot) => !!shown[slot] && !(mode === "cosmetics" && focusItem && shown[slot]?.cosmeticId === focusItem.cosmeticId));
  const slotStrip = (mode === "store" && detail) || !wellSlots.length ? null : (
    <ul className="cz-slots" aria-label={t("wardrobe.loadout.wearing")}>
      {wellSlots.map((slot) => {
        const item = shown[slot];
        const label = t(SLOT_SHORT[slot]);
        const active = mode === "cosmetics" ? cosKind === SLOT_CATEGORY[slot] : !!detail && slotOf(detail) === slot;
        return (
          <li key={slot}>
            <Tooltip label={item ? `${t(SLOT_LABELS[slot])} · ${shownName(item)}` : t(SLOT_LABELS[slot])} side="top">
              <button
                type="button"
                className={`cz-slot ${item ? "is-filled" : ""} ${active ? "is-active" : ""}`}
                aria-label={item ? `${t(SLOT_LABELS[slot])}: ${shownName(item)}` : t(SLOT_LABELS[slot])}
                onClick={() => {
                  // A worn item opens its category with it selected (Unequip is then one click); an empty slot, its category.
                  const worn = owned.get(inventory.equipped[slot] ?? "") ?? null;
                  goCos(SLOT_CATEGORY[slot]);
                  if (worn) setSelection({ kind: "item", item: worn });
                }}
              >
                {/* The slot and what is on it, in words: the stage above already shows it worn. */}
                <span className="cz-slot-label">{label}</span>
                <span className="cz-slot-value">{item ? shownName(item) : null}</span>
              </button>
            </Tooltip>
          </li>
        );
      })}
    </ul>
  );

  const panelInfo = (() => {
    if (mode === "store") {
      if (!detail)
        return (
          <div className="cz-info">
            <p className="cz-info-note">{t("cosm.store.tryHint")}</p>
          </div>
        );
      return (
        <StoreItemInfo
          uuid={uuid}
          item={detail}
          owned={owned.has(detail.cosmeticId)}
          equipped={owned.has(detail.cosmeticId) && isEquipped(inventory, detail)}
          inventory={inventory}
          pending={pending}
          readOnly={readOnly}
          motion={motion}
          balance={balance}
          card={cards.find((c) => c.reward.cosmeticId === detail.cosmeticId) ?? null}
          community={community}
          partners={partners}
          onClear={() => setDetail(null)}
          onCreator={openCreator}
          onToggle={toggle}
          onBuy={setBuying}
          onGift={setGifting}
          onStore={(it) => onOpenStore(it.kind, it.slug || undefined)}
          onGetMerit={() => onOpenUrl(`${storeUrl.replace(/\/+$/, "")}/merit/`)}
          onSetEmotes={onSetEmotes}
        />
      );
    }
    return (
      <LoadoutInfo
        uuid={uuid}
        selection={selection}
        focus={focusItem}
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
        onSkinApplied={props.onSkinApplied}
        library={library}
        capeOn={capeOn}
        capeHider={capeHider}
        canSaveOutfit={STORE_SLOTS.some((s) => inventory.equipped[s]) && outfits.length < MAX_OUTFITS}
        onSaveOutfit={saveOutfit}
        onClear={() => setSelection(null)}
      />
    );
  })();

  // The partners list is rows of creators, nothing to try on: it takes the whole width (the player comes back in a storefront).
  const partnersList = mode === "store" && storeTab === "partners" && !creator && !detail;
  const preview = (
    <aside className={`cz-preview ${mode === "store" && !detail ? "is-idle" : ""}`} aria-label={t("cosm.yourPlayer")}>
      <div className="cz-stage wd-stage" data-swap={capeSwap ?? undefined}>
        {stage}
      </div>
      {/* One bar under the stage, never over the player: the view tools (Back | Front, Turn, Pause) StorePreview puts in
          it. Always the player wearing it: no "item only" view (owner ruling 12-20, one picture per item). */}
      <div className="cz-stage-bar">
        <div ref={setToolsHost} className="cz-stage-bar-tools" />
      </div>
      {mode === "store" && !detail && slotStrip && <span className="cz-info-label cz-slots-head">{t("cosm.yourPlayer")}</span>}
      {slotStrip}
      {panelInfo}
    </aside>
  );

  // ---------- frame ----------
  const extra = cosTab in { outfits: 1, skins: 1, badges: 1 } ? EXTRA_TABS.find((x) => x.id === cosTab)! : null;
  const title =
    mode === "cosmetics"
      ? t(extra ? extra.label : categoryById(cosTab as CategoryId).label)
      : storeTab === "home"
        ? t("cosm.home.featured")
        : storeTab === "partners"
          ? t("cosm.partners.title")
          : t(categoryById(storeTab).label);
  const subtitle =
    mode === "cosmetics"
      ? cosKind
        ? ownedIn.length
          ? t("cosm.head.owned", { count: ownedIn.length })
          : t("cosm.head.noneYet")
        : cosTab === "outfits"
          ? t("cosm.head.outfits")
          : cosTab === "skins"
            ? t("cosm.head.skins")
            : t("cosm.head.badges")
      : storeTab === "home"
        ? t("cosm.head.featured")
        : storeTab === "partners"
          ? t("cosm.head.partners")
          : t("cosm.head.forSale", { count: inStore.filter((i) => categoryOf(i) === storeTab).length });

  const groups =
    mode === "cosmetics"
      ? [
          // 1.0.9 v2: a kind with nothing in it isn't listed (capes always are: "No cape" is a choice), unless it is open.
          { label: t("cosm.side.wear"), items: KIND_CATEGORIES.filter((id) => id === "capes" || id === cosTab || ownedCount(id) > 0).map((id) => ({ id, label: t(categoryById(id).label), count: ownedCount(id) })) },
          { label: t("cosm.side.yours"), items: EXTRA_TABS.map((x) => ({ id: x.id, label: t(x.label), count: x.id === "outfits" ? outfits.length || undefined : undefined })) },
        ]
      : (() => {
          const browse = [
            { id: "home", label: t("cosm.home.featured") },
            { id: "partners", label: t("cosm.partners.title"), count: creators?.available ? creators.creators.length : undefined },
          ];
          const cats = KIND_CATEGORIES.map((id) => ({ id, label: t(categoryById(id).label), count: inStore.filter((i) => categoryOf(i) === id).length })).filter((c) => c.count > 0 || c.id === storeTab);
          // One category needs no "Categories" header: it sits under Browse.
          return cats.length > 1
            ? [
                { label: t("cosm.side.browse"), items: browse },
                { label: t("cosm.side.categories"), items: cats },
              ]
            : [{ label: t("cosm.side.browse"), items: [...browse, ...cats] }];
        })();

  const modeSwitch = (
    <div className="cz-modes" role="tablist" aria-label={t("cosm.modes")}>
      <button type="button" role="tab" aria-selected={mode === "cosmetics"} className={`cz-mode ${mode === "cosmetics" ? "is-active" : ""}`} onClick={() => goCos(cosTab)}>
        {t("cosm.mode.wardrobe")}
      </button>
      <button type="button" role="tab" aria-selected={mode === "store"} className={`cz-mode ${mode === "store" ? "is-active" : ""}`} onClick={() => goStore(storeTab)}>
        {t("cosm.mode.store")}
      </button>
    </div>
  );

  const shownBalance = frame.balance !== undefined ? frame.balance : balance;
  const meritCard = (
    <div className="cz-merits">
      <div className="cz-merits-row">
        <MeritIcon size={22} />
        <span className="cz-merits-text">
          <strong className={`numeric ${frame.balanceStale ? "is-stale" : ""}`}>{shownBalance === null ? "—" : grouped(shownBalance)}</strong>
          <span>{shownBalance === null ? t("cosm.side.merits") : meritWord(t("store.merit.amount", { count: shownBalance }))}</span>
        </span>
        <Button size="sm" variant="secondary" onClick={onOpenMerit}>
          {t("cosm.side.history")}
        </Button>
      </div>
      <DailyCheckIn wallet={wallet} />
      <Button className="cz-merits-store" variant="secondary" iconRight="external" onClick={() => onOpenStore()}>
        {t("store.summary.openStore")}
      </Button>
    </div>
  );

  return (
    <PlayerSkinProvider skin={skin.dataUrl} slim={skin.model === "slim"}>
    <div className={`cz is-${mode}`}>
      <PageSidebar
        title={t("store.title")}
        onBack={frame.onBack ?? (() => {})}
        backLabel={t("common.back")}
        top={modeSwitch}
        groups={groups}
        active={mode === "cosmetics" ? cosTab : storeTab}
        onSelect={(id) => (mode === "cosmetics" ? goCos(id as CosTab) : goStore(id as StoreTab))}
        footer={meritCard}
      />
      <section className="cz-main">
        <header className="cz-head">
          <div className="cz-head-text">
            <div className="cz-head-title">
              <h1>{title}</h1>
              {frame.titleChip}
            </div>
            <p>{subtitle}</p>
          </div>
          {/* The page's own actions ("⋯") sit beside its title; the app's top bar keeps only the bell, the account and Update
              (owner checklist 12-20, launcher audit G8). The daily reward is a row in the Merit card. */}
          {frame.actions && <div className="cz-head-actions">{frame.actions}</div>}
        </header>
        {frame.notice}
        <div className={`cz-body${partnersList ? " is-wide" : ""}`}>
          <div className="cz-content" key={`${mode}:${mode === "cosmetics" ? cosTab : storeTab}:${creator ?? ""}:${homeCol ?? ""}`}>
            {mode === "cosmetics" ? cosList : storeBody}
          </div>
          {!partnersList && preview}
        </div>
      </section>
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
    </PlayerSkinProvider>
  );
}

/**
 * The Store's featured hero (1.0.9 v2, redesign-109 10-store-v2 / app cosmetics-store-v2): the studio stage with the cape
 * alone and on the mannequin on the right; on the left a chip (the banner or collection), the name, who made it, the price
 * with the real Merit star (46 px) and the money price, then View (primary) and Try on.
 */
function CapeHero({ uuid, item, chip, owned, onView, onTry, dots }: { uuid: string; item: StoreItem; chip: string; owned: boolean; onView: () => void; onTry: () => void; dots: ReactNode }) {
  const t = useT();
  const p = priceLine(item);
  return (
    <section className="cz-hero cz-hero2" aria-label={shownName(item)}>
      <CapeHeroArt uuid={uuid} item={item} />
      <div className="cz-hero2-text">
        <span className="cz-hero2-meta">
          <span className="cz-hero2-chip">
            {chip}
          </span>
          {(item.limitedEdition || (item.seasonal && item.seasonLabel)) && <span className="cz-hero2-when">{item.limitedEdition ? t("cosm.fact.limited") : item.seasonLabel}</span>}
        </span>
        <h2 className="cz-hero2-title">{shownName(item)}</h2>
        <span className="cz-hero2-by">{[slotOf(item) ? t(SLOT_LABELS[slotOf(item)!]) : t(categoryById(categoryOf(item)).label), item.creator ? t("cosm.byCreator", { name: item.creator.displayName }) : null].filter(Boolean).join(" · ")}</span>
        {owned ? (
          <span className="cz-hero2-owned">
            {t("cosm.item.owned")}
          </span>
        ) : p.merit !== null ? (
          <span className="cz-hero2-price" aria-label={t("store.merit.amount", { count: p.merit })}>
            <MeritIcon size={23} />
            <strong>{grouped(p.merit)}</strong>
            {p.listMerit !== null && <s>{grouped(p.listMerit)}</s>}
            {p.money && <span className="cz-hero2-money">· {p.money}</span>}
          </span>
        ) : p.money ? (
          <span className="cz-hero2-price">
            <strong>{p.money}</strong>
            {p.listMoney && <s>{p.listMoney}</s>}
          </span>
        ) : null}
        <div className="cz-hero2-actions">
          <Button variant="primary" onClick={onView}>
            {t("cosm.hero.view")}
          </Button>
          <Button variant="secondary" onClick={onTry}>
            {t("cosm.tryOn")}
          </Button>
        </div>
      </div>
      {dots}
    </section>
  );
}

/** "No cape": the first Capes tile. A click shows the player without a cape; Take off (or a double click) hides it. */
function NoCapeTile({ skin, slim, selected, worn, pending, onSelect, onWear }: { skin: string | null; slim: boolean; selected: boolean; worn: boolean; pending: boolean; onSelect: () => void; onWear: () => void }) {
  const t = useT();
  const state = pending ? "busy" : "by";
  return (
    <div className={`wd-card fc-tile cz-tile cz-none ${selected ? "is-selected" : ""} ${worn ? "is-equipped" : ""}`} data-card>
      <button type="button" className="fc-tile-hit cz-tile-hit" aria-pressed={selected} onClick={onSelect} onDoubleClick={onWear}>
        <span className="cz-tile-art">
          {skin ? (
            <PlayerStudio skin={skin} slim={slim} />
          ) : (
            <span className="cz-none-art" aria-hidden>
              <Icon name="ban" size={30} />
              <span>{t("cosm.noCape.hint")}</span>
            </span>
          )}
          {worn && !pending && (
            <span className="cz-tags">
              <span className="cz-tag is-equipped">
                <Icon name="check" size={11} />
                {t("wardrobe.card.equipped")}
              </span>
            </span>
          )}
        </span>
        <span className="cz-tile-foot">
          <span className="cz-tile-name">{t("cosm.noCape.title")}</span>
          <span key={state} className={`cz-tile-state is-${state}`}>
            {state === "busy" ? (
              <>
                <Spinner size={11} />
                {t("store.inventory.updating")}
              </>
            ) : (
              t("cosm.noCape.body")
            )}
          </span>
        </span>
      </button>
    </div>
  );
}

/**
 * A kind the account owns nothing of yet: never a lonely empty page. What the kind is, then the Store's items of that kind
 * (the newest first) to try on, with their prices; else the way to the Store.
 */
function EmptyKind({ category, items, uuid, motion, balance, onTry, onShop }: { category: KindCategoryId; items: StoreItem[]; uuid: string; motion: boolean; balance: number | null; onTry: (item: StoreItem) => void; onShop: () => void }) {
  const t = useT();
  const meta = categoryById(category);
  const inStore = useMemo(() => shopList(items.filter((i) => i.shop && categoryOf(i) === category), { category: null, query: "", collection: "all", sort: "newest" }), [items, category]);
  const top = inStore[0] ?? null;
  if (!top)
    return (
      <div className="cz-scroll fc-scroll">
        <EmptyState
          icon={meta.icon}
          title={meta.empty ? t(meta.empty) : t("cosm.none.title")}
          body={t("cosm.none.body")}
          action={
            <Button variant="secondary" onClick={onShop}>
              {t("cosm.none.shop")}
            </Button>
          }
        />
      </div>
    );
  const p = priceLine(top);
  const enough = p.merit !== null && balance !== null && balance >= p.merit;
  return (
    <div className="cz-scroll fc-scroll cz-empty">
      <section className="cz-feature" aria-labelledby="cz-feature-name">
        <button type="button" className="cz-feature-art" onClick={() => onTry(top)} aria-label={t("cosm.tryOnNamed", { name: shownName(top) })}>
          <StudioArt uuid={uuid} item={top} kind="card" motion={motion} />
        </button>
        <div className="cz-feature-text">
          <span className="cz-tag">
            {t("cosm.empty.inStore")}
          </span>
          <h3 id="cz-feature-name">{shownName(top)}</h3>
          <span className="cz-feature-by">
            {[t(meta.label), top.creator ? t("cosm.byCreator", { name: top.creator.displayName }) : null].filter(Boolean).join(" · ")}
          </span>
          <PriceTag item={top} size="lg" />
          {p.merit !== null && balance !== null && (
            <span className={`cz-feature-note ${enough ? "is-ok" : ""}`}>
              <Icon name={enough ? "check" : "info"} size={13} />
              {enough ? t("cosm.empty.enough", { amount: grouped(balance) }) : t("cosm.buy.needMore", { count: p.merit - balance })}
            </span>
          )}
          <div className="cz-feature-actions">
            <Button variant="primary" onClick={() => onTry(top)}>
              {t("cosm.tryOn")}
            </Button>
            <Button variant="secondary" onClick={onShop}>
              {t("cosm.empty.seeAll", { kind: inSentence(t(meta.label)) })}
            </Button>
          </div>
        </div>
      </section>
      {inStore.length > 1 && (
        <>
          <h3 className="cz-section-title">{t("cosm.empty.popular")}</h3>
          <div className="cz-mini-grid">
            {inStore.slice(1, 7).map((item) => (
              <StoreTile key={item.cosmeticId} uuid={uuid} item={item} owned={false} motion={false} onOpen={onTry} />
            ))}
          </div>
        </>
      )}
    </div>
  );
}

/** Partners before the Store has storefronts: a polished "coming soon", never a missing tab. */
function PartnersSoon({ onBecome }: { onBecome: () => void }) {
  const t = useT();
  return (
    <section className="fc-soon" aria-labelledby="fc-soon-title">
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

/** Under the preview in the wardrobe: what is shown, and the one thing to do with it (Equip, Unequip, Apply, Save outfit). */
function LoadoutInfo({
  uuid,
  selection,
  focus,
  inventory,
  pending,
  readOnly,
  motion,
  variant,
  onVariant,
  cards,
  community,
  onWear,
  onSkinApplied,
  onSetEmotes,
  library,
  capeOn,
  capeHider,
  canSaveOutfit,
  onSaveOutfit,
  onClear,
}: {
  uuid: string;
  selection: Selection;
  focus: StoreItem | null;
  inventory: StoreInventory;
  pending: Wearing;
  readOnly: boolean;
  motion: boolean;
  variant: "classic" | "slim";
  onVariant: (v: "classic" | "slim") => void;
  cards: RewardCard[];
  community: CommunityProps | null;
  onWear: (slot: StoreSlot, cosmeticId: string | null) => void;
  onSkinApplied: () => Promise<void>;
  onSetEmotes: (edit: WheelEdit) => Promise<void>;
  library: ReturnType<typeof useSkinLibrary>;
  capeOn: boolean;
  /** A worn item that hides the cape in game, said under a cape with a way to take it off. */
  capeHider: StoreItem | null;
  canSaveOutfit: boolean;
  onSaveOutfit: () => void;
  onClear: () => void;
}) {
  const t = useT();
  // Save outfit is the panel's main action (the accent fill) unless Equip is beside it as the primary.
  const saveButton = (primary = true) => (
    <Button variant={primary ? "primary" : "secondary"} disabled={!canSaveOutfit} onClick={onSaveOutfit}>
      {t("wardrobe.outfits.save")}
    </Button>
  );

  if (selection?.kind === "skin")
    return (
      <div className="cz-info">
        <span className="cz-info-label">{t("wardrobe.cat.skins")}</span>
        <div className="cz-info-name">
          <span className="cz-info-art">
            <SkinFront src={library.pngs[selection.skin.id] ?? null} slim={variant === "slim"} />
          </span>
          <span>
            <strong>{selection.skin.name}</strong>
            <span className="cz-info-meta">{selection.skin.source === "username" ? t("wardrobe.skins.fromUser", { name: selection.skin.origin }) : selection.skin.source === "file" ? t("wardrobe.skins.fromFile") : t("wardrobe.skins.fromUrl")}</span>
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
        <div className="cz-info-actions">
          <Button
            variant="primary"
            icon="upload"
            loading={library.applying === selection.skin.id}
            onClick={() => void library.apply(selection.skin, variant).then(async (ok) => { if (ok) await onSkinApplied(); })}
          >
            {t("skins.change.apply")}
          </Button>
        </div>
        <p className="cz-info-note">{t("wardrobe.skins.applyNote")}</p>
      </div>
    );

  if (selection?.kind === "outfit") {
    const items = outfitItems(selection.outfit, inventory);
    return (
      <div className="cz-info">
        <span className="cz-info-label">{t("wardrobe.cat.outfits")}</span>
        <h3 className="cz-info-title">{selection.outfit.name}</h3>
        <span className="cz-info-meta">{t("wardrobe.outfits.items", { count: items.length })}</span>
        <p className="cz-info-note">{t("wardrobe.outfits.wearHint")}</p>
      </div>
    );
  }

  if (selection?.kind === "nocape")
    return (
      <div className="cz-info">
        <span className="cz-info-label">{capeOn ? t("cosm.tryingOn") : t("wardrobe.card.equipped")}</span>
        <h3 className="cz-info-title">{t("cosm.noCape.title")}</h3>
        <span className="cz-info-meta">{t("cosm.noCape.body")}</span>
        <div className="cz-info-actions">
          {capeOn ? (
            <Button variant="primary" disabled={readOnly} loading={!!pending && pending.slot === "cape"} onClick={() => onWear("cape", null)}>
              {t("cosm.noCape.takeOff")}
            </Button>
          ) : (
            saveButton()
          )}
        </div>
      </div>
    );

  if (focus) {
    const item = focus;
    const slot = slotOf(item);
    const kind = kindOf(item.kind);
    const equipped = isEquipped(inventory, item);
    const card = cards.find((c) => c.reward.cosmeticId === item.cosmeticId) ?? null;
    const isPending = !!pending && pending.slot === slot;
    const kindLabel = slot ? t(SLOT_LABELS[slot]) : kind === "emote" ? t("wardrobe.cat.emotes") : t("wardrobe.cat.more");
    return (
      <div className="cz-info">
        <div className="cz-info-head">
          <span key={equipped ? "on" : "try"} className={`cz-info-label ${equipped ? "is-on" : ""}`}>
            {item.listed ? t("store.rewards.status.locked") : equipped ? t("wardrobe.card.equipped") : t("cosm.tryingOn")}
          </span>
          {selection?.kind === "item" && <IconButton icon="x" size="sm" label={t("cosm.stopTrying")} onClick={onClear} />}
        </div>
        <h3 className="cz-info-title" title={item.name}>
          {shownName(item)}
        </h3>
        <span className="cz-info-meta">{[item.creator ? t("cosm.byCreator", { name: item.creator.displayName }) : null, kindLabel, itemMeta(item, t)].filter(Boolean).join(" · ")}</span>
        {item.giftMessage && <p className="wd-gift-note">{t("store.tile.giftMessage", { message: item.giftMessage })}</p>}
        {item.listed && card ? (
          <RewardPanel card={card} community={community} />
        ) : item.listed ? (
          <p className="cz-info-note">{t("wardrobe.locked.note")}</p>
        ) : kind === "emote" ? (
          <div className="cz-info-actions">
            <WheelButton uuid={uuid} inventory={inventory} item={item} readOnly={readOnly} motion={motion} onSet={onSetEmotes} />
          </div>
        ) : slot ? (
          <div className="cz-info-actions">
            <Button variant={equipped ? "secondary" : "primary"} disabled={readOnly} loading={isPending} onClick={() => onWear(slot, equipped ? null : item.cosmeticId)}>
              {equipped ? t("wardrobe.unequip") : t("wardrobe.equip")}
            </Button>
            {saveButton(equipped)}
          </div>
        ) : (
          <p className="cz-info-note">{t("wardrobe.more.note")}</p>
        )}
        {item.asset?.model?.hidesCape && <p className="cz-info-note">{t("wardrobe.hidesCape")}</p>}
        {kind === "cape" && capeHider && slotOf(capeHider) && (
          <p className="cz-info-note cz-cape-hidden" role="note">
            <span>
              {t("wardrobe.capeHiddenBy", { name: shownName(capeHider) })}{" "}
              <button type="button" className="cz-text-link" disabled={readOnly || (!!pending && pending.slot === slotOf(capeHider))} onClick={() => onWear(slotOf(capeHider)!, null)}>
                {t("wardrobe.takeOff", { name: shownName(capeHider) })}
              </button>
            </span>
          </p>
        )}
        {kind === "emote" && <p className="cz-info-note">{t("wardrobe.emotes.inGame")}</p>}
      </div>
    );
  }

  // Nothing selected and nothing of this category on: what to do next.
  const anything = STORE_SLOTS.some((s) => inventory.equipped[s]);
  return (
    <div className="cz-info">
      <span className="cz-info-label">{t("cosm.yourPlayer")}</span>
      <p className="cz-info-note">{anything ? t("cosm.pickHint") : t("wardrobe.loadout.nothing")}</p>
      {anything && <div className="cz-info-actions">{saveButton()}</div>}
    </div>
  );
}

/** An item's description: two lines, with More / Less when the text runs longer (never a silent cut). */
function ItemDescription({ text }: { text: string }) {
  const t = useT();
  const ref = useRef<HTMLParagraphElement>(null);
  const [open, setOpen] = useState(false);
  // Closed, a long text is cut at a word that fits its two lines, without the sentence's own full stop or comma before
  // the ellipsis (never "background.…").
  const [cut, setCut] = useState<string | null>(null);
  useEffect(() => {
    const el = ref.current;
    if (!el || open) return;
    const fit = () => {
      const lines = parseFloat(getComputedStyle(el).lineHeight) * 2 || 42;
      const probe = el.cloneNode(false) as HTMLParagraphElement;
      probe.setAttribute("aria-hidden", "true");
      Object.assign(probe.style, { position: "absolute", visibility: "hidden", display: "block", webkitLineClamp: "unset", width: `${el.clientWidth}px`, height: "auto", overflow: "visible" });
      el.parentElement!.appendChild(probe);
      const fits = (s: string) => {
        probe.textContent = s;
        return probe.scrollHeight <= lines + 1;
      };
      if (fits(text)) {
        setCut(null);
      } else {
        const ends = [...text.matchAll(/\s+/g)].map((m) => m.index!);
        const shortened = (i: number) => `${text.slice(0, ends[i]).replace(/[\s.,;:!?…–—-]+$/u, "")}…`;
        let lo = 0;
        let hi = ends.length - 1;
        while (lo < hi) {
          const mid = Math.ceil((lo + hi) / 2);
          if (fits(shortened(mid))) lo = mid;
          else hi = mid - 1;
        }
        setCut(ends.length ? shortened(lo) : null);
      }
      probe.remove();
    };
    fit();
    let width = el.clientWidth;
    const watch = new ResizeObserver(() => {
      if (el.clientWidth !== width) {
        width = el.clientWidth;
        fit();
      }
    });
    watch.observe(el);
    return () => watch.disconnect();
  }, [text, open]);
  return (
    <div className={`cz-info-descwrap${open ? " is-open" : ""}`}>
      <p ref={ref} className="cz-info-desc">
        {open || !cut ? text : cut}
      </p>
      {(cut || open) && (
        <button type="button" className="cz-info-more" aria-expanded={open} onClick={() => setOpen((o) => !o)}>
          {open ? t("cosm.info.less") : t("cosm.info.more")}
        </button>
      )}
    </div>
  );
}

/** Under the preview in the Store: the item tried on, its facts and price, Buy (Merit, in the app) or the website, Gift. */
function StoreItemInfo({
  uuid,
  item,
  owned,
  equipped,
  inventory,
  pending,
  readOnly,
  motion,
  balance,
  card,
  community,
  partners,
  onClear,
  onCreator,
  onToggle,
  onBuy,
  onGift,
  onStore,
  onGetMerit,
  onSetEmotes,
}: {
  uuid: string;
  item: StoreItem;
  owned: boolean;
  equipped: boolean;
  inventory: StoreInventory;
  pending: Wearing;
  readOnly: boolean;
  motion: boolean;
  balance: number | null;
  card: RewardCard | null;
  community: CommunityProps | null;
  partners: boolean;
  onClear: () => void;
  onCreator: (handle: string) => void;
  onToggle: (item: StoreItem) => void;
  onBuy: (item: StoreItem) => void;
  onGift: (item: StoreItem) => void;
  onStore: (item: StoreItem) => void;
  onGetMerit: () => void;
  onSetEmotes: (edit: WheelEdit) => Promise<void>;
}) {
  const t = useT();
  const p = priceLine(item);
  const short = p.merit !== null && balance !== null && balance < p.merit;
  const slot = slotOf(item);
  // 1.0.9 v2: "Cape · by Defox" (the slot's own word), the facts as chips over the name; On me / Item only sits on the stage.
  const kindLabel = slot ? t(SLOT_LABELS[slot]) : t(categoryById(categoryOf(item)).label);
  return (
    <div className="cz-info cz-info2">
      <div className="cz-info2-body">
        <div className="cz-info-head">
          <span className="cz-info-tags">
            <ItemTags item={item} equipped={equipped} />
            {owned && !equipped && <span className="cz-tag">{t("cosm.item.owned")}</span>}
          </span>
        </div>
        {/* The x sits in the title row, top right (review v4 P2-4): never a row of its own. */}
        <div className="cz-info-titlerow">
          <h3 className="cz-info-title" title={item.name}>
            {shownName(item)}
          </h3>
          <IconButton icon="x" size="sm" label={t("cosm.stopTrying")} onClick={onClear} />
        </div>
        <span className="cz-info-meta cz-info-by">
          {kindLabel}
          {item.creator && (
            <>
              <span aria-hidden>·</span>
              <Byline item={item} onOpen={partners ? onCreator : undefined} />
            </>
          )}
        </span>
        {item.description && <ItemDescription key={item.cosmeticId} text={item.description} />}
      </div>
      {/* The purchase block is the panel's foot: it never scrolls or clips; only the stage and the text above give way. */}
      <div className="cz-info2-foot">
      {owned ? (
        <div className="cz-info-actions">
          {slot && (
            <Button variant={equipped ? "secondary" : "primary"} disabled={readOnly} loading={!!pending && pending.slot === slot} onClick={() => onToggle(item)}>
              {equipped ? t("wardrobe.unequip") : t("wardrobe.equip")}
            </Button>
          )}
          {!slot && kindOf(item.kind) === "emote" && <WheelButton uuid={uuid} inventory={inventory} item={item} readOnly={readOnly} motion={motion} onSet={onSetEmotes} />}
        </div>
      ) : card && !item.shop ? (
        <RewardPanel card={card} community={community} />
      ) : (
        <>
          {/* The price: the real Merit star, the price, the list price struck, the money price on the right. */}
          <div className="cz-price2">
            {p.merit !== null ? (
              <span className="cz-price2-merit" aria-label={t("store.merit.amount", { count: p.merit })}>
                <MeritIcon size={23} />
                <strong>{grouped(p.merit)}</strong>
                {p.listMerit !== null && <s>{grouped(p.listMerit)}</s>}
                {p.markdown > 0 && <span className="cz-cprice-off">−{p.markdown}%</span>}
              </span>
            ) : (
              <span className="cz-price2-merit">
                <strong>{p.money}</strong>
                {p.listMoney && <s>{p.listMoney}</s>}
              </span>
            )}
            {p.merit !== null && p.money && <span className="cz-price2-money">{p.money}</span>}
          </div>
          {p.merit !== null && balance !== null && (
            <div className="cz-meter">
              <span className="cz-meter-text">
                {short ? t("cosm.buy.haveNeed", { count: balance, amount: grouped(p.merit - balance) }) : t("cosm.buy.afterLine", { before: grouped(balance), after: grouped(balance - p.merit) })}
              </span>
            </div>
          )}
          <div className="cz-info-actions cz-buy-row">
            {p.merit !== null && !short ? (
              <Button variant="primary" className="fc-btn-buy" disabled={readOnly} onClick={() => onBuy(item)}>
                <MeritIcon size={23} />
                {t("cosm.buy.now")}
              </Button>
            ) : (
              <Button variant="primary" className="fc-btn-buy" iconRight="external" onClick={() => onStore(item)}>
                {p.money ? t("cosm.buy.for", { price: p.money }) : t("cosm.buy.website")}
              </Button>
            )}
            <IconButton icon="gift" label={t("cosm.gift.button")} onClick={() => onGift(item)} />
          </div>
          {short ? (
            <button type="button" className="cz-getmerit" onClick={onGetMerit}>
              {t("cosm.buy.getMore")}
              <Icon name="external" size={13} />
            </button>
          ) : (
            p.merit !== null &&
            p.money && (
              <button type="button" className="cz-getmerit" onClick={() => onStore(item)}>
                {t("cosm.getInStoreFor", { price: p.money })}
                <Icon name="external" size={13} />
              </button>
            )
          )}
        </>
      )}
      </div>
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
        {state.busy && <Spinner size={11} />}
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
