import { useEffect, useMemo, useState, type CSSProperties, type ReactNode } from "react";
import { errorText } from "../../lib/api";
import { storeCreator } from "../../lib/storeApi";
import { SHOP_SORTS, creatorLink, shopList, type ShopSort } from "../../lib/cosmeticsShop";
import { useT } from "../../lib/i18n";
import { shopItem, type StoreCreator, type StoreCreatorPage, type StoreItem } from "../../lib/storeSync";
import { Button, EmptyState, IconButton, Spinner } from "../../ui/controls";
import { Dropdown } from "../../ui/overlays";
import { Icon } from "../../ui/Icon";
import { StudioArt } from "./Studio";

/**
 * A creator's banner. YouTube channel art (16:9, 2560 x 1440) carries the template's guides ("TV 2560 x 1440") outside
 * the 1546 x 423 band every screen shows: such a banner is cropped to that band (review v4, P1-6).
 */
function BannerImg({ src, lazy = false }: { src: string; lazy?: boolean }) {
  const [channelArt, setChannelArt] = useState(false);
  return (
    <img
      src={src}
      alt=""
      loading={lazy ? "lazy" : undefined}
      draggable={false}
      className={channelArt ? "is-channel-art" : undefined}
      onLoad={(e) => {
        const ratio = e.currentTarget.naturalWidth / Math.max(1, e.currentTarget.naturalHeight);
        setChannelArt(ratio > 1.7 && ratio < 1.86);
      }}
    />
  );
}

