import { memo, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import meritStar from "../../assets/brand/merit-star-23.png";
import meritStar2x from "../../assets/brand/merit-star-46.png";
import meritStar3x from "../../assets/brand/merit-star-69.png";
import { balanceAfter, buyOutcome, giftItemLink, grouped, isNew, newIdempotencyKey, priceLine, type BuyOutcome } from "../../lib/cosmeticsShop";
import { categoryById, categoryOf } from "../../lib/cosmeticTypes";
import { useT } from "../../lib/i18n";
import { shownName } from "../../lib/storePage";
import type { StoreItem } from "../../lib/storeSync";
import { isAnimated, itemSource, type ItemSource } from "../../lib/wardrobe";
import { storeBuy } from "../../lib/storeApi";
import { Button, Checkbox, Spinner } from "../../ui/controls";
import { Icon, type IconName } from "../../ui/Icon";
import { Modal } from "../../ui/overlays";
import { FriendHead } from "../friends/FriendHead";
import { useFriends } from "../friends/FriendsProvider";
import { ItemArt } from "./ItemArt";

/** Flint's Merit star (Flint's own art), sized to the text beside it. */
export function MeritIcon({ size = 16 }: { size?: number }) {
  return <img className="fc-merit-icon" src={meritStar} srcSet={`${meritStar} 1x, ${meritStar2x} 2x, ${meritStar3x} 3x`} width={size} height={size} alt="" draggable={false} />;
}

/** "$5.94 · ◆ 1,615", a sale with its list prices struck through and the markdown; the Merit alone, or the money alone. */
export function PriceTag({ item, size = "sm" }: { item: StoreItem; size?: "sm" | "lg" }) {
  const t = useT();
  const p = priceLine(item);
  if (p.merit === null && !p.money) return <span className="fc-price is-none">{t("wardrobe.card.inStore")}</span>;
  return (
    <span className={`fc-price is-${size}`}>
      {p.money && (
        <span className="fc-price-money">
          {p.listMoney && <s className="fc-price-was">{p.listMoney}</s>}
          {p.money}
        </span>
      )}
      {p.money && p.merit !== null && (
        <span className="fc-price-dot" aria-hidden>
          ·
        </span>
      )}
      {p.merit !== null && (
        <span className="fc-price-merit" aria-label={t("store.merit.amount", { count: p.merit })}>
          <MeritIcon size={size === "lg" ? 26 : 14} />
          {p.listMerit !== null && <s className="fc-price-was">{grouped(p.listMerit)}</s>}
          <strong>{grouped(p.merit)}</strong>
        </span>
      )}
      {p.markdown > 0 && size === "lg" && <span className="fc-sale">−{p.markdown}%</span>}
    </span>
  );
}

const SOURCE_ICON: Record<NonNullable<ItemSource>, { icon: IconName; label: "wardrobe.source.discord" | "wardrobe.source.gift" | "wardrobe.source.creator" | "wardrobe.source.event" }> = {
  discord: { icon: "discord", label: "wardrobe.source.discord" },
  gift: { icon: "gift", label: "wardrobe.source.gift" },
  creator: { icon: "star", label: "wardrobe.source.creator" },
  event: { icon: "sparkle", label: "wardrobe.source.event" },
};

/**
 * One tile of the Feather-style grid: the item on a warm glow with a floor shadow, its chips in a row ABOVE the art (never
 * over it), a lock (closed: not owned; open: owned), NEW, the name, then the price (not owned) or Equip/Equipped (owned)
 * as a clear full-width button. Clicking the tile shows it on Your Player; the button views (shop) or equips (owned).
 */
export const CosmeticTile = memo(function CosmeticTile({
  uuid,
  item,
  owned,
  selected,
  equipped,
  pending,
  motion,
  readOnly,
  onSelect,
  onAction,
}: {
  uuid: string;
  item: StoreItem;
  owned: boolean;
  selected: boolean;
  equipped: boolean;
  pending: boolean;
  motion: boolean;
  readOnly: boolean;
  onSelect: (item: StoreItem) => void;
  /** Owned: equip/unequip; not owned: open the item's page. */
  onAction: (item: StoreItem) => void;
}) {
  const t = useT();
  const [hover, setHover] = useState(false);
  const source = itemSource(item);
  const animated = isAnimated(item) || !!item.animated;
  const reward = !owned && !item.shop;
  const fresh = !owned && isNew(item);
  const name = shownName(item);
  const sourceLabel = source === "gift" && item.giftFrom ? t("store.tile.giftFrom", { name: item.giftFrom }) : source ? t(SOURCE_ICON[source].label) : null;
  const chips = (
    <span className="fc-tile-chips">
      {item.test && <span className="fc-chip is-test">{t("store.tile.test")}</span>}
      {animated && (
        <span className="fc-chip" title={t("store.inventory.animated")}>
          <Icon name="play" size={9} />
        </span>
      )}
      {source && (
        <span className={`fc-chip is-${source}`} title={sourceLabel ?? undefined}>
          <Icon name={SOURCE_ICON[source].icon} size={11} />
        </span>
      )}
      {item.limitedEdition && <span className="fc-chip is-limited">{t("cosm.fact.limited")}</span>}
    </span>
  );
  return (
    <div
      className={`wd-card fc-tile ${selected ? "is-selected" : ""} ${equipped ? "is-equipped" : ""} ${owned ? "is-owned" : "is-shop"}`}
      data-card
      data-id={item.cosmeticId}
      onPointerEnter={() => setHover(true)}
      onPointerLeave={() => setHover(false)}
    >
      <button type="button" className="fc-tile-hit" aria-pressed={selected} aria-label={[name, equipped ? t("wardrobe.card.equipped") : null, sourceLabel].filter(Boolean).join(", ")} title={item.name} onClick={() => onSelect(item)} onDoubleClick={() => onAction(item)}>
        <span className="fc-tile-top">
          {chips}
          <span className={`fc-tile-lock ${owned ? "is-open" : ""}`} aria-hidden>
            <Icon name={owned ? "check" : "lock"} size={12} />
          </span>
        </span>
        <span className="fc-tile-art">
          <ItemArt uuid={uuid} item={item} motion={motion} play={hover || selected} />
        </span>
        {fresh && <span className="fc-new">{t("cosm.new")}</span>}
        <span className="fc-tile-name">{name}</span>
        {!owned && !reward && <PriceTag item={item} />}
        {reward && (
          <span className="fc-price is-none">
            <Icon name="lock" size={11} />
            {t("store.rewards.status.locked")}
          </span>
        )}
      </button>
      {owned ? (
        <button type="button" className={`fc-tile-btn ${equipped ? "is-on" : "is-equip"}`} disabled={readOnly || pending} onClick={() => onAction(item)}>
          {pending ? <Spinner size={11} /> : equipped ? <Icon name="check" size={12} /> : null}
          <span>{pending ? t("store.inventory.updating") : equipped ? t("wardrobe.card.equipped") : t("wardrobe.equip")}</span>
        </button>
      ) : (
        <button type="button" className="fc-tile-btn is-view" onClick={() => onAction(item)}>
          <span>{t("cosm.viewItem")}</span>
          <Icon name="chevronRight" size={13} />
        </button>
      )}
    </div>
  );
});

/**
 * A Store tile: a clean tile (no watermark, glow or floor shadow, as in game), the item centred, its chips (sale, NEW,
 * animated, limited) top-left above the art, then the Merit price chip and the NAME (uppercase, one line, an ellipsis,
 * never split mid-word). Opens the item page.
 */
export const StoreTile = memo(function StoreTile({ uuid, item, owned, motion, onOpen, compact = false }: { uuid: string; item: StoreItem; owned: boolean; motion: boolean; onOpen: (item: StoreItem) => void; compact?: boolean }) {
  const t = useT();
  const [hover, setHover] = useState(false);
  const p = priceLine(item);
  const animated = isAnimated(item) || !!item.animated;
  return (
    <button
      type="button"
      className={`fc-stile ${compact ? "is-compact" : ""} ${owned ? "is-owned" : ""}`}
      data-id={item.cosmeticId}
      title={item.name}
      onClick={() => onOpen(item)}
      onPointerEnter={() => setHover(true)}
      onPointerLeave={() => setHover(false)}
      onFocus={() => setHover(true)}
      onBlur={() => setHover(false)}
    >
      <span className="fc-stile-chips">
        {p.markdown > 0 && <span className="fc-chip is-sale">−{p.markdown}%</span>}
        {isNew(item) && !owned && <span className="fc-chip is-new">{t("cosm.new")}</span>}
        {animated && (
          <span className="fc-chip" title={t("store.inventory.animated")}>
            <Icon name="play" size={9} />
          </span>
        )}
        {item.limitedEdition && <span className="fc-chip is-limited">{t("cosm.fact.limited")}</span>}
        {item.test && <span className="fc-chip is-test">{t("store.tile.test")}</span>}
      </span>
      <span className="fc-stile-art">
        <ItemArt uuid={uuid} item={item} motion={motion} play={hover} />
      </span>
      <span className="fc-stile-foot">
        {owned ? (
          <span className="fc-owned-pill">
            <Icon name="check" size={11} />
            {t("cosm.item.owned")}
          </span>
        ) : !item.shop ? (
          <span className="fc-price is-none">
            <Icon name="lock" size={11} />
            {t("store.rewards.status.locked")}
          </span>
        ) : (
          <PriceTag item={item} />
        )}
        <span className="fc-stile-name">{shownName(item)}</span>
      </span>
    </button>
  );
});

/** The kind's chip ("Capes"). */
export function KindChip({ item }: { item: StoreItem }) {
  const t = useT();
  const c = categoryById(categoryOf(item));
  return (
    <span className="fc-kind-chip">
      <Icon name={c.icon} size={12} />
      {t(c.label)}
    </span>
  );
}

/** The item's facts: Animated, HD, Limited, the season. */
export function FactChips({ item }: { item: StoreItem }) {
  const t = useT();
  const facts: string[] = [];
  if (isAnimated(item) || item.animated) facts.push(t("store.inventory.animated"));
  if (item.hd) facts.push(t("cosm.fact.hd"));
  if (item.limitedEdition) facts.push(t("cosm.fact.limited"));
  if (item.seasonal) facts.push(item.seasonLabel || t("cosm.fact.seasonal"));
  if (!facts.length) return null;
  return (
    <ul className="fc-facts">
      {facts.map((f) => (
        <li key={f}>{f}</li>
      ))}
    </ul>
  );
}

/** A creator's 20px avatar and name; opens their storefront when there is one to open. */
export function Byline({ item, onOpen }: { item: StoreItem; onOpen?: (handle: string) => void }) {
  const t = useT();
  // An avatar that can't load (changed or deleted) shows the creator's initial, never a broken picture.
  const [broken, setBroken] = useState<string | null>(null);
  const c = item.creator;
  if (!c) return <span className="fc-byline is-flint">{t("cosm.byFlint")}</span>;
  const avatar = c.avatarUrl;
  const body = (
    <>
      {avatar && broken !== avatar ? <img src={avatar} alt="" className="fc-byline-avatar" loading="lazy" onError={() => setBroken(avatar)} /> : <span className="fc-byline-avatar is-empty">{c.displayName.slice(0, 1)}</span>}
      <span className="fc-byline-name">{t("cosm.byCreator", { name: c.displayName })}</span>
    </>
  );
  return onOpen ? (
    <button type="button" className="fc-byline" onClick={() => onOpen(c.handle)}>
      {body}
    </button>
  ) : (
    <span className="fc-byline">{body}</span>
  );
}

/**
 * The money and gift actions every not-owned item has: "Buy with Merit" (in the app, when it has a Merit price), "Get in
 * Flint Store" (money, the item's own page) and "Gift to Player".
 */
export function ShopActions({
  item,
  balance,
  layout,
  readOnly,
  onBuy,
  onStore,
  onGift,
  extra,
}: {
  item: StoreItem;
  balance: number | null;
  layout: "panel" | "detail";
  readOnly: boolean;
  onBuy: (item: StoreItem) => void;
  onStore: (item: StoreItem) => void;
  onGift: (item: StoreItem) => void;
  extra?: ReactNode;
}) {
  const t = useT();
  const p = priceLine(item);
  const after = balanceAfter(balance, p.merit);
  const short = after !== null && after < 0;
  return (
    <div className={`fc-actions is-${layout}`}>
      <div className="fc-actions-price">
        <PriceTag item={item} size="lg" />
        <span className="fc-actions-note">{p.merit !== null && after !== null ? (short ? t("cosm.buy.needMore", { amount: grouped(-after) }) : t("cosm.buy.afterLine", { before: grouped(balance ?? 0), after: grouped(after) })) : t("cosm.buy.addedNote")}</span>
      </div>
      <div className="fc-actions-row">
        {p.merit !== null ? (
          <Button variant="primary" className="fc-btn-buy" disabled={readOnly} onClick={() => onBuy(item)}>
            <MeritIcon size={16} />
            {short ? t("cosm.buy.lowBalance") : t("cosm.buy.withMerit")}
          </Button>
        ) : (
          <Button variant="primary" className="fc-btn-buy" iconRight="external" onClick={() => onStore(item)}>
            {t("cosm.getInStore")}
          </Button>
        )}
        <Button variant="secondary" className="fc-btn-gift" icon="gift" onClick={() => onGift(item)}>
          {t("cosm.gift.button")}
        </Button>
      </div>
      {p.merit !== null && (
        <Button variant="ghost" className="fc-btn-store" iconRight="external" onClick={() => onStore(item)}>
          {p.money ? t("cosm.getInStoreFor", { price: p.money }) : t("cosm.getInStore")}
        </Button>
      )}
      {extra}
    </div>
  );
}

type BuyState = { phase: "confirm" | "sending" } | (BuyOutcome & { phase: "result" });

/**
 * "Buy with Merit": the confirm dialog (item, price, your balance before → after), one idempotency key for the dialog's
 * life (a retry or a double click never charges twice), each refusal said plainly, then "Equip now".
 */
export function BuyDialog({
  uuid,
  item,
  balance,
  onClose,
  onBought,
  onEquip,
  onStore,
}: {
  uuid: string;
  item: StoreItem | null;
  balance: number | null;
  onClose: () => void;
  /** The Store took the Merit: refresh the inventory and wallet. */
  onBought: (balance: number | null) => void;
  onEquip: ((item: StoreItem) => void) | null;
  onStore: (item: StoreItem, path?: "merit") => void;
}) {
  const t = useT();
  const [state, setState] = useState<BuyState>({ phase: "confirm" });
  const [price, setPrice] = useState<number | null>(null);
  const [shownBalance, setShownBalance] = useState<number | null>(balance);
  const [sure, setSure] = useState(false);
  const key = useRef("");
  const shown = useRef<StoreItem | null>(null);
  if (item) shown.current = item;
  const it = item ?? shown.current;

  useEffect(() => {
    if (!item) return;
    key.current = newIdempotencyKey();
    setState({ phase: "confirm" });
    setPrice(typeof item.priceCoins === "number" ? item.priceCoins : null);
    setShownBalance(balance);
    setSure(false);
  }, [item?.cosmeticId]); // eslint-disable-line react-hooks/exhaustive-deps

  if (!it) return null;
  const after = balanceAfter(shownBalance, price);
  const send = async () => {
    setState({ phase: "sending" });
    const started = Date.now();
    let outcome: BuyOutcome;
    try {
      outcome = buyOutcome(await storeBuy(uuid, it.cosmeticId, price, key.current));
    } catch {
      outcome = { state: "retry", message: "cosm.buy.busy" };
    }
    // The spinner shows at least 600 ms so it never flickers.
    await new Promise((r) => setTimeout(r, Math.max(0, 600 - (Date.now() - started))));
    if (outcome.state === "priceChanged" && outcome.price !== null) setPrice(outcome.price);
    if (outcome.state === "short" && outcome.balance !== null) setShownBalance(outcome.balance);
    if (outcome.state === "done") {
      if (outcome.balance !== null) setShownBalance(outcome.balance);
      onBought(outcome.balance);
    }
    if (outcome.state === "owned") onBought(null);
    setState({ ...outcome, phase: "result" });
  };

  const result = state.phase === "result" ? state : null;
  const done = result?.state === "done" || result?.state === "owned";
  const footer = done ? (
    <>
      <Button variant="ghost" onClick={onClose}>
        {t("cosm.buy.done")}
      </Button>
      {onEquip && (
        <Button
          variant="primary"
          icon="check"
          data-autofocus
          onClick={() => {
            onEquip(it);
            onClose();
          }}
        >
          {t("cosm.buy.equipNow")}
        </Button>
      )}
    </>
  ) : result?.state === "short" ? (
    <>
      <Button variant="ghost" onClick={onClose}>
        {t("common.cancel")}
      </Button>
      <Button variant="primary" iconRight="external" onClick={() => onStore(it, "merit")}>
        {t("cosm.buy.getMerit")}
      </Button>
    </>
  ) : result?.state === "notForSale" ? (
    <>
      <Button variant="ghost" onClick={onClose}>
        {t("common.cancel")}
      </Button>
      <Button variant="primary" iconRight="external" onClick={() => onStore(it)}>
        {t("cosm.getInStore")}
      </Button>
    </>
  ) : (
    <>
      <Button variant="ghost" onClick={onClose} disabled={state.phase === "sending"}>
        {t("common.cancel")}
      </Button>
      <Button variant="primary" data-autofocus loading={state.phase === "sending"} disabled={!sure || price === null || (after !== null && after < 0)} onClick={() => void send()}>
        {result?.state === "priceChanged" ? t("cosm.buy.newPrice") : result?.state === "retry" ? t("common.tryAgain") : t("cosm.buy.confirm")}
      </Button>
    </>
  );
  return (
    <Modal open={!!item} onClose={() => state.phase !== "sending" && onClose()} title={done ? t("cosm.buy.doneTitle") : t("cosm.buy.title")} width={420} footer={footer}>
      <div className={`fc-buy ${done ? "is-done" : ""}`}>
        <div className="fc-buy-item">
          <span className="fc-buy-art">
            <ItemArt uuid={uuid} item={it} motion={false} small />
          </span>
          <span className="fc-buy-name">
            <strong>{shownName(it)}</strong>
            <Byline item={it} />
          </span>
          {done && (
            <span className="fc-buy-check" aria-hidden>
              <Icon name="check" size={22} />
            </span>
          )}
        </div>
        {done ? (
          <p className="fc-buy-msg is-ok" role="status">
            {result?.state === "owned" ? t("cosm.buy.alreadyOwned") : t("cosm.buy.added", { name: shownName(it) })}
          </p>
        ) : (
          <dl className="fc-buy-sums">
            <div className={result?.state === "priceChanged" ? "is-flash" : ""}>
              <dt>{t("cosm.buy.price")}</dt>
              <dd>
                <MeritIcon size={14} />
                {price === null ? "—" : grouped(price)}
              </dd>
            </div>
            <div>
              <dt>{t("cosm.buy.balance")}</dt>
              <dd>
                <MeritIcon size={14} />
                {shownBalance === null ? "—" : grouped(shownBalance)}
              </dd>
            </div>
            <div className={after !== null && after < 0 ? "is-short" : "is-after"}>
              <dt>{t("cosm.buy.after")}</dt>
              <dd>
                <MeritIcon size={14} />
                {after === null ? "—" : grouped(after)}
              </dd>
            </div>
          </dl>
        )}
        {!done && (
          <div className="fc-buy-sure">
            <Checkbox checked={sure} onChange={setSure}>
              <span>{t("cosm.buy.sure")}</span>
            </Checkbox>
          </div>
        )}
        {done && shownBalance !== null && <p className="fc-buy-msg">{t("cosm.buy.newBalance", { amount: grouped(shownBalance) })}</p>}
        {result && !done && (
          <p className={`fc-buy-msg ${result.state === "priceChanged" ? "is-warn" : "is-bad"}`} role="alert">
            {result.state === "short"
              ? t("cosm.buy.notEnough")
              : result.state === "priceChanged"
                ? t("cosm.buy.priceChanged")
                : result.state === "notForSale"
                  ? t("cosm.buy.notForSale")
                  : result.state === "signIn"
                    ? t("cosm.buy.signIn")
                    : result.state === "retry"
                      ? t(result.message)
                      : null}
          </p>
        )}
        {state.phase === "sending" && (
          <p className="fc-buy-msg" role="status">
            <Spinner size={12} /> {t("cosm.buy.confirming")}
          </p>
        )}
      </div>
    </Modal>
  );
}

/** "Gift to Player": pick a friend (the Store page opens set to gift it to them), or gift on the Store to anyone. */
export function GiftDialog({ item, storeUrl, onClose, onOpen }: { item: StoreItem | null; storeUrl: string; onClose: () => void; onOpen: (url: string) => void }) {
  const t = useT();
  const { snapshot } = useFriends();
  const [query, setQuery] = useState("");
  const shown = useRef<StoreItem | null>(null);
  if (item) shown.current = item;
  const it = item ?? shown.current;
  const friends = useMemo(() => {
    const q = query.trim().toLowerCase();
    return [...snapshot.friends].filter((f) => !q || f.name.toLowerCase().includes(q)).sort((a, b) => a.name.localeCompare(b.name));
  }, [snapshot.friends, query]);
  if (!it) return null;
  return (
    <Modal
      open={!!item}
      onClose={onClose}
      title={t("cosm.gift.title", { name: shownName(it) })}
      width={420}
      footer={
        <>
          <Button variant="ghost" onClick={onClose}>
            {t("common.cancel")}
          </Button>
          <Button variant="secondary" iconRight="external" onClick={() => onOpen(giftItemLink(storeUrl, it.slug))}>
            {t("cosm.gift.onStore")}
          </Button>
        </>
      }
    >
      <div className="fc-gift">
        <p className="faint">{t("cosm.gift.body")}</p>
        <label className="store-search fc-gift-search">
          <Icon name="search" size={15} />
          <input type="search" value={query} placeholder={t("cosm.gift.search")} aria-label={t("cosm.gift.search")} spellCheck={false} onChange={(e) => setQuery(e.target.value)} />
        </label>
        {friends.length ? (
          <ul className="fc-gift-list">
            {friends.map((f) => (
              <li key={f.uuid}>
                <button type="button" onClick={() => onOpen(giftItemLink(storeUrl, it.slug, f.uuid))}>
                  <FriendHead uuid={f.uuid} name={f.name} size={24} />
                  <span>{f.name}</span>
                  <Icon name="external" size={13} />
                </button>
              </li>
            ))}
          </ul>
        ) : (
          <p className="faint fc-gift-empty">{t("cosm.gift.noFriends")}</p>
        )}
      </div>
    </Modal>
  );
}
