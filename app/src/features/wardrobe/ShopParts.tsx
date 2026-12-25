import { Fragment, memo, useEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { balanceAfter, buyOutcome, giftItemLink, grouped, isNew, newIdempotencyKey, priceLine, type BuyOutcome } from "../../lib/cosmeticsShop";
import { useT } from "../../lib/i18n";
import { shownName } from "../../lib/storePage";
import type { StoreItem } from "../../lib/storeSync";
import { isAnimated, itemSource, type ItemSource } from "../../lib/wardrobe";
import { storeBuy } from "../../lib/storeApi";
import { Button, Checkbox, Spinner } from "../../ui/controls";
import { Icon, type IconName } from "../../ui/Icon";
import { MeritIcon } from "../../ui/MeritIcon";
import { Modal } from "../../ui/overlays";
import { FriendHead } from "../friends/FriendHead";
import { useFriends } from "../friends/FriendsProvider";
import { StudioArt } from "./Studio";

/** Flint's Merit mark (ui/MeritIcon.tsx), kept here for the Store and Wardrobe imports. */
export { MeritIcon };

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
 * One wardrobe tile: the item big and crisp (a cape at whole pixels per texel, never smoothed up), small neutral tags in
 * the art's corner, then the name and ONE state line (Equipped in green, Updating, the price or lock, else who made it).
 * A click shows it in the preview and puts an owned item on at once (1.9.1); its panel has Unequip.
 */
export const CosmeticTile = memo(function CosmeticTile({
  uuid,
  item,
  owned,
  selected,
  equipped,
  pending,
  motion,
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
  /** A double click: the same as a click for an owned item (never a quick put-on-then-take-off); not owned: its page. */
  onAction: (item: StoreItem) => void;
}) {
  const t = useT();
  const [hover, setHover] = useState(false);
  const source = itemSource(item);
  const reward = !owned && !item.shop;
  const fresh = !owned && isNew(item);
  const name = shownName(item);
  const sourceLabel = source === "gift" && item.giftFrom ? t("store.tile.giftFrom", { name: item.giftFrom }) : source ? t(SOURCE_ICON[source].label) : null;
  // One state line under the name: Updating, the price or lock (not owned), else a gift's sender or a partner's name.
  // Flint's own items carry no "by Flint" line (audit W5): only partner items name their maker.
  const by = source === "gift" && sourceLabel ? sourceLabel : madeBy(item, t);
  const stateKey = pending ? "busy" : reward ? "locked" : !owned ? "price" : by ? "by" : null;
  const state =
    stateKey === "busy" ? (
      <>
        <Spinner size={11} />
        {t("store.inventory.updating")}
      </>
    ) : stateKey === "locked" ? (
      <>
        <Icon name="lock" size={11} />
        {t("store.rewards.status.locked")}
      </>
    ) : stateKey === "price" ? (
      <PriceTag item={item} />
    ) : (
      by
    );
  return (
    <div
      className={`wd-card fc-tile cz-tile ${selected ? "is-selected" : ""} ${equipped ? "is-equipped" : ""} ${owned ? "is-owned" : "is-shop"}`}
      data-card
      data-id={item.cosmeticId}
      onPointerEnter={() => setHover(true)}
      onPointerLeave={() => setHover(false)}
    >
      {/* A click shows it in the preview and puts an owned item on (the Wardrobe's onSelect); a double click does the same. */}
      <button
        type="button"
        className="fc-tile-hit cz-tile-hit"
        aria-pressed={selected}
        aria-label={[name, equipped ? t("wardrobe.card.equipped") : null, sourceLabel].filter(Boolean).join(", ")}
        aria-busy={pending || undefined}
        title={item.name}
        onClick={() => onSelect(item)}
        onDoubleClick={() => onAction(item)}
      >
        <span className="cz-tile-art">
          <StudioArt uuid={uuid} item={item} kind="card" motion={motion} play={hover || selected} />
          <ItemTags item={item} sourceLabel={sourceLabel} fresh={fresh} equipped={equipped && !pending} />
        </span>
        <span className="cz-tile-foot">
          <span className="cz-tile-name">{name}</span>
          {stateKey && (
            <span key={stateKey} className={`cz-tile-state is-${stateKey}`}>
              {state}
            </span>
          )}
        </span>
      </button>
    </div>
  );
});

/** "by NotZeox" for a partner's item; Flint's own items say nothing (it is Flint's store). */
function madeBy(item: StoreItem, t: ReturnType<typeof useT>): string | null {
  return item.creator ? t("cosm.byCreator", { name: item.creator.displayName }) : null;
}

/**
 * The one neutral tag in a tile's top-left corner: Equipped, New, Limited or where it came from, in that order. No
 * "Animated" tag: the picture moves on hover (audit W5). A sale shows on the price line.
 */
const MAX_TAGS = 1;

export function ItemTags({ item, sourceLabel, fresh, equipped = false }: { item: StoreItem; sourceLabel?: string | null; fresh?: boolean; equipped?: boolean }) {
  const t = useT();
  const source = itemSource(item);
  const tags: { key: string; node: ReactNode }[] = [];
  if (equipped)
    tags.push({
      key: "equipped",
      node: (
        <span className="cz-tag is-equipped">
          {t("wardrobe.card.equipped")}
        </span>
      ),
    });
  if (fresh) tags.push({ key: "new", node: <span className="cz-tag is-new">{t("cosm.new")}</span> });
  if (source)
    tags.push({
      key: "source",
      node: (
        <span className="cz-tag">{sourceLabel}</span>
      ),
    });
  if (item.limitedEdition) tags.push({ key: "limited", node: <span className="cz-tag">{t("cosm.fact.limited")}</span> });
  if (!tags.length) return null;
  // One chip per card (owner checklist 12-20): the one that matters most. A sale shows on the price line instead.
  const order = ["equipped", "new", "limited", "source"];
  const shown = [...tags].sort((x, y) => order.indexOf(x.key) - order.indexOf(y.key)).slice(0, MAX_TAGS);
  return (
    <span className="cz-tags">
      {shown.map((tag) => (
        <Fragment key={tag.key}>{tag.node}</Fragment>
      ))}
    </span>
  );
}

/**
 * A Store tile: the item big and crisp on a calm surface, small neutral tags in the corner (sale, New, Animated, Limited),
 * then its name, who made it, and the price line (the Merit price, the money price on the right) or Owned. A click tries
 * it on in the preview beside the grid.
 */
export const StoreTile = memo(function StoreTile({
  uuid,
  item,
  owned,
  motion,
  onOpen,
  selected = false,
  compact = false,
}: {
  uuid: string;
  item: StoreItem;
  owned: boolean;
  motion: boolean;
  onOpen: (item: StoreItem) => void;
  selected?: boolean;
  compact?: boolean;
}) {
  const t = useT();
  const [hover, setHover] = useState(false);
  return (
    <button
      type="button"
      className={`fc-stile cz-tile cz-stile ${compact ? "is-compact" : ""} ${owned ? "is-owned" : ""} ${selected ? "is-selected" : ""}`}
      data-id={item.cosmeticId}
      aria-pressed={selected}
      title={item.name}
      onClick={() => onOpen(item)}
      onPointerEnter={() => setHover(true)}
      onPointerLeave={() => setHover(false)}
      onFocus={() => setHover(true)}
      onBlur={() => setHover(false)}
    >
      <span className="cz-tile-art">
        <StudioArt uuid={uuid} item={item} kind="card" motion={motion} play={hover || selected} />
        <ItemTags item={item} fresh={isNew(item) && !owned} />
      </span>
      <span className="cz-tile-foot">
        <span className="cz-tile-name">{shownName(item)}</span>
        {(() => {
          const line = selected && !owned ? t("cosm.tryingOn") : madeBy(item, t);
          return line ? <span className="cz-tile-state is-by">{line}</span> : null;
        })()}
        <span className="cz-stile-price">
          {owned ? (
            <span className="cz-tag is-owned">
              <Icon name="check" size={11} />
              {t("cosm.item.owned")}
            </span>
          ) : !item.shop ? (
            <span className="fc-price is-none">
              <Icon name="lock" size={11} />
              {t("store.rewards.status.locked")}
            </span>
          ) : (
            <CardPrice item={item} hover={hover && !selected} />
          )}
        </span>
      </span>
    </button>
  );
});

/**
 * A Store card's price row (1.0.9 v2): the real Merit star (23 px) and the price, the list price struck, and the money
 * price on the right; hovering the card swaps the money price for a small "Try on", what a click does.
 */
function CardPrice({ item, hover }: { item: StoreItem; hover: boolean }) {
  const t = useT();
  const p = priceLine(item);
  return (
    <span className="cz-cprice">
      {p.merit !== null ? (
        <span className="cz-cprice-merit" aria-label={t("store.merit.amount", { count: p.merit })}>
          <MeritIcon size={23} />
          <strong>{grouped(p.merit)}</strong>
          {p.listMerit !== null && <s className="fc-price-was">{grouped(p.listMerit)}</s>}
          {p.markdown > 0 && <span className="cz-cprice-off">−{p.markdown}%</span>}
        </span>
      ) : (
        <span className="cz-cprice-merit">
          <strong>{p.money}</strong>
          {p.listMoney && <s className="fc-price-was">{p.listMoney}</s>}
          {p.markdown > 0 && <span className="cz-cprice-off">−{p.markdown}%</span>}
        </span>
      )}
      <span className="cz-cprice-end">
        {hover ? (
          <span className="cz-try" aria-hidden>
            {t("cosm.tryOn")}
          </span>
        ) : (
          p.merit !== null && p.money && <span className="cz-cprice-money">{p.money}</span>
        )}
      </span>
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

/** A partner creator's 20px avatar and name; opens their storefront when there is one to open. Nothing for Flint's own. */
export function Byline({ item, onOpen }: { item: StoreItem; onOpen?: (handle: string) => void }) {
  const t = useT();
  // An avatar that can't load (changed or deleted) shows the creator's initial, never a broken picture.
  const [broken, setBroken] = useState<string | null>(null);
  const c = item.creator;
  // Flint's own items name no maker (audit W5): only a partner's item has a byline.
  if (!c) return null;
  const avatar = c.avatarUrl;
  // "by [avatar] Name" in every language: the avatar goes where the name sits in the phrase.
  const by = t("cosm.byCreator", { name: "\u0001" }).split("\u0001").map((part) => part.trim());
  const body = (
    <>
      {by[0] && <span className="fc-byline-by">{by[0]}</span>}
      {avatar && broken !== avatar ? <img src={avatar} alt="" className="fc-byline-avatar" loading="lazy" onError={() => setBroken(avatar)} /> : <span className="fc-byline-avatar is-empty">{c.displayName.slice(0, 1)}</span>}
      <span className="fc-byline-name">{c.displayName}</span>
      {by[1] && <span className="fc-byline-by">{by[1]}</span>}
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
            <StudioArt uuid={uuid} item={it} kind="card" variant="well" motion={false} />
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
        {done && shownBalance !== null && <p className="fc-buy-msg">{t("cosm.buy.newBalance", { count: shownBalance })}</p>}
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
