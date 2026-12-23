import { useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { api, errorText } from "../../lib/api";
import { copyText } from "../../lib/clipboard";
import { shortDate } from "../../lib/format";
import { formatLocale, useT } from "../../lib/i18n";
import { dateFormat } from "../../lib/intlCache";
import { meritHistory, rowTotal, type HistoryRow, type LedgerEntry } from "../../lib/meritHistory";
import { storeLink } from "../../lib/storeLinks";
import { rewardDay, rewardDayAt } from "../../lib/rewardDay";
import { ledgerReason, orderRows, orderStatus, paginate, type OrderRow } from "../../lib/storePage";
import { formatStoreMerit, meritText, moneyText, reasonText, type StoreOrder, type StoreWallet } from "../../lib/storeSync";
import { Button, EmptyState, IconButton } from "../../ui/controls";
import { Icon } from "../../ui/Icon";
import { ToastNotice, useToast, useToastHold } from "../../ui/overlays";
import { MeritIcon } from "../wardrobe/ShopParts";
import { keptStoreInfo } from "../wardrobe/useStoreData";
import { Pager } from "./Pager";

/** Orders show as receipt cards; a list longer than this pages (the Store sends at most 50). */
const ORDERS_PAGE = 20;

export type Activity = { wallet: StoreWallet; orders: StoreOrder[] };
export type ActivityTab = "orders" | "merit";

type Props = {
  /** The tab shown; null: the panel is closed. */
  tab: ActivityTab | null;
  onTab: (tab: ActivityTab) => void;
  onClose: () => void;
  data: Activity | null;
  loading: boolean;
  error: string | null;
  /** The Store can't be reached: orders and Merit movements aren't kept, so they show once it answers. */
  offline: boolean;
  onRetry: () => void;
  /** The Store's address (the live Store when not given). */
  storeUrl?: string;
};

const sameDay = (a: Date, b: Date) => a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate();
const dayFormat = () => dateFormat(formatLocale(), { month: "short", day: "numeric" });

/** "Today", or "Dec 14" (the year too when it isn't this year's). */
function dayText(iso: string | null | undefined, now: number, today: string): string {
  if (!iso) return "";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return "";
  const n = new Date(now);
  if (sameDay(d, n)) return today;
  return d.getFullYear() === n.getFullYear() ? dayFormat().format(d) : shortDate(iso);
}

/** "Dec 13 – 17": a run of days, in the interface language. */
function rangeText(from: string | null, to: string | null): string {
  const a = from ? new Date(from) : null;
  const b = to ? new Date(to) : null;
  if (!a || !b || Number.isNaN(a.getTime()) || Number.isNaN(b.getTime())) return shortDate(from ?? to);
  const f = dayFormat();
  return typeof f.formatRange === "function" ? f.formatRange(a, b) : `${f.format(a)} – ${f.format(b)}`;
}

/** A daily reward's day (bug 9): its reward day (4:00 PM to 4:00 PM Pacific) as the Store counts them, shown as that same
 * calendar date everywhere ("Today" while it is the open reward day). Two claims on one local date can be two days. */
function rewardDayText(entry: LedgerEntry, now: number, today: string): string {
  const day = rewardDay(entry);
  if (!day) return dayText(entry.createdAt, now, today);
  if (day === rewardDayAt(now)) return today;
  const sameYear = day.slice(0, 4) === rewardDayAt(now).slice(0, 4);
  return dateFormat(formatLocale(), sameYear ? { month: "short", day: "numeric", timeZone: "UTC" } : { month: "short", day: "numeric", year: "numeric", timeZone: "UTC" }).format(Date.parse(`${day}T00:00:00Z`));
}

/** A run of daily rewards as reward days ("Dec 13 – 17"), oldest to newest. */
function rewardRangeText(entries: LedgerEntry[]): string {
  const a = entries.length ? rewardDay(entries[entries.length - 1]) : null;
  const b = entries.length ? rewardDay(entries[0]) : null;
  if (!a || !b) return rangeText(entries[entries.length - 1]?.createdAt ?? null, entries[0]?.createdAt ?? null);
  const f = dateFormat(formatLocale(), { month: "short", day: "numeric", timeZone: "UTC" });
  const da = new Date(`${a}T00:00:00Z`), db = new Date(`${b}T00:00:00Z`);
  if (a === b) return f.format(da);
  return typeof f.formatRange === "function" ? f.formatRange(da, db) : `${f.format(da)} – ${f.format(db)}`;
}

function signed(n: number): string {
  return `${n > 0 ? "+" : n < 0 ? "−" : ""}${formatStoreMerit(Math.abs(n))}`;
}

function reasonLabel(t: ReturnType<typeof useT>, e: LedgerEntry): string {
  const key = ledgerReason(e.reason);
  return key ? t(key) : reasonText(e.reason) || t("store.activity.noReason");
}

/**
 * One line of the Merit history, compact (the streak popover): when, what, the change. A run of daily rewards reads
 * "Daily rewards · 3 days" with its date range.
 */
export function HistoryLine({ row, now, compact }: { row: HistoryRow; now: number; compact?: boolean }) {
  const t = useT();
  const total = rowTotal(row);
  const when = row.kind === "daily" ? rewardRangeText(row.entries) : row.entry.reason === "daily_reward" ? rewardDayText(row.entry, now, t("cosm.daily.today")) : dayText(row.entry.createdAt, now, t("cosm.daily.today"));
  const what = row.kind === "daily" ? t("store.merit.dailyRun", { count: row.entries.length }) : reasonLabel(t, row.entry);
  return (
    <li className={`mo-line ${compact ? "is-compact" : ""}`}>
      <span className="mo-line-when">{when}</span>
      <span className="mo-line-what">{what}</span>
      <span className={`mo-line-delta ${total > 0 ? "is-earned" : total < 0 ? "is-spent" : ""}`}>{signed(total)}</span>
    </li>
  );
}

/**
 * The account's Merit balance, its history and its Store orders (never cached): a panel from the side of the window, over
 * the page, opened from the header (Orders, the Merit balance or the streak's "See all"). The balance leads; the history is
 * grouped by month with runs of daily rewards folded into one line; orders are receipts. Escape, the close button or a
 * click beside it closes it, and focus goes back where it was.
 */
export function StoreActivityPanel({ tab, onTab, onClose, data, loading, error, offline, onRetry, storeUrl }: Props) {
  const t = useT();
  const toast = useToast();
  const panel = useRef<HTMLElement>(null);
  const [page, setPage] = useState(0);
  const [openRuns, setOpenRuns] = useState<Set<string>>(() => new Set());
  const open = tab !== null;
  const close = useRef(onClose);
  close.current = onClose;
  const now = Date.now();

  // Once per opening: focus moves into the panel, and back to where it was when the panel closes.
  useEffect(() => {
    if (!open) return;
    const back = document.activeElement as HTMLElement | null;
    const onKey = (e: KeyboardEvent) => e.key === "Escape" && !document.querySelector(".popover:not(.is-closing), .modal-backdrop:not(.is-closing)") && close.current();
    window.addEventListener("keydown", onKey);
    panel.current?.focus();
    return () => {
      window.removeEventListener("keydown", onKey);
      back?.focus?.({ preventScroll: true });
    };
  }, [open]);
  const rows = useMemo(() => orderRows(data?.orders ?? []), [data]);
  const months = useMemo(() => meritHistory(data?.wallet.ledger), [data]);
  const ledgerCount = data?.wallet.ledger.length ?? 0;
  const base = (storeUrl ?? keptStoreInfo()?.storeUrl ?? "https://store.flintclient.com").replace(/\/+$/, "");
  const openUrl = (url: string) => void api.openExternal(url).catch((e) => toast({ tone: "danger", title: t("store.openFailed"), body: errorText(e) }));

  const toggleRun = (key: string) =>
    setOpenRuns((s) => {
      const next = new Set(s);
      if (!next.delete(key)) next.add(key);
      return next;
    });

  const body = () => {
    if (!data && offline) return <EmptyState compact icon="wifiOff" title={t("store.activity.offlineTitle")} body={t("store.activity.offline")} />;
    if (!data && error)
      return (
        <EmptyState
          compact
          icon="alert"
          title={t("store.activity.failed")}
          body={error}
          action={
            <Button size="sm" icon="refresh" onClick={onRetry}>
              {t("common.tryAgain")}
            </Button>
          }
        />
      );
    if (!data) return <ActivitySkeleton />;
    if (tab === "orders") {
      if (!rows.length)
        return (
          <EmptyState
            compact
            icon="receipt"
            title={t("store.orders.empty")}
            body={t("store.orders.emptyBody")}
            action={
              <Button size="sm" iconRight="external" onClick={() => openUrl(storeLink(base))}>
                {t("store.summary.openStore")}
              </Button>
            }
          />
        );
      const paged = paginate(rows, page, ORDERS_PAGE);
      return (
        <>
          <div className="mo-receipts">
            {paged.items.map((row) => (
              <Receipt key={row.key} row={row} />
            ))}
          </div>
          {paged.pages > 1 ? (
            <Pager paged={paged} onPage={setPage} label={t("store.pager.orders")} />
          ) : (
            <p className="mo-end">
              <span>
                <strong>{t("store.orders.end")}</strong>
                {t("store.orders.emptyBody")}
              </span>
            </p>
          )}
        </>
      );
    }
    if (!months.length)
      return (
        <EmptyState
          compact
          icon="star"
          title={t("store.merit.empty")}
          body={t("store.activity.intro")}
          action={
            <Button size="sm" iconRight="external" onClick={() => openUrl(`${base}/merit/`)}>
              {t("cosm.buy.getMerit")}
            </Button>
          }
        />
      );
    return months.map((month) => (
      <section key={month.key} className="mo-month">
        <header className="mo-month-head">
          <span>{month.start ? dateFormat(formatLocale(), { month: "long", year: "numeric" }).format(month.start) : t("store.merit.undated")}</span>
          <span className={month.total > 0 ? "is-earned" : month.total < 0 ? "is-spent" : ""}>{signed(month.total)}</span>
        </header>
        <ul className="mo-rows">
          {month.rows.map((row) => (row.kind === "daily" ? <DailyRun key={row.key} row={row} open={openRuns.has(row.key)} onToggle={() => toggleRun(row.key)} now={now} /> : <EntryRow key={row.key} entry={row.entry} now={now} />))}
        </ul>
      </section>
    ));
  };

  // While it's open the title bar shows no toast; its own feedback shows in it (ToastNotice).
  const host = useToastHold(open);
  if (!open) return null;
  const balance = data?.wallet.balance ?? null;
  // On the body, over everything: the page's own layers (the sticky stage) never show through.
  return createPortal(
    <div className="drawer-backdrop mo-backdrop" onPointerDown={(e) => e.target === e.currentTarget && onClose()}>
      <aside ref={panel} className="drawer store-drawer mo-panel" role="dialog" aria-modal="true" aria-labelledby="store-activity-title" tabIndex={-1}>
        <header className="mo-head">
          <h2 id="store-activity-title">{t("store.activity.title")}</h2>
          {loading && data && <span className="faint">{t("store.activity.refreshing")}</span>}
          <IconButton icon="x" label={t("common.close")} onClick={onClose} />
        </header>
        <ToastNotice host={host} />
        <div className="mo-hero">
          <span className="mo-hero-star" aria-hidden>
            <MeritIcon size={46} />
          </span>
          <div className="mo-hero-text">
            {data ? <strong className="mo-hero-balance">{formatStoreMerit(balance)}</strong> : <span className="sk sk-line mo-hero-sk" aria-hidden />}
            <span>{t("store.activity.balanceHint")}</span>
          </div>
          <div className="mo-hero-actions">
            {/* Open Flint Store is the sidebar's, one place only (launcher audit M8). */}
            <Button variant="secondary" iconRight="external" onClick={() => openUrl(`${base}/merit/`)}>
              {t("cosm.buy.getMerit")}
            </Button>
          </div>
        </div>
        <div className="mo-tabs" role="tablist" aria-label={t("store.activity.title")}>
          {(["merit", "orders"] as const).map((value) => (
            <button
              key={value}
              type="button"
              role="tab"
              aria-selected={tab === value}
              className={`mo-tab ${tab === value ? "is-active" : ""}`}
              onClick={() => {
                setPage(0);
                onTab(value);
              }}
            >
              {value === "merit" ? t("store.activity.merit") : t("store.activity.orders")}
              {data && <span className="mo-tab-count">{value === "merit" ? ledgerCount : rows.length}</span>}
            </button>
          ))}
        </div>
        <div className="drawer-body scroll mo-body" role="tabpanel">
          {error && data && (
            <p className="store-inline-error" role="alert">
              <Icon name="alert" size={14} />
              {error}
            </p>
          )}
          {body()}
        </div>
      </aside>
    </div>,
    document.body,
  );
}

function EntryRow({ entry, now }: { entry: LedgerEntry; now: number }) {
  const t = useT();
  const d = typeof entry.delta === "number" ? entry.delta : 0;
  // Neutral rows: the date, what happened and the change in ink with its sign (launcher audit M3, M5).
  return (
    <li className="mo-row">
      <span className="mo-row-text">
        <strong>{reasonLabel(t, entry)}</strong>
        <span>{entry.reason === "daily_reward" ? rewardDayText(entry, now, t("cosm.daily.today")) : dayText(entry.createdAt, now, t("cosm.daily.today"))}</span>
      </span>
      <span className={`mo-row-delta ${d > 0 ? "is-earned" : d < 0 ? "is-spent" : ""}`}>{signed(d)}</span>
    </li>
  );
}

/** Days shown when a long run opens; the rest wait behind "+N more". */
const RUN_SHOWN = 5;

function DailyRun({ row, open, onToggle, now }: { row: Extract<HistoryRow, { kind: "daily" }>; open: boolean; onToggle: () => void; now: number }) {
  const t = useT();
  const [all, setAll] = useState(false);
  const cut = !all && row.entries.length > RUN_SHOWN + 1;
  const days = cut ? row.entries.slice(0, RUN_SHOWN) : row.entries;
  return (
    <li className={`mo-run ${open ? "is-open" : ""}`}>
      <button type="button" className="mo-row mo-run-head" aria-expanded={open} onClick={onToggle}>
        <span className="mo-row-text">
          <strong>
            {t("store.merit.dailyRun", { count: row.entries.length })}
            <Icon name="chevronDown" size={14} className="mo-run-chev" />
          </strong>
          <span>{rewardRangeText(row.entries)}</span>
        </span>
        <span className="mo-row-delta is-earned">{signed(row.total)}</span>
      </button>
      {open && (
        <ul className="mo-run-days">
          {days.map((e, i) => (
            <li key={i}>
              <span className="mo-run-date">{rewardDayText(e, now, t("cosm.daily.today"))}</span>
              <span className="mo-run-what">{t("store.merit.reason.dailyReward")}</span>
              <span className="mo-run-delta">{signed(typeof e.delta === "number" ? e.delta : 0)}</span>
              <span className="mo-run-after">{formatStoreMerit(e.balanceAfter)}</span>
            </li>
          ))}
          {cut && (
            <li className="mo-run-more">
              <button type="button" onClick={() => setAll(true)}>
                {t("store.orders.more", { count: row.entries.length - RUN_SHOWN })}
              </button>
            </li>
          )}
        </ul>
      )}
    </li>
  );
}

function Receipt({ row }: { row: OrderRow }) {
  const t = useT();
  const toast = useToast();
  const [copied, setCopied] = useState(false);
  const statuses = row.statuses.map(orderStatus);
  const money = row.money ? moneyText(row.money.minor, row.money.currency) : "";
  const [first, ...rest] = row.items;
  const kind = row.meritAdded !== null ? t("store.orders.meritPack") : row.gift ? (row.recipientName ? t("store.orders.giftFor", { name: row.recipientName }) : t("store.tile.gift")) : null;
  const copy = async () => {
    if (!row.reference) return;
    try {
      await copyText(row.reference);
      setCopied(true);
      window.setTimeout(() => setCopied(false), 1800);
    } catch (e) {
      toast({ tone: "danger", title: errorText(e) });
    }
  };
  return (
    <article className="mo-receipt">
      <header className="mo-receipt-head">
        <span className="mo-receipt-title">
          <strong title={row.items.join(", ")}>
            {first ?? t("store.orders.unnamed")}
            {rest.length > 0 && <span className="faint"> {t("store.orders.more", { count: rest.length })}</span>}
          </strong>
          <span>{[shortDate(row.createdAt), kind].filter(Boolean).join(" · ")}</span>
        </span>
        {/* The state as plain text ("Paid"), no coloured chips; staff test orders carry no "Test" label (launcher audit M2, M3). */}
        <span className="mo-receipt-status">{statuses.map((s) => (s.label ? t(s.label) : reasonText(s.text) || "—")).join(" · ")}</span>
      </header>
      <dl className="mo-receipt-lines">
        {money && (
          <div>
            <dt>{t("store.orders.paid")}</dt>
            <dd>{money}</dd>
          </div>
        )}
        {row.meritSpent !== null && (
          <div>
            <dt>{t("store.orders.paidMerit")}</dt>
            <dd>{meritText(row.meritSpent)}</dd>
          </div>
        )}
        {row.meritAdded !== null && (
          <div>
            <dt>{t("store.orders.meritAdded")}</dt>
            <dd className="is-earned">+{formatStoreMerit(row.meritAdded)}</dd>
          </div>
        )}
        {row.reference && (
          <div>
            <dt>{t("store.orders.reference")}</dt>
            <dd className="mo-receipt-ref">
              <span className="numeric">{row.reference}</span>
              <IconButton icon={copied ? "check" : "copy"} size="sm" label={copied ? t("signIn.wait.copied") : t("store.orders.copyReference")} onClick={() => void copy()} />
            </dd>
          </div>
        )}
      </dl>
    </article>
  );
}

function ActivitySkeleton() {
  return (
    <div className="mo-skeleton" aria-hidden>
      <span className="sk sk-line" style={{ width: 120 }} />
      {[62, 48, 70, 54].map((w, i) => (
        <div key={i} className="mo-row">
          <span className="sk mo-row-icon" />
          <span className="mo-row-text">
            <span className="sk sk-line" style={{ width: `${w}%` }} />
            <span className="sk sk-line" style={{ width: 72 }} />
          </span>
          <span className="sk sk-line" style={{ width: 40 }} />
        </div>
      ))}
    </div>
  );
}
