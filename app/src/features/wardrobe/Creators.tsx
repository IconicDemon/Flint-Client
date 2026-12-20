import { useEffect, useMemo, useState, type CSSProperties, type ReactNode } from "react";
import { errorText } from "../../lib/api";
import { storeCreator } from "../../lib/storeApi";
import { SHOP_SORTS, creatorLink, shopList, type ShopSort } from "../../lib/cosmeticsShop";
import { useT } from "../../lib/i18n";
import { shopItem, type StoreCreator, type StoreCreatorPage, type StoreItem } from "../../lib/storeSync";
import { Button, EmptyState, IconButton, Spinner } from "../../ui/controls";
import { Dropdown } from "../../ui/overlays";
import { Icon } from "../../ui/Icon";
import { ItemArt } from "./ItemArt";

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
  return (
    <div className="fc-cr-grid">
      {shown.map((c) => (
        <button key={c.handle} type="button" className="fc-cr-tile" style={accentStyle(c.accent)} onClick={() => onOpen(c.handle)}>
          <span className="fc-cr-banner">{c.bannerUrl && <img src={c.bannerUrl} alt="" loading="lazy" draggable={false} />}</span>
          <span className="fc-cr-id">
            <Avatar creator={c} size={52} />
            <span className="fc-cr-names">
              <strong>{c.displayName}</strong>
              <span className="faint">@{c.handle}</span>
            </span>
          </span>
          <span className="fc-cr-count">{c.itemCount ? t("cosm.creators.items", { count: c.itemCount }) : t("cosm.creators.nothingYet")}</span>
          {c.previewItems.length > 0 && (
            <span className="fc-cr-strip" aria-hidden>
              {c.previewItems.slice(0, 3).map((p) => (
                <span key={p.cosmeticId} className="fc-cr-thumb">
                  <ItemArt uuid={uuid} item={shopItem(p)} motion={false} small />
                </span>
              ))}
            </span>
          )}
          <span className="fc-tile-btn is-view">
            <span>{t("cosm.creators.visit")}</span>
            <Icon name="chevronRight" size={13} />
          </span>
        </button>
      ))}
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
          <div className="fc-cr-head-banner">{c.bannerUrl && <img src={c.bannerUrl} alt="" draggable={false} />}</div>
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