const accentStyle = (accent: string | null | undefined): CSSProperties | undefined => (accent && /^#[0-9a-f]{6}$/i.test(accent) ? ({ "--creator": accent } as CSSProperties) : undefined);

/** A creator's avatar; their initial when they have none or it can't load (a changed or deleted picture), never a broken one. */
function Avatar({ creator, size }: { creator: StoreCreator; size: number }) {
  const [broken, setBroken] = useState<string | null>(null);
  const url = creator.avatarUrl;
  return url && broken !== url ? (
    <img className="fc-cr-avatar" src={url} alt="" width={size} height={size} loading="lazy" draggable={false} onError={() => setBroken(url)} />
  ) : (
    <span className="fc-cr-avatar is-empty" style={{ width: size, height: size }}>
      {creator.displayName.slice(0, 1).toUpperCase()}
    </span>
  );
}

/** The creators' storefronts: banner, avatar, name, @handle, how many items, the newest three. */
export function CreatorsList({ uuid, creators, query, onOpen, onBecome }: { uuid: string; creators: StoreCreator[]; query: string; onOpen: (handle: string) => void; onBecome: () => void }) {
  const t = useT();
  const q = query.trim().toLowerCase();
  const shown = useMemo(
    () =>
      creators
        .filter((c) => !q || c.displayName.toLowerCase().includes(q) || c.handle.toLowerCase().includes(q))
        .sort((a, b) => b.itemCount - a.itemCount || a.displayName.localeCompare(b.displayName)),
    [creators, q],
  );
  if (!creators.length)
    return (
      <EmptyState
        icon="users"
        title={t("cosm.creators.none")}
        body={t("cosm.creators.noneBody")}
        action={
          <Button variant="secondary" iconRight="external" onClick={onBecome}>
            {t("cosm.creators.become")}
          </Button>
        }
      />
    );
  if (!shown.length) return <EmptyState compact icon="search" title={t("store.inventory.noMatch", { query: query.trim() })} />;
  // Three big cards to a row (owner 12-20: "make 3 columns… bigger", readable on a 38-inch 4K screen): the creator's own
  // banner, their logo over it, name, handle and count, their line, their newest items, Visit.
  return (
    <div className="fc-cr-wrap">
      <ul className="fc-cr-grid" aria-label={t("cosm.partners.title")}>
        {shown.map((c) => (
          <li key={c.handle}>
            <button type="button" className="fc-cr-card" style={accentStyle(c.accent)} onClick={() => onOpen(c.handle)}>
              <span className="fc-cr-banner" aria-hidden>
                {c.bannerUrl && <BannerImg src={c.bannerUrl} lazy />}
              </span>
              <span className="fc-cr-id">
                <Avatar creator={c} size={64} />
                <span className="fc-cr-text">
                  <strong>{c.displayName}</strong>
                  <span className="fc-cr-meta">{[`@${c.handle}`, c.itemCount ? t("cosm.creators.items", { count: c.itemCount }) : t("cosm.creators.nothingYet")].join(" · ")}</span>
                </span>
              </span>
              {/* Never an empty band where a creator wrote no line (review v4, P2-7). */}
              <span className="fc-cr-line">{c.bio?.trim() || t("cosm.creators.noBio", { name: c.displayName })}</span>
              <span className="fc-cr-strip" aria-hidden>
                {c.previewItems.slice(0, 3).map((p) => (
                  <span key={p.cosmeticId} className="fc-cr-thumb">
                    <StudioArt uuid={uuid} item={shopItem(p)} kind="card" variant="well" motion={false} />
                  </span>
                ))}
              </span>
              <span className="fc-cr-go">{t("cosm.creators.visit")}</span>
            </button>
          </li>
        ))}
      </ul>
    </div>
  );
}

/**
 * One creator's storefront: banner header (avatar, name, bio, links, "Open storefront ↗"), then their sections in order
 * (or Featured, then All items), in the same tiles as the shop; what the account owns is marked and sorted last.
 */
export function CreatorStorefront({
  handle,
  storeUrl,
  ownedIds,
  onBack,
  onOpenUrl,
  renderGrid,
}: {
  handle: string;
  storeUrl: string;
  ownedIds: ReadonlySet<string>;
  onBack: () => void;
  onOpenUrl: (url: string) => void;
  renderGrid: (items: StoreItem[], label: string) => ReactNode;
}) {
  const t = useT();
  const [page, setPage] = useState<StoreCreatorPage | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [run, setRun] = useState(0);
  const [query, setQuery] = useState("");
  const [sort, setSort] = useState<ShopSort>("relevance");
  useEffect(() => {
    let live = true;
    setError(null);
    storeCreator(handle).then(
      (p) => live && setPage(p),
      (e) => live && setError(errorText(e)),
    );
    return () => {
      live = false;
    };
  }, [handle, run]);

  const sections = useMemo(() => {
    if (!page) return [];
    const byId = new Map(page.cosmetics.map((c) => [c.cosmeticId, shopItem(c)]));
    const order = (ids: string[]) =>
      ids
        .map((id) => byId.get(id))
        .filter((i): i is StoreItem => !!i)
        .sort((a, b) => Number(ownedIds.has(a.cosmeticId)) - Number(ownedIds.has(b.cosmeticId)));
    const pick = (list: StoreItem[]) => shopList(list, { category: null, query, collection: "all", sort });
    const out: { title: string; items: StoreItem[] }[] = [];
    if (query.trim() || sort !== "relevance") out.push({ title: t("cosm.creators.all"), items: pick(order(page.cosmetics.map((c) => c.cosmeticId))) });
    else if (page.sections.length) for (const s of page.sections) out.push({ title: s.title, items: order(s.cosmeticIds) });
    else {
      if (page.featured.length) out.push({ title: t("cosm.creators.featured"), items: order(page.featured) });
      out.push({ title: t("cosm.creators.all"), items: order(page.cosmetics.map((c) => c.cosmeticId)) });
    }
    return out.filter((s) => s.items.length);
  }, [page, ownedIds, t, query, sort]);

  const back = (
    <button type="button" className="fc-back" onClick={onBack}>
      <Icon name="chevronLeft" size={14} />
      {t("cosm.creators.back")}
    </button>
  );
  if (error)
    return (
      <div className="fc-store-page">
        {back}
        <EmptyState
          icon="alert"
          title={error}
          action={
            <Button variant="secondary" icon="refresh" onClick={() => setRun((n) => n + 1)}>
              {t("common.tryAgain")}
            </Button>
          }
        />
      </div>
    );
  if (!page)
    return (
      <div className="fc-store-page">
        {back}
        <div className="fc-loading">
          <Spinner size={18} />
        </div>
      </div>
    );
  const c = page.creator;
  return (
    <div className="fc-store-page" style={accentStyle(c.accent)}>
      {back}
      <div className="fc-scroll">
        <header className="fc-cr-head">
          <div className="fc-cr-head-banner">{c.bannerUrl && <BannerImg src={c.bannerUrl} />}</div>
          <div className="fc-cr-head-body">
            <Avatar creator={c} size={72} />
            <div className="fc-cr-head-text">
              <h3>{c.displayName}</h3>
              <span className="faint">@{c.handle}</span>
              {c.bio && <p className="fc-cr-bio">{c.bio}</p>}
              {c.links.length > 0 && (
                <ul className="fc-cr-links">
                  {c.links.map((l) => (
                    <li key={l.url}>
                      <button type="button" onClick={() => onOpenUrl(l.url)}>
                        <Icon name="link" size={12} />
                        {l.label || new URL(l.url).hostname}
                      </button>
                    </li>
                  ))}
                </ul>
              )}
            </div>
            <div className="fc-cr-head-side">
              <span className="fc-cr-pill">{t("cosm.creators.items", { count: page.cosmetics.length })}</span>
              <Button variant="secondary" size="sm" iconRight="external" onClick={() => onOpenUrl(creatorLink(storeUrl, c.handle))}>
                {t("cosm.creators.openStorefront")}
              </Button>
            </div>
          </div>
        </header>
        <div className="fc-cr-tools">
          <strong className="fc-controls-title">{c.displayName}</strong>
          <label className="fc-search">
            <Icon name="search" size={15} />
            <input type="search" value={query} placeholder={t("cosm.search")} aria-label={t("cosm.search")} spellCheck={false} onChange={(e) => setQuery(e.target.value)} />
            {query && <IconButton icon="x" size="sm" label={t("store.inventory.clearSearch")} onClick={() => setQuery("")} />}
          </label>
          <Dropdown label={t("store.inventory.sort.label")} value={sort} onChange={setSort} className="fc-select" options={SHOP_SORTS.map((s) => ({ value: s.value, label: t(s.label) }))} />
        </div>
        {sections.length ? (
          sections.map((s) => (
            <section key={s.title} className="fc-cr-section">
              <h4>{s.title}</h4>
              {renderGrid(s.items, s.title)}
            </section>
          ))
        ) : (
          <EmptyState compact icon="box" title={t("cosm.creators.emptyStore")} />
        )}
      </div>
    </div>
  );
}
