// Settings → Storage: the bar, its legend, the cleanups and the download settings' ranges (pure, so `npm test` covers it).
import type { CleanupKind, StorageCategoryId, StorageOverview } from "./api";
import { t, type MessageKey } from "./i18n.ts";

/** The download settings' ranges and defaults (src-tauri/src/storage.rs checks the same). The defaults are what Flint did
 *  before they were settings. */
export const DOWNLOAD_LIMITS = {
  maxDownloads: { min: 1, max: 32, default: 32 },
  maxInstalls: { min: 1, max: 4, default: 2 },
} as const;

/** A whole number in a setting's range, or its default when it isn't a number. */
export function limitSetting(value: unknown, range: { min: number; max: number; default: number }): number {
  const n = typeof value === "number" ? value : typeof value === "string" && value.trim() ? Number(value) : Number.NaN;
  if (!Number.isFinite(n)) return range.default;
  return Math.min(range.max, Math.max(range.min, Math.round(n)));
}

/**
 * Settings → Storage's categories, in the order the bar and its legend show them (src-tauri/src/storage.rs puts every byte
 * of Flint's folder in exactly one). The bar colours them by size (`barSegments`), not by kind.
 */
export const STORAGE_CATEGORIES: { id: StorageCategoryId; label: MessageKey; note: MessageKey }[] = [
  { id: "game", label: "settings.storage.category.game.name", note: "settings.storage.category.game.note" },
  { id: "profiles", label: "settings.storage.category.profiles.name", note: "settings.storage.category.profiles.note" },
  { id: "runtimes", label: "settings.storage.category.runtimes.name", note: "settings.storage.category.runtimes.note" },
  { id: "cache", label: "settings.storage.category.cache.name", note: "settings.storage.category.cache.note" },
  { id: "rollback", label: "settings.storage.category.rollback.name", note: "settings.storage.category.rollback.note" },
  { id: "sync", label: "settings.storage.category.sync.name", note: "settings.storage.category.sync.note" },
  { id: "temporary", label: "settings.storage.category.temporary.name", note: "settings.storage.category.temporary.note" },
  { id: "other", label: "settings.storage.category.appData.name", note: "settings.storage.category.appData.note" },
];

export const categoryLabel = (id: StorageCategoryId | "rest") => {
  if (id === "rest") return t("settings.storage.overview.rest");
  const category = STORAGE_CATEGORIES.find((c) => c.id === id);
  return category ? t(category.label) : id;
};

/** The smallest share of the bar a non-empty segment gets, so it can still be seen and pointed at. */
export const MIN_SEGMENT = 0.8;

/** How many categories get a segment of their own; the rest share one "Other" segment. */
export const BAR_KEEP = 3;
/** The share of the whole a category needs for a segment of its own. */
export const BAR_MIN_SHARE = 0.06;

/**
 * A segment of the bar: one category, or "rest" (the small ones together). `tone` is its colour: 0 the accent (the
 * largest), 1 and 2 lighter and lighter greys, 3 the faintest grey for "Other". One accent and greys, never a rainbow.
 */
export type Segment = { id: StorageCategoryId | "rest"; bytes: number; percent: number; members: StorageCategoryId[]; tone: number };

/**
 * The bar: the largest categories (at most {@link BAR_KEEP}, each at least {@link BAR_MIN_SHARE} of the whole) largest
 * first, then everything else as one "Other" segment. Widths in percent add up to exactly 100; a segment too small to
 * see gets {@link MIN_SEGMENT}, taken from the largest. Nothing when the folder is empty.
 */
