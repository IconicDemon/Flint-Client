/**
 * The Merit history as the Merit and orders panel shows it: newest first, grouped by the player's local month with each
 * month's total, and runs of daily rewards next to each other folded into one line ("Daily rewards · 9 days") that opens
 * to the single days. Every other movement (a Merit pack bought, a spend, a refund, a test grant) stays its own row. Pure,
 * so it is tested.
 */
import type { StoreWallet } from "./storeSync.ts";

export type LedgerEntry = StoreWallet["ledger"][number];

export type HistoryRow =
  /** Two or more daily rewards in a row (nothing else between them), newest first. */
  | { kind: "daily"; key: string; entries: LedgerEntry[]; total: number; from: string | null; to: string | null }
  | { kind: "entry"; key: string; entry: LedgerEntry };

export type HistoryMonth = {
  key: string;
  /** The month's first day (local), or null for movements without a date. */
  start: Date | null;
  total: number;
  rows: HistoryRow[];
};

const DAILY = "daily_reward";
const delta = (e: LedgerEntry) => (typeof e.delta === "number" && Number.isFinite(e.delta) ? e.delta : 0);
const time = (e: LedgerEntry) => {
  const ms = e.createdAt ? new Date(e.createdAt).getTime() : NaN;
  return Number.isNaN(ms) ? null : ms;
};

export function meritHistory(ledger: readonly LedgerEntry[] | null | undefined): HistoryMonth[] {
  // Newest first; movements without a date keep their order at the end.
  const sorted = (ledger ?? [])
    .map((entry, index) => ({ entry, index, at: time(entry) }))
    .sort((a, b) => (a.at === null ? (b.at === null ? a.index - b.index : 1) : b.at === null ? -1 : b.at - a.at || a.index - b.index));
  const months: HistoryMonth[] = [];
  let month: HistoryMonth | null = null;
  let run: { entry: LedgerEntry; index: number }[] = [];
  const flush = () => {
    if (!month || !run.length) return;
    if (run.length === 1) month.rows.push({ kind: "entry", key: `e${run[0].index}`, entry: run[0].entry });
    else {
      const entries = run.map((r) => r.entry);
      month.rows.push({
        kind: "daily",
        key: `d${run[0].index}`,
        entries,
        total: entries.reduce((sum, e) => sum + delta(e), 0),
        from: entries[entries.length - 1].createdAt ?? null,
        to: entries[0].createdAt ?? null,
      });
    }
    run = [];
  };
  for (const item of sorted) {
    const d = item.at === null ? null : new Date(item.at);
    const key = d ? `${d.getFullYear()}-${d.getMonth()}` : "undated";
    if (!month || month.key !== key) {
      flush();
      month = { key, start: d ? new Date(d.getFullYear(), d.getMonth(), 1) : null, total: 0, rows: [] };
      months.push(month);
    }
    month.total += delta(item.entry);
    if (item.entry.reason === DAILY) run.push(item);
    else {
      flush();
      month.rows.push({ kind: "entry", key: `e${item.index}`, entry: item.entry });
    }
  }
  flush();
  return months;
}

/** The newest `count` movements, one line each (a short list reads better unfolded), for the streak popover. */
export function historyPreview(ledger: readonly LedgerEntry[] | null | undefined, count: number): HistoryRow[] {
  return meritHistory(ledger)
    .flatMap((m) => m.rows)
    .flatMap((row): HistoryRow[] => (row.kind === "daily" ? row.entries.map((entry, i) => ({ kind: "entry", key: `${row.key}-${i}`, entry })) : [row]))
    .slice(0, count);
}

/** A row's Merit change. */
export const rowTotal = (row: HistoryRow) => (row.kind === "daily" ? row.total : delta(row.entry));