export function barSegments(categories: StorageOverview["categories"], min = MIN_SEGMENT): Segment[] {
  const order = STORAGE_CATEGORIES.map((c) => c.id);
  const present = categories
    .filter((c) => c.bytes > 0 && Number.isFinite(c.bytes))
    .sort((a, b) => b.bytes - a.bytes || order.indexOf(a.id) - order.indexOf(b.id));
  const total = present.reduce((sum, c) => sum + c.bytes, 0);
  if (total <= 0) return [];
  const own = present.filter((c, i) => i < BAR_KEEP && c.bytes / total >= BAR_MIN_SHARE);
  const rest = present.filter((c) => !own.includes(c));
  const groups: Omit<Segment, "percent">[] = own.map((c, i) => ({ id: c.id, bytes: c.bytes, members: [c.id], tone: i }));
  // A single small category needs no "Other": it keeps its own name, in the faintest grey.
  if (rest.length === 1) groups.push({ id: rest[0].id, bytes: rest[0].bytes, members: [rest[0].id], tone: 3 });
  else if (rest.length > 1) groups.push({ id: "rest", bytes: rest.reduce((sum, c) => sum + c.bytes, 0), members: rest.map((c) => c.id), tone: 3 });
  const round = (n: number) => Math.round(n * 100) / 100;
  const segments: Segment[] = groups.map((g) => ({ ...g, percent: round(Math.max((g.bytes / total) * 100, min)) }));
  const largest = segments[0];
  largest.percent = round(Math.max(0, 100 - segments.slice(1).reduce((sum, s) => sum + s.percent, 0)));
  return segments;
}

/** The colour a category shows in the legend: its segment's, or the faintest grey for an empty one. */
export const categoryTone = (segments: Segment[], id: StorageCategoryId) => segments.find((s) => s.members.includes(id))?.tone ?? 3;

/** A category's share of the whole, for the legend and screen readers: "42%", "under 1%". */
export function shareLabel(bytes: number, total: number): string {
  if (total <= 0 || bytes <= 0) return t("settings.storage.share.percent", { percent: 0 });
  const percent = (bytes / total) * 100;
  return percent < 1 ? t("settings.storage.share.underOne") : t("settings.storage.share.percent", { percent: Math.round(percent) });
}

/**
 * What each cleanup's buttons say: `action` while its size isn't known, `button` with the size it frees (it opens the
 * confirmation), `confirm` in the confirmation, and `done` once it worked.
 */
export const CLEANUPS: Record<CleanupKind, { action: MessageKey; button: MessageKey; confirm: MessageKey; done: MessageKey }> = {
  cache: {
    action: "settings.storage.cleanup.clear",
    button: "settings.storage.cleanup.clearSize",
    confirm: "settings.storage.cleanup.clearConfirm",
    done: "settings.storage.cleanup.cache.done",
  },
  temporary: {
    action: "common.remove",
    button: "settings.storage.cleanup.removeSize",
    confirm: "settings.storage.cleanup.removeConfirm",
    done: "settings.storage.cleanup.temporary.done",
  },
  unusedGame: {
    action: "common.remove",
    button: "settings.storage.cleanup.removeSize",
    confirm: "settings.storage.cleanup.removeConfirm",
    done: "settings.storage.cleanup.unusedGame.done",
  },
  rollback: {
    action: "common.remove",
    button: "settings.storage.cleanup.removeSize",
    confirm: "settings.storage.cleanup.removeConfirm",
    done: "settings.storage.cleanup.rollback.done",
  },
};

/** "3 files", "1 file". */
export const files = (n: number) => t("settings.storage.files", { count: n });

const MB = 1024 ** 2;

/**
 * Decimals for a cleanup's three sizes (its legend row, what it removes, what stays in use), so the numbers on screen add
 * up: whole megabytes when they do ("21 MB" = "19 MB" + "2 MB"), one decimal when whole ones wouldn't ("20.5 MB" =
 * "18.4 MB" + "2.1 MB"). Undefined (the usual digits) when nothing stays or a size isn't in megabytes.
 */
export function sharedDigits(overview: StorageOverview | null | undefined, kind: "cache" | "temporary"): number | undefined {
  if (!overview) return undefined;
  const all = overview.categories.find((c) => c.id === kind)?.bytes ?? 0;
  const removed = overview.reclaimable[kind] ?? 0;
  const kept = all - removed;
  const inMb = (n: number) => n >= MB && n < 1024 * MB;
  if (kept <= 0 || !inMb(all) || !inMb(removed) || !inMb(kept)) return undefined;
  const whole = (n: number) => Math.round(n / MB);
  return whole(all) === whole(removed) + whole(kept) ? 0 : 1;
}
